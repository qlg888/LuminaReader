package com.luminareader.core.tts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale

data class TtsVoiceOption(
    val name: String,
    val label: String,
    val isOffline: Boolean,
)

data class TtsUiState(
    val isEngineReady: Boolean = false,
    val isSpeaking: Boolean = false,
    val isPaused: Boolean = false,
    val bookTitle: String = "",
    val currentSentenceIndex: Int = -1,
    val totalSentences: Int = 0,
    val currentSentenceText: String? = null,
    val speechRate: Float = 1.0f,
    val pitch: Float = 1.0f,
    val selectedVoiceName: String = "",
    val availableVoices: List<TtsVoiceOption> = emptyList(),
    val sleepTimerRemainingSec: Int = 0,
    val stopAfterChapter: Boolean = false,
    val statusMessage: String? = null,
)

/**
 * Android 原生离线 TTS 语音朗读引擎：
 * - 智能按标点切分自然句段队列，通过 `currentSentenceText` 驱动正文实时句级高亮
 * - 支持语速/音调实时调节、定时关闭（15/30/45/60分钟或播完本章）、后台媒体音频流播放
 * - 章节播报完毕自动回调 `onChapterFinished` 无缝衔接下一章
 */
class ReaderTtsManager(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private var tts: TextToSpeech? = null
    private var pendingOnReady: (() -> Unit)? = null
    private var sentences: List<String> = emptyList()
    private var currentIndex: Int = 0
    /** 单调递增播报代次令牌，拦截 QUEUE_FLUSH 后延迟到达的旧句 onDone 回调防止双跳句 */
    private var activeGeneration: Long = 0L
    private var onChapterFinishedCallback: (() -> Unit)? = null
    private var sleepTimerJob: Job? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var pausedByTransientFocusLoss: Boolean = false
    private var noisyReceiverRegistered: Boolean = false

    private val noisyAudioReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && _state.value.isSpeaking) {
                scope.launch {
                    pause(statusHint = "耳机已断开，已自动暂停朗读")
                }
            }
        }
    }

    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        scope.launch {
            when (focusChange) {
                AudioManager.AUDIOFOCUS_LOSS -> {
                    pausedByTransientFocusLoss = false
                    if (_state.value.isSpeaking) {
                        pause(statusHint = "音频焦点被占用，已暂停朗读")
                    }
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                    if (_state.value.isSpeaking) {
                        pausedByTransientFocusLoss = true
                        pause(statusHint = "检测到通话/语音消息，暂缓朗读")
                    }
                }
                AudioManager.AUDIOFOCUS_GAIN -> {
                    if (pausedByTransientFocusLoss && _state.value.isPaused) {
                        pausedByTransientFocusLoss = false
                        resume()
                    }
                }
            }
        }
    }

    private val _state = MutableStateFlow(TtsUiState())
    val state: StateFlow<TtsUiState> = _state.asStateFlow()

    fun ensureInitialized(onReady: (() -> Unit)? = null) {
        if (tts != null && _state.value.isEngineReady) {
            onReady?.invoke()
            return
        }
        if (onReady != null) {
            pendingOnReady = onReady
        }
        if (tts != null) return

        tts = TextToSpeech(appContext) { status ->
            // OnInitListener 可能回调在 Binder 线程，切回主线程串行执行，彻底消除状态与回调竞态
            scope.launch {
                if (status == TextToSpeech.SUCCESS) {
                    tts?.let { engine ->
                        val zhRes = engine.setLanguage(Locale.CHINA)
                        if (zhRes == TextToSpeech.LANG_MISSING_DATA || zhRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                            engine.setLanguage(Locale.getDefault())
                        }
                        engine.setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build()
                        )
                        engine.setSpeechRate(_state.value.speechRate)
                        engine.setPitch(_state.value.pitch)
                        val discoveredVoices = discoverVoices(engine)
                        val desiredVoice = _state.value.selectedVoiceName
                        if (desiredVoice.isNotBlank()) {
                            applyVoiceInternal(engine, desiredVoice)
                        }
                        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            private fun parseUtterance(utteranceId: String?): Pair<Long, Int>? {
                                val raw = utteranceId?.removePrefix("utt_") ?: return null
                                val parts = raw.split('_')
                                if (parts.size != 2) return null
                                val gen = parts[0].toLongOrNull() ?: return null
                                val idx = parts[1].toIntOrNull() ?: return null
                                return gen to idx
                            }

                            override fun onStart(utteranceId: String?) {
                                val (gen, idx) = parseUtterance(utteranceId) ?: return
                                scope.launch {
                                    if (gen != activeGeneration) return@launch
                                    currentIndex = idx
                                    _state.value = _state.value.copy(
                                        isSpeaking = true,
                                        isPaused = false,
                                        currentSentenceIndex = idx,
                                        currentSentenceText = sentences.getOrNull(idx),
                                    )
                                }
                            }

                            override fun onDone(utteranceId: String?) {
                                val (gen, idx) = parseUtterance(utteranceId) ?: return
                                scope.launch {
                                    if (gen != activeGeneration || !_state.value.isSpeaking) return@launch
                                    val next = idx + 1
                                    if (next < sentences.size) {
                                        speakSentenceAt(next)
                                    } else {
                                        // 本章播报结束
                                        if (_state.value.stopAfterChapter) {
                                            stop()
                                            _state.value = _state.value.copy(statusMessage = "本章已播完，定时停止")
                                        } else {
                                            onChapterFinishedCallback?.invoke()
                                        }
                                    }
                                }
                            }

                            @Deprecated("Deprecated in Android SDK")
                            override fun onError(utteranceId: String?) {
                                val parsed = parseUtterance(utteranceId)
                                scope.launch {
                                    if (parsed != null && parsed.first != activeGeneration) return@launch
                                    unregisterNoisyReceiver()
                                    abandonAudioFocus()
                                    TtsPlaybackService.stop(appContext)
                                    _state.value = _state.value.copy(
                                        isSpeaking = false,
                                        isPaused = false,
                                        statusMessage = "系统 TTS 语音播报受限，请检查系统语音引擎设置",
                                    )
                                }
                            }
                        })
                        _state.value = _state.value.copy(
                            isEngineReady = true,
                            availableVoices = discoveredVoices,
                            statusMessage = null,
                        )
                    }
                    val cb = pendingOnReady
                    pendingOnReady = null
                    cb?.invoke()
                } else {
                    pendingOnReady = null
                    runCatching { tts?.shutdown() }
                    tts = null
                    _state.value = _state.value.copy(
                        isEngineReady = false,
                        statusMessage = "未检测到可用的系统离线 TTS 引擎",
                    )
                }
            }
        }
    }

    fun startReadingText(
        chapterText: String,
        speechRate: Float,
        pitch: Float,
        bookTitle: String = "",
        voiceName: String = "",
        onChapterFinished: () -> Unit,
    ) {
        onChapterFinishedCallback = onChapterFinished
        sentences = splitIntoSentences(chapterText)
        currentIndex = 0
        _state.value = _state.value.copy(
            bookTitle = bookTitle.ifBlank { _state.value.bookTitle },
            speechRate = speechRate,
            pitch = pitch,
            selectedVoiceName = voiceName.ifBlank { _state.value.selectedVoiceName },
            totalSentences = sentences.size,
            currentSentenceIndex = 0,
            currentSentenceText = sentences.firstOrNull(),
        )
        if (sentences.isEmpty()) {
            _state.value = _state.value.copy(statusMessage = "当前章节暂无可朗读正文")
            return
        }
        ensureInitialized {
            requestAudioFocusAndNoisyGuard()
            tts?.let { engine ->
                engine.setSpeechRate(speechRate)
                engine.setPitch(pitch)
                val targetVoice = _state.value.selectedVoiceName
                if (targetVoice.isNotBlank()) {
                    applyVoiceInternal(engine, targetVoice)
                }
            }
            speakSentenceAt(0)
            TtsPlaybackService.start(appContext)
        }
    }

    fun selectVoice(voiceName: String) {
        _state.value = _state.value.copy(selectedVoiceName = voiceName)
        ensureInitialized {
            tts?.let { engine ->
                applyVoiceInternal(engine, voiceName)
                if (_state.value.isSpeaking && sentences.isNotEmpty()) {
                    speakSentenceAt(currentIndex.coerceIn(0, sentences.lastIndex))
                }
            }
        }
    }

    private fun applyVoiceInternal(engine: TextToSpeech, voiceName: String) {
        if (voiceName.isBlank()) {
            val zhRes = engine.setLanguage(Locale.CHINA)
            if (zhRes == TextToSpeech.LANG_MISSING_DATA || zhRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                engine.setLanguage(Locale.getDefault())
            }
            return
        }
        runCatching {
            val matched = engine.voices?.firstOrNull { it.name == voiceName }
            if (matched != null) {
                engine.voice = matched
            }
        }
    }

    private fun discoverVoices(engine: TextToSpeech): List<TtsVoiceOption> {
        val rawVoices: Set<Voice> = runCatching { engine.voices }.getOrNull() ?: return emptyList()
        val sorted = rawVoices
            .filter { v ->
                val lang = v.locale?.language.orEmpty().lowercase(Locale.US)
                lang == "zh" || lang == "en" || lang == Locale.getDefault().language.lowercase(Locale.US)
            }
            .sortedWith(
                compareBy<Voice> { it.locale?.language != "zh" }
                    .thenBy { it.isNetworkConnectionRequired }
                    .thenByDescending { it.quality }
                    .thenBy { it.name }
            )
            .take(14)

        val counters = mutableMapOf<String, Int>()
        return sorted.map { v ->
            val loc = v.locale
            val langTag = when (loc?.language?.lowercase(Locale.US)) {
                "zh" -> when (loc.country.uppercase(Locale.US)) {
                    "TW" -> "中文·台湾"
                    "HK" -> "中文·粤语"
                    else -> "中文"
                }
                "en" -> "English"
                else -> loc?.displayLanguage ?: "语音"
            }
            val offline = !v.isNetworkConnectionRequired
            val baseKey = "$langTag|${if (offline) "离线" else "在线"}"
            val idx = (counters[baseKey] ?: 0) + 1
            counters[baseKey] = idx
            val label = "$langTag ${if (offline) "离线" else "在线"} #$idx"
            TtsVoiceOption(name = v.name, label = label, isOffline = offline)
        }
    }

    fun pause(statusHint: String? = null) {
        activeGeneration++
        tts?.stop()
        unregisterNoisyReceiver()
        if (!pausedByTransientFocusLoss) {
            abandonAudioFocus()
        }
        _state.value = _state.value.copy(
            isSpeaking = false,
            isPaused = true,
            statusMessage = statusHint ?: _state.value.statusMessage,
        )
    }

    fun resume() {
        if (sentences.isEmpty()) return
        pausedByTransientFocusLoss = false
        ensureInitialized {
            requestAudioFocusAndNoisyGuard()
            _state.value = _state.value.copy(statusMessage = null)
            speakSentenceAt(currentIndex.coerceIn(0, sentences.lastIndex))
        }
    }

    fun skipSentence(delta: Int) {
        if (sentences.isEmpty()) return
        pausedByTransientFocusLoss = false
        val next = (currentIndex + delta).coerceIn(0, sentences.lastIndex)
        ensureInitialized {
            requestAudioFocusAndNoisyGuard()
            _state.value = _state.value.copy(statusMessage = null)
            speakSentenceAt(next)
            TtsPlaybackService.start(appContext)
        }
    }

    fun stop() {
        activeGeneration++
        pausedByTransientFocusLoss = false
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        tts?.stop()
        unregisterNoisyReceiver()
        abandonAudioFocus()
        TtsPlaybackService.stop(appContext)
        _state.value = _state.value.copy(
            isSpeaking = false,
            isPaused = false,
            currentSentenceIndex = -1,
            currentSentenceText = null,
            sleepTimerRemainingSec = 0,
            stopAfterChapter = false,
            statusMessage = null,
        )
    }

    private fun requestAudioFocusAndNoisyGuard() {
        val am = audioManager ?: return
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = audioFocusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attrs)
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener(audioFocusChangeListener)
                .build()
                .also { audioFocusRequest = it }
            am.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            am.requestAudioFocus(
                audioFocusChangeListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN,
            )
        }
        if (!noisyReceiverRegistered) {
            runCatching {
                ContextCompat.registerReceiver(
                    appContext,
                    noisyAudioReceiver,
                    IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
                noisyReceiverRegistered = true
            }
        }
    }

    private fun abandonAudioFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            am.abandonAudioFocus(audioFocusChangeListener)
        }
    }

    private fun unregisterNoisyReceiver() {
        if (noisyReceiverRegistered) {
            runCatching { appContext.unregisterReceiver(noisyAudioReceiver) }
            noisyReceiverRegistered = false
        }
    }

    fun updateRateAndPitch(rate: Float, pitch: Float) {
        val clampedRate = rate.coerceIn(0.5f, 2.2f)
        val clampedPitch = pitch.coerceIn(0.6f, 1.6f)
        tts?.setSpeechRate(clampedRate)
        tts?.setPitch(clampedPitch)
        _state.value = _state.value.copy(speechRate = clampedRate, pitch = clampedPitch)
        if (_state.value.isSpeaking && currentIndex in sentences.indices) {
            speakSentenceAt(currentIndex)
        }
    }

    fun setSleepTimerMinutes(minutes: Int) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        if (minutes <= 0) {
            _state.value = _state.value.copy(sleepTimerRemainingSec = 0, stopAfterChapter = false)
            return
        }
        val totalSec = minutes * 60
        _state.value = _state.value.copy(sleepTimerRemainingSec = totalSec, stopAfterChapter = false)
        sleepTimerJob = scope.launch {
            var remaining = totalSec
            while (remaining > 0) {
                delay(1000L)
                remaining--
                _state.value = _state.value.copy(sleepTimerRemainingSec = remaining)
            }
            stop()
            _state.value = _state.value.copy(statusMessage = "定时关闭已生效")
        }
    }

    fun setStopAfterCurrentChapter(enabled: Boolean) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        _state.value = _state.value.copy(sleepTimerRemainingSec = 0, stopAfterChapter = enabled)
    }

    fun release() {
        stop()
        tts?.shutdown()
        tts = null
    }

    private fun speakSentenceAt(index: Int) {
        val sentence = sentences.getOrNull(index) ?: return
        val gen = ++activeGeneration
        currentIndex = index
        _state.value = _state.value.copy(
            isSpeaking = true,
            isPaused = false,
            currentSentenceIndex = index,
            currentSentenceText = sentence,
        )
        val params = Bundle()
        val result = tts?.speak(sentence, TextToSpeech.QUEUE_FLUSH, params, "utt_${gen}_$index")
        if (result == TextToSpeech.ERROR) {
            unregisterNoisyReceiver()
            abandonAudioFocus()
            TtsPlaybackService.stop(appContext)
            _state.value = _state.value.copy(
                isSpeaking = false,
                isPaused = false,
                statusMessage = "系统 TTS 语音播报失败，请检查系统语音引擎设置",
            )
        }
    }

    private fun splitIntoSentences(text: String): List<String> = Companion.splitIntoSentences(text)

    companion object {
        private const val MAX_SENTENCE_CHARS = 160

        /**
         * 将章节正文切分为适合系统离线 TTS 与句级高亮的句段队列：
         * - 优先按句号/问号/叹号/分号/换行切分
         * - 超长句先按逗号二次拆分，若仍无标点且超过 [MAX_SENTENCE_CHARS] 则硬切分，防止超出系统 TTS 单句长度上限导致静音失败
         * - 过滤纯空白与纯标点碎片，保留单字有效对话（如「好」「行」）
         */
        internal fun splitIntoSentences(text: String): List<String> {
            val normalized = text.replace("\r\n", "\n").trim()
            if (normalized.isEmpty()) return emptyList()
            val result = mutableListOf<String>()
            // 保留紧跟在句末标点后的右引号/右括号（如「好！」、“快走！”），避免把引号拆散到下一句
            val rawParts = normalized.split(
                Regex("(?<=[。！？!?；;][”’」』）)])|(?<=[。！？!?；;])(?![”’」』）)])|(?<=\\n)")
            )

            fun emitSegment(seg: String) {
                val trimmed = seg.trim()
                if (trimmed.isEmpty() || !trimmed.any { it.isLetterOrDigit() }) return
                if (trimmed.length <= MAX_SENTENCE_CHARS) {
                    result.add(trimmed)
                } else {
                    var offset = 0
                    while (offset < trimmed.length) {
                        val end = (offset + MAX_SENTENCE_CHARS).coerceAtMost(trimmed.length)
                        val chunk = trimmed.substring(offset, end).trim()
                        if (chunk.any { it.isLetterOrDigit() }) {
                            result.add(chunk)
                        }
                        offset = end
                    }
                }
            }

            for (part in rawParts) {
                val cleaned = part.trim()
                if (cleaned.isEmpty() || !cleaned.any { it.isLetterOrDigit() }) continue
                if (cleaned.length > 90) {
                    cleaned.split(Regex("(?<=[，,])")).forEach { sub -> emitSegment(sub) }
                } else {
                    emitSegment(cleaned)
                }
            }
            return result
        }
    }
}

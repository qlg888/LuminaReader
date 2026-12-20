package com.luminareader.core.tts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.luminareader.LuminaApp
import com.luminareader.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * 离线听书前台保活服务与锁屏/通知栏媒体控制器（参考 Legado ReadAloudService）：
 * - 锁屏或切后台时保持 TTS 音频流稳定不断流
 * - 在通知栏与锁屏直接提供「上一句 / 暂停·继续 / 下一句 / 停止」按钮，并实时展示书名与当前朗读句
 */
class TtsPlaybackService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var stateCollectJob: Job? = null
    private var isForegroundStarted = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val ttsManager = (application as LuminaApp).container.ttsManager
        when (intent?.action) {
            ACTION_PREV -> ttsManager.skipSentence(-1)
            ACTION_NEXT -> ttsManager.skipSentence(1)
            ACTION_TOGGLE -> {
                val st = ttsManager.state.value
                if (st.isSpeaking) ttsManager.pause() else if (st.isPaused) ttsManager.resume()
            }
            ACTION_STOP -> {
                ttsManager.stop()
                stopSelfSafely()
                return START_NOT_STICKY
            }
        }

        val current = ttsManager.state.value
        if (!current.isSpeaking && !current.isPaused) {
            // Android 8+ 通过 startForegroundService 启动后，必须先调用一次 startForeground 再停止，
            // 否则在快速启停竞态下系统会抛出 ForegroundServiceDidNotStartInTimeException
            if (!isForegroundStarted && intent?.getBooleanExtra(EXTRA_FROM_FOREGROUND_START, false) == true) {
                startOrUpdateForeground(current)
            }
            stopSelfSafely()
            return START_NOT_STICKY
        }

        startOrUpdateForeground(current)
        if (stateCollectJob == null) {
            stateCollectJob = serviceScope.launch {
                ttsManager.state.collectLatest { st ->
                    if (!st.isSpeaking && !st.isPaused) {
                        stopSelfSafely()
                    } else {
                        startOrUpdateForeground(st)
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startOrUpdateForeground(st: TtsUiState) {
        val notification = buildNotification(st)
        if (!isForegroundStarted) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
                isForegroundStarted = true
            }
        } else {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.notify(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(st: TtsUiState): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPi = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val title = st.bookTitle.ifBlank { "Lumina 墨韵离线听书" }
        val statusPrefix = if (st.isSpeaking) "正在朗读" else "已暂停"
        val body = st.currentSentenceText?.take(48)?.ifBlank { null }
            ?: "$statusPrefix · ${st.currentSentenceIndex + 1}/${st.totalSentences.coerceAtLeast(1)} 句"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
            .setContentTitle(title)
            .setContentText(body)
            .setSubText(statusPrefix)
            .setOngoing(st.isSpeaking)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(contentPi)
            .addAction(
                android.R.drawable.ic_media_previous,
                "上一句",
                actionPendingIntent(ACTION_PREV, 1),
            )
            .addAction(
                if (st.isSpeaking) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (st.isSpeaking) "暂停" else "继续",
                actionPendingIntent(ACTION_TOGGLE, 2),
            )
            .addAction(
                android.R.drawable.ic_media_next,
                "下一句",
                actionPendingIntent(ACTION_NEXT, 3),
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "停止",
                actionPendingIntent(ACTION_STOP, 4),
            )
            .build()
    }

    private fun actionPendingIntent(action: String, reqCode: Int): PendingIntent {
        val intent = Intent(this, TtsPlaybackService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun ensureChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val existing = nm.getNotificationChannel(CHANNEL_ID)
        if (existing == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "离线语音听书",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "用于在锁屏与通知栏控制离线听书的播放、暂停与切句"
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun stopSelfSafely() {
        if (isForegroundStarted) {
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            isForegroundStarted = false
        }
        stopSelf()
    }

    override fun onDestroy() {
        stateCollectJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "lumina_tts_playback_channel"
        private const val NOTIFICATION_ID = 202604
        private const val ACTION_PREV = "com.luminareader.tts.PREV"
        private const val ACTION_TOGGLE = "com.luminareader.tts.TOGGLE"
        private const val ACTION_NEXT = "com.luminareader.tts.NEXT"
        private const val ACTION_STOP = "com.luminareader.tts.STOP"
        private const val EXTRA_FROM_FOREGROUND_START = "extra_from_fg_start"

        fun start(context: Context) {
            runCatching {
                val intent = Intent(context.applicationContext, TtsPlaybackService::class.java).apply {
                    putExtra(EXTRA_FROM_FOREGROUND_START, true)
                }
                ContextCompat.startForegroundService(context.applicationContext, intent)
            }
        }

        fun stop(context: Context) {
            runCatching {
                val intent = Intent(context.applicationContext, TtsPlaybackService::class.java)
                context.applicationContext.stopService(intent)
            }
        }
    }
}

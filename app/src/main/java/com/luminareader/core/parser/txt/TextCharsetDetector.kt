package com.luminareader.core.parser.txt

import org.mozilla.universalchardet.UniversalDetector
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * 超高可靠中文与多语言文本编码探测器（防乱码升级版）：
 * 1. 优先判定 UTF-8 / UTF-16LE / UTF-16BE BOM；
 * 2. 其次执行严格 UTF-8 字节结构校验（有效多字节 UTF-8 几乎不可能与 GBK/Big5 碰撞，避免 UniversalDetector 误判）；
 * 3. 对非 UTF-8 字节流结合 Mozilla UniversalDetector 与「中文/CJK 可读性打分器」，在 GB18030 / Big5 / Shift_JIS 间择优，
 *    彻底杜绝中文 TXT 被误判为 KOI8-R / MACCYRILLIC / WINDOWS-1252 / ISO-8859 等西里尔/拉丁乱码！
 */
object TextCharsetDetector {

    private const val SAMPLE_BYTES = 64 * 1024

    fun detect(file: File): Charset {
        if (!file.exists() || file.length() == 0L) return Charsets.UTF_8
        val sample = ByteArray(minOf(file.length(), SAMPLE_BYTES.toLong()).toInt())
        var offset = 0
        FileInputStream(file).use { input ->
            while (offset < sample.size) {
                val read = input.read(sample, offset, sample.size - offset)
                if (read <= 0) break
                offset += read
            }
        }
        val actual = if (offset == sample.size) sample else sample.copyOf(offset)
        return detect(actual)
    }

    fun detect(sample: ByteArray): Charset {
        if (sample.isEmpty()) return Charsets.UTF_8

        // 1. BOM 精确判定
        if (sample.size >= 3 &&
            sample[0] == 0xEF.toByte() &&
            sample[1] == 0xBB.toByte() &&
            sample[2] == 0xBF.toByte()
        ) {
            return Charsets.UTF_8
        }
        if (sample.size >= 2) {
            if (sample[0] == 0xFF.toByte() && sample[1] == 0xFE.toByte()) {
                return Charsets.UTF_16LE
            }
            if (sample[0] == 0xFE.toByte() && sample[1] == 0xFF.toByte()) {
                return Charsets.UTF_16BE
            }
        }

        // 无 BOM 的 UTF-16 快速启发式检测（大量 0x00 交替字节）
        detectBomlessUtf16(sample)?.let { return it }

        // 2. 严格 UTF-8 校验优先：如果包含非 ASCII 字节且完全符合 UTF-8 编码规则，直接确定 UTF-8
        val hasHighBit = sample.any { (it.toInt() and 0x80) != 0 }
        if (!hasHighBit) return Charsets.UTF_8
        if (isValidUtf8(sample)) {
            return Charsets.UTF_8
        }

        // 3. 对非 UTF-8 文本，运行 Mozilla UniversalDetector + 中文可读性打分对比
        val detector = UniversalDetector(null)
        detector.handleData(sample, 0, sample.size)
        detector.dataEnd()
        val detectedName = detector.detectedCharset
        detector.reset()

        val gb18030 = safeCharset("GB18030")
        val big5 = safeCharset("Big5")

        val candidates = linkedSetOf<Charset>()
        candidates.add(gb18030)
        candidates.add(big5)
        if (!detectedName.isNullOrBlank()) {
            val normalized = normalizeCharsetName(detectedName)
            // 仅将可信的非西里尔/非乱码候选纳入对比（中文小说最常被误判成 KOI8-R / MACCYRILLIC / IBM855 / WINDOWS-125x）
            val upper = normalized.uppercase()
            val isLikelyGarbledMisdetect = upper.startsWith("KOI8") ||
                upper.startsWith("MAC") ||
                upper.startsWith("IBM") ||
                upper.startsWith("WINDOWS-125") ||
                upper.startsWith("ISO-8859")
            if (!isLikelyGarbledMisdetect) {
                runCatching { Charset.forName(normalized) }.getOrNull()?.let { candidates.add(it) }
            }
        }

        // 用真实解码后的可读性分值选出最佳编码（优先完整 CJK 汉字与中文标点，重罚 \uFFFD 替换符与生僻乱码）
        val evalSlice = if (sample.size > 8192) sample.copyOf(8192) else sample
        var bestCharset = gb18030
        var bestScore = Long.MIN_VALUE
        for (cs in candidates) {
            val score = scoreDecodedReadability(evalSlice, cs)
            // GB18030 在同分或微小差距下优先于 Big5（简体中文最常见）
            val adjusted = if (cs.name().equals("GB18030", ignoreCase = true)) score + 40L else score
            if (adjusted > bestScore) {
                bestScore = adjusted
                bestCharset = cs
            }
        }
        return bestCharset
    }

    private fun detectBomlessUtf16(sample: ByteArray): Charset? {
        if (sample.size < 16) return null
        val checkLen = minOf(sample.size, 512)
        var evenZeros = 0
        var oddZeros = 0
        var i = 0
        while (i + 1 < checkLen) {
            if (sample[i] == 0.toByte()) evenZeros++
            if (sample[i + 1] == 0.toByte()) oddZeros++
            i += 2
        }
        val pairs = checkLen / 2
        if (oddZeros > pairs * 0.25 && evenZeros < pairs * 0.05) return Charsets.UTF_16LE
        if (evenZeros > pairs * 0.25 && oddZeros < pairs * 0.05) return Charsets.UTF_16BE
        return null
    }

    private fun scoreDecodedReadability(bytes: ByteArray, charset: Charset): Long {
        val text = runCatching { String(bytes, charset) }.getOrNull() ?: return Long.MIN_VALUE
        var score = 0L
        for (ch in text) {
            val code = ch.code
            when {
                ch == '\uFFFD' -> score -= 30L
                code in 0x4E00..0x9FA5 -> score += 6L // 常用 CJK 统一汉字
                ch in "，。！？；：、“”‘’（）《》【】—…" -> score += 10L
                code in 0x0020..0x007E || ch == '\n' || ch == '\r' || ch == '\t' -> score += 1L
                code in 0x3040..0x30FF -> score += 4L // 日文假名
                code in 0x0000..0x001F -> score -= 20L // 非法控制符
                else -> score -= 3L
            }
        }
        return score
    }

    private fun normalizeCharsetName(raw: String): String {
        val upper = raw.trim().uppercase()
        return when {
            upper in setOf("GB2312", "GBK", "EUC-CN", "HZ-GB-2312", "GB18030") -> "GB18030"
            upper == "BIG5" || upper == "BIG5-HKSCS" -> "Big5"
            upper == "UTF-8" -> "UTF-8"
            upper == "UTF-16LE" -> "UTF-16LE"
            upper == "UTF-16BE" -> "UTF-16BE"
            else -> raw
        }
    }

    private fun isValidUtf8(bytes: ByteArray): Boolean {
        // 仅当样本达到 64KB 截断上限时，才剥离末尾最多 3 个可能被样本截断的尾部字节；
        // 对完整短文本严格全字节校验，彻底杜绝 1~2 字 GBK 短串被误判为合法 UTF-8！
        var end = bytes.size
        if (bytes.size >= SAMPLE_BYTES) {
            var trail = 0
            while (end > 0 && trail < 3 && (bytes[end - 1].toInt() and 0xC0) == 0x80) {
                end--
                trail++
            }
            if (end > 0 && (bytes[end - 1].toInt() and 0x80) != 0) {
                end--
            }
            if (end <= 0) return false
        }

        return runCatching {
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(bytes, 0, end))
            true
        }.getOrDefault(false)
    }

    private fun safeCharset(name: String): Charset =
        runCatching { Charset.forName(name) }.getOrDefault(Charsets.UTF_8)
}

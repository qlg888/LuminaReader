package com.luminareader.core.parser.txt

import com.luminareader.core.model.BookFormat
import com.luminareader.core.parser.BookParser
import com.luminareader.core.parser.ContentBlock
import com.luminareader.core.parser.ParseOptions
import com.luminareader.core.parser.ParsedBookMetadata
import com.luminareader.core.parser.ParsedChapterContent
import com.luminareader.core.parser.ParsedChapterMeta
import com.luminareader.core.parser.toNormalizedPlainText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.charset.Charset
import java.util.Locale

/**
 * 高性能流式字节偏移 TXT 解析引擎：
 * - 自动编码探测（UTF-8 / UTF-16LE / UTF-16BE / GB18030 / GBK / Big5）
 * - 单遍流式字节偏移分章（支持自定义正则，内存恒定 O(1) 缓冲，可秒开数十 MB 超大 TXT）
 * - 章节正文按需 `RandomAccessFile.seek(startOffset)` 精准读取，不将整本小说加载进内存
 */
class TxtBookParser : BookParser {

    override val supportedFormats: Set<BookFormat> = setOf(BookFormat.TXT)

    override suspend fun parseMetadata(
        file: File,
        cacheDir: File,
        options: ParseOptions,
    ): ParsedBookMetadata = withContext(Dispatchers.IO) {
        val charset = options.forcedEncoding
            ?.let { runCatching { Charset.forName(it) }.getOrNull() }
            ?: TextCharsetDetector.detect(file)

        val chapterRegex = buildChapterRegex(options.customChapterRegex)
        val volumeRegex = VOLUME_REGEX
        val fileLength = file.length()
        val rawAnchors = mutableListOf<ChapterAnchor>()

        if (fileLength > 0L) {
            scanChapterAnchors(file, charset, chapterRegex, volumeRegex, rawAnchors)
        }

        val chapters = if (rawAnchors.isNotEmpty()) {
            buildChaptersFromAnchors(file, rawAnchors, fileLength, charset)
        } else {
            buildFallbackChunkChapters(file, fileLength, charset, options.maxFallbackChunkBytes)
        }

        val bookTitle = file.nameWithoutExtension.ifBlank { "未命名文档" }
        val approxTotalWords = estimateWordCount(fileLength, charset)

        ParsedBookMetadata(
            title = bookTitle,
            author = "本地文档",
            description = "编码：${charset.name()} · 大小：${formatFileSize(fileLength)}",
            format = BookFormat.TXT,
            encoding = charset.name(),
            coverPath = null,
            chapters = chapters,
            totalWords = approxTotalWords,
            totalPages = chapters.size,
        )
    }

    override suspend fun loadChapterContent(
        file: File,
        chapter: ParsedChapterMeta,
        encoding: String,
        cacheDir: File,
    ): ParsedChapterContent = withContext(Dispatchers.IO) {
        val charset = runCatching { Charset.forName(encoding) }.getOrDefault(Charsets.UTF_8)
        val start = chapter.startOffset.coerceAtLeast(0L)
        val end = chapter.endOffset.coerceAtMost(file.length())
        // 防止旧库遗留超大单章导致 OOM：硬上限 512KB（新导入的超大章已自动拆分为 ≤96KB 子章）
        val rawLength = (end - start).coerceIn(0L, 512L * 1024L)
        val isUtf16 = charset == Charsets.UTF_16LE || charset == Charsets.UTF_16BE
        val length = (if (isUtf16 && rawLength % 2L != 0L) rawLength - 1L else rawLength).toInt()

        val rawText = if (length == 0) {
            ""
        } else {
            val buffer = ByteArray(length)
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(start)
                raf.readFully(buffer)
            }
            String(buffer, charset)
                .removePrefix("\uFEFF")
                .replace("\u0000", "")
        }

        val blocks = buildList {
            val lines = rawText.replace("\r\n", "\n").replace('\r', '\n').split('\n')
            var firstLineConsumed = false
            for (line in lines) {
                val trimmed = line.trim()
                if (trimmed.isEmpty()) continue
                if (!firstLineConsumed && trimmed == chapter.title.trim()) {
                    add(ContentBlock.Heading(trimmed, level = (chapter.level + 1).coerceAtMost(3)))
                    firstLineConsumed = true
                } else {
                    firstLineConsumed = true
                    add(ContentBlock.Paragraph(trimmed))
                }
            }
        }

        ParsedChapterContent(
            chapterOrder = chapter.order,
            title = chapter.title,
            blocks = blocks,
            plainText = blocks.toNormalizedPlainText(),
        )
    }

    private data class ChapterAnchor(
        val title: String,
        val byteOffset: Long,
        val level: Int,
    )

    private fun scanChapterAnchors(
        file: File,
        charset: Charset,
        chapterRegex: Regex,
        volumeRegex: Regex,
        outAnchors: MutableList<ChapterAnchor>,
    ) {
        val isUtf16Le = charset == Charsets.UTF_16LE
        val isUtf16Be = charset == Charsets.UTF_16BE
        val buffer = ByteArray(64 * 1024)
        val lineBytes = ByteArrayOutputStream(256)

        RandomAccessFile(file, "r").use { raf ->
            var fileOffset = 0L
            var currentLineStart = 0L

            // 跳过文件开头的 BOM 字节
            if (file.length() >= 3 && charset == Charsets.UTF_8) {
                val bom = ByteArray(3)
                raf.readFully(bom)
                if (bom[0] == 0xEF.toByte() && bom[1] == 0xBB.toByte() && bom[2] == 0xBF.toByte()) {
                    fileOffset = 3L
                    currentLineStart = 3L
                } else {
                    raf.seek(0L)
                }
            } else if (file.length() >= 2 && (isUtf16Le || isUtf16Be)) {
                val bom = ByteArray(2)
                raf.readFully(bom)
                val hasBom = (bom[0] == 0xFF.toByte() && bom[1] == 0xFE.toByte()) ||
                    (bom[0] == 0xFE.toByte() && bom[1] == 0xFF.toByte())
                if (hasBom) {
                    fileOffset = 2L
                    currentLineStart = 2L
                } else {
                    raf.seek(0L)
                }
            }

            fun flushLine() {
                if (lineBytes.size() in 1..220) {
                    val decoded = String(lineBytes.toByteArray(), charset).trim()
                    if (decoded.length in 1..60 && chapterRegex.matches(decoded)) {
                        val level = if (volumeRegex.matches(decoded)) 0 else 1
                        outAnchors.add(
                            ChapterAnchor(
                                title = decoded,
                                byteOffset = currentLineStart,
                                level = level,
                            )
                        )
                    }
                }
                lineBytes.reset()
            }

            var hasCarryByte = false
            var carryByte: Byte = 0

            while (true) {
                val read = raf.read(buffer)
                if (read <= 0) break

                if (isUtf16Le || isUtf16Be) {
                    var i = 0
                    // 处理上一个块末尾遗留的单字节，防止 UTF-16 错位乱码
                    if (hasCarryByte) {
                        val b0 = carryByte
                        val b1 = buffer[0]
                        val isLf = if (isUtf16Le) (b0 == 0x0A.toByte() && b1 == 0x00.toByte())
                        else (b0 == 0x00.toByte() && b1 == 0x0A.toByte())
                        if (isLf) {
                            flushLine()
                            currentLineStart = fileOffset + 1
                        } else if (lineBytes.size() < 240) {
                            lineBytes.write(b0.toInt())
                            lineBytes.write(b1.toInt())
                        }
                        hasCarryByte = false
                        i = 1
                    }
                    while (i + 1 < read) {
                        val b0 = buffer[i]
                        val b1 = buffer[i + 1]
                        val isLf = if (isUtf16Le) (b0 == 0x0A.toByte() && b1 == 0x00.toByte())
                        else (b0 == 0x00.toByte() && b1 == 0x0A.toByte())
                        if (isLf) {
                            flushLine()
                            currentLineStart = fileOffset + i + 2
                        } else if (lineBytes.size() < 240) {
                            lineBytes.write(b0.toInt())
                            lineBytes.write(b1.toInt())
                        }
                        i += 2
                    }
                    if (i < read) {
                        carryByte = buffer[i]
                        hasCarryByte = true
                    }
                } else {
                    for (i in 0 until read) {
                        val b = buffer[i]
                        if (b == 0x0A.toByte()) {
                            flushLine()
                            currentLineStart = fileOffset + i + 1
                        } else if (b != 0x0D.toByte() && lineBytes.size() < 240) {
                            lineBytes.write(b.toInt())
                        }
                    }
                }
                fileOffset += read
            }
            flushLine()
        }
    }

    private fun buildChaptersFromAnchors(
        file: File,
        anchors: List<ChapterAnchor>,
        fileLength: Long,
        charset: Charset,
    ): List<ParsedChapterMeta> {
        val result = mutableListOf<ParsedChapterMeta>()
        var order = 0
        val maxSingleChapterBytes = 96L * 1024L
        val isUtf16 = charset == Charsets.UTF_16LE || charset == Charsets.UTF_16BE

        RandomAccessFile(file, "r").use { raf ->
            fun appendRangeWithAutoSplit(baseTitle: String, level: Int, rangeStart: Long, rangeEnd: Long) {
                if (rangeEnd <= rangeStart) return
                if (rangeEnd - rangeStart <= maxSingleChapterBytes) {
                    result.add(
                        ParsedChapterMeta(
                            order = order++,
                            title = baseTitle,
                            level = level,
                            startOffset = rangeStart,
                            endOffset = rangeEnd,
                            wordCount = estimateWordCount(rangeEnd - rangeStart, charset).toInt(),
                        )
                    )
                    return
                }
                var cursor = rangeStart
                var part = 1
                while (cursor < rangeEnd) {
                    var nextEnd = (cursor + maxSingleChapterBytes).coerceAtMost(rangeEnd)
                    if (isUtf16 && nextEnd % 2L != 0L) nextEnd--
                    if (nextEnd < rangeEnd) {
                        raf.seek(nextEnd)
                        val probe = ByteArray(minOf(8192L, rangeEnd - nextEnd).toInt())
                        val read = raf.read(probe)
                        if (read > 0) {
                            nextEnd += findSafeBoundaryAdjustment(probe, read, charset)
                        }
                    }
                    if (nextEnd <= cursor) nextEnd = rangeEnd
                    val title = if (part == 1) baseTitle else "$baseTitle ($part)"
                    result.add(
                        ParsedChapterMeta(
                            order = order++,
                            title = title,
                            level = level,
                            startOffset = cursor,
                            endOffset = nextEnd,
                            wordCount = estimateWordCount(nextEnd - cursor, charset).toInt(),
                        )
                    )
                    cursor = nextEnd
                    part++
                }
            }

            // 如果第一章之前存在较长序言/楔子，自动补为“序章”
            if (anchors.first().byteOffset > 64L) {
                appendRangeWithAutoSplit("序章 / 前言", 0, 0L, anchors.first().byteOffset)
            }

            for (i in anchors.indices) {
                val current = anchors[i]
                val end = if (i + 1 < anchors.size) anchors[i + 1].byteOffset else fileLength
                appendRangeWithAutoSplit(current.title, current.level, current.byteOffset, end)
            }
        }
        return result
    }

    /**
     * 对于无任何章节标题的纯文本，按约 32KB 的换行符边界切分为平滑可读的虚拟章节。
     */
    private fun buildFallbackChunkChapters(
        file: File,
        fileLength: Long,
        charset: Charset,
        chunkSizeBytes: Int,
    ): List<ParsedChapterMeta> {
        if (fileLength == 0L) {
            return listOf(ParsedChapterMeta(order = 0, title = "正文", startOffset = 0L, endOffset = 0L))
        }
        if (fileLength <= chunkSizeBytes) {
            return listOf(
                ParsedChapterMeta(
                    order = 0,
                    title = "正文",
                    startOffset = 0L,
                    endOffset = fileLength,
                    wordCount = estimateWordCount(fileLength, charset).toInt(),
                )
            )
        }

        val chapters = mutableListOf<ParsedChapterMeta>()
        val isUtf16 = charset == Charsets.UTF_16LE || charset == Charsets.UTF_16BE
        var start = 0L
        var order = 0

        RandomAccessFile(file, "r").use { raf ->
            while (start < fileLength) {
                var targetEnd = (start + chunkSizeBytes).coerceAtMost(fileLength)
                if (isUtf16 && targetEnd % 2L != 0L) targetEnd--
                if (targetEnd < fileLength) {
                    // 向后寻找最近的换行符（最多 16KB），避免在无换行的超长段落中间劈断多字节中文字符
                    raf.seek(targetEnd)
                    val probe = ByteArray(minOf(16384L, fileLength - targetEnd).toInt())
                    val read = raf.read(probe)
                    if (read > 0) {
                        targetEnd += findSafeBoundaryAdjustment(probe, read, charset)
                    }
                }
                if (targetEnd <= start) targetEnd = fileLength
                chapters.add(
                    ParsedChapterMeta(
                        order = order,
                        title = "第 ${order + 1} 部分",
                        level = 1,
                        startOffset = start,
                        endOffset = targetEnd,
                        wordCount = estimateWordCount(targetEnd - start, charset).toInt(),
                    )
                )
                order++
                start = targetEnd
            }
        }
        return chapters
    }

    /**
     * 计算无换行超大章切分时的多字节字符安全边界增量，兼容 UTF-8 与 GB18030/GBK/Big5。
     */
    private fun findSafeBoundaryAdjustment(probe: ByteArray, read: Int, charset: Charset): Int {
        val nlIndex = findNewlineOffset(probe, read, charset)
        if (nlIndex >= 0) return nlIndex
        if (charset == Charsets.UTF_8) {
            var skip = 0
            while (skip < read && skip < 4 && (probe[skip].toInt() and 0xC0) == 0x80) {
                skip++
            }
            return skip
        }
        val name = charset.name()
        if (name.equals("GB18030", ignoreCase = true) ||
            name.equals("GBK", ignoreCase = true) ||
            name.equals("Big5", ignoreCase = true)
        ) {
            var safeSkip = 0
            while (safeSkip < read && safeSkip < 128 && (probe[safeSkip].toInt() and 0x80) != 0) {
                safeSkip++
            }
            if (safeSkip < read && (probe[safeSkip].toInt() and 0x80) == 0) {
                return safeSkip + 1
            }
        }
        return 0
    }

    private fun findNewlineOffset(probe: ByteArray, length: Int, charset: Charset): Int {
        if (charset == Charsets.UTF_16LE) {
            var i = 0
            while (i + 1 < length) {
                if (probe[i] == 0x0A.toByte() && probe[i + 1] == 0x00.toByte()) return i + 2
                i += 2
            }
            return -1
        }
        if (charset == Charsets.UTF_16BE) {
            var i = 0
            while (i + 1 < length) {
                if (probe[i] == 0x00.toByte() && probe[i + 1] == 0x0A.toByte()) return i + 2
                i += 2
            }
            return -1
        }
        for (i in 0 until length) {
            if (probe[i] == 0x0A.toByte()) return i + 1
        }
        return -1
    }

    private fun estimateWordCount(byteLength: Long, charset: Charset): Long {
        val bytesPerChar = when (charset) {
            Charsets.UTF_8 -> 2.7
            Charsets.UTF_16LE, Charsets.UTF_16BE -> 2.0
            else -> 1.9
        }
        return (byteLength / bytesPerChar).toLong().coerceAtLeast(1L)
    }

    private fun formatFileSize(bytes: Long): String = when {
        bytes < 1024 -> "${bytes} B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    }

    private fun buildChapterRegex(customRegex: String?): Regex {
        if (!customRegex.isNullOrBlank()) {
            runCatching { return Regex(customRegex) }
        }
        return DEFAULT_CHAPTER_REGEX
    }

    companion object {
        val DEFAULT_CHAPTER_REGEX = Regex(
            pattern = "^(?:第[零一二三四五六七八九十百千万两〇0-9]{1,9}[章节回卷集部篇幕折].*|" +
                "卷[零一二三四五六七八九十百千万0-9]{1,6}(?:\\s+.*)?|" +
                "(?:序章|序言|前言|楔子|引子|尾声|后记|番外|终章)(?:[\\s：:·\\-].*)?|" +
                "(?:Chapter|CHAPTER|Part|PART|Prologue|Epilogue)\\s+[0-9IVXLC]+.*|" +
                "[0-9]{1,4}[\\.、\\s]\\s*[^0-9\\s].{0,32})$"
        )

        private val VOLUME_REGEX = Regex(
            pattern = "^(?:第[零一二三四五六七八九十百千万两〇0-9]{1,6}[卷部集]|卷[零一二三四五六七八九十0-9]{1,6}|(?:Part|PART)\\s+).*$"
        )
    }
}

package com.luminareader.core.parser.fixed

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
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.ZipFile

/**
 * XPS / OXPS 容器解析器：
 * XPS 本质为 Open Packaging Conventions ZIP，解析 `.fpage` 中的 `<Glyphs UnicodeString>` 提取重排正文。
 */
class XpsBookParser : BookParser {

    override val supportedFormats: Set<BookFormat> = setOf(BookFormat.XPS)

    override suspend fun parseMetadata(
        file: File,
        cacheDir: File,
        options: ParseOptions,
    ): ParsedBookMetadata = withContext(Dispatchers.IO) {
        ZipFile(file).use { zip ->
            val pageEntries = mutableListOf<String>()
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val name = entries.nextElement().name
                if (name.endsWith(".fpage", ignoreCase = true)) {
                    pageEntries.add(name)
                }
            }
            pageEntries.sortWith(NaturalPathComparator)

            val chapters = pageEntries.mapIndexed { idx, path ->
                ParsedChapterMeta(
                    order = idx,
                    title = "第 ${idx + 1} 页",
                    level = 1,
                    href = path,
                    wordCount = 300,
                )
            }.ifEmpty {
                listOf(ParsedChapterMeta(order = 0, title = "第 1 页", level = 1))
            }

            ParsedBookMetadata(
                title = file.nameWithoutExtension.ifBlank { "未命名 XPS" },
                author = "XPS 文档",
                description = "共 ${chapters.size} 页 · 支持文本重排提取",
                format = BookFormat.XPS,
                encoding = "UTF-8",
                chapters = chapters,
                totalPages = chapters.size,
            )
        }
    }

    override suspend fun loadChapterContent(
        file: File,
        chapter: ParsedChapterMeta,
        encoding: String,
        cacheDir: File,
    ): ParsedChapterContent = withContext(Dispatchers.IO) {
        val href = chapter.href ?: return@withContext ParsedChapterContent(
            chapterOrder = chapter.order,
            title = chapter.title,
            blocks = emptyList(),
            plainText = "",
        )
        ZipFile(file).use { zip ->
            val entry = zip.getEntry(href)
            val xml = entry?.let { zip.getInputStream(it).bufferedReader(Charsets.UTF_8).use { r -> r.readText() } }
                .orEmpty()
            val doc = Jsoup.parse(xml, "", Parser.xmlParser())
            val lines = doc.select("Glyphs")
                .mapNotNull { it.attr("UnicodeString").trim().takeIf { s -> s.isNotEmpty() } }
            val blocks = if (lines.isNotEmpty()) {
                listOf(ContentBlock.Paragraph(lines.joinToString(" ")))
            } else {
                listOf(ContentBlock.Paragraph("该 XPS 页面未包含可提取字形文本。"))
            }
            ParsedChapterContent(
                chapterOrder = chapter.order,
                title = chapter.title,
                blocks = blocks,
                plainText = blocks.toNormalizedPlainText(),
            )
        }
    }
}

/**
 * DJVU（IFF85 `AT&TFORM` 容器）解析器：
 * 解析单页 `DJVU` 与多页 `DJVM` 块索引并支持读取内嵌 `TXTa` 隐藏文本层。
 */
class DjvuBookParser : BookParser {

    override val supportedFormats: Set<BookFormat> = setOf(BookFormat.DJVU)

    override suspend fun parseMetadata(
        file: File,
        cacheDir: File,
        options: ParseOptions,
    ): ParsedBookMetadata = withContext(Dispatchers.IO) {
        val pageCount = countDjvuPages(file).coerceAtLeast(1)
        val chapters = (0 until pageCount).map { idx ->
            ParsedChapterMeta(
                order = idx,
                title = "第 ${idx + 1} 页",
                level = 1,
                href = idx.toString(),
                wordCount = 300,
            )
        }
        ParsedBookMetadata(
            title = file.nameWithoutExtension.ifBlank { "未命名 DJVU" },
            author = "DJVU 文档",
            description = "IFF85 DjVu 文档 · 共 $pageCount 页",
            format = BookFormat.DJVU,
            encoding = "DJVU",
            chapters = chapters,
            totalPages = pageCount,
        )
    }

    override suspend fun loadChapterContent(
        file: File,
        chapter: ParsedChapterMeta,
        encoding: String,
        cacheDir: File,
    ): ParsedChapterContent = withContext(Dispatchers.IO) {
        val chunks = extractPlainTextChunks(file)
        val extracted = chunks.getOrNull(chapter.order)
            ?: if (chunks.size == 1 && chapter.order == 0) chunks.first() else ""
        val blocks = if (extracted.isNotBlank()) {
            listOf(ContentBlock.Paragraph(extracted))
        } else {
            listOf(
                ContentBlock.Paragraph(
                    "已识别 DJVU 容器（第 ${chapter.order + 1} 页），该页无内嵌 TXTa 文本层。"
                )
            )
        }
        ParsedChapterContent(
            chapterOrder = chapter.order,
            title = chapter.title,
            blocks = blocks,
            plainText = blocks.toNormalizedPlainText(),
        )
    }

    private fun countDjvuPages(file: File): Int = runCatching {
        val bytes = ByteArray(minOf(file.length(), 1024L * 1024L).toInt())
        RandomAccessFile(file, "r").use { it.readFully(bytes) }
        val marker = "INFO".toByteArray(Charsets.US_ASCII)
        var count = 0
        var i = 0
        while (i <= bytes.size - 4) {
            if (bytes[i] == marker[0] && bytes[i + 1] == marker[1] &&
                bytes[i + 2] == marker[2] && bytes[i + 3] == marker[3]
            ) {
                count++
                i += 4
            } else {
                i++
            }
        }
        count
    }.getOrDefault(1)

    private fun extractPlainTextChunks(file: File): List<String> = runCatching {
        if (file.length() > 4 * 1024 * 1024L) return emptyList()
        val raw = file.readBytes()
        val marker = "TXTa".toByteArray(Charsets.US_ASCII)
        val chunks = mutableListOf<String>()
        var i = 0
        while (i <= raw.size - 8) {
            if (raw[i] == marker[0] && raw[i + 1] == marker[1] &&
                raw[i + 2] == marker[2] && raw[i + 3] == marker[3]
            ) {
                val chunkLen = ((raw[i + 4].toInt() and 0xFF) shl 24) or
                    ((raw[i + 5].toInt() and 0xFF) shl 16) or
                    ((raw[i + 6].toInt() and 0xFF) shl 8) or
                    (raw[i + 7].toInt() and 0xFF)
                if (chunkLen in 4..(raw.size - i - 8)) {
                    val textLen = ((raw[i + 8].toInt() and 0xFF) shl 16) or
                        ((raw[i + 9].toInt() and 0xFF) shl 8) or
                        (raw[i + 10].toInt() and 0xFF)
                    val safeLen = textLen.coerceIn(0, chunkLen - 3)
                    if (safeLen > 0) {
                        val decoded = String(raw, i + 11, safeLen, Charsets.UTF_8).trim()
                        if (decoded.isNotEmpty()) chunks.add(decoded)
                    }
                    i += 8 + chunkLen
                    continue
                }
            }
            i++
        }
        chunks
    }.getOrDefault(emptyList())
}

/**
 * 零堆分配自然路径比较器（双指针扫描：数字段按去前导零后的长度 + 字典序比较，字符段忽略大小写比较），
 * 彻底消除旧版排序千页漫画时每次比较创建 Regex / List / BigInteger 的 GC 抖动。
 */
internal object NaturalPathComparator : Comparator<String> {
    override fun compare(a: String, b: String): Int {
        var ia = 0
        var ib = 0
        val lenA = a.length
        val lenB = b.length
        while (ia < lenA && ib < lenB) {
            val ca = a[ia]
            val cb = b[ib]
            if (ca.isDigit() && cb.isDigit()) {
                val startA = ia
                val startB = ib
                while (ia < lenA && a[ia].isDigit()) ia++
                while (ib < lenB && b[ib].isDigit()) ib++

                var nzA = startA
                while (nzA < ia - 1 && a[nzA] == '0') nzA++
                var nzB = startB
                while (nzB < ib - 1 && b[nzB] == '0') nzB++

                val sigLenA = ia - nzA
                val sigLenB = ib - nzB
                if (sigLenA != sigLenB) return sigLenA.compareTo(sigLenB)

                for (k in 0 until sigLenA) {
                    val diff = a[nzA + k].compareTo(b[nzB + k])
                    if (diff != 0) return diff
                }
                // 数值相等时（如 01 vs 1），按原始位数稳定排序避免非传递性
                val rawLenDiff = (ia - startA).compareTo(ib - startB)
                if (rawLenDiff != 0) return rawLenDiff
            } else {
                val diff = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (diff != 0) return diff
                ia++
                ib++
            }
        }
        return (lenA - ia).compareTo(lenB - ib)
    }
}

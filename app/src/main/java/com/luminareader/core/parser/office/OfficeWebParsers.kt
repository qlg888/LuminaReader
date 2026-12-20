package com.luminareader.core.parser.office

import android.util.LruCache
import com.luminareader.core.model.BookFormat
import com.luminareader.core.parser.BookParser
import com.luminareader.core.parser.ContentBlock
import com.luminareader.core.parser.ParseOptions
import com.luminareader.core.parser.ParsedBookMetadata
import com.luminareader.core.parser.ParsedChapterContent
import com.luminareader.core.parser.ParsedChapterMeta
import com.luminareader.core.parser.toNormalizedPlainText
import com.luminareader.core.parser.txt.TextCharsetDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.commonmark.node.AbstractVisitor
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.ListItem
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.Text
import org.commonmark.node.ThematicBreak
import org.commonmark.parser.Parser as CommonMarkParser
import org.jsoup.Jsoup
import org.jsoup.parser.Parser as JsoupXmlParser
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.Charset
import java.util.zip.ZipFile

private data class StructuredSection(
    val title: String,
    val level: Int,
    val blocks: List<ContentBlock>,
)

/**
 * 1. DOCX (OOXML) 解析器：
 * 解析 `docProps/core.xml` 元数据、`word/document.xml` 标题样式（Heading1/2/3）与段落结构。
 */
class DocxBookParser : BookParser {

    override val supportedFormats: Set<BookFormat> = setOf(BookFormat.DOCX)

    private val sectionsCache = object : LruCache<String, List<StructuredSection>>(4) {}

    override suspend fun parseMetadata(
        file: File,
        cacheDir: File,
        options: ParseOptions,
    ): ParsedBookMetadata = withContext(Dispatchers.IO) {
        ZipFile(file).use { zip ->
            val coreXml = zip.getEntry("docProps/core.xml")
                ?.let { zip.getInputStream(it).bufferedReader(Charsets.UTF_8).use { r -> r.readText() } }
            val coreDoc = coreXml?.let { Jsoup.parse(it, "", JsoupXmlParser.xmlParser()) }
            val title = coreDoc?.selectFirst("dc|title, title")?.text()?.trim()
                ?.takeIf { it.isNotBlank() } ?: file.nameWithoutExtension
            val author = coreDoc?.selectFirst("dc|creator, creator")?.text()?.trim()
                ?.takeIf { it.isNotBlank() } ?: "Word 文档"

            val sections = parseDocxSections(zip, title)
            sectionsCache.put("${file.absolutePath}_${file.lastModified()}", sections)
            val chapters = sections.mapIndexed { idx, sec ->
                ParsedChapterMeta(
                    order = idx,
                    title = sec.title,
                    level = sec.level,
                    href = idx.toString(),
                    wordCount = sec.blocks.toNormalizedPlainText().length,
                )
            }

            ParsedBookMetadata(
                title = title,
                author = author,
                description = "DOCX 文档 · ${chapters.size} 个章节",
                format = BookFormat.DOCX,
                encoding = "UTF-8",
                chapters = chapters,
                totalWords = chapters.sumOf { it.wordCount.toLong() },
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
        val cacheKey = "${file.absolutePath}_${file.lastModified()}"
        val sections = sectionsCache.get(cacheKey) ?: ZipFile(file).use { zip ->
            parseDocxSections(zip, file.nameWithoutExtension).also {
                if (it.isNotEmpty()) sectionsCache.put(cacheKey, it)
            }
        }
        val blocks = sections.getOrNull(chapter.order)?.blocks.orEmpty()
        ParsedChapterContent(
            chapterOrder = chapter.order,
            title = chapter.title,
            blocks = blocks,
            plainText = blocks.toNormalizedPlainText(),
        )
    }

    private fun parseDocxSections(zip: ZipFile, fallbackTitle: String): List<StructuredSection> {
        val docEntry = zip.getEntry("word/document.xml")
            ?: return listOf(StructuredSection(fallbackTitle, 0, emptyList()))
        val xml = zip.getInputStream(docEntry).bufferedReader(Charsets.UTF_8).use { it.readText() }
        val doc = Jsoup.parse(xml, "", JsoupXmlParser.xmlParser())

        val sections = mutableListOf<StructuredSection>()
        var currentTitle = fallbackTitle
        var currentLevel = 0
        var currentBlocks = mutableListOf<ContentBlock>()

        fun flush() {
            if (currentBlocks.isNotEmpty()) {
                sections.add(StructuredSection(currentTitle, currentLevel, currentBlocks.toList()))
                currentBlocks = mutableListOf()
            }
        }

        doc.select("w|p, p").forEach { para ->
            val styleVal = para.selectFirst("w|pStyle, pStyle")?.attr("w:val")
                ?.ifBlank { para.selectFirst("w|pStyle, pStyle")?.attr("val") }
                .orEmpty()
            val text = para.select("w|t, t").joinToString("") { it.wholeText() }.trim()
            if (text.isEmpty()) return@forEach

            val headingLevel = when {
                styleVal.startsWith("Heading1", ignoreCase = true) || styleVal == "1" -> 1
                styleVal.startsWith("Heading2", ignoreCase = true) || styleVal == "2" -> 2
                styleVal.startsWith("Heading3", ignoreCase = true) || styleVal == "3" -> 3
                else -> 0
            }

            if (headingLevel > 0) {
                flush()
                currentTitle = text
                currentLevel = (headingLevel - 1).coerceIn(0, 2)
                currentBlocks.add(ContentBlock.Heading(text, level = headingLevel))
            } else {
                currentBlocks.add(ContentBlock.Paragraph(text))
            }
        }
        flush()

        return sections.ifEmpty {
            listOf(StructuredSection(fallbackTitle, 0, listOf(ContentBlock.Paragraph("空白 DOCX 文档"))))
        }
    }
}

/**
 * 2. RTF 富文本文档状态机解析器：
 * 支持 `\'hh` 十六进制多字节中文解码（GB18030）、`\uN` Unicode 转义与元数据组自动跳过。
 */
class RtfBookParser : BookParser {

    override val supportedFormats: Set<BookFormat> = setOf(BookFormat.RTF)

    override suspend fun parseMetadata(
        file: File,
        cacheDir: File,
        options: ParseOptions,
    ): ParsedBookMetadata = withContext(Dispatchers.IO) {
        val paragraphs = parseRtfParagraphs(file.readText(Charsets.ISO_8859_1))
        val words = paragraphs.sumOf { it.length }
        val chapters = listOf(
            ParsedChapterMeta(
                order = 0,
                title = file.nameWithoutExtension.ifBlank { "RTF 文档" },
                level = 0,
                href = "0",
                wordCount = words,
            )
        )
        ParsedBookMetadata(
            title = file.nameWithoutExtension.ifBlank { "未命名 RTF" },
            author = "RTF 文档",
            description = "富文本 RTF · 约 $words 字",
            format = BookFormat.RTF,
            encoding = "RTF",
            chapters = chapters,
            totalWords = words.toLong(),
            totalPages = 1,
        )
    }

    override suspend fun loadChapterContent(
        file: File,
        chapter: ParsedChapterMeta,
        encoding: String,
        cacheDir: File,
    ): ParsedChapterContent = withContext(Dispatchers.IO) {
        val paragraphs = parseRtfParagraphs(file.readText(Charsets.ISO_8859_1))
        val blocks = paragraphs.map { ContentBlock.Paragraph(it) }
        ParsedChapterContent(
            chapterOrder = chapter.order,
            title = chapter.title,
            blocks = blocks,
            plainText = blocks.toNormalizedPlainText(),
        )
    }

    private fun parseRtfParagraphs(rtf: String): List<String> {
        // 识别 RTF 头部 \ansicpgXXXX 字符集声明，兼容 UTF-8 / Big5 / Windows-1252 / GB18030
        val detectedCharset = resolveRtfCharset(rtf)
        val out = StringBuilder()
        val hexBuf = ByteArrayOutputStream()
        var depth = 0
        var skipDepth = Int.MAX_VALUE
        var i = 0

        fun flushHex() {
            if (hexBuf.size() > 0) {
                out.append(String(hexBuf.toByteArray(), detectedCharset))
                hexBuf.reset()
            }
        }

        while (i < rtf.length) {
            val ch = rtf[i]
            when (ch) {
                '{' -> {
                    flushHex()
                    depth++
                    i++
                }
                '}' -> {
                    flushHex()
                    if (depth == skipDepth) skipDepth = Int.MAX_VALUE
                    depth--
                    i++
                }
                '\\' -> {
                    i++
                    if (i >= rtf.length) break
                    val next = rtf[i]
                    if (next == '\'' && i + 2 < rtf.length) {
                        val hex = rtf.substring(i + 1, i + 3).toIntOrNull(16)
                        if (hex != null && depth < skipDepth) {
                            hexBuf.write(hex)
                        }
                        i += 3
                    } else if (next == '\\' || next == '{' || next == '}') {
                        flushHex()
                        if (depth < skipDepth) out.append(next)
                        i++
                    } else if (next == '*') {
                        flushHex()
                        if (skipDepth == Int.MAX_VALUE) skipDepth = depth
                        i++
                    } else if (next == '\n' || next == '\r') {
                        flushHex()
                        if (depth < skipDepth) out.append('\n')
                        i++
                    } else {
                        flushHex()
                        val wordStart = i
                        while (i < rtf.length && rtf[i].isLetter()) i++
                        val word = rtf.substring(wordStart, i)
                        val numStart = i
                        if (i < rtf.length && (rtf[i] == '-' || rtf[i].isDigit())) {
                            i++
                            while (i < rtf.length && rtf[i].isDigit()) i++
                        }
                        val param = rtf.substring(numStart, i).toIntOrNull()
                        if (i < rtf.length && rtf[i] == ' ') i++

                        if (word in IGNORED_RTF_GROUPS && skipDepth == Int.MAX_VALUE) {
                            skipDepth = depth
                        } else if (depth < skipDepth) {
                            when (word) {
                                "par", "line" -> out.append('\n')
                                "tab" -> out.append("    ")
                                "u" -> if (param != null) {
                                    val codePoint = if (param < 0) param + 65536 else param
                                    out.append(codePoint.toChar())
                                    // 跳过 \uN 后的占位替代字符（如 ?）
                                    if (i < rtf.length && rtf[i] != '\\' && rtf[i] != '{' && rtf[i] != '}') i++
                                }
                            }
                        }
                    }
                }
                '\r', '\n' -> i++
                else -> {
                    flushHex()
                    if (depth < skipDepth) out.append(ch)
                    i++
                }
            }
        }
        flushHex()
        return out.toString().split('\n').map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun resolveRtfCharset(rtf: String): Charset {
        val header = rtf.take(512)
        val codePage = Regex("\\\\ansicpg(\\d+)").find(header)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val name = when (codePage) {
            65001 -> "UTF-8"
            950 -> "Big5"
            932 -> "Shift_JIS"
            1252 -> "windows-1252"
            else -> "GB18030"
        }
        return runCatching { Charset.forName(name) }.getOrDefault(Charsets.UTF_8)
    }

    companion object {
        private val IGNORED_RTF_GROUPS = setOf(
            "fonttbl", "colortbl", "stylesheet", "info", "pict", "header", "footer", "listtable"
        )
    }
}

/**
 * 3. HTML / XHTML 网页文档解析器：基于 Jsoup 按标题层级切分章节并清洗脚本/样式噪音。
 */
class HtmlBookParser : BookParser {

    override val supportedFormats: Set<BookFormat> = setOf(BookFormat.HTML)

    private val sectionsCache = object : LruCache<String, List<StructuredSection>>(4) {}

    override suspend fun parseMetadata(
        file: File,
        cacheDir: File,
        options: ParseOptions,
    ): ParsedBookMetadata = withContext(Dispatchers.IO) {
        val charset = TextCharsetDetector.detect(file)
        val html = file.readText(charset)
        val doc = Jsoup.parse(html)
        val title = doc.title().trim().ifBlank { file.nameWithoutExtension }
        val sections = parseHtmlSections(html, title)
        sectionsCache.put("${file.absolutePath}_${file.lastModified()}", sections)
        val chapters = sections.mapIndexed { idx, sec ->
            ParsedChapterMeta(
                order = idx,
                title = sec.title,
                level = sec.level,
                href = idx.toString(),
                wordCount = sec.blocks.toNormalizedPlainText().length,
            )
        }
        ParsedBookMetadata(
            title = title,
            author = doc.selectFirst("meta[name=author]")?.attr("content")?.trim()?.ifBlank { "网页文档" } ?: "网页文档",
            description = "HTML 文档 · ${chapters.size} 节",
            format = BookFormat.HTML,
            encoding = charset.name(),
            chapters = chapters,
            totalWords = chapters.sumOf { it.wordCount.toLong() },
            totalPages = chapters.size,
        )
    }

    override suspend fun loadChapterContent(
        file: File,
        chapter: ParsedChapterMeta,
        encoding: String,
        cacheDir: File,
    ): ParsedChapterContent = withContext(Dispatchers.IO) {
        val cacheKey = "${file.absolutePath}_${file.lastModified()}"
        val sections = sectionsCache.get(cacheKey) ?: run {
            val charset = runCatching { Charset.forName(encoding) }.getOrDefault(Charsets.UTF_8)
            parseHtmlSections(file.readText(charset), file.nameWithoutExtension).also {
                if (it.isNotEmpty()) sectionsCache.put(cacheKey, it)
            }
        }
        val blocks = sections.getOrNull(chapter.order)?.blocks.orEmpty()
        ParsedChapterContent(
            chapterOrder = chapter.order,
            title = chapter.title,
            blocks = blocks,
            plainText = blocks.toNormalizedPlainText(),
        )
    }

    private fun parseHtmlSections(html: String, fallbackTitle: String): List<StructuredSection> {
        val doc = Jsoup.parse(html)
        doc.select("script, style, nav, footer, noscript").remove()
        val sections = mutableListOf<StructuredSection>()
        var currentTitle = fallbackTitle
        var currentLevel = 0
        var currentBlocks = mutableListOf<ContentBlock>()

        fun flush() {
            if (currentBlocks.isNotEmpty()) {
                sections.add(StructuredSection(currentTitle, currentLevel, currentBlocks.toList()))
                currentBlocks = mutableListOf()
            }
        }

        doc.body().select("h1, h2, h3, p, blockquote, pre, li").forEach { el ->
            val tag = el.tagName().lowercase()
            // 跳过位于 blockquote / pre / li 内部的嵌套段落，防止重复渲染同一句正文
            if (tag == "p" && el.parents().any { it.tagName().lowercase() in setOf("blockquote", "pre", "li") }) {
                return@forEach
            }
            when (tag) {
                "h1", "h2", "h3" -> {
                    val t = el.text().trim()
                    if (t.isNotEmpty()) {
                        flush()
                        currentTitle = t
                        currentLevel = (tag.drop(1).toIntOrNull()?.minus(1) ?: 0).coerceIn(0, 2)
                        currentBlocks.add(ContentBlock.Heading(t, level = currentLevel + 1))
                    }
                }
                "blockquote" -> el.text().trim().takeIf { it.isNotEmpty() }?.let { currentBlocks.add(ContentBlock.Quote(it)) }
                "pre" -> el.wholeText().trimEnd().takeIf { it.isNotBlank() }?.let { currentBlocks.add(ContentBlock.CodeBlock(it)) }
                "li" -> el.text().trim().takeIf { it.isNotEmpty() }?.let { currentBlocks.add(ContentBlock.Paragraph("• $it")) }
                else -> el.text().trim().takeIf { it.isNotEmpty() }?.let { currentBlocks.add(ContentBlock.Paragraph(it)) }
            }
        }
        flush()

        return sections.ifEmpty {
            val plain = doc.text().trim()
            listOf(StructuredSection(fallbackTitle, 0, listOf(ContentBlock.Paragraph(plain))))
        }
    }
}

/**
 * 4. Markdown (`.md`) 解析器：基于 CommonMark AST 按标题切分多级目录，完整保留引用、列表项与代码块。
 */
class MarkdownBookParser : BookParser {

    override val supportedFormats: Set<BookFormat> = setOf(BookFormat.MD)

    private val mdParser: CommonMarkParser = CommonMarkParser.builder().build()
    private val sectionsCache = object : LruCache<String, List<StructuredSection>>(4) {}

    override suspend fun parseMetadata(
        file: File,
        cacheDir: File,
        options: ParseOptions,
    ): ParsedBookMetadata = withContext(Dispatchers.IO) {
        val charset = TextCharsetDetector.detect(file)
        val sections = parseMarkdownSections(file.readText(charset), file.nameWithoutExtension)
        sectionsCache.put("${file.absolutePath}_${file.lastModified()}", sections)
        val chapters = sections.mapIndexed { idx, sec ->
            ParsedChapterMeta(
                order = idx,
                title = sec.title,
                level = sec.level,
                href = idx.toString(),
                wordCount = sec.blocks.toNormalizedPlainText().length,
            )
        }
        val title = sections.firstOrNull()?.title?.takeIf { it.isNotBlank() } ?: file.nameWithoutExtension
        ParsedBookMetadata(
            title = title,
            author = "Markdown 文档",
            description = "CommonMark AST 解析 · ${chapters.size} 节",
            format = BookFormat.MD,
            encoding = charset.name(),
            chapters = chapters,
            totalWords = chapters.sumOf { it.wordCount.toLong() },
            totalPages = chapters.size,
        )
    }

    override suspend fun loadChapterContent(
        file: File,
        chapter: ParsedChapterMeta,
        encoding: String,
        cacheDir: File,
    ): ParsedChapterContent = withContext(Dispatchers.IO) {
        val cacheKey = "${file.absolutePath}_${file.lastModified()}"
        val sections = sectionsCache.get(cacheKey) ?: run {
            val charset = runCatching { Charset.forName(encoding) }.getOrDefault(Charsets.UTF_8)
            parseMarkdownSections(file.readText(charset), file.nameWithoutExtension).also {
                if (it.isNotEmpty()) sectionsCache.put(cacheKey, it)
            }
        }
        val blocks = sections.getOrNull(chapter.order)?.blocks.orEmpty()
        ParsedChapterContent(
            chapterOrder = chapter.order,
            title = chapter.title,
            blocks = blocks,
            plainText = blocks.toNormalizedPlainText(),
        )
    }

    private fun parseMarkdownSections(markdown: String, fallbackTitle: String): List<StructuredSection> {
        val root = mdParser.parse(markdown)
        val sections = mutableListOf<StructuredSection>()
        var currentTitle = fallbackTitle
        var currentLevel = 0
        var currentBlocks = mutableListOf<ContentBlock>()

        fun flush() {
            if (currentBlocks.isNotEmpty()) {
                sections.add(StructuredSection(currentTitle, currentLevel, currentBlocks.toList()))
                currentBlocks = mutableListOf()
            }
        }

        fun extractNodeText(node: org.commonmark.node.Node): String {
            val sb = StringBuilder()
            node.accept(object : AbstractVisitor() {
                override fun visit(text: Text) { sb.append(text.literal) }
                override fun visit(code: Code) { sb.append('`').append(code.literal).append('`') }
                override fun visit(softLineBreak: SoftLineBreak) { sb.append(' ') }
                override fun visit(hardLineBreak: HardLineBreak) { sb.append('\n') }
            })
            return sb.toString().trim()
        }

        var child = root.firstChild
        while (child != null) {
            when (child) {
                is Heading -> {
                    val headingText = extractNodeText(child)
                    if (headingText.isNotEmpty()) {
                        flush()
                        currentTitle = headingText
                        currentLevel = (child.level - 1).coerceIn(0, 2)
                        currentBlocks.add(ContentBlock.Heading(headingText, level = child.level))
                    }
                }
                is Paragraph -> {
                    val text = extractNodeText(child)
                    if (text.isNotEmpty()) currentBlocks.add(ContentBlock.Paragraph(text))
                }
                is BlockQuote -> {
                    val text = extractNodeText(child)
                    if (text.isNotEmpty()) currentBlocks.add(ContentBlock.Quote(text))
                }
                is BulletList -> {
                    var item = child.firstChild
                    while (item != null) {
                        if (item is ListItem) {
                            val t = extractNodeText(item)
                            if (t.isNotEmpty()) currentBlocks.add(ContentBlock.Paragraph("• $t"))
                        }
                        item = item.next
                    }
                }
                is OrderedList -> {
                    var num = child.markerStartNumber ?: 1
                    var item = child.firstChild
                    while (item != null) {
                        if (item is ListItem) {
                            val t = extractNodeText(item)
                            if (t.isNotEmpty()) currentBlocks.add(ContentBlock.Paragraph("${num++}. $t"))
                        }
                        item = item.next
                    }
                }
                is FencedCodeBlock -> {
                    currentBlocks.add(ContentBlock.CodeBlock(child.literal, child.info))
                }
                is IndentedCodeBlock -> {
                    currentBlocks.add(ContentBlock.CodeBlock(child.literal))
                }
                is ThematicBreak -> {
                    currentBlocks.add(ContentBlock.Divider)
                }
                else -> {
                    val text = extractNodeText(child)
                    if (text.isNotEmpty()) currentBlocks.add(ContentBlock.Paragraph(text))
                }
            }
            child = child.next
        }
        flush()

        return sections.ifEmpty {
            listOf(StructuredSection(fallbackTitle, 0, listOf(ContentBlock.Paragraph(markdown.trim()))))
        }
    }
}

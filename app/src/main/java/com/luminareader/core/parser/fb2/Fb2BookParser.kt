package com.luminareader.core.parser.fb2

import android.util.Base64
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
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.io.File

/**
 * FictionBook 2 (`.fb2`) 完整 XML 解析器：
 * - 提取 title-info 元数据与 `<binary>` Base64 封面/内嵌插图
 * - 递归还原 `<body><section>` 多级目录结构
 */
class Fb2BookParser : BookParser {

    override val supportedFormats: Set<BookFormat> = setOf(BookFormat.FB2)

    override suspend fun parseMetadata(
        file: File,
        cacheDir: File,
        options: ParseOptions,
    ): ParsedBookMetadata = withContext(Dispatchers.IO) {
        val charset = TextCharsetDetector.detect(file)
        val doc = Jsoup.parse(file.readText(charset), "", Parser.xmlParser())
        val titleInfo = doc.selectFirst("description > title-info")
        val title = titleInfo?.selectFirst("book-title")?.text()?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: file.nameWithoutExtension

        val author = titleInfo?.select("author")?.joinToString(" / ") { a ->
            listOfNotNull(
                a.selectFirst("first-name")?.text()?.trim(),
                a.selectFirst("middle-name")?.text()?.trim(),
                a.selectFirst("last-name")?.text()?.trim(),
            ).filter { it.isNotEmpty() }.joinToString(" ")
        }?.ifBlank { "未知作者" } ?: "未知作者"

        val description = titleInfo?.selectFirst("annotation")?.text()?.trim().orEmpty()

        // 提取封面 Base64 binary
        val coverHref = titleInfo?.selectFirst("coverpage > image")
            ?.let { it.attr("l:href").ifBlank { it.attr("xlink:href") } }
            ?.removePrefix("#")
        val coverPath = coverHref?.let { id ->
            extractBinaryImage(doc, id, File(cacheDir, "covers"), "fb2_${file.absolutePath.hashCode()}_cover")
        }

        val chapters = mutableListOf<ParsedChapterMeta>()
        val body = doc.selectFirst("body")
        if (body != null) {
            collectSections(body, level = 0, out = chapters)
        }
        if (chapters.isEmpty()) {
            chapters.add(ParsedChapterMeta(order = 0, title = title, level = 0, href = "0"))
        }

        ParsedBookMetadata(
            title = title,
            author = author,
            description = description,
            format = BookFormat.FB2,
            encoding = charset.name(),
            coverPath = coverPath,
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
        val charset = TextCharsetDetector.detect(file)
        val doc = Jsoup.parse(file.readText(charset), "", Parser.xmlParser())
        val allSections = mutableListOf<Element>()
        doc.selectFirst("body")?.let { collectSectionElements(it, allSections) }
        val target = allSections.getOrNull(chapter.order) ?: doc.selectFirst("body")

        val imgDir = File(cacheDir, "fb2_images/${file.absolutePath.hashCode()}")
        val blocks = mutableListOf<ContentBlock>()

        target?.children()?.forEach { child ->
            when (child.tagName().lowercase()) {
                "title" -> {
                    val t = child.text().trim()
                    if (t.isNotEmpty()) blocks.add(ContentBlock.Heading(t, level = 1))
                }
                "subtitle" -> {
                    val t = child.text().trim()
                    if (t.isNotEmpty()) blocks.add(ContentBlock.Heading(t, level = 2))
                }
                "p" -> {
                    val t = child.text().trim()
                    if (t.isNotEmpty()) blocks.add(ContentBlock.Paragraph(t))
                }
                "cite", "epigraph", "poem" -> {
                    val t = child.text().trim()
                    if (t.isNotEmpty()) blocks.add(ContentBlock.Quote(t))
                }
                "image" -> {
                    val id = child.attr("l:href").ifBlank { child.attr("xlink:href") }.removePrefix("#")
                    if (id.isNotBlank()) {
                        extractBinaryImage(doc, id, imgDir, "img_${id.hashCode()}")?.let { path ->
                            blocks.add(ContentBlock.Image(localPath = path))
                        }
                    }
                }
                "empty-line" -> blocks.add(ContentBlock.Divider)
            }
        }

        ParsedChapterContent(
            chapterOrder = chapter.order,
            title = chapter.title,
            blocks = blocks,
            plainText = blocks.toNormalizedPlainText(),
        )
    }

    private fun collectSections(
        parent: Element,
        level: Int,
        out: MutableList<ParsedChapterMeta>,
    ) {
        parent.children().filter { it.tagName().equals("section", ignoreCase = true) }.forEach { sec ->
            val title = sec.selectFirst("> title")?.text()?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: "第 ${out.size + 1} 节"
            val directWords = sec.children()
                .filter { !it.tagName().equals("section", ignoreCase = true) }
                .sumOf { it.text().length }
            out.add(
                ParsedChapterMeta(
                    order = out.size,
                    title = title,
                    level = level.coerceAtMost(2),
                    href = out.size.toString(),
                    wordCount = directWords,
                )
            )
            collectSections(sec, level + 1, out)
        }
    }

    private fun collectSectionElements(parent: Element, out: MutableList<Element>) {
        parent.children().filter { it.tagName().equals("section", ignoreCase = true) }.forEach { sec ->
            out.add(sec)
            collectSectionElements(sec, out)
        }
    }

    private fun extractBinaryImage(
        doc: org.jsoup.nodes.Document,
        binaryId: String,
        targetDir: File,
        fileBaseName: String,
    ): String? {
        val bin = doc.select("binary").firstOrNull { it.attr("id") == binaryId } ?: return null
        val contentType = bin.attr("content-type")
        val ext = if (contentType.contains("png", ignoreCase = true)) "png" else "jpg"
        if (!targetDir.exists()) targetDir.mkdirs()
        val outFile = File(targetDir, "$fileBaseName.$ext")
        if (!outFile.exists()) {
            val rawBytes = runCatching { Base64.decode(bin.text(), Base64.DEFAULT) }.getOrNull() ?: return null
            val tmpFile = File(targetDir, "$fileBaseName.${System.nanoTime()}.tmp")
            runCatching {
                tmpFile.writeBytes(rawBytes)
                if (!tmpFile.renameTo(outFile)) {
                    tmpFile.copyTo(outFile, overwrite = true)
                    tmpFile.delete()
                }
            }.onFailure {
                runCatching { tmpFile.delete() }
                return null
            }
        }
        return outFile.absolutePath
    }
}

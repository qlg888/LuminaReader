package com.luminareader.core.parser.epub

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
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URLDecoder
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * 全功能轻量级 EPUB 2 / EPUB 3 容器解析引擎：
 * - 解析 container.xml → OPF 元数据（书名/作者/简介/封面）
 * - 完整还原 toc.ncx 与 EPUB 3 nav.xhtml 多级目录树
 * - 按 spine 顺序读取 XHTML 正文、标题层级、引用块与内嵌插图（自动提取到私有缓存目录）
 */
class EpubBookParser : BookParser {

    override val supportedFormats: Set<BookFormat> = setOf(BookFormat.EPUB)

    override suspend fun parseMetadata(
        file: File,
        cacheDir: File,
        options: ParseOptions,
    ): ParsedBookMetadata = withContext(Dispatchers.IO) {
        ZipFile(file).use { zip ->
            val zipIndex = buildZipIndex(zip)
            val opfPath = resolveOpfPath(zip, zipIndex)
                ?: error("无效的 EPUB 文件：未找到 OPF 根目录描述文件")
            val opfBaseDir = opfPath.substringBeforeLast('/', missingDelimiterValue = "")
            val opfXml = readZipEntryText(zip, zipIndex, opfPath)
                ?: error("无法读取 OPF 文件：$opfPath")

            val opfDoc = Jsoup.parse(opfXml, "", Parser.xmlParser())

            val title = opfDoc.selectFirst("dc|title, title")?.text()?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: file.nameWithoutExtension
            val author = opfDoc.select("dc|creator, creator")
                .map { it.text().trim() }
                .filter { it.isNotBlank() }
                .joinToString(" / ")
                .ifBlank { "未知作者" }
            val description = opfDoc.selectFirst("dc|description, description")?.text()?.trim().orEmpty()

            // 解析 manifest: id -> href / media-type / properties
            val manifestById = mutableMapOf<String, ManifestItem>()
            opfDoc.select("manifest > item").forEach { item ->
                val id = item.attr("id")
                val href = decodeHref(item.attr("href"))
                if (id.isNotBlank() && href.isNotBlank()) {
                    manifestById[id] = ManifestItem(
                        id = id,
                        fullPath = resolveRelativePath(opfBaseDir, href),
                        mediaType = item.attr("media-type"),
                        properties = item.attr("properties"),
                    )
                }
            }

            // 提取封面图
            val coverItem = resolveCoverItem(opfDoc, manifestById)
            val coverPath = coverItem?.let { extractCover(zip, zipIndex, it.fullPath, file, cacheDir) }

            // 解析目录树（优先 EPUB 3 nav，再回退 EPUB 2 toc.ncx，使用小写规范键兼容大小写差异）
            val tocMap = LinkedHashMap<String, TocEntry>()
            val navItem = manifestById.values.firstOrNull { "nav" in it.properties.split(WHITESPACE_REGEX) }
            if (navItem != null) {
                parseNavToc(zip, zipIndex, navItem.fullPath, tocMap)
            }
            if (tocMap.isEmpty()) {
                val tocId = opfDoc.selectFirst("spine")?.attr("toc")
                val ncxItem = tocId?.let { manifestById[it] }
                    ?: manifestById.values.firstOrNull {
                        it.mediaType.contains("dtbncx", ignoreCase = true) ||
                            it.fullPath.endsWith(".ncx", ignoreCase = true)
                    }
                if (ncxItem != null) {
                    parseNcxToc(zip, zipIndex, ncxItem.fullPath, tocMap)
                }
            }

            // 按 spine 顺序构建章节索引
            val spineRefs = opfDoc.select("spine > itemref")
            val chapters = mutableListOf<ParsedChapterMeta>()
            var order = 0
            for (ref in spineRefs) {
                val idref = ref.attr("idref")
                val item = manifestById[idref] ?: continue
                val isHtmlOrXml = item.mediaType.contains("html", ignoreCase = true) ||
                    item.mediaType.contains("xml", ignoreCase = true) ||
                    (item.mediaType.isBlank() && (
                        item.fullPath.endsWith(".xhtml", ignoreCase = true) ||
                            item.fullPath.endsWith(".html", ignoreCase = true) ||
                            item.fullPath.endsWith(".htm", ignoreCase = true)
                        ))
                if (!isHtmlOrXml) continue

                val tocEntry = tocMap[normalizePathKey(item.fullPath)]
                val entrySize = findZipEntry(zipIndex, item.fullPath)?.size ?: 0L
                val approxWords = (entrySize / 6L).coerceAtLeast(10L).toInt()
                val chapterTitle = tocEntry?.title?.takeIf { it.isNotBlank() }
                    ?: extractQuickHeadingFromZip(zip, zipIndex, item.fullPath)
                    ?: "第 ${order + 1} 章"

                chapters.add(
                    ParsedChapterMeta(
                        order = order++,
                        title = chapterTitle,
                        level = tocEntry?.level ?: 1,
                        href = item.fullPath,
                        wordCount = approxWords,
                    )
                )
            }

            if (chapters.isEmpty()) {
                chapters.add(
                    ParsedChapterMeta(
                        order = 0,
                        title = title,
                        level = 0,
                        href = manifestById.values.firstOrNull()?.fullPath,
                    )
                )
            }

            ParsedBookMetadata(
                title = title,
                author = author,
                description = description,
                format = BookFormat.EPUB,
                encoding = "UTF-8",
                coverPath = coverPath,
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
        val href = chapter.href ?: return@withContext ParsedChapterContent(
            chapterOrder = chapter.order,
            title = chapter.title,
            blocks = emptyList(),
            plainText = "",
        )
        val resourcePath = href.substringBefore('#')
        val chapterDir = resourcePath.substringBeforeLast('/', missingDelimiterValue = "")

        ZipFile(file).use { zip ->
            val zipIndex = buildZipIndex(zip)
            val html = readZipEntryText(zip, zipIndex, resourcePath).orEmpty()
            val doc = Jsoup.parse(html)
            val blocks = mutableListOf<ContentBlock>()
            val imageCacheDir = File(cacheDir, "epub_images/${file.absolutePath.hashCode()}")
            if (!imageCacheDir.exists()) imageCacheDir.mkdirs()

            val body = doc.body()
            // 清理 ruby 假名/拼音注音与样式脚本节点，避免正文混入重复注音或 CSS 代码
            body.select("rt, rp, style, script, noscript").remove()
            extractHtmlBlocks(body, zip, zipIndex, chapterDir, imageCacheDir, blocks)

            if (blocks.isEmpty()) {
                val fallback = body.text().trim()
                if (fallback.isNotEmpty()) {
                    blocks.add(ContentBlock.Paragraph(fallback))
                }
            }

            ParsedChapterContent(
                chapterOrder = chapter.order,
                title = chapter.title,
                blocks = blocks,
                plainText = blocks.toNormalizedPlainText(),
            )
        }
    }

    private data class ManifestItem(
        val id: String,
        val fullPath: String,
        val mediaType: String,
        val properties: String,
    )

    private data class TocEntry(
        val title: String,
        val level: Int,
    )

    private data class ZipEntryIndex(
        val exact: Map<String, ZipEntry>,
        val lower: Map<String, ZipEntry>,
    )

    private fun buildZipIndex(zip: ZipFile): ZipEntryIndex {
        val exact = HashMap<String, ZipEntry>()
        val lower = HashMap<String, ZipEntry>()
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val entry = entries.nextElement()
            val normalized = entry.name.replace('\\', '/').removePrefix("/")
            exact[entry.name] = entry
            exact.putIfAbsent(normalized, entry)
            lower.putIfAbsent(normalized.lowercase(), entry)
        }
        return ZipEntryIndex(exact, lower)
    }

    private fun resolveOpfPath(zip: ZipFile, zipIndex: ZipEntryIndex): String? {
        val containerXml = readZipEntryText(zip, zipIndex, "META-INF/container.xml")
        if (containerXml != null) {
            val doc = Jsoup.parse(containerXml, "", Parser.xmlParser())
            val fullPath = doc.selectFirst("rootfile")?.attr("full-path")
            if (!fullPath.isNullOrBlank()) return decodeHref(fullPath)
        }
        return zipIndex.exact.values.firstOrNull { it.name.endsWith(".opf", ignoreCase = true) }?.name
    }

    private fun resolveCoverItem(
        opfDoc: org.jsoup.nodes.Document,
        manifestById: Map<String, ManifestItem>,
    ): ManifestItem? {
        manifestById.values.firstOrNull {
            "cover-image" in it.properties.split(WHITESPACE_REGEX)
        }?.let { return it }

        val metaCoverId = opfDoc.select("metadata > meta")
            .firstOrNull { it.attr("name").equals("cover", ignoreCase = true) }
            ?.attr("content")
        if (!metaCoverId.isNullOrBlank()) {
            manifestById[metaCoverId]?.let { return it }
        }

        return manifestById.values.firstOrNull {
            it.mediaType.startsWith("image/") &&
                (it.id.contains("cover", ignoreCase = true) ||
                    it.fullPath.contains("cover", ignoreCase = true))
        }
    }

    private fun extractCover(
        zip: ZipFile,
        zipIndex: ZipEntryIndex,
        entryPath: String,
        bookFile: File,
        cacheDir: File,
    ): String? {
        val entry = findZipEntry(zipIndex, entryPath) ?: return null
        val coversDir = File(cacheDir, "covers").apply { if (!exists()) mkdirs() }
        val ext = sanitizeImageExtension(entryPath, fallback = "jpg")
        val outFile = File(coversDir, "epub_${bookFile.absolutePath.hashCode()}.$ext")
        return writeZipEntryAtomically(zip, entry, outFile)?.absolutePath
    }

    private fun parseNavToc(
        zip: ZipFile,
        zipIndex: ZipEntryIndex,
        navPath: String,
        out: MutableMap<String, TocEntry>,
    ) {
        val html = readZipEntryText(zip, zipIndex, navPath) ?: return
        val navDir = navPath.substringBeforeLast('/', missingDelimiterValue = "")
        val doc = Jsoup.parse(html)
        val tocNav = doc.select("nav").firstOrNull {
            it.attr("epub:type").contains("toc", ignoreCase = true) ||
                it.attr("role").contains("doc-toc", ignoreCase = true)
        } ?: doc.selectFirst("nav") ?: return

        fun walkList(ol: Element, level: Int) {
            ol.children().filter { it.tagName().equals("li", ignoreCase = true) }.forEach { li ->
                val anchor = li.children().firstOrNull { it.tagName().equals("a", ignoreCase = true) }
                if (anchor != null) {
                    val href = decodeHref(anchor.attr("href")).substringBefore('#')
                    val resolved = resolveRelativePath(navDir, href)
                    val label = anchor.text().trim()
                    if (resolved.isNotBlank() && label.isNotBlank()) {
                        out.putIfAbsent(normalizePathKey(resolved), TocEntry(label, level.coerceAtMost(2)))
                    }
                }
                li.children()
                    .filter { it.tagName().equals("ol", ignoreCase = true) }
                    .forEach { childOl -> walkList(childOl, level + 1) }
            }
        }

        tocNav.selectFirst("ol")?.let { walkList(it, 0) }
    }

    private fun parseNcxToc(
        zip: ZipFile,
        zipIndex: ZipEntryIndex,
        ncxPath: String,
        out: MutableMap<String, TocEntry>,
    ) {
        val xml = readZipEntryText(zip, zipIndex, ncxPath) ?: return
        val ncxDir = ncxPath.substringBeforeLast('/', missingDelimiterValue = "")
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())

        fun walkNavPoint(np: Element, level: Int) {
            val label = np.selectFirst("> navLabel > text")?.text()?.trim().orEmpty()
            val src = np.selectFirst("> content")?.attr("src").orEmpty()
            if (label.isNotBlank() && src.isNotBlank()) {
                val resolved = resolveRelativePath(ncxDir, decodeHref(src).substringBefore('#'))
                out.putIfAbsent(normalizePathKey(resolved), TocEntry(label, level.coerceAtMost(2)))
            }
            np.children()
                .filter { it.tagName().equals("navPoint", ignoreCase = true) }
                .forEach { child -> walkNavPoint(child, level + 1) }
        }

        doc.selectFirst("navMap")?.children()
            ?.filter { it.tagName().equals("navPoint", ignoreCase = true) }
            ?.forEach { walkNavPoint(it, 0) }
    }

    private fun extractHtmlBlocks(
        root: Element,
        zip: ZipFile,
        zipIndex: ZipEntryIndex,
        chapterDir: String,
        imageCacheDir: File,
        out: MutableList<ContentBlock>,
    ) {
        val inlineBuffer = StringBuilder()

        fun flushInlineBuffer() {
            val text = inlineBuffer.toString().trim()
            inlineBuffer.setLength(0)
            if (text.isNotEmpty()) {
                out.add(ContentBlock.Paragraph(text))
            }
        }

        fun appendInlineNode(node: Node) {
            when (node) {
                is TextNode -> {
                    val t = node.text()
                    if (t.isNotEmpty()) inlineBuffer.append(t)
                }
                is Element -> {
                    val tag = node.tagName().lowercase()
                    when (tag) {
                        "br" -> flushInlineBuffer()
                        "img", "image" -> {
                            flushInlineBuffer()
                            extractImageElement(node, zip, zipIndex, chapterDir, imageCacheDir, out)
                        }
                        "style", "script", "noscript", "rt", "rp" -> Unit
                        else -> {
                            for (childNode in node.childNodes()) {
                                appendInlineNode(childNode)
                            }
                        }
                    }
                }
            }
        }

        for (node in root.childNodes()) {
            when (node) {
                is TextNode -> {
                    val text = node.text()
                    if (text.isNotBlank() || inlineBuffer.isNotEmpty()) {
                        inlineBuffer.append(text)
                    }
                }
                is Element -> {
                    val tag = node.tagName().lowercase()
                    if (tag in INLINE_HTML_TAGS && !containsBlockDescendant(node)) {
                        appendInlineNode(node)
                        continue
                    }
                    flushInlineBuffer()
                    when (tag) {
                        "style", "script", "noscript", "head" -> Unit
                        "h1", "h2", "h3", "h4" -> {
                            val t = node.text().trim()
                            val level = tag.drop(1).toIntOrNull() ?: 1
                            if (t.isNotEmpty()) out.add(ContentBlock.Heading(t, level))
                        }
                        "p", "li" -> {
                            extractInlineImages(node, zip, zipIndex, chapterDir, imageCacheDir, out)
                            emitParagraphWithBrSplits(node, out)
                        }
                        "blockquote" -> {
                            val t = node.text().trim()
                            if (t.isNotEmpty()) out.add(ContentBlock.Quote(t))
                        }
                        "pre", "code" -> {
                            val t = node.wholeText().trimEnd()
                            if (t.isNotBlank()) out.add(ContentBlock.CodeBlock(t))
                        }
                        "table" -> {
                            extractTableRows(node, out)
                        }
                        "hr" -> out.add(ContentBlock.Divider)
                        "img", "image" -> {
                            extractImageElement(node, zip, zipIndex, chapterDir, imageCacheDir, out)
                        }
                        "svg" -> {
                            extractInlineImages(node, zip, zipIndex, chapterDir, imageCacheDir, out)
                        }
                        else -> {
                            val hasBlockChildren = node.children().any {
                                it.tagName().lowercase() !in INLINE_HTML_TAGS
                            }
                            if (hasBlockChildren) {
                                extractHtmlBlocks(node, zip, zipIndex, chapterDir, imageCacheDir, out)
                            } else {
                                extractInlineImages(node, zip, zipIndex, chapterDir, imageCacheDir, out)
                                emitParagraphWithBrSplits(node, out)
                            }
                        }
                    }
                }
            }
        }
        flushInlineBuffer()
    }

    private fun containsBlockDescendant(element: Element): Boolean {
        for (child in element.children()) {
            val tag = child.tagName().lowercase()
            if (tag !in INLINE_HTML_TAGS) return true
            if (containsBlockDescendant(child)) return true
        }
        return false
    }

    private fun extractTableRows(table: Element, out: MutableList<ContentBlock>) {
        val rows = table.select("tr")
        for (row in rows) {
            val cells = row.children()
                .filter { it.tagName().equals("th", ignoreCase = true) || it.tagName().equals("td", ignoreCase = true) }
                .map { it.text().trim() }
                .filter { it.isNotEmpty() }
            if (cells.isNotEmpty()) {
                out.add(ContentBlock.Paragraph(cells.joinToString(" | ")))
            }
        }
    }

    /**
     * 保留 EPUB 中常见的 `<br/>` 分段结构，避免整章多段文字粘连成一大坨。
     */
    private fun emitParagraphWithBrSplits(element: Element, out: MutableList<ContentBlock>) {
        if (element.selectFirst("br") == null) {
            val t = element.text().trim()
            if (t.isNotEmpty()) out.add(ContentBlock.Paragraph(t))
            return
        }
        val clone = element.clone()
        clone.select("br").forEach { it.replaceWith(org.jsoup.nodes.TextNode("\n")) }
        clone.wholeText()
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { line -> out.add(ContentBlock.Paragraph(line)) }
    }

    private fun extractInlineImages(
        element: Element,
        zip: ZipFile,
        zipIndex: ZipEntryIndex,
        chapterDir: String,
        imageCacheDir: File,
        out: MutableList<ContentBlock>,
    ) {
        element.select("img, image").forEach { img ->
            extractImageElement(img, zip, zipIndex, chapterDir, imageCacheDir, out)
        }
    }

    private fun extractImageElement(
        img: Element,
        zip: ZipFile,
        zipIndex: ZipEntryIndex,
        chapterDir: String,
        imageCacheDir: File,
        out: MutableList<ContentBlock>,
    ) {
        val rawSrc = img.attr("src").ifBlank { img.attr("xlink:href") }.ifBlank { img.attr("href") }
        if (rawSrc.isBlank()) return
        val fullPath = resolveRelativePath(chapterDir, decodeHref(rawSrc).substringBefore('#').substringBefore('?'))
        val entry = findZipEntry(zipIndex, fullPath) ?: return
        val ext = sanitizeImageExtension(fullPath, fallback = "png")
        val target = File(imageCacheDir, "img_${fullPath.hashCode()}.$ext")
        if (!target.exists() || target.length() == 0L) {
            writeZipEntryAtomically(zip, entry, target) ?: return
        }
        val alt = img.attr("alt").trim().takeIf { it.isNotEmpty() }
        out.add(ContentBlock.Image(localPath = target.absolutePath, caption = alt))
    }

    private fun writeZipEntryAtomically(
        zip: ZipFile,
        entry: ZipEntry,
        target: File,
    ): File? = runCatching {
        val tmp = File(target.parentFile, "${target.name}.${java.util.UUID.randomUUID().toString().take(8)}.tmp")
        try {
            var written = 0L
            zip.getInputStream(entry).use { input ->
                tmp.outputStream().use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        written += read
                        if (written > MAX_IMAGE_ENTRY_BYTES) {
                            error("EPUB 图片体积超过安全上限")
                        }
                        output.write(buf, 0, read)
                    }
                }
            }
            if (!tmp.exists() || tmp.length() == 0L) {
                runCatching { tmp.delete() }
                return null
            }
            if (target.exists() && target.length() > 0L) {
                runCatching { tmp.delete() }
            } else if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                runCatching { tmp.delete() }
            }
            target
        } catch (t: Throwable) {
            runCatching { tmp.delete() }
            throw t
        }
    }.getOrNull()

    private fun extractQuickHeadingFromZip(zip: ZipFile, zipIndex: ZipEntryIndex, entryPath: String): String? {
        val text = readZipEntryText(zip, zipIndex, entryPath, maxBytes = 64 * 1024) ?: return null
        val doc = Jsoup.parse(text)
        return doc.selectFirst("h1, h2, h3, title")?.text()?.trim()?.takeIf { it.isNotBlank() }
    }

    private fun readZipEntryText(
        zip: ZipFile,
        zipIndex: ZipEntryIndex,
        path: String,
        maxBytes: Int = MAX_TEXT_ENTRY_BYTES,
    ): String? {
        val entry = findZipEntry(zipIndex, path) ?: return null
        val bytes = zip.getInputStream(entry).use { input ->
            val out = ByteArrayOutputStream(minOf(maxBytes, 16 * 1024))
            val buf = ByteArray(8 * 1024)
            var remaining = maxBytes
            while (remaining > 0) {
                val read = input.read(buf, 0, minOf(buf.size, remaining))
                if (read <= 0) break
                out.write(buf, 0, read)
                remaining -= read
            }
            out.toByteArray()
        }
        val charset = TextCharsetDetector.detect(bytes)
        return String(bytes, charset).removePrefix("\uFEFF")
    }

    /**
     * 基于 O(1) 哈希索引查找压缩包资源，兼容 Windows 反斜杠、前导斜杠与路径大小写不一致。
     */
    private fun findZipEntry(zipIndex: ZipEntryIndex, path: String): ZipEntry? {
        val normalized = path.replace('\\', '/').removePrefix("/")
        return zipIndex.exact[path]
            ?: zipIndex.exact[normalized]
            ?: zipIndex.lower[normalized.lowercase()]
    }

    companion object {
        private val WHITESPACE_REGEX = Regex("\\s+")
        private const val MAX_TEXT_ENTRY_BYTES = 8 * 1024 * 1024
        private const val MAX_IMAGE_ENTRY_BYTES = 24L * 1024L * 1024L
        private val INLINE_HTML_TAGS = setOf(
            "span", "em", "strong", "i", "b", "u", "a", "br",
            "ruby", "rt", "rp", "sup", "sub", "small", "font", "mark",
        )

        internal fun normalizePathKey(path: String): String =
            path.replace('\\', '/').removePrefix("/").lowercase()

        /** URI 路径解码：保留字面 `+` 号，避免把 `C++_Guide.xhtml` 误解码为空格 */
        internal fun decodeHref(href: String): String =
            runCatching { URLDecoder.decode(href.replace("+", "%2B"), "UTF-8") }.getOrDefault(href)

        internal fun resolveRelativePath(baseDir: String, relative: String): String {
            val normalizedRel = relative.replace('\\', '/')
            val combined = when {
                normalizedRel.startsWith("/") -> normalizedRel.removePrefix("/")
                baseDir.isBlank() -> normalizedRel.removePrefix("./")
                else -> "${baseDir.replace('\\', '/')}/${normalizedRel.removePrefix("./")}"
            }
            val parts = ArrayDeque<String>()
            for (segment in combined.split('/')) {
                when (segment) {
                    "", "." -> Unit
                    ".." -> if (parts.isNotEmpty()) parts.removeLast()
                    else -> parts.addLast(segment)
                }
            }
            return parts.joinToString("/")
        }

        /** 清洗 EPUB 内嵌图片路径扩展名，剥离 query/hash 与非法字符防止文件系统异常 */
        internal fun sanitizeImageExtension(rawPath: String, fallback: String = "png"): String {
            val clean = rawPath.substringBefore('#').substringBefore('?')
            val candidate = clean.substringAfterLast('.', "")
                .lowercase()
                .filter { it in 'a'..'z' || it in '0'..'9' }
            return if (candidate.length in 2..5) candidate else fallback
        }
    }
}

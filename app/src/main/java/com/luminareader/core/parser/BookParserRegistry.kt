package com.luminareader.core.parser

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.luminareader.core.database.LuminaDatabase
import com.luminareader.core.database.entity.BookEntity
import com.luminareader.core.database.entity.ChapterIndexEntity
import com.luminareader.core.model.BookFormat
import com.luminareader.core.parser.comic.ComicArchiveBookParser
import com.luminareader.core.parser.epub.EpubBookParser
import com.luminareader.core.parser.fb2.Fb2BookParser
import com.luminareader.core.parser.fixed.DjvuBookParser
import com.luminareader.core.parser.fixed.XpsBookParser
import com.luminareader.core.parser.mobi.MobiAzw3BookParser
import com.luminareader.core.parser.office.DocxBookParser
import com.luminareader.core.parser.office.HtmlBookParser
import com.luminareader.core.parser.office.MarkdownBookParser
import com.luminareader.core.parser.office.RtfBookParser
import com.luminareader.core.parser.pdf.PdfBookParser
import com.luminareader.core.parser.txt.TxtBookParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID

/**
 * 全格式策略模式注册中心：根据 [BookFormat] 分派至对应具体解析器。
 */
class BookParserRegistry(
    parsers: List<BookParser> = listOf(
        TxtBookParser(),
        EpubBookParser(),
        MobiAzw3BookParser(),
        Fb2BookParser(),
        PdfBookParser(),
        XpsBookParser(),
        DjvuBookParser(),
        ComicArchiveBookParser(),
        DocxBookParser(),
        RtfBookParser(),
        HtmlBookParser(),
        MarkdownBookParser(),
    )
) {
    private val parserMap: Map<BookFormat, BookParser> = buildMap {
        parsers.forEach { parser ->
            parser.supportedFormats.forEach { fmt -> put(fmt, parser) }
        }
    }

    fun getParser(format: BookFormat): BookParser =
        parserMap[format] ?: error("暂未注册格式解析器：${format.displayName}")

    fun supportedFormats(): Set<BookFormat> = parserMap.keys

    /** 释放特定书籍占用的底层解析器资源（如 PDF 原生文件描述符） */
    suspend fun releaseResourcesForBook(filePath: String) {
        (parserMap[BookFormat.PDF] as? PdfBookParser)?.releaseIfHolding(filePath)
    }
}

data class ImportedBookResult(
    val book: BookEntity,
    val chaptersCount: Int,
    val alreadyExisted: Boolean,
)

/**
 * SAF 外部书籍导入与入库引擎：
 * - 将外部 Uri 安全复制至应用私有目录 `filesDir/books/`，避免系统权限过期导致的“找不到文件”
 * - 自动识别 14 种格式 + SHA-256 去重
 * - 自动解析元数据、提取封面并原子写入 Room (`BookEntity` + `ChapterIndexEntity`)
 */
class BookImportManager(
    private val context: Context,
    private val database: LuminaDatabase,
    private val registry: BookParserRegistry,
) {
    private val booksDir: File
        get() = File(context.filesDir, "books").apply { if (!exists()) mkdirs() }

    private val parserCacheDir: File
        get() = File(context.filesDir, "parser_cache").apply { if (!exists()) mkdirs() }

    suspend fun importFromUri(
        uri: Uri,
        groupName: String = "默认书架",
        options: ParseOptions = ParseOptions(),
    ): Result<ImportedBookResult> = withContext(Dispatchers.IO) {
        runCatching {
            val rawDisplayName = resolveDisplayName(uri) ?: "未命名书籍_${System.currentTimeMillis()}.txt"
            val displayName = cleanDisplayFileName(rawDisplayName)
            val format = BookFormat.fromFileName(displayName)
                ?: error("不支持的文件格式：$displayName")

            val safeName = sanitizeFileName(displayName)
            val tempFile = File(booksDir, "tmp_${UUID.randomUUID().toString().take(8)}_$safeName")
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(tempFile).use { output -> input.copyTo(output) }
                } ?: error("无法读取所选文件流")

                val fileHash = sha256Of(tempFile)
                // 按内容 SHA-256 去重：同一本书即便改名再导也不会重复入库或浪费磁盘空间
                val existingByHash = database.bookDao().getByFileHash(fileHash)
                if (existingByHash != null && File(existingByHash.filePath).exists()) {
                    tempFile.delete()
                    val chapters = database.chapterIndexDao().getChapters(existingByHash.id)
                    return@runCatching ImportedBookResult(existingByHash, chapters.size, alreadyExisted = true)
                }

                // 使用独立哈希子目录存放，确保文件名本身始终保持原始纯净书名，绝不拼接乱码哈希前缀！
                val hashSubDir = File(booksDir, fileHash.take(12)).apply { mkdirs() }
                val finalFile = File(hashSubDir, safeName)
                if (finalFile.exists()) {
                    tempFile.delete()
                } else if (!tempFile.renameTo(finalFile)) {
                    tempFile.copyTo(finalFile, overwrite = true)
                    tempFile.delete()
                }

                importLocalFile(finalFile, format, fileHash, groupName, options)
            } catch (err: Throwable) {
                runCatching { tempFile.delete() }
                throw err
            }
        }
    }

    suspend fun importLocalFile(
        file: File,
        forcedFormat: BookFormat? = null,
        precomputedHash: String? = null,
        groupName: String = "默认书架",
        options: ParseOptions = ParseOptions(),
    ): ImportedBookResult = withContext(Dispatchers.IO) {
        val format = forcedFormat ?: BookFormat.fromFileName(file.name)
            ?: error("无法识别文件格式：${file.name}")
        val existing = database.bookDao().getByFilePath(file.absolutePath)
        if (existing != null) {
            val chapters = database.chapterIndexDao().getChapters(existing.id)
            return@withContext ImportedBookResult(existing, chapters.size, alreadyExisted = true)
        }

        val hash = precomputedHash ?: sha256Of(file)
        val existingByHash = database.bookDao().getByFileHash(hash)
        if (existingByHash != null && File(existingByHash.filePath).exists()) {
            // 若通过 Wi-Fi 传书等途径以不同文件名重复传入同一内容文件，自动清理多余副本并复用原记录
            if (file.absolutePath != existingByHash.filePath && file.absolutePath.startsWith(booksDir.absolutePath)) {
                runCatching { file.delete() }
            }
            val chapters = database.chapterIndexDao().getChapters(existingByHash.id)
            return@withContext ImportedBookResult(existingByHash, chapters.size, alreadyExisted = true)
        }

        val parser = registry.getParser(format)
        val meta = parser.parseMetadata(file, parserCacheDir, options)

        val (cleanedTitle, cleanedAuthor) = cleanSmartBookTitleAndAuthor(meta.title, meta.author)

        val entity = BookEntity(
            title = cleanedTitle,
            author = cleanedAuthor,
            description = meta.description,
            format = format,
            filePath = file.absolutePath,
            fileSizeBytes = file.length(),
            fileHash = hash,
            encoding = meta.encoding,
            coverPath = meta.coverPath,
            groupName = groupName,
            totalChapters = meta.chapters.size,
            totalWords = meta.totalWords,
            totalPages = meta.totalPages,
            addedAtEpochMs = System.currentTimeMillis(),
            lastReadAtEpochMs = 0L,
        )
        val bookId = database.bookDao().insert(entity)

        val chapterEntities = meta.chapters.map { ch ->
            ChapterIndexEntity(
                bookId = bookId,
                chapterOrder = ch.order,
                title = ch.title,
                level = ch.level,
                startOffset = ch.startOffset,
                endOffset = ch.endOffset,
                href = ch.href,
                wordCount = ch.wordCount,
            )
        }
        database.chapterIndexDao().replaceChapters(bookId, chapterEntities)

        ImportedBookResult(
            book = entity.copy(id = bookId),
            chaptersCount = chapterEntities.size,
            alreadyExisted = false,
        )
    }

    /**
     * 递归扫描 SAF 目录树（OpenDocumentTree）中的所有受支持电子书/文档/漫画文件 Uri（零第三方依赖，支持深层子目录）。
     */
    suspend fun scanSupportedUrisInTree(
        treeUri: Uri,
        maxDepth: Int = 5,
        maxFiles: Int = 2000,
    ): List<Uri> = withContext(Dispatchers.IO) {
        val result = mutableListOf<Uri>()
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
            ?: return@withContext emptyList()

        fun walk(parentDocId: String, depth: Int) {
            if (depth > maxDepth || result.size >= maxFiles) return
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
            )
            runCatching {
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    while (cursor.moveToNext() && result.size < maxFiles) {
                        val docId = if (idIdx >= 0) cursor.getString(idIdx) else continue
                        val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                        val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            walk(docId, depth + 1)
                        } else if (name.isNotBlank() && BookFormat.fromFileName(name) != null) {
                            result.add(DocumentsContract.buildDocumentUriUsingTree(treeUri, docId))
                        }
                    }
                }
            }
        }

        walk(rootDocId, 0)
        result
    }

    suspend fun loadChapter(book: BookEntity, chapter: ChapterIndexEntity): ParsedChapterContent {
        val parser = registry.getParser(book.format)
        return parser.loadChapterContent(
            file = File(book.filePath),
            chapter = ParsedChapterMeta(
                order = chapter.chapterOrder,
                title = chapter.title,
                level = chapter.level,
                startOffset = chapter.startOffset,
                endOffset = chapter.endOffset,
                href = chapter.href,
                wordCount = chapter.wordCount,
            ),
            encoding = book.encoding,
            cacheDir = parserCacheDir,
        )
    }

    /**
     * 参考 Legado：支持对已入库 TXT / 文档使用自定义分章正则或强制指定字符编码重新分章并原子更新 Room 索引。
     */
    suspend fun reparseBookChapters(
        book: BookEntity,
        options: ParseOptions,
    ): Int = withContext(Dispatchers.IO) {
        val file = File(book.filePath)
        require(file.exists()) { "书籍文件不存在" }
        val parser = registry.getParser(book.format)
        val meta = parser.parseMetadata(file, parserCacheDir, options)
        val updatedBook = book.copy(
            encoding = meta.encoding,
            totalChapters = meta.chapters.size,
            totalWords = meta.totalWords,
            totalPages = meta.totalPages,
            currentChapterIndex = 0,
            currentCharOffset = 0L,
            currentPageIndex = 0,
            readingProgress = 0f,
            isFinished = false,
        )
        database.bookDao().update(updatedBook)
        val chapterEntities = meta.chapters.map { ch ->
            ChapterIndexEntity(
                bookId = book.id,
                chapterOrder = ch.order,
                title = ch.title,
                level = ch.level,
                startOffset = ch.startOffset,
                endOffset = ch.endOffset,
                href = ch.href,
                wordCount = ch.wordCount,
            )
        }
        database.chapterIndexDao().replaceChapters(book.id, chapterEntities)
        chapterEntities.size
    }

    private fun resolveDisplayName(uri: Uri): String? {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return cursor.getString(idx)
                }
            }
        return uri.lastPathSegment?.let { Uri.decode(it) }?.substringAfterLast('/')?.substringAfterLast(':')
    }

    private fun cleanDisplayFileName(raw: String): String {
        val decoded = runCatching {
            if (raw.contains('%')) Uri.decode(raw) else raw
        }.getOrDefault(raw)
        return decoded
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .substringAfterLast(':')
            .trim()
    }

    private fun sanitizeFileName(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|]"), "_").takeLast(96)

    /**
     * 智能清洗导入书名：自动剔除网文常见杂缀（【精校】/[完本]/全本/TXT下载/网站尾缀），并顺带提取作者名。
     */
    internal fun cleanSmartBookTitleAndAuthor(rawTitle: String, rawAuthor: String): Pair<String, String> =
        BookTitleCleaner.clean(rawTitle, rawAuthor)

    private fun sha256Of(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

/**
 * 纯函数书名与作者智能清洗器（无 Android 依赖，便于独立单测回归）。
 */
object BookTitleCleaner {

    fun clean(rawTitle: String, rawAuthor: String): Pair<String, String> {
        var title = rawTitle.trim()
        var author = rawAuthor.trim().ifBlank { "未知作者" }

        // 1. 提取「作者：xxx」或「by xxx」（对 TXT/PDF/DOCX 等默认占位作者自动生效）
        val authorMatch = Regex("[\\s_（(\\[【]*(?:作者[:：\\s]*|by\\s+)([^\\s\\])）】]{1,24})[\\])）】]*$", RegexOption.IGNORE_CASE)
            .find(title)
        if (authorMatch != null) {
            val extracted = authorMatch.groupValues[1].trim()
            val isPlaceholderAuthor = author.isBlank() ||
                author == "未知作者" ||
                author == "本地文档" ||
                author == "PDF 文档" ||
                author == "DOCX 文档" ||
                author == "Word 文档" ||
                author == "Markdown 文档" ||
                author == "HTML 文档" ||
                author == "RTF 文档" ||
                author.startsWith("漫画归档")
            if (extracted.isNotEmpty() && isPlaceholderAuthor) {
                author = extracted
            }
            title = title.removeRange(authorMatch.range).trim()
        }

        // 2. 剔除常见装饰方括号杂缀（如 【精校版】、[全本完结]、(未删减)、（txt下载））
        val tagNoiseRegex = Regex(
            "[【\\[（(][^】\\]）)]{0,16}(?:精校|校对|全本|完结|完本|未删减|无删减|完整|珍藏|全集|合集|txt|epub|下载|出品|整理|无错)[^】\\]）)]{0,12}[】\\]）)]",
            RegexOption.IGNORE_CASE,
        )
        title = title.replace(tagNoiseRegex, " ")

        // 3. 剔除裸露尾缀（如「 精校全本」「-完整版」）
        val trailingNoiseRegex = Regex(
            "[\\s_\\-]+(?:精校版?|校对版?|全本|完结版?|完本|未删减版?|完整版?|无错版?|txt下载)$",
            RegexOption.IGNORE_CASE,
        )
        title = title.replace(trailingNoiseRegex, "")

        // 4. 若整段被书名号《...》包裹，去掉外层书名号
        title = title.trim().replace(Regex("\\s{2,}"), " ")
        if (title.startsWith("《") && title.endsWith("》") && title.length > 2) {
            title = title.substring(1, title.length - 1).trim()
        }
        return title.ifBlank { rawTitle.trim() } to author
    }
}

package com.luminareader.core.parser.comic

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.luminareader.core.model.BookFormat
import com.luminareader.core.parser.BookParser
import com.luminareader.core.parser.ContentBlock
import com.luminareader.core.parser.FixedPageRenderOptions
import com.luminareader.core.parser.ParseOptions
import com.luminareader.core.parser.ParsedBookMetadata
import com.luminareader.core.parser.ParsedChapterContent
import com.luminareader.core.parser.ParsedChapterMeta
import com.luminareader.core.parser.fixed.FixedPageBitmapProcessor
import com.luminareader.core.parser.fixed.NaturalPathComparator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.zhanghai.android.libarchive.Archive
import me.zhanghai.android.libarchive.ArchiveEntry
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.util.zip.ZipFile

/**
 * CBZ / CBR（ZIP / RAR / 7z）漫画压缩包流式解析引擎：
 * - CBZ/ZIP 走零解压 `ZipFile` 随机读取
 * - CBR/RAR/7z 走原生 `libarchive` 流式读取，并锁定 UTF-8 字符集防止中日文文件名乱码
 * - 自然数字排序（`2.jpg` 排在 `10.jpg` 之前），自动过滤 `__MACOSX` 隐藏垃圾文件
 */
class ComicArchiveBookParser : BookParser {

    override val supportedFormats: Set<BookFormat> = setOf(BookFormat.CBZ, BookFormat.CBR)

    /** 缓存每个漫画压缩包自然排序后的图片目录，彻底消除每次翻页重扫整本 ZIP/RAR 的开销 */
    private val sortedEntriesCache = object : LruCache<String, List<String>>(16) {}

    private fun getSortedEntriesCached(file: File, isZip: Boolean): List<String> {
        val key = "${file.absolutePath}_${file.lastModified()}"
        sortedEntriesCache.get(key)?.let { return it }
        val entries = (if (isZip) listZipImageEntries(file) else listLibarchiveImageEntries(file))
            .sortedWith(NaturalPathComparator)
        if (entries.isNotEmpty()) sortedEntriesCache.put(key, entries)
        return entries
    }

    override suspend fun parseMetadata(
        file: File,
        cacheDir: File,
        options: ParseOptions,
    ): ParsedBookMetadata = withContext(Dispatchers.IO) {
        val format = BookFormat.fromFileName(file.name) ?: BookFormat.CBZ
        val isZip = isZipHeader(file)

        val sorted = getSortedEntriesCached(file, isZip)
        val coverPath = sorted.firstOrNull()?.let { firstEntry ->
            extractEntryToFile(
                archiveFile = file,
                entryName = firstEntry,
                isZip = isZip,
                targetFile = File(File(cacheDir, "covers").apply { mkdirs() }, "comic_${file.absolutePath.hashCode()}_cover.${extOf(firstEntry)}"),
            )?.absolutePath
        }

        val chapters = sorted.mapIndexed { index, entryName ->
            ParsedChapterMeta(
                order = index,
                title = "第 ${index + 1} 页",
                level = 1,
                href = entryName,
                wordCount = 1,
            )
        }

        ParsedBookMetadata(
            title = file.nameWithoutExtension.ifBlank { "未命名漫画" },
            author = "漫画归档 (${format.displayName})",
            description = "共 ${chapters.size} 页 · 支持日漫右→左与双页拼图",
            format = format,
            encoding = "IMAGE_ARCHIVE",
            coverPath = coverPath,
            chapters = chapters,
            totalWords = chapters.size.toLong(),
            totalPages = chapters.size,
        )
    }

    override suspend fun loadChapterContent(
        file: File,
        chapter: ParsedChapterMeta,
        encoding: String,
        cacheDir: File,
    ): ParsedChapterContent = withContext(Dispatchers.IO) {
        val entryName = chapter.href ?: return@withContext ParsedChapterContent(
            chapterOrder = chapter.order,
            title = chapter.title,
            blocks = emptyList(),
            plainText = "",
            isFixedLayoutImagePage = true,
        )
        val pageDir = File(cacheDir, "comic_pages/${file.absolutePath.hashCode()}").apply { mkdirs() }
        val targetFile = File(pageDir, "p_${chapter.order}.${extOf(entryName)}")
        if (!targetFile.exists()) {
            extractEntryToFile(file, entryName, isZipHeader(file), targetFile)
        }

        val path = targetFile.takeIf { it.exists() }?.absolutePath
        ParsedChapterContent(
            chapterOrder = chapter.order,
            title = chapter.title,
            blocks = listOfNotNull(path?.let { ContentBlock.Image(localPath = it, caption = chapter.title) }),
            plainText = chapter.title,
            isFixedLayoutImagePage = true,
            imagePagePath = path,
        )
    }

    override suspend fun renderFixedPage(
        file: File,
        pageIndex: Int,
        cacheDir: File,
        renderOptions: FixedPageRenderOptions,
    ): Bitmap? = withContext(Dispatchers.IO) {
        val isZip = isZipHeader(file)
        val sorted = getSortedEntriesCached(file, isZip)
        val entryName = sorted.getOrNull(pageIndex) ?: return@withContext null
        val pageDir = File(cacheDir, "comic_pages/${file.absolutePath.hashCode()}").apply { mkdirs() }
        val targetFile = File(pageDir, "p_${pageIndex}.${extOf(entryName)}")
        if (!targetFile.exists() || targetFile.length() == 0L) {
            if (targetFile.exists()) runCatching { targetFile.delete() }
            extractEntryToFile(file, entryName, isZip, targetFile)
        }
        if (!targetFile.exists() || targetFile.length() == 0L) return@withContext null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(targetFile.absolutePath, bounds)
        val sample = calculateInSampleSize(
            srcWidth = bounds.outWidth,
            srcHeight = bounds.outHeight,
            reqWidth = renderOptions.targetWidthPx,
            maxHeightPx = MAX_SAFE_TEXTURE_HEIGHT_PX,
        )
        var bitmap = BitmapFactory.decodeFile(
            targetFile.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: return@withContext null

        if (renderOptions.autoCropWhiteMargin) {
            val cropped = FixedPageBitmapProcessor.cropWhiteMargins(bitmap)
            if (cropped !== bitmap) {
                bitmap.recycle()
                bitmap = cropped
            }
        }
        if (renderOptions.nightInvert) {
            val inverted = FixedPageBitmapProcessor.applyNightInvert(bitmap)
            bitmap.recycle()
            bitmap = inverted
        }
        bitmap
    }

    private fun isZipHeader(file: File): Boolean = runCatching {
        file.inputStream().use { input ->
            val magic = ByteArray(4)
            input.read(magic) == 4 &&
                magic[0] == 0x50.toByte() && magic[1] == 0x4B.toByte()
        }
    }.getOrDefault(false)

    private fun listZipImageEntries(file: File): List<String> = ZipFile(file).use { zip ->
        val list = mutableListOf<String>()
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val e = entries.nextElement()
            if (!e.isDirectory && isComicImageEntry(e.name)) {
                list.add(e.name)
            }
        }
        list
    }

    private fun listLibarchiveImageEntries(file: File): List<String> {
        val archive = Archive.readNew()
        val list = mutableListOf<String>()
        try {
            Archive.setCharset(archive, "UTF-8".toByteArray(Charsets.UTF_8))
            Archive.readSupportFormatAll(archive)
            Archive.readSupportFilterAll(archive)
            Archive.readOpenFileName(archive, file.absolutePath.toByteArray(Charsets.UTF_8), 64 * 1024)
            while (true) {
                val entry = Archive.readNextHeader(archive)
                if (entry == 0L) break
                val rawName = ArchiveEntry.pathnameUtf8(entry)
                    ?: ArchiveEntry.pathname(entry)?.toString(Charsets.UTF_8)
                val isReg = ArchiveEntry.filetype(entry) == ArchiveEntry.AE_IFREG
                if (isReg && rawName != null && isComicImageEntry(rawName)) {
                    list.add(rawName)
                }
                Archive.readDataSkip(archive)
            }
        } finally {
            runCatching { Archive.readFree(archive) }
        }
        return list
    }

    private fun extractEntryToFile(
        archiveFile: File,
        entryName: String,
        isZip: Boolean,
        targetFile: File,
    ): File? = runCatching {
        // 先写入独立临时文件再原子重命名，彻底杜绝快翻预加载并发读到 0 字节或半截损坏图
        val tmpFile = File(
            targetFile.parentFile,
            "${targetFile.name}.${java.util.UUID.randomUUID().toString().take(8)}.tmp",
        )
        try {
            val wrote = if (isZip) {
                ZipFile(archiveFile).use { zip ->
                    val entry = zip.getEntry(entryName) ?: return null
                    zip.getInputStream(entry).use { input ->
                        FileOutputStream(tmpFile).use { output -> input.copyTo(output) }
                    }
                }
                true
            } else {
                val archive = Archive.readNew()
                var matched = false
                try {
                    Archive.setCharset(archive, "UTF-8".toByteArray(Charsets.UTF_8))
                    Archive.readSupportFormatAll(archive)
                    Archive.readSupportFilterAll(archive)
                    Archive.readOpenFileName(archive, archiveFile.absolutePath.toByteArray(Charsets.UTF_8), 64 * 1024)
                    val buffer = ByteBuffer.allocate(64 * 1024)
                    val bytes = ByteArray(buffer.capacity())
                    while (true) {
                        val entry = Archive.readNextHeader(archive)
                        if (entry == 0L) break
                        val rawName = ArchiveEntry.pathnameUtf8(entry)
                            ?: ArchiveEntry.pathname(entry)?.toString(Charsets.UTF_8)
                        if (rawName == entryName) {
                            FileOutputStream(tmpFile).use { output ->
                                while (true) {
                                    buffer.clear()
                                    Archive.readData(archive, buffer)
                                    val count = buffer.position()
                                    if (count == 0) break
                                    buffer.flip()
                                    buffer.get(bytes, 0, count)
                                    output.write(bytes, 0, count)
                                }
                            }
                            matched = true
                            break
                        } else {
                            Archive.readDataSkip(archive)
                        }
                    }
                } finally {
                    runCatching { Archive.readFree(archive) }
                }
                matched
            }
            if (!wrote || !tmpFile.exists() || tmpFile.length() == 0L) {
                runCatching { tmpFile.delete() }
                return null
            }
            if (targetFile.exists() && targetFile.length() > 0L) {
                runCatching { tmpFile.delete() }
            } else if (!tmpFile.renameTo(targetFile)) {
                tmpFile.copyTo(targetFile, overwrite = true)
                runCatching { tmpFile.delete() }
            }
            targetFile
        } catch (t: Throwable) {
            runCatching { tmpFile.delete() }
            throw t
        }
    }.getOrNull()

    private fun isComicImageEntry(rawPath: String): Boolean {
        val normalized = rawPath.replace('\\', '/')
        val segments = normalized.split('/')
        if (segments.any { it.equals("__MACOSX", ignoreCase = true) || it.startsWith(".") }) {
            return false
        }
        val ext = normalized.substringAfterLast('.', "").lowercase()
        return ext in IMAGE_EXTENSIONS
    }

    private fun extOf(path: String): String =
        path.substringAfterLast('.', "jpg").lowercase().takeIf { it in IMAGE_EXTENSIONS } ?: "jpg"

    companion object {
        private const val MAX_SAFE_TEXTURE_HEIGHT_PX = 4096
        private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "bmp", "gif")

        /**
         * 双维度安全降采样：同时约束宽度与超长条漫高度（防 Android GPU 4096px 纹理超限黑屏或单图 OOM）。
         */
        internal fun calculateInSampleSize(
            srcWidth: Int,
            srcHeight: Int,
            reqWidth: Int,
            maxHeightPx: Int = MAX_SAFE_TEXTURE_HEIGHT_PX,
        ): Int {
            var inSampleSize = 1
            if (srcWidth > reqWidth && reqWidth > 0) {
                val halfW = srcWidth / 2
                while (halfW / inSampleSize >= reqWidth) {
                    inSampleSize *= 2
                }
            }
            if (srcHeight > maxHeightPx && maxHeightPx > 0) {
                while ((srcHeight / inSampleSize) > maxHeightPx) {
                    inSampleSize *= 2
                }
            }
            return inSampleSize.coerceAtLeast(1)
        }
    }
}

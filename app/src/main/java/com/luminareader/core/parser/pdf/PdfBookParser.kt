package com.luminareader.core.parser.pdf

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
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
import com.luminareader.core.parser.toNormalizedPlainText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * 基于 Android 原生 [PdfRenderer] 的 PDF 解析与高清渲染引擎：
 * - 自动提取总页数并生成首页高清封面
 * - 支持高清缩放渲染、自动白边裁切（Auto-Crop Margin）与夜间反色（Night Invert）
 * - 内置轻量化 PDF 文本提取回退（支持纯文本重排 Reflow 预览）
 */
class PdfBookParser : BookParser {

    override val supportedFormats: Set<BookFormat> = setOf(BookFormat.PDF)

    /** 串行化底层 PdfRenderer 原生调用，并按书复用已打开的渲染器句柄，避免每翻一页重开文件 */
    private val renderMutex = Mutex()
    private val reflowChunksCache = object : LruCache<String, List<String>>(2) {}
    private var cachedKey: String? = null
    private var cachedPfd: ParcelFileDescriptor? = null
    private var cachedRenderer: PdfRenderer? = null

    private fun closeCachedRendererLocked() {
        runCatching { cachedRenderer?.close() }
        runCatching { cachedPfd?.close() }
        cachedRenderer = null
        cachedPfd = null
        cachedKey = null
    }

    /** 删书或清理缓存时主动关闭已持有的文件描述符与原生 PdfRenderer 句柄，避免占盘泄漏 */
    suspend fun releaseIfHolding(filePath: String) {
        renderMutex.withLock {
            if (cachedKey?.startsWith("${filePath}_") == true) {
                closeCachedRendererLocked()
            }
        }
    }

    private fun getOrOpenRendererLocked(file: File): PdfRenderer {
        val key = "${file.absolutePath}_${file.lastModified()}"
        val existing = cachedRenderer
        if (cachedKey == key && existing != null) {
            return existing
        }
        closeCachedRendererLocked()
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = try {
            PdfRenderer(pfd)
        } catch (t: Throwable) {
            runCatching { pfd.close() }
            throw t
        }
        cachedKey = key
        cachedPfd = pfd
        cachedRenderer = renderer
        return renderer
    }

    override suspend fun parseMetadata(
        file: File,
        cacheDir: File,
        options: ParseOptions,
    ): ParsedBookMetadata = withContext(Dispatchers.IO) {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val pageCount = renderer.pageCount
                val coverPath = if (pageCount > 0) {
                    renderAndSaveCover(renderer, file, cacheDir)
                } else null

                val chapters = (0 until pageCount).map { pageIdx ->
                    ParsedChapterMeta(
                        order = pageIdx,
                        title = "第 ${pageIdx + 1} 页",
                        level = 1,
                        href = pageIdx.toString(),
                        wordCount = 350,
                    )
                }

                ParsedBookMetadata(
                    title = file.nameWithoutExtension.ifBlank { "未命名 PDF" },
                    author = "PDF 文档",
                    description = "共 $pageCount 页 · 支持高清缩放 / 切边 / 夜间反色",
                    format = BookFormat.PDF,
                    encoding = "PDF",
                    coverPath = coverPath,
                    chapters = chapters,
                    totalWords = pageCount * 350L,
                    totalPages = pageCount,
                )
            }
        }
    }

    override suspend fun loadChapterContent(
        file: File,
        chapter: ParsedChapterMeta,
        encoding: String,
        cacheDir: File,
    ): ParsedChapterContent = withContext(Dispatchers.IO) {
        // 版式图像由 FixedLayoutComicViewer 直接调用 renderFixedPage + 内存 LRU 渲染，
        // 这里绝不再重复渲染 1280px 位图与写 PNG 占锁，彻底消除 PDF 翻页双渲染与磁盘抖动！
        val pageIdx = chapter.href?.toIntOrNull() ?: chapter.order
        val extractedText = extractLightweightReflowText(file, pageIdx)
        val blocks = buildList {
            if (extractedText.isNotBlank()) {
                extractedText.split("\n\n").forEach { para ->
                    val trimmed = para.trim()
                    if (trimmed.isNotEmpty()) add(ContentBlock.Paragraph(trimmed))
                }
            } else {
                add(ContentBlock.Paragraph("第 ${pageIdx + 1} 页为版式图像页面，请在版式视图中缩放浏览。"))
            }
        }

        ParsedChapterContent(
            chapterOrder = chapter.order,
            title = chapter.title,
            blocks = blocks,
            plainText = blocks.toNormalizedPlainText(),
            isFixedLayoutImagePage = true,
            imagePagePath = null,
        )
    }

    override suspend fun renderFixedPage(
        file: File,
        pageIndex: Int,
        cacheDir: File,
        renderOptions: FixedPageRenderOptions,
    ): Bitmap? = withContext(Dispatchers.IO) {
        renderMutex.withLock {
            runCatching {
                val renderer = getOrOpenRendererLocked(file)
                if (pageIndex !in 0 until renderer.pageCount) return@withLock null
                renderer.openPage(pageIndex).use { page ->
                    val targetW = renderOptions.targetWidthPx.coerceIn(320, 3200)
                    val scale = targetW.toFloat() / page.width.coerceAtLeast(1)
                    val targetH = (page.height * scale).toInt().coerceIn(320, 4800)

                    var bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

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
            }.onFailure {
                // 若文件被替换或句柄失效，立即释放缓存句柄，下次自动重开
                closeCachedRendererLocked()
            }.getOrNull()
        }
    }

    private fun renderAndSaveCover(renderer: PdfRenderer, file: File, cacheDir: File): String? = runCatching {
        val coversDir = File(cacheDir, "covers").apply { if (!exists()) mkdirs() }
        val outFile = File(coversDir, "pdf_${file.absolutePath.hashCode()}.jpg")
        val tmpFile = File(coversDir, "pdf_${file.absolutePath.hashCode()}.${System.nanoTime()}.tmp")
        renderer.openPage(0).use { page ->
            val targetW = 480
            val scale = targetW.toFloat() / page.width.coerceAtLeast(1)
            val targetH = (page.height * scale).toInt().coerceIn(480, 900)
            val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            try {
                bmp.eraseColor(Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                FileOutputStream(tmpFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            } finally {
                bmp.recycle()
            }
        }
        if (!tmpFile.renameTo(outFile)) {
            tmpFile.copyTo(outFile, overwrite = true)
            tmpFile.delete()
        }
        outFile.absolutePath
    }.getOrNull()

    /**
     * 轻量化未压缩 PDF 文本运算符 `(text) Tj` 提取（按文件缓存分块，避免每次翻页重读 8MB 原文件）。
     */
    private fun extractLightweightReflowText(file: File, pageIndex: Int): String = runCatching {
        if (file.length() > 8 * 1024 * 1024L) return ""
        val key = "${file.absolutePath}_${file.lastModified()}"
        val chunks = reflowChunksCache.get(key) ?: run {
            val raw = String(file.readBytes(), Charsets.ISO_8859_1)
            val matches = Regex("\\(([^()]{2,200})\\)\\s*Tj").findAll(raw)
                .map { it.groupValues[1].replace("\\(", "(").replace("\\)", ")").trim() }
                .filter { it.any { ch -> ch.isLetterOrDigit() } }
                .toList()
            val built = if (matches.isEmpty()) emptyList() else {
                matches.chunked((matches.size / 10).coerceAtLeast(1)).map { it.joinToString(" ") }
            }
            reflowChunksCache.put(key, built)
            built
        }
        chunks.getOrNull(pageIndex).orEmpty()
    }.getOrDefault("")
}

package com.luminareader.core.parser

import android.graphics.Bitmap
import com.luminareader.core.model.BookFormat
import java.io.File

/**
 * 统一章节正文内容块：支持流式富文本段落、标题、引用、代码块、图片插图与分割线。
 */
sealed interface ContentBlock {
    data class Heading(val text: String, val level: Int = 1) : ContentBlock
    data class Paragraph(val text: String, val isCentered: Boolean = false) : ContentBlock
    data class Quote(val text: String) : ContentBlock
    data class CodeBlock(val code: String, val language: String? = null) : ContentBlock
    data class Image(val localPath: String, val caption: String? = null) : ContentBlock
    data object Divider : ContentBlock
}

/**
 * 统一解析出的章节目录条目（写入 Room ChapterIndexEntity 的前驱模型）。
 */
data class ParsedChapterMeta(
    val order: Int,
    val title: String,
    val level: Int = 0,
    val startOffset: Long = 0L,
    val endOffset: Long = 0L,
    val href: String? = null,
    val wordCount: Int = 0,
)

/**
 * 书籍导入阶段全量元数据解析结果。
 */
data class ParsedBookMetadata(
    val title: String,
    val author: String = "未知作者",
    val description: String = "",
    val format: BookFormat,
    val encoding: String = "UTF-8",
    val coverPath: String? = null,
    val chapters: List<ParsedChapterMeta>,
    val totalWords: Long = chapters.sumOf { it.wordCount.toLong() },
    val totalPages: Int = chapters.size,
)

/**
 * 章节正文读取结果：同时保留纯文本流（供 TextMeasurer 分页、TTS 朗读、全文搜索）与结构化富文本块。
 */
data class ParsedChapterContent(
    val chapterOrder: Int,
    val title: String,
    val blocks: List<ContentBlock>,
    val plainText: String,
    val isFixedLayoutImagePage: Boolean = false,
    val imagePagePath: String? = null,
)

/**
 * TXT 自定义分章规则配置。
 */
data class ParseOptions(
    val customChapterRegex: String? = null,
    val forcedEncoding: String? = null,
    val maxFallbackChunkBytes: Int = 32 * 1024,
)

/**
 * 版式文档（PDF / DJVU / XPS）高清位图渲染选项。
 */
data class FixedPageRenderOptions(
    val targetWidthPx: Int,
    val autoCropWhiteMargin: Boolean = true,
    val nightInvert: Boolean = false,
)

/**
 * 全格式统一解析引擎策略接口（Strategy Pattern）。
 * 每种格式实现独立解析器并注册到 [BookParserRegistry]。
 */
interface BookParser {
    val supportedFormats: Set<BookFormat>

    /**
     * 解析元数据、封面与章节/页码索引（导入书籍时调用，应保证大文件低内存开销）。
     */
    suspend fun parseMetadata(
        file: File,
        cacheDir: File,
        options: ParseOptions = ParseOptions(),
    ): ParsedBookMetadata

    /**
     * 按需读取指定章节正文（流式文档）或页面重排文本（PDF/XPS/DJVU）或图片页路径（CBZ/CBR）。
     */
    suspend fun loadChapterContent(
        file: File,
        chapter: ParsedChapterMeta,
        encoding: String = "UTF-8",
        cacheDir: File,
    ): ParsedChapterContent

    /**
     * 版式文档高清页图渲染（仅 PDF / CBZ / CBR / DJVU / XPS 覆写）。
     */
    suspend fun renderFixedPage(
        file: File,
        pageIndex: Int,
        cacheDir: File,
        renderOptions: FixedPageRenderOptions,
    ): Bitmap? = null
}

/**
 * 统一将 ContentBlock 列表拼接为规范化纯文本（用于分页与字数估算）。
 */
internal fun List<ContentBlock>.toNormalizedPlainText(): String {
    val sb = StringBuilder()
    forEach { block ->
        when (block) {
            is ContentBlock.Heading -> {
                if (sb.isNotEmpty()) sb.append("\n\n")
                sb.append(block.text.trim())
            }
            is ContentBlock.Paragraph -> {
                val cleaned = block.text.trim()
                if (cleaned.isNotEmpty()) {
                    if (sb.isNotEmpty()) sb.append("\n\n")
                    sb.append(cleaned)
                }
            }
            is ContentBlock.Quote -> {
                val cleaned = block.text.trim()
                if (cleaned.isNotEmpty()) {
                    if (sb.isNotEmpty()) sb.append("\n\n")
                    sb.append("「").append(cleaned).append("」")
                }
            }
            is ContentBlock.CodeBlock -> {
                if (sb.isNotEmpty()) sb.append("\n\n")
                sb.append(block.code.trimEnd())
            }
            is ContentBlock.Image -> {
                val cap = block.caption?.trim().orEmpty()
                if (cap.isNotEmpty()) {
                    if (sb.isNotEmpty()) sb.append("\n\n")
                    sb.append("[插图：").append(cap).append("]")
                }
            }
            ContentBlock.Divider -> {
                if (sb.isNotEmpty()) sb.append("\n\n────────\n\n")
            }
        }
    }
    return sb.toString()
}

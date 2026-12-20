package com.luminareader.feature.notes

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.luminareader.core.database.entity.BookEntity
import com.luminareader.core.database.entity.HighlightEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 划线与读书笔记 Markdown 导出器（参考 Koodo Reader / Readwise / Obsidian 笔记流）：
 * 将全库或单书划线批注排版为规范 Markdown 文档并通过系统分享发送。
 */
object NotesMarkdownExporter {

    internal fun buildMarkdown(
        highlights: List<HighlightEntity>,
        booksById: Map<Long, BookEntity>,
        humanDate: String,
    ): String = buildString {
        appendLine("# Lumina 墨韵 · 读书笔记导出")
        appendLine()
        appendLine("> 导出时间：$humanDate · 共 ${highlights.size} 条划线与批注")
        appendLine()

        val grouped = highlights.groupBy { it.bookId }
        grouped.forEach { (bookId, list) ->
            val book = booksById[bookId]
            val title = book?.title ?: "未归类书籍"
            val author = book?.author ?: "未知作者"
            appendLine("---")
            appendLine()
            appendLine("## 《$title》 — $author")
            appendLine()
            val ordered = list.sortedWith(
                compareBy<HighlightEntity> { it.chapterIndex }
                    .thenBy { it.startOffset }
                    .thenBy { it.createdAtEpochMs }
            )
            var lastChapterHeader: String? = null
            ordered.forEach { hl ->
                val chHeader = hl.chapterTitle.ifBlank { "第 ${hl.chapterIndex + 1} 章" }
                if (chHeader != lastChapterHeader) {
                    appendLine("### $chHeader")
                    appendLine()
                    lastChapterHeader = chHeader
                }
                appendLine("> ${hl.selectedText.replace("\n", "\n> ")}")
                appendLine()
                if (!hl.note.isNullOrBlank()) {
                    appendLine("- **批注**：${hl.note}")
                }
                appendLine("- 标记：${hl.color.label} · ${hl.style.label}")
                appendLine()
            }
        }
    }

    suspend fun exportAndShare(
        context: Context,
        highlights: List<HighlightEntity>,
        booksById: Map<Long, BookEntity>,
    ): File = withContext(Dispatchers.IO) {
        val dateTag = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date())
        val humanDate = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
        val md = buildMarkdown(highlights, booksById, humanDate)

        val exportDir = File(context.filesDir, "exports").apply { if (!exists()) mkdirs() }
        // 自动清理 7 天前的历史导出缓存文件，防止私有存储悄悄堆积
        val cutoff = System.currentTimeMillis() - 7L * 24L * 3_600_000L
        exportDir.listFiles()?.forEach { old ->
            if (old.isFile && old.lastModified() < cutoff) runCatching { old.delete() }
        }
        val file = File(exportDir, "Lumina_Notes_$dateTag.md")
        file.writeText(md, Charsets.UTF_8)

        withContext(Dispatchers.Main) {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file,
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/markdown"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Lumina 墨韵读书笔记导出")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(
                Intent.createChooser(intent, "导出读书笔记（Markdown）")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        file
    }
}

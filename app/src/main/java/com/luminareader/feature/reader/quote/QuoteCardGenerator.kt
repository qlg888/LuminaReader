package com.luminareader.feature.reader.quote

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.FileProvider
import com.luminareader.core.designsystem.ReaderThemePalette
import com.luminareader.core.designsystem.ReaderThemes
import com.luminareader.core.model.ReaderThemeId
import com.luminareader.core.model.ReadingConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class QuoteCardTemplate(val label: String) {
    FOLLOW_THEME("随主题"),
    WARM_PAPER("暖纸"),
    PURE_WHITE("素白"),
    INK_GOLD("黑金"),
}

/**
 * 出版级美学「金句分享长图」离屏生成器：
 * - 1080px 高清宽幅，自适应金句与批注高度
 * - 内置 4 套高质感风格模板（随主题 / 暖纸 / 素白 / 黑金），支持直接保存相册（MediaStore）与系统分享
 * - 自动清理旧卡片缓存（仅保留最新 3 张），避免长期堆积占用存储
 */
object QuoteCardGenerator {

    /** 裁剪超长金句/批注文本，防止离屏生成长图触及 4200px 上限时底部书名与日期落款被裁切或重叠 */
    internal fun formatBoundedText(raw: String, maxChars: Int): String {
        val cleaned = raw.trim()
        if (cleaned.length <= maxChars) return cleaned
        return cleaned.take((maxChars - 1).coerceAtLeast(1)).trimEnd() + "…"
    }

    fun resolveTemplatePalette(
        template: QuoteCardTemplate,
        fallback: ReaderThemePalette,
    ): ReaderThemePalette = when (template) {
        QuoteCardTemplate.FOLLOW_THEME -> fallback
        QuoteCardTemplate.WARM_PAPER -> ReaderThemes.resolve(ReadingConfig(themeId = ReaderThemeId.APPLE_WARM_PAPER))
        QuoteCardTemplate.PURE_WHITE -> ReaderThemes.resolve(ReadingConfig(themeId = ReaderThemeId.PURE_WHITE))
        QuoteCardTemplate.INK_GOLD -> ReaderThemes.resolve(
            ReadingConfig(themeId = ReaderThemeId.OLED_PURE_BLACK)
        ).copy(
            background = Color(0xFF141416),
            text = Color(0xFFECE6D8),
            secondaryText = Color(0xFFA29B8C),
            accent = Color(0xFFD4A857),
            surfaceOverlay = Color(0xFF1E1E22),
            divider = Color(0xFF2C2A24),
            isDark = true,
        )
    }

    suspend fun generateAndShare(
        context: Context,
        quoteText: String,
        noteText: String?,
        bookTitle: String,
        author: String,
        chapterTitle: String,
        palette: ReaderThemePalette,
        template: QuoteCardTemplate = QuoteCardTemplate.FOLLOW_THEME,
    ): File = withContext(Dispatchers.IO) {
        val file = renderCardPng(
            context = context,
            quoteText = quoteText,
            noteText = noteText,
            bookTitle = bookTitle,
            author = author,
            chapterTitle = chapterTitle,
            palette = resolveTemplatePalette(template, palette),
        )
        withContext(Dispatchers.Main) {
            shareImageFile(context, file, bookTitle)
        }
        file
    }

    suspend fun saveToGallery(
        context: Context,
        quoteText: String,
        noteText: String?,
        bookTitle: String,
        author: String,
        chapterTitle: String,
        palette: ReaderThemePalette,
        template: QuoteCardTemplate = QuoteCardTemplate.FOLLOW_THEME,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val file = renderCardPng(
                context = context,
                quoteText = quoteText,
                noteText = noteText,
                bookTitle = bookTitle,
                author = author,
                chapterTitle = chapterTitle,
                palette = resolveTemplatePalette(template, palette),
            )
            val displayName = "LuminaQuote_${System.currentTimeMillis()}.png"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/LuminaReader")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error("无法创建相册图片")
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        file.inputStream().use { input -> input.copyTo(out) }
                    } ?: error("无法写入相册")
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                } catch (t: Throwable) {
                    resolver.delete(uri, null, null)
                    throw t
                }
                "Pictures/LuminaReader/$displayName"
            } else {
                val dir = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES)
                    ?: File(context.filesDir, "quote_cards")
                dir.mkdirs()
                val dst = File(dir, displayName)
                file.copyTo(dst, overwrite = true)
                dst.absolutePath
            }
        }
    }

    fun renderCardPng(
        context: Context,
        quoteText: String,
        noteText: String?,
        bookTitle: String,
        author: String,
        chapterTitle: String,
        palette: ReaderThemePalette,
    ): File {
        val width = 1080
        val outerPad = 76f
        val innerPad = 74f
        val contentWidth = (width - (outerPad + innerPad) * 2).toInt()

        val quotePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.text.toArgb()
            textSize = 46f
            typeface = Typeface.SERIF
            letterSpacing = 0.04f
        }
        val notePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.secondaryText.toArgb()
            textSize = 33f
            typeface = Typeface.SANS_SERIF
        }
        val metaTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.text.toArgb()
            textSize = 34f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val metaSubPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.secondaryText.toArgb()
            textSize = 27f
            typeface = Typeface.SANS_SERIF
        }
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.accent.toArgb()
        }

        val safeQuote = formatBoundedText(quoteText, maxChars = 420).ifEmpty { " " }
        val quoteLayout = StaticLayout.Builder
            .obtain(safeQuote, 0, safeQuote.length, quotePaint, contentWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(18f, 1.18f)
            .build()

        val cleanedNote = noteText?.trim()?.takeIf { it.isNotEmpty() }?.let { formatBoundedText(it, maxChars = 180) }
        val noteLayout = cleanedNote?.let {
            val formatted = "批注 · $it"
            StaticLayout.Builder
                .obtain(formatted, 0, formatted.length, notePaint, contentWidth - 36)
                .setLineSpacing(10f, 1.12f)
                .build()
        }

        val headerHeight = 130f
        val noteBlockHeight = if (noteLayout != null) noteLayout.height + 72f else 0f
        val footerHeight = 190f
        val totalHeight = (outerPad * 2 + innerPad * 2 + headerHeight + quoteLayout.height + noteBlockHeight + footerHeight)
            .toInt()
            .coerceIn(920, 4200)

        val bitmap = Bitmap.createBitmap(width, totalHeight, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)

            // 1. 外围纸感画布底色
            val outerBg = if (palette.isDark) 0xFF0A0C10.toInt() else 0xFFEAE5DC.toInt()
            canvas.drawColor(outerBg)

            // 2. 内层大圆角纸张卡片 + 极细边框
            val cardRect = RectF(outerPad, outerPad, width - outerPad, totalHeight - outerPad)
            val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = palette.background.toArgb()
                setShadowLayer(28f, 0f, 12f, 0x22000000)
            }
            canvas.drawRoundRect(cardRect, 42f, 42f, cardPaint)

            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1.5f
                color = palette.divider.toArgb()
            }
            canvas.drawRoundRect(cardRect, 42f, 42f, borderPaint)

            // 3. 装饰衬线大引号
            val quoteMarkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = palette.accent.copy(alpha = 0.52f).toArgb()
                textSize = 112f
                typeface = Typeface.SERIF
            }
            var cursorY = outerPad + innerPad + 72f
            val contentLeft = outerPad + innerPad
            canvas.drawText("“", contentLeft - 10f, cursorY, quoteMarkPaint)

            // 4. 金句正文
            cursorY += 38f
            canvas.save()
            canvas.translate(contentLeft, cursorY)
            quoteLayout.draw(canvas)
            canvas.restore()
            cursorY += quoteLayout.height

            // 5. 可选批注笔记块（带左侧竖向强调色条）
            if (noteLayout != null) {
                cursorY += 44f
                val barRect = RectF(contentLeft, cursorY, contentLeft + 7f, cursorY + noteLayout.height)
                canvas.drawRoundRect(barRect, 4f, 4f, accentPaint)
                canvas.save()
                canvas.translate(contentLeft + 30f, cursorY)
                noteLayout.draw(canvas)
                canvas.restore()
                cursorY += noteLayout.height + 28f
            }

            // 6. 极细分隔线与书名落款（TextUtils.ellipsize 精确像素截断，绝不溢出卡片右边缘或撞上印章）
            cursorY += 54f
            val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = palette.divider.toArgb()
                strokeWidth = 2f
            }
            canvas.drawLine(contentLeft, cursorY, width - contentLeft, cursorY, dividerPaint)

            cursorY += 56f
            val ellipsizedTitle = TextUtils.ellipsize("《$bookTitle》", metaTitlePaint, contentWidth.toFloat(), TextUtils.TruncateAt.END).toString()
            canvas.drawText(ellipsizedTitle, contentLeft, cursorY, metaTitlePaint)
            cursorY += 44f
            val dateStr = SimpleDateFormat("yyyy.MM.dd", Locale.getDefault()).format(Date())
            val subLine = listOf(author, chapterTitle, dateStr).filter { it.isNotBlank() }.joinToString(" · ")
            val ellipsizedSub = TextUtils.ellipsize(subLine, metaSubPaint, (contentWidth - 190f).coerceAtLeast(240f), TextUtils.TruncateAt.END).toString()
            canvas.drawText(ellipsizedSub, contentLeft, cursorY, metaSubPaint)

            // 右下角极简 Lumina 印章
            val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = palette.accent.toArgb()
                textSize = 24f
                typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
                textAlign = Paint.Align.RIGHT
            }
            canvas.drawText("Lumina 墨韵", width - contentLeft, cursorY, brandPaint)

            val outDir = File(context.filesDir, "quote_cards").apply { if (!exists()) mkdirs() }
            // 自动清理旧金句图缓存，仅保留最新 2 张 + 本次新图，防止长期堆积
            outDir.listFiles()
                ?.sortedByDescending { it.lastModified() }
                ?.drop(2)
                ?.forEach { old -> runCatching { old.delete() } }
            val outFile = File(outDir, "quote_${System.currentTimeMillis()}.png")
            FileOutputStream(outFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 96, out)
            }
            return outFile
        } finally {
            bitmap.recycle()
        }
    }

    private fun shareImageFile(context: Context, imageFile: File, bookTitle: String) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            imageFile,
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "摘自《$bookTitle》")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(intent, "分享金句卡片").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }
}

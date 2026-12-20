package com.luminareader.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.widget.RemoteViews
import com.luminareader.LuminaApp
import com.luminareader.MainActivity
import com.luminareader.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import kotlin.math.abs

/**
 * 桌面「继续阅读」圆角小组件（App Widget）：
 * - 展示最近在读书籍的封面、书名、精确进度百分比与今日已读分钟数
 * - 轻点直接通过 ACTION_CONTINUE_READING 秒进上次阅读页
 */
class ContinueReadingWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        if (appWidgetIds.isEmpty()) return
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                updateWidgetsNow(context.applicationContext, appWidgetManager, appWidgetIds)
            } finally {
                runCatching { pendingResult.finish() }
            }
        }
    }

    companion object {
        private val updateScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun requestUpdate(context: Context) {
            val appCtx = context.applicationContext
            updateScope.launch {
                runCatching {
                    val mgr = AppWidgetManager.getInstance(appCtx)
                    val ids = mgr.getAppWidgetIds(ComponentName(appCtx, ContinueReadingWidgetProvider::class.java))
                    if (ids.isNotEmpty()) {
                        updateWidgetsNow(appCtx, mgr, ids)
                    }
                }
            }
        }

        private suspend fun updateWidgetsNow(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetIds: IntArray,
        ) {
            val app = context.applicationContext as? LuminaApp ?: return
            val db = app.container.database
            val books = runCatching { db.bookDao().getAllSnapshot() }.getOrDefault(emptyList())
            // 与桌面快捷方式 ACTION_CONTINUE_READING 保持完全一致的选书规则：最近阅读优先，未读时按最近导入
            val latestBook = books.maxByOrNull { it.lastReadAtEpochMs.takeIf { ts -> ts > 0L } ?: it.addedAtEpochMs }
            val todayIso = LocalDate.now().toString()
            val todayMs = runCatching {
                db.readingStatsDao().getDurationMsForDate(todayIso)
            }.getOrDefault(0L)
            val todayMins = (todayMs / 60_000L).toInt()

            val launchIntent = Intent(context, MainActivity::class.java).apply {
                action = MainActivity.ACTION_CONTINUE_READING
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                1001,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val coverBitmap = latestBook?.let { decodeOrRenderCoverBitmap(it.coverPath, it.title) }
            try {
                for (widgetId in appWidgetIds) {
                    val views = RemoteViews(context.packageName, R.layout.widget_continue_reading)
                    views.setOnClickPendingIntent(R.id.widget_root, pendingIntent)
                    views.setTextViewText(R.id.widget_badge, "继续阅读 · 今日 $todayMins 分钟")

                    if (latestBook != null) {
                        val pct = (latestBook.readingProgress * 100f).toInt().coerceIn(0, 100)
                        views.setTextViewText(R.id.widget_title, latestBook.title)
                        views.setTextViewText(R.id.widget_subtitle, "${latestBook.author} · $pct%")
                        views.setProgressBar(R.id.widget_progress, 100, pct, false)
                        if (coverBitmap != null) {
                            views.setImageViewBitmap(R.id.widget_cover, coverBitmap)
                        }
                    } else {
                        views.setTextViewText(R.id.widget_title, "Lumina 墨韵阅读")
                        views.setTextViewText(R.id.widget_subtitle, "轻点导入并开始阅读")
                        views.setProgressBar(R.id.widget_progress, 100, 0, false)
                        views.setImageViewResource(R.id.widget_cover, R.mipmap.ic_launcher)
                    }

                    appWidgetManager.updateAppWidget(widgetId, views)
                }
            } finally {
                if (coverBitmap != null && !coverBitmap.isRecycled) {
                    coverBitmap.recycle()
                }
            }
        }

        private fun decodeOrRenderCoverBitmap(coverPath: String?, title: String): Bitmap {
            val targetW = 160
            val targetH = 224
            val file = coverPath?.takeIf { it.isNotBlank() }?.let(::File)
            if (file != null && file.exists()) {
                val decoded = runCatching {
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.absolutePath, opts)
                    val srcW = opts.outWidth
                    val srcH = opts.outHeight
                    if (srcW <= 0 || srcH <= 0) return@runCatching null
                    // 使用 maxOf 计算降采样倍数，杜绝超长条图突破 RemoteViews Binder 1MB 限制
                    var sample = 1
                    while ((srcW / sample) > targetW * 2 || (srcH / sample) > targetH * 2) {
                        sample *= 2
                    }
                    val raw = BitmapFactory.decodeFile(
                        file.absolutePath,
                        BitmapFactory.Options().apply { inSampleSize = sample },
                    ) ?: return@runCatching null
                    scaleCenterCropSafe(raw, targetW, targetH)
                }.getOrNull()
                if (decoded != null) return decoded
            }
            // 无原封面时绘制极简暖纸书封
            val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val palettes = intArrayOf(0xFFF3E9DA.toInt(), 0xFF21333B.toInt(), 0xFFE4ECE5.toInt(), 0xFF3E2F2C.toInt())
            val bg = palettes[abs(title.hashCode()) % palettes.size]
            val isDarkBg = bg == 0xFF21333B.toInt() || bg == 0xFF3E2F2C.toInt()
            canvas.drawColor(bg)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isDarkBg) Color.parseColor("#F5EFE6") else Color.parseColor("#2B221B")
                textSize = 24f
                typeface = Typeface.SERIF
            }
            val display = title.trim().take(6)
            canvas.drawText(display, 18f, 118f, paint)
            return bmp
        }

        private fun scaleCenterCropSafe(src: Bitmap, targetW: Int, targetH: Int): Bitmap {
            if (src.width == targetW && src.height == targetH) return src
            val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val scale = maxOf(
                targetW.toFloat() / src.width.coerceAtLeast(1),
                targetH.toFloat() / src.height.coerceAtLeast(1),
            )
            val drawW = src.width * scale
            val drawH = src.height * scale
            val left = (targetW - drawW) * 0.5f
            val top = (targetH - drawH) * 0.5f
            val dstRect = android.graphics.RectF(left, top, left + drawW, top + drawH)
            canvas.drawBitmap(src, null, dstRect, Paint(Paint.FILTER_BITMAP_FLAG))
            src.recycle()
            return out
        }
    }
}

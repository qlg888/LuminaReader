package com.luminareader.core.parser.fixed

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint

/**
 * 版式页面（PDF / 漫画 CBZ·CBR）共享低内存图像后处理器：
 * - 单行像素缓冲步长采样自动切白边（仅占 ~6KB，告别 15MB 整图堆分配）
 * - 柔和护眼夜间反色（深灰底 + 暖灰字，避免刺眼纯白/纯黑）
 */
object FixedPageBitmapProcessor {

    fun cropWhiteMargins(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        if (w < 16 || h < 16) return src
        val rowPixels = IntArray(w)

        fun isInk(pixel: Int): Boolean {
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            return r < 242 || g < 242 || b < 242
        }

        var top = h
        var bottom = 0
        var left = w
        var right = 0
        val step = 4

        var y = 0
        while (y < h) {
            src.getPixels(rowPixels, 0, w, 0, y, w, 1)
            var x = 0
            while (x < w) {
                if (isInk(rowPixels[x])) {
                    if (y < top) top = y
                    if (y > bottom) bottom = y
                    if (x < left) left = x
                    if (x > right) right = x
                }
                x += step
            }
            y += step
        }

        if (right <= left || bottom <= top) return src
        val padX = (w * 0.02f).toInt()
        val padY = (h * 0.02f).toInt()
        val cropL = (left - padX).coerceAtLeast(0)
        val cropT = (top - padY).coerceAtLeast(0)
        val cropR = (right + padX).coerceAtMost(w)
        val cropB = (bottom + padY).coerceAtMost(h)
        val cropW = cropR - cropL
        val cropH = cropB - cropT

        return if (cropW > w / 4 && cropH > h / 4 && (cropW < w - 16 || cropH < h - 16)) {
            Bitmap.createBitmap(src, cropL, cropT, cropW, cropH)
        } else {
            src
        }
    }

    fun applyNightInvert(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val invertMatrix = ColorMatrix(
            floatArrayOf(
                -0.88f, 0f, 0f, 0f, 232f,
                0f, -0.88f, 0f, 0f, 232f,
                0f, 0f, -0.88f, 0f, 235f,
                0f, 0f, 0f, 1f, 0f,
            )
        )
        val paint = Paint().apply {
            colorFilter = ColorMatrixColorFilter(invertMatrix)
        }
        canvas.drawBitmap(src, 0f, 0f, paint)
        return out
    }
}

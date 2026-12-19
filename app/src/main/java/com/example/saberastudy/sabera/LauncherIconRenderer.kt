package com.example.saberastudy.sabera

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

data class LauncherIconBitmap(
    val width: Int,
    val height: Int,
    val pixels: ByteArray,
    val preview: ImageBitmap,
)

/**
 * SABERA キャンバス用の 2 値グレースケールアイコンを生成する。
 * フォーカス中は白黒反転＋太枠で強調する。
 */
object LauncherIconRenderer {
    fun render(glyph: String, focused: Boolean, size: Int = 88): LauncherIconBitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val ink = if (focused) Color.BLACK else Color.WHITE
        canvas.drawColor(if (focused) Color.WHITE else Color.BLACK)

        val border = Paint().apply {
            color = ink
            style = Paint.Style.STROKE
            strokeWidth = if (focused) 8f else 3f
            isAntiAlias = false
        }
        val inset = border.strokeWidth / 2f
        canvas.drawRect(inset, inset, size - inset, size - inset, border)

        val textSizeRatio = if (glyph.length >= 2) 0.40f else 0.52f
        val textPaint = Paint().apply {
            color = ink
            textSize = size * textSizeRatio
            textAlign = Paint.Align.CENTER
            isAntiAlias = false
        }
        val textY = size / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(glyph, size / 2f, textY, textPaint)

        val colors = IntArray(size * size)
        bitmap.getPixels(colors, 0, size, 0, 0, size, size)
        val pixels = ByteArray(colors.size) { index ->
            if (Color.red(colors[index]) >= 128) 0xFF.toByte() else 0x00
        }

        return LauncherIconBitmap(
            width = size,
            height = size,
            pixels = pixels,
            preview = bitmap.asImageBitmap(),
        )
    }
}

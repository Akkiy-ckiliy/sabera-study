package com.example.saberastudy.sabera

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

enum class LauncherIconType {
    GLASSES, // SABERA・XR
    ENGLISH, // 英単語
    TORII,   // 日本史
    CODE,    // IT・CS
    CLOSE,   // 閉じる
}

data class LauncherIconBitmap(
    val width: Int,
    val height: Int,
    val pixels: ByteArray,
    val preview: ImageBitmap,
)

/**
 * FPS ターゲット風の丸型アイコンを生成する（3bit 8階調グレースケール対応）。
 * - 通常時:   薄い背景 + ターゲット円 + 4方向エイム目盛り
 * - ロックオン: 四隅ロックオンブラケット (┌ ┐ └ ┘) + 白塗り反転円
 */
object LauncherIconRenderer {

    fun render(
        type: LauncherIconType,
        shortLabel: String,
        focused: Boolean,
        size: Int = 88,
    ): LauncherIconBitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)

        val cx = size / 2f
        val cy = size / 2f
        val ringRadius = size / 2f - 8f

        val fillPaint = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.FILL
        }
        val strokePaint = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.SQUARE
            strokeJoin = Paint.Join.MITER
        }

        val ink: Int
        if (focused) {
            // 四隅のロックオン・ブラケット (FPS ターゲットロック風)
            strokePaint.color = Color.WHITE
            strokePaint.strokeWidth = 3.2f
            val m = 3f
            val corner = size * 0.22f
            // 左上
            canvas.drawLine(m, m, m + corner, m, strokePaint)
            canvas.drawLine(m, m, m, m + corner, strokePaint)
            // 右上
            canvas.drawLine(size - m, m, size - m - corner, m, strokePaint)
            canvas.drawLine(size - m, m, size - m, m + corner, strokePaint)
            // 左下
            canvas.drawLine(m, size - m, m + corner, size - m, strokePaint)
            canvas.drawLine(m, size - m, m, size - m - corner, strokePaint)
            // 右下
            canvas.drawLine(size - m, size - m, size - m - corner, size - m, strokePaint)
            canvas.drawLine(size - m, size - m, size - m, size - m - corner, strokePaint)

            // 内側の白塗りターゲット円
            fillPaint.color = Color.WHITE
            canvas.drawCircle(cx, cy, ringRadius, fillPaint)
            ink = Color.BLACK
        } else {
            // うっすらした背景円 + 外枠リング + 上下左右の的ティックマーク
            fillPaint.color = Color.rgb(32, 32, 32)
            canvas.drawCircle(cx, cy, ringRadius, fillPaint)

            strokePaint.color = Color.rgb(210, 210, 210)
            strokePaint.strokeWidth = 2.4f
            canvas.drawCircle(cx, cy, ringRadius, strokePaint)

            val tickInner = ringRadius - 3f
            val tickOuter = ringRadius + 5f
            strokePaint.color = Color.rgb(160, 160, 160)
            strokePaint.strokeWidth = 2f
            // 上・下・左・右の照準目盛り
            canvas.drawLine(cx, cy - tickOuter, cx, cy - tickInner, strokePaint)
            canvas.drawLine(cx, cy + tickInner, cx, cy + tickOuter, strokePaint)
            canvas.drawLine(cx - tickOuter, cy, cx - tickInner, cy, strokePaint)
            canvas.drawLine(cx + tickInner, cy, cx + tickOuter, cy, strokePaint)

            ink = Color.WHITE
        }

        // 上側（ピクトグラム）
        val iconCenterY = size * 0.41f
        drawSymbol(canvas, type, cx, iconCenterY, size * 0.21f, ink)

        // 下側（短ラベル）
        val labelPaint = Paint().apply {
            color = ink
            textSize = size * 0.165f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
            isAntiAlias = true
        }
        val labelY = size * 0.75f - (labelPaint.descent() + labelPaint.ascent()) / 2f
        canvas.drawText(shortLabel, cx, labelY, labelPaint)

        val colors = IntArray(size * size)
        bitmap.getPixels(colors, 0, size, 0, 0, size, size)
        val pixels = ByteArray(colors.size) { index ->
            Color.red(colors[index]).toByte()
        }

        return LauncherIconBitmap(
            width = size,
            height = size,
            pixels = pixels,
            preview = bitmap.asImageBitmap(),
        )
    }

    private fun drawSymbol(
        canvas: Canvas,
        type: LauncherIconType,
        cx: Float,
        cy: Float,
        r: Float,
        ink: Int,
    ) {
        val stroke = Paint().apply {
            color = ink
            style = Paint.Style.STROKE
            strokeWidth = 3.2f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            isAntiAlias = true
        }
        val fill = Paint().apply {
            color = ink
            style = Paint.Style.FILL
            isAntiAlias = true
        }

        when (type) {
            LauncherIconType.GLASSES -> {
                val lensW = r * 0.92f
                val lensH = r * 0.62f
                val gap = r * 0.22f
                val leftLens = RectF(cx - gap / 2f - lensW, cy - lensH / 2f, cx - gap / 2f, cy + lensH / 2f)
                val rightLens = RectF(cx + gap / 2f, cy - lensH / 2f, cx + gap / 2f + lensW, cy + lensH / 2f)
                canvas.drawRoundRect(leftLens, 4f, 4f, stroke)
                canvas.drawRoundRect(rightLens, 4f, 4f, stroke)
                canvas.drawLine(cx - gap / 2f, cy - lensH * 0.1f, cx + gap / 2f, cy - lensH * 0.1f, stroke)
                canvas.drawCircle(rightLens.centerX(), rightLens.centerY(), 2.6f, fill)
            }

            LauncherIconType.ENGLISH -> {
                val textPaint = Paint().apply {
                    color = ink
                    textSize = r * 1.35f
                    textAlign = Paint.Align.CENTER
                    isFakeBoldText = true
                    isAntiAlias = true
                }
                val y = cy - (textPaint.descent() + textPaint.ascent()) / 2f
                canvas.drawText("Aa", cx, y, textPaint)
            }

            LauncherIconType.TORII -> {
                val topY = cy - r * 0.65f
                val midY = cy - r * 0.20f
                val botY = cy + r * 0.72f
                stroke.strokeWidth = 3.8f
                canvas.drawLine(cx - r * 0.95f, topY, cx + r * 0.95f, topY, stroke)
                stroke.strokeWidth = 2.8f
                canvas.drawLine(cx - r * 0.75f, midY, cx + r * 0.75f, midY, stroke)
                canvas.drawLine(cx - r * 0.48f, topY, cx - r * 0.54f, botY, stroke)
                canvas.drawLine(cx + r * 0.48f, topY, cx + r * 0.54f, botY, stroke)
                canvas.drawLine(cx, topY, cx, midY, stroke)
            }

            LauncherIconType.CODE -> {
                val textPaint = Paint().apply {
                    color = ink
                    textSize = r * 1.15f
                    textAlign = Paint.Align.CENTER
                    isFakeBoldText = true
                    isAntiAlias = true
                }
                val y = cy - (textPaint.descent() + textPaint.ascent()) / 2f
                canvas.drawText("</>", cx, y, textPaint)
            }

            LauncherIconType.CLOSE -> {
                val d = r * 0.56f
                stroke.strokeWidth = 3.8f
                canvas.drawLine(cx - d, cy - d, cx + d, cy + d, stroke)
                canvas.drawLine(cx + d, cy - d, cx - d, cy + d, stroke)
            }
        }
    }
}

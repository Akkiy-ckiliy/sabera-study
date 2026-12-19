package com.example.saberastudy.sabera

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlin.math.cos
import kotlin.math.sin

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
 * SABERA キャンバス用の丸型アイコン（ベクターイラスト＋短ラベル）を 2 値グレースケールで生成する。
 * - 非フォーカス: 黒背景 + 白リング + 白イラスト
 * - フォーカス:   二重リング + 白塗り円 + 黒イラスト（単眼でも一目で選択中と分かる）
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
        val outerRadius = size / 2f - 2f

        val fillPaint = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.FILL
        }
        val strokePaint = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        val ink: Int
        if (focused) {
            // 外側の柔らかい光彩リング（中間輝度） + 内側の白塗り円
            strokePaint.color = Color.rgb(192, 192, 192)
            strokePaint.strokeWidth = 2.5f
            canvas.drawCircle(cx, cy, outerRadius, strokePaint)

            fillPaint.color = Color.WHITE
            canvas.drawCircle(cx, cy, outerRadius - 5f, fillPaint)
            ink = Color.BLACK
        } else {
            // ほのかに光る背景リング + 白リング
            fillPaint.color = Color.rgb(36, 36, 36)
            canvas.drawCircle(cx, cy, outerRadius - 3f, fillPaint)

            strokePaint.color = Color.rgb(220, 220, 220)
            strokePaint.strokeWidth = 2.8f
            canvas.drawCircle(cx, cy, outerRadius - 2f, strokePaint)
            ink = Color.WHITE
        }

        // 上側（アイコンイラスト領域）
        val iconCenterY = size * 0.40f
        drawSymbol(canvas, type, cx, iconCenterY, size * 0.24f, ink)

        // 下側（分かりやすい短ラベル）
        val labelPaint = Paint().apply {
            color = ink
            textSize = size * 0.175f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
            isAntiAlias = true
        }
        val labelY = size * 0.78f - (labelPaint.descent() + labelPaint.ascent()) / 2f
        canvas.drawText(shortLabel, cx, labelY, labelPaint)

        val colors = IntArray(size * size)
        bitmap.getPixels(colors, 0, size, 0, 0, size, size)
        // SABERA の 3bit (8階調) グレースケールを活かして滑らかに表示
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
            strokeWidth = 3.5f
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
                // スマート眼鏡シルエット
                val lensW = r * 0.92f
                val lensH = r * 0.62f
                val gap = r * 0.22f
                val leftLens = RectF(cx - gap / 2f - lensW, cy - lensH / 2f, cx - gap / 2f, cy + lensH / 2f)
                val rightLens = RectF(cx + gap / 2f, cy - lensH / 2f, cx + gap / 2f + lensW, cy + lensH / 2f)
                canvas.drawRoundRect(leftLens, 4f, 4f, stroke)
                canvas.drawRoundRect(rightLens, 4f, 4f, stroke)
                // ブリッジ
                canvas.drawLine(cx - gap / 2f, cy - lensH * 0.1f, cx + gap / 2f, cy - lensH * 0.1f, stroke)
                // 右目単眼の投影ドット（SABERA らしさ）
                canvas.drawCircle(rightLens.centerX(), rightLens.centerY(), 2.8f, fill)
            }

            LauncherIconType.ENGLISH -> {
                // 大きめな "Aa" タイポグラフィ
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
                // 鳥居シルエット（日本史）
                val topY = cy - r * 0.65f
                val midY = cy - r * 0.20f
                val botY = cy + r * 0.72f
                // 笠木（上の横棒）
                stroke.strokeWidth = 4f
                canvas.drawLine(cx - r * 0.95f, topY, cx + r * 0.95f, topY, stroke)
                // 貫（下の横棒）
                stroke.strokeWidth = 3f
                canvas.drawLine(cx - r * 0.75f, midY, cx + r * 0.75f, midY, stroke)
                // 柱 2 本
                canvas.drawLine(cx - r * 0.48f, topY, cx - r * 0.54f, botY, stroke)
                canvas.drawLine(cx + r * 0.48f, topY, cx + r * 0.54f, botY, stroke)
                // 中央の額束
                canvas.drawLine(cx, topY, cx, midY, stroke)
            }

            LauncherIconType.CODE -> {
                // </> コードシンボル（IT・CS）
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
                // くっきりした × マーク（閉じる）
                val d = r * 0.58f
                stroke.strokeWidth = 4.2f
                canvas.drawLine(cx - d, cy - d, cx + d, cy + d, stroke)
                canvas.drawLine(cx + d, cy - d, cx - d, cy + d, stroke)
            }
        }
    }
}

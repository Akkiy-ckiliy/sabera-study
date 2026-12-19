package com.example.saberastudy.sabera

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

enum class LauncherIconType {
    // 科目アイコン
    EASY_DEMO,   // 超かんたん（マイクお試し）
    GLASSES,     // SABERA・XR
    ENGLISH,     // 英単語
    TORII,       // 日本史
    CODE,        // IT・CS
    WORLD,       // 世界史
    SCIENCE,     // 理科
    ECONOMY,     // 経済

    // ページ送り・操作アイコン
    PREV_PAGE,   // < 前のページ
    NEXT_PAGE,   // > 次のページ
    SPEAKER_ON,  // 読み上げ ON
    SPEAKER_OFF, // 読み上げ OFF
    MIC_ON,      // マイク（音声回答）ON
    MIC_OFF,     // マイク（音声回答）OFF
    TIMER,       // 解答時間
    START_PLAY,  // ▶ 学習スタート
    BACK_ARROW,  // ↩ 戻る
    CLOSE,       // × 閉じる
}

data class LauncherIconBitmap(
    val width: Int,
    val height: Int,
    val pixels: ByteArray,
    val preview: ImageBitmap,
)

/**
 * SABERA の単色透過ディスプレイ向けに、塗りつぶしを使わず「縁と飛び出し感」で表現する FPS ターゲットアイコン。
 * - 非選択時:   やや小ぶり＆控えめな輝度の細い縁（奥にある表現）
 * - ロックオン: 拡大＋最大輝度の太い二重縁＋立体オフセット弧＋四隅ブラケット（手前に飛び出して光る表現）
 */
object LauncherIconRenderer {

    fun iconTypeForDeck(deckId: String): LauncherIconType = when (deckId) {
        "easy_mic_demo" -> LauncherIconType.EASY_DEMO
        "sabera_demo" -> LauncherIconType.GLASSES
        "english_basic" -> LauncherIconType.ENGLISH
        "jp_history" -> LauncherIconType.TORII
        "it_terms" -> LauncherIconType.CODE
        "world_history" -> LauncherIconType.WORLD
        "science_basic" -> LauncherIconType.SCIENCE
        "economy_terms" -> LauncherIconType.ECONOMY
        else -> LauncherIconType.ENGLISH
    }

    fun shortLabelForDeck(deckId: String, fallbackTitle: String): String = when (deckId) {
        "easy_mic_demo" -> "お試し"
        "sabera_demo" -> "XR"
        "english_basic" -> "英単語"
        "jp_history" -> "日本史"
        "it_terms" -> "IT用語"
        "world_history" -> "世界史"
        "science_basic" -> "理科"
        "economy_terms" -> "経済"
        else -> fallbackTitle.take(4)
    }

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

        val strokePaint = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        val ink: Int
        val symbolScale: Float
        val labelScale: Float
        val offsetY: Float

        if (focused) {
            val popCx = cx - 1f
            val popCy = cy - 1.5f
            val outerR = size / 2f - 7.5f

            // 右下の立体リム弧（手前に飛び出して浮いている奥行き表現）
            strokePaint.color = Color.rgb(110, 110, 110)
            strokePaint.strokeWidth = 2.6f
            val shadowRect = RectF(
                popCx - outerR + 3.5f,
                popCy - outerR + 3.5f,
                popCx + outerR + 3.5f,
                popCy + outerR + 3.5f,
            )
            canvas.drawArc(shadowRect, 15f, 90f, false, strokePaint)

            // 四隅のロックオン・ブラケット
            strokePaint.color = Color.WHITE
            strokePaint.strokeWidth = 3.0f
            strokePaint.strokeCap = Paint.Cap.SQUARE
            val m = 2.5f
            val corner = size * 0.21f
            canvas.drawLine(m, m, m + corner, m, strokePaint)
            canvas.drawLine(m, m, m, m + corner, strokePaint)
            canvas.drawLine(size - m, m, size - m - corner, m, strokePaint)
            canvas.drawLine(size - m, m, size - m, m + corner, strokePaint)
            canvas.drawLine(m, size - m, m + corner, size - m, strokePaint)
            canvas.drawLine(m, size - m, m, size - m - corner, strokePaint)
            canvas.drawLine(size - m, size - m, size - m - corner, size - m, strokePaint)
            canvas.drawLine(size - m, size - m, size - m, size - m - corner, strokePaint)

            // 太い外周リング＋内側二重リング
            strokePaint.strokeCap = Paint.Cap.ROUND
            strokePaint.color = Color.WHITE
            strokePaint.strokeWidth = 3.6f
            canvas.drawCircle(popCx, popCy, outerR, strokePaint)

            strokePaint.color = Color.rgb(160, 160, 160)
            strokePaint.strokeWidth = 1.4f
            canvas.drawCircle(popCx, popCy, outerR - 5.0f, strokePaint)

            ink = Color.WHITE
            symbolScale = 0.22f
            labelScale = 0.165f
            offsetY = -1.5f
        } else {
            val restR = size / 2f - 13.5f
            strokePaint.color = Color.rgb(155, 155, 155)
            strokePaint.strokeWidth = 2.0f
            canvas.drawCircle(cx, cy, restR, strokePaint)

            val tickInner = restR - 2.5f
            val tickOuter = restR + 4.5f
            strokePaint.color = Color.rgb(125, 125, 125)
            strokePaint.strokeWidth = 1.8f
            canvas.drawLine(cx, cy - tickOuter, cx, cy - tickInner, strokePaint)
            canvas.drawLine(cx, cy + tickInner, cx, cy + tickOuter, strokePaint)
            canvas.drawLine(cx - tickOuter, cy, cx - tickInner, cy, strokePaint)
            canvas.drawLine(cx + tickInner, cy, cx + tickOuter, cy, strokePaint)

            ink = Color.rgb(190, 190, 190)
            symbolScale = 0.185f
            labelScale = 0.145f
            offsetY = 0f
        }

        val iconCenterY = size * 0.41f + offsetY
        drawSymbol(canvas, type, cx, iconCenterY, size * symbolScale, ink, focused)

        val labelPaint = Paint().apply {
            color = ink
            textSize = size * labelScale
            textAlign = Paint.Align.CENTER
            isFakeBoldText = focused
            isAntiAlias = true
        }
        val labelY = size * 0.74f + offsetY - (labelPaint.descent() + labelPaint.ascent()) / 2f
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
        focused: Boolean,
    ) {
        val stroke = Paint().apply {
            color = ink
            style = Paint.Style.STROKE
            strokeWidth = if (focused) 3.4f else 2.5f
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
            LauncherIconType.EASY_DEMO -> {
                // かんたん体験用のくっきり星マーク
                val path = Path()
                val outer = r * 0.82f
                val inner = r * 0.36f
                for (i in 0 until 10) {
                    val angle = Math.toRadians(-90.0 + i * 36.0)
                    val radius = if (i % 2 == 0) outer else inner
                    val px = cx + (radius * kotlin.math.cos(angle)).toFloat()
                    val py = cy + (radius * kotlin.math.sin(angle)).toFloat()
                    if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                path.close()
                canvas.drawPath(path, stroke)
            }

            LauncherIconType.GLASSES -> {
                val lensW = r * 0.92f
                val lensH = r * 0.62f
                val gap = r * 0.22f
                val leftLens = RectF(cx - gap / 2f - lensW, cy - lensH / 2f, cx - gap / 2f, cy + lensH / 2f)
                val rightLens = RectF(cx + gap / 2f, cy - lensH / 2f, cx + gap / 2f + lensW, cy + lensH / 2f)
                canvas.drawRoundRect(leftLens, 4f, 4f, stroke)
                canvas.drawRoundRect(rightLens, 4f, 4f, stroke)
                canvas.drawLine(cx - gap / 2f, cy - lensH * 0.1f, cx + gap / 2f, cy - lensH * 0.1f, stroke)
                canvas.drawCircle(rightLens.centerX(), rightLens.centerY(), if (focused) 2.8f else 2.2f, fill)
            }

            LauncherIconType.ENGLISH -> drawTextSymbol(canvas, "Aa", cx, cy, r * 1.38f, ink, focused)

            LauncherIconType.TORII -> {
                val topY = cy - r * 0.65f
                val midY = cy - r * 0.20f
                val botY = cy + r * 0.72f
                stroke.strokeWidth = if (focused) 3.8f else 3.0f
                canvas.drawLine(cx - r * 0.95f, topY, cx + r * 0.95f, topY, stroke)
                stroke.strokeWidth = if (focused) 2.8f else 2.2f
                canvas.drawLine(cx - r * 0.75f, midY, cx + r * 0.75f, midY, stroke)
                canvas.drawLine(cx - r * 0.48f, topY, cx - r * 0.54f, botY, stroke)
                canvas.drawLine(cx + r * 0.48f, topY, cx + r * 0.54f, botY, stroke)
                canvas.drawLine(cx, topY, cx, midY, stroke)
            }

            LauncherIconType.CODE -> drawTextSymbol(canvas, "</>", cx, cy, r * 1.15f, ink, focused)

            LauncherIconType.WORLD -> {
                // 地球儀シンボル（世界史）
                val gr = r * 0.78f
                canvas.drawCircle(cx, cy, gr, stroke)
                canvas.drawLine(cx - gr, cy, cx + gr, cy, stroke)
                val oval = RectF(cx - gr * 0.48f, cy - gr, cx + gr * 0.48f, cy + gr)
                canvas.drawOval(oval, stroke)
            }

            LauncherIconType.SCIENCE -> {
                // 原子・軌道シンボル（理科）
                val orbit = RectF(cx - r * 0.92f, cy - r * 0.36f, cx + r * 0.92f, cy + r * 0.36f)
                canvas.save()
                canvas.rotate(30f, cx, cy)
                canvas.drawOval(orbit, stroke)
                canvas.rotate(60f, cx, cy)
                canvas.drawOval(orbit, stroke)
                canvas.rotate(60f, cx, cy)
                canvas.drawOval(orbit, stroke)
                canvas.restore()
                canvas.drawCircle(cx, cy, r * 0.18f, fill)
            }

            LauncherIconType.ECONOMY -> {
                // 右肩上がり折れ線グラフ（ビジネス・経済）
                val path = Path().apply {
                    moveTo(cx - r * 0.85f, cy + r * 0.55f)
                    lineTo(cx - r * 0.25f, cy + r * 0.05f)
                    lineTo(cx + r * 0.15f, cy + r * 0.28f)
                    lineTo(cx + r * 0.80f, cy - r * 0.55f)
                }
                canvas.drawPath(path, stroke)
                canvas.drawLine(cx + r * 0.40f, cy - r * 0.55f, cx + r * 0.80f, cy - r * 0.55f, stroke)
                canvas.drawLine(cx + r * 0.80f, cy - r * 0.15f, cx + r * 0.80f, cy - r * 0.55f, stroke)
            }

            LauncherIconType.PREV_PAGE -> {
                // 大きめな < シェブロン
                stroke.strokeWidth = if (focused) 4.4f else 3.4f
                val path = Path().apply {
                    moveTo(cx + r * 0.35f, cy - r * 0.65f)
                    lineTo(cx - r * 0.40f, cy)
                    lineTo(cx + r * 0.35f, cy + r * 0.65f)
                }
                canvas.drawPath(path, stroke)
            }

            LauncherIconType.NEXT_PAGE -> {
                // 大きめな > シェブロン
                stroke.strokeWidth = if (focused) 4.4f else 3.4f
                val path = Path().apply {
                    moveTo(cx - r * 0.35f, cy - r * 0.65f)
                    lineTo(cx + r * 0.40f, cy)
                    lineTo(cx - r * 0.35f, cy + r * 0.65f)
                }
                canvas.drawPath(path, stroke)
            }

            LauncherIconType.SPEAKER_ON, LauncherIconType.SPEAKER_OFF -> {
                // スピーカー本体
                val path = Path().apply {
                    moveTo(cx - r * 0.65f, cy - r * 0.25f)
                    lineTo(cx - r * 0.25f, cy - r * 0.25f)
                    lineTo(cx + r * 0.15f, cy - r * 0.62f)
                    lineTo(cx + r * 0.15f, cy + r * 0.62f)
                    lineTo(cx - r * 0.25f, cy + r * 0.25f)
                    lineTo(cx - r * 0.65f, cy + r * 0.25f)
                    close()
                }
                canvas.drawPath(path, stroke)
                if (type == LauncherIconType.SPEAKER_ON) {
                    val arc1 = RectF(cx + r * 0.05f, cy - r * 0.42f, cx + r * 0.58f, cy + r * 0.42f)
                    canvas.drawArc(arc1, -55f, 110f, false, stroke)
                    val arc2 = RectF(cx + r * 0.22f, cy - r * 0.66f, cx + r * 0.88f, cy + r * 0.66f)
                    canvas.drawArc(arc2, -55f, 110f, false, stroke)
                } else {
                    canvas.drawLine(cx + r * 0.32f, cy - r * 0.32f, cx + r * 0.80f, cy + r * 0.32f, stroke)
                    canvas.drawLine(cx + r * 0.80f, cy - r * 0.32f, cx + r * 0.32f, cy + r * 0.32f, stroke)
                }
            }

            LauncherIconType.MIC_ON, LauncherIconType.MIC_OFF -> {
                // マイクカプセル
                val cap = RectF(cx - r * 0.28f, cy - r * 0.72f, cx + r * 0.28f, cy + r * 0.12f)
                canvas.drawRoundRect(cap, r * 0.28f, r * 0.28f, stroke)
                // U 字スタンド
                val holder = RectF(cx - r * 0.50f, cy - r * 0.28f, cx + r * 0.50f, cy + r * 0.38f)
                canvas.drawArc(holder, 0f, 180f, false, stroke)
                canvas.drawLine(cx, cy + r * 0.38f, cx, cy + r * 0.72f, stroke)
                canvas.drawLine(cx - r * 0.35f, cy + r * 0.72f, cx + r * 0.35f, cy + r * 0.72f, stroke)
                if (type == LauncherIconType.MIC_OFF) {
                    // 斜線（ミュート）
                    canvas.drawLine(cx - r * 0.68f, cy - r * 0.62f, cx + r * 0.68f, cy + r * 0.62f, stroke)
                }
            }

            LauncherIconType.TIMER -> {
                // ストップウォッチ
                canvas.drawCircle(cx, cy + r * 0.08f, r * 0.66f, stroke)
                canvas.drawLine(cx - r * 0.25f, cy - r * 0.76f, cx + r * 0.25f, cy - r * 0.76f, stroke)
                canvas.drawLine(cx, cy + r * 0.08f, cx, cy - r * 0.32f, stroke)
                canvas.drawLine(cx, cy + r * 0.08f, cx + r * 0.34f, cy + r * 0.24f, stroke)
            }

            LauncherIconType.START_PLAY -> {
                // 再生 ▶ 三角形
                val path = Path().apply {
                    moveTo(cx - r * 0.38f, cy - r * 0.62f)
                    lineTo(cx + r * 0.64f, cy)
                    lineTo(cx - r * 0.38f, cy + r * 0.62f)
                    close()
                }
                canvas.drawPath(path, stroke)
            }

            LauncherIconType.BACK_ARROW -> {
                // 戻る矢印 ↩
                val path = Path().apply {
                    moveTo(cx - r * 0.58f, cy - r * 0.15f)
                    lineTo(cx + r * 0.28f, cy - r * 0.15f)
                    lineTo(cx + r * 0.55f, cy + r * 0.15f)
                    lineTo(cx + r * 0.55f, cy + r * 0.55f)
                    lineTo(cx - r * 0.10f, cy + r * 0.55f)
                }
                canvas.drawPath(path, stroke)
                canvas.drawLine(cx - r * 0.58f, cy - r * 0.15f, cx - r * 0.22f, cy - r * 0.50f, stroke)
                canvas.drawLine(cx - r * 0.58f, cy - r * 0.15f, cx - r * 0.22f, cy + r * 0.20f, stroke)
            }

            LauncherIconType.CLOSE -> {
                // くっきりした × マーク（閉じる）
                val d = r * 0.56f
                stroke.strokeWidth = if (focused) 3.8f else 2.8f
                canvas.drawLine(cx - d, cy - d, cx + d, cy + d, stroke)
                canvas.drawLine(cx + d, cy - d, cx - d, cy + d, stroke)
            }
        }
    }

    private fun drawTextSymbol(
        canvas: Canvas,
        text: String,
        cx: Float,
        cy: Float,
        textSizePx: Float,
        ink: Int,
        focused: Boolean,
    ) {
        val textPaint = Paint().apply {
            color = ink
            textSize = textSizePx
            textAlign = Paint.Align.CENTER
            isFakeBoldText = focused
            isAntiAlias = true
        }
        val y = cy - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(text, cx, y, textPaint)
    }
}

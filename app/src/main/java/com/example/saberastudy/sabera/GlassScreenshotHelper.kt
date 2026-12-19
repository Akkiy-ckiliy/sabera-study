package com.example.saberastudy.sabera

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Environment
import android.provider.MediaStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SavedGlassScreenshot(
    val bitmap: Bitmap,
    val fileName: String,
    val savedLocation: String,
)

/**
 * SABERA SDK 1.3.1 の captureScreenshot() が返す 640×480 緑輝度（307,200 バイト）を
 * PNG 画像へ変換し、スマホの Pictures/SaberaStudy フォルダへ保存する。
 */
object GlassScreenshotHelper {

    const val WIDTH = 640
    const val HEIGHT = 480
    private const val EXPECTED_BYTES = WIDTH * HEIGHT

    fun decodeToBitmap(pixels: ByteArray): Bitmap {
        require(pixels.size >= EXPECTED_BYTES) {
            "画面データサイズが不足しています (${pixels.size} / $EXPECTED_BYTES バイト)"
        }
        val argb = IntArray(EXPECTED_BYTES)
        for (i in 0 until EXPECTED_BYTES) {
            val g = pixels[i].toInt() and 0xFF
            // SABERA の緑 Micro LED の見え方を再現（黒背景 + 鮮明な緑発光）
            val r = (g * 0.12f).toInt()
            val b = (g * 0.35f).toInt()
            argb[i] = Color.rgb(r, g, b)
        }
        return Bitmap.createBitmap(argb, WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
    }

    fun savePngToGallery(context: Context, bitmap: Bitmap): SavedGlassScreenshot {
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "sabera_$timestamp.png"
        val relativePath = "${Environment.DIRECTORY_PICTURES}/SaberaStudy"

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, relativePath)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }

        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("ギャラリーへの保存先を作成できませんでした")

        try {
            resolver.openOutputStream(uri)?.use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    error("PNG 圧縮に失敗しました")
                }
            } ?: error("出力ストリームを開けませんでした")

            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } catch (e: Throwable) {
            resolver.delete(uri, null, null)
            throw e
        }

        return SavedGlassScreenshot(
            bitmap = bitmap,
            fileName = fileName,
            savedLocation = "$relativePath/$fileName",
        )
    }
}

package com.quotexauto.omega

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

/**
 * Local on-device OCR of the Quotex HH:mm:ss clock and the MM:SS M1 countdown.
 * Captured pixels are processed locally; no screenshot is sent to a remote OCR service.
 */
class QuotexScreenClockReader : AutoCloseable {
    private val recognizer: TextRecognizer =
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    fun read(bitmap: Bitmap): QuotexClockText {
        if (bitmap.width < 500 || bitmap.height < 250) return QuotexClockText(null, null)
        val clockText = recognizeRegion(bitmap, 0.11f, 0.19f, 0.25f, 0.33f)
        val countdownText = recognizeRegion(bitmap, 0.59f, 0.47f, 0.70f, 0.64f)
        return QuotexClockText(clockText, countdownText)
    }

    private fun recognizeRegion(
        source: Bitmap,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float
    ): String? {
        val x = (source.width * left).toInt().coerceIn(0, source.width - 1)
        val y = (source.height * top).toInt().coerceIn(0, source.height - 1)
        val endX = (source.width * right).toInt().coerceIn(x + 1, source.width)
        val endY = (source.height * bottom).toInt().coerceIn(y + 1, source.height)
        val crop = Bitmap.createBitmap(source, x, y, endX - x, endY - y)
        val enlarged = Bitmap.createScaledBitmap(crop, crop.width * 2, crop.height * 2, true)
        return try {
            Tasks.await(recognizer.process(InputImage.fromBitmap(enlarged, 0))).text
        } catch (_: Exception) {
            null
        } finally {
            if (enlarged !== crop) enlarged.recycle()
            crop.recycle()
        }
    }

    override fun close() {
        recognizer.close()
    }
}

package com.quotexauto.omega

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

/**
 * Local on-device OCR of the Quotex HH:mm:ss clock and the moving M1 countdown.
 * Captured pixels are processed locally; no screenshot is sent to a remote OCR service.
 */
class QuotexScreenClockReader : AutoCloseable {
    private val recognizer: TextRecognizer =
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    fun read(bitmap: Bitmap): QuotexClockText {
        if (bitmap.width < 500 || bitmap.height < 250) {
            return QuotexClockText(null, null)
        }

        // Quotex shows the platform clock and its UTC marker in the upper-left.
        val clockText = recognizeRegion(bitmap, 0.105f, 0.18f, 0.27f, 0.35f)

        // The MM:SS badge follows the horizontal current-price line, so its Y
        // coordinate is not fixed. Scan a narrow vertical strip around the
        // chart's current-time marker instead of the old fixed 47%-64% band.
        // This strip contains the badge in both upper and lower price positions.
        val countdownText = recognizeRegion(bitmap, 0.50f, 0.18f, 0.68f, 0.96f)

        return QuotexClockText(
            clockText = clockText,
            countdownText = countdownText,
            utcLabelDetected = QuotexClockParser.hasUtcTimezoneLabel(clockText)
        )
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

package com.quotexauto.omega

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min

data class PixelScreenBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
)

/**
 * A screen-space exclusion rectangle expressed as normalized fractions.
 * Fractions keep the mask aligned when MediaProjection scales the captured frame.
 */
data class NormalizedScreenRegion(
    val leftFraction: Double,
    val topFraction: Double,
    val rightFraction: Double,
    val bottomFraction: Double
) {
    init {
        require(leftFraction.isFinite() && topFraction.isFinite())
        require(rightFraction.isFinite() && bottomFraction.isFinite())
        require(leftFraction >= 0.0 && topFraction >= 0.0)
        require(rightFraction <= 1.0 && bottomFraction <= 1.0)
        require(rightFraction > leftFraction && bottomFraction > topFraction)
    }

    fun toPixelBounds(width: Int, height: Int): PixelScreenBounds? {
        if (width <= 0 || height <= 0) return null
        val left = floor(leftFraction * width).toInt().coerceIn(0, width - 1)
        val top = floor(topFraction * height).toInt().coerceIn(0, height - 1)
        val right = ceil(rightFraction * width).toInt().coerceIn(left + 1, width)
        val bottom = ceil(bottomFraction * height).toInt().coerceIn(top + 1, height)
        return PixelScreenBounds(left, top, right, bottom)
    }

    companion object {
        fun fromScreenBounds(
            left: Int,
            top: Int,
            right: Int,
            bottom: Int,
            screenWidth: Int,
            screenHeight: Int
        ): NormalizedScreenRegion? {
            if (screenWidth <= 0 || screenHeight <= 0) return null
            val clippedLeft = left.coerceIn(0, screenWidth)
            val clippedTop = top.coerceIn(0, screenHeight)
            val clippedRight = right.coerceIn(0, screenWidth)
            val clippedBottom = bottom.coerceIn(0, screenHeight)
            if (clippedRight <= clippedLeft || clippedBottom <= clippedTop) return null
            return NormalizedScreenRegion(
                leftFraction = clippedLeft.toDouble() / screenWidth,
                topFraction = clippedTop.toDouble() / screenHeight,
                rightFraction = clippedRight.toDouble() / screenWidth,
                bottomFraction = clippedBottom.toDouble() / screenHeight
            )
        }
    }
}

/**
 * Bounded temporal image cache for candle-chart continuity checks.
 * Stores only three small RGB_565 chart crops (not full screenshots).
 */
class CaptureFrameHistory(private val capacity: Int = 3) {
    private val frames = ArrayDeque<Bitmap>()

    @Synchronized
    fun observe(
        source: Bitmap,
        excludedRegion: NormalizedScreenRegion? = null
    ): Boolean {
        val snapshot = createSnapshot(source, excludedRegion) ?: return true
        val previous = frames.lastOrNull()
        val changed = previous == null || hasMeaningfulChange(previous, snapshot)
        frames.addLast(snapshot)
        while (frames.size > capacity.coerceAtLeast(1)) {
            frames.removeFirst().recycle()
        }
        return changed
    }

    @Synchronized
    fun clear() {
        while (frames.isNotEmpty()) frames.removeFirst().recycle()
    }

    @Synchronized
    fun retainedFrames(): Int = frames.size

    private fun createSnapshot(
        source: Bitmap,
        excludedRegion: NormalizedScreenRegion?
    ): Bitmap? {
        var crop: Bitmap? = null
        var scaled: Bitmap? = null
        var output: Bitmap? = null
        try {
            val left = (source.width * 0.015f).toInt().coerceIn(0, source.width - 1)
            val right = (source.width * 0.94f).toInt().coerceIn(left + 1, source.width)
            val top = (source.height * 0.12f).toInt().coerceIn(0, source.height - 1)
            val bottom = (source.height * 0.74f).toInt().coerceIn(top + 1, source.height)
            val cropped = Bitmap.createBitmap(source, left, top, right - left, bottom - top)
            crop = cropped
            val factor = min(1.0, min(420.0 / cropped.width, 760.0 / cropped.height))
            val width = (cropped.width * factor).toInt().coerceAtLeast(1)
            val height = (cropped.height * factor).toInt().coerceAtLeast(1)
            val resized = Bitmap.createScaledBitmap(cropped, width, height, false)
            scaled = resized
            output = resized.copy(Bitmap.Config.RGB_565, true)

            val sourceMask = excludedRegion?.toPixelBounds(source.width, source.height)
            if (sourceMask != null) {
                val maskLeft = sourceMask.left.coerceIn(left, right)
                val maskTop = sourceMask.top.coerceIn(top, bottom)
                val maskRight = sourceMask.right.coerceIn(left, right)
                val maskBottom = sourceMask.bottom.coerceIn(top, bottom)
                if (maskRight > maskLeft && maskBottom > maskTop) {
                    val outLeft = floor((maskLeft - left).toDouble() * width / cropped.width)
                        .toInt().coerceIn(0, width - 1)
                    val outTop = floor((maskTop - top).toDouble() * height / cropped.height)
                        .toInt().coerceIn(0, height - 1)
                    val outRight = ceil((maskRight - left).toDouble() * width / cropped.width)
                        .toInt().coerceIn(outLeft + 1, width)
                    val outBottom = ceil((maskBottom - top).toDouble() * height / cropped.height)
                        .toInt().coerceIn(outTop + 1, height)
                    val maskWidth = outRight - outLeft
                    val maskHeight = outBottom - outTop
                    val blackPixels = IntArray(maskWidth * maskHeight)
                    java.util.Arrays.fill(blackPixels, Color.BLACK)
                    output?.setPixels(
                        blackPixels, 0, maskWidth, outLeft, outTop, maskWidth, maskHeight
                    )
                }
            }

            val completed = output ?: return null
            output = null
            return completed
        } catch (_: RuntimeException) {
            return null
        } catch (_: OutOfMemoryError) {
            return null
        } finally {
            output?.let { if (!it.isRecycled) it.recycle() }
            if (scaled != null && scaled !== crop && !scaled.isRecycled) scaled.recycle()
            if (crop != null && !crop.isRecycled) crop.recycle()
        }
    }

    private fun hasMeaningfulChange(previous: Bitmap, current: Bitmap): Boolean {
        if (previous.width != current.width || previous.height != current.height) return true
        val columns = 32
        val rows = 24
        var changed = 0
        var samples = 0
        for (row in 0 until rows) {
            val y = ((row + 0.5) * current.height / rows).toInt().coerceIn(0, current.height - 1)
            for (column in 0 until columns) {
                val x = ((column + 0.5) * current.width / columns).toInt().coerceIn(0, current.width - 1)
                val a = previous.getPixel(x, y)
                val b = current.getPixel(x, y)
                val delta = kotlin.math.abs(((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)) +
                    kotlin.math.abs(((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)) +
                    kotlin.math.abs((a and 0xFF) - (b and 0xFF))
                if (delta >= 42) changed++
                samples++
            }
        }
        return changed.toDouble() / samples.coerceAtLeast(1) >= 0.0025
    }
}

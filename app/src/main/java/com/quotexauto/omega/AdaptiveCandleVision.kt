package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class AdaptiveCandlePalette(
    val bullishHue: Float,
    val bearishHue: Float,
    val adaptive: Boolean,
    val label: String
) {
    fun classify(color: Int): Int {
        val r = ((color shr 16) and 0xFF) / 255f
        val g = ((color shr 8) and 0xFF) / 255f
        val blue = (color and 0xFF) / 255f
        val maximum = max(r, max(g, blue))
        val minimum = min(r, min(g, blue))
        val delta = maximum - minimum
        if (maximum < 0.22f || delta / maximum.coerceAtLeast(0.0001f) < 0.30f) return 0
        val hue = when {
            delta == 0f -> 0f
            maximum == r -> 60f * (((g - blue) / delta) % 6f)
            maximum == g -> 60f * (((blue - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }
        val bullDistance = hueDistance(hue, bullishHue)
        val bearDistance = hueDistance(hue, bearishHue)
        if (min(bullDistance, bearDistance) > 42f) return 0
        return if (bullDistance <= bearDistance) 1 else -1
    }

    companion object {
        private fun rgbToHsv(color: Int, out: FloatArray) {
            val r = ((color shr 16) and 0xFF) / 255f
            val g = ((color shr 8) and 0xFF) / 255f
            val b = (color and 0xFF) / 255f
            val maximum = max(r, max(g, b))
            val minimum = min(r, min(g, b))
            val delta = maximum - minimum
            val hue = when {
                delta == 0f -> 0f
                maximum == r -> 60f * (((g - b) / delta) % 6f)
                maximum == g -> 60f * (((b - r) / delta) + 2f)
                else -> 60f * (((r - g) / delta) + 4f)
            }
            out[0] = (if (hue < 0f) hue + 360f else hue)
            out[1] = if (maximum == 0f) 0f else delta / maximum
            out[2] = maximum
        }

        private fun hueDistance(a: Float, b: Float): Float {
            val d = abs(a - b) % 360f
            return min(d, 360f - d)
        }

        fun estimate(pixels: IntArray): AdaptiveCandlePalette {
            val histogram = IntArray(36)
            val hsv = FloatArray(3)
            val stride = max(1, pixels.size / 80_000)
            var sampled = 0
            for (index in pixels.indices step stride) {
                rgbToHsv(pixels[index], hsv)
                if (hsv[1] < 0.42f || hsv[2] < 0.24f) continue
                histogram[(hsv[0].toInt() / 10).coerceIn(0, 35)]++
                sampled++
            }
            if (sampled < 80) return standard()

            fun neighborhood(bin: Int): Int =
                histogram[(bin + 35) % 36] + histogram[bin] + histogram[(bin + 1) % 36]

            val first = (0 until 36).maxByOrNull { neighborhood(it) } ?: return standard()
            val firstStrength = neighborhood(first)
            val second = (0 until 36)
                .filter { hueDistance(it * 10f + 5f, first * 10f + 5f) >= 48f }
                .maxByOrNull { neighborhood(it) } ?: return standard()
            val secondStrength = neighborhood(second)
            if (secondStrength < max(12, (firstStrength * 0.10f).toInt())) return standard()

            val firstHue = first * 10f + 5f
            val secondHue = second * 10f + 5f
            // Conventional palettes put bullish candles in the green/cyan/blue
            // half of the hue wheel and bearish candles in the warm/red half.
            val firstBullish = hueDistance(firstHue, 145f) < hueDistance(secondHue, 145f)
            val bull = if (firstBullish) firstHue else secondHue
            val bear = if (firstBullish) secondHue else firstHue
            return AdaptiveCandlePalette(
                bullishHue = bull,
                bearishHue = bear,
                adaptive = true,
                label = "ألوان متكيفة: صعود " + bull.toInt() + "° / هبوط " + bear.toInt() + "°"
            )
        }

        fun standard() = AdaptiveCandlePalette(
            bullishHue = 120f,
            bearishHue = 5f,
            adaptive = false,
            label = "ألوان قياسية: أخضر/أحمر"
        )
    }
}

data class ChartVerticalRegion(
    val top: Int,
    val bottomExclusive: Int,
    val confidence: Double
) {
    val height: Int get() = bottomExclusive - top
}

/**
 * Finds the broadest dense candle-colour band in a generous screen area.
 * Small isolated bands (buttons, indicator legends and floating labels) are
 * rejected by minimum height and multi-row activity requirements.
 */
object ChartRegionDetector {
    fun detect(
        pixels: IntArray,
        width: Int,
        height: Int,
        palette: AdaptiveCandlePalette
    ): ChartVerticalRegion? {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return null
        val firstRow = (height * 0.06f).toInt().coerceIn(0, height - 1)
        val lastRow = (height * 0.88f).toInt().coerceIn(firstRow + 1, height)
        val counts = IntArray(height)
        val xStep = max(1, width / 480)
        for (y in firstRow until lastRow) {
            var count = 0
            var x = (width * 0.01f).toInt()
            val endX = (width * 0.95f).toInt().coerceAtMost(width)
            while (x < endX) {
                if (palette.classify(pixels[y * width + x]) != 0) count++
                x += xStep
            }
            counts[y] = count
        }

        val threshold = max(2, (width / xStep * 0.0015f).toInt())
        val runs = mutableListOf<Pair<Int, Int>>()
        var start = -1
        var lastActive = -1
        for (y in firstRow until lastRow) {
            if (counts[y] >= threshold) {
                if (start < 0) start = y
                lastActive = y
            } else if (start >= 0 && y - lastActive > max(8, height / 100)) {
                if (lastActive - start >= height * 0.18f) runs.add(start to (lastActive + 1))
                start = -1
                lastActive = -1
            }
        }
        if (start >= 0 && lastActive - start >= height * 0.18f) {
            runs.add(start to (lastActive + 1))
        }
        val best = runs.maxByOrNull { (top, bottom) ->
            val activity = (top until bottom).sumOf { counts[it].toLong() }
            activity * (bottom - top).toLong()
        } ?: return null
        val bandHeight = best.second - best.first
        if (bandHeight < height * 0.24f) return null
        val activeRows = (best.first until best.second).count { counts[it] >= threshold }
        val confidence = (activeRows.toDouble() / bandHeight).coerceIn(0.0, 1.0)
        return ChartVerticalRegion(best.first, best.second, confidence)
    }
}


/** True only when a neighbouring pixel belongs to the same directional candle component. */
internal fun belongsToSameCandleComponent(seedKind: Int, neighbourKind: Int): Boolean =
    seedKind != 0 && seedKind == neighbourKind

package com.quotexauto.omega

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class CandleVisionResult(
    val candles: List<MarketCandle>,
    val reason: String,
    val bodyCandidates: Int = 0
)

data class ChartRegion(
    val leftPercent: Float = 0.12f,
    val topPercent: Float = 0.19f,
    val rightPercent: Float = 0.60f,
    val bottomPercent: Float = 0.89f
) {
    fun normalized(): ChartRegion {
        val left = leftPercent.coerceIn(0f, 0.30f)
        val right = rightPercent.coerceIn(left + 0.40f, 1f)
        val top = topPercent.coerceIn(0.05f, 0.65f)
        val bottom = bottomPercent.coerceIn(top + 0.20f, 0.98f)
        return ChartRegion(left, top, right, bottom)
    }
}

private data class CandleBodyVote(
    val centerX: Double,
    val color: Int,
    val width: Int,
    val row: Int
)

private data class CandleBodyCandidate(
    val centerX: Double,
    val color: Int,
    val bodyWidth: Double,
    val supportRows: Int
)

/**
 * Screenshot candle estimator.
 *
 * It detects repeated horizontal body runs row-by-row, rather than joining every
 * coloured pixel in a whole vertical column. Long same-colour runs are divided
 * using the observed body-width mode, which prevents touching candles from
 * becoming one oversized pseudo-candle.
 *
 * OHLC values remain relative image geometry, not broker-native prices.
 */
object CandleVision {
    fun extract(
        bitmap: Bitmap,
        suppliedRegion: ChartRegion = ChartRegion()
    ): CandleVisionResult {
        if (bitmap.width < 160 || bitmap.height < 160) {
            return CandleVisionResult(emptyList(), "دقة لقطة الشاشة منخفضة جداً.")
        }

        val region = suppliedRegion.normalized()
        val left = (bitmap.width * region.leftPercent).toInt().coerceIn(0, bitmap.width - 1)
        val right = (bitmap.width * region.rightPercent).toInt().coerceIn(left + 1, bitmap.width)
        val top = (bitmap.height * region.topPercent).toInt().coerceIn(0, bitmap.height - 1)
        val bottom = (bitmap.height * region.bottomPercent).toInt().coerceIn(top + 1, bitmap.height)
        val width = right - left
        val height = bottom - top

        if (width < 80 || height < 80) {
            return CandleVisionResult(
                emptyList(),
                "إطار الرسم ضيق جداً للتحليل؛ وسّع حدود القص الأفقية والرأسية."
            )
        }

        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, left, top, width, height)
        return analyzePixels(width, height, pixels)
    }

    /**
     * Pure pixel-array entry point so segmentation can be unit-tested without
     * Android bitmap mocks or a live screen-capture session.
     */
    internal fun analyzePixels(
        width: Int,
        height: Int,
        pixels: IntArray
    ): CandleVisionResult {
        if (width < 80 || height < 80 || pixels.size < width * height) {
            return CandleVisionResult(emptyList(), "مساحة البكسلات غير كافية لتحليل الشموع.")
        }

        // Estimate the typical filled candle-body width from repeated same-colour
        // horizontal runs. The 3..16 range covers narrow bodies and normal zoom.
        val widthHistogram = IntArray(17)
        for (y in 0 until height) {
            var x = 0
            while (x < width) {
                val color = candleColor(pixels[y * width + x])
                if (color == 0) {
                    x++
                    continue
                }
                var end = x + 1
                while (end < width && candleColor(pixels[y * width + end]) == color) end++
                val runWidth = end - x
                if (runWidth in 3..16) widthHistogram[runWidth]++
                x = end
            }
        }

        var typicalBodyWidth = 8
        var strongestWidthCount = 0
        for (candidateWidth in 3..16) {
            if (widthHistogram[candidateWidth] > strongestWidthCount) {
                strongestWidthCount = widthHistogram[candidateWidth]
                typicalBodyWidth = candidateWidth
            }
        }

        val votes = ArrayList<CandleBodyVote>()
        val maxRunWidth = min(width, max(48, typicalBodyWidth * 10))

        // Each row is segmented independently. A touching run of two or more
        // same-colour bodies is split into estimated individual body-width slices.
        for (y in 0 until height) {
            var x = 0
            while (x < width) {
                val color = candleColor(pixels[y * width + x])
                if (color == 0) {
                    x++
                    continue
                }

                var end = x + 1
                while (end < width && candleColor(pixels[y * width + end]) == color) end++
                val runWidth = end - x

                if (runWidth in 2..maxRunWidth) {
                    val pieces = if (runWidth <= typicalBodyWidth * 1.55) {
                        1
                    } else {
                        max(2, (runWidth.toDouble() / typicalBodyWidth).roundToInt())
                    }

                    for (piece in 0 until pieces) {
                        val segmentStart = x + (piece * runWidth) / pieces
                        val segmentEnd = x + ((piece + 1) * runWidth) / pieces - 1
                        if (segmentEnd >= segmentStart) {
                            votes.add(
                                CandleBodyVote(
                                    centerX = (segmentStart + segmentEnd) / 2.0,
                                    color = color,
                                    width = segmentEnd - segmentStart + 1,
                                    row = y
                                )
                            )
                        }
                    }
                }
                x = end
            }
        }

        if (votes.isEmpty()) {
            return CandleVisionResult(
                emptyList(),
                "لم تُكتشف أجسام شموع حمراء أو خضراء داخل إطار الرسم. عدّل حدود القص وتأكد من ظهور الشموع."
            )
        }

        val sortedVotes = votes.sortedBy { it.centerX }
        val tolerance = max(2.0, typicalBodyWidth * 0.35)
        val clusters = ArrayList<MutableList<CandleBodyVote>>()

        for (vote in sortedVotes) {
            val current = clusters.lastOrNull()
            val currentCenter = current?.let { median(it.map(CandleBodyVote::centerX)) }
            if (current == null || currentCenter == null ||
                abs(vote.centerX - currentCenter) > tolerance
            ) {
                clusters.add(mutableListOf(vote))
            } else {
                current.add(vote)
            }
        }

        val minimumSupportRows = max(3, height / 180)
        val candidates = clusters.mapNotNull { cluster ->
            val supportRows = cluster.map(CandleBodyVote::row).distinct().size
            if (supportRows < minimumSupportRows) return@mapNotNull null
            val greenVotes = cluster.count { it.color > 0 }
            val redVotes = cluster.count { it.color < 0 }
            if (greenVotes == redVotes) return@mapNotNull null
            CandleBodyCandidate(
                centerX = median(cluster.map(CandleBodyVote::centerX)),
                color = if (greenVotes > redVotes) 1 else -1,
                bodyWidth = median(cluster.map { it.width.toDouble() }).coerceIn(2.0, 20.0),
                supportRows = supportRows
            )
        }.sortedBy { it.centerX }

        val extracted = ArrayList<Pair<Int, MarketCandle>>()
        for (candidate in candidates) {
            val center = candidate.centerX.roundToInt().coerceIn(0, width - 1)
            val halfBody = max(1, (candidate.bodyWidth / 2.0).roundToInt())
            val bodyLeft = (center - halfBody).coerceAtLeast(0)
            val bodyRight = (center + halfBody).coerceAtMost(width - 1)
            val sampleWidth = bodyRight - bodyLeft + 1
            val bodyThreshold = max(2, ceil(sampleWidth * 0.42).toInt())
            val bodyRows = ArrayList<Int>()

            for (y in 0 until height) {
                var sameColourPixels = 0
                var oppositeColourPixels = 0
                for (x in bodyLeft..bodyRight) {
                    when (candleColor(pixels[y * width + x])) {
                        candidate.color -> sameColourPixels++
                        -candidate.color -> oppositeColourPixels++
                    }
                }
                if (sameColourPixels >= bodyThreshold &&
                    sameColourPixels >= oppositeColourPixels * 2
                ) bodyRows.add(y)
            }

            if (bodyRows.isEmpty()) continue
            val bodyTop = bodyRows.first()
            val bodyBottom = bodyRows.last()

            // The wick is normally one or two pixels around the body's centre.
            // A narrow window avoids borrowing a neighbouring candle's high/low.
            val wickRadius = max(1, (halfBody * 0.45).roundToInt()).coerceAtMost(2)
            val wickLeft = (center - wickRadius).coerceAtLeast(0)
            val wickRight = (center + wickRadius).coerceAtMost(width - 1)
            var highY = bodyTop
            var lowY = bodyBottom
            for (y in 0 until height) {
                var found = false
                for (x in wickLeft..wickRight) {
                    if (candleColor(pixels[y * width + x]) == candidate.color) {
                        found = true
                        break
                    }
                }
                if (found) {
                    highY = min(highY, y)
                    lowY = max(lowY, y)
                }
            }

            val bodyHigh = ((height - bodyTop).toDouble() / height * 100.0)
                .coerceIn(0.0, 100.0)
            val bodyLow = ((height - bodyBottom).toDouble() / height * 100.0)
                .coerceIn(0.0, 100.0)
            val high = ((height - highY).toDouble() / height * 100.0)
                .coerceIn(0.0, 100.0)
            val low = ((height - lowY).toDouble() / height * 100.0)
                .coerceIn(0.0, 100.0)

            val bullish = candidate.color > 0
            val open = if (bullish) bodyLow else bodyHigh
            val close = if (bullish) bodyHigh else bodyLow
            val candle = MarketCandle(
                open = open,
                high = max(high, max(open, close)),
                low = min(low, min(open, close)),
                close = close
            )

            if (candle.isValid()) extracted.add(center to candle)
        }

        // Remove only near-identical centre detections. Normal neighbouring
        // candles at this zoom are farther apart than this narrow tolerance.
        val ordered = ArrayList<Pair<Int, MarketCandle>>()
        for (item in extracted.sortedBy { it.first }) {
            val previous = ordered.lastOrNull()
            if (previous == null || item.first - previous.first > max(3.0, tolerance).roundToInt()) {
                ordered.add(item)
            } else {
                val previousRange = previous.second.high - previous.second.low
                val currentRange = item.second.high - item.second.low
                if (currentRange > previousRange) ordered[ordered.lastIndex] = item
            }
        }

        val required = FiveStrategyCoordinator.MIN_CANDLES + 1
        val reason = when {
            ordered.isEmpty() ->
                "لم تُستخرج شموع صالحة بعد فصل الأجسام؛ حرّك حدود القص لتشمل الرسم فقط."
            ordered.size < required ->
                "اكتُشفت " + ordered.size + " شمعة بعد فصل الأجسام؛ المطلوب " + required +
                    " (30 مغلقة + الحالية). وسّع منطقة الرسم أو أظهر شموعاً أكثر."
            else ->
                "اكتُشفت " + ordered.size + " شمعة؛ " + (ordered.size - 1) +
                    " مغلقة وواحدة قيد التكوين استُبعدت من القرار."
        }

        return CandleVisionResult(
            candles = ordered.map { it.second },
            reason = reason,
            bodyCandidates = candidates.size
        )
    }

    private fun candleColor(pixel: Int): Int {
        val red = (pixel shr 16) and 0xFF
        val green = (pixel shr 8) and 0xFF
        val blue = pixel and 0xFF
        val isGreen = green >= 60 && green - red >= 16 && green - blue >= 8
        val isRed = red >= 60 && red - green >= 16 && red - blue >= 12
        return when {
            isGreen -> 1
            isRed -> -1
            else -> 0
        }
    }

    private fun median(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 0) {
            (sorted[middle - 1] + sorted[middle]) / 2.0
        } else {
            sorted[middle]
        }
    }
}

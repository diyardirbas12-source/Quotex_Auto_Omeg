package com.quotexauto.omega

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class CandleReadResult(
    val candles: List<VisualCandle>,
    val visualQuality: Double,
    val rejectedGroups: Int,
    val roiDescription: String
)

/**
 * Reads red/green candle shapes from a user-authorized Android screen capture.
 * It does not read Quotex account data or send orders.
 */
object CandleVision {
    fun extract(bitmap: Bitmap, requestedRightEdge: Float): CandleReadResult {
        if (bitmap.width < 160 || bitmap.height < 120) {
            return CandleReadResult(emptyList(), 0.0, 0, "Frame too small")
        }

        val width = bitmap.width
        val height = bitmap.height
        val rightFraction = requestedRightEdge.coerceIn(0.60f, 0.99f)
        val left = (width * 0.025f).roundToInt().coerceIn(0, width - 2)
        val right = (width * rightFraction).roundToInt().coerceIn(left + 1, width - 1)
        val top = (height * 0.18f).roundToInt().coerceIn(0, height - 2)
        val bottom = (height * 0.88f).roundToInt().coerceIn(top + 1, height - 1)
        val roiWidth = right - left
        val roiHeight = bottom - top

        val columns = Array(roiWidth) { ArrayList<Pair<Int, Boolean>>() }
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        for (x in 0 until roiWidth) {
            val screenX = left + x
            val points = columns[x]
            for (screenY in top until bottom) {
                val color = pixels[screenY * width + screenX]
                val red = Color.red(color)
                val green = Color.green(color)
                val blue = Color.blue(color)
                val isGreen = green >= 82 && green > red * 1.22 && green > blue * 1.12
                val isRed = red >= 105 && red > green * 1.22 && red > blue * 1.12
                if (isGreen || isRed) points.add((screenY - top) to isGreen)
            }
        }

        val active = BooleanArray(roiWidth) { x -> columns[x].size >= 2 }
        val groups = mutableListOf<IntRange>()
        var start = -1
        var lastActive = -1
        for (x in 0 until roiWidth) {
            if (active[x]) {
                if (start < 0) start = x
                lastActive = x
            } else if (start >= 0 && x - lastActive > 2) {
                groups.add(start..lastActive)
                start = -1
                lastActive = -1
            }
        }
        if (start >= 0) groups.add(start..lastActive)

        val candles = mutableListOf<VisualCandle>()
        var rejected = 0

        for (group in groups) {
            val groupWidth = group.last - group.first + 1
            if (groupWidth > 15) {
                rejected++
                continue
            }

            val points = mutableListOf<Pair<Int, Boolean>>()
            for (x in group) points.addAll(columns[x])
            if (points.size < 6) {
                rejected++
                continue
            }

            val greens = points.count { it.second }
            val reds = points.size - greens
            if (max(greens, reds) < 5) {
                rejected++
                continue
            }
            val bullish = greens > reds
            val purity = max(greens, reds).toDouble() / points.size.toDouble()
            val minY = points.minOf { it.first }
            val maxY = points.maxOf { it.first }
            val span = maxY - minY
            if (span < 3 || span > roiHeight * 0.34) {
                rejected++
                continue
            }

            val rowCounts = IntArray(roiHeight)
            points.forEach { rowCounts[it.first]++ }
            val maxRow = rowCounts.maxOrNull() ?: 0
            val rowThreshold = max(2, (maxRow * 0.58).roundToInt())
            var bestStart = -1
            var bestEnd = -1
            var runStart = -1
            for (row in rowCounts.indices) {
                if (rowCounts[row] >= rowThreshold) {
                    if (runStart < 0) runStart = row
                } else if (runStart >= 0) {
                    if (bestStart < 0 || row - runStart > bestEnd - bestStart) {
                        bestStart = runStart
                        bestEnd = row - 1
                    }
                    runStart = -1
                }
            }
            if (runStart >= 0 && (bestStart < 0 || roiHeight - runStart > bestEnd - bestStart)) {
                bestStart = runStart
                bestEnd = roiHeight - 1
            }

            val hasBody = bestStart >= 0 && bestEnd > bestStart
            val sortedRows = points.map { it.first }.sorted()
            val bodyTop = if (hasBody) bestStart else sortedRows[(sortedRows.size * 0.25).toInt().coerceIn(0, sortedRows.lastIndex)]
            val bodyBottom = if (hasBody) bestEnd else sortedRows[(sortedRows.size * 0.75).toInt().coerceIn(0, sortedRows.lastIndex)]

            fun priceAt(y: Int): Double =
                100.0 - (y.coerceIn(0, roiHeight).toDouble() / roiHeight.toDouble() * 100.0)

            val topPrice = priceAt(minY)
            val bottomPrice = priceAt(maxY)
            val bodyTopPrice = priceAt(bodyTop)
            val bodyBottomPrice = priceAt(bodyBottom)
            val open = if (bullish) bodyBottomPrice else bodyTopPrice
            val close = if (bullish) bodyTopPrice else bodyBottomPrice
            val high = max(topPrice, max(open, close))
            val low = min(bottomPrice, min(open, close))
            val bodyClarity = if (hasBody && groupWidth > 1) {
                (maxRow.toDouble() / groupWidth.toDouble()).coerceIn(0.0, 1.0)
            } else 0.30
            val widthQuality = if (groupWidth in 2..9) 1.0 else 0.65
            val confidence = (
                0.30 + purity * 0.34 + bodyClarity * 0.24 + widthQuality * 0.12
            ).coerceIn(0.0, 1.0)

            if (high - low <= 0.02 || kotlin.math.abs(open - close) > high - low + 0.05) {
                rejected++
                continue
            }

            candles.add(
                VisualCandle(
                    x = left + (group.first + group.last) / 2,
                    open = open,
                    high = high,
                    low = low,
                    close = close,
                    bullish = bullish,
                    detectionConfidence = confidence,
                    colorPurity = purity
                )
            )
        }

        val ordered = candles.sortedBy { it.x }
        val averageConfidence = if (ordered.isEmpty()) 0.0 else {
            ordered.map { it.detectionConfidence }.average()
        }
        val countFactor = (ordered.size.toDouble() / 32.0).coerceIn(0.65, 1.0)
        val quality = (averageConfidence * countFactor).coerceIn(0.0, 1.0)
        return CandleReadResult(
            candles = ordered,
            visualQuality = quality,
            rejectedGroups = rejected,
            roiDescription = "x=${left * 100 / width}-${right * 100 / width}%, y=18-88%"
        )
    }
}

package com.quotexauto.omega

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.min

data class CandleVisionResult(
    val candles: List<MarketCandle>,
    val reason: String
)

data class ChartRegion(
    val leftPercent: Float = 0.04f,
    val topPercent: Float = 0.16f,
    val rightPercent: Float = 0.92f,
    val bottomPercent: Float = 0.78f
) {
    fun normalized(): ChartRegion {
        val left = leftPercent.coerceIn(0f, 0.30f)
        val right = rightPercent.coerceIn(left + 0.40f, 1f)
        val top = topPercent.coerceIn(0.05f, 0.65f)
        val bottom = bottomPercent.coerceIn(top + 0.20f, 0.98f)
        return ChartRegion(left, top, right, bottom)
    }
}

/**
 * On-device Quotex candle estimator. It derives relative OHLC from screenshot
 * colors and geometry, not from an authoritative broker price feed.
 */
object CandleVision {
    fun extract(bitmap: Bitmap, suppliedRegion: ChartRegion = ChartRegion()): CandleVisionResult {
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

        val counts = IntArray(width)
        val greenCounts = IntArray(width)
        val redCounts = IntArray(width)
        val firstY = IntArray(width) { bottom }
        val lastY = IntArray(width) { top }

        for (x in 0 until width) {
            for (y in top until bottom) {
                val pixel = bitmap.getPixel(left + x, y)
                val red = (pixel shr 16) and 0xFF
                val green = (pixel shr 8) and 0xFF
                val blue = pixel and 0xFF
                val isGreen = green >= 60 && green - red >= 16 && green - blue >= 8
                val isRed = red >= 60 && red - green >= 16 && red - blue >= 12
                if (isGreen || isRed) {
                    counts[x]++
                    if (isGreen) greenCounts[x]++ else redCounts[x]++
                    firstY[x] = min(firstY[x], y)
                    lastY[x] = max(lastY[x], y)
                }
            }
        }

        val active = BooleanArray(width) { counts[it] >= max(3, (height * 0.004).toInt()) }
        val groups = ArrayList<IntRange>()
        var start = -1
        var lastActive = -1
        for (x in active.indices) {
            if (active[x]) {
                if (start < 0) start = x
                lastActive = x
            } else if (start >= 0 && x - lastActive > 1) {
                groups.add(start..lastActive)
                start = -1
                lastActive = -1
            }
        }
        if (start >= 0) groups.add(start..lastActive)

        val maxCandleWidth = max(5, (width * 0.035).toInt())
        val minCandleHeight = max(7, (height * 0.012).toInt())
        val result = ArrayList<Pair<Int, MarketCandle>>()

        for (group in groups) {
            val candleWidth = group.last - group.first + 1
            if (candleWidth > maxCandleWidth || candleWidth < 1) continue

            var minY = bottom
            var maxY = top
            var green = 0
            var red = 0
            val rowHits = IntArray(height)
            for (x in group) {
                green += greenCounts[x]
                red += redCounts[x]
                minY = min(minY, firstY[x])
                maxY = max(maxY, lastY[x])
                for (y in firstY[x]..lastY[x]) {
                    val pixel = bitmap.getPixel(left + x, y)
                    val pr = (pixel shr 16) and 0xFF
                    val pg = (pixel shr 8) and 0xFF
                    val pb = pixel and 0xFF
                    if ((pg >= 60 && pg - pr >= 16 && pg - pb >= 8) ||
                        (pr >= 60 && pr - pg >= 16 && pr - pb >= 12)
                    ) rowHits[y - top]++
                }
            }
            if (maxY - minY < minCandleHeight || green + red < 7 || green == red) continue

            val bodyThreshold = max(2, (candleWidth * 0.48).toInt())
            var bodyTop = bottom
            var bodyBottom = top
            for (row in rowHits.indices) {
                if (rowHits[row] >= bodyThreshold) {
                    bodyTop = min(bodyTop, top + row)
                    bodyBottom = max(bodyBottom, top + row)
                }
            }
            if (bodyTop >= bodyBottom) {
                val range = maxY - minY
                bodyTop = minY + (range * 0.32).toInt()
                bodyBottom = minY + (range * 0.68).toInt()
            }

            val bullish = green > red
            val high = ((bottom - minY).toDouble() / height * 100.0).coerceIn(0.0, 100.0)
            val low = ((bottom - maxY).toDouble() / height * 100.0).coerceIn(0.0, 100.0)
            val bodyHigh = ((bottom - bodyTop).toDouble() / height * 100.0).coerceIn(0.0, 100.0)
            val bodyLow = ((bottom - bodyBottom).toDouble() / height * 100.0).coerceIn(0.0, 100.0)
            val open = if (bullish) bodyLow else bodyHigh
            val close = if (bullish) bodyHigh else bodyLow
            val candle = MarketCandle(
                open = open,
                high = max(high, max(open, close)),
                low = min(low, min(open, close)),
                close = close
            )
            if (candle.isValid()) {
                result.add((left + (group.first + group.last) / 2) to candle)
            }
        }

        val ordered = result.sortedBy { it.first }
            .fold(mutableListOf<Pair<Int, MarketCandle>>()) { acc, item ->
                val previous = acc.lastOrNull()
                if (previous == null || item.first - previous.first > 1) {
                    acc.add(item)
                } else if (item.second.high - item.second.low >
                    previous.second.high - previous.second.low
                ) {
                    acc[acc.lastIndex] = item
                }
                acc
            }.map { it.second }

        val reason = when {
            ordered.size < FiveStrategyCoordinator.MIN_CANDLES + 1 ->
                "اكتُشفت " + ordered.size + " شمعة فقط؛ اعرض 31 شمعة مرئية على الأقل (30 مغلقة + الحالية) واضبط منطقة الرسم."
            else -> "تم اكتشاف " + ordered.size + " شمعة مرئية؛ استُبعدت أحدث شمعة لأنها قد تكون غير مكتملة."
        }
        return CandleVisionResult(ordered, reason)
    }
}

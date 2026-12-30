package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max

data class CandleTrackingResult(
    val candles: List<VisualCandle>,
    val matched: Int,
    val newTracks: Int,
    val activeTracks: Int
)

/**
 * Associates detections between consecutive frames. Matching uses normalized
 * horizontal position and OHLC shape so ordinary zoom changes do not immediately
 * discard candle identity. IDs are session-local and never affect price signals.
 */
class CandleFrameTracker {
    private data class Track(
        val id: Long,
        val xFraction: Double,
        val open: Double,
        val high: Double,
        val low: Double,
        val close: Double,
        val bullish: Boolean,
        val misses: Int
    )

    private var nextId = 1L
    private var previous = emptyList<Track>()

    @Synchronized
    fun update(candles: List<VisualCandle>): CandleTrackingResult {
        if (candles.isEmpty()) {
            previous = previous.map { it.copy(misses = it.misses + 1) }.filter { it.misses <= 2 }
            return CandleTrackingResult(emptyList(), 0, 0, previous.size)
        }
        val minX = candles.minOf { it.x }
        val maxX = candles.maxOf { it.x }
        val span = (maxX - minX).coerceAtLeast(1).toDouble()
        val used = BooleanArray(previous.size)
        var matched = 0
        var created = 0

        val updatedTracks = ArrayList<Track>(candles.size)
        val trackedCandles = candles.map { candle ->
            val fraction = (candle.x - minX) / span
            // Normalize each candle by its own high-low span. This preserves
            // body and wick geometry when the chart autoscale changes because a new
            // extreme entered the visible window.
            val candleRange = (candle.high - candle.low).coerceAtLeast(1e-8)
            val bodyTop = max(candle.open, candle.close)
            val bodyBottom = kotlin.math.min(candle.open, candle.close)
            val normalizedOpen = (candle.open - candle.low) / candleRange
            val normalizedHigh = (candle.high - bodyTop) / candleRange
            val normalizedLow = (bodyBottom - candle.low) / candleRange
            val normalizedClose = (candle.close - candle.low) / candleRange
            var bestIndex = -1
            var bestCost = Double.MAX_VALUE
            previous.forEachIndexed { index, old ->
                if (used[index] || old.misses > 1) return@forEachIndexed
                val xCost = abs(fraction - old.xFraction)
                // Normalize price geometry per frame so vertical zoom/pan does not
                // invalidate identities solely because the visible scale changed.
                val priceCost = (
                    abs(normalizedClose - old.close) +
                        abs(normalizedOpen - old.open) * 0.75 +
                        abs(normalizedHigh - old.high) * 0.45 +
                        abs(normalizedLow - old.low) * 0.45
                    )
                // A forming candle can change body, wick proportions and even direction
                // before it closes. Keep identity anchored primarily to horizontal position;
                // use OHLC shape only as a light tie-breaker between nearby tracks.
                val directionPenalty = if (candle.bullish == old.bullish) 0.0 else 0.10
                val cost = xCost * 2.8 + priceCost * 0.12 + directionPenalty * 0.05
                if (xCost <= 0.22 && cost < bestCost) {
                    bestCost = cost
                    bestIndex = index
                }
            }

            val id = if (bestIndex >= 0 && bestCost <= 0.72) {
                used[bestIndex] = true
                matched++
                previous[bestIndex].id
            } else {
                created++
                nextId++
                nextId - 1L
            }
            updatedTracks.add(
                Track(id, fraction, normalizedOpen, normalizedHigh, normalizedLow, normalizedClose, candle.bullish, 0)
            )
            candle.copy(trackId = id)
        }
        val missed = previous.filterIndexed { index, _ -> !used[index] }
            .map { it.copy(misses = it.misses + 1) }
            .filter { it.misses <= 2 }
        previous = (updatedTracks + missed).takeLast(180)
        return CandleTrackingResult(trackedCandles, matched, created, updatedTracks.size)
    }

    @Synchronized
    fun reset() {
        previous = emptyList()
        nextId = 1L
    }
}

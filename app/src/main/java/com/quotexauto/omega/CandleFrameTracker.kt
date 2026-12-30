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
 * Associates candle detections across frames. During a verified one-minute rollover,
 * the previous forming candle is carried to the newest closed position by sequence
 * order, and the newly forming candle receives a fresh identity. This avoids
 * confusing chart scrolling with a change in candle identity.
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
    private var lastMinuteIntervalId: Long? = null

    @Synchronized
    fun update(
        candles: List<VisualCandle>,
        minuteIntervalId: Long? = null
    ): CandleTrackingResult {
        if (candles.isEmpty()) {
            previous = previous.map { it.copy(misses = it.misses + 1) }.filter { it.misses <= 2 }
            return CandleTrackingResult(emptyList(), 0, 0, previous.size)
        }

        val minX = candles.minOf { it.x }
        val maxX = candles.maxOf { it.x }
        val span = (maxX - minX).coerceAtLeast(1).toDouble()
        val previousVisible = previous.filter { it.misses == 0 }.sortedBy { it.xFraction }
        val minuteDelta = if (minuteIntervalId != null && lastMinuteIntervalId != null) {
            minuteIntervalId - lastMinuteIntervalId!!
        } else null

        val trackedResult = when {
            minuteDelta == 1L && previousVisible.isNotEmpty() -> {
                // A new M1 candle has appeared. Align from the right edge: the
                // previous rightmost forming candle is now the penultimate candle.
                // This remains correct when the chart drops its oldest visible bar.
                trackMinuteRollover(candles, previousVisible, minX, span)
            }
            minuteDelta != null && minuteDelta != 0L -> {
                // More than one minute was skipped or the clock moved backwards.
                // Rebase rather than asserting an unverified candle identity.
                createFreshTracks(candles, minX, span)
            }
            else -> trackWithinMinute(candles, minX, span)
        }

        if (minuteIntervalId != null) lastMinuteIntervalId = minuteIntervalId
        previous = trackedResult.first
        return CandleTrackingResult(
            candles = trackedResult.second,
            matched = trackedResult.third,
            newTracks = trackedResult.fourth,
            activeTracks = trackedResult.first.size
        )
    }

    private fun trackMinuteRollover(
        candles: List<VisualCandle>,
        prior: List<Track>,
        minX: Int,
        span: Double
    ): TrackingPayload {
        val updated = ArrayList<Track>(candles.size)
        val output = ArrayList<VisualCandle>(candles.size)
        var matched = 0
        var created = 0
        val offset = prior.size - (candles.size - 1)
        candles.forEachIndexed { index, candle ->
            val oldIndex = if (index < candles.lastIndex) index + offset else -1
            val id = if (oldIndex in prior.indices) {
                matched++
                prior[oldIndex].id
            } else {
                created++
                newTrackId()
            }
            val fraction = (candle.x - minX) / span
            updated += normalizedTrack(candle, id, fraction)
            output += candle.copy(trackId = id)
        }
        return TrackingPayload(updated, output, matched, created)
    }

    private fun createFreshTracks(
        candles: List<VisualCandle>,
        minX: Int,
        span: Double
    ): TrackingPayload {
        val updated = ArrayList<Track>(candles.size)
        val output = ArrayList<VisualCandle>(candles.size)
        candles.forEach { candle ->
            val id = newTrackId()
            val fraction = (candle.x - minX) / span
            updated += normalizedTrack(candle, id, fraction)
            output += candle.copy(trackId = id)
        }
        return TrackingPayload(updated, output, 0, candles.size)
    }

    private fun trackWithinMinute(
        candles: List<VisualCandle>,
        minX: Int,
        span: Double
    ): TrackingPayload {
        val used = BooleanArray(previous.size)
        var matched = 0
        var created = 0
        val updated = ArrayList<Track>(candles.size)
        val output = ArrayList<VisualCandle>(candles.size)

        candles.forEach { candle ->
            val fraction = (candle.x - minX) / span
            val normalized = normalizedValues(candle)
            var bestIndex = -1
            var bestCost = Double.MAX_VALUE
            previous.forEachIndexed { index, old ->
                if (used[index] || old.misses > 1) return@forEachIndexed
                val xCost = abs(fraction - old.xFraction)
                val priceCost = abs(normalized[3] - old.close) +
                    abs(normalized[0] - old.open) * 0.75 +
                    abs(normalized[1] - old.high) * 0.45 +
                    abs(normalized[2] - old.low) * 0.45
                // Forming-candle geometry changes rapidly; x position dominates.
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
                newTrackId()
            }
            updated += normalizedTrack(candle, id, fraction)
            output += candle.copy(trackId = id)
        }

        val missed = previous.filterIndexed { index, _ -> !used[index] }
            .map { it.copy(misses = it.misses + 1) }
            .filter { it.misses <= 2 }
        return TrackingPayload((updated + missed).takeLast(180), output, matched, created)
    }

    private data class TrackingPayload(
        val tracks: List<Track>,
        val candles: List<VisualCandle>,
        val matched: Int,
        val created: Int
    )

    private fun normalizedTrack(candle: VisualCandle, id: Long, fraction: Double): Track {
        val values = normalizedValues(candle)
        return Track(
            id, fraction, values[0], values[1], values[2], values[3],
            candle.bullish, 0
        )
    }

    private fun normalizedValues(candle: VisualCandle): DoubleArray {
        val candleRange = (candle.high - candle.low).coerceAtLeast(1e-8)
        val bodyTop = max(candle.open, candle.close)
        val bodyBottom = kotlin.math.min(candle.open, candle.close)
        return doubleArrayOf(
            (candle.open - candle.low) / candleRange,
            (candle.high - bodyTop) / candleRange,
            (bodyBottom - candle.low) / candleRange,
            (candle.close - candle.low) / candleRange
        )
    }

    private fun newTrackId(): Long {
        val id = nextId
        nextId += 1L
        return id
    }

    @Synchronized
    fun reset() {
        previous = emptyList()
        nextId = 1L
        lastMinuteIntervalId = null
    }
}

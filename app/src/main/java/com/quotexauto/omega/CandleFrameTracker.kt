package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max

data class CandleTrackingResult(
    val candles: List<VisualCandle>,
    val matched: Int,
    val newTracks: Int,
    val activeTracks: Int,
    val verifiedRollover: Boolean = false
)

/**
 * Associates candle detections across frames. At an M1 boundary, identity is
 * shifted only after recent OHLC sequences provide visual evidence that the chart
 * rolled to a new candle; a moving clock alone never forces a rollover.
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
        val misses: Int,
        val priceOpen: Double,
        val priceHigh: Double,
        val priceLow: Double,
        val priceClose: Double
    )

    private data class TrackingPayload(
        val tracks: List<Track>,
        val candles: List<VisualCandle>,
        val matched: Int,
        val created: Int
    )

    private var nextId = 1L
    private var previous = emptyList<Track>()
    // Preserve the last fully observed pre-rollover candle sequence until the
    // chart transition is verified. Per-frame detections may be incomplete on
    // the first frame after the clock boundary; replacing this baseline with
    // that transitional frame makes later retries compare the chart to itself.
    private var pendingRolloverBaseline: List<Track>? = null
    private var lastMinuteIntervalId: Long? = null

    @Synchronized
    fun update(
        candles: List<VisualCandle>,
        minuteIntervalId: Long? = null
    ): CandleTrackingResult {
        if (candles.isEmpty()) {
            val emptyFrameMinuteDelta = if (minuteIntervalId != null && lastMinuteIntervalId != null) {
                minuteIntervalId - lastMinuteIntervalId!!
            } else null
            if (emptyFrameMinuteDelta != null && emptyFrameMinuteDelta != 0L && emptyFrameMinuteDelta != 1L) {
                pendingRolloverBaseline = null
            } else if (emptyFrameMinuteDelta == 1L && pendingRolloverBaseline == null) {
                val baseline = previous.filter { it.misses == 0 }
                if (baseline.isNotEmpty()) pendingRolloverBaseline = baseline.toList()
            }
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

        if (minuteDelta != null && minuteDelta != 0L && minuteDelta != 1L) {
            // A missed whole interval is not a valid rollover; discard stale proof.
            pendingRolloverBaseline = null
        }
        val rolloverBaseline = if (minuteDelta == 1L) {
            pendingRolloverBaseline ?: previousVisible
        } else null
        val verifiedRollover = minuteDelta == 1L &&
            !rolloverBaseline.isNullOrEmpty() &&
            verifiedMinuteRollover(rolloverBaseline, candles)
        val payload = when {
            verifiedRollover ->
                trackMinuteRollover(candles, rolloverBaseline!!, minX, span)

            minuteDelta != null && minuteDelta != 0L && minuteDelta != 1L ->
                createFreshTracks(candles, minX, span)

            else -> trackWithinMinute(candles, minX, span)
        }

        // Keep retrying against the same pre-rollover evidence until verified.
        // Do not replace it with a just-rendered transitional frame.
        if (minuteIntervalId != null && minuteDelta == 1L && !verifiedRollover) {
            if (pendingRolloverBaseline == null && previousVisible.isNotEmpty()) {
                pendingRolloverBaseline = previousVisible.toList()
            }
        } else if (verifiedRollover || minuteDelta != 1L) {
            pendingRolloverBaseline = null
        }
        if (minuteIntervalId != null && !(minuteDelta == 1L && !verifiedRollover)) {
            lastMinuteIntervalId = minuteIntervalId
        }
        previous = payload.tracks
        return CandleTrackingResult(
            candles = payload.candles,
            matched = payload.matched,
            newTracks = payload.created,
            activeTracks = payload.tracks.size,
            verifiedRollover = verifiedRollover
        )
    }

    /**
     * Compare two hypotheses over the recent sequence:
     *  - unchanged chart: old right-edge candles still occupy the right edge;
     *  - rolled chart: old right-edge candles now end at the penultimate candle.
     * Accept a rollover only when the second hypothesis is clearly better.
     */
    private fun verifiedMinuteRollover(
        prior: List<Track>,
        current: List<VisualCandle>
    ): Boolean {
        val noRollCost = sequenceCost(prior, current, skipNewestCurrent = false)
        val rollCost = sequenceCost(prior, current, skipNewestCurrent = true)
        return rollCost.isFinite() &&
            noRollCost.isFinite() &&
            rollCost <= 0.85 &&
            rollCost + 0.08 < noRollCost
    }

    private fun sequenceCost(
        prior: List<Track>,
        current: List<VisualCandle>,
        skipNewestCurrent: Boolean
    ): Double {
        val currentEnd = current.size - if (skipNewestCurrent) 1 else 0
        val samples = minOf(6, prior.size, currentEnd)
        if (samples < 4) return Double.MAX_VALUE

        val priorStart = prior.size - samples
        val currentStart = currentEnd - samples
        val priorSample = prior.subList(priorStart, prior.size)
        val currentSample = current.subList(currentStart, currentEnd)
        val priorScale = median(priorSample.map { it.priceHigh - it.priceLow }).coerceAtLeast(1e-6)
        val currentScale = median(currentSample.map { it.high - it.low }).coerceAtLeast(1e-6)
        // Candle OHLC values are chart-relative pixel coordinates, not broker prices.
        // Quotex can auto-scale or vertically translate the chart at a minute boundary.
        // Normalize each frame independently so a harmless affine rescale does not
        // prevent the tracker from recognizing the same six-candle sequence.
        val priorCenter = median(priorSample.map { it.priceClose })
        val currentCenter = median(currentSample.map { it.close })

        var total = 0.0
        for (offset in 0 until samples) {
            val old = priorSample[offset]
            val now = currentSample[offset]
            val priceDistance = (
                abs((old.priceOpen - priorCenter) / priorScale - (now.open - currentCenter) / currentScale) +
                    abs((old.priceHigh - priorCenter) / priorScale - (now.high - currentCenter) / currentScale) +
                    abs((old.priceLow - priorCenter) / priorScale - (now.low - currentCenter) / currentScale) +
                    abs((old.priceClose - priorCenter) / priorScale - (now.close - currentCenter) / currentScale)
                ) / 4.0
            val normalized = normalizedValues(now)
            val shapeDistance = abs(old.close - normalized[3]) +
                abs(old.open - normalized[0]) * 0.75 +
                abs(old.high - normalized[1]) * 0.45 +
                abs(old.low - normalized[2]) * 0.45
            total += priceDistance * 0.72 + shapeDistance * 0.28
        }
        return total / samples
    }

    private fun median(values: List<Double>): Double {
        val sorted = values.filter { it.isFinite() }.sorted()
        if (sorted.isEmpty()) return 0.0
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 0) {
            (sorted[middle - 1] + sorted[middle]) / 2.0
        } else {
            sorted[middle]
        }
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

        candles.forEachIndexed { candleIndex, candle ->
            val fraction = (candle.x - minX) / span
            val normalized = normalizedValues(candle)
            // Closed candles should retain identity only when both horizontal
            // position and OHLC shape still agree. The newest candle is still
            // forming, so allow its body/wicks to change during the minute.
            val isFormingCandle = candleIndex == candles.lastIndex
            val maxXDistance = if (isFormingCandle) 0.22 else 0.08
            val shapeWeight = if (isFormingCandle) 0.12 else 0.80
            val matchLimit = if (isFormingCandle) 0.72 else 0.35
            var bestIndex = -1
            var bestCost = Double.MAX_VALUE
            previous.forEachIndexed { index, old ->
                if (used[index] || old.misses > 1) return@forEachIndexed
                val xCost = abs(fraction - old.xFraction)
                val priceCost = abs(normalized[3] - old.close) +
                    abs(normalized[0] - old.open) * 0.75 +
                    abs(normalized[1] - old.high) * 0.45 +
                    abs(normalized[2] - old.low) * 0.45
                val directionPenalty = if (candle.bullish == old.bullish) 0.0 else 0.10
                val cost = xCost * 2.8 + priceCost * shapeWeight + directionPenalty * 0.05
                if (xCost <= maxXDistance && cost < bestCost) {
                    bestCost = cost
                    bestIndex = index
                }
            }

            val id = if (bestIndex >= 0 && bestCost <= matchLimit) {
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

    private fun normalizedTrack(candle: VisualCandle, id: Long, fraction: Double): Track {
        val values = normalizedValues(candle)
        return Track(
            id = id,
            xFraction = fraction,
            open = values[0],
            high = values[1],
            low = values[2],
            close = values[3],
            bullish = candle.bullish,
            misses = 0,
            priceOpen = candle.open,
            priceHigh = candle.high,
            priceLow = candle.low,
            priceClose = candle.close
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
        pendingRolloverBaseline = null
        nextId = 1L
        lastMinuteIntervalId = null
    }
}

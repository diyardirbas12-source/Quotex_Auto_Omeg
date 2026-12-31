package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class CandleValidationSummary(
    val candles: List<VisualCandle>,
    val rejectedCandles: Int,
    val geometryQuality: Double,
    val duplicateCandidates: Int = 0
)

/** Rejects malformed or contradictory screen-derived OHLC before strategy analysis. */
object CandleGeometryValidator {
    fun validate(input: List<VisualCandle>): CandleValidationSummary {
        if (input.isEmpty()) return CandleValidationSummary(emptyList(), 0, 0.0)
        val sorted = input.sortedBy { it.x }
        val candidates = mutableListOf<VisualCandle>()
        var rejected = 0
        var duplicates = 0

        sorted.forEach { candle ->
            val values = listOf(candle.open, candle.high, candle.low, candle.close)
            val finite = values.all { it.isFinite() }
            val inChartBounds = values.all { it in -2.0..102.0 }
            val span = candle.high - candle.low
            val body = candle.close - candle.open
            val geometry = finite && inChartBounds && span > 0.03 &&
                candle.high + 0.015 >= max(candle.open, candle.close) &&
                candle.low - 0.015 <= min(candle.open, candle.close)
            val directionConsistent = abs(body) < 0.12 ||
                (candle.bullish && body > 0.0) || (!candle.bullish && body < 0.0)
            val confidenceValid = candle.detectionConfidence.isFinite() &&
                candle.detectionConfidence in 0.0..1.0 &&
                candle.colorPurity.isFinite() && candle.colorPurity in 0.0..1.0
            if (!geometry || !directionConsistent || !confidenceValid) {
                rejected++
            } else {
                val previous = candidates.lastOrNull()
                if (previous != null && candle.x - previous.x <= 2) {
                    duplicates++
                    rejected++
                    if (candle.detectionConfidence > previous.detectionConfidence) {
                        candidates[candidates.lastIndex] = candle
                    }
                } else {
                    candidates.add(candle)
                }
            }
        }

        // Very large isolated components with weak visual purity are more likely
        // to be UI artefacts than candles; retain strong, genuine large-range bars.
        val ranges = candidates.map { it.high - it.low }.sorted()
        val medianRange = ranges.getOrNull(ranges.size / 2) ?: 0.0
        val filtered = candidates.filter { candle ->
            val suspicious = medianRange > 0.0 &&
                candle.high - candle.low > medianRange * 18.0 &&
                candle.detectionConfidence < 0.84
            if (suspicious) rejected++
            !suspicious
        }
        val retention = filtered.size.toDouble() / input.size.coerceAtLeast(1)
        val meanConfidence = if (filtered.isEmpty()) 0.0 else
            filtered.map { it.detectionConfidence }.average()
        val quality = (meanConfidence * (0.75 + 0.25 * retention)).coerceIn(0.0, 1.0)
        return CandleValidationSummary(filtered, rejected, quality, duplicates)
    }
}

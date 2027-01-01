package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class MarketNoiseAssessment(
    val blocked: Boolean,
    val noiseIndex: Int,
    val pathEfficiency: Double,
    val directionFlipRatio: Double,
    val microCandleRatio: Double,
    val reason: String
)

/** Detects choppy, low-efficiency M1 movement without treating every range as noise. */
object MarketNoiseFilter {
    const val MIN_HISTORY = 20
    const val BLOCK_THRESHOLD = 82

    fun evaluate(
        history: List<VisualCandle>,
        forming: VisualCandle? = null,
        marketRegime: String = ""
    ): MarketNoiseAssessment {
        val bars = history.takeLast(30) + listOfNotNull(forming)
        if (bars.size < MIN_HISTORY || bars.any { !valid(it) }) {
            return MarketNoiseAssessment(false, 0, 1.0, 0.0, 0.0, "بيانات غير كافية لقياس ضوضاء السوق.")
        }
        val tail = bars.takeLast(24)
        val movement = tail.zipWithNext().sumOf { abs(it.second.close - it.first.close) }.coerceAtLeast(1e-10)
        val displacement = abs(tail.last().close - tail.first().close)
        val efficiency = (displacement / movement).coerceIn(0.0, 1.0)
        val directions = tail.zipWithNext().mapNotNull { (a, b) ->
            val delta = b.close - a.close
            when {
                delta > 1e-10 -> 1
                delta < -1e-10 -> -1
                else -> null
            }
        }
        var flips = 0
        for (i in 1 until directions.size) if (directions[i] != directions[i - 1]) flips++
        val flipRatio = if (directions.size < 2) 0.0 else flips.toDouble() / (directions.size - 1)
        val ranges = tail.mapIndexed { index, candle ->
            if (index == 0) candle.high - candle.low else max(
                candle.high - candle.low,
                max(abs(candle.high - tail[index - 1].close), abs(candle.low - tail[index - 1].close))
            )
        }
        val atr = ranges.average().coerceAtLeast(1e-10)
        val microRatio = tail.count { abs(it.close - it.open) / atr < 0.18 }.toDouble() / tail.size
        val score = ((1.0 - efficiency) * 45.0 + flipRatio * 35.0 + microRatio * 20.0)
            .toInt().coerceIn(0, 100)

        val rangeMarket = marketRegime.contains("RANGE", ignoreCase = true) ||
            marketRegime.contains("عرضي") || marketRegime.contains("نطاق")
        val nearBoundary = tail.takeLast(12).let { recent ->
            val high = recent.maxOf { it.high }
            val low = recent.minOf { it.low }
            val relative = (recent.last().close - low) / (high - low).coerceAtLeast(1e-10)
            relative <= 0.12 || relative >= 0.88
        }
        val blocked = score >= BLOCK_THRESHOLD && efficiency < 0.16 &&
            flipRatio >= 0.68 && !(rangeMarket && nearBoundary)
        val reason = if (blocked) {
            "ضوضاء سوق مرتفعة؛ مؤشر " + score + "/100، كفاءة المسار " +
                percent(efficiency) + "%، انعكاسات الاتجاه " + percent(flipRatio) +
                "%؛ تم منع الدخول حتى يتحسن السلوك."
        } else {
            "ضوضاء السوق " + score + "/100؛ كفاءة المسار " + percent(efficiency) +
                "%، انعكاسات " + percent(flipRatio) + "%."
        }
        return MarketNoiseAssessment(blocked, score, efficiency, flipRatio, microRatio, reason)
    }

    private fun percent(value: Double) = (value * 100.0).toInt()
    private fun valid(c: VisualCandle): Boolean =
        c.open.isFinite() && c.high.isFinite() && c.low.isFinite() && c.close.isFinite() &&
            c.high > c.low && c.high >= max(c.open, c.close) && c.low <= min(c.open, c.close)
}

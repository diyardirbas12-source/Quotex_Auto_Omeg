package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Independent, regime-adaptive price-action vote.
 *
 * It looks for 12-candle Donchian breaks, EMA21 trend pullbacks, and
 * rejection candles at the edges of a compressed range. Its vote is optional:
 * it may strengthen or challenge the primary engine, but it never fabricates
 * a direction when the chart history is unusable.
 */
data class AdaptiveStrategyVote(
    val direction: String?,
    val strength: Double,
    val setup: String,
    val regime: String
) {
    companion object {
        fun neutral(regime: String = "غير محدد") = AdaptiveStrategyVote(
            direction = null,
            strength = 0.0,
            setup = "لا يوجد إعداد مستقل مكتمل",
            regime = regime
        )
    }
}

object RegimeAdaptiveStrategy {
    private const val CHANNEL_LENGTH = 12
    private const val ATR_LENGTH = 14

    private data class Candidate(
        val direction: String,
        val strength: Double,
        val setup: String
    )

    fun evaluate(bars: List<VisualCandle>): AdaptiveStrategyVote {
        if (bars.size < CHANNEL_LENGTH + 1) {
            return AdaptiveStrategyVote.neutral("عينة قصيرة")
        }
        if (!bars.all {
                it.open.isFinite() && it.high.isFinite() && it.low.isFinite() &&
                    it.close.isFinite() && it.high > it.low &&
                    it.high >= max(it.open, it.close) && it.low <= min(it.open, it.close)
            }) {
            return AdaptiveStrategyVote.neutral("بيانات غير صالحة")
        }

        val atr = averageTrueRange(bars)
        if (!atr.isFinite() || atr <= 0.0001) {
            return AdaptiveStrategyVote.neutral("تقلب غير قابل للقياس")
        }

        val current = bars.last()
        val previous = bars.takeLast(CHANNEL_LENGTH + 1).dropLast(1)
        val channelHigh = previous.maxOf { it.high }
        val channelLow = previous.minOf { it.low }
        val range = (current.high - current.low).coerceAtLeast(0.0001)
        val bodyRatio = abs(current.close - current.open) / range
        val closePosition = ((current.close - current.low) / range).coerceIn(0.0, 1.0)
        val upperWickRatio = (current.high - max(current.open, current.close)) / range
        val lowerWickRatio = (min(current.open, current.close) - current.low) / range

        val closes = bars.map { it.close }
        val ema9 = emaSeries(closes, 9)
        val ema21 = emaSeries(closes, 21)
        val ema21Slope = ema21.last() - ema21[(ema21.lastIndex - 4).coerceAtLeast(0)]
        val efficiency = directionalEfficiency(closes)
        val adx = approximateAdx(bars)
        val trending = (adx != null && adx >= 20.0) ||
            (efficiency >= 0.40 && abs(ema9.last() - ema21.last()) >= atr * 0.06)
        val ranging = efficiency <= 0.27 && (adx == null || adx <= 23.0)
        val regime = when {
            trending -> "اتجاهي"
            ranging -> "عرضي/منضغط"
            else -> "انتقالي"
        }

        val candidates = mutableListOf<Candidate>()
        val breakoutUp = (current.close - channelHigh) / atr
        val breakoutDown = (channelLow - current.close) / atr

        if (breakoutUp >= 0.06 && bodyRatio >= 0.30 && closePosition >= 0.68) {
            val strength = (
                0.54 +
                    breakoutUp.coerceIn(0.0, 0.70) * 0.20 +
                    (bodyRatio - 0.30).coerceIn(0.0, 0.70) * 0.18 +
                    (closePosition - 0.68).coerceIn(0.0, 0.32) * 0.18
                ).coerceIn(0.54, 0.94)
            candidates.add(Candidate("UP", strength, "اختراق صاعد لنطاق 12 شمعة"))
        }
        if (breakoutDown >= 0.06 && bodyRatio >= 0.30 && closePosition <= 0.32) {
            val strength = (
                0.54 +
                    breakoutDown.coerceIn(0.0, 0.70) * 0.20 +
                    (bodyRatio - 0.30).coerceIn(0.0, 0.70) * 0.18 +
                    (0.32 - closePosition).coerceIn(0.0, 0.32) * 0.18
                ).coerceIn(0.54, 0.94)
            candidates.add(Candidate("DOWN", strength, "اختراق هابط لنطاق 12 شمعة"))
        }

        if (trending && bars.size >= 24) {
            val pullbackBars = bars.dropLast(1).takeLast(4)
            val pullbackTouched = pullbackBars.any { it.low <= ema21.last() + atr * 0.30 &&
                it.high >= ema21.last() - atr * 0.30 }
            if (pullbackTouched && ema9.last() > ema21.last() &&
                ema21Slope > atr * 0.025 && current.close > ema9.last() &&
                current.close > current.open && bodyRatio >= 0.22 && closePosition >= 0.62) {
                val strength = (0.58 + bodyRatio.coerceIn(0.0, 0.70) * 0.18 +
                    closePosition * 0.16 + (ema21Slope / atr).coerceIn(0.0, 0.50) * 0.10)
                    .coerceIn(0.58, 0.92)
                candidates.add(Candidate("UP", strength, "ارتداد صاعد من EMA21 مع استئناف الاتجاه"))
            }
            if (pullbackTouched && ema9.last() < ema21.last() &&
                ema21Slope < -atr * 0.025 && current.close < ema9.last() &&
                current.close < current.open && bodyRatio >= 0.22 && closePosition <= 0.38) {
                val strength = (0.58 + bodyRatio.coerceIn(0.0, 0.70) * 0.18 +
                    (1.0 - closePosition) * 0.16 + (-ema21Slope / atr).coerceIn(0.0, 0.50) * 0.10)
                    .coerceIn(0.58, 0.92)
                candidates.add(Candidate("DOWN", strength, "ارتداد هابط من EMA21 مع استئناف الاتجاه"))
            }
        }

        if (ranging) {
            val nearSupport = current.low <= channelLow + atr * 0.28 &&
                current.close >= channelLow - atr * 0.05
            val nearResistance = current.high >= channelHigh - atr * 0.28 &&
                current.close <= channelHigh + atr * 0.05
            if (nearSupport && lowerWickRatio >= 0.38 && closePosition >= 0.65) {
                val strength = (0.52 + lowerWickRatio.coerceIn(0.0, 0.70) * 0.22 +
                    closePosition * 0.16).coerceIn(0.52, 0.88)
                candidates.add(Candidate("UP", strength, "رفض سعري للدعم داخل نطاق عرضي"))
            }
            if (nearResistance && upperWickRatio >= 0.38 && closePosition <= 0.35) {
                val strength = (0.52 + upperWickRatio.coerceIn(0.0, 0.70) * 0.22 +
                    (1.0 - closePosition) * 0.16).coerceIn(0.52, 0.88)
                candidates.add(Candidate("DOWN", strength, "رفض سعري للمقاومة داخل نطاق عرضي"))
            }
        }

        if (candidates.isEmpty()) return AdaptiveStrategyVote.neutral(regime)
        val ordered = candidates.sortedByDescending { it.strength }
        val best = ordered.first()
        val opposing = ordered.firstOrNull { it.direction != best.direction }
        if (opposing != null && best.strength - opposing.strength < 0.10) {
            return AdaptiveStrategyVote.neutral(regime)
        }
        return AdaptiveStrategyVote(best.direction, best.strength, best.setup, regime)
    }

    private fun averageTrueRange(bars: List<VisualCandle>): Double {
        val start = (bars.lastIndex - ATR_LENGTH + 1).coerceAtLeast(1)
        val values = (start..bars.lastIndex).map { index ->
            val current = bars[index]
            val previousClose = bars[index - 1].close
            max(
                current.high - current.low,
                max(abs(current.high - previousClose), abs(current.low - previousClose))
            )
        }
        return values.average().takeIf { it.isFinite() } ?: 0.0
    }

    private fun directionalEfficiency(closes: List<Double>): Double {
        if (closes.size < 3) return 0.0
        val start = (closes.lastIndex - 8).coerceAtLeast(0)
        val path = (start + 1..closes.lastIndex).sumOf {
            abs(closes[it] - closes[it - 1])
        }
        return if (path > 0.0) abs(closes.last() - closes[start]) / path else 0.0
    }

    private fun approximateAdx(bars: List<VisualCandle>): Double? {
        if (bars.size < 20) return null
        val period = 10
        val dx = mutableListOf<Double>()
        for (end in (period + 1)..bars.lastIndex) {
            val start = (end - period + 1).coerceAtLeast(1)
            var tr = 0.0
            var plus = 0.0
            var minus = 0.0
            for (index in start..end) {
                val current = bars[index]
                val previous = bars[index - 1]
                tr += max(
                    current.high - current.low,
                    max(abs(current.high - previous.close), abs(current.low - previous.close))
                )
                val up = current.high - previous.high
                val down = previous.low - current.low
                if (up > down && up > 0.0) plus += up
                if (down > up && down > 0.0) minus += down
            }
            val plusDi = if (tr > 0.0) plus / tr else 0.0
            val minusDi = if (tr > 0.0) minus / tr else 0.0
            val sum = plusDi + minusDi
            dx.add(if (sum > 0.0) 100.0 * abs(plusDi - minusDi) / sum else 0.0)
        }
        return dx.takeLast(5).average().takeIf { it.isFinite() }
    }

    private fun emaSeries(values: List<Double>, period: Int): List<Double> {
        val alpha = 2.0 / (period + 1.0)
        val result = ArrayList<Double>(values.size)
        var current = values.first()
        result.add(current)
        for (index in 1 until values.size) {
            current = values[index] * alpha + current * (1.0 - alpha)
            result.add(current)
        }
        return result
    }
}

package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tanh

data class StrategySignalVote(
    val name: String,
    val direction: String?,
    val strength: Double,
    val detail: String
)

data class PriceLevel(
    val price: Double,
    val touches: Int,
    val strength: Double,
    val distanceAtr: Double,
    val lowerBound: Double = price,
    val upperBound: Double = price
)

data class AdvancedMarketContext(
    val regime: String,
    val volatilityRatio: Double,
    val atr: Double,
    val support: PriceLevel?,
    val resistance: PriceLevel?,
    val falseBreakout: String?,
    val votes: List<StrategySignalVote>,
    val fusedDirection: String?,
    val fusedStrength: Double
) {
    val voteSummary: String
        get() = votes.joinToString(" | ") { vote ->
            vote.name + ":" + (vote.direction ?: "محايد") + " " +
                (vote.strength * 100.0).toInt() + "%"
        }

    companion object {
        fun unavailable(reason: String = "بيانات غير كافية") = AdvancedMarketContext(
            regime = reason,
            volatilityRatio = 1.0,
            atr = 0.0,
            support = null,
            resistance = null,
            falseBreakout = null,
            votes = emptyList(),
            fusedDirection = null,
            fusedStrength = 0.0
        )
    }
}

/**
 * Independent market-context layer. All calculations use the supplied prefix
 * only; callers running a walk-forward test must never pass candles after the
 * prediction target. S/R levels are clusters of confirmed local pivots.
 */
object AdvancedMarketAnalytics {
    fun evaluate(bars: List<VisualCandle>): AdvancedMarketContext {
        if (bars.size < 24 || !valid(bars)) return AdvancedMarketContext.unavailable()
        val closes = bars.map { it.close }
        val atrSeries = trueRanges(bars)
        val shortAtr = atrSeries.takeLast(14).average().coerceAtLeast(0.0001)
        val longAtr = atrSeries.takeLast(50).average().takeIf { it.isFinite() && it > 0.0 } ?: shortAtr
        val volatilityRatio = (shortAtr / longAtr).coerceIn(0.1, 5.0)

        val ema9 = ema(closes, 9)
        val ema21 = ema(closes, 21)
        val emaLong = ema(closes, if (closes.size >= 50) 50 else 34)
        val slope = (ema21.last() - ema21[(ema21.lastIndex - 5).coerceAtLeast(0)]) / shortAtr
        val longTrendScore = tanh(((ema21.last() - emaLong.last()) / shortAtr) * 0.55)
        val efficiency = directionalEfficiency(closes, 20)
        val trendScore = tanh(((ema9.last() - ema21.last()) / shortAtr) * 1.25 + slope * 0.45 + longTrendScore * 0.45)
        val adxProxy = (efficiency * 100.0).coerceIn(0.0, 100.0)
        val regime = when {
            volatilityRatio >= 1.75 -> "تقلب مرتفع"
            volatilityRatio <= 0.62 -> "تقلب منخفض/انضغاط"
            adxProxy >= 43.0 && abs(trendScore) >= 0.18 ->
                if (trendScore > 0.0) "اتجاه صاعد" else "اتجاه هابط"
            efficiency <= 0.22 -> "عرضي"
            else -> "انتقالي"
        }

        val current = bars.last()
        val previous = bars.takeLast(21).dropLast(1)
        val channelHigh = previous.maxOf { it.high }
        val channelLow = previous.minOf { it.low }
        val range = (current.high - current.low).coerceAtLeast(0.0001)
        val closePosition = ((current.close - current.low) / range).coerceIn(0.0, 1.0)
        val upperWick = (current.high - max(current.open, current.close)) / range
        val lowerWick = (min(current.open, current.close) - current.low) / range

        val falseBreakout = when {
            current.high > channelHigh + shortAtr * 0.06 && current.close < channelHigh &&
                upperWick >= 0.28 -> "اختراق صاعد كاذب؛ إغلاق داخل النطاق"
            current.low < channelLow - shortAtr * 0.06 && current.close > channelLow &&
                lowerWick >= 0.28 -> "اختراق هابط كاذب؛ إغلاق داخل النطاق"
            else -> null
        }

        val support = findLevel(bars, current.close, shortAtr, below = true)
        val resistance = findLevel(bars, current.close, shortAtr, below = false)

        val roc3 = current.close - closes[(closes.lastIndex - 3).coerceAtLeast(0)]
        val roc8 = current.close - closes[(closes.lastIndex - 8).coerceAtLeast(0)]
        val momentumScore = tanh((roc3 / shortAtr) * 0.55 + (roc8 / shortAtr) * 0.35 +
            ((rsi(closes, 14) - 50.0) / 35.0) * 0.35)

        val trendVote = StrategySignalVote(
            "Trend/EMA",
            direction(trendScore),
            abs(trendScore).coerceIn(0.0, 1.0),
            "EMA9/21/50 + ميل EMA21 + كفاءة الاتجاه"
        )
        val momentumVote = StrategySignalVote(
            "Momentum",
            direction(momentumScore),
            abs(momentumScore).coerceIn(0.0, 1.0),
            "ROC3/8 + RSI"
        )

        val breakoutVote = when {
            falseBreakout?.startsWith("اختراق صاعد") == true ->
                StrategySignalVote("Breakout", "DOWN", 0.76, falseBreakout)
            falseBreakout?.startsWith("اختراق هابط") == true ->
                StrategySignalVote("Breakout", "UP", 0.76, falseBreakout)
            current.close > channelHigh + shortAtr * 0.08 && closePosition >= 0.70 ->
                StrategySignalVote("Breakout", "UP", 0.68, "إغلاق فوق قمة نطاق 20 شمعة")
            current.close < channelLow - shortAtr * 0.08 && closePosition <= 0.30 ->
                StrategySignalVote("Breakout", "DOWN", 0.68, "إغلاق أسفل قاع نطاق 20 شمعة")
            else -> StrategySignalVote("Breakout", null, 0.0, "لا يوجد اختراق مؤكد")
        }

        val srVote = when {
            support != null && support.distanceAtr <= 0.65 &&
                lowerWick >= 0.36 && closePosition >= 0.62 ->
                StrategySignalVote("Support/Resistance", "UP",
                    (0.56 + lowerWick * 0.22 + support.strength * 0.18).coerceAtMost(0.90),
                    "رفض سعري قرب دعم متكرر")
            resistance != null && resistance.distanceAtr <= 0.65 &&
                upperWick >= 0.36 && closePosition <= 0.38 ->
                StrategySignalVote("Support/Resistance", "DOWN",
                    (0.56 + upperWick * 0.22 + resistance.strength * 0.18).coerceAtMost(0.90),
                    "رفض سعري قرب مقاومة متكررة")
            else -> StrategySignalVote("Support/Resistance", null, 0.0, "لا يوجد رفض سعري واضح عند مستوى قريب")
        }

        val votes = listOf(trendVote, momentumVote, breakoutVote, srVote)
        val trendWeight = if (regime == "عرضي" || regime.contains("انضغاط")) 0.18 else 0.30
        val momentumWeight = if (regime == "تقلب مرتفع") 0.28 else 0.25
        val breakoutWeight = if (falseBreakout != null) 0.34 else 0.25
        val srWeight = 1.0 - trendWeight - momentumWeight - breakoutWeight
        val score = signed(trendVote) * trendWeight +
            signed(momentumVote) * momentumWeight +
            signed(breakoutVote) * breakoutWeight +
            signed(srVote) * srWeight
        val fusedDirection = direction(score)
        val agreeing = votes.filter { it.direction == fusedDirection && it.strength >= 0.25 }.size
        val strength = (abs(score) * 0.72 + agreeing / 4.0 * 0.28).coerceIn(0.0, 1.0)

        return AdvancedMarketContext(
            regime = regime,
            volatilityRatio = volatilityRatio,
            atr = shortAtr,
            support = support,
            resistance = resistance,
            falseBreakout = falseBreakout,
            votes = votes,
            fusedDirection = if (abs(score) >= 0.10) fusedDirection else null,
            fusedStrength = strength
        )
    }

    private fun valid(bars: List<VisualCandle>): Boolean = bars.all {
        it.open.isFinite() && it.high.isFinite() && it.low.isFinite() && it.close.isFinite() &&
            it.high > it.low && it.high >= max(it.open, it.close) && it.low <= min(it.open, it.close)
    }

    private fun findLevel(
        bars: List<VisualCandle>,
        current: Double,
        atr: Double,
        below: Boolean
    ): PriceLevel? {
        val pivots = mutableListOf<Double>()
        val start = (bars.size - 90).coerceAtLeast(2)
        for (i in start until bars.lastIndex) {
            val value = if (below) bars[i].low else bars[i].high
            val isPivot = if (below) {
                value <= bars[i - 1].low && value <= bars[i + 1].low
            } else {
                value >= bars[i - 1].high && value >= bars[i + 1].high
            }
            if (isPivot && if (below) value <= current else value >= current) {
                pivots.add(value)
            }
        }
        if (pivots.isEmpty()) return null
        val tolerance = atr * 0.22
        val groups = mutableListOf<MutableList<Double>>()
        pivots.sorted().forEach { level ->
            val group = groups.firstOrNull { abs(it.average() - level) <= tolerance }
            if (group == null) groups.add(mutableListOf(level)) else group.add(level)
        }
        val candidates = groups.map { group ->
            val price = group.average()
            val distance = abs(current - price) / atr
            Triple(price, group.size, distance)
        }.filter { (_, touches, distance) ->
            touches >= 2 && distance <= 4.0
        }
        val best = candidates.maxByOrNull { (_, touches, distance) ->
            touches / (1.0 + distance * 0.35)
        } ?: return null
        return PriceLevel(
            price = best.first,
            touches = best.second,
            strength = (best.second / 5.0).coerceIn(0.0, 1.0),
            distanceAtr = best.third,
            lowerBound = best.first - tolerance * 0.5,
            upperBound = best.first + tolerance * 0.5
        )
    }

    private fun trueRanges(bars: List<VisualCandle>): List<Double> =
        bars.mapIndexed { index, bar ->
            if (index == 0) bar.high - bar.low
            else max(bar.high - bar.low, max(abs(bar.high - bars[index - 1].close), abs(bar.low - bars[index - 1].close)))
        }

    private fun directionalEfficiency(values: List<Double>, period: Int): Double {
        if (values.size < 3) return 0.0
        val start = (values.lastIndex - period).coerceAtLeast(0)
        val path = (start + 1..values.lastIndex).sumOf { abs(values[it] - values[it - 1]) }
        return if (path <= 0.0) 0.0 else abs(values.last() - values[start]) / path
    }

    private fun ema(values: List<Double>, period: Int): List<Double> {
        val alpha = 2.0 / (period + 1.0)
        val result = ArrayList<Double>(values.size)
        var value = values.first()
        result.add(value)
        for (i in 1 until values.size) {
            value = values[i] * alpha + value * (1.0 - alpha)
            result.add(value)
        }
        return result
    }

    private fun rsi(values: List<Double>, period: Int): Double {
        if (values.size <= period) return 50.0
        var gain = 0.0
        var loss = 0.0
        for (i in 1..period) {
            val delta = values[i] - values[i - 1]
            if (delta > 0) gain += delta else loss -= delta
        }
        gain /= period
        loss /= period
        for (i in period + 1 until values.size) {
            val delta = values[i] - values[i - 1]
            gain = (gain * (period - 1) + max(0.0, delta)) / period
            loss = (loss * (period - 1) + max(0.0, -delta)) / period
        }
        return when {
            loss == 0.0 && gain == 0.0 -> 50.0
            loss == 0.0 -> 100.0
            gain == 0.0 -> 0.0
            else -> 100.0 - 100.0 / (1.0 + gain / loss)
        }
    }

    private fun direction(score: Double): String? =
        when {
            score > 0.055 -> "UP"
            score < -0.055 -> "DOWN"
            else -> null
        }

    private fun signed(vote: StrategySignalVote): Double =
        when (vote.direction) {
            "UP" -> vote.strength
            "DOWN" -> -vote.strength
            else -> 0.0
        }
}

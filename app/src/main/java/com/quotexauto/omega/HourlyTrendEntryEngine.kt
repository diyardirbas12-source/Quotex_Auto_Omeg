package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * One H1 trend method. Uses only completed candles from a chart set to H1.
 * Screen-derived OHLC values are relative coordinates, not broker prices.
 */
object HourlyTrendEntryEngine {
    const val MIN_H1_CANDLES = 6
    const val MIN_ENTRY_SCORE = 60
    private const val STRATEGY_NAME = "H1 Trend (EMA 3/6)"

    fun evaluate(
        closedCandles: List<VisualCandle>,
        base: IndicatorDecision
    ): IndicatorDecision {
        val bars = closedCandles.filter(::valid).sortedBy { it.x }.distinctBy { it.x }
        if (bars.size < MIN_H1_CANDLES) {
            return scan(base, bars.size,
                "يلزم 6 شموع ساعة مكتملة على الأقل؛ المتاح " + bars.size + ".")
        }

        val closes = bars.map { it.close }
        val fast = ema(closes, 3)
        val slow = ema(closes, 6)
        val avgRange = bars.takeLast(6).map { it.high - it.low }.average().coerceAtLeast(0.0001)
        val last = closes.lastIndex
        val spread = fast[last] - slow[last]
        val slope = slow[last] - slow[(last - 2).coerceAtLeast(0)]
        val recent = bars.takeLast(3)
        val bullishBars = recent.count { it.close > it.open }
        val bearishBars = recent.count { it.close < it.open }

        // One directional rule: EMA alignment, EMA6 slope and recent H1 structure.
        val direction = when {
            spread > avgRange * 0.015 && slope > 0.0 &&
                closes[last] > slow[last] && bullishBars >= 2 -> "UP"
            spread < -avgRange * 0.015 && slope < 0.0 &&
                closes[last] < slow[last] && bearishBars >= 2 -> "DOWN"
            else -> null
        }

        if (direction == null) {
            return scan(base, bars.size,
                "اتجاه الساعة غير حاسم؛ لا توجد أفضلية صعود أو هبوط كافية الآن."
            ).copy(
                overallTrend = "غير حاسم (H1)",
                marketRegime = "اتجاه الساعة غير حاسم"
            )
        }

        val spreadScore = (abs(spread) / avgRange).coerceIn(0.0, 1.0)
        val slopeScore = (abs(slope) / avgRange).coerceIn(0.0, 1.0)
        val alignedCount = if (direction == "UP") bullishBars else bearishBars
        val recentBonus = if (alignedCount == 3) 8 else 4
        val score = (60 + (spreadScore * 10).toInt() +
            (slopeScore * 8).toInt() + recentBonus).coerceIn(MIN_ENTRY_SCORE, 86)
        val label = if (direction == "UP") "صاعد" else "هابط"

        return base.copy(
            signal = direction,
            closedCandles = bars.size,
            emaTrend = direction,
            directionBias = label + " — اتجاه الساعة",
            strengthScore = score,
            instantTrend = label + " (H1)",
            overallTrend = label + " (H1)",
            strategyName = STRATEGY_NAME,
            trendFeature = if (direction == "UP") 0.70 else -0.70,
            momentumFeature = if (direction == "UP") 0.40 else -0.40,
            priceActionFeature = if (direction == "UP") 0.50 else -0.50,
            secondaryFeature = 0.0,
            marketRegime = if (direction == "UP") "اتجاه ساعة صاعد" else "اتجاه ساعة هابط",
            strategyConsensus = "طريقة واحدة فقط: EMA 3/6 على شموع H1 المكتملة",
            falseBreakout = null,
            reason = if (direction == "UP")
                "اتجاه الساعة صاعد: EMA3 أعلى EMA6، وميل EMA6 موجب، وآخر الشموع تؤيد الصعود."
            else
                "اتجاه الساعة هابط: EMA3 أدنى EMA6، وميل EMA6 سالب، وآخر الشموع تؤيد الهبوط."
        )
    }

    private fun ema(values: List<Double>, period: Int): List<Double> {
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

    private fun valid(candle: VisualCandle): Boolean =
        candle.open.isFinite() && candle.high.isFinite() &&
            candle.low.isFinite() && candle.close.isFinite() &&
            candle.high > candle.low &&
            candle.high >= max(candle.open, candle.close) &&
            candle.low <= min(candle.open, candle.close)

    private fun scan(base: IndicatorDecision, count: Int, reason: String) =
        base.copy(
            signal = "SCAN",
            closedCandles = count,
            directionBias = "محايد",
            strengthScore = 0,
            strategyName = STRATEGY_NAME,
            trendFeature = 0.0,
            momentumFeature = 0.0,
            priceActionFeature = 0.0,
            secondaryFeature = 0.0,
            strategyConsensus = "استراتيجية واحدة؛ لا توجد إشارة مكتملة",
            reason = reason
        )
}

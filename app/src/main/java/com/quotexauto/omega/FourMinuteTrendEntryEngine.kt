package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * M4 direction-context filter only. It never creates an entry signal by itself;
 * Alligator Trend Continuation is the sole entry strategy on M1.
 * Completed M4 bars are aggregated from visible M1 bars aligned to Quotex UTC.
 */
data class FourMinuteBar(
    val timestampMillis: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double
)

object FourMinuteTrendEntryEngine {
    const val MIN_ENTRY_SCORE = 60
    const val MIN_CONTEXT_SCORE = 66
    const val MIN_M1_CANDLES = 24
    const val MIN_M4_CANDLES = 6

    private const val MINUTE_MS = 60_000L
    private const val FOUR_MINUTES_MS = 240_000L
    private const val STRATEGY_NAME = "M4 Context Filter"

    fun aggregateFourMinute(history: List<ScreenM1Candle>): List<FourMinuteBar> {
        return history.filter(::valid)
            .distinctBy { it.timestampMillis }
            .sortedBy { it.timestampMillis }
            .groupBy { Math.floorDiv(it.timestampMillis, FOUR_MINUTES_MS) * FOUR_MINUTES_MS }
            .toSortedMap()
            .mapNotNull { (bucketStart, rows) ->
                val bars = rows.sortedBy { it.timestampMillis }
                if (bars.size != 4) return@mapNotNull null
                for (i in 0 until 4) {
                    if (bars[i].timestampMillis != bucketStart + i * MINUTE_MS) {
                        return@mapNotNull null
                    }
                }
                FourMinuteBar(
                    timestampMillis = bucketStart,
                    open = bars.first().open,
                    high = bars.maxOf { it.high },
                    low = bars.minOf { it.low },
                    close = bars.last().close
                )
            }
    }

    fun evaluate(
        history: List<ScreenM1Candle>,
        formingCandle: VisualCandle?,
        diagnosticBase: IndicatorDecision
    ): IndicatorDecision {
        val continuous = contiguousTail(history)
        val m4 = aggregateFourMinute(continuous)

        if (continuous.size < MIN_M1_CANDLES || m4.size < MIN_M4_CANDLES) {
            return scan(
                diagnosticBase, m4.size,
                "يجمع التطبيق شموع الأربع دقائق؛ المكتمل حالياً " + m4.size +
                    " من " + MIN_M4_CANDLES + "."
            )
        }

        val closes = m4.map { it.close }
        val fast = ema(closes, 3)
        val slow = ema(closes, 6)
        val atr = m4.takeLast(6).map { it.high - it.low }.average().coerceAtLeast(0.0001)
        val last = closes.lastIndex
        val spread = fast[last] - slow[last]
        val slope = slow[last] - slow[(last - 2).coerceAtLeast(0)]

        // Single directional rule: EMA3/EMA6 alignment plus EMA6 slope.
        val direction = when {
            spread > atr * 0.015 && slope >= 0.0 -> "UP"
            spread < -atr * 0.015 && slope <= 0.0 -> "DOWN"
            else -> null
        }
        if (direction == null) {
            return scan(diagnosticBase, m4.size,
                "اتجاه آخر أربع دقائق غير واضح؛ يستمر التحليل دون فرض صعود أو هبوط."
            ).copy(overallTrend = "غير حاسم", marketRegime = "اتجاه M4 غير حاسم")
        }

        val m1Votes = continuous.takeLast(3).count {
            if (direction == "UP") it.close > it.open else it.close < it.open
        }
        val formingAligned = formingCandle?.let { candle ->
            if (!valid(candle)) return@let false
            val range = (candle.high - candle.low).coerceAtLeast(0.0001)
            val bodyRatio = abs(candle.close - candle.open) / range
            val closePosition = (candle.close - candle.low) / range
            if (direction == "UP") {
                candle.close > candle.open && closePosition >= 0.50 && bodyRatio >= 0.08
            } else {
                candle.close < candle.open && closePosition <= 0.50 && bodyRatio >= 0.08
            }
        } ?: false

        // Two of the last three M1 candles, or the forming M1 candle, confirm M4.
        if (m1Votes < 2 && !formingAligned) {
            return scan(diagnosticBase, m4.size,
                "اتجاه الأربع دقائق " + direction + " موجود؛ ينتظر تأكيد شموع الدقيقة."
            ).copy(
                overallTrend = trendLabel(direction) + " (M4)",
                marketRegime = regimeLabel(direction)
            )
        }

        val recentM4Votes = m4.takeLast(3).count {
            if (direction == "UP") it.close > it.open else it.close < it.open
        }
        val spreadStrength = (abs(spread) / atr).coerceIn(0.0, 1.0)
        val slopeStrength = (abs(slope) / atr).coerceIn(0.0, 1.0)
        val score = (
            60 +
                (spreadStrength * 8.0).toInt() +
                (slopeStrength * 6.0).toInt() +
                (if (recentM4Votes >= 2) 5 else 0) +
                (if (formingAligned) 5 else 0)
            ).coerceIn(MIN_ENTRY_SCORE, 84)

        return diagnosticBase.copy(
            signal = direction,
            closedCandles = m4.size,
            emaTrend = direction,
            directionBias = trendLabel(direction),
            strengthScore = score,
            instantTrend = trendLabel(direction) + " (M1)",
            overallTrend = trendLabel(direction) + " (M4)",
            strategyName = STRATEGY_NAME,
            trendFeature = if (direction == "UP") 0.60 else -0.60,
            momentumFeature = if (direction == "UP") 0.35 else -0.35,
            priceActionFeature = if (direction == "UP") 0.45 else -0.45,
            secondaryFeature = 0.0,
            marketRegime = regimeLabel(direction),
            strategyConsensus = "طريقة واحدة: اتجاه M4 + تأكيد M1",
            falseBreakout = null,
            reason = if (direction == "UP")
                "اتجاه الأربع دقائق صاعد وتأكيد الدقيقة متوافق."
            else
                "اتجاه الأربع دقائق هابط وتأكيد الدقيقة متوافق."
        )
    }

    private fun contiguousTail(history: List<ScreenM1Candle>): List<ScreenM1Candle> {
        val sorted = history.filter(::valid).distinctBy { it.timestampMillis }.sortedBy { it.timestampMillis }
        if (sorted.isEmpty()) return emptyList()
        val reversed = mutableListOf<ScreenM1Candle>()
        for (index in sorted.indices.reversed()) {
            val current = sorted[index]
            if (reversed.isNotEmpty() &&
                reversed.last().timestampMillis - current.timestampMillis != MINUTE_MS
            ) break
            reversed.add(current)
        }
        return reversed.asReversed()
    }

    private fun ema(values: List<Double>, period: Int): List<Double> {
        val alpha = 2.0 / (period + 1.0)
        val output = ArrayList<Double>(values.size)
        var current = values.first()
        output.add(current)
        for (index in 1 until values.size) {
            current = values[index] * alpha + current * (1.0 - alpha)
            output.add(current)
        }
        return output
    }

    private fun valid(c: ScreenM1Candle): Boolean =
        c.timestampMillis >= 0L && c.open.isFinite() && c.high.isFinite() &&
            c.low.isFinite() && c.close.isFinite() && c.high > c.low &&
            c.high >= max(c.open, c.close) && c.low <= min(c.open, c.close)

    private fun valid(c: VisualCandle): Boolean =
        c.open.isFinite() && c.high.isFinite() && c.low.isFinite() && c.close.isFinite() &&
            c.high > c.low && c.high >= max(c.open, c.close) && c.low <= min(c.open, c.close)

    private fun trendLabel(direction: String) = if (direction == "UP") "صاعد" else "هابط"
    private fun regimeLabel(direction: String) =
        if (direction == "UP") "اتجاه صاعد (4 دقائق)" else "اتجاه هابط (4 دقائق)"

    private fun scan(base: IndicatorDecision, count: Int, reason: String) = base.copy(
        signal = "SCAN",
        closedCandles = count,
        directionBias = "محايد",
        strengthScore = 0,
        strategyName = STRATEGY_NAME,
        trendFeature = 0.0,
        momentumFeature = 0.0,
        priceActionFeature = 0.0,
        secondaryFeature = 0.0,
        strategyConsensus = "طريقة واحدة؛ لا توجد إشارة مكتملة",
        reason = reason
    )
}

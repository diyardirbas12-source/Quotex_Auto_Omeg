package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class AutoAdaptiveTenRegime(val label: String) {
    UPTREND("اتجاه صاعد"),
    DOWNTREND("اتجاه هابط"),
    RANGE("سوق عرضي"),
    STRONG_MOMENTUM("زخم قوي"),
    LOW_VOLATILITY("تذبذب ضعيف"),
    COMPRESSION("انكماش سعري"),
    TRUE_BREAKOUT("اختراق حقيقي"),
    FALSE_BREAKOUT("اختراق كاذب"),
    ABNORMAL_VOLATILITY("تقلب غير طبيعي"),
    TRANSITIONAL("سوق انتقالي"),
    INSUFFICIENT_DATA("بيانات غير كافية")
}

data class AutoAdaptiveTenMarketState(
    val regime: AutoAdaptiveTenRegime,
    val efficiencyRatio: Double = 0.0,
    val displacementAtr: Double = 0.0,
    val volatilityRatio: Double = 0.0,
    val compressionRatio: Double = 1.0
)

/**
 * The AUTO ADAPTIVE path is deliberately limited to these ten independent engines.
 * The wider manual catalogue remains unchanged and is not part of this AUTO pool.
 */
object AutoAdaptiveTenStrategyRegistry {
    const val ENGINE_COUNT = 10

    val allIds: List<String> = listOf(
        "MOVING_AVERAGE",
        "SUPERTREND",
        "ALLIGATOR",
        "MACD_HISTOGRAM",
        "BOLLINGER",
        "R01",
        "R07",
        "B02",
        "B07",
        "V06"
    )

    private val displayNames = mapOf(
        "MOVING_AVERAGE" to "EMA Pullback",
        "SUPERTREND" to "Supertrend",
        "ALLIGATOR" to "Alligator",
        "MACD_HISTOGRAM" to "MACD Histogram",
        "BOLLINGER" to "Bollinger Bands Reversal",
        "R01" to "RSI Mean Reversion",
        "R07" to "Support & Resistance Rejection",
        "B02" to "Bollinger Squeeze",
        "B07" to "Donchian Breakout",
        "V06" to "False Breakout / Liquidity Sweep"
    )

    init {
        require(allIds.size == ENGINE_COUNT)
        require(allIds.distinct().size == ENGINE_COUNT)
        require(displayNames.keys == allIds.toSet())
    }

    fun displayName(id: String): String = displayNames[id] ?: id

    fun candidateIdsFor(regime: AutoAdaptiveTenRegime): List<String> = when (regime) {
        AutoAdaptiveTenRegime.UPTREND,
        AutoAdaptiveTenRegime.DOWNTREND ->
            listOf("MOVING_AVERAGE", "SUPERTREND", "ALLIGATOR")

        AutoAdaptiveTenRegime.RANGE ->
            listOf("BOLLINGER", "R01", "R07")

        AutoAdaptiveTenRegime.STRONG_MOMENTUM ->
            listOf("MACD_HISTOGRAM", "SUPERTREND")

        AutoAdaptiveTenRegime.COMPRESSION ->
            listOf("B02")

        AutoAdaptiveTenRegime.TRUE_BREAKOUT ->
            listOf("B02", "B07")

        AutoAdaptiveTenRegime.FALSE_BREAKOUT ->
            listOf("V06")

        AutoAdaptiveTenRegime.LOW_VOLATILITY,
        AutoAdaptiveTenRegime.ABNORMAL_VOLATILITY,
        AutoAdaptiveTenRegime.TRANSITIONAL,
        AutoAdaptiveTenRegime.INSUFFICIENT_DATA -> emptyList()
    }
}

/**
 * Classifies completed candles only. It never produces a CALL/PUT signal and
 * never combines strategy outputs. One regime selects an eligible shortlist;
 * the independent engine selected from that shortlist is evaluated separately.
 */
object AutoAdaptiveTenMarketClassifier {
    private const val MIN_CANDLES = 40

    fun classify(bars: List<VisualCandle>): AutoAdaptiveTenMarketState {
        if (bars.size < MIN_CANDLES ||
            bars.any { !valid(it) } ||
            bars.zipWithNext().any { it.first.x >= it.second.x }
        ) {
            return AutoAdaptiveTenMarketState(AutoAdaptiveTenRegime.INSUFFICIENT_DATA)
        }

        val ranges = trueRanges(bars)
        val atr14 = ranges.takeLast(14).average()
        val atr40 = ranges.takeLast(40).average()
        if (!atr14.isFinite() || !atr40.isFinite() || atr14 <= 1e-10 || atr40 <= 1e-10) {
            return AutoAdaptiveTenMarketState(AutoAdaptiveTenRegime.INSUFFICIENT_DATA)
        }

        val last = bars.last()
        val lastRange = (last.high - last.low).coerceAtLeast(1e-10)
        val lastRangeAtr = lastRange / atr14
        if (lastRangeAtr >= 2.65) {
            return AutoAdaptiveTenMarketState(
                AutoAdaptiveTenRegime.ABNORMAL_VOLATILITY,
                volatilityRatio = lastRangeAtr
            )
        }

        val prior20 = bars.dropLast(1).takeLast(20)
        if (prior20.size < 12) {
            return AutoAdaptiveTenMarketState(AutoAdaptiveTenRegime.INSUFFICIENT_DATA)
        }

        val priorHigh = prior20.maxOf { it.high }
        val priorLow = prior20.minOf { it.low }
        val upperWick = (last.high - max(last.open, last.close)) / lastRange
        val lowerWick = (min(last.open, last.close) - last.low) / lastRange
        val bodyRatio = abs(last.close - last.open) / lastRange
        val closePosition = ((last.close - last.low) / lastRange).coerceIn(0.0, 1.0)

        val sweptHigh = last.high > priorHigh + atr14 * 0.02 &&
            last.close < priorHigh && upperWick >= 0.25
        val sweptLow = last.low < priorLow - atr14 * 0.02 &&
            last.close > priorLow && lowerWick >= 0.25
        if (sweptHigh || sweptLow) {
            return AutoAdaptiveTenMarketState(
                AutoAdaptiveTenRegime.FALSE_BREAKOUT,
                volatilityRatio = lastRangeAtr
            )
        }

        val recentPreBreak = ranges.dropLast(1).takeLast(5).average()
        val olderPreBreak = ranges.dropLast(6).takeLast(20).average()
        val compressionRatio = if (olderPreBreak > 1e-10) {
            recentPreBreak / olderPreBreak
        } else 1.0

        val breakoutUp = last.close > priorHigh + atr14 * 0.02 &&
            bodyRatio >= 0.42 && closePosition >= 0.62 &&
            (compressionRatio <= 0.90 || bodyRatio >= 0.62)
        val breakoutDown = last.close < priorLow - atr14 * 0.02 &&
            bodyRatio >= 0.42 && closePosition <= 0.38 &&
            (compressionRatio <= 0.90 || bodyRatio >= 0.62)
        if (breakoutUp || breakoutDown) {
            return AutoAdaptiveTenMarketState(
                AutoAdaptiveTenRegime.TRUE_BREAKOUT,
                volatilityRatio = lastRangeAtr,
                compressionRatio = compressionRatio
            )
        }

        if (compressionRatio <= 0.35 && lastRangeAtr <= 1.35) {
            return AutoAdaptiveTenMarketState(
                AutoAdaptiveTenRegime.COMPRESSION,
                volatilityRatio = lastRangeAtr,
                compressionRatio = compressionRatio
            )
        }

        val volatilityRegimeRatio = atr14 / atr40
        if (volatilityRegimeRatio <= 0.62) {
            return AutoAdaptiveTenMarketState(
                AutoAdaptiveTenRegime.LOW_VOLATILITY,
                volatilityRatio = volatilityRegimeRatio,
                compressionRatio = compressionRatio
            )
        }

        val sample = bars.takeLast(13)
        val path = sample.zipWithNext().sumOf { abs(it.second.close - it.first.close) }
        val displacement = abs(sample.last().close - sample.first().close)
        val efficiency = if (path > 1e-10) (displacement / path).coerceIn(0.0, 1.0) else 0.0
        val displacementAtr = displacement / atr14

        val lastFour = bars.takeLast(4)
        val bullishCount = lastFour.count { it.close > it.open }
        val bearishCount = lastFour.count { it.close < it.open }
        val averageBody = lastFour.map {
            abs(it.close - it.open) / (it.high - it.low).coerceAtLeast(1e-10)
        }.average()
        if (averageBody >= 0.48 && displacementAtr >= 0.85 &&
            (bullishCount >= 3 || bearishCount >= 3)
        ) {
            return AutoAdaptiveTenMarketState(
                AutoAdaptiveTenRegime.STRONG_MOMENTUM,
                efficiency, displacementAtr, volatilityRegimeRatio, compressionRatio
            )
        }

        val closes = bars.map { it.close }
        val fast = ema(closes, 20)
        val slow = ema(closes, 40)
        val slopeIndex = (fast.lastIndex - 4).coerceAtLeast(0)
        val fastSlopeAtr = (fast.last() - fast[slopeIndex]) / atr14

        if (efficiency >= 0.34 && displacementAtr >= 0.62) {
            if (fast.last() > slow.last() && fastSlopeAtr >= 0.015) {
                return AutoAdaptiveTenMarketState(
                    AutoAdaptiveTenRegime.UPTREND,
                    efficiency, displacementAtr, volatilityRegimeRatio, compressionRatio
                )
            }
            if (fast.last() < slow.last() && fastSlopeAtr <= -0.015) {
                return AutoAdaptiveTenMarketState(
                    AutoAdaptiveTenRegime.DOWNTREND,
                    efficiency, displacementAtr, volatilityRegimeRatio, compressionRatio
                )
            }
        }

        if (efficiency <= 0.35 || displacementAtr <= 0.58) {
            return AutoAdaptiveTenMarketState(
                AutoAdaptiveTenRegime.RANGE,
                efficiency, displacementAtr, volatilityRegimeRatio, compressionRatio
            )
        }

        return AutoAdaptiveTenMarketState(
            AutoAdaptiveTenRegime.TRANSITIONAL,
            efficiency, displacementAtr, volatilityRegimeRatio, compressionRatio
        )
    }

    private fun valid(candle: VisualCandle): Boolean =
        candle.open.isFinite() && candle.high.isFinite() &&
            candle.low.isFinite() && candle.close.isFinite() &&
            candle.high > candle.low &&
            candle.high >= max(candle.open, candle.close) &&
            candle.low <= min(candle.open, candle.close)

    private fun trueRanges(bars: List<VisualCandle>): List<Double> =
        bars.mapIndexed { index, candle ->
            if (index == 0) {
                candle.high - candle.low
            } else {
                val previousClose = bars[index - 1].close
                max(
                    candle.high - candle.low,
                    max(abs(candle.high - previousClose), abs(candle.low - previousClose))
                )
            }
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
}

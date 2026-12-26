package com.quotexauto.omega

import kotlin.math.floor
import kotlin.math.abs

data class HistoricalBacktestResult(
    val historyCandles: Int = 0,
    val holdoutStart: Int = 0,
    val holdoutSamples: Int = 0,
    val predictions: Int = 0,
    val wins: Int = 0,
    val losses: Int = 0,
    val draws: Int = 0,
    val missed: Int = 0
) {
    val decisive: Int get() = wins + losses
    val accuracyPercent: Double? get() =
        if (decisive > 0) wins * 100.0 / decisive else null
    val coveragePercent: Double? get() =
        if (holdoutSamples > 0) predictions * 100.0 / holdoutSamples else null
    val isReady: Boolean get() = holdoutSamples >= MIN_HOLDOUT_SAMPLES

    companion object {
        const val MIN_WARMUP_CANDLES = 20
        const val MIN_HOLDOUT_SAMPLES = 4
    }
}

/**
 * Chronological walk-forward validation over the candles currently visible.
 * Each prediction sees only candles strictly before its target candle. The last
 * 30% is held out from the warm-up segment; no future candles enter indicators.
 * All values remain screen-derived and are not broker-grade historical OHLC.
 */
object HistoricalBacktester {
    fun evaluate(visibleCandles: List<VisualCandle>): HistoricalBacktestResult {
        val bars = visibleCandles
            .filter { it.open.isFinite() && it.high.isFinite() && it.low.isFinite() && it.close.isFinite() }
            .sortedBy { it.x }
            .takeLast(180)

        if (bars.size < HistoricalBacktestResult.MIN_WARMUP_CANDLES +
            HistoricalBacktestResult.MIN_HOLDOUT_SAMPLES
        ) {
            return HistoricalBacktestResult(historyCandles = bars.size)
        }

        val holdoutStart = maxOf(
            HistoricalBacktestResult.MIN_WARMUP_CANDLES,
            floor(bars.size * 0.70).toInt()
        ).coerceAtMost(bars.lastIndex)
        var predictions = 0
        var wins = 0
        var losses = 0
        var draws = 0
        var missed = 0

        for (targetIndex in holdoutStart until bars.size) {
            val prefix = bars.subList(0, targetIndex)
            val closes = prefix.map { it.close }
            val prediction = StrategyEngine.evaluate(
                closes,
                prefix,
                StrategyWeights.DEFAULT
            )
            val actualMove = bars[targetIndex].close - bars[targetIndex - 1].close
            if (abs(actualMove) < 0.02) {
                draws++
                continue
            }
            if (prediction.signal != "UP" && prediction.signal != "DOWN") {
                missed++
                continue
            }
            predictions++
            val correct = (prediction.signal == "UP" && actualMove > 0.0) ||
                (prediction.signal == "DOWN" && actualMove < 0.0)
            if (correct) wins++ else losses++
        }

        return HistoricalBacktestResult(
            historyCandles = bars.size,
            holdoutStart = holdoutStart,
            holdoutSamples = bars.size - holdoutStart,
            predictions = predictions,
            wins = wins,
            losses = losses,
            draws = draws,
            missed = missed
        )
    }
}

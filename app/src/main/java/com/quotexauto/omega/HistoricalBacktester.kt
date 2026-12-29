package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max

data class HistoricalBacktestResult(
    val historyCandles: Int = 0,
    val holdoutStart: Int = 0,
    val holdoutSamples: Int = 0,
    val predictions: Int = 0,
    val wins: Int = 0,
    val losses: Int = 0,
    val draws: Int = 0,
    val missed: Int = 0,
    val excludedDataGaps: Int = 0,
    val folds: Int = 0,
    val dataSource: String = "لقطات الشاشة",
    val asset: String = "غير محدد",
    val timeframe: String = "M1",
    val firstTimestamp: Long = 0L,
    val lastTimestamp: Long = 0L
) {
    val decisive: Int get() = wins + losses
    val accuracyPercent: Double? get() =
        if (decisive > 0) wins * 100.0 / decisive else null
    val coveragePercent: Double? get() =
        if (holdoutSamples > 0) predictions * 100.0 / holdoutSamples else null
    val isReady: Boolean get() = holdoutSamples >= MIN_HOLDOUT_SAMPLES

    companion object {
        const val MIN_WARMUP_CANDLES = 20
        const val MIN_OHLC_WARMUP_CANDLES = 50
        const val MIN_HOLDOUT_SAMPLES = 10
        const val MAX_HISTORY_CANDLES = 5_000
        const val TARGET_FOLDS = 5
        const val MIN_BASELINE_SIGNAL_SCORE = 82
    }
}

/**
 * Expanding-window walk-forward validation. For each target index, the
 * prediction receives bars [0, targetIndex) only. The target candle is used
 * solely to score the already-made prediction; no target or later OHLC values
 * are passed to StrategyEngine.
 */
object HistoricalBacktester {
    fun evaluate(visibleCandles: List<VisualCandle>): HistoricalBacktestResult {
        val bars = visibleCandles
            .filter { valid(it) }
            .sortedBy { it.x }
            .takeLast(HistoricalBacktestResult.MAX_HISTORY_CANDLES)
        return evaluateOrdered(
            bars, "لقطات الشاشة المرئية", "غير محدد", null,
            HistoricalBacktestResult.MIN_WARMUP_CANDLES
        )
    }

    fun evaluateImported(history: OhlcHistory): HistoricalBacktestResult {
        val bars = history.bars.takeLast(HistoricalBacktestResult.MAX_HISTORY_CANDLES)
            .mapIndexed { index, bar ->
                VisualCandle(
                    x = index,
                    open = bar.open,
                    high = bar.high,
                    low = bar.low,
                    close = bar.close,
                    bullish = bar.close >= bar.open
                )
            }
        return evaluateOrdered(
            bars,
            "CSV OHLC مستورد من المستخدم",
            history.asset,
            history.bars.takeLast(HistoricalBacktestResult.MAX_HISTORY_CANDLES)
                .map { it.timestampMillis },
            HistoricalBacktestResult.MIN_OHLC_WARMUP_CANDLES,
            history.expectedIntervalMillis,
            history.timeframe
        )
    }

    /**
     * Test seam for the anti-lookahead invariant. The implementation never
     * reads index targetIndex or anything after it while building a prediction.
     */
    internal fun qualifiesBaselinePrediction(signal: String, strengthScore: Int): Boolean =
        signal in setOf("UP", "DOWN") && strengthScore >= HistoricalBacktestResult.MIN_BASELINE_SIGNAL_SCORE

    fun predictUsingPastOnly(bars: List<VisualCandle>, targetIndex: Int): StrategyResult {
        require(targetIndex in 1 until bars.size) { "targetIndex must have a previous candle and a target" }
        val prefix = bars.subList(0, targetIndex)
        return StrategyEngine.evaluate(prefix.map { it.close }, prefix, StrategyWeights.DEFAULT)
    }

    private fun evaluateOrdered(
        bars: List<VisualCandle>,
        dataSource: String,
        asset: String,
        timestamps: List<Long>?,
        requiredWarmup: Int,
        expectedIntervalMillis: Long? = null,
        timeframe: String = "M1"
    ): HistoricalBacktestResult {
        val minimum = requiredWarmup + HistoricalBacktestResult.MIN_HOLDOUT_SAMPLES
        if (bars.size < minimum) {
            return HistoricalBacktestResult(
                historyCandles = bars.size,
                dataSource = dataSource,
                asset = asset,
                timeframe = timeframe,
                firstTimestamp = timestamps?.firstOrNull() ?: 0L,
                lastTimestamp = timestamps?.lastOrNull() ?: 0L
            )
        }

        val holdoutStart = maxOf(
            requiredWarmup,
            floor(bars.size * 0.70).toInt()
        ).coerceAtMost(bars.lastIndex)
        var predictions = 0
        var wins = 0
        var losses = 0
        var draws = 0
        var missed = 0
        var excludedDataGaps = 0
        var eligibleHoldoutSamples = 0

        for (targetIndex in holdoutStart until bars.size) {
            if (timestamps != null && expectedIntervalMillis != null) {
                // The strategy and optional feature stack can inspect up to
                // 180 preceding bars. Exclude a sample if any part of that
                // available lookback crosses a missing or irregular interval.
                val continuityStart = (targetIndex - 180).coerceAtLeast(1)
                val hasGapInWindow = (continuityStart..targetIndex).any { index ->
                    val elapsed = timestamps[index] - timestamps[index - 1]
                    !OhlcCsvImporter.matchesExpectedInterval(elapsed, expectedIntervalMillis)
                }
                if (hasGapInWindow) {
                    excludedDataGaps++
                    continue
                }
            }
            eligibleHoldoutSamples++
            val prediction = predictUsingPastOnly(bars, targetIndex)
            val previous = bars[targetIndex - 1]
            val target = bars[targetIndex]
            val actualDirection = CandleOutcomeMath.direction(
                target.open, target.high, target.low, target.close
            )
            if (actualDirection == null) {
                missed++
                continue
            }
            if (actualDirection == 0) {
                draws++
                continue
            }
            if (!qualifiesBaselinePrediction(prediction.signal, prediction.strengthScore)) {
                missed++
                continue
            }
            predictions++
            val correct = (prediction.signal == "UP" && actualDirection > 0) ||
                (prediction.signal == "DOWN" && actualDirection < 0)
            if (correct) wins++ else losses++
        }

        val foldCount = if (eligibleHoldoutSamples > 0) {
            val eligibleFoldSize = max(1, ceil(eligibleHoldoutSamples / HistoricalBacktestResult.TARGET_FOLDS.toDouble()).toInt())
            ceil(eligibleHoldoutSamples / eligibleFoldSize.toDouble()).toInt()
        } else 0
        return HistoricalBacktestResult(
            historyCandles = bars.size,
            holdoutStart = holdoutStart,
            holdoutSamples = eligibleHoldoutSamples,
            predictions = predictions,
            wins = wins,
            losses = losses,
            draws = draws,
            missed = missed,
            excludedDataGaps = excludedDataGaps,
            folds = foldCount,
            dataSource = dataSource,
            asset = asset,
            timeframe = timeframe,
            firstTimestamp = timestamps?.firstOrNull() ?: 0L,
            lastTimestamp = timestamps?.lastOrNull() ?: 0L
        )
    }

    private fun valid(candle: VisualCandle): Boolean =
        candle.open.isFinite() && candle.high.isFinite() && candle.low.isFinite() &&
            candle.close.isFinite() && candle.high > candle.low &&
            candle.high >= maxOf(candle.open, candle.close) &&
            candle.low <= minOf(candle.open, candle.close)
}

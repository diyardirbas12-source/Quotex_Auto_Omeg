package com.quotexauto.omega

import kotlin.math.max

data class BacktestTrade(
    val timestampMillis: Long,
    val strategy: String,
    val marketRegime: String,
    val won: Boolean,
    /** Net return multiplier on a winning stake, e.g. 0.82 for an 82% payout. */
    val payoutRatio: Double = 0.80
)
data class BacktestMetrics(
    val totalSignals: Int,
    val winningSignals: Int,
    val losingSignals: Int,
    val winRatePercent: Double?,
    val signalFrequencyPerDay: Double?,
    val maximumLosingStreak: Int,
    val maximumDrawdownUnits: Double,
    val expectedValuePerStake: Double?
)
data class WalkForwardPartitions(
    val training: List<BacktestTrade>,
    val calibration: List<BacktestTrade>,
    val outOfSampleTest: List<BacktestTrade>
)
data class RollingWalkForwardFold(
    val index: Int,
    val trainingSamples: Int,
    val calibrationSamples: Int,
    val testStartMillis: Long,
    val testEndMillis: Long,
    val testMetrics: BacktestMetrics
)
data class RollingWalkForwardResult(
    val folds: List<RollingWalkForwardFold>,
    val outOfSampleMetrics: BacktestMetrics?
)
data class WalkForwardReport(
    val partitions: WalkForwardPartitions,
    val trainingMetrics: BacktestMetrics,
    val calibrationMetrics: BacktestMetrics,
    /** Single terminal chronological holdout retained for backwards compatibility. */
    val outOfSampleMetrics: BacktestMetrics,
    val byStrategy: Map<String, BacktestMetrics>,
    val byMarketRegime: Map<String, BacktestMetrics>,
    /** Metrics over disjoint test windows from repeated expanding-window validation. */
    val rollingOutOfSampleMetrics: BacktestMetrics? = null,
    val rollingFolds: List<RollingWalkForwardFold> = emptyList()
)

object OutOfSampleBacktestingEngine {
    const val MIN_ROLLING_FOLDS = 3
    const val MIN_ROLLING_TEST_SAMPLES = 10

    fun splitChronologically(
        trades: List<BacktestTrade>,
        trainingFraction: Double = 0.60,
        calibrationFraction: Double = 0.20
    ): WalkForwardPartitions {
        require(trainingFraction in 0.50..0.80)
        require(calibrationFraction in 0.10..0.30)
        require(trainingFraction + calibrationFraction < 1.0)
        require(trades.zipWithNext().all { it.first.timestampMillis <= it.second.timestampMillis }) {
            "Trades must be sorted chronologically; input was not reordered silently."
        }
        require(trades.size >= 10) { "At least 10 outcomes are required for a three-way split." }
        val trainingEnd = (trades.size * trainingFraction).toInt().coerceIn(1, trades.size - 2)
        val calibrationSize = (trades.size * calibrationFraction).toInt()
            .coerceIn(1, trades.size - trainingEnd - 1)
        val calibrationEnd = trainingEnd + calibrationSize
        return WalkForwardPartitions(
            trades.subList(0, trainingEnd).toList(),
            trades.subList(trainingEnd, calibrationEnd).toList(),
            trades.subList(calibrationEnd, trades.size).toList()
        )
    }

    /** Expanding training window; each fresh calibration block precedes a disjoint test block. */
    fun rollingWalkForward(
        trades: List<BacktestTrade>,
        trainingFraction: Double = 0.50,
        calibrationFraction: Double = 0.15,
        testFraction: Double = 0.10
    ): RollingWalkForwardResult {
        require(trainingFraction in 0.40..0.75)
        require(calibrationFraction in 0.10..0.25)
        require(testFraction in 0.05..0.20)
        require(trainingFraction + calibrationFraction + testFraction < 1.0)
        require(trades.zipWithNext().all { it.first.timestampMillis <= it.second.timestampMillis }) {
            "Trades must be sorted chronologically; rolling validation refuses unsorted data."
        }
        if (trades.size < 30) return RollingWalkForwardResult(emptyList(), null)
        val count = trades.size
        val trainingSize = max(30, (count * trainingFraction).toInt())
        val calibrationSize = max(10, (count * calibrationFraction).toInt())
        val testSize = max(MIN_ROLLING_TEST_SAMPLES, (count * testFraction).toInt())
        if (trainingSize + calibrationSize + testSize > count) {
            return RollingWalkForwardResult(emptyList(), null)
        }
        val folds = mutableListOf<RollingWalkForwardFold>()
        val oosTrades = mutableListOf<BacktestTrade>()
        var trainingEnd = trainingSize
        while (trainingEnd + calibrationSize + testSize <= count) {
            val calibrationEnd = trainingEnd + calibrationSize
            val testEnd = calibrationEnd + testSize
            val testWindow = trades.subList(calibrationEnd, testEnd).toList()
            folds += RollingWalkForwardFold(
                index = folds.size + 1,
                trainingSamples = trainingEnd,
                calibrationSamples = calibrationSize,
                testStartMillis = testWindow.first().timestampMillis,
                testEndMillis = testWindow.last().timestampMillis,
                testMetrics = evaluate(testWindow)
            )
            oosTrades += testWindow
            // Advancing by a complete test block prevents duplicated OOS scoring.
            trainingEnd += testSize
        }
        return RollingWalkForwardResult(
            folds = folds,
            outOfSampleMetrics = oosTrades.takeIf { it.isNotEmpty() }?.let(::evaluate)
        )
    }

    fun evaluate(trades: List<BacktestTrade>): BacktestMetrics {
        require(trades.zipWithNext().all { it.first.timestampMillis <= it.second.timestampMillis }) {
            "Trades must be chronological."
        }
        require(trades.all { it.payoutRatio.isFinite() && it.payoutRatio >= 0.0 }) {
            "Payout ratios must be finite and non-negative."
        }
        if (trades.isEmpty()) return BacktestMetrics(0, 0, 0, null, null, 0, 0.0, null)
        val wins = trades.count { it.won }
        val losses = trades.size - wins
        val winRate = wins.toDouble() / trades.size * 100.0
        val days = if (trades.size < 2) null else
            ((trades.last().timestampMillis - trades.first().timestampMillis).toDouble() / 86_400_000.0)
                .coerceAtLeast(1.0)
        val frequency = days?.let { trades.size / it }
        var equity = 0.0
        var peak = 0.0
        var maxDrawdown = 0.0
        var streak = 0
        var maxStreak = 0
        var net = 0.0
        trades.forEach { trade ->
            val pnl = if (trade.won) trade.payoutRatio else -1.0
            net += pnl
            equity += pnl
            peak = max(peak, equity)
            maxDrawdown = max(maxDrawdown, peak - equity)
            if (trade.won) streak = 0 else {
                streak++
                maxStreak = max(maxStreak, streak)
            }
        }
        return BacktestMetrics(
            trades.size, wins, losses, winRate, frequency, maxStreak, maxDrawdown, net / trades.size
        )
    }

    fun report(trades: List<BacktestTrade>): WalkForwardReport {
        val split = splitChronologically(trades)
        val rolling = rollingWalkForward(trades)
        return WalkForwardReport(
            partitions = split,
            trainingMetrics = evaluate(split.training),
            calibrationMetrics = evaluate(split.calibration),
            outOfSampleMetrics = evaluate(split.outOfSampleTest),
            byStrategy = trades.groupBy { it.strategy }.mapValues { evaluate(it.value) },
            byMarketRegime = trades.groupBy { it.marketRegime }.mapValues { evaluate(it.value) },
            rollingOutOfSampleMetrics = rolling.outOfSampleMetrics,
            rollingFolds = rolling.folds
        )
    }
}

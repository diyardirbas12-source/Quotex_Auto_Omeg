package com.quotexauto.omega

import kotlin.math.max

data class IndependentStrategyBacktestRow(
    val strategyId: String,
    val strategyName: String,
    val family: IndependentStrategyFamily,
    val setupSamples: Int,
    val eligibleTargets: Int,
    val missedSetups: Int,
    val outOfSampleReport: WalkForwardReport?
)

data class IndependentStrategyBacktestReport(
    val asset: String,
    val timeframe: String,
    val sourceCandles: Int,
    val testedTargetCandles: Int,
    val excludedGapWindows: Int,
    val invalidTargetCandles: Int,
    val payoutRatio: Double,
    val rows: List<IndependentStrategyBacktestRow>,
    val limitation: String
) {
    val enginesTested: Int get() = rows.size
}

/**
 * Closed-candle setup backtest for the complete 100-engine catalogue.
 *
 * The predictor sees only the prefix strictly before the target candle. The
 * target candle is used only for scoring. This is intentionally a SETUP-ONLY
 * proxy: it cannot reproduce the live five-seconds-before-close forming-candle
 * trigger because ordinary M1 OHLC files do not contain that intrabar snapshot.
 * For exact live parity, import timestamped intraminute screen/OHLC snapshots.
 */
object IndependentStrategyBacktestingEngine {
    const val MAX_HISTORY_CANDLES = 5_000
    const val MAX_LOOKBACK_CANDLES = 80
    const val MIN_OOS_SIGNALS = 50

    private data class StrategyAccumulator(
        val trades: MutableList<BacktestTrade> = mutableListOf(),
        var eligibleTargets: Int = 0,
        var missedSetups: Int = 0
    )

    fun evaluate(
        history: OhlcHistory,
        payoutRatio: Double,
        minimumSetupScore: Int = IndependentMarketStrategyRouter.MIN_FINAL_SCORE
    ): IndependentStrategyBacktestReport {
        require(payoutRatio.isFinite() && payoutRatio >= 0.0) {
            "payoutRatio must be a finite non-negative net return multiplier."
        }
        require(minimumSetupScore in 0..100)
        val source = history.bars.takeLast(MAX_HISTORY_CANDLES)
        val expectedIntervalMillis = history.expectedIntervalMillis
        val bars = source.mapIndexed { index, bar ->
            VisualCandle(
                x = index,
                open = bar.open,
                high = bar.high,
                low = bar.low,
                close = bar.close,
                bullish = bar.close >= bar.open
            )
        }
        val accumulators = IndependentStrategyCatalogue.all().associate { it.id to StrategyAccumulator() }
        var testedTargets = 0
        var excludedGapWindows = 0
        var invalidTargets = 0

        for (targetIndex in 40 until bars.size) {
            val prefixStart = (targetIndex - MAX_LOOKBACK_CANDLES).coerceAtLeast(0)
            val prefix = bars.subList(prefixStart, targetIndex)
            val target = bars[targetIndex]
            if (!valid(target)) {
                invalidTargets++
                continue
            }
            if (prefix.size < 30 ||
                (expectedIntervalMillis != null &&
                    !hasContinuousWindow(source, prefixStart, targetIndex, expectedIntervalMillis))
            ) {
                excludedGapWindows++
                continue
            }

            val regime = IndependentMarketRegimeClassifier.classify(prefix, honorUserEnablement = false)
            val family = IndependentStrategyPack100.familyFor(regime.regime) ?: continue
            val actualDirection = CandleOutcomeMath.direction(
                target.open, target.high, target.low, target.close
            )
            if (actualDirection == null) {
                invalidTargets++
                continue
            }
            testedTargets++
            if (actualDirection == 0) continue

            for (engine in IndependentStrategyCatalogue.all()) {
                if (engine.family != family || prefix.size < engine.requiredCandles) continue
                val accumulator = accumulators.getValue(engine.id)
                accumulator.eligibleTargets++
                val decision = engine.evaluateClosedSetup(
                    prefix,
                    IndicatorDecision(
                        signal = "SCAN",
                        rsi = null,
                        emaTrend = "غير مستخدم",
                        macdTrend = "غير مستخدم",
                        reason = "Backtest prefix only",
                        closedCandles = prefix.size
                    )
                )
                if (decision.signal != "UP" && decision.signal != "DOWN" ||
                    decision.strengthScore < minimumSetupScore
                ) {
                    accumulator.missedSetups++
                    continue
                }
                val won = (decision.signal == "UP" && actualDirection > 0) ||
                    (decision.signal == "DOWN" && actualDirection < 0)
                accumulator.trades += BacktestTrade(
                    timestampMillis = source[targetIndex].timestampMillis,
                    strategy = engine.name,
                    marketRegime = regime.regime.label,
                    won = won,
                    payoutRatio = payoutRatio
                )
            }
        }

        val rows = IndependentStrategyCatalogue.all().map { engine ->
            val accumulator = accumulators.getValue(engine.id)
            val report = outOfSampleReportIfReady(accumulator.trades)
            IndependentStrategyBacktestRow(
                strategyId = engine.id,
                strategyName = engine.name,
                family = engine.family,
                setupSamples = accumulator.trades.size,
                eligibleTargets = accumulator.eligibleTargets,
                missedSetups = accumulator.missedSetups,
                outOfSampleReport = report
            )
        }
        return IndependentStrategyBacktestReport(
            asset = history.asset,
            timeframe = history.timeframe,
            sourceCandles = source.size,
            testedTargetCandles = testedTargets,
            excludedGapWindows = excludedGapWindows,
            invalidTargetCandles = invalidTargets,
            payoutRatio = payoutRatio,
            rows = rows,
            limitation = "اختبار إعدادات الشموع المغلقة فقط؛ لا يعيد محاكاة لقطة الشمعة الجارية قبل الإغلاق بخمس ثوانٍ، ولذلك لا يساوي اختبار الإشارة الحية. لا تُستخدم هذه النتائج لترتيب المحركات الحية؛ الترتيب الحي يعتمد على نتائج Paper المنفصلة."
        )
    }


    /**
     * Publish a walk-forward report only when the held-out test partition,
     * not the full collection of trades, contains the required sample count.
     */
    internal fun outOfSampleReportIfReady(trades: List<BacktestTrade>): WalkForwardReport? {
        if (trades.size < 10) return null
        val report = OutOfSampleBacktestingEngine.report(
            trades.sortedBy(BacktestTrade::timestampMillis)
        )
        return report.takeIf { it.outOfSampleMetrics.totalSignals >= MIN_OOS_SIGNALS }
    }

    private fun hasContinuousWindow(
        bars: List<OhlcBar>,
        startInclusive: Int,
        targetExclusive: Int,
        expectedIntervalMillis: Long
    ): Boolean {
        if (expectedIntervalMillis <= 0L) return false
        val from = max(1, startInclusive + 1)
        for (index in from..targetExclusive) {
            val elapsed = bars[index].timestampMillis - bars[index - 1].timestampMillis
            if (!OhlcCsvImporter.matchesExpectedInterval(elapsed, expectedIntervalMillis)) return false
        }
        return true
    }

    private fun valid(candle: VisualCandle): Boolean =
        candle.open.isFinite() && candle.high.isFinite() && candle.low.isFinite() &&
            candle.close.isFinite() && candle.high > candle.low &&
            candle.high >= maxOf(candle.open, candle.close) &&
            candle.low <= minOf(candle.open, candle.close)
}

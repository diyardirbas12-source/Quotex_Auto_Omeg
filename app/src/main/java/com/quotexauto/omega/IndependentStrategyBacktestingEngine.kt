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
 * Closed-candle, anti-lookahead backtest for all 105 independent catalogue engines.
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
    const val MIN_WALK_FORWARD_FOLDS = OutOfSampleBacktestingEngine.MIN_ROLLING_FOLDS

    private data class StrategyAccumulator(
        val trades: MutableList<BacktestTrade> = mutableListOf(),
        var eligibleTargets: Int = 0,
        var missedSetups: Int = 0
    )

    fun evaluate(
        history: OhlcHistory,
        payoutRatio: Double,
        minimumSetupScore: Int? = null
    ): IndependentStrategyBacktestReport {
        require(payoutRatio.isFinite() && payoutRatio >= 0.0) {
            "payoutRatio must be a finite non-negative net return multiplier."
        }
        require(minimumSetupScore == null || minimumSetupScore in 0..100)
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
        val options = AtlasStrategyCatalogue.all()
        val accumulators = options.associate { it.id to StrategyAccumulator() }
        var testedTargets = 0
        var excludedGapWindows = 0
        var invalidTargets = 0

        for (targetIndex in 41 until bars.size) {
            val windowStart = (targetIndex - MAX_LOOKBACK_CANDLES).coerceAtLeast(0)
            val historyBeforeTarget = bars.subList(windowStart, targetIndex)
            val target = bars[targetIndex]
            if (!valid(target)) {
                invalidTargets++
                continue
            }
            if (historyBeforeTarget.size < 36 ||
                (expectedIntervalMillis != null &&
                    !hasContinuousWindow(source, windowStart, targetIndex, expectedIntervalMillis))
            ) {
                excludedGapWindows++
                continue
            }

            val regime = IndependentMarketRegimeClassifier.classify(
                historyBeforeTarget,
                honorUserEnablement = false,
                selectCandidate = false
            )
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

            // The latest completed historical candle is the trigger; the target
            // candle is strictly held out and is never passed into a strategy.
            val trigger = historyBeforeTarget.last()
            val prefix = historyBeforeTarget.dropLast(1)
            val base = IndicatorEngine.waitDecision(
                "Backtest: history prefix only", prefix.size
            )

            for (option in options) {
                val optionFamily = familyOf(option) ?: continue
                if (optionFamily != family) continue
                val required = requiredCandles(option)
                if (prefix.size < required) continue

                val accumulator = accumulators.getValue(option.id)
                accumulator.eligibleTargets++
                val decision = evaluateOption(option, prefix, trigger, base)
                val direction = decision?.signal
                if (decision == null ||
                    (direction != "UP" && direction != "DOWN") ||
                    (minimumSetupScore != null && decision.strengthScore < minimumSetupScore)
                ) {
                    accumulator.missedSetups++
                    continue
                }
                val won = (direction == "UP" && actualDirection > 0) ||
                    (direction == "DOWN" && actualDirection < 0)
                accumulator.trades += BacktestTrade(
                    timestampMillis = source[targetIndex].timestampMillis,
                    strategy = option.name,
                    marketRegime = regime.regime.label,
                    won = won,
                    payoutRatio = payoutRatio
                )
            }
        }

        val rows = options.map { option ->
            val accumulator = accumulators.getValue(option.id)
            val report = outOfSampleReportIfReady(accumulator.trades)
            IndependentStrategyBacktestRow(
                strategyId = option.id,
                strategyName = option.name,
                family = familyOf(option) ?: IndependentStrategyFamily.TREND,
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
            limitation = "اختبار 105 محركات على شموع OHLC مغلقة مع فصل زمني صارم: كل قرار يستخدم البيانات السابقة فقط والشمعة التالية هدف تقييم. هذا لا يعيد محاكاة لقطة الشاشة داخل الدقيقة قبل الإغلاق بخمس ثوانٍ، ولذلك لا يساوي اختبار الإشارة الحية. لا تدخل نتائج هذا المختبر تلقائياً في معايرة السجل الورقي."
        )
    }

    private fun familyOf(option: AtlasStrategyOption): IndependentStrategyFamily? {
        return IndependentStrategyCatalogue.byName(option.name)?.family ?: when (option.id) {
            "ALLIGATOR", "SUPERTREND", "MOVING_AVERAGE" -> IndependentStrategyFamily.TREND
            "BOLLINGER" -> IndependentStrategyFamily.RANGE
            "MACD_HISTOGRAM" -> IndependentStrategyFamily.MOMENTUM
            else -> null
        }
    }

    private fun requiredCandles(option: AtlasStrategyOption): Int =
        IndependentStrategyCatalogue.byName(option.name)?.requiredCandles ?: when (option.id) {
            "ALLIGATOR" -> M1AlligatorStrategy.REQUIRED_CANDLES
            "MACD_HISTOGRAM", "SUPERTREND" -> 50
            "BOLLINGER", "MOVING_AVERAGE" -> 35
            else -> 50
        }

    private fun evaluateOption(
        option: AtlasStrategyOption,
        closed: List<VisualCandle>,
        trigger: VisualCandle,
        base: IndicatorDecision
    ): IndicatorDecision? = when (option.id) {
        "ALLIGATOR" -> M1AlligatorStrategy.evaluate(
            visibleClosedCandles = closed,
            diagnosticBase = base,
            formingCandle = trigger,
            minimumScore = M1AlligatorStrategy.MIN_SCORE
        )
        "MACD_HISTOGRAM" -> MacdHistogramIndependentStrategy.evaluate(
            closed, trigger, base, minimumScore = 75
        )
        "SUPERTREND" -> SupertrendIndependentStrategy.evaluate(
            closed, trigger, base, minimumScore = 75
        )
        "BOLLINGER" -> BollingerBandsOnlyStrategy.evaluate(
            closed, trigger,
            BollingerMaAdaptiveLearner.Tuning(60, 0.10, 0.45, 2.45, 0, null),
            base
        )
        "MOVING_AVERAGE" -> MovingAverageOnlyStrategy.evaluate(
            closed, trigger,
            BollingerMaAdaptiveLearner.Tuning(60, 0.10, 0.45, 2.45, 0, null),
            base
        )
        else -> IndependentStrategyCatalogue.byId(option.id)?.evaluate(
            closed, trigger, base, minimumScore = 56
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
        val rolling = report.rollingOutOfSampleMetrics
        return report.takeIf {
            report.rollingFolds.size >= MIN_WALK_FORWARD_FOLDS &&
                rolling != null && rolling.totalSignals >= MIN_OOS_SIGNALS
        }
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

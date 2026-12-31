package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class IntelligentMarketRegime(val label: String) {
    STRONG_UPTREND("Strong Uptrend"),
    STRONG_DOWNTREND("Strong Downtrend"),
    WEAK_TREND("Weak Trend"),
    SIDEWAYS("Sideways Market"),
    HIGH_VOLATILITY("High Volatility"),
    LOW_VOLATILITY("Low Volatility"),
    BREAKOUT("Breakout"),
    REVERSAL("Reversal"),
    TRANSITION("Market Transition"),
    INSUFFICIENT_DATA("Insufficient Data")
}

enum class CoreStrategy(val label: String) {
    BOLLINGER("Bollinger Bands"),
    MOVING_AVERAGE("Moving Average"),
    ALLIGATOR("Alligator"),
    PRICE_ACTION("Price Action")
}

enum class WaitReasonCode {
    INSUFFICIENT_CANDLES,
    LOW_IMAGE_QUALITY,
    CONFLICTING_DIRECTION,
    MARKET_TRANSITION,
    WEAK_MOMENTUM,
    STRATEGY_NOT_APPLICABLE,
    STALE_SCREEN_DATA,
    SYNCHRONIZATION_ERROR,
    INVALID_CANDLE_DATA,
    SIGNAL_SCORE_TOO_LOW
}

data class WaitDiagnostic(
    val code: WaitReasonCode,
    val explanation: String,
    val currentValue: String? = null,
    val requiredValue: String? = null
) {
    fun render(): String = buildString {
        append("[WAIT:")
        append(code.name)
        append("] ")
        append(explanation)
        if (currentValue != null || requiredValue != null) {
            append(" | current=")
            append(currentValue ?: "n/a")
            append(" | required=")
            append(requiredValue ?: "n/a")
        }
    }
}

data class MarketRegimeReading(
    val regime: IntelligentMarketRegime,
    val trendDirection: String?,
    val efficiencyRatio: Double,
    val displacementAtr: Double,
    val volatilityRatio: Double,
    val currentRangeAtr: Double,
    val m4Direction: String?,
    val m4Efficiency: Double,
    val explanation: String
)

data class StableRegimeSelection(
    val reading: MarketRegimeReading,
    val stable: Boolean,
    val stableReads: Int,
    val requiredReads: Int,
    val pendingRegime: IntelligentMarketRegime?
)

/**
 * Classification uses only completed visual M1 candles. M4 context is synthesized
 * from consecutive groups of four completed M1 candles; it is not broker OHLC data.
 */
object MarketRegimeEngine {
    const val MIN_CLOSED_CANDLES = 40
    private const val ATR_PERIOD = 14

    fun classify(input: List<VisualCandle>): MarketRegimeReading {
        if (input.size < MIN_CLOSED_CANDLES) {
            return insufficient("يلزم 40 شمعة M1 مغلقة؛ المتاح ${input.size}.")
        }
        val bars = input.takeLast(80)
        if (bars.any { !valid(it) } || bars.zipWithNext().any { it.first.x >= it.second.x }) {
            return insufficient("هندسة OHLC أو ترتيب الشموع غير صالح؛ تم رفض العينة.")
        }

        val trueRanges = bars.mapIndexed { index, candle ->
            if (index == 0) candle.high - candle.low
            else max(
                candle.high - candle.low,
                max(abs(candle.high - bars[index - 1].close), abs(candle.low - bars[index - 1].close))
            )
        }
        val atr14 = trueRanges.takeLast(ATR_PERIOD).average().coerceAtLeast(1e-8)
        val atr40 = trueRanges.takeLast(40).average().coerceAtLeast(1e-8)
        val volatilityRatio = atr14 / atr40

        val sample = bars.takeLast(13)
        val path = sample.zipWithNext().sumOf { abs(it.second.close - it.first.close) }
        val netMove = sample.last().close - sample.first().close
        val efficiency = if (path > 1e-8) (abs(netMove) / path).coerceIn(0.0, 1.0) else 0.0
        val displacementAtr = abs(netMove) / atr14
        val closes = bars.map { it.close }
        val ema20 = ema(closes, 20)
        val emaSlope = (ema20.last() - ema20[(ema20.lastIndex - 4).coerceAtLeast(0)]) / atr14
        val direction = when {
            netMove > 0.0 && emaSlope > 0.015 -> "UP"
            netMove < 0.0 && emaSlope < -0.015 -> "DOWN"
            else -> null
        }

        val last = bars.last()
        val previous = bars.takeLast(21).dropLast(1)
        val priorHigh = previous.maxOf { it.high }
        val priorLow = previous.minOf { it.low }
        val range = (last.high - last.low).coerceAtLeast(1e-8)
        val bodyRatio = abs(last.close - last.open) / range
        val closePosition = ((last.close - last.low) / range).coerceIn(0.0, 1.0)
        val upperWick = (last.high - max(last.open, last.close)) / range
        val lowerWick = (min(last.open, last.close) - last.low) / range
        val currentRangeAtr = range / atr14

        val falseBreakUp = last.high > priorHigh + atr14 * 0.04 &&
            last.close < priorHigh && upperWick >= 0.30
        val falseBreakDown = last.low < priorLow - atr14 * 0.04 &&
            last.close > priorLow && lowerWick >= 0.30
        val breakoutUp = last.close > priorHigh + atr14 * 0.04 &&
            bodyRatio >= 0.30 && closePosition >= 0.64
        val breakoutDown = last.close < priorLow - atr14 * 0.04 &&
            bodyRatio >= 0.30 && closePosition <= 0.36

        val m4 = aggregateM4(bars)
        val m4Sample = m4.takeLast(4)
        val m4Path = m4Sample.zipWithNext().sumOf { abs(it.second.close - it.first.close) }
        val m4Net = m4Sample.lastOrNull()?.close?.minus(m4Sample.firstOrNull()?.close ?: 0.0) ?: 0.0
        val m4Efficiency = if (m4Path > 1e-8) abs(m4Net) / m4Path else 0.0
        val m4Direction = when {
            m4.size < 3 || abs(m4Net) < atr14 * 0.10 -> null
            m4Net > 0.0 -> "UP"
            else -> "DOWN"
        }

        val regime = when {
            falseBreakUp || falseBreakDown -> IntelligentMarketRegime.REVERSAL
            breakoutUp || breakoutDown -> IntelligentMarketRegime.BREAKOUT
            currentRangeAtr >= 2.70 || volatilityRatio >= 2.10 ->
                IntelligentMarketRegime.HIGH_VOLATILITY
            direction == "UP" && efficiency >= 0.52 && displacementAtr >= 0.90 ->
                IntelligentMarketRegime.STRONG_UPTREND
            direction == "DOWN" && efficiency >= 0.52 && displacementAtr >= 0.90 ->
                IntelligentMarketRegime.STRONG_DOWNTREND
            direction != null && efficiency >= 0.40 && displacementAtr >= 0.65 ->
                IntelligentMarketRegime.WEAK_TREND
            efficiency <= 0.42 && displacementAtr <= 0.85 && volatilityRatio > 0.62 ->
                IntelligentMarketRegime.SIDEWAYS
            volatilityRatio <= 0.62 -> IntelligentMarketRegime.LOW_VOLATILITY
            else -> IntelligentMarketRegime.TRANSITION
        }

        val explanation = "ER=${fmt(efficiency)}, displacement=${fmt(displacementAtr)} ATR, " +
            "volatility ratio=${fmt(volatilityRatio)}, M4=${m4Direction ?: "neutral"}."
        return MarketRegimeReading(
            regime = regime,
            trendDirection = direction,
            efficiencyRatio = efficiency,
            displacementAtr = displacementAtr,
            volatilityRatio = volatilityRatio,
            currentRangeAtr = currentRangeAtr,
            m4Direction = m4Direction,
            m4Efficiency = m4Efficiency,
            explanation = explanation
        )
    }

    private data class AggregateCandle(val close: Double)

    private fun aggregateM4(bars: List<VisualCandle>): List<AggregateCandle> =
        bars.takeLast(40).chunked(4).filter { it.size == 4 }
            .map { AggregateCandle(it.last().close) }

    private fun valid(c: VisualCandle): Boolean =
        c.open.isFinite() && c.high.isFinite() && c.low.isFinite() && c.close.isFinite() &&
            c.high > c.low && c.high >= max(c.open, c.close) && c.low <= min(c.open, c.close)

    private fun ema(values: List<Double>, period: Int): List<Double> {
        val alpha = 2.0 / (period + 1.0)
        val out = ArrayList<Double>(values.size)
        var current = values.first()
        out.add(current)
        for (i in 1 until values.size) {
            current = values[i] * alpha + current * (1.0 - alpha)
            out.add(current)
        }
        return out
    }

    private fun insufficient(reason: String) = MarketRegimeReading(
        IntelligentMarketRegime.INSUFFICIENT_DATA, null, 0.0, 0.0, 0.0, 0.0,
        null, 0.0, reason
    )

    private fun fmt(value: Double) = String.format(java.util.Locale.US, "%.2f", value)
}

/** Two stable visual reads are required before a new regime is committed. */
class MarketRegimeHysteresis(private val requiredStableReads: Int = 2) {
    private data class RegimeKey(val regime: IntelligentMarketRegime, val direction: String?)
    private var active: MarketRegimeReading? = null
    private var candidateKey: RegimeKey? = null
    private var candidateReading: MarketRegimeReading? = null
    private var candidateReads = 0

    init {
        require(requiredStableReads >= 1)
    }

    @Synchronized
    fun observe(reading: MarketRegimeReading): StableRegimeSelection {
        if (reading.regime == IntelligentMarketRegime.INSUFFICIENT_DATA) {
            return StableRegimeSelection(
                active ?: reading, false, 0, requiredStableReads, candidateKey?.regime
            )
        }
        val key = RegimeKey(reading.regime, reading.trendDirection)
        val activeKey = active?.let { RegimeKey(it.regime, it.trendDirection) }
        if (key == activeKey) {
            active = reading
            candidateKey = null
            candidateReading = null
            candidateReads = 0
            return StableRegimeSelection(reading, true, requiredStableReads, requiredStableReads, null)
        }
        if (key == candidateKey) {
            candidateReads++
            candidateReading = reading
        } else {
            candidateKey = key
            candidateReading = reading
            candidateReads = 1
        }
        if (candidateReads >= requiredStableReads) {
            active = candidateReading
            candidateKey = null
            candidateReading = null
            candidateReads = 0
            return StableRegimeSelection(active!!, true, requiredStableReads, requiredStableReads, null)
        }
        return StableRegimeSelection(
            active ?: reading, false, candidateReads, requiredStableReads, reading.regime
        )
    }

    @Synchronized
    fun reset() {
        active = null
        candidateKey = null
        candidateReading = null
        candidateReads = 0
    }
}

data class SignalScoreBreakdown(
    val finalScore: Int,
    val ruleScore: Int,
    val trendAlignment: Int,
    val momentum: Int,
    val candleSequence: Int,
    val strategyFit: Int,
    val visionQuality: Int,
    val stability: Int,
    val conflictRisk: Int
)

object SignalScoringEngine {
    const val MIN_SIGNAL_SCORE = 65

    fun evaluate(
        decision: IndicatorDecision,
        reading: MarketRegimeReading,
        closed: List<VisualCandle>,
        diagnostics: FrameDiagnostics?,
        stableReads: Int,
        requiredReads: Int,
        strategy: CoreStrategy
    ): SignalScoreBreakdown {
        val direction = decision.signal
        val directionalTrend = if (reading.trendDirection == direction) 100 else if (reading.trendDirection == null) 55 else 25
        val m4Trend = if (reading.m4Direction == direction) 100 else if (reading.m4Direction == null) 55 else 25
        val trendAlignment = ((directionalTrend * 0.65) + (m4Trend * 0.35)).toInt()
        val momentum = ((reading.efficiencyRatio.coerceIn(0.0, 1.0) * 55.0) +
            (reading.displacementAtr / 1.5).coerceIn(0.0, 1.0) * 45.0).toInt()
        val lastThree = closed.takeLast(3)
        val totalBody = lastThree.sumOf { abs(it.close - it.open) }
        val alignedBody = when (direction) {
            "UP" -> lastThree.sumOf { (it.close - it.open).coerceAtLeast(0.0) }
            else -> lastThree.sumOf { (it.open - it.close).coerceAtLeast(0.0) }
        }
        val sequence = if (totalBody <= 1e-8) 50 else (alignedBody / totalBody * 100.0).toInt().coerceIn(0, 100)
        val strategyFit = if (isStrategySuitable(strategy, reading.regime)) 100 else 0
        val visionQuality = diagnostics?.let {
            val tracking = if (it.trackingContinuity > 0.0) it.trackingContinuity else 0.50
            ((it.detectionQuality.coerceIn(0.0, 1.0) * 0.40 +
                it.geometryQuality.coerceIn(0.0, 1.0) * 0.40 +
                tracking.coerceIn(0.0, 1.0) * 0.20) * 100.0).toInt()
        } ?: 75
        val stability = if (requiredReads <= 0) 0 else
            (stableReads.toDouble() / requiredReads * 100.0).toInt().coerceIn(0, 100)
        val conflictRisk = if (
            reading.trendDirection != null && reading.m4Direction != null &&
            reading.trendDirection != reading.m4Direction
        ) 100 else 0
        val final = (
            decision.strengthScore * 0.22 +
                trendAlignment * 0.14 +
                momentum * 0.12 +
                sequence * 0.12 +
                strategyFit * 0.15 +
                visionQuality * 0.12 +
                stability * 0.08 +
                (100 - conflictRisk) * 0.05
            ).toInt().coerceIn(0, 100)
        return SignalScoreBreakdown(
            final, decision.strengthScore, trendAlignment, momentum, sequence,
            strategyFit, visionQuality, stability, conflictRisk
        )
    }

    private fun isStrategySuitable(strategy: CoreStrategy, regime: IntelligentMarketRegime): Boolean =
        when (strategy) {
            CoreStrategy.ALLIGATOR, CoreStrategy.MOVING_AVERAGE ->
                regime in setOf(
                    IntelligentMarketRegime.STRONG_UPTREND,
                    IntelligentMarketRegime.STRONG_DOWNTREND,
                    IntelligentMarketRegime.WEAK_TREND
                )
            CoreStrategy.BOLLINGER ->
                regime in setOf(IntelligentMarketRegime.SIDEWAYS, IntelligentMarketRegime.LOW_VOLATILITY)
            CoreStrategy.PRICE_ACTION ->
                regime in setOf(IntelligentMarketRegime.BREAKOUT, IntelligentMarketRegime.REVERSAL)
        }
    }
}

data class CoreCoordinationResult(
    val decision: IndicatorDecision,
    val regime: IntelligentMarketRegime,
    val strategy: CoreStrategy?,
    val stable: Boolean,
    val score: SignalScoreBreakdown?,
    val waitDiagnostic: WaitDiagnostic?
)

/**
 * Coordinates exactly one of four independent core engines per stable regime.
 * Existing extension strategies remain in the source tree but are not pooled or
 * voted in this execution path.
 */
class IntelligentStrategyCoordinator(
    private val regimeHysteresis: MarketRegimeHysteresis = MarketRegimeHysteresis(2)
) {
    private var activeStrategy: CoreStrategy? = null
    private var activeStrategyRegime: IntelligentMarketRegime? = null
    private var strategyCandidate: CoreStrategy? = null
    private var strategyCandidateReads = 0
    private var strategyIntervalId = Long.MIN_VALUE

    @Synchronized
    fun evaluate(
        intervalId: Long,
        closedCandles: List<VisualCandle>,
        formingCandle: VisualCandle?,
        tuningForSetup: (String) -> BollingerMaAdaptiveLearner.Tuning,
        diagnosticBase: IndicatorDecision,
        diagnostics: FrameDiagnostics? = null
    ): CoreCoordinationResult {
        if (closedCandles.size < MarketRegimeEngine.MIN_CLOSED_CANDLES) {
            return waitResult(
                diagnosticBase, IntelligentMarketRegime.INSUFFICIENT_DATA, null,
                WaitDiagnostic(
                    WaitReasonCode.INSUFFICIENT_CANDLES,
                    "تاريخ الشموع المغلقة لا يكفي لتصنيف السوق.",
                    closedCandles.size.toString(),
                    MarketRegimeEngine.MIN_CLOSED_CANDLES.toString()
                )
            )
        }
        if (diagnostics != null && (
                diagnostics.visualFreezeFrames >= 7 ||
                    diagnostics.detectionQuality < 0.45 ||
                    diagnostics.geometryQuality < 0.45
            )
        ) {
            val stale = diagnostics.visualFreezeFrames >= 7
            return waitResult(
                diagnosticBase, IntelligentMarketRegime.TRANSITION, null,
                WaitDiagnostic(
                    if (stale) WaitReasonCode.STALE_SCREEN_DATA else WaitReasonCode.LOW_IMAGE_QUALITY,
                    if (stale) "توقف تغير الرسم؛ تم تعليق المحركات." else "ثقة اكتشاف الشموع أو هندسة OHLC منخفضة.",
                    if (stale) diagnostics.visualFreezeFrames.toString() else
                        "${fmt(diagnostics.detectionQuality)} / ${fmt(diagnostics.geometryQuality)}",
                    if (stale) "<7 frames" else ">=0.45 / >=0.45"
                )
            )
        }

        val rawReading = MarketRegimeEngine.classify(closedCandles)
        if (rawReading.regime == IntelligentMarketRegime.INSUFFICIENT_DATA) {
            return waitResult(
                diagnosticBase, rawReading.regime, null,
                WaitDiagnostic(WaitReasonCode.INVALID_CANDLE_DATA, rawReading.explanation)
            )
        }
        val regimeSelection = regimeHysteresis.observe(rawReading)
        if (!regimeSelection.stable) {
            return waitResult(
                diagnosticBase, regimeSelection.reading.regime, null,
                WaitDiagnostic(
                    WaitReasonCode.MARKET_TRANSITION,
                    "حالة السوق تغيرت؛ ننتظر قراءتين بصريتين متطابقتين قبل تبديل المحرك.",
                    regimeSelection.stableReads.toString(),
                    regimeSelection.requiredReads.toString()
                )
            )
        }

        val reading = regimeSelection.reading
        val regime = reading.regime
        if (regime in setOf(
                IntelligentMarketRegime.HIGH_VOLATILITY,
                IntelligentMarketRegime.TRANSITION,
                IntelligentMarketRegime.INSUFFICIENT_DATA
            )
        ) {
            return waitResult(
                diagnosticBase, regime, null,
                WaitDiagnostic(
                    if (regime == IntelligentMarketRegime.HIGH_VOLATILITY) WaitReasonCode.WEAK_MOMENTUM
                    else WaitReasonCode.MARKET_TRANSITION,
                    "هذه الحالة لا تملك محرك دخول مناسباً؛ لم يتم فرض اتجاه.",
                    reading.explanation,
                    "stable trend / range / breakout / reversal"
                )
            )
        }

        if (intervalId != strategyIntervalId) {
            strategyIntervalId = intervalId
            strategyCandidate = null
            strategyCandidateReads = 0
        }
        val proposed = if (activeStrategyRegime == regime && activeStrategy != null) {
            activeStrategy
        } else {
            selectStrategy(reading, closedCandles)
        }
        if (proposed == null) {
            return waitResult(
                diagnosticBase, regime, null,
                WaitDiagnostic(
                    WaitReasonCode.STRATEGY_NOT_APPLICABLE,
                    "لم تنطبق أي من الاستراتيجيات الأربع على خصائص السوق الحالية.",
                    regime.label,
                    "Bollinger / Moving Average / Alligator / Price Action"
                )
            )
        }
        if (activeStrategyRegime != regime || activeStrategy == null) {
            if (strategyCandidate == proposed) strategyCandidateReads++ else {
                strategyCandidate = proposed
                strategyCandidateReads = 1
            }
            if (strategyCandidateReads < 2) {
                return waitResult(
                    diagnosticBase, regime, proposed,
                    WaitDiagnostic(
                        WaitReasonCode.STRATEGY_NOT_APPLICABLE,
                        "تم اختيار المحرك المرشح؛ نثبت هويته بقراءتين متتاليتين.",
                        strategyCandidateReads.toString(),
                        "2"
                    )
                )
            }
            activeStrategy = proposed
            activeStrategyRegime = regime
            strategyCandidate = null
            strategyCandidateReads = 0
        }
        val selected = activeStrategy ?: proposed
        val tuningKey = when (selected) {
            CoreStrategy.BOLLINGER -> BollingerBandsOnlyStrategy.SETUP_KEY
            CoreStrategy.MOVING_AVERAGE -> MovingAverageOnlyStrategy.SETUP_KEY
            CoreStrategy.ALLIGATOR -> M1AlligatorStrategy.SETUP_KEY
            CoreStrategy.PRICE_ACTION -> "PA · Structure and Failed Breakout"
        }
        val evaluated = when (selected) {
            CoreStrategy.BOLLINGER -> BollingerBandsOnlyStrategy.evaluate(
                closedCandles.takeLast(80), formingCandle,
                tuningForSetup(tuningKey), diagnosticBase
            )
            CoreStrategy.MOVING_AVERAGE -> MovingAverageOnlyStrategy.evaluate(
                closedCandles.takeLast(80), formingCandle,
                tuningForSetup(tuningKey), diagnosticBase
            )
            CoreStrategy.ALLIGATOR -> M1AlligatorStrategy.evaluate(
                visibleClosedCandles = closedCandles.takeLast(80),
                diagnosticBase = diagnosticBase,
                formingCandle = formingCandle,
                minimumScore = tuningForSetup(tuningKey).minimumScore.coerceAtLeast(M1AlligatorStrategy.MIN_SCORE)
            )
            CoreStrategy.PRICE_ACTION -> CorePriceActionStrategy.evaluate(
                closedCandles.takeLast(80), formingCandle, diagnosticBase
            )
        }

        if (evaluated.signal != "UP" && evaluated.signal != "DOWN") {
            val code = if (evaluated.reason.contains("تعارض")) WaitReasonCode.CONFLICTING_DIRECTION
                else WaitReasonCode.STRATEGY_NOT_APPLICABLE
            val diagnostic = WaitDiagnostic(
                code, evaluated.reason,
                "regime=${regime.label}; strategy=${selected.label}",
                "one completed setup"
            )
            return CoreCoordinationResult(
                evaluated.copy(
                    marketRegime = regime.label,
                    strategyName = selected.label,
                    reason = diagnostic.render()
                ), regime, selected, true, null, diagnostic
            )
        }

        val score = SignalScoringEngine.evaluate(
            evaluated, reading, closedCandles, diagnostics,
            stableReads = 2, requiredReads = 2, strategy = selected
        )
        val scored = evaluated.copy(
            strengthScore = score.finalScore,
            marketRegime = regime.label,
            strategyName = selected.label,
            reason = evaluated.reason +
                " | Q=${score.finalScore}/100 (rule=${score.ruleScore}, trend=${score.trendAlignment}, " +
                "momentum=${score.momentum}, sequence=${score.candleSequence}, vision=${score.visionQuality}, " +
                "stability=${score.stability}, conflictRisk=${score.conflictRisk}, M4=${reading.m4Direction ?: "neutral"})."
        )
        if (score.finalScore < SignalScoringEngine.MIN_SIGNAL_SCORE) {
            val diagnostic = WaitDiagnostic(
                WaitReasonCode.SIGNAL_SCORE_TOO_LOW,
                "المرشح اجتاز محركه المستقل لكن مجموع أدلة الجودة دون حد النشر.",
                score.finalScore.toString(),
                SignalScoringEngine.MIN_SIGNAL_SCORE.toString()
            )
            return CoreCoordinationResult(
                scored.copy(signal = "SCAN", reason = diagnostic.render(), directionBias = "محايد — جودة غير كافية"),
                regime, selected, true, score, diagnostic
            )
        }
        return CoreCoordinationResult(scored, regime, selected, true, score, null)
    }

    private fun selectStrategy(reading: MarketRegimeReading, closed: List<VisualCandle>): CoreStrategy? =
        when (reading.regime) {
            IntelligentMarketRegime.STRONG_UPTREND,
            IntelligentMarketRegime.STRONG_DOWNTREND,
            IntelligentMarketRegime.WEAK_TREND -> {
                val alligator = M1AlligatorStrategy.evaluate(
                    visibleClosedCandles = closed.takeLast(80),
                    formingCandle = null
                )
                if (alligator.signal == "UP" || alligator.signal == "DOWN") {
                    CoreStrategy.ALLIGATOR
                } else CoreStrategy.MOVING_AVERAGE
            }
            IntelligentMarketRegime.SIDEWAYS,
            IntelligentMarketRegime.LOW_VOLATILITY -> CoreStrategy.BOLLINGER
            IntelligentMarketRegime.BREAKOUT,
            IntelligentMarketRegime.REVERSAL -> CoreStrategy.PRICE_ACTION
            IntelligentMarketRegime.HIGH_VOLATILITY,
            IntelligentMarketRegime.TRANSITION,
            IntelligentMarketRegime.INSUFFICIENT_DATA -> null
        }

    private fun waitResult(
        base: IndicatorDecision,
        regime: IntelligentMarketRegime,
        strategy: CoreStrategy?,
        diagnostic: WaitDiagnostic
    ) = CoreCoordinationResult(
        base.copy(
            signal = "SCAN",
            strengthScore = 0,
            strategyName = strategy?.label ?: "No active core strategy",
            marketRegime = regime.label,
            reason = diagnostic.render(),
            directionBias = "Neutral — no qualified signal"
        ),
        regime, strategy, false, null, diagnostic
    )

    @Synchronized
    fun reset() {
        regimeHysteresis.reset()
        activeStrategy = null
        activeStrategyRegime = null
        strategyCandidate = null
        strategyCandidateReads = 0
        strategyIntervalId = Long.MIN_VALUE
    }

    private fun fmt(value: Double) = String.format(java.util.Locale.US, "%.2f", value)
}

/** Standalone price-action engine for breakouts, failed breaks and range-edge rejection. */
object CorePriceActionStrategy {
    const val NAME = "Price Action · Structure / False Breakout"
    private const val MIN_SCORE = 60

    fun evaluate(
        closed: List<VisualCandle>,
        trigger: VisualCandle?,
        base: IndicatorDecision
    ): IndicatorDecision {
        if (closed.size < 24 || trigger == null) {
            return wait(base, closed.size, "تحتاج Price Action إلى 24 شمعة مغلقة ومرشح شمعة جارية.")
        }
        if (closed.any { !valid(it) } || !valid(trigger) || trigger.x <= closed.last().x) {
            return wait(base, closed.size, "بيانات OHLC أو ترتيب الشمعة الجارية غير صالح.")
        }
        val atr = trueRanges(closed).takeLast(14).average().coerceAtLeast(1e-8)
        val reference = closed.takeLast(20)
        val priorHigh = reference.dropLast(1).maxOf { it.high }
        val priorLow = reference.dropLast(1).minOf { it.low }
        val last = closed.last()
        val lastRange = (last.high - last.low).coerceAtLeast(1e-8)
        val lastUpperWick = (last.high - max(last.open, last.close)) / lastRange
        val lastLowerWick = (min(last.open, last.close) - last.low) / lastRange
        val triggerRange = (trigger.high - trigger.low).coerceAtLeast(1e-8)
        val body = abs(trigger.close - trigger.open) / triggerRange
        val closePosition = ((trigger.close - trigger.low) / triggerRange).coerceIn(0.0, 1.0)

        val failedUp = last.high > priorHigh + atr * 0.04 &&
            last.close < priorHigh && lastUpperWick >= 0.30 &&
            trigger.close < trigger.open && trigger.close < last.close
        val failedDown = last.low < priorLow - atr * 0.04 &&
            last.close > priorLow && lastLowerWick >= 0.30 &&
            trigger.close > trigger.open && trigger.close > last.close
        val breakoutUp = trigger.close > reference.maxOf { it.high } + atr * 0.03 &&
            trigger.close > trigger.open && body >= 0.24 && closePosition >= 0.62
        val breakoutDown = trigger.close < reference.minOf { it.low } - atr * 0.03 &&
            trigger.close < trigger.open && body >= 0.24 && closePosition <= 0.38
        val rejectionUp = last.low <= priorLow + atr * 0.30 &&
            lastLowerWick >= 0.36 && trigger.close > trigger.open &&
            closePosition >= 0.58 && trigger.close > last.close
        val rejectionDown = last.high >= priorHigh - atr * 0.30 &&
            lastUpperWick >= 0.36 && trigger.close < trigger.open &&
            closePosition <= 0.42 && trigger.close < last.close

        val up = failedDown || breakoutUp || rejectionUp
        val down = failedUp || breakoutDown || rejectionDown
        if (up && down) {
            return wait(base, closed.size, "تعارض بين بنية الاختراق والرفض؛ تم حجب الاتجاهين.")
        }
        if (!up && !down) {
            return wait(base, closed.size, "لا يوجد اختراق مغلق أو فشل اختراق أو رفض سعري مؤكد عند الحافة.")
        }

        val direction = if (up) "UP" else "DOWN"
        val alignedClose = if (up) closePosition else 1.0 - closePosition
        val pattern = when {
            failedDown -> "Failed downside breakout / bullish reclaim"
            failedUp -> "Failed upside breakout / bearish rejection"
            breakoutUp -> "Bullish range breakout"
            breakoutDown -> "Bearish range breakout"
            rejectionUp -> "Bullish support rejection"
            else -> "Bearish resistance rejection"
        }
        val score = (54.0 + body.coerceIn(0.0, 0.8) * 18.0 +
            alignedClose * 14.0 + (if (failedUp || failedDown) 10.0 else 0.0) +
            (if (breakoutUp || breakoutDown) 8.0 else 0.0)).toInt().coerceIn(0, 94)
        if (score < MIN_SCORE) return wait(base, closed.size, "نموذج Price Action=$score/100؛ الحد المطلوب=$MIN_SCORE/100.")
        return base.copy(
            signal = direction,
            rsi = null,
            emaTrend = "غير مستخدم — Price Action مستقل",
            macdTrend = "غير مستخدم",
            macdLine = null,
            macdSignal = null,
            macdHistogram = null,
            reason = "Price Action $direction: $pattern؛ quality=$score/100 وليس احتمال نجاح.",
            closedCandles = closed.size,
            directionBias = if (up) "صعود UP — Price Action" else "هبوط DOWN — Price Action",
            strengthScore = score,
            instantTrend = pattern,
            overallTrend = "Price Action",
            strategyName = NAME,
            priceActionFeature = if (up) 0.8 else -0.8,
            marketRegime = "Breakout / Reversal",
            strategyConsensus = "محرك Price Action مستقل؛ لم تدخل أصوات الاستراتيجيات الأخرى.",
            falseBreakout = if (failedUp) "Failed upside breakout" else if (failedDown) "Failed downside breakout" else null
        )
    }

    private fun wait(base: IndicatorDecision, count: Int, reason: String) = base.copy(
        signal = "SCAN",
        reason = "[WAIT:STRATEGY_NOT_APPLICABLE] $reason",
        closedCandles = count,
        directionBias = "Neutral — Price Action setup incomplete",
        strengthScore = 0,
        strategyName = NAME,
        marketRegime = "Breakout / Reversal",
        strategyConsensus = "Price Action only; no cross-strategy voting."
    )

    private fun valid(c: VisualCandle): Boolean =
        c.open.isFinite() && c.high.isFinite() && c.low.isFinite() && c.close.isFinite() &&
            c.high > c.low && c.high >= max(c.open, c.close) && c.low <= min(c.open, c.close)

    private fun trueRanges(bars: List<VisualCandle>): List<Double> =
        bars.mapIndexed { index, candle ->
            if (index == 0) candle.high - candle.low
            else max(
                candle.high - candle.low,
                max(abs(candle.high - bars[index - 1].close), abs(candle.low - bars[index - 1].close))
            )
        }
}

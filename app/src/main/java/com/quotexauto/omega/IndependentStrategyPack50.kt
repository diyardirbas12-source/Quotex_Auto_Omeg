package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class IndependentStrategyFamily {
    TREND, RANGE, BREAKOUT, REVERSAL, MOMENTUM
}

internal enum class IndependentRule {
    DONCHIAN_TREND, SUPERTREND_CONTINUATION, ICHIMOKU_CLOUD, ADX_DMI, MACD_ZERO_LINE,
    PARABOLIC_SAR, HULL_PULLBACK, KAMA_TREND, LINEAR_REGRESSION, KELTNER_PULLBACK,
    RSI2_REVERSION, STOCHASTIC_REENTRY, WILLIAMS_REENTRY, CCI_REENTRY, ZSCORE_REVERSION,
    ATR_ENVELOPE, PIVOT_REJECTION, DONCHIAN_MIDLINE, BB_PERCENT_B, RANGE_WICK_REJECTION,
    NR7_EXPANSION, BB_SQUEEZE_RELEASE, KELTNER_SQUEEZE, INSIDE_BAR_BREAKOUT, TRIANGLE_BREAKOUT,
    COMPRESSION_BREAKOUT, DONCHIAN_BREAKOUT, ATR_EXPANSION, SWING_BREAKOUT, RANGE_RETEST,
    RSI_DIVERGENCE, MACD_DIVERGENCE, STOCH_DIVERGENCE, CCI_DIVERGENCE, FAILED_BREAKOUT,
    LIQUIDITY_SWEEP, ENGULFING_REVERSAL, MORNING_EVENING_STAR, TWEEZER_REVERSAL, PINBAR_REVERSAL,
    ROC_ZERO_CROSS, MACD_HIST_ACCELERATION, THREE_CANDLE_MOMENTUM, HEIKIN_ASHI_FLIP,
    MARUBOZU_CONTINUATION, THREE_SOLDIERS_CROWS, MOMENTUM_PULLBACK, RSI_MOMENTUM_BREAK,
    FRACTAL_BREAKOUT, BODY_EXPANSION_SEQUENCE,
    AROON_CROSS, VORTEX_TREND, DEMA_TREND, TEMA_TREND, CHANDELIER_CONTINUATION,
    ELDER_RAY_POWER, VHF_TREND, MA_RIBBON_EXPANSION, DPO_TREND, EMA_8_21_55_ALIGNMENT,
    DEMARKER_REENTRY, CONNORS_RSI_EXTREME, STOCH_RSI_REENTRY, DOUBLE_BB_REENTRY,
    MEDIAN_ZSCORE_REENTRY, CMO_EXTREME_REENTRY, FISHER_REVERSAL, RSI_FAILURE_SWING,
    REGRESSION_RESIDUAL_REVERSION, EFFICIENCY_FADE,
    NR4_BREAKOUT, ROLLING_OPENING_RANGE_BREAK, THREE_BAR_COMPRESSION_BREAK,
    ATR_IMPULSE_BREAK, TTM_SQUEEZE_RELEASE, CLASSIC_PIVOT_BREAK, VHF_DONCHIAN_BREAK,
    DONCHIAN_10_BREAK, CONFIRMED_FRACTAL_5_BREAK, OUTSIDE_BAR_EXPANSION,
    HARAMI_TURN, PIERCING_DARK_CLOUD, INVERTED_HAMMER_HANGING_MAN,
    DRAGONFLY_GRAVESTONE, KICKER_REVERSAL, KEY_REVERSAL, TWO_B_REVERSAL,
    RAILROAD_TRACKS, THREE_LINE_STRIKE, EXHAUSTION_DECELERATION,
    CMO_ZERO_CROSS, TSI_SIGNAL_CROSS, ULTIMATE_OSC_MOMENTUM, RVI_SIGNAL_CROSS,
    PPO_SIGNAL_CROSS, DPO_MOMENTUM, ELDER_IMPULSE, FISHER_ZERO_CROSS,
    ROC_ACCELERATION, CHOPPY_CHANNEL_BREAK
}

/**
 * A registry entry is one standalone strategy. The market router selects at most
 * one entry; no signals are voted, blended, or averaged across entries.
 */
data class StandaloneM1Strategy internal constructor(
    val id: String,
    val name: String,
    val family: IndependentStrategyFamily,
    internal val rule: IndependentRule,
    val requiredCandles: Int
) {
    fun evaluate(
        closed: List<VisualCandle>,
        forming: VisualCandle?,
        diagnosticBase: IndicatorDecision,
        minimumScore: Int = 56
    ): IndicatorDecision = IndependentStrategyMath.evaluate(
        this, closed, forming, diagnosticBase, minimumScore.coerceIn(0, 100)
    )

    /** Closed-history-only setup estimate. Used by anti-lookahead OHLC tests, not live entry. */
    internal fun evaluateClosedSetup(
        closed: List<VisualCandle>,
        diagnosticBase: IndicatorDecision
    ): IndicatorDecision = IndependentStrategyMath.evaluateClosedSetup(this, closed, diagnosticBase)
}

object IndependentStrategyPack50 {
    val engines: List<StandaloneM1Strategy> = listOf(
        engine("T01", "Donchian Trend Continuation", IndependentStrategyFamily.TREND, IndependentRule.DONCHIAN_TREND, 35),
        engine("T02", "Supertrend ATR Continuation", IndependentStrategyFamily.TREND, IndependentRule.SUPERTREND_CONTINUATION, 35),
        engine("T03", "Ichimoku Kumo Continuation", IndependentStrategyFamily.TREND, IndependentRule.ICHIMOKU_CLOUD, 55),
        engine("T04", "ADX / DMI Directional Trend", IndependentStrategyFamily.TREND, IndependentRule.ADX_DMI, 35),
        engine("T05", "MACD Zero-Line Continuation", IndependentStrategyFamily.TREND, IndependentRule.MACD_ZERO_LINE, 35),
        engine("T06", "Parabolic SAR Continuation", IndependentStrategyFamily.TREND, IndependentRule.PARABOLIC_SAR, 35),
        engine("T07", "Hull Moving Average Pullback", IndependentStrategyFamily.TREND, IndependentRule.HULL_PULLBACK, 35),
        engine("T08", "Kaufman Adaptive MA Trend", IndependentStrategyFamily.TREND, IndependentRule.KAMA_TREND, 35),
        engine("T09", "Linear Regression Slope Trend", IndependentStrategyFamily.TREND, IndependentRule.LINEAR_REGRESSION, 35),
        engine("T10", "Keltner Channel Pullback", IndependentStrategyFamily.TREND, IndependentRule.KELTNER_PULLBACK, 35),

        engine("R01", "RSI(2) Extreme Reversion", IndependentStrategyFamily.RANGE, IndependentRule.RSI2_REVERSION, 35),
        engine("R02", "Stochastic K/D Re-entry", IndependentStrategyFamily.RANGE, IndependentRule.STOCHASTIC_REENTRY, 35),
        engine("R03", "Williams %R Re-entry", IndependentStrategyFamily.RANGE, IndependentRule.WILLIAMS_REENTRY, 35),
        engine("R04", "CCI ±100 Re-entry", IndependentStrategyFamily.RANGE, IndependentRule.CCI_REENTRY, 35),
        engine("R05", "Z-Score Mean Reversion", IndependentStrategyFamily.RANGE, IndependentRule.ZSCORE_REVERSION, 35),
        engine("R06", "ATR Envelope Rejection", IndependentStrategyFamily.RANGE, IndependentRule.ATR_ENVELOPE, 35),
        engine("R07", "Classic Pivot Rejection", IndependentStrategyFamily.RANGE, IndependentRule.PIVOT_REJECTION, 35),
        engine("R08", "Donchian Midline Reversion", IndependentStrategyFamily.RANGE, IndependentRule.DONCHIAN_MIDLINE, 35),
        engine("R09", "Bollinger %B Re-entry", IndependentStrategyFamily.RANGE, IndependentRule.BB_PERCENT_B, 35),
        engine("R10", "Range-Edge Wick Rejection", IndependentStrategyFamily.RANGE, IndependentRule.RANGE_WICK_REJECTION, 35),

        engine("B01", "NR7 Range Expansion", IndependentStrategyFamily.BREAKOUT, IndependentRule.NR7_EXPANSION, 35),
        engine("B02", "Bollinger Squeeze Release", IndependentStrategyFamily.BREAKOUT, IndependentRule.BB_SQUEEZE_RELEASE, 35),
        engine("B03", "Keltner Squeeze Release", IndependentStrategyFamily.BREAKOUT, IndependentRule.KELTNER_SQUEEZE, 35),
        engine("B04", "Inside-Bar Breakout", IndependentStrategyFamily.BREAKOUT, IndependentRule.INSIDE_BAR_BREAKOUT, 35),
        engine("B05", "Micro-Triangle Breakout", IndependentStrategyFamily.BREAKOUT, IndependentRule.TRIANGLE_BREAKOUT, 35),
        engine("B06", "Six-Bar Compression Breakout", IndependentStrategyFamily.BREAKOUT, IndependentRule.COMPRESSION_BREAKOUT, 35),
        engine("B07", "Donchian 20-Bar Breakout", IndependentStrategyFamily.BREAKOUT, IndependentRule.DONCHIAN_BREAKOUT, 35),
        engine("B08", "ATR Expansion Breakout", IndependentStrategyFamily.BREAKOUT, IndependentRule.ATR_EXPANSION, 35),
        engine("B09", "Swing High / Low Breakout", IndependentStrategyFamily.BREAKOUT, IndependentRule.SWING_BREAKOUT, 35),
        engine("B10", "Breakout Retest Continuation", IndependentStrategyFamily.BREAKOUT, IndependentRule.RANGE_RETEST, 35),

        engine("V01", "RSI Price Divergence", IndependentStrategyFamily.REVERSAL, IndependentRule.RSI_DIVERGENCE, 35),
        engine("V02", "MACD Histogram Divergence", IndependentStrategyFamily.REVERSAL, IndependentRule.MACD_DIVERGENCE, 35),
        engine("V03", "Stochastic Divergence", IndependentStrategyFamily.REVERSAL, IndependentRule.STOCH_DIVERGENCE, 35),
        engine("V04", "CCI Price Divergence", IndependentStrategyFamily.REVERSAL, IndependentRule.CCI_DIVERGENCE, 35),
        engine("V05", "Failed Breakout Trap", IndependentStrategyFamily.REVERSAL, IndependentRule.FAILED_BREAKOUT, 35),
        engine("V06", "Liquidity-Sweep Reversal", IndependentStrategyFamily.REVERSAL, IndependentRule.LIQUIDITY_SWEEP, 35),
        engine("V07", "Engulfing Reversal", IndependentStrategyFamily.REVERSAL, IndependentRule.ENGULFING_REVERSAL, 35),
        engine("V08", "Morning / Evening Star", IndependentStrategyFamily.REVERSAL, IndependentRule.MORNING_EVENING_STAR, 35),
        engine("V09", "Tweezer Top / Bottom", IndependentStrategyFamily.REVERSAL, IndependentRule.TWEEZER_REVERSAL, 35),
        engine("V10", "Swing-Edge Pin Bar", IndependentStrategyFamily.REVERSAL, IndependentRule.PINBAR_REVERSAL, 35),

        engine("M01", "ROC Zero-Cross Momentum", IndependentStrategyFamily.MOMENTUM, IndependentRule.ROC_ZERO_CROSS, 35),
        engine("M02", "MACD Histogram Acceleration", IndependentStrategyFamily.MOMENTUM, IndependentRule.MACD_HIST_ACCELERATION, 35),
        engine("M03", "Three-Candle Momentum Sequence", IndependentStrategyFamily.MOMENTUM, IndependentRule.THREE_CANDLE_MOMENTUM, 35),
        engine("M04", "Heikin-Ashi Trend Flip", IndependentStrategyFamily.MOMENTUM, IndependentRule.HEIKIN_ASHI_FLIP, 35),
        engine("M05", "Marubozu Continuation", IndependentStrategyFamily.MOMENTUM, IndependentRule.MARUBOZU_CONTINUATION, 35),
        engine("M06", "Three Soldiers / Three Crows", IndependentStrategyFamily.MOMENTUM, IndependentRule.THREE_SOLDIERS_CROWS, 35),
        engine("M07", "Momentum Pullback Resume", IndependentStrategyFamily.MOMENTUM, IndependentRule.MOMENTUM_PULLBACK, 35),
        engine("M08", "RSI Momentum Range Break", IndependentStrategyFamily.MOMENTUM, IndependentRule.RSI_MOMENTUM_BREAK, 35),
        engine("M09", "Confirmed Fractal Breakout", IndependentStrategyFamily.MOMENTUM, IndependentRule.FRACTAL_BREAKOUT, 35),
        engine("M10", "Candle-Body Expansion Sequence", IndependentStrategyFamily.MOMENTUM, IndependentRule.BODY_EXPANSION_SEQUENCE, 35)
    )

    init {
        require(engines.size == 50)
        require(engines.map { it.id }.distinct().size == 50)
        require(engines.map { it.name }.distinct().size == 50)
    }

    private fun engine(
        id: String,
        name: String,
        family: IndependentStrategyFamily,
        rule: IndependentRule,
        requiredCandles: Int
    ) = StandaloneM1Strategy(id, name, family, rule, requiredCandles)

    fun count(): Int = engines.size

    fun isKnownStrategy(name: String): Boolean = engines.any { it.name == name }

    fun names(): List<String> = engines.map { it.name }

    fun engineByName(name: String): StandaloneM1Strategy? = engines.firstOrNull { it.name == name }

    fun select(
        family: IndependentStrategyFamily,
        bars: List<VisualCandle>,
        forming: VisualCandle?
    ): StandaloneM1Strategy? {
        // Select from completed-candle setups only. The forming candle is checked
        // by the selected engine's evaluate() call; it must not make the strategy
        // disappear from the panel before its live confirmation has formed.
        // Exactly one engine is still returned and evaluated; no votes are combined.
        return engines.firstOrNull { engine ->
            engine.family == family &&
                bars.size >= engine.requiredCandles &&
                IndependentStrategyMath.hasSetup(engine, bars, null)
        }
    }

    fun familyFor(regime: IndependentMarketRegime): IndependentStrategyFamily? = when (regime) {
        IndependentMarketRegime.TREND -> IndependentStrategyFamily.TREND
        IndependentMarketRegime.RANGE -> IndependentStrategyFamily.RANGE
        IndependentMarketRegime.BREAKOUT -> IndependentStrategyFamily.BREAKOUT
        IndependentMarketRegime.REVERSAL -> IndependentStrategyFamily.REVERSAL
        IndependentMarketRegime.MOMENTUM -> IndependentStrategyFamily.MOMENTUM
        else -> null
    }

    fun detectSpecialRegime(bars: List<VisualCandle>, atr: Double): IndependentMarketRegime? {
        if (bars.size < 20 || atr <= 1e-8) return null
        val last = bars.last()
        val previous = bars.dropLast(1).takeLast(12)
        val range = (last.high - last.low).coerceAtLeast(1e-8)
        val body = abs(last.close - last.open) / range
        val upperWick = (last.high - max(last.open, last.close)) / range
        val lowerWick = (min(last.open, last.close) - last.low) / range
        val priorHigh = previous.maxOf { it.high }
        val priorLow = previous.minOf { it.low }

        val sweepHigh = last.high > priorHigh && last.close < priorHigh &&
            upperWick >= 0.30 && last.closePosition() <= 0.58
        val sweepLow = last.low < priorLow && last.close > priorLow &&
            lowerWick >= 0.30 && last.closePosition() >= 0.42
        if (sweepHigh || sweepLow) return IndependentMarketRegime.REVERSAL

        val compression = bars.dropLast(1).takeLast(7)
            .map { it.high - it.low }.average() < atr * 0.92
        val breakoutUp = last.close > priorHigh && body >= 0.38 && last.closePosition() >= 0.60
        val breakoutDown = last.close < priorLow && body >= 0.38 && last.closePosition() <= 0.40
        if (compression && (breakoutUp || breakoutDown)) return IndependentMarketRegime.BREAKOUT

        val run = bars.takeLast(4)
        val sameUp = run.all { it.close > it.open }
        val sameDown = run.all { it.close < it.open }
        val strongBodies = run.map { it.bodyRatio() }.average() >= 0.45
        if ((sameUp || sameDown) && strongBodies) return IndependentMarketRegime.MOMENTUM
        return null
    }
}


/**
 * Unified catalogue: the original 50 engines plus 50 additional, separately
 * evaluated rule engines. Selection returns one engine only; it never votes or
 * blends directions from different engines.
 */
object IndependentStrategyPack100 {
    private fun engine(
        id: String,
        name: String,
        family: IndependentStrategyFamily,
        rule: IndependentRule,
        requiredCandles: Int = 40
    ) = StandaloneM1Strategy(id, name, family, rule, requiredCandles)

    private val additionalEngines = listOf(
        engine("T11", "Aroon Trend Cross", IndependentStrategyFamily.TREND, IndependentRule.AROON_CROSS, 35),
        engine("T12", "Vortex Directional Trend", IndependentStrategyFamily.TREND, IndependentRule.VORTEX_TREND, 35),
        engine("T13", "DEMA Slope Continuation", IndependentStrategyFamily.TREND, IndependentRule.DEMA_TREND, 35),
        engine("T14", "TEMA Trend Acceleration", IndependentStrategyFamily.TREND, IndependentRule.TEMA_TREND, 40),
        engine("T15", "Chandelier Exit Continuation", IndependentStrategyFamily.TREND, IndependentRule.CHANDELIER_CONTINUATION, 35),
        engine("T16", "Elder Ray Power Trend", IndependentStrategyFamily.TREND, IndependentRule.ELDER_RAY_POWER, 35),
        engine("T17", "Vertical Horizontal Filter Trend", IndependentStrategyFamily.TREND, IndependentRule.VHF_TREND, 35),
        engine("T18", "EMA Ribbon Fan Expansion", IndependentStrategyFamily.TREND, IndependentRule.MA_RIBBON_EXPANSION, 40),
        engine("T19", "Detrended Price Oscillator Trend", IndependentStrategyFamily.TREND, IndependentRule.DPO_TREND, 40),
        engine("T20", "EMA 8/21/55 Alignment", IndependentStrategyFamily.TREND, IndependentRule.EMA_8_21_55_ALIGNMENT, 60),

        engine("R11", "DeMarker Re-entry", IndependentStrategyFamily.RANGE, IndependentRule.DEMARKER_REENTRY, 35),
        engine("R12", "Connors RSI Extreme Reversal", IndependentStrategyFamily.RANGE, IndependentRule.CONNORS_RSI_EXTREME, 35),
        engine("R13", "Stochastic RSI Re-entry", IndependentStrategyFamily.RANGE, IndependentRule.STOCH_RSI_REENTRY, 35),
        engine("R14", "Double Bollinger Re-entry", IndependentStrategyFamily.RANGE, IndependentRule.DOUBLE_BB_REENTRY, 35),
        engine("R15", "Median Price Z-Score Reversion", IndependentStrategyFamily.RANGE, IndependentRule.MEDIAN_ZSCORE_REENTRY, 35),
        engine("R16", "Chande Momentum Extreme Reversal", IndependentStrategyFamily.RANGE, IndependentRule.CMO_EXTREME_REENTRY, 35),
        engine("R17", "Fisher Transform Reversal", IndependentStrategyFamily.RANGE, IndependentRule.FISHER_REVERSAL, 35),
        engine("R18", "RSI Failure Swing", IndependentStrategyFamily.RANGE, IndependentRule.RSI_FAILURE_SWING, 40),
        engine("R19", "Regression Residual Reversion", IndependentStrategyFamily.RANGE, IndependentRule.REGRESSION_RESIDUAL_REVERSION, 35),
        engine("R20", "Low-Efficiency Range Fade", IndependentStrategyFamily.RANGE, IndependentRule.EFFICIENCY_FADE, 35),

        engine("B11", "NR4 Volatility Expansion", IndependentStrategyFamily.BREAKOUT, IndependentRule.NR4_BREAKOUT, 35),
        engine("B12", "Rolling Opening-Range Breakout", IndependentStrategyFamily.BREAKOUT, IndependentRule.ROLLING_OPENING_RANGE_BREAK, 40),
        engine("B13", "Three-Bar Compression Breakout", IndependentStrategyFamily.BREAKOUT, IndependentRule.THREE_BAR_COMPRESSION_BREAK, 35),
        engine("B14", "ATR-Normalized Impulse Breakout", IndependentStrategyFamily.BREAKOUT, IndependentRule.ATR_IMPULSE_BREAK, 35),
        engine("B15", "TTM Squeeze Release", IndependentStrategyFamily.BREAKOUT, IndependentRule.TTM_SQUEEZE_RELEASE, 40),
        engine("B16", "Classic Pivot Resistance/Support Break", IndependentStrategyFamily.BREAKOUT, IndependentRule.CLASSIC_PIVOT_BREAK, 35),
        engine("B17", "VHF Filtered Channel Breakout", IndependentStrategyFamily.BREAKOUT, IndependentRule.VHF_DONCHIAN_BREAK, 40),
        engine("B18", "Donchian 10-Bar Breakout", IndependentStrategyFamily.BREAKOUT, IndependentRule.DONCHIAN_10_BREAK, 35),
        engine("B19", "Confirmed Five-Bar Fractal Breakout", IndependentStrategyFamily.BREAKOUT, IndependentRule.CONFIRMED_FRACTAL_5_BREAK, 40),
        engine("B20", "Outside-Bar Range Expansion", IndependentStrategyFamily.BREAKOUT, IndependentRule.OUTSIDE_BAR_EXPANSION, 35),

        engine("V11", "Harami Reversal", IndependentStrategyFamily.REVERSAL, IndependentRule.HARAMI_TURN, 35),
        engine("V12", "Piercing Line / Dark Cloud Cover", IndependentStrategyFamily.REVERSAL, IndependentRule.PIERCING_DARK_CLOUD, 35),
        engine("V13", "Inverted Hammer / Hanging Man", IndependentStrategyFamily.REVERSAL, IndependentRule.INVERTED_HAMMER_HANGING_MAN, 35),
        engine("V14", "Dragonfly / Gravestone Doji", IndependentStrategyFamily.REVERSAL, IndependentRule.DRAGONFLY_GRAVESTONE, 35),
        engine("V15", "Kicker Reversal", IndependentStrategyFamily.REVERSAL, IndependentRule.KICKER_REVERSAL, 35),
        engine("V16", "Key Reversal Bar", IndependentStrategyFamily.REVERSAL, IndependentRule.KEY_REVERSAL, 35),
        engine("V17", "2B Failed-Swing Reversal", IndependentStrategyFamily.REVERSAL, IndependentRule.TWO_B_REVERSAL, 35),
        engine("V18", "Railroad Tracks Reversal", IndependentStrategyFamily.REVERSAL, IndependentRule.RAILROAD_TRACKS, 35),
        engine("V19", "Three-Line Strike Reversal", IndependentStrategyFamily.REVERSAL, IndependentRule.THREE_LINE_STRIKE, 35),
        engine("V20", "Candle Exhaustion Deceleration", IndependentStrategyFamily.REVERSAL, IndependentRule.EXHAUSTION_DECELERATION, 35),

        engine("M11", "Chande Momentum Zero-Cross", IndependentStrategyFamily.MOMENTUM, IndependentRule.CMO_ZERO_CROSS, 35),
        engine("M12", "True Strength Index Signal Cross", IndependentStrategyFamily.MOMENTUM, IndependentRule.TSI_SIGNAL_CROSS, 40),
        engine("M13", "Ultimate Oscillator Momentum", IndependentStrategyFamily.MOMENTUM, IndependentRule.ULTIMATE_OSC_MOMENTUM, 40),
        engine("M14", "Relative Vigor Index Cross", IndependentStrategyFamily.MOMENTUM, IndependentRule.RVI_SIGNAL_CROSS, 35),
        engine("M15", "Percentage Price Oscillator Cross", IndependentStrategyFamily.MOMENTUM, IndependentRule.PPO_SIGNAL_CROSS, 35),
        engine("M16", "DPO Momentum Zero-Cross", IndependentStrategyFamily.MOMENTUM, IndependentRule.DPO_MOMENTUM, 40),
        engine("M17", "Elder Impulse System", IndependentStrategyFamily.MOMENTUM, IndependentRule.ELDER_IMPULSE, 35),
        engine("M18", "Fisher Transform Momentum Cross", IndependentStrategyFamily.MOMENTUM, IndependentRule.FISHER_ZERO_CROSS, 35),
        engine("M19", "ROC Acceleration", IndependentStrategyFamily.MOMENTUM, IndependentRule.ROC_ACCELERATION, 35),
        engine("M20", "Choppiness-Filtered Channel Breakout", IndependentStrategyFamily.MOMENTUM, IndependentRule.CHOPPY_CHANNEL_BREAK, 40)
    )

    val engines: List<StandaloneM1Strategy> = IndependentStrategyPack50.engines + additionalEngines

    init {
        require(engines.size == 100)
        require(engines.map { it.id }.distinct().size == 100)
        require(engines.map { it.name }.distinct().size == 100)
        IndependentStrategyFamily.values().forEach { family ->
            require(engines.count { it.family == family } == 20)
        }
    }

    fun count(): Int = engines.size
    fun names(): List<String> = engines.map { it.name }
    fun engineByName(name: String): StandaloneM1Strategy? = engines.firstOrNull { it.name == name }
    fun familyFor(regime: IndependentMarketRegime): IndependentStrategyFamily? =
        IndependentStrategyPack50.familyFor(regime)
    fun detectSpecialRegime(bars: List<VisualCandle>, atr: Double): IndependentMarketRegime? =
        IndependentStrategyPack50.detectSpecialRegime(bars, atr)

    fun qualifiedCandidates(
        family: IndependentStrategyFamily,
        bars: List<VisualCandle>,
        honorEnablement: Boolean = true
    ): List<StandaloneM1Strategy> = engines.filter { strategy ->
        (!honorEnablement || StrategyEnablementStore.isEnabled(strategy.id)) &&
            strategy.family == family &&
            bars.size >= strategy.requiredCandles &&
            IndependentStrategyMath.hasSetup(strategy, bars, null)
    }

    fun select(
        family: IndependentStrategyFamily,
        bars: List<VisualCandle>,
        forming: VisualCandle?,
        marketRegime: String? = null,
        honorEnablement: Boolean = true
    ): StandaloneM1Strategy? {
        val qualified = qualifiedCandidates(family, bars, honorEnablement)
        return StrategyPerformanceRanking.select(qualified, marketRegime, bars)
    }
}


private data class IndependentCandidate(
    val direction: String,
    val score: Int,
    val reason: String,
    val support: Double? = null,
    val resistance: Double? = null
)

private object IndependentStrategyMath {
    fun hasSetup(engine: StandaloneM1Strategy, bars: List<VisualCandle>, forming: VisualCandle?): Boolean {
        val setup = candidate(engine.rule, bars, forming) ?: return false
        if (forming == null) return true
        if (!IndependentMarketRegimeClassifier.valid(forming) || forming.x <= bars.last().x) return false

        val up = setup.direction == "UP"
        val body = forming.bodyRatio()
        val closePosition = forming.closePosition()
        val directionalClose = if (up) closePosition else 1.0 - closePosition
        val confirmsDirection = if (up) {
            forming.close > forming.open &&
                directionalClose >= 0.50
        } else {
            forming.close < forming.open &&
                directionalClose >= 0.50
        }
        val averageRange = atr(bars, 14).coerceAtLeast(1e-8)
        val rangeRatio = (forming.high - forming.low) / averageRange
        return confirmsDirection && body >= 0.10 && rangeRatio in 0.10..3.20
    }

    fun evaluateClosedSetup(
        engine: StandaloneM1Strategy,
        bars: List<VisualCandle>,
        base: IndicatorDecision
    ): IndicatorDecision {
        if (bars.size < engine.requiredCandles ||
            bars.any { !IndependentMarketRegimeClassifier.valid(it) } ||
            bars.zipWithNext().any { it.first.x >= it.second.x }
        ) return wait(engine, bars.size, base, "تاريخ مغلق غير كافٍ أو غير صالح لاختبار هذه القاعدة.")
        val candidate = candidate(engine.rule, bars, null)
            ?: return wait(engine, bars.size, base, "لم يظهر إعداد مغلق للقاعدة المستقلة.")
        val label = when (engine.family) {
            IndependentStrategyFamily.TREND -> "TREND"
            IndependentStrategyFamily.RANGE -> "RANGE"
            IndependentStrategyFamily.BREAKOUT -> "BREAKOUT"
            IndependentStrategyFamily.REVERSAL -> "REVERSAL"
            IndependentStrategyFamily.MOMENTUM -> "MOMENTUM"
        }
        return base.copy(
            signal = candidate.direction,
            reason = candidate.reason + " | إعداد مغلق فقط؛ لا توجد شمعة الهدف في مدخل التوقع.",
            closedCandles = bars.size,
            strengthScore = candidate.score,
            strategyName = engine.name,
            marketRegime = label,
            strategyConsensus = "اختبار الإعداد التاريخي لهذه الاستراتيجية وحدها؛ لا تصويت ولا دمج."
        )
    }

    fun evaluate(
        engine: StandaloneM1Strategy,
        bars: List<VisualCandle>,
        forming: VisualCandle?,
        base: IndicatorDecision,
        minimumScore: Int = 56
    ): IndicatorDecision {
        val candidate = candidate(engine.rule, bars, forming)
            ?: return wait(engine, bars.size, base, "شروط الإعداد الخاص بهذه الاستراتيجية المستقلة غير مكتملة.")
        if (forming == null) {
            return wait(engine, bars.size, base, "تم اختيار الاستراتيجية؛ بانتظار شمعة M1 الجارية لتأكيد الدخول.")
        }
        if (!IndependentMarketRegimeClassifier.valid(forming) || forming.x <= bars.last().x) {
            return wait(engine, bars.size, base, "الشمعة الجارية غير صالحة أو غير متزامنة مع آخر شمعة مغلقة.")
        }
        val up = candidate.direction == "UP"
        val body = forming.bodyRatio()
        val closePos = forming.closePosition()
        val directionalClose = if (up) closePos else 1.0 - closePos
        val confirming = if (up) {
            forming.close > forming.open && directionalClose >= 0.50
        } else {
            forming.close < forming.open && directionalClose >= 0.50
        }
        val atr = atr(bars, 14)
        val triggerRange = (forming.high - forming.low) / atr.coerceAtLeast(1e-8)
        if (!confirming || body < 0.10 || triggerRange !in 0.10..3.20) {
            return wait(engine, bars.size, base, "إعداد " + engine.name + " موجود، لكن شمعة التأكيد أو حدود ATR لا تسمح بإشارة.")
        }
        val score = (candidate.score + body.coerceIn(0.0, 0.9) * 8.0 +
            (directionalClose - 0.5).coerceIn(0.0, 0.5) * 10.0).toInt().coerceIn(0, 96)
        val localMinimumScore = minimumScore.coerceIn(0, 100)
        if (score < localMinimumScore) {
            return wait(
                engine, bars.size, base,
                "جودة إعداد " + engine.name + " = " + score + "/100، دون الحد المحلي " + localMinimumScore + "/100."
            )
        }
        val regimeLabel = when (engine.family) {
            IndependentStrategyFamily.TREND -> "اتجاه"
            IndependentStrategyFamily.RANGE -> "سوق عرضي"
            IndependentStrategyFamily.BREAKOUT -> "اختراق / توسع نطاق"
            IndependentStrategyFamily.REVERSAL -> "انعكاس / فشل اختراق"
            IndependentStrategyFamily.MOMENTUM -> "زخم سعري"
        }
        return base.copy(
            signal = candidate.direction,
            rsi = null,
            emaTrend = "غير مستخدم كمصوّت",
            macdTrend = "غير مستخدم كمصوّت",
            macdLine = null,
            macdSignal = null,
            macdHistogram = null,
            reason = candidate.reason + " | تأكيد الشمعة الجارية متحقق. الجودة الفنية " + score + "/100 وليست احتمال نجاح.",
            closedCandles = bars.size,
            directionBias = if (up) "صعود UP — " + regimeLabel else "هبوط DOWN — " + regimeLabel,
            strengthScore = score,
            instantTrend = engine.name,
            overallTrend = regimeLabel,
            strategyName = engine.name,
            trendFeature = if (up) 0.55 else -0.55,
            momentumFeature = if (up) 0.35 else -0.35,
            priceActionFeature = if (up) 0.65 else -0.65,
            secondaryFeature = 0.0,
            marketRegime = regimeLabel,
            supportLevel = candidate.support,
            resistanceLevel = candidate.resistance,
            strategyConsensus = "محرك مستقل واحد فقط: " + engine.name + " (" + engine.id + "). لم تُشغّل أو تُدمج نتائج أي استراتيجية أخرى.",
            volatilityRatio = triggerRange,
            falseBreakout = null,
            modelPrediction = null
        )
    }

    private fun wait(
        engine: StandaloneM1Strategy,
        count: Int,
        base: IndicatorDecision,
        reason: String
    ) = base.copy(
        signal = "SCAN",
        rsi = null,
        emaTrend = "غير مستخدم",
        macdTrend = "غير مستخدم",
        macdLine = null,
        macdSignal = null,
        macdHistogram = null,
        reason = reason,
        closedCandles = count,
        directionBias = "محايد — " + engine.name,
        strengthScore = 0,
        instantTrend = "بانتظار شروط " + engine.name,
        strategyName = engine.name,
        strategyConsensus = "الاستراتيجية المختارة مستقلة: " + engine.name + ". لم تدخل أصوات من أي محرك آخر.",
        modelPrediction = null
    )

    private fun candidate(
        rule: IndependentRule,
        bars: List<VisualCandle>,
        trigger: VisualCandle?
    ): IndependentCandidate? {
        if (bars.size < 30 || bars.any { !IndependentMarketRegimeClassifier.valid(it) }) return null
        val lastIndex = bars.lastIndex
        val last = bars[lastIndex]
        val previous = bars[lastIndex - 1]
        val closes = bars.map { it.close }
        val ranges = bars.map { it.high - it.low }
        val currentAtr = atr(bars, 14).coerceAtLeast(1e-8)
        val high20 = highestHigh(bars, 20, 1)
        val low20 = lowestLow(bars, 20, 1)
        val high10 = highestHigh(bars, 10, 1)
        val low10 = lowestLow(bars, 10, 1)
        val body = last.bodyRatio()
        val position = last.closePosition()
        val upWick = last.upperWickRatio()
        val downWick = last.lowerWickRatio()
        val fast = ema(closes, 12)
        val slow = ema(closes, 26)
        val slopeUp = fast.last() > fast[(lastIndex - 4).coerceAtLeast(0)]
        val slopeDown = fast.last() < fast[(lastIndex - 4).coerceAtLeast(0)]
        fun up(score: Int, reason: String, support: Double? = null, resistance: Double? = null) =
            IndependentCandidate("UP", score, reason, support, resistance)
        fun down(score: Int, reason: String, support: Double? = null, resistance: Double? = null) =
            IndependentCandidate("DOWN", score, reason, support, resistance)

        return when (rule) {
            IndependentRule.DONCHIAN_TREND ->
                when {
                    last.close > high20 && slopeUp -> up(80, "Donchian: إغلاق أعلى قناة 20 شمعة مع ميل صاعد.", high20)
                    last.close < low20 && slopeDown -> down(80, "Donchian: إغلاق أسفل قناة 20 شمعة مع ميل هابط.", low20, low20)
                    else -> null
                }

            IndependentRule.SUPERTREND_CONTINUATION -> {
                val trailStates = supertrendSeries(bars, 10, 3.0)
                val current = trailStates.last()
                val previous = trailStates[trailStates.lastIndex - 1]
                val atrValue = currentAtr
                val stableDirection = current.bullish == previous.bullish
                // A persistent trend state is not a fresh entry by itself.
                // Require a recent candle to touch its own contemporaneous
                // Supertrend trail and close back beyond it, then require the
                // latest closed candle to resume the same direction.
                val retestStart = (bars.lastIndex - 6).coerceAtLeast(0)
                val retest = (retestStart until bars.lastIndex).any { index ->
                    val candle = bars[index]
                    val trail = trailStates[index]
                    if (current.bullish) {
                        trail.bullish &&
                            candle.low <= trail.line &&
                            candle.close >= trail.line + atrValue * 0.10 &&
                            candle.close > candle.open
                    } else {
                        !trail.bullish &&
                            candle.high >= trail.line &&
                            candle.close <= trail.line - atrValue * 0.10 &&
                            candle.close < candle.open
                    }
                }
                when {
                    stableDirection && retest && current.bullish &&
                        last.close > current.line && last.close > last.open ->
                        up(82, "Supertrend(10,3): اتجاه صاعد ثابت بعد إعادة اختبار حديثة لخط التتبع واستئناف صاعد.")
                    stableDirection && retest && !current.bullish &&
                        last.close < current.line && last.close < last.open ->
                        down(82, "Supertrend(10,3): اتجاه هابط ثابت بعد إعادة اختبار حديثة لخط التتبع واستئناف هابط.")
                    else -> null
                }
            }

            IndependentRule.ICHIMOKU_CLOUD -> {
                val tenkan = (highestHigh(bars, 9) + lowestLow(bars, 9)) / 2.0
                val kijun = (highestHigh(bars, 26) + lowestLow(bars, 26)) / 2.0
                val spanA = (tenkan + kijun) / 2.0
                val spanB = (highestHigh(bars, 52) + lowestLow(bars, 52)) / 2.0
                // Evaluate the current, fully-known Kumo; do not shift historical data forward.
                val cloudTop = max(spanA, spanB)
                val cloudBottom = min(spanA, spanB)
                when {
                    last.close > cloudTop && tenkan > kijun -> up(82, "Ichimoku: السعر فوق Kumo وTenkan أعلى Kijun.", cloudTop)
                    last.close < cloudBottom && tenkan < kijun -> down(82, "Ichimoku: السعر أسفل Kumo وTenkan أدنى Kijun.", cloudBottom, cloudBottom)
                    else -> null
                }
            }

            IndependentRule.ADX_DMI -> {
                val dmi = directionalMovement(bars, 14)
                when {
                    dmi.third >= 18.0 && dmi.first > dmi.second && slopeUp -> up(81, "ADX/DMI: +DI يتفوق على -DI مع اتجاه فعّال.")
                    dmi.third >= 18.0 && dmi.second > dmi.first && slopeDown -> down(81, "ADX/DMI: -DI يتفوق على +DI مع اتجاه فعّال.")
                    else -> null
                }
            }

            IndependentRule.MACD_ZERO_LINE -> {
                val hist = macdHistogram(closes)
                val line = macdLine(closes)
                when {
                    line > 0.0 && hist.last() > 0.0 && hist.last() >= hist[hist.lastIndex - 2] -> up(78, "MACD: خط الصفر والزخم histogram يدعمان الاستمرار الصاعد.")
                    line < 0.0 && hist.last() < 0.0 && hist.last() <= hist[hist.lastIndex - 2] -> down(78, "MACD: خط الصفر والزخم histogram يدعمان الاستمرار الهابط.")
                    else -> null
                }
            }

            IndependentRule.PARABOLIC_SAR -> {
                val sar = parabolicSar(bars, 0.02, 0.20)
                val priorSar = parabolicSar(bars.dropLast(1), 0.02, 0.20)
                when {
                    sar.bullish && priorSar.bullish && last.close > sar.value ->
                        up(80, "Parabolic SAR(0.02,0.20): نقاط SAR أسفل السعر في اتجاه صاعد.", sar.value)
                    !sar.bullish && !priorSar.bullish && last.close < sar.value ->
                        down(80, "Parabolic SAR(0.02,0.20): نقاط SAR أعلى السعر في اتجاه هابط.", null, sar.value)
                    else -> null
                }
            }

            IndependentRule.HULL_PULLBACK -> {
                val hma = hull(closes, 16)
                val priorHma = hull(closes.dropLast(3), 16)
                when {
                    hma > priorHma && last.low <= hma + currentAtr * 0.35 && last.close > hma && last.close > last.open ->
                        up(80, "HMA(16): تصحيح إلى المتوسط hull ثم إغلاق صاعد.", hma)
                    hma < priorHma && last.high >= hma - currentAtr * 0.35 && last.close < hma && last.close < last.open ->
                        down(80, "HMA(16): تصحيح إلى المتوسط hull ثم إغلاق هابط.", hma, hma)
                    else -> null
                }
            }

            IndependentRule.KAMA_TREND -> {
                val kamaNow = kamaSeries(closes, 10).last()
                val kamaPrior = kamaSeries(closes.dropLast(3), 10).last()
                when {
                    kamaNow > kamaPrior && last.close > kamaNow && slopeUp -> up(80, "KAMA(10): خط تكيفي موجب مع السعر فوقه.")
                    kamaNow < kamaPrior && last.close < kamaNow && slopeDown -> down(80, "KAMA(10): خط تكيفي سالب مع السعر أسفله.")
                    else -> null
                }
            }

            IndependentRule.LINEAR_REGRESSION -> {
                val slope = regressionSlope(closes.takeLast(14))
                when {
                    slope / currentAtr > 0.035 && last.close > fast.last() -> up(78, "Linear Regression: ميل انحدار 14 شمعة موجب فوق ATR.")
                    slope / currentAtr < -0.035 && last.close < fast.last() -> down(78, "Linear Regression: ميل انحدار 14 شمعة سالب تحت ATR.")
                    else -> null
                }
            }

            IndependentRule.KELTNER_PULLBACK -> {
                val mid = ema(closes, 20).last()
                val upper = mid + currentAtr * 1.5
                val lower = mid - currentAtr * 1.5
                when {
                    slopeUp && last.low >= lower && last.low <= mid + currentAtr * 0.25 &&
                        last.close > mid && last.close > last.open ->
                        up(80, "Keltner(EMA20, ATR20×1.5): تصحيح داخل القناة ثم استرداد خطها الأوسط.", lower)
                    slopeDown && last.high <= upper && last.high >= mid - currentAtr * 0.25 &&
                        last.close < mid && last.close < last.open ->
                        down(80, "Keltner(EMA20, ATR20×1.5): تصحيح داخل القناة ثم رفض خطها الأوسط.", null, upper)
                    else -> null
                }
            }

            IndependentRule.RSI2_REVERSION -> {
                val value = rsi(closes, 2)
                when {
                    value <= 12.0 && last.close > last.open -> up(78, "RSI(2): تشبع بيعي قصير مع استعادة إغلاق صاعد.")
                    value >= 88.0 && last.close < last.open -> down(78, "RSI(2): تشبع شرائي قصير مع استعادة إغلاق هابط.")
                    else -> null
                }
            }

            IndependentRule.STOCHASTIC_REENTRY -> {
                val kNow = stochasticK(bars, 14)
                val kPrev = stochasticK(bars.dropLast(1), 14)
                val dNow = stochasticD(bars, 14, 3)
                when {
                    kPrev < 20.0 && kNow > dNow && kNow > kPrev -> up(78, "Stochastic: خروج %K من منطقة التشبع البيعي فوق %D.")
                    kPrev > 80.0 && kNow < dNow && kNow < kPrev -> down(78, "Stochastic: خروج %K من منطقة التشبع الشرائي أسفل %D.")
                    else -> null
                }
            }

            IndependentRule.WILLIAMS_REENTRY -> {
                val wr = williamsR(bars, 14)
                when {
                    wr <= -82.0 && last.close > last.open -> up(77, "Williams %R: ارتداد من التشبع البيعي.")
                    wr >= -18.0 && last.close < last.open -> down(77, "Williams %R: ارتداد من التشبع الشرائي.")
                    else -> null
                }
            }

            IndependentRule.CCI_REENTRY -> {
                val now = cci(bars, 20)
                val before = cci(bars.dropLast(1), 20)
                when {
                    before < -100.0 && now >= -100.0 -> up(78, "CCI: عودة من أسفل -100 إلى داخل النطاق.")
                    before > 100.0 && now <= 100.0 -> down(78, "CCI: عودة من أعلى +100 إلى داخل النطاق.")
                    else -> null
                }
            }

            IndependentRule.ZSCORE_REVERSION -> {
                val sample = closes.takeLast(20)
                val mean = sample.average()
                val sd = standardDeviation(sample)
                val z = (last.close - mean) / sd.coerceAtLeast(1e-8)
                when {
                    z <= -1.8 && last.close > last.open -> up(78, "Z-Score: انحراف معياري سلبي حاد ثم إغلاق استردادي.", mean)
                    z >= 1.8 && last.close < last.open -> down(78, "Z-Score: انحراف معياري موجب حاد ثم إغلاق استردادي.", mean, mean)
                    else -> null
                }
            }

            IndependentRule.ATR_ENVELOPE -> {
                val mid = ema(closes, 20).last()
                when {
                    last.low < mid - currentAtr * 1.45 && last.close > mid - currentAtr * 1.25 && downWick > 0.35 ->
                        up(78, "ATR Envelope: رفض الحد السفلي والعودة داخل الغلاف.", mid - currentAtr)
                    last.high > mid + currentAtr * 1.45 && last.close < mid + currentAtr * 1.25 && upWick > 0.35 ->
                        down(78, "ATR Envelope: رفض الحد العلوي والعودة داخل الغلاف.", null, mid + currentAtr)
                    else -> null
                }
            }

            IndependentRule.PIVOT_REJECTION -> {
                val h = highestHigh(bars, 14, 1)
                val l = lowestLow(bars, 14, 1)
                val pivot = (h + l + previous.close) / 3.0
                val s1 = 2.0 * pivot - h
                val r1 = 2.0 * pivot - l
                when {
                    last.low <= s1 + currentAtr * 0.18 && last.close > s1 && downWick > 0.30 ->
                        up(77, "Pivot: رفض دعم S1 مع إغلاق عائد أعلى منه.", s1)
                    last.high >= r1 - currentAtr * 0.18 && last.close < r1 && upWick > 0.30 ->
                        down(77, "Pivot: رفض مقاومة R1 مع إغلاق عائد أسفلها.", null, r1)
                    else -> null
                }
            }

            IndependentRule.DONCHIAN_MIDLINE -> {
                val upper = highestHigh(bars, 20)
                val lower = lowestLow(bars, 20)
                val width = (upper - lower).coerceAtLeast(1e-8)
                val location = (last.close - lower) / width
                when {
                    location <= 0.22 && downWick >= 0.32 && last.close > last.open ->
                        up(77, "Donchian Midline: رفض الربع السفلي من قناة النطاق.", lower)
                    location >= 0.78 && upWick >= 0.32 && last.close < last.open ->
                        down(77, "Donchian Midline: رفض الربع العلوي من قناة النطاق.", null, upper)
                    else -> null
                }
            }

            IndependentRule.BB_PERCENT_B -> {
                val priorBands = bands(bars.dropLast(1), 20)
                val nowBands = bands(bars, 20)
                when {
                    previous.close < priorBands.lower && last.close > nowBands.lower && last.close > last.open ->
                        up(78, "Bollinger %B: عودة الإغلاق من أسفل الحد السفلي إلى داخل النطاق.", nowBands.lower)
                    previous.close > priorBands.upper && last.close < nowBands.upper && last.close < last.open ->
                        down(78, "Bollinger %B: عودة الإغلاق من أعلى الحد العلوي إلى داخل النطاق.", null, nowBands.upper)
                    else -> null
                }
            }

            IndependentRule.RANGE_WICK_REJECTION -> {
                val h = highestHigh(bars, 15, 1)
                val l = lowestLow(bars, 15, 1)
                when {
                    last.low <= l + currentAtr * 0.12 && downWick >= 0.48 && position >= 0.58 ->
                        up(78, "Range wick: رفض الحد السفلي للنطاق بذيل سفلي طويل.", l)
                    last.high >= h - currentAtr * 0.12 && upWick >= 0.48 && position <= 0.42 ->
                        down(78, "Range wick: رفض الحد العلوي للنطاق بذيل علوي طويل.", null, h)
                    else -> null
                }
            }

            IndependentRule.NR7_EXPANSION -> {
                val priorMinimum = ranges.takeLast(7).dropLast(1).minOrNull() ?: return null
                val triggerBar = trigger ?: return null
                when {
                    ranges.last() <= priorMinimum * 1.001 && triggerBar.close > last.high ->
                        up(83, "NR7: أصغر نطاق في سبع شموع ثم كسر قمة شمعة الانكماش.", last.high)
                    ranges.last() <= priorMinimum * 1.001 && triggerBar.close < last.low ->
                        down(83, "NR7: أصغر نطاق في سبع شموع ثم كسر قاع شمعة الانكماش.", last.low, last.low)
                    else -> null
                }
            }

            IndependentRule.BB_SQUEEZE_RELEASE -> {
                val sample = closes.takeLast(20)
                val sd = standardDeviation(sample)
                val triggerBar = trigger ?: return null
                when {
                    sd < currentAtr * 0.62 && triggerBar.close > high10 ->
                        up(82, "Bollinger Squeeze: عرض انحراف منخفض ثم إغلاق خارج سقف التماسك.", high10)
                    sd < currentAtr * 0.62 && triggerBar.close < low10 ->
                        down(82, "Bollinger Squeeze: عرض انحراف منخفض ثم إغلاق خارج قاع التماسك.", low10, low10)
                    else -> null
                }
            }

            IndependentRule.KELTNER_SQUEEZE -> {
                val sample = closes.takeLast(20)
                val bbWidth = 4.0 * standardDeviation(sample)
                val kcWidth = currentAtr * 3.0
                val triggerBar = trigger ?: return null
                when {
                    bbWidth < kcWidth * 0.70 && triggerBar.close > high10 ->
                        up(81, "Keltner Squeeze: انكماش Bollinger داخل Keltner ثم توسع صاعد.", high10)
                    bbWidth < kcWidth * 0.70 && triggerBar.close < low10 ->
                        down(81, "Keltner Squeeze: انكماش Bollinger داخل Keltner ثم توسع هابط.", low10, low10)
                    else -> null
                }
            }

            IndependentRule.INSIDE_BAR_BREAKOUT -> {
                val mother = bars[lastIndex - 1]
                val inside = last.high < mother.high && last.low > mother.low
                val triggerBar = trigger ?: return null
                when {
                    inside && triggerBar.close > mother.high -> up(83, "Inside Bar: كسر قمة شمعة الأم بعد شمعة داخلية.", mother.high)
                    inside && triggerBar.close < mother.low -> down(83, "Inside Bar: كسر قاع شمعة الأم بعد شمعة داخلية.", mother.low, mother.low)
                    else -> null
                }
            }

            IndependentRule.TRIANGLE_BREAKOUT -> {
                val sample = bars.takeLast(5)
                val descendingHighs = sample.zipWithNext().all { it.second.high <= it.first.high }
                val ascendingLows = sample.zipWithNext().all { it.second.low >= it.first.low }
                val triggerBar = trigger ?: return null
                when {
                    descendingHighs && ascendingLows && triggerBar.close > highestHigh(sample, 5) ->
                        up(82, "Triangle: قمم هابطة وقيعان صاعدة ثم كسر خط الضغط العلوي.")
                    descendingHighs && ascendingLows && triggerBar.close < lowestLow(sample, 5) ->
                        down(82, "Triangle: قمم هابطة وقيعان صاعدة ثم كسر خط الضغط السفلي.")
                    else -> null
                }
            }

            IndependentRule.COMPRESSION_BREAKOUT -> {
                val sample = bars.takeLast(6)
                val compressed = sample.maxOf { it.high } - sample.minOf { it.low } < currentAtr * 1.30
                val triggerBar = trigger ?: return null
                when {
                    compressed && triggerBar.close > sample.maxOf { it.high } ->
                        up(82, "Compression: انكماش ست شموع ثم إغلاق أعلى النطاق.")
                    compressed && triggerBar.close < sample.minOf { it.low } ->
                        down(82, "Compression: انكماش ست شموع ثم إغلاق أسفل النطاق.")
                    else -> null
                }
            }

            IndependentRule.DONCHIAN_BREAKOUT -> {
                val triggerBar = trigger ?: return null
                val upper = highestHigh(bars, 20)
                val lower = lowestLow(bars, 20)
                when {
                    triggerBar.close > upper && triggerBar.close > triggerBar.open -> up(84, "Donchian 20: شمعة التفعيل أغلقت أعلى أعلى قمة سابقة.", upper)
                    triggerBar.close < lower && triggerBar.close < triggerBar.open -> down(84, "Donchian 20: شمعة التفعيل أغلقت أسفل أدنى قاع سابق.", lower, lower)
                    else -> null
                }
            }

            IndependentRule.ATR_EXPANSION -> {
                val ratio = (last.high - last.low) / currentAtr
                when {
                    ratio >= 1.35 && body >= 0.60 && position >= 0.72 -> up(82, "ATR Expansion: شمعة اتساع قوية أغلقت قرب القمة.")
                    ratio >= 1.35 && body >= 0.60 && position <= 0.28 -> down(82, "ATR Expansion: شمعة اتساع قوية أغلقت قرب القاع.")
                    else -> null
                }
            }

            IndependentRule.SWING_BREAKOUT -> {
                val triggerBar = trigger ?: return null
                val upper = highestHigh(bars, 8)
                val lower = lowestLow(bars, 8)
                when {
                    triggerBar.close > upper -> up(81, "Swing Break: إغلاق يتجاوز آخر قمة محورية ضمن ثماني شموع.", upper)
                    triggerBar.close < lower -> down(81, "Swing Break: إغلاق يتجاوز آخر قاع محوري ضمن ثماني شموع.", lower, lower)
                    else -> null
                }
            }

            IndependentRule.RANGE_RETEST -> {
                val prior = bars.dropLast(2).takeLast(10)
                val level = prior.maxOf { it.high }
                val broke = previous.close > level
                when {
                    broke && last.low <= level + currentAtr * 0.20 && last.close > level && last.close > last.open ->
                        up(82, "Breakout Retest: إعادة اختبار سقف النطاق المكسور ثم استرداده.", level)
                    else -> {
                        val floor = prior.minOf { it.low }
                        val brokeDown = previous.close < floor
                        if (brokeDown && last.high >= floor - currentAtr * 0.20 &&
                            last.close < floor && last.close < last.open
                        ) down(82, "Breakout Retest: إعادة اختبار قاع النطاق المكسور ثم رفضه.", floor, floor)
                        else null
                    }
                }
            }

            IndependentRule.RSI_DIVERGENCE -> {
                val rsis = rsiSeries(closes, 14)
                val recent = bars.takeLast(6)
                val prior = bars.dropLast(6).takeLast(6)
                val recentRsi = rsis.takeLast(6).average()
                val priorRsi = rsis.dropLast(6).takeLast(6).average()
                when {
                    recent.minOf { it.low } < prior.minOf { it.low } && recentRsi > priorRsi + 3.0 ->
                        up(82, "RSI Divergence: قاع سعري أدنى يقابله قاع زخم أعلى.")
                    recent.maxOf { it.high } > prior.maxOf { it.high } && recentRsi < priorRsi - 3.0 ->
                        down(82, "RSI Divergence: قمة سعرية أعلى يقابلها زخم أضعف.")
                    else -> null
                }
            }

            IndependentRule.MACD_DIVERGENCE -> {
                val hist = macdHistogram(closes)
                val recentPrice = bars.takeLast(7)
                val priorPrice = bars.dropLast(7).takeLast(7)
                val recentHist = hist.takeLast(7).average()
                val priorHist = hist.dropLast(7).takeLast(7).average()
                when {
                    recentPrice.minOf { it.low } < priorPrice.minOf { it.low } && recentHist > priorHist ->
                        up(81, "MACD Divergence: السعر يسجل قاعاً أدنى بينما histogram يتحسن.")
                    recentPrice.maxOf { it.high } > priorPrice.maxOf { it.high } && recentHist < priorHist ->
                        down(81, "MACD Divergence: السعر يسجل قمة أعلى بينما histogram يضعف.")
                    else -> null
                }
            }

            IndependentRule.STOCH_DIVERGENCE -> {
                val recent = bars.takeLast(7)
                val prior = bars.dropLast(7).takeLast(7)
                val kNow = stochasticK(bars, 14)
                val kThen = stochasticK(bars.dropLast(7), 14)
                when {
                    recent.minOf { it.low } < prior.minOf { it.low } && kNow > kThen + 4.0 ->
                        up(80, "Stochastic Divergence: قاع سعري أدنى مع قاع %K أعلى.")
                    recent.maxOf { it.high } > prior.maxOf { it.high } && kNow < kThen - 4.0 ->
                        down(80, "Stochastic Divergence: قمة سعرية أعلى مع قمة %K أدنى.")
                    else -> null
                }
            }

            IndependentRule.CCI_DIVERGENCE -> {
                val recent = bars.takeLast(7)
                val prior = bars.dropLast(7).takeLast(7)
                val now = cci(bars, 20)
                val before = cci(bars.dropLast(7), 20)
                when {
                    recent.minOf { it.low } < prior.minOf { it.low } && now > before + 15.0 ->
                        up(80, "CCI Divergence: السعر يسجل قاعاً أدنى وCCI يسجل قاعاً أعلى.")
                    recent.maxOf { it.high } > prior.maxOf { it.high } && now < before - 15.0 ->
                        down(80, "CCI Divergence: السعر يسجل قمة أعلى وCCI يسجل قمة أدنى.")
                    else -> null
                }
            }

            IndependentRule.FAILED_BREAKOUT -> {
                when {
                    last.high > high10 && last.close < high10 && upWick >= 0.35 ->
                        down(83, "Failed Breakout: تجاوز مقاومة سابقة ثم الإغلاق أسفلها.", null, high10)
                    last.low < low10 && last.close > low10 && downWick >= 0.35 ->
                        up(83, "Failed Breakdown: كسر دعم سابق ثم الإغلاق أعلاه.", low10)
                    else -> null
                }
            }

            IndependentRule.LIQUIDITY_SWEEP -> {
                val h = highestHigh(bars, 20, 1)
                val l = lowestLow(bars, 20, 1)
                when {
                    last.high > h && last.close < h && upWick > max(body * 1.4, 0.36) ->
                        down(84, "Liquidity Sweep: سحب سيولة فوق قمة سابقة ثم رفض سعري.", null, h)
                    last.low < l && last.close > l && downWick > max(body * 1.4, 0.36) ->
                        up(84, "Liquidity Sweep: سحب سيولة أسفل قاع سابق ثم استرداد سعري.", l)
                    else -> null
                }
            }

            IndependentRule.ENGULFING_REVERSAL -> {
                when {
                    previous.close < previous.open && last.close > last.open &&
                        last.open <= previous.close && last.close >= previous.open && body >= 0.45 ->
                        up(80, "Engulfing: ابتلاع شرائي كامل لجسم الشمعة السابقة.")
                    previous.close > previous.open && last.close < last.open &&
                        last.open >= previous.close && last.close <= previous.open && body >= 0.45 ->
                        down(80, "Engulfing: ابتلاع بيعي كامل لجسم الشمعة السابقة.")
                    else -> null
                }
            }

            IndependentRule.MORNING_EVENING_STAR -> {
                val a = bars[lastIndex - 2]
                val b = bars[lastIndex - 1]
                val aBody = a.bodyRatio()
                val bBody = b.bodyRatio()
                when {
                    a.close < a.open && bBody <= 0.28 && last.close > last.open &&
                        last.close >= (a.open + a.close) / 2.0 ->
                        up(81, "Morning Star: شمعة هبوط، جسم صغير، ثم استرداد منتصف الجسم الأول.")
                    a.close > a.open && bBody <= 0.28 && last.close < last.open &&
                        last.close <= (a.open + a.close) / 2.0 ->
                        down(81, "Evening Star: شمعة صعود، جسم صغير، ثم فقدان منتصف الجسم الأول.")
                    else -> null
                }
            }

            IndependentRule.TWEEZER_REVERSAL -> {
                val closeHigh = abs(last.high - previous.high) <= currentAtr * 0.12
                val closeLow = abs(last.low - previous.low) <= currentAtr * 0.12
                when {
                    closeLow && previous.close < previous.open && last.close > last.open ->
                        up(79, "Tweezer Bottom: قاعان متقاربان مع انعكاس لون الشمعة.")
                    closeHigh && previous.close > previous.open && last.close < last.open ->
                        down(79, "Tweezer Top: قمتان متقاربتان مع انعكاس لون الشمعة.")
                    else -> null
                }
            }

            IndependentRule.PINBAR_REVERSAL -> {
                when {
                    downWick >= max(body * 2.2, 0.48) && position >= 0.68 && last.low <= low10 + currentAtr * 0.25 ->
                        up(81, "Pin Bar: ذيل سفلي مهيمن عند قاع النطاق مع إغلاق مرتفع.", low10)
                    upWick >= max(body * 2.2, 0.48) && position <= 0.32 && last.high >= high10 - currentAtr * 0.25 ->
                        down(81, "Pin Bar: ذيل علوي مهيمن عند قمة النطاق مع إغلاق منخفض.", null, high10)
                    else -> null
                }
            }

            IndependentRule.ROC_ZERO_CROSS -> {
                val now = roc(closes, 5)
                val before = roc(closes.dropLast(1), 5)
                when {
                    before <= 0.0 && now > 0.0 -> up(78, "ROC: عبور معدل التغير إلى المنطقة الموجبة.")
                    before >= 0.0 && now < 0.0 -> down(78, "ROC: عبور معدل التغير إلى المنطقة السالبة.")
                    else -> null
                }
            }

            IndependentRule.MACD_HIST_ACCELERATION -> {
                val hist = macdHistogram(closes)
                val n = hist.lastIndex
                when {
                    hist[n] > hist[n - 1] && hist[n - 1] > hist[n - 2] && hist[n] > 0.0 ->
                        up(79, "MACD Histogram: تسارع موجب لثلاث قراءات متتالية.")
                    hist[n] < hist[n - 1] && hist[n - 1] < hist[n - 2] && hist[n] < 0.0 ->
                        down(79, "MACD Histogram: تسارع سالب لثلاث قراءات متتالية.")
                    else -> null
                }
            }

            IndependentRule.THREE_CANDLE_MOMENTUM -> {
                val sample = bars.takeLast(3)
                when {
                    sample.all { it.close > it.open && it.bodyRatio() >= 0.38 } ->
                        up(80, "Three-Candle Momentum: ثلاث شموع صاعدة بأجسام فعالة.")
                    sample.all { it.close < it.open && it.bodyRatio() >= 0.38 } ->
                        down(80, "Three-Candle Momentum: ثلاث شموع هابطة بأجسام فعالة.")
                    else -> null
                }
            }

            IndependentRule.HEIKIN_ASHI_FLIP -> {
                val ha = heikinAshiDirections(bars.takeLast(8))
                when {
                    ha.takeLast(2).all { it > 0 } && ha.dropLast(2).takeLast(3).all { it < 0 } ->
                        up(80, "Heikin-Ashi: انقلاب من ثلاث شموع هابطة إلى شمعتين صاعدتين.")
                    ha.takeLast(2).all { it < 0 } && ha.dropLast(2).takeLast(3).all { it > 0 } ->
                        down(80, "Heikin-Ashi: انقلاب من ثلاث شموع صاعدة إلى شمعتين هابطتين.")
                    else -> null
                }
            }

            IndependentRule.MARUBOZU_CONTINUATION -> {
                when {
                    last.close > last.open && body >= 0.82 && position >= 0.88 ->
                        up(81, "Marubozu: جسم صاعد مسيطر وإغلاق قريب من أعلى النطاق.")
                    last.close < last.open && body >= 0.82 && position <= 0.12 ->
                        down(81, "Marubozu: جسم هابط مسيطر وإغلاق قريب من أدنى النطاق.")
                    else -> null
                }
            }

            IndependentRule.THREE_SOLDIERS_CROWS -> {
                val sample = bars.takeLast(3)
                val rising = sample.zipWithNext().all { it.second.close > it.first.close && it.second.low >= it.first.low }
                val falling = sample.zipWithNext().all { it.second.close < it.first.close && it.second.high <= it.first.high }
                when {
                    rising && sample.all { it.close > it.open && it.bodyRatio() >= 0.50 } ->
                        up(82, "Three White Soldiers: ثلاثة إغلاقات صاعدة مع قمم وقيعان متصاعدة.")
                    falling && sample.all { it.close < it.open && it.bodyRatio() >= 0.50 } ->
                        down(82, "Three Black Crows: ثلاثة إغلاقات هابطة مع قمم وقيعان هابطة.")
                    else -> null
                }
            }

            IndependentRule.MOMENTUM_PULLBACK -> {
                val sample = bars.takeLast(5)
                val bullish = sample.count { it.close > it.open } >= 4 &&
                    sample.take(4).count { it.close > it.open } >= 3 && last.close > last.open
                val bearish = sample.count { it.close < it.open } >= 4 &&
                    sample.take(4).count { it.close < it.open } >= 3 && last.close < last.open
                when {
                    bullish && last.close > fast.last() -> up(79, "Momentum Pullback: استعادة الاتجاه الصاعد بعد توقف قصير.")
                    bearish && last.close < fast.last() -> down(79, "Momentum Pullback: استعادة الاتجاه الهابط بعد توقف قصير.")
                    else -> null
                }
            }

            IndependentRule.RSI_MOMENTUM_BREAK -> {
                val now = rsi(closes, 14)
                val before = rsi(closes.dropLast(1), 14)
                when {
                    before <= 50.0 && now > 55.0 -> up(80, "RSI Momentum: انتقال RSI فوق منطقة التوازن إلى زخم صاعد.")
                    before >= 50.0 && now < 45.0 -> down(80, "RSI Momentum: انتقال RSI أسفل منطقة التوازن إلى زخم هابط.")
                    else -> null
                }
            }

            IndependentRule.FRACTAL_BREAKOUT -> {
                val pivot = bars[lastIndex - 2]
                val triggerBar = trigger ?: return null
                when {
                    pivot.high > bars[lastIndex - 4].high && pivot.high > bars[lastIndex - 3].high &&
                        pivot.high > bars[lastIndex - 1].high && triggerBar.close > pivot.high ->
                        up(82, "Fractal: كسر قمة محورية مؤكدة بعد شمعتين على يمينها.", pivot.high)
                    pivot.low < bars[lastIndex - 4].low && pivot.low < bars[lastIndex - 3].low &&
                        pivot.low < bars[lastIndex - 1].low && triggerBar.close < pivot.low ->
                        down(82, "Fractal: كسر قاع محوري مؤكد بعد شمعتين على يمينه.", pivot.low, pivot.low)
                    else -> null
                }
            }

            IndependentRule.BODY_EXPANSION_SEQUENCE -> {
                val sample = bars.takeLast(3)
                val sizes = sample.map { abs(it.close - it.open) }
                val growing = sizes[0] < sizes[1] && sizes[1] < sizes[2]
                when {
                    growing && sample.all { it.close > it.open } ->
                        up(80, "Body Expansion: تزايد متتابع في أجسام ثلاث شموع صاعدة.")
                    growing && sample.all { it.close < it.open } ->
                        down(80, "Body Expansion: تزايد متتابع في أجسام ثلاث شموع هابطة.")
                    else -> null
                }
            }

            IndependentRule.AROON_CROSS -> {
                val sample = bars.takeLast(25)
                val highIndex = sample.indices.maxByOrNull { sample[it].high } ?: 0
                val lowIndex = sample.indices.minByOrNull { sample[it].low } ?: 0
                val aroonUp = 100.0 * highIndex / (sample.lastIndex.coerceAtLeast(1))
                val aroonDown = 100.0 * lowIndex / (sample.lastIndex.coerceAtLeast(1))
                when {
                    aroonUp >= 70.0 && aroonDown <= 35.0 && slopeUp && last.close > fast.last() ->
                        up(79, "Aroon: قمة حديثة واتجاه صاعد مع تأكيد ميل EMA12.")
                    aroonDown >= 70.0 && aroonUp <= 35.0 && slopeDown && last.close < fast.last() ->
                        down(79, "Aroon: قاع حديث واتجاه هابط مع تأكيد ميل EMA12.")
                    else -> null
                }
            }

            IndependentRule.VORTEX_TREND -> {
                var plus = 0.0
                var minus = 0.0
                var trSum = 0.0
                for (i in (lastIndex - 13).coerceAtLeast(1)..lastIndex) {
                    val current = bars[i]
                    val prior = bars[i - 1]
                    plus += abs(current.high - prior.low)
                    minus += abs(current.low - prior.high)
                    trSum += max(current.high - current.low,
                        max(abs(current.high - prior.close), abs(current.low - prior.close)))
                }
                val viPlus = plus / trSum.coerceAtLeast(1e-8)
                val viMinus = minus / trSum.coerceAtLeast(1e-8)
                when {
                    viPlus > viMinus + 0.12 && last.close > fast.last() && slopeUp ->
                        up(80, "Vortex: VI+ يتجاوز VI− بفارق 0.12 مع ميل اتجاهي موجب.")
                    viMinus > viPlus + 0.12 && last.close < fast.last() && slopeDown ->
                        down(80, "Vortex: VI− يتجاوز VI+ بفارق 0.12 مع ميل اتجاهي سالب.")
                    else -> null
                }
            }

            IndependentRule.DEMA_TREND -> {
                val e1 = ema(closes, 21)
                val e2 = ema(e1, 21)
                val demaNow = 2.0 * e1.last() - e2.last()
                val demaPrior = 2.0 * e1[lastIndex - 3] - e2[lastIndex - 3]
                when {
                    last.close > demaNow && demaNow > demaPrior && last.close > previous.close ->
                        up(78, "DEMA: السعر أعلى المتوسط المزدوج وميله موجب لثلاث شموع.")
                    last.close < demaNow && demaNow < demaPrior && last.close < previous.close ->
                        down(78, "DEMA: السعر أسفل المتوسط المزدوج وميله سالب لثلاث شموع.")
                    else -> null
                }
            }

            IndependentRule.TEMA_TREND -> {
                val e1 = ema(closes, 21)
                val e2 = ema(e1, 21)
                val e3 = ema(e2, 21)
                val temaNow = 3.0 * e1.last() - 3.0 * e2.last() + e3.last()
                val temaPrior = 3.0 * e1[lastIndex - 3] - 3.0 * e2[lastIndex - 3] + e3[lastIndex - 3]
                when {
                    last.close > temaNow && temaNow > temaPrior && slopeUp ->
                        up(79, "TEMA: اتجاه السعر وميل المتوسط الثلاثي متوافقان صعوداً.")
                    last.close < temaNow && temaNow < temaPrior && slopeDown ->
                        down(79, "TEMA: اتجاه السعر وميل المتوسط الثلاثي متوافقان هبوطاً.")
                    else -> null
                }
            }

            IndependentRule.CHANDELIER_CONTINUATION -> {
                val longStop = highestHigh(bars, 22) - 3.0 * currentAtr
                val shortStop = lowestLow(bars, 22) + 3.0 * currentAtr
                when {
                    last.close > longStop && last.close > previous.close && slopeUp && last.close > fast.last() ->
                        up(80, "Chandelier Exit: السعر أعلى وقف الاتجاه الصاعد مع استمرار القمم.")
                    last.close < shortStop && last.close < previous.close && slopeDown && last.close < fast.last() ->
                        down(80, "Chandelier Exit: السعر أسفل وقف الاتجاه الهابط مع استمرار القيعان.")
                    else -> null
                }
            }

            IndependentRule.ELDER_RAY_POWER -> {
                val e13 = ema(closes, 13)
                val priorCloses = closes.dropLast(1)
                val priorE13 = ema(priorCloses, 13).last()
                val bullPower = last.high - e13.last()
                val bearPower = last.low - e13.last()
                val priorBullPower = previous.high - priorE13
                val priorBearPower = previous.low - priorE13
                when {
                    bullPower > 0.0 && priorBullPower <= 0.0 && last.close > e13.last() ->
                        up(78, "Elder Ray: Bull Power يعبر الصفر مع إغلاق فوق EMA13.")
                    bearPower < 0.0 && priorBearPower >= 0.0 && last.close < e13.last() ->
                        down(78, "Elder Ray: Bear Power يعبر الصفر مع إغلاق تحت EMA13.")
                    else -> null
                }
            }

            IndependentRule.VHF_TREND -> {
                val sample = closes.takeLast(29)
                val path = sample.zipWithNext().sumOf { abs(it.second - it.first) }
                val vertical = sample.maxOrNull()!! - sample.minOrNull()!!
                val vhf = vertical / path.coerceAtLeast(1e-8)
                when {
                    vhf >= 0.38 && slopeUp && last.close > fast.last() ->
                        up(79, "VHF: كفاءة الحركة تتجاوز 0.38 مع مسار صاعد واضح.")
                    vhf >= 0.38 && slopeDown && last.close < fast.last() ->
                        down(79, "VHF: كفاءة الحركة تتجاوز 0.38 مع مسار هابط واضح.")
                    else -> null
                }
            }

            IndependentRule.MA_RIBBON_EXPANSION -> {
                val e8 = ema(closes, 8)
                val e13 = ema(closes, 13)
                val e21 = ema(closes, 21)
                val e34 = ema(closes, 34)
                val upAligned = e8.last() > e13.last() && e13.last() > e21.last() && e21.last() > e34.last()
                val downAligned = e8.last() < e13.last() && e13.last() < e21.last() && e21.last() < e34.last()
                val priorGap = abs(e8[lastIndex - 3] - e34[lastIndex - 3])
                val currentGap = abs(e8.last() - e34.last())
                when {
                    upAligned && currentGap > priorGap && last.close > e8.last() ->
                        up(81, "EMA Ribbon: ترتيب 8/13/21/34 صاعد والفجوة تتسع.")
                    downAligned && currentGap > priorGap && last.close < e8.last() ->
                        down(81, "EMA Ribbon: ترتيب 8/13/21/34 هابط والفجوة تتسع.")
                    else -> null
                }
            }

            IndependentRule.DPO_TREND -> {
                fun dpo(shift: Int): Double {
                    val index = (lastIndex - 10 - shift).coerceAtLeast(19)
                    val mean = closes.subList(index - 19, index + 1).average()
                    return closes[index] - mean
                }
                val nowDpo = dpo(0)
                val priorDpo = dpo(1)
                when {
                    nowDpo > 0.0 && nowDpo > priorDpo && slopeUp ->
                        up(77, "DPO Trend: المذبذب فوق الصفر ويتسع بالتوازي مع ميل EMA.")
                    nowDpo < 0.0 && nowDpo < priorDpo && slopeDown ->
                        down(77, "DPO Trend: المذبذب تحت الصفر ويتسع سلبياً مع ميل EMA.")
                    else -> null
                }
            }

            IndependentRule.EMA_8_21_55_ALIGNMENT -> {
                val e8 = ema(closes, 8)
                val e21 = ema(closes, 21)
                val e55 = ema(closes, 55)
                when {
                    e8.last() > e21.last() && e21.last() > e55.last() &&
                        e8.last() > e8[lastIndex - 3] && last.close > e8.last() ->
                        up(82, "EMA 8/21/55: ترتيب متعدد الأفق مع ميل صاعد وإغلاق أعلى EMA8.")
                    e8.last() < e21.last() && e21.last() < e55.last() &&
                        e8.last() < e8[lastIndex - 3] && last.close < e8.last() ->
                        down(82, "EMA 8/21/55: ترتيب متعدد الأفق مع ميل هابط وإغلاق أدنى EMA8.")
                    else -> null
                }
            }

            IndependentRule.DEMARKER_REENTRY -> {
                fun deMarker(sample: List<VisualCandle>): Double {
                    var upMove = 0.0
                    var downMove = 0.0
                    for (i in 1 until sample.size) {
                        upMove += max(sample[i].high - sample[i - 1].high, 0.0)
                        downMove += max(sample[i - 1].low - sample[i].low, 0.0)
                    }
                    return upMove / (upMove + downMove).coerceAtLeast(1e-8)
                }
                val now = deMarker(bars.takeLast(15))
                val prior = deMarker(bars.dropLast(1).takeLast(15))
                when {
                    prior < 0.30 && now >= 0.30 && last.close > last.open ->
                        up(78, "DeMarker: خروج من التشبع البيعي فوق 0.30 بشمعة صاعدة.")
                    prior > 0.70 && now <= 0.70 && last.close < last.open ->
                        down(78, "DeMarker: خروج من التشبع الشرائي تحت 0.70 بشمعة هابطة.")
                    else -> null
                }
            }

            IndependentRule.CONNORS_RSI_EXTREME -> {
                val streak = MutableList(closes.size) { 0.0 }
                for (i in 1 until closes.size) {
                    streak[i] = when {
                        closes[i] > closes[i - 1] -> if (streak[i - 1] > 0.0) streak[i - 1] + 1.0 else 1.0
                        closes[i] < closes[i - 1] -> if (streak[i - 1] < 0.0) streak[i - 1] - 1.0 else -1.0
                        else -> 0.0
                    }
                }
                val rocNow = (closes.last() - closes[lastIndex - 2]) / abs(closes[lastIndex - 2]).coerceAtLeast(1e-8)
                val rocRanks = (3..20).map { n ->
                    (closes[lastIndex] - closes[lastIndex - n]) / abs(closes[lastIndex - n]).coerceAtLeast(1e-8)
                }
                val rank = 100.0 * rocRanks.count { it <= rocNow } / rocRanks.size
                val connors = (rsi(closes, 3) + rsi(streak, 2) + rank) / 3.0
                when {
                    connors <= 12.0 && last.close > last.open ->
                        up(78, "Connors RSI: المركب في الطرف الأدنى مع شمعة ارتداد صاعدة.")
                    connors >= 88.0 && last.close < last.open ->
                        down(78, "Connors RSI: المركب في الطرف الأعلى مع شمعة ارتداد هابطة.")
                    else -> null
                }
            }

            IndependentRule.STOCH_RSI_REENTRY -> {
                val values = rsiSeries(closes, 14)
                fun stochRsi(index: Int): Double {
                    val end = index.coerceAtLeast(13)
                    val sample = values.subList((end - 13).coerceAtLeast(0), end + 1)
                    val low = sample.minOrNull() ?: 0.0
                    val high = sample.maxOrNull() ?: 100.0
                    return 100.0 * (values[end] - low) / (high - low).coerceAtLeast(1e-8)
                }
                val now = stochRsi(lastIndex)
                val prior = stochRsi(lastIndex - 1)
                when {
                    prior < 20.0 && now >= 20.0 && last.close > last.open ->
                        up(79, "Stoch RSI: عبور صاعد خارج التشبع البيعي.")
                    prior > 80.0 && now <= 80.0 && last.close < last.open ->
                        down(79, "Stoch RSI: عبور هابط خارج التشبع الشرائي.")
                    else -> null
                }
            }

            IndependentRule.DOUBLE_BB_REENTRY -> {
                val sample = closes.takeLast(20)
                val mean = sample.average()
                val deviation = standardDeviation(sample)
                val outerUpper = mean + 2.0 * deviation
                val outerLower = mean - 2.0 * deviation
                val innerUpper = mean + deviation
                val innerLower = mean - deviation
                when {
                    last.low < outerLower && last.close > innerLower && last.close > last.open ->
                        up(80, "Double Bollinger: رفض النطاق الخارجي السفلي والعودة داخل النطاق الداخلي.")
                    last.high > outerUpper && last.close < innerUpper && last.close < last.open ->
                        down(80, "Double Bollinger: رفض النطاق الخارجي العلوي والعودة داخل النطاق الداخلي.")
                    else -> null
                }
            }

            IndependentRule.MEDIAN_ZSCORE_REENTRY -> {
                val typical = bars.takeLast(20).map { (it.high + it.low + it.close) / 3.0 }
                val mean = typical.average()
                val deviation = standardDeviation(typical)
                val z = (typical.last() - mean) / deviation.coerceAtLeast(1e-8)
                when {
                    z <= -1.65 && last.close > last.open && downWick >= 0.25 ->
                        up(78, "Median Z-Score: انحراف سلبي كبير مع رفض سعري عند القاع.")
                    z >= 1.65 && last.close < last.open && upWick >= 0.25 ->
                        down(78, "Median Z-Score: انحراف إيجابي كبير مع رفض سعري عند القمة.")
                    else -> null
                }
            }

            IndependentRule.CMO_EXTREME_REENTRY -> {
                fun cmo(values: List<Double>, period: Int): Double {
                    val changes = values.zipWithNext { a, b -> b - a }.takeLast(period)
                    val gains = changes.filter { it > 0.0 }.sum()
                    val losses = changes.filter { it < 0.0 }.sumOf { abs(it) }
                    return 100.0 * (gains - losses) / (gains + losses).coerceAtLeast(1e-8)
                }
                val now = cmo(closes, 14)
                when {
                    now <= -48.0 && last.close > last.open && last.close > previous.close ->
                        up(78, "CMO Re-entry: زخم سلبي متطرف يتراجع مع إغلاق صاعد.")
                    now >= 48.0 && last.close < last.open && last.close < previous.close ->
                        down(78, "CMO Re-entry: زخم إيجابي متطرف يتراجع مع إغلاق هابط.")
                    else -> null
                }
            }

            IndependentRule.FISHER_REVERSAL -> {
                val sample = bars.takeLast(12)
                var value = 0.0
                var fisher = 0.0
                val fisherValues = mutableListOf<Double>()
                sample.forEach { candle ->
                    val high = sample.maxOf { it.high }
                    val low = sample.minOf { it.low }
                    val raw = (2.0 * ((candle.high + candle.low) / 2.0 - low) /
                        (high - low).coerceAtLeast(1e-8) - 1.0)
                    value = (0.33 * raw + 0.67 * value).coerceIn(-0.999, 0.999)
                    fisher = 0.5 * kotlin.math.ln((1.0 + value) / (1.0 - value)) + 0.5 * fisher
                    fisherValues.add(fisher)
                }
                when {
                    fisherValues.last() < -1.1 && fisherValues.last() > fisherValues[fisherValues.lastIndex - 1] &&
                        last.close > last.open ->
                        up(78, "Fisher Reversal: المذبذب دون -1.1 وينعطف إلى أعلى.")
                    fisherValues.last() > 1.1 && fisherValues.last() < fisherValues[fisherValues.lastIndex - 1] &&
                        last.close < last.open ->
                        down(78, "Fisher Reversal: المذبذب فوق +1.1 وينعطف إلى أسفل.")
                    else -> null
                }
            }

            IndependentRule.RSI_FAILURE_SWING -> {
                val values = rsiSeries(closes, 14).takeLast(7)
                when {
                    values[0] < 30.0 && values[1] > 30.0 && values[2] > values[0] &&
                        values[6] > values[1] && last.close > last.open ->
                        up(80, "RSI Failure Swing: قاع أعلى بعد الخروج من التشبع ثم تجاوز قمة RSI السابقة.")
                    values[0] > 70.0 && values[1] < 70.0 && values[2] < values[0] &&
                        values[6] < values[1] && last.close < last.open ->
                        down(80, "RSI Failure Swing: قمة أدنى بعد الخروج من التشبع ثم كسر قاع RSI السابق.")
                    else -> null
                }
            }

            IndependentRule.REGRESSION_RESIDUAL_REVERSION -> {
                val sample = closes.takeLast(20)
                val slope = regressionSlope(sample)
                val meanX = (sample.indices).average()
                val meanY = sample.average()
                val fitted = meanY + slope * (sample.lastIndex - meanX)
                val residual = sample.last() - fitted
                when {
                    residual < -1.15 * currentAtr && last.close > last.open ->
                        up(77, "Regression Residual: السعر أدنى خط الانحدار بأكثر من 1.15 ATR مع ارتداد.")
                    residual > 1.15 * currentAtr && last.close < last.open ->
                        down(77, "Regression Residual: السعر أعلى خط الانحدار بأكثر من 1.15 ATR مع رفض.")
                    else -> null
                }
            }

            IndependentRule.EFFICIENCY_FADE -> {
                val sample = closes.takeLast(11)
                val path = sample.zipWithNext().sumOf { abs(it.second - it.first) }
                val efficiency = abs(sample.last() - sample.first()) / path.coerceAtLeast(1e-8)
                val center = sma(closes, 20)
                when {
                    efficiency < 0.22 && last.close < center - 1.15 * currentAtr && last.close > last.open ->
                        up(77, "Efficiency Fade: كفاءة اتجاه منخفضة وسعر منحرف عن المتوسط ثم شمعة ارتداد.")
                    efficiency < 0.22 && last.close > center + 1.15 * currentAtr && last.close < last.open ->
                        down(77, "Efficiency Fade: كفاءة اتجاه منخفضة وسعر مرتفع عن المتوسط ثم شمعة رفض.")
                    else -> null
                }
            }

            IndependentRule.NR4_BREAKOUT -> {
                val priorFour = bars.dropLast(1).takeLast(4)
                val priorMinRange = priorFour.minOf { it.high - it.low }
                val avgPriorRange = priorFour.map { it.high - it.low }.average()
                when {
                    priorMinRange <= currentAtr * 0.42 && avgPriorRange <= currentAtr * 0.70 &&
                        last.close > priorFour.maxOf { it.high } && body >= 0.48 && position >= 0.70 ->
                        up(81, "NR4: انكماش أربع شموع ثم إغلاق فوق نطاق الانكماش.")
                    priorMinRange <= currentAtr * 0.42 && avgPriorRange <= currentAtr * 0.70 &&
                        last.close < priorFour.minOf { it.low } && body >= 0.48 && position <= 0.30 ->
                        down(81, "NR4: انكماش أربع شموع ثم إغلاق أسفل نطاق الانكماش.")
                    else -> null
                }
            }

            IndependentRule.ROLLING_OPENING_RANGE_BREAK -> {
                val sample = bars.takeLast(30)
                val opening = sample.take(10)
                val openingHigh = opening.maxOf { it.high }
                val openingLow = opening.minOf { it.low }
                val beforeLast = sample[sample.lastIndex - 1]
                when {
                    beforeLast.close <= openingHigh && last.close > openingHigh + currentAtr * 0.05 &&
                        body >= 0.42 && position >= 0.65 ->
                        up(80, "Rolling Opening Range: كسر صاعد لنطاق أول عشر شموع من نافذة الثلاثين.")
                    beforeLast.close >= openingLow && last.close < openingLow - currentAtr * 0.05 &&
                        body >= 0.42 && position <= 0.35 ->
                        down(80, "Rolling Opening Range: كسر هابط لنطاق أول عشر شموع من نافذة الثلاثين.")
                    else -> null
                }
            }

            IndependentRule.THREE_BAR_COMPRESSION_BREAK -> {
                val baseRange = bars.dropLast(1).takeLast(3).map { it.high - it.low }.average()
                val baseHigh = highestHigh(bars, 3, 1)
                val baseLow = lowestLow(bars, 3, 1)
                when {
                    baseRange < currentAtr * 0.58 && last.close > baseHigh + currentAtr * 0.04 &&
                        body >= 0.42 && position >= 0.67 ->
                        up(80, "Three-Bar Compression: ثلاث شموع ضيقة يتبعها إغلاق اختراق صاعد.")
                    baseRange < currentAtr * 0.58 && last.close < baseLow - currentAtr * 0.04 &&
                        body >= 0.42 && position <= 0.33 ->
                        down(80, "Three-Bar Compression: ثلاث شموع ضيقة يتبعها إغلاق اختراق هابط.")
                    else -> null
                }
            }

            IndependentRule.ATR_IMPULSE_BREAK -> {
                val bodySize = abs(last.close - last.open)
                when {
                    bodySize >= currentAtr * 0.95 && last.close > last.open &&
                        position >= 0.82 && last.close > high10 ->
                        up(82, "ATR Impulse: جسم يتجاوز 0.95 ATR مع إغلاق قرب القمة وكسر قمة عشر شموع.")
                    bodySize >= currentAtr * 0.95 && last.close < last.open &&
                        position <= 0.18 && last.close < low10 ->
                        down(82, "ATR Impulse: جسم يتجاوز 0.95 ATR مع إغلاق قرب القاع وكسر قاع عشر شموع.")
                    else -> null
                }
            }

            IndependentRule.TTM_SQUEEZE_RELEASE -> {
                val sample = closes.takeLast(20)
                val mean = sample.average()
                val bbWidth = 4.0 * standardDeviation(sample)
                val kcWidth = 3.0 * currentAtr
                val compressed = bbWidth < kcWidth
                val priorRangeHigh = highestHigh(bars, 8, 1)
                val priorRangeLow = lowestLow(bars, 8, 1)
                when {
                    compressed && last.close > priorRangeHigh && body >= 0.44 && position >= 0.68 ->
                        up(82, "TTM Squeeze: عرض Bollinger أقل من قناة Keltner ثم كسر صاعد.")
                    compressed && last.close < priorRangeLow && body >= 0.44 && position <= 0.32 ->
                        down(82, "TTM Squeeze: عرض Bollinger أقل من قناة Keltner ثم كسر هابط.")
                    else -> null
                }
            }

            IndependentRule.CLASSIC_PIVOT_BREAK -> {
                val sample = bars.dropLast(1).takeLast(15)
                val pivotHigh = sample.maxOf { it.high }
                val pivotLow = sample.minOf { it.low }
                val pivotClose = sample.last().close
                val p = (pivotHigh + pivotLow + pivotClose) / 3.0
                val r1 = 2.0 * p - pivotLow
                val s1 = 2.0 * p - pivotHigh
                when {
                    previous.close <= r1 && last.close > r1 + currentAtr * 0.03 && body >= 0.40 ->
                        up(80, "Classic Pivot: عبور وإغلاق فوق R1 المحسوب من نطاق الخمس عشرة شمعة السابقة.")
                    previous.close >= s1 && last.close < s1 - currentAtr * 0.03 && body >= 0.40 ->
                        down(80, "Classic Pivot: عبور وإغلاق أسفل S1 المحسوب من نطاق الخمس عشرة شمعة السابقة.")
                    else -> null
                }
            }

            IndependentRule.VHF_DONCHIAN_BREAK -> {
                val sample = closes.takeLast(20)
                val path = sample.zipWithNext().sumOf { abs(it.second - it.first) }
                val vhf = (sample.maxOrNull()!! - sample.minOrNull()!!) / path.coerceAtLeast(1e-8)
                when {
                    vhf > 0.43 && last.close > high10 && last.close > last.open && position > 0.68 ->
                        up(81, "VHF Channel Break: اتجاه فعّال مع إغلاق فوق قناة العشر شموع.")
                    vhf > 0.43 && last.close < low10 && last.close < last.open && position < 0.32 ->
                        down(81, "VHF Channel Break: اتجاه فعّال مع إغلاق تحت قناة العشر شموع.")
                    else -> null
                }
            }

            IndependentRule.DONCHIAN_10_BREAK -> {
                when {
                    last.close > high10 + currentAtr * 0.02 && last.close > last.open && position >= 0.62 ->
                        up(79, "Donchian 10: إغلاق أعلى قمة العشر شموع السابقة مع جسم صاعد.")
                    last.close < low10 - currentAtr * 0.02 && last.close < last.open && position <= 0.38 ->
                        down(79, "Donchian 10: إغلاق أدنى قاع العشر شموع السابقة مع جسم هابط.")
                    else -> null
                }
            }

            IndependentRule.CONFIRMED_FRACTAL_5_BREAK -> {
                val pivotIndex = lastIndex - 3
                val pivot = bars[pivotIndex]
                val isHigh = (pivotIndex - 2..pivotIndex + 2).all { it == pivotIndex || pivot.high > bars[it].high }
                val isLow = (pivotIndex - 2..pivotIndex + 2).all { it == pivotIndex || pivot.low < bars[it].low }
                when {
                    isHigh && last.close > pivot.high + currentAtr * 0.02 ->
                        up(82, "Five-Bar Fractal: كسر قمة محورية تأكدت بشمعتين على اليمين واليسار.")
                    isLow && last.close < pivot.low - currentAtr * 0.02 ->
                        down(82, "Five-Bar Fractal: كسر قاع محوري تأكدت بشمعتين على اليمين واليسار.")
                    else -> null
                }
            }

            IndependentRule.OUTSIDE_BAR_EXPANSION -> {
                val expanded = last.high > previous.high && last.low < previous.low &&
                    (last.high - last.low) >= currentAtr * 1.20
                when {
                    expanded && last.close > last.open && body >= 0.52 && position >= 0.78 ->
                        up(80, "Outside Bar: نطاق يبتلع الشمعة السابقة ويتسع مع إغلاق قرب القمة.")
                    expanded && last.close < last.open && body >= 0.52 && position <= 0.22 ->
                        down(80, "Outside Bar: نطاق يبتلع الشمعة السابقة ويتسع مع إغلاق قرب القاع.")
                    else -> null
                }
            }

            IndependentRule.HARAMI_TURN -> {
                val priorBodyHigh = max(previous.open, previous.close)
                val priorBodyLow = min(previous.open, previous.close)
                val contained = max(last.open, last.close) <= priorBodyHigh &&
                    min(last.open, last.close) >= priorBodyLow
                val atLow = last.low <= lowestLow(bars, 10, 1) + currentAtr * 0.20
                val atHigh = last.high >= highestHigh(bars, 10, 1) - currentAtr * 0.20
                when {
                    previous.close < previous.open && last.close > last.open &&
                        contained && atLow && last.bodyRatio() <= 0.55 ->
                        up(78, "Harami: جسم صاعد صغير داخل جسم هابط سابق عند قاع قريب.")
                    previous.close > previous.open && last.close < last.open &&
                        contained && atHigh && last.bodyRatio() <= 0.55 ->
                        down(78, "Harami: جسم هابط صغير داخل جسم صاعد سابق عند قمة قريبة.")
                    else -> null
                }
            }

            IndependentRule.PIERCING_DARK_CLOUD -> {
                val priorMid = (previous.open + previous.close) / 2.0
                when {
                    previous.close < previous.open && last.close > last.open &&
                        last.open <= previous.close + currentAtr * 0.10 &&
                        last.close > priorMid && last.close < previous.open ->
                        up(80, "Piercing Line: شمعة صاعدة تستعيد أكثر من نصف جسم الشمعة الهابطة.")
                    previous.close > previous.open && last.close < last.open &&
                        last.open >= previous.close - currentAtr * 0.10 &&
                        last.close < priorMid && last.close > previous.open ->
                        down(80, "Dark Cloud Cover: شمعة هابطة تهبط بأكثر من نصف جسم الشمعة الصاعدة.")
                    else -> null
                }
            }

            IndependentRule.INVERTED_HAMMER_HANGING_MAN -> {
                val atLow = last.low <= lowestLow(bars, 10, 1) + currentAtr * 0.20
                val atHigh = last.high >= highestHigh(bars, 10, 1) - currentAtr * 0.20
                when {
                    atLow && last.bodyRatio() <= 0.34 && last.upperWickRatio() >= 0.55 &&
                        last.close >= last.open ->
                        up(78, "Inverted Hammer: ظل علوي طويل وجسم صغير عند قاع نطاق حديث.")
                    atHigh && last.bodyRatio() <= 0.34 && last.lowerWickRatio() >= 0.55 &&
                        last.close <= last.open ->
                        down(78, "Hanging Man: ظل سفلي طويل وجسم صغير عند قمة نطاق حديث.")
                    else -> null
                }
            }

            IndependentRule.DRAGONFLY_GRAVESTONE -> {
                val doji = last.bodyRatio() <= 0.12
                val atLow = last.low <= lowestLow(bars, 10, 1) + currentAtr * 0.15
                val atHigh = last.high >= highestHigh(bars, 10, 1) - currentAtr * 0.15
                when {
                    doji && atLow && last.lowerWickRatio() >= 0.68 && position >= 0.55 ->
                        up(78, "Dragonfly Doji: جسم شبه منعدم وظل سفلي مهيمن عند قاع قريب.")
                    doji && atHigh && last.upperWickRatio() >= 0.68 && position <= 0.45 ->
                        down(78, "Gravestone Doji: جسم شبه منعدم وظل علوي مهيمن عند قمة قريبة.")
                    else -> null
                }
            }

            IndependentRule.KICKER_REVERSAL -> {
                val priorHighBody = max(previous.open, previous.close)
                val priorLowBody = min(previous.open, previous.close)
                when {
                    previous.close < previous.open && last.close > last.open &&
                        last.open >= priorHighBody && body >= 0.55 ->
                        up(81, "Kicker: انقلاب كامل إلى شمعة صاعدة مع افتتاح أعلى جسم الشمعة السابقة.")
                    previous.close > previous.open && last.close < last.open &&
                        last.open <= priorLowBody && body >= 0.55 ->
                        down(81, "Kicker: انقلاب كامل إلى شمعة هابطة مع افتتاح أدنى جسم الشمعة السابقة.")
                    else -> null
                }
            }

            IndependentRule.KEY_REVERSAL -> {
                val priorLow = lowestLow(bars, 6, 1)
                val priorHigh = highestHigh(bars, 6, 1)
                when {
                    last.low < priorLow - currentAtr * 0.06 && last.close > previous.close &&
                        body >= 0.45 && position >= 0.72 ->
                        up(81, "Key Reversal: قاع أدنى جديد يعقبه استرداد قوي وإغلاق قرب القمة.")
                    last.high > priorHigh + currentAtr * 0.06 && last.close < previous.close &&
                        body >= 0.45 && position <= 0.28 ->
                        down(81, "Key Reversal: قمة أعلى جديدة يعقبها رفض قوي وإغلاق قرب القاع.")
                    else -> null
                }
            }

            IndependentRule.TWO_B_REVERSAL -> {
                val priorHigh = highestHigh(bars, 12, 1)
                val priorLow = lowestLow(bars, 12, 1)
                when {
                    last.high > priorHigh + currentAtr * 0.04 &&
                        last.close < priorHigh - currentAtr * 0.06 && upWick >= 0.24 ->
                        down(81, "2B Reversal: تجاوز قمة مرجعية ثم فشل الإغلاق والعودة أسفلها.")
                    last.low < priorLow - currentAtr * 0.04 &&
                        last.close > priorLow + currentAtr * 0.06 && downWick >= 0.24 ->
                        up(81, "2B Reversal: كسر قاع مرجعي ثم فشل الاستمرار والعودة فوقه.")
                    else -> null
                }
            }

            IndependentRule.RAILROAD_TRACKS -> {
                val priorBody = abs(previous.close - previous.open)
                val currentBody = abs(last.close - last.open)
                val similarBodies = priorBody > 0.0 && currentBody / priorBody in 0.75..1.30
                val atLow = previous.low <= lowestLow(bars, 9, 2) + currentAtr * 0.20
                val atHigh = previous.high >= highestHigh(bars, 9, 2) - currentAtr * 0.20
                when {
                    previous.close < previous.open && last.close > last.open &&
                        similarBodies && previous.bodyRatio() >= 0.58 && body >= 0.58 && atLow ->
                        up(78, "Railroad Tracks: شمعتان طويلتان متعاكستان عند قاع نطاق قصير.")
                    previous.close > previous.open && last.close < last.open &&
                        similarBodies && previous.bodyRatio() >= 0.58 && body >= 0.58 && atHigh ->
                        down(78, "Railroad Tracks: شمعتان طويلتان متعاكستان عند قمة نطاق قصير.")
                    else -> null
                }
            }

            IndependentRule.THREE_LINE_STRIKE -> {
                val prior = bars.takeLast(4).dropLast(1)
                val first = prior.first()
                val threeUp = prior.all { it.close > it.open } &&
                    prior.zipWithNext().all { it.second.close > it.first.close }
                val threeDown = prior.all { it.close < it.open } &&
                    prior.zipWithNext().all { it.second.close < it.first.close }
                when {
                    threeUp && last.close < last.open && last.open >= prior.last().close - currentAtr * 0.10 &&
                        last.close < first.open && body >= 0.55 ->
                        down(82, "Three-Line Strike: شمعة هابطة كبيرة تلغي تسلسل ثلاث شموع صاعدة.")
                    threeDown && last.close > last.open && last.open <= prior.last().close + currentAtr * 0.10 &&
                        last.close > first.open && body >= 0.55 ->
                        up(82, "Three-Line Strike: شمعة صاعدة كبيرة تلغي تسلسل ثلاث شموع هابطة.")
                    else -> null
                }
            }

            IndependentRule.EXHAUSTION_DECELERATION -> {
                val sample = bars.takeLast(5)
                val run = sample.take(4)
                val sizes = run.map { abs(it.close - it.open) }
                val shrinking = sizes.zipWithNext().all { it.second < it.first }
                val highsRising = run.zipWithNext().all { it.second.high > it.first.high }
                val lowsFalling = run.zipWithNext().all { it.second.low < it.first.low }
                when {
                    run.all { it.close > it.open } && shrinking && highsRising &&
                        last.close < last.open && last.close < (run.last().open + run.last().close) / 2.0 ->
                        down(80, "Exhaustion: أربعة أجسام صاعدة تتناقص قبل شمعة رفض هابطة.")
                    run.all { it.close < it.open } && shrinking && lowsFalling &&
                        last.close > last.open && last.close > (run.last().open + run.last().close) / 2.0 ->
                        up(80, "Exhaustion: أربعة أجسام هابطة تتناقص قبل شمعة ارتداد صاعدة.")
                    else -> null
                }
            }

            IndependentRule.CMO_ZERO_CROSS -> {
                fun cmo(values: List<Double>, period: Int): Double {
                    val changes = values.zipWithNext { a, b -> b - a }.takeLast(period)
                    val gains = changes.filter { it > 0.0 }.sum()
                    val losses = changes.filter { it < 0.0 }.sumOf { abs(it) }
                    return 100.0 * (gains - losses) / (gains + losses).coerceAtLeast(1e-8)
                }
                val now = cmo(closes, 14)
                val prior = cmo(closes.dropLast(1), 14)
                when {
                    prior <= 0.0 && now > 0.0 && last.close > last.open ->
                        up(79, "CMO: عبور خط الزخم من السالب إلى الموجب.")
                    prior >= 0.0 && now < 0.0 && last.close < last.open ->
                        down(79, "CMO: عبور خط الزخم من الموجب إلى السالب.")
                    else -> null
                }
            }

            IndependentRule.TSI_SIGNAL_CROSS -> {
                val momentum = closes.indices.map { i -> if (i == 0) 0.0 else closes[i] - closes[i - 1] }
                val absMomentum = momentum.map { abs(it) }
                val smoothOne = ema(momentum, 25)
                val smoothTwo = ema(smoothOne, 13)
                val absOne = ema(absMomentum, 25)
                val absTwo = ema(absOne, 13)
                val tsi = smoothTwo.indices.map { 100.0 * smoothTwo[it] / absTwo[it].coerceAtLeast(1e-8) }
                val signalLine = ema(tsi, 7)
                when {
                    tsi[lastIndex] > signalLine[lastIndex] && tsi[lastIndex - 1] <= signalLine[lastIndex - 1] ->
                        up(80, "TSI: تقاطع موجب لخط الزخم المزدوج فوق خط الإشارة.")
                    tsi[lastIndex] < signalLine[lastIndex] && tsi[lastIndex - 1] >= signalLine[lastIndex - 1] ->
                        down(80, "TSI: تقاطع سالب لخط الزخم المزدوج تحت خط الإشارة.")
                    else -> null
                }
            }

            IndependentRule.ULTIMATE_OSC_MOMENTUM -> {
                fun ultimate(period: Int): Double {
                    val start = (lastIndex - period + 1).coerceAtLeast(1)
                    var buying = 0.0
                    var trueRange = 0.0
                    for (i in start..lastIndex) {
                        val priorClose = bars[i - 1].close
                        buying += bars[i].close - min(bars[i].low, priorClose)
                        trueRange += max(bars[i].high, priorClose) - min(bars[i].low, priorClose)
                    }
                    return buying / trueRange.coerceAtLeast(1e-8)
                }
                val uo = 100.0 * (4.0 * ultimate(7) + 2.0 * ultimate(14) + ultimate(28)) / 7.0
                when {
                    uo >= 52.0 && last.close > last.open && slopeUp ->
                        up(78, "Ultimate Oscillator: ضغط شراء متعدد الفترات فوق منطقة التوازن.")
                    uo <= 48.0 && last.close < last.open && slopeDown ->
                        down(78, "Ultimate Oscillator: ضغط بيع متعدد الفترات أسفل منطقة التوازن.")
                    else -> null
                }
            }

            IndependentRule.RVI_SIGNAL_CROSS -> {
                fun rvi(index: Int): Double {
                    val start = (index - 3).coerceAtLeast(0)
                    val sample = bars.subList(start, index + 1)
                    val numerator = sample.sumOf { it.close - it.open }
                    val denominator = sample.sumOf { it.high - it.low }
                    return numerator / denominator.coerceAtLeast(1e-8)
                }
                val values = (lastIndex - 4..lastIndex).map { rvi(it) }
                val signalLine = values.take(4).average()
                when {
                    values.last() > signalLine && values[values.lastIndex - 1] <= signalLine &&
                        last.close > last.open ->
                        up(78, "RVI: تقاطع الزخم النسبي الصاعد فوق متوسطه القصير.")
                    values.last() < signalLine && values[values.lastIndex - 1] >= signalLine &&
                        last.close < last.open ->
                        down(78, "RVI: تقاطع الزخم النسبي الهابط تحت متوسطه القصير.")
                    else -> null
                }
            }

            IndependentRule.PPO_SIGNAL_CROSS -> {
                val fastEma = ema(closes, 12)
                val slowEma = ema(closes, 26)
                val ppo = closes.indices.map { i ->
                    100.0 * (fastEma[i] - slowEma[i]) / abs(slowEma[i]).coerceAtLeast(1e-8)
                }
                val ppoSignal = ema(ppo, 9)
                when {
                    ppo[lastIndex] > ppoSignal[lastIndex] && ppo[lastIndex - 1] <= ppoSignal[lastIndex - 1] ->
                        up(79, "PPO: تقاطع خط التغير النسبي فوق خط الإشارة.")
                    ppo[lastIndex] < ppoSignal[lastIndex] && ppo[lastIndex - 1] >= ppoSignal[lastIndex - 1] ->
                        down(79, "PPO: تقاطع خط التغير النسبي تحت خط الإشارة.")
                    else -> null
                }
            }

            IndependentRule.DPO_MOMENTUM -> {
                fun dpo(shift: Int): Double {
                    val index = (lastIndex - 10 - shift).coerceAtLeast(19)
                    val mean = closes.subList(index - 19, index + 1).average()
                    return closes[index] - mean
                }
                val now = dpo(0)
                val prior = dpo(1)
                when {
                    prior <= 0.0 && now > 0.0 -> up(78, "DPO Momentum: عبور موجب للمذبذب من خط الصفر.")
                    prior >= 0.0 && now < 0.0 -> down(78, "DPO Momentum: عبور سالب للمذبذب من خط الصفر.")
                    else -> null
                }
            }

            IndependentRule.ELDER_IMPULSE -> {
                val e13 = ema(closes, 13)
                val histogram = macdHistogram(closes)
                when {
                    e13[lastIndex] > e13[lastIndex - 1] &&
                        histogram[lastIndex] > histogram[lastIndex - 1] && histogram.last() > 0.0 ->
                        up(81, "Elder Impulse: EMA13 يرتفع ومخطط MACD يتسارع فوق الصفر.")
                    e13[lastIndex] < e13[lastIndex - 1] &&
                        histogram[lastIndex] < histogram[lastIndex - 1] && histogram.last() < 0.0 ->
                        down(81, "Elder Impulse: EMA13 ينخفض ومخطط MACD يتسارع تحت الصفر.")
                    else -> null
                }
            }

            IndependentRule.FISHER_ZERO_CROSS -> {
                val sample = bars.takeLast(20)
                var value = 0.0
                var fisher = 0.0
                val values = mutableListOf<Double>()
                sample.forEachIndexed { index, candle ->
                    val sub = sample.take(index + 1)
                    val high = sub.maxOf { it.high }
                    val low = sub.minOf { it.low }
                    val raw = (2.0 * ((candle.high + candle.low) / 2.0 - low) /
                        (high - low).coerceAtLeast(1e-8) - 1.0)
                    value = (0.33 * raw + 0.67 * value).coerceIn(-0.999, 0.999)
                    fisher = 0.5 * kotlin.math.ln((1.0 + value) / (1.0 - value)) + 0.5 * fisher
                    values.add(fisher)
                }
                when {
                    values.last() > 0.0 && values[values.lastIndex - 1] <= 0.0 ->
                        up(78, "Fisher: عبور المذبذب المحوّل فوق الصفر.")
                    values.last() < 0.0 && values[values.lastIndex - 1] >= 0.0 ->
                        down(78, "Fisher: عبور المذبذب المحوّل تحت الصفر.")
                    else -> null
                }
            }

            IndependentRule.ROC_ACCELERATION -> {
                val rocNow = roc(closes, 5)
                val rocPrior = roc(closes.dropLast(1), 5)
                when {
                    rocNow > 0.10 && rocNow > rocPrior && last.close > last.open ->
                        up(80, "ROC Acceleration: معدل التغير موجب ويتسارع.")
                    rocNow < -0.10 && rocNow < rocPrior && last.close < last.open ->
                        down(80, "ROC Acceleration: معدل التغير سالب ويتسارع.")
                    else -> null
                }
            }

            IndependentRule.CHOPPY_CHANNEL_BREAK -> {
                val period = 14
                val start = (lastIndex - period + 1).coerceAtLeast(1)
                val trSum = (start..lastIndex).sumOf { i ->
                    val c = bars[i]
                    val priorClose = bars[i - 1].close
                    max(c.high - c.low, max(abs(c.high - priorClose), abs(c.low - priorClose)))
                }
                val high = highestHigh(bars, period)
                val low = lowestLow(bars, period)
                val chop = 100.0 * kotlin.math.ln(trSum / (high - low).coerceAtLeast(1e-8)) /
                    kotlin.math.ln(period.toDouble())
                val priorHigh = highestHigh(bars, 5, 1)
                val priorLow = lowestLow(bars, 5, 1)
                when {
                    chop < 38.2 && last.close > priorHigh && body >= 0.40 ->
                        up(80, "Choppiness: مؤشر دون 38.2 مع كسر القناة القصيرة صعوداً.")
                    chop < 38.2 && last.close < priorLow && body >= 0.40 ->
                        down(80, "Choppiness: مؤشر دون 38.2 مع كسر القناة القصيرة هبوطاً.")
                    else -> null
                }
            }

        }
    }

    private data class SupertrendState(val line: Double, val bullish: Boolean)

    private fun supertrend(
        bars: List<VisualCandle>,
        period: Int,
        multiplier: Double
    ): SupertrendState = supertrendSeries(bars, period, multiplier).last()

    private fun supertrendSeries(
        bars: List<VisualCandle>,
        period: Int,
        multiplier: Double
    ): List<SupertrendState> {
        val atrSeries = MutableList(bars.size) { 0.0 }
        for (index in bars.indices) {
            val start = (index - period + 1).coerceAtLeast(1)
            atrSeries[index] = if (index == 0) bars[index].high - bars[index].low else
                (start..index).map { i ->
                    val c = bars[i]
                    val priorClose = bars[i - 1].close
                    max(c.high - c.low, max(abs(c.high - priorClose), abs(c.low - priorClose)))
                }.average()
        }
        val finalUpper = MutableList(bars.size) { 0.0 }
        val finalLower = MutableList(bars.size) { 0.0 }
        val states = ArrayList<SupertrendState>(bars.size)
        var bullish = true
        for (index in bars.indices) {
            val midpoint = (bars[index].high + bars[index].low) / 2.0
            val basicUpper = midpoint + multiplier * atrSeries[index]
            val basicLower = midpoint - multiplier * atrSeries[index]
            if (index == 0) {
                finalUpper[index] = basicUpper
                finalLower[index] = basicLower
            } else {
                finalUpper[index] = if (basicUpper < finalUpper[index - 1] ||
                    bars[index - 1].close > finalUpper[index - 1]
                ) basicUpper else finalUpper[index - 1]
                finalLower[index] = if (basicLower > finalLower[index - 1] ||
                    bars[index - 1].close < finalLower[index - 1]
                ) basicLower else finalLower[index - 1]
                if (bullish && bars[index].close < finalLower[index]) bullish = false
                else if (!bullish && bars[index].close > finalUpper[index]) bullish = true
            }
            states += SupertrendState(
                if (bullish) finalLower[index] else finalUpper[index],
                bullish
            )
        }
        return states
    }

    private data class ParabolicSarState(val value: Double, val bullish: Boolean)

    private fun parabolicSar(
        bars: List<VisualCandle>,
        step: Double,
        maximum: Double
    ): ParabolicSarState {
        var bullish = bars[1].close >= bars[0].close
        var sar = if (bullish) min(bars[0].low, bars[1].low) else max(bars[0].high, bars[1].high)
        var extreme = if (bullish) max(bars[0].high, bars[1].high) else min(bars[0].low, bars[1].low)
        var acceleration = step
        for (index in 2 until bars.size) {
            val priorSar = sar
            sar += acceleration * (extreme - sar)
            if (bullish) {
                sar = min(sar, min(bars[index - 1].low, bars[index - 2].low))
                if (bars[index].low < sar) {
                    bullish = false
                    sar = extreme
                    extreme = bars[index].low
                    acceleration = step
                } else if (bars[index].high > extreme) {
                    extreme = bars[index].high
                    acceleration = min(maximum, acceleration + step)
                }
            } else {
                sar = max(sar, max(bars[index - 1].high, bars[index - 2].high))
                if (bars[index].high > sar) {
                    bullish = true
                    sar = extreme
                    extreme = bars[index].high
                    acceleration = step
                } else if (bars[index].low < extreme) {
                    extreme = bars[index].low
                    acceleration = min(maximum, acceleration + step)
                }
            }
            if (!sar.isFinite()) sar = priorSar
        }
        return ParabolicSarState(sar, bullish)
    }

    private data class BandSet(val middle: Double, val upper: Double, val lower: Double)

    private fun bands(bars: List<VisualCandle>, period: Int): BandSet {
        val sample = bars.takeLast(period).map { it.close }
        val mean = sample.average()
        val deviation = standardDeviation(sample)
        return BandSet(mean, mean + deviation * 2.0, mean - deviation * 2.0)
    }

    private fun atr(bars: List<VisualCandle>, period: Int): Double {
        val start = (bars.lastIndex - period + 1).coerceAtLeast(1)
        return (start..bars.lastIndex).map { index ->
            val current = bars[index]
            val previousClose = bars[index - 1].close
            max(current.high - current.low, max(abs(current.high - previousClose), abs(current.low - previousClose)))
        }.average().takeIf { it.isFinite() } ?: 0.0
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

    private fun sma(values: List<Double>, period: Int): Double =
        values.takeLast(period).average()

    private fun highestHigh(bars: List<VisualCandle>, period: Int, excludeLast: Int = 0): Double {
        val end = (bars.size - excludeLast).coerceAtLeast(1)
        val start = (end - period).coerceAtLeast(0)
        return bars.subList(start, end).maxOf { it.high }
    }

    private fun lowestLow(bars: List<VisualCandle>, period: Int, excludeLast: Int = 0): Double {
        val end = (bars.size - excludeLast).coerceAtLeast(1)
        val start = (end - period).coerceAtLeast(0)
        return bars.subList(start, end).minOf { it.low }
    }

    private fun standardDeviation(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val mean = values.average()
        return sqrt(values.sumOf { (it - mean) * (it - mean) } / values.size)
    }

    private fun rsi(values: List<Double>, period: Int): Double {
        if (values.size < period + 1) return 50.0
        val changes = values.zipWithNext { a, b -> b - a }.takeLast(period)
        val gains = changes.filter { it > 0.0 }.sum() / period
        val losses = changes.filter { it < 0.0 }.sumOf { abs(it) } / period
        if (losses <= 1e-10) return if (gains <= 1e-10) 50.0 else 100.0
        val rs = gains / losses
        return 100.0 - 100.0 / (1.0 + rs)
    }

    private fun rsiSeries(values: List<Double>, period: Int): List<Double> =
        values.indices.map { index ->
            if (index < period) 50.0 else rsi(values.take(index + 1), period)
        }

    private fun stochasticK(bars: List<VisualCandle>, period: Int): Double {
        val high = highestHigh(bars, period)
        val low = lowestLow(bars, period)
        return ((bars.last().close - low) / (high - low).coerceAtLeast(1e-8) * 100.0).coerceIn(0.0, 100.0)
    }

    private fun stochasticD(bars: List<VisualCandle>, period: Int, smoothing: Int): Double {
        val values = (0 until smoothing).map { offset ->
            stochasticK(bars.dropLast(offset).ifEmpty { bars }, period)
        }
        return values.average()
    }

    private fun williamsR(bars: List<VisualCandle>, period: Int): Double {
        val high = highestHigh(bars, period)
        val low = lowestLow(bars, period)
        return -100.0 * (high - bars.last().close) / (high - low).coerceAtLeast(1e-8)
    }

    private fun cci(bars: List<VisualCandle>, period: Int): Double {
        val typical = bars.takeLast(period).map { (it.high + it.low + it.close) / 3.0 }
        val mean = typical.average()
        val deviation = typical.map { abs(it - mean) }.average()
        val current = typical.last()
        return (current - mean) / (0.015 * deviation).coerceAtLeast(1e-8)
    }

    private fun macdLine(values: List<Double>): Double {
        val fast = ema(values, 12).last()
        val slow = ema(values, 26).last()
        return fast - slow
    }

    private fun macdHistogram(values: List<Double>): List<Double> {
        val fast = ema(values, 12)
        val slow = ema(values, 26)
        val line = values.indices.map { fast[it] - slow[it] }
        val signal = ema(line, 9)
        return line.indices.map { line[it] - signal[it] }
    }

    private fun directionalMovement(bars: List<VisualCandle>, period: Int): Triple<Double, Double, Double> {
        fun window(end: Int): Triple<Double, Double, Double> {
            val start = (end - period + 1).coerceAtLeast(1)
            var plus = 0.0
            var minus = 0.0
            var tr = 0.0
            for (index in start..end) {
                val current = bars[index]
                val previous = bars[index - 1]
                val upMove = current.high - previous.high
                val downMove = previous.low - current.low
                if (upMove > downMove && upMove > 0.0) plus += upMove
                if (downMove > upMove && downMove > 0.0) minus += downMove
                tr += max(current.high - current.low, max(abs(current.high - previous.close), abs(current.low - previous.close)))
            }
            val plusDi = 100.0 * plus / tr.coerceAtLeast(1e-8)
            val minusDi = 100.0 * minus / tr.coerceAtLeast(1e-8)
            val dx = 100.0 * abs(plusDi - minusDi) / (plusDi + minusDi).coerceAtLeast(1e-8)
            return Triple(plusDi, minusDi, dx)
        }
        val current = window(bars.lastIndex)
        val adxStart = (bars.lastIndex - period + 1).coerceAtLeast(period)
        val adx = (adxStart..bars.lastIndex).map { window(it).third }.average()
        return Triple(current.first, current.second, adx)
    }

    private fun wma(values: List<Double>, period: Int): Double {
        val sample = values.takeLast(period)
        val denominator = (1..sample.size).sum().toDouble()
        return sample.mapIndexed { index, value -> value * (index + 1) }.sum() / denominator.coerceAtLeast(1.0)
    }

    private fun hull(values: List<Double>, period: Int): Double {
        val half = (period / 2).coerceAtLeast(1)
        val root = sqrt(period.toDouble()).toInt().coerceAtLeast(1)
        val series = (0 until root).map { offset ->
            val end = values.size - offset
            val slice = values.take(end)
            2.0 * wma(slice, half) - wma(slice, period)
        }.reversed()
        return wma(series, root)
    }

    private fun kamaSeries(values: List<Double>, period: Int): List<Double> {
        if (values.isEmpty()) return emptyList()
        val result = MutableList(values.size) { values.first() }
        if (values.size <= period) {
            values.forEachIndexed { index, value -> result[index] = value }
            return result
        }
        val fast = 2.0 / 3.0
        val slow = 2.0 / 31.0
        var current = values[period - 1]
        for (index in period until values.size) {
            val change = abs(values[index] - values[index - period])
            val volatility = (index - period + 1..index)
                .sumOf { abs(values[it] - values[it - 1]) }
            val efficiency = change / volatility.coerceAtLeast(1e-8)
            val smoothing = (efficiency * (fast - slow) + slow).let { it * it }
            current += smoothing * (values[index] - current)
            result[index] = current
        }
        for (index in 1 until period) result[index] = values[index]
        return result
    }

    private fun regressionSlope(values: List<Double>): Double {
        val n = values.size.toDouble()
        val meanX = (values.indices).average()
        val meanY = values.average()
        var numerator = 0.0
        var denominator = 0.0
        for (index in values.indices) {
            numerator += (index - meanX) * (values[index] - meanY)
            denominator += (index - meanX) * (index - meanX)
        }
        return numerator / denominator.coerceAtLeast(1e-8)
    }

    private fun roc(values: List<Double>, period: Int): Double {
        val prior = values[(values.lastIndex - period).coerceAtLeast(0)]
        return (values.last() - prior) / abs(prior).coerceAtLeast(1e-8) * 100.0
    }

    private fun heikinAshiDirections(bars: List<VisualCandle>): List<Int> {
        val result = ArrayList<Int>(bars.size)
        var haOpen = (bars.first().open + bars.first().close) / 2.0
        var haClose = (bars.first().open + bars.first().high + bars.first().low + bars.first().close) / 4.0
        result.add(if (haClose >= haOpen) 1 else -1)
        for (bar in bars.drop(1)) {
            val currentClose = (bar.open + bar.high + bar.low + bar.close) / 4.0
            val currentOpen = (haOpen + haClose) / 2.0
            haOpen = currentOpen
            haClose = currentClose
            result.add(if (haClose >= haOpen) 1 else -1)
        }
        return result
    }
}

private fun VisualCandle.bodyRatio(): Double =
    abs(close - open) / (high - low).coerceAtLeast(1e-8)

private fun VisualCandle.closePosition(): Double =
    ((close - low) / (high - low).coerceAtLeast(1e-8)).coerceIn(0.0, 1.0)

private fun VisualCandle.upperWickRatio(): Double =
    (high - max(open, close)) / (high - low).coerceAtLeast(1e-8)

private fun VisualCandle.lowerWickRatio(): Double =
    (min(open, close) - low) / (high - low).coerceAtLeast(1e-8)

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
    FRACTAL_BREAKOUT, BODY_EXPANSION_SEQUENCE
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
        diagnosticBase: IndicatorDecision
    ): IndicatorDecision = IndependentStrategyMath.evaluate(this, closed, forming, diagnosticBase)
}

object IndependentStrategyPack50 {
    val engines: List<StandaloneM1Strategy> = listOf(
        engine("T01", "Donchian Trend Continuation", IndependentStrategyFamily.TREND, IndependentRule.DONCHIAN_TREND, 40),
        engine("T02", "Supertrend ATR Continuation", IndependentStrategyFamily.TREND, IndependentRule.SUPERTREND_CONTINUATION, 40),
        engine("T03", "Ichimoku Kumo Continuation", IndependentStrategyFamily.TREND, IndependentRule.ICHIMOKU_CLOUD, 55),
        engine("T04", "ADX / DMI Directional Trend", IndependentStrategyFamily.TREND, IndependentRule.ADX_DMI, 40),
        engine("T05", "MACD Zero-Line Continuation", IndependentStrategyFamily.TREND, IndependentRule.MACD_ZERO_LINE, 40),
        engine("T06", "Parabolic SAR Continuation", IndependentStrategyFamily.TREND, IndependentRule.PARABOLIC_SAR, 40),
        engine("T07", "Hull Moving Average Pullback", IndependentStrategyFamily.TREND, IndependentRule.HULL_PULLBACK, 40),
        engine("T08", "Kaufman Adaptive MA Trend", IndependentStrategyFamily.TREND, IndependentRule.KAMA_TREND, 40),
        engine("T09", "Linear Regression Slope Trend", IndependentStrategyFamily.TREND, IndependentRule.LINEAR_REGRESSION, 40),
        engine("T10", "Keltner Channel Pullback", IndependentStrategyFamily.TREND, IndependentRule.KELTNER_PULLBACK, 40),

        engine("R01", "RSI(2) Extreme Reversion", IndependentStrategyFamily.RANGE, IndependentRule.RSI2_REVERSION, 40),
        engine("R02", "Stochastic K/D Re-entry", IndependentStrategyFamily.RANGE, IndependentRule.STOCHASTIC_REENTRY, 40),
        engine("R03", "Williams %R Re-entry", IndependentStrategyFamily.RANGE, IndependentRule.WILLIAMS_REENTRY, 40),
        engine("R04", "CCI ±100 Re-entry", IndependentStrategyFamily.RANGE, IndependentRule.CCI_REENTRY, 40),
        engine("R05", "Z-Score Mean Reversion", IndependentStrategyFamily.RANGE, IndependentRule.ZSCORE_REVERSION, 40),
        engine("R06", "ATR Envelope Rejection", IndependentStrategyFamily.RANGE, IndependentRule.ATR_ENVELOPE, 40),
        engine("R07", "Classic Pivot Rejection", IndependentStrategyFamily.RANGE, IndependentRule.PIVOT_REJECTION, 40),
        engine("R08", "Donchian Midline Reversion", IndependentStrategyFamily.RANGE, IndependentRule.DONCHIAN_MIDLINE, 40),
        engine("R09", "Bollinger %B Re-entry", IndependentStrategyFamily.RANGE, IndependentRule.BB_PERCENT_B, 40),
        engine("R10", "Range-Edge Wick Rejection", IndependentStrategyFamily.RANGE, IndependentRule.RANGE_WICK_REJECTION, 40),

        engine("B01", "NR7 Range Expansion", IndependentStrategyFamily.BREAKOUT, IndependentRule.NR7_EXPANSION, 40),
        engine("B02", "Bollinger Squeeze Release", IndependentStrategyFamily.BREAKOUT, IndependentRule.BB_SQUEEZE_RELEASE, 40),
        engine("B03", "Keltner Squeeze Release", IndependentStrategyFamily.BREAKOUT, IndependentRule.KELTNER_SQUEEZE, 40),
        engine("B04", "Inside-Bar Breakout", IndependentStrategyFamily.BREAKOUT, IndependentRule.INSIDE_BAR_BREAKOUT, 40),
        engine("B05", "Micro-Triangle Breakout", IndependentStrategyFamily.BREAKOUT, IndependentRule.TRIANGLE_BREAKOUT, 40),
        engine("B06", "Six-Bar Compression Breakout", IndependentStrategyFamily.BREAKOUT, IndependentRule.COMPRESSION_BREAKOUT, 40),
        engine("B07", "Donchian 20-Bar Breakout", IndependentStrategyFamily.BREAKOUT, IndependentRule.DONCHIAN_BREAKOUT, 40),
        engine("B08", "ATR Expansion Breakout", IndependentStrategyFamily.BREAKOUT, IndependentRule.ATR_EXPANSION, 40),
        engine("B09", "Swing High / Low Breakout", IndependentStrategyFamily.BREAKOUT, IndependentRule.SWING_BREAKOUT, 40),
        engine("B10", "Breakout Retest Continuation", IndependentStrategyFamily.BREAKOUT, IndependentRule.RANGE_RETEST, 40),

        engine("V01", "RSI Price Divergence", IndependentStrategyFamily.REVERSAL, IndependentRule.RSI_DIVERGENCE, 40),
        engine("V02", "MACD Histogram Divergence", IndependentStrategyFamily.REVERSAL, IndependentRule.MACD_DIVERGENCE, 40),
        engine("V03", "Stochastic Divergence", IndependentStrategyFamily.REVERSAL, IndependentRule.STOCH_DIVERGENCE, 40),
        engine("V04", "CCI Price Divergence", IndependentStrategyFamily.REVERSAL, IndependentRule.CCI_DIVERGENCE, 40),
        engine("V05", "Failed Breakout Trap", IndependentStrategyFamily.REVERSAL, IndependentRule.FAILED_BREAKOUT, 40),
        engine("V06", "Liquidity-Sweep Reversal", IndependentStrategyFamily.REVERSAL, IndependentRule.LIQUIDITY_SWEEP, 40),
        engine("V07", "Engulfing Reversal", IndependentStrategyFamily.REVERSAL, IndependentRule.ENGULFING_REVERSAL, 40),
        engine("V08", "Morning / Evening Star", IndependentStrategyFamily.REVERSAL, IndependentRule.MORNING_EVENING_STAR, 40),
        engine("V09", "Tweezer Top / Bottom", IndependentStrategyFamily.REVERSAL, IndependentRule.TWEEZER_REVERSAL, 40),
        engine("V10", "Swing-Edge Pin Bar", IndependentStrategyFamily.REVERSAL, IndependentRule.PINBAR_REVERSAL, 40),

        engine("M01", "ROC Zero-Cross Momentum", IndependentStrategyFamily.MOMENTUM, IndependentRule.ROC_ZERO_CROSS, 40),
        engine("M02", "MACD Histogram Acceleration", IndependentStrategyFamily.MOMENTUM, IndependentRule.MACD_HIST_ACCELERATION, 40),
        engine("M03", "Three-Candle Momentum Sequence", IndependentStrategyFamily.MOMENTUM, IndependentRule.THREE_CANDLE_MOMENTUM, 40),
        engine("M04", "Heikin-Ashi Trend Flip", IndependentStrategyFamily.MOMENTUM, IndependentRule.HEIKIN_ASHI_FLIP, 40),
        engine("M05", "Marubozu Continuation", IndependentStrategyFamily.MOMENTUM, IndependentRule.MARUBOZU_CONTINUATION, 40),
        engine("M06", "Three Soldiers / Three Crows", IndependentStrategyFamily.MOMENTUM, IndependentRule.THREE_SOLDIERS_CROWS, 40),
        engine("M07", "Momentum Pullback Resume", IndependentStrategyFamily.MOMENTUM, IndependentRule.MOMENTUM_PULLBACK, 40),
        engine("M08", "RSI Momentum Range Break", IndependentStrategyFamily.MOMENTUM, IndependentRule.RSI_MOMENTUM_BREAK, 40),
        engine("M09", "Confirmed Fractal Breakout", IndependentStrategyFamily.MOMENTUM, IndependentRule.FRACTAL_BREAKOUT, 40),
        engine("M10", "Candle-Body Expansion Sequence", IndependentStrategyFamily.MOMENTUM, IndependentRule.BODY_EXPANSION_SEQUENCE, 40)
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
            upperWick >= 0.42 && last.closePosition() <= 0.52
        val sweepLow = last.low < priorLow && last.close > priorLow &&
            lowerWick >= 0.42 && last.closePosition() >= 0.48
        if (sweepHigh || sweepLow) return IndependentMarketRegime.REVERSAL

        val compression = bars.dropLast(1).takeLast(7)
            .map { it.high - it.low }.average() < atr * 0.78
        val breakoutUp = last.close > priorHigh && body >= 0.52 && last.closePosition() >= 0.68
        val breakoutDown = last.close < priorLow && body >= 0.52 && last.closePosition() <= 0.32
        if (compression && (breakoutUp || breakoutDown)) return IndependentMarketRegime.BREAKOUT

        val run = bars.takeLast(4)
        val sameUp = run.all { it.close > it.open }
        val sameDown = run.all { it.close < it.open }
        val strongBodies = run.map { it.bodyRatio() }.average() >= 0.60
        if ((sameUp || sameDown) && strongBodies) return IndependentMarketRegime.MOMENTUM
        return null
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
                forming.close >= bars.last().close &&
                directionalClose >= 0.54
        } else {
            forming.close < forming.open &&
                forming.close <= bars.last().close &&
                directionalClose >= 0.54
        }
        val averageRange = atr(bars, 14).coerceAtLeast(1e-8)
        val rangeRatio = (forming.high - forming.low) / averageRange
        return confirmsDirection && body >= 0.18 && rangeRatio in 0.10..2.60
    }

    fun evaluate(
        engine: StandaloneM1Strategy,
        bars: List<VisualCandle>,
        forming: VisualCandle?,
        base: IndicatorDecision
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
            forming.close > forming.open && forming.close >= bars.last().close && directionalClose >= 0.54
        } else {
            forming.close < forming.open && forming.close <= bars.last().close && directionalClose >= 0.54
        }
        val atr = atr(bars, 14)
        val triggerRange = (forming.high - forming.low) / atr.coerceAtLeast(1e-8)
        if (!confirming || body < 0.18 || triggerRange !in 0.10..2.60) {
            return wait(engine, bars.size, base, "إعداد " + engine.name + " موجود، لكن شمعة التأكيد أو حدود ATR لا تسمح بإشارة.")
        }
        val score = (candidate.score + body.coerceIn(0.0, 0.9) * 8.0 +
            (directionalClose - 0.5).coerceIn(0.0, 0.5) * 10.0).toInt().coerceIn(0, 96)
        if (score < 72) {
            return wait(engine, bars.size, base, "جودة إعداد " + engine.name + " = " + score + "/100، دون حد الإصدار 72.")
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
        if (bars.size < 35 || bars.any { !IndependentMarketRegimeClassifier.valid(it) }) return null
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
                val current = supertrend(bars, 10, 3.0)
                val previous = supertrend(bars.dropLast(1), 10, 3.0)
                when {
                    current.bullish && previous.bullish && last.close > current.line && slopeUp ->
                        up(82, "Supertrend(10,3): اتجاه صاعد مستقر والسعر فوق الخط المتتبع.")
                    !current.bullish && !previous.bullish && last.close < current.line && slopeDown ->
                        down(82, "Supertrend(10,3): اتجاه هابط مستقر والسعر أسفل الخط المتتبع.")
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
        }
    }

    private data class SupertrendState(val line: Double, val bullish: Boolean)

    private fun supertrend(
        bars: List<VisualCandle>,
        period: Int,
        multiplier: Double
    ): SupertrendState {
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
        }
        return SupertrendState(
            if (bullish) finalLower.last() else finalUpper.last(),
            bullish
        )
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

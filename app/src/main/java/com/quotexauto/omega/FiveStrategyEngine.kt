package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class MarketRegime(val label: String, val strategyName: String) {
    SWEEP("سحب سيولة / اختراق كاذب", "False Breakout / Liquidity Sweep"),
    SQUEEZE("ضغط ثم توسع تقلب", "Bollinger Bands Squeeze"),
    SUPPORT_RESISTANCE("رفض دعم أو مقاومة", "Support & Resistance Rejection"),
    MULTI_TIMEFRAME("توافق M1 وM5 وM15", "Multi-Timeframe Analysis"),
    TREND("اتجاه مع تصحيح", "Trend Following + Pullback"),
    UNSTABLE("سوق غير واضح", "لا يوجد محرك مناسب"),
    INSUFFICIENT("بيانات غير كافية", "لا يوجد محرك مناسب")
}

data class FiveStrategyDecision(
    val direction: SignalDirection,
    val score: Int,
    val strategyName: String,
    val setup: String,
    val regime: MarketRegime,
    val reason: String
) {
    val hasSignal: Boolean get() = direction != SignalDirection.WAIT
}

/** Indicators use only the supplied closed candles; no future bars are read. */
object PriceMath {
    fun clamp(value: Double): Double = value.coerceIn(0.0, 1.0)

    fun ema(values: List<Double>, period: Int): DoubleArray {
        val out = DoubleArray(values.size) { Double.NaN }
        if (period <= 0 || values.size < period) return out
        var value = values.take(period).average()
        for (i in 0 until period) out[i] = value
        val alpha = 2.0 / (period + 1.0)
        for (i in period until values.size) {
            value = values[i] * alpha + value * (1.0 - alpha)
            out[i] = value
        }
        return out
    }

    fun atr(candles: List<MarketCandle>, period: Int = 14): Double {
        if (candles.size < 2) return Double.NaN
        val start = max(1, candles.size - period)
        val ranges = (start until candles.size).map { i ->
            val c = candles[i]
            val previousClose = candles[i - 1].close
            max(c.high - c.low, max(abs(c.high - previousClose), abs(c.low - previousClose)))
        }
        return ranges.average()
    }

    fun rsi(closes: List<Double>, period: Int = 7): Double {
        if (closes.size <= period) return 50.0
        val changes = (closes.size - period until closes.size).map { closes[it] - closes[it - 1] }
        val gain = changes.sumOf { max(0.0, it) } / period
        val loss = changes.sumOf { max(0.0, -it) } / period
        if (loss <= 1e-12) return if (gain <= 1e-12) 50.0 else 100.0
        val rs = gain / loss
        return 100.0 - 100.0 / (1.0 + rs)
    }

    fun trend(candles: List<MarketCandle>): Int {
        if (candles.size < 55) return 0
        val closes = candles.map { it.close }
        val fast = ema(closes, 20)
        val slow = ema(closes, 50)
        val i = closes.lastIndex
        val atr = atr(candles, 14)
        if (!atr.isFinite() || atr <= 1e-9) return 0
        val separation = fast[i] - slow[i]
        val slope = fast[i] - fast[i - 5]
        if (abs(separation) / atr < 0.12 || abs(slope) / atr < 0.035) return 0
        return when {
            separation > 0.0 && slope > 0.0 -> 1
            separation < 0.0 && slope < 0.0 -> -1
            else -> 0
        }
    }

    fun candlePosition(candle: MarketCandle): Double {
        val range = candle.high - candle.low
        return if (range <= 1e-12) 0.5 else (candle.close - candle.low) / range
    }

    fun bullishRejection(candle: MarketCandle, level: Double, atr: Double): Boolean {
        val body = abs(candle.close - candle.open)
        val lowerWick = min(candle.open, candle.close) - candle.low
        return candle.low <= level + atr * 0.20 && candle.close > level &&
            candle.close > candle.open &&
            lowerWick >= max(body * 0.55, atr * 0.10) &&
            candlePosition(candle) >= 0.58
    }

    fun bearishRejection(candle: MarketCandle, level: Double, atr: Double): Boolean {
        val body = abs(candle.close - candle.open)
        val upperWick = candle.high - max(candle.open, candle.close)
        return candle.high >= level - atr * 0.20 && candle.close < level &&
            candle.close < candle.open &&
            upperWick >= max(body * 0.55, atr * 0.10) &&
            candlePosition(candle) <= 0.42
    }
}

/**
 * Exactly five independent strategies are routed in a fixed order.
 * A strategy is accepted only from its own detector; no voting, averaging,
 * fallback substitution, or cross-strategy condition aggregation is used.
 */
object FiveStrategyCoordinator {
    const val MIN_CANDLES = 55
    const val MTF_MIN_CANDLES = 75
    val STRATEGY_NAMES = listOf(
        "Trend Following + Pullback",
        "Support & Resistance Rejection",
        "False Breakout / Liquidity Sweep",
        "Bollinger Bands Squeeze",
        "Multi-Timeframe Analysis"
    )

    fun evaluate(
        candles: List<MarketCandle>,
        mode: SignalMode = SignalMode.ACTIVE
    ): FiveStrategyDecision {
        if (candles.size < MIN_CANDLES) {
            return wait(MarketRegime.INSUFFICIENT,
                "يلزم 55 شمعة مغلقة على الأقل؛ لا توجد بيانات كافية.")
        }
        if (candles.any { !it.isValid() }) {
            return wait(MarketRegime.UNSTABLE, "بيانات OHLC غير متسقة؛ تم إيقاف التحليل.")
        }

        // Exclusive first-match router. Each engine evaluates only its own patterns.
        val selected = listOf(
            FalseBreakoutEngine.evaluate(candles, mode),
            BollingerSqueezeEngine.evaluate(candles, mode),
            SupportResistanceEngine.evaluate(candles, mode),
            MultiTimeframeEngine.evaluate(candles, mode),
            TrendFollowingEngine.evaluate(candles, mode)
        ).firstOrNull { it.hasSignal }
            ?: wait(MarketRegime.UNSTABLE,
                "لم يكتمل أي إعداد مستقل من المحركات الخمسة؛ الانتظار أفضل من فرض صفقة.")

        if (!selected.hasSignal) return selected
        if (selected.score < mode.minimumScore) {
            return selected.copy(
                direction = SignalDirection.WAIT,
                reason = "اكتشف " + selected.strategyName + " إعداداً بدرجة " +
                    selected.score + "/100، وهي أقل من الحد " + mode.minimumScore +
                    " في وضع " + mode.label + "."
            )
        }
        return selected
    }

    private fun wait(regime: MarketRegime, reason: String) = FiveStrategyDecision(
        SignalDirection.WAIT, 0, regime.strategyName, "WAIT", regime, reason
    )
}

/* -------------------------------------------------------------------------
 * 1. TREND FOLLOWING + PULLBACK
 * ---------------------------------------------------------------------- */

enum class TrendEntryPattern(val label: String) {
    EMA20_PULLBACK("تصحيح إلى EMA20 ثم استعادة الاتجاه"),
    EMA50_PULLBACK("تصحيح أعمق إلى EMA50"),
    BREAK_RETEST("اختراق بنيوي ثم إعادة اختبار"),
    PAUSE_CONTINUATION("توقف قصير ثم استمرار الاتجاه")
}

object TrendFollowingEngine {
    fun evaluate(
        candles: List<MarketCandle>,
        mode: SignalMode = SignalMode.ACTIVE
    ): FiveStrategyDecision {
        val found = TrendEntryPattern.values().mapNotNull { evaluatePattern(candles, it) }
        return found.maxByOrNull { it.score } ?: rejected("لا يوجد تصحيح مؤكد داخل اتجاه واضح.")
    }

    fun evaluatePattern(candles: List<MarketCandle>, pattern: TrendEntryPattern): FiveStrategyDecision? {
        if (candles.size < MIN_CANDLES || candles.any { !it.isValid() }) return null
        val i = candles.lastIndex
        val last = candles[i]
        val previous = candles[i - 1]
        val closes = candles.map { it.close }
        val fast = PriceMath.ema(closes, 20)
        val slow = PriceMath.ema(closes, 50)
        val atr = PriceMath.atr(candles)
        if (!atr.isFinite() || atr <= 1e-9) return null
        val bullish = fast[i] > slow[i] && fast[i] > fast[i - 5] && slow[i] >= slow[i - 5]
        val bearish = fast[i] < slow[i] && fast[i] < fast[i - 5] && slow[i] <= slow[i - 5]
        val bodyAtr = abs(last.close - last.open) / atr
        val distance = abs(last.close - fast[i]) / atr

        val bull = when (pattern) {
            TrendEntryPattern.EMA20_PULLBACK ->
                bullish && last.low <= fast[i] + atr * 0.28 &&
                    last.close > fast[i] && last.close > last.open &&
                    last.close >= previous.close && distance <= 1.15
            TrendEntryPattern.EMA50_PULLBACK ->
                bullish && last.low <= slow[i] + atr * 0.22 &&
                    last.close > slow[i] + atr * 0.04 &&
                    last.close > last.open && last.close >= previous.close &&
                    last.close > fast[i] && distance <= 1.80
            TrendEntryPattern.BREAK_RETEST -> bullishBreakRetest(candles, atr, fast[i]) 
            TrendEntryPattern.PAUSE_CONTINUATION ->
                bullish && bodyAtr >= 0.18 && last.close > last.open &&
                    last.close > previous.high &&
                    candles[i - 2].close <= candles[i - 2].open &&
                    abs(previous.close - previous.open) <= atr * 0.55 &&
                    distance <= 1.45
        }
        val bear = when (pattern) {
            TrendEntryPattern.EMA20_PULLBACK ->
                bearish && last.high >= fast[i] - atr * 0.28 &&
                    last.close < fast[i] && last.close < last.open &&
                    last.close <= previous.close && distance <= 1.15
            TrendEntryPattern.EMA50_PULLBACK ->
                bearish && last.high >= slow[i] - atr * 0.22 &&
                    last.close < slow[i] - atr * 0.04 &&
                    last.close < last.open && last.close <= previous.close &&
                    last.close < fast[i] && distance <= 1.80
            TrendEntryPattern.BREAK_RETEST -> bearishBreakRetest(candles, atr, fast[i])
            TrendEntryPattern.PAUSE_CONTINUATION ->
                bearish && bodyAtr >= 0.18 && last.close < last.open &&
                    last.close < previous.low &&
                    candles[i - 2].close >= candles[i - 2].open &&
                    abs(previous.close - previous.open) <= atr * 0.55 &&
                    distance <= 1.45
        }
        if (!bull && !bear) return null

        val separation = abs(fast[i] - slow[i]) / atr
        val slope = abs(fast[i] - fast[i - 5]) / atr
        val quality = 49.0 + PriceMath.clamp(separation / 0.75) * 13.0 +
            PriceMath.clamp(slope / 0.35) * 14.0 +
            PriceMath.clamp(1.5 - distance) * 12.0 +
            (if (bodyAtr in 0.12..1.0) 8.0 else 3.0) +
            (if (pattern == TrendEntryPattern.BREAK_RETEST) 4.0 else 3.0)
        return FiveStrategyDecision(
            if (bull) SignalDirection.CALL else SignalDirection.PUT,
            quality.toInt().coerceIn(0, 100),
            "Trend Following + Pullback", pattern.label, MarketRegime.TREND,
            "اتجاه EMA20/EMA50 وميل المتوسطات متوافقان، وظهرت شمعة استعادة بعد التصحيح. الدرجة تقييم جودة إعداد وليست احتمال ربح."
        )
    }

    private fun bullishBreakRetest(candles: List<MarketCandle>, atr: Double, ema: Double): Boolean {
        if (candles.size < 23) return false
        val level = candles.dropLast(2).takeLast(20).maxOf { it.high }
        val breakout = candles[candles.lastIndex - 1]
        val last = candles.last()
        return breakout.close > level + atr * 0.04 &&
            last.low <= level + atr * 0.25 && last.close > level &&
            last.close > last.open && last.close > ema &&
            last.close - level <= atr * 1.25
    }

    private fun bearishBreakRetest(candles: List<MarketCandle>, atr: Double, ema: Double): Boolean {
        if (candles.size < 23) return false
        val level = candles.dropLast(2).takeLast(20).minOf { it.low }
        val breakout = candles[candles.lastIndex - 1]
        val last = candles.last()
        return breakout.close < level - atr * 0.04 &&
            last.high >= level - atr * 0.25 && last.close < level &&
            last.close < last.open && last.close < ema &&
            level - last.close <= atr * 1.25
    }

    private fun rejected(reason: String) = FiveStrategyDecision(
        SignalDirection.WAIT, 0, "Trend Following + Pullback",
        "لا يوجد نمط تصحيح مكتمل", MarketRegime.TREND, reason
    )

    private companion object { const val MIN_CANDLES = 55 }
}

/* -------------------------------------------------------------------------
 * 2. SUPPORT & RESISTANCE REJECTION
 * ---------------------------------------------------------------------- */

enum class SupportResistancePattern(val label: String) {
    SWING_LEVEL_REJECTION("رفض قمة أو قاع محوري"),
    EQUAL_LEVEL_REJECTION("رفض قمم أو قيعان متساوية"),
    ROLE_REVERSAL_RETEST("إعادة اختبار مستوى بعد تبدل دوره"),
    RANGE_EDGE_REJECTION("رفض حافة النطاق")
}

object SupportResistanceEngine {
    fun evaluate(candles: List<MarketCandle>, mode: SignalMode = SignalMode.ACTIVE): FiveStrategyDecision {
        val found = SupportResistancePattern.values().mapNotNull { evaluatePattern(candles, it) }
        return found.maxByOrNull { it.score } ?: rejected("السعر ليس عند مستوى دعم/مقاومة مؤكد.")
    }

    fun evaluatePattern(candles: List<MarketCandle>, pattern: SupportResistancePattern): FiveStrategyDecision? {
        if (candles.size < 55 || candles.any { !it.isValid() }) return null
        val i = candles.lastIndex
        val last = candles[i]
        val atr = PriceMath.atr(candles)
        if (!atr.isFinite() || atr <= 1e-9) return null
        val prior = candles.dropLast(1).takeLast(40)
        if (prior.size < 20) return null
        val resistance = prior.maxOf { it.high }
        val support = prior.minOf { it.low }

        val bull = when (pattern) {
            SupportResistancePattern.SWING_LEVEL_REJECTION ->
                PriceMath.bullishRejection(last, support, atr)
            SupportResistancePattern.EQUAL_LEVEL_REJECTION ->
                prior.count { abs(it.low - support) <= atr * 0.22 } >= 2 &&
                    PriceMath.bullishRejection(last, support, atr)
            SupportResistancePattern.ROLE_REVERSAL_RETEST ->
                bullishRoleReversal(candles, atr)
            SupportResistancePattern.RANGE_EDGE_REJECTION -> {
                val edge = candles.dropLast(1).takeLast(20).minOf { it.low }
                PriceMath.bullishRejection(last, edge, atr)
            }
        }
        val bear = when (pattern) {
            SupportResistancePattern.SWING_LEVEL_REJECTION ->
                PriceMath.bearishRejection(last, resistance, atr)
            SupportResistancePattern.EQUAL_LEVEL_REJECTION ->
                prior.count { abs(it.high - resistance) <= atr * 0.22 } >= 2 &&
                    PriceMath.bearishRejection(last, resistance, atr)
            SupportResistancePattern.ROLE_REVERSAL_RETEST ->
                bearishRoleReversal(candles, atr)
            SupportResistancePattern.RANGE_EDGE_REJECTION -> {
                val edge = candles.dropLast(1).takeLast(20).maxOf { it.high }
                PriceMath.bearishRejection(last, edge, atr)
            }
        }
        if (!bull && !bear) return null
        val wick = if (bull) min(last.open, last.close) - last.low
            else last.high - max(last.open, last.close)
        val score = (55.0 + PriceMath.clamp(wick / (atr * 0.8)) * 18.0 +
            (if (pattern == SupportResistancePattern.EQUAL_LEVEL_REJECTION) 8.0 else 5.0) +
            (if (PriceMath.candlePosition(last) >= 0.7 || PriceMath.candlePosition(last) <= 0.3) 8.0 else 2.0))
            .toInt().coerceIn(0, 100)
        return FiveStrategyDecision(
            if (bull) SignalDirection.CALL else SignalDirection.PUT,
            score, "Support & Resistance Rejection", pattern.label,
            MarketRegime.SUPPORT_RESISTANCE,
            "تم لمس مستوى سعري سابق ثم الإغلاق داخله مع شمعة رفض؛ الذيل وحده لا يكفي."
        )
    }

    private fun bullishRoleReversal(candles: List<MarketCandle>, atr: Double): Boolean {
        if (candles.size < 23) return false
        val level = candles.dropLast(2).takeLast(20).maxOf { it.high }
        val breakout = candles[candles.lastIndex - 1]
        val last = candles.last()
        return breakout.close > level + atr * 0.05 &&
            last.low <= level + atr * 0.25 && last.close > level &&
            last.close > last.open && last.close - level <= atr * 1.10
    }

    private fun bearishRoleReversal(candles: List<MarketCandle>, atr: Double): Boolean {
        if (candles.size < 23) return false
        val level = candles.dropLast(2).takeLast(20).minOf { it.low }
        val breakout = candles[candles.lastIndex - 1]
        val last = candles.last()
        return breakout.close < level - atr * 0.05 &&
            last.high >= level - atr * 0.25 && last.close < level &&
            last.close < last.open && level - last.close <= atr * 1.10
    }

    private fun rejected(reason: String) = FiveStrategyDecision(
        SignalDirection.WAIT, 0, "Support & Resistance Rejection",
        "لا يوجد رفض مستوى مكتمل", MarketRegime.SUPPORT_RESISTANCE, reason
    )
}

/* -------------------------------------------------------------------------
 * 3. FALSE BREAKOUT / LIQUIDITY SWEEP
 * ---------------------------------------------------------------------- */

enum class FalseBreakoutPattern(val label: String) {
    SWING_FAILURE("سحب قمة/قاع محوري والعودة داخله"),
    EQUAL_HIGH_LOW_SWEEP("سحب سيولة من قمم/قيعان متساوية"),
    TWO_CANDLE_CONFIRMATION("شمعة سحب ثم شمعة تأكيد"),
    FAILED_BREAKOUT_CLOSE("اختراق لحظي فشل عند الإغلاق")
}

object FalseBreakoutEngine {
    private data class Sweep(val bullish: Boolean, val wick: Double, val body: Double, val closePosition: Double)

    fun evaluate(candles: List<MarketCandle>, mode: SignalMode = SignalMode.ACTIVE): FiveStrategyDecision {
        val found = FalseBreakoutPattern.values().mapNotNull { evaluatePattern(candles, it) }
        return found.maxByOrNull { it.score } ?: rejected("لم يظهر سحب سيولة مع عودة وإغلاق مؤكد.")
    }

    fun evaluatePattern(candles: List<MarketCandle>, pattern: FalseBreakoutPattern): FiveStrategyDecision? {
        if (candles.size < 55 || candles.any { !it.isValid() }) return null
        val atr = PriceMath.atr(candles)
        if (!atr.isFinite() || atr <= 1e-9) return null
        val sweep = when (pattern) {
            FalseBreakoutPattern.SWING_FAILURE -> singleSweep(candles, atr, 12, 0.06)
            FalseBreakoutPattern.EQUAL_HIGH_LOW_SWEEP -> equalSweep(candles, atr)
            FalseBreakoutPattern.TWO_CANDLE_CONFIRMATION -> twoCandleSweep(candles, atr)
            FalseBreakoutPattern.FAILED_BREAKOUT_CLOSE -> singleSweep(candles, atr, 20, 0.02)
        } ?: return null
        val score = (54.0 + PriceMath.clamp(sweep.wick / (atr * 0.9)) * 18.0 +
            PriceMath.clamp(sweep.body / (atr * 0.6)) * 12.0 +
            (if ((sweep.bullish && sweep.closePosition >= 0.65) ||
                (!sweep.bullish && sweep.closePosition <= 0.35)) 8.0 else 3.0))
            .toInt().coerceIn(0, 100)
        return FiveStrategyDecision(
            if (sweep.bullish) SignalDirection.CALL else SignalDirection.PUT,
            score, "False Breakout / Liquidity Sweep", pattern.label,
            MarketRegime.SWEEP,
            "تم تجاوز سيولة ظاهرة ثم عاد الإغلاق داخل المستوى؛ لا يتم اعتبار الاختراق المؤكد أو الذيل المنفرد إشارة."
        )
    }

    private fun singleSweep(candles: List<MarketCandle>, atr: Double, window: Int, buffer: Double): Sweep? {
        val last = candles.last()
        val prior = candles.dropLast(1).takeLast(window)
        if (prior.isEmpty()) return null
        val high = prior.maxOf { it.high }
        val low = prior.minOf { it.low }
        val body = abs(last.close - last.open)
        val upper = last.high - max(last.open, last.close)
        val lower = min(last.open, last.close) - last.low
        val highFail = last.high > high + atr * buffer && last.close < high &&
            last.close < last.open && upper >= max(body * 0.65, atr * 0.12)
        val lowFail = last.low < low - atr * buffer && last.close > low &&
            last.close > last.open && lower >= max(body * 0.65, atr * 0.12)
        return when {
            highFail -> Sweep(false, upper, body, PriceMath.candlePosition(last))
            lowFail -> Sweep(true, lower, body, PriceMath.candlePosition(last))
            else -> null
        }
    }

    private fun equalSweep(candles: List<MarketCandle>, atr: Double): Sweep? {
        val last = candles.last()
        val prior = candles.dropLast(1).takeLast(25)
        val high = prior.maxOf { it.high }
        val low = prior.minOf { it.low }
        val equalHighs = prior.count { abs(it.high - high) <= atr * 0.20 }
        val equalLows = prior.count { abs(it.low - low) <= atr * 0.20 }
        val body = abs(last.close - last.open)
        val upper = last.high - max(last.open, last.close)
        val lower = min(last.open, last.close) - last.low
        if (equalHighs >= 2 && last.high > high + atr * 0.05 && last.close < high &&
            last.close < last.open && upper >= max(body * 0.60, atr * 0.12)
        ) return Sweep(false, upper, body, PriceMath.candlePosition(last))
        if (equalLows >= 2 && last.low < low - atr * 0.05 && last.close > low &&
            last.close > last.open && lower >= max(body * 0.60, atr * 0.12)
        ) return Sweep(true, lower, body, PriceMath.candlePosition(last))
        return null
    }

    private fun twoCandleSweep(candles: List<MarketCandle>, atr: Double): Sweep? {
        if (candles.size < 56) return null
        val sweepBar = candles[candles.lastIndex - 1]
        val last = candles.last()
        val prior = candles.dropLast(2).takeLast(12)
        val high = prior.maxOf { it.high }
        val low = prior.minOf { it.low }
        val sweepUpper = sweepBar.high - max(sweepBar.open, sweepBar.close)
        val sweepLower = min(sweepBar.open, sweepBar.close) - sweepBar.low
        val sweepBody = abs(sweepBar.close - sweepBar.open)
        val bearishSweep = sweepBar.high > high + atr * 0.05 && sweepBar.close < high &&
            sweepBar.close < sweepBar.open && sweepUpper >= max(sweepBody * 0.6, atr * 0.12)
        val bullishSweep = sweepBar.low < low - atr * 0.05 && sweepBar.close > low &&
            sweepBar.close > sweepBar.open && sweepLower >= max(sweepBody * 0.6, atr * 0.12)
        val lastBody = abs(last.close - last.open)
        val bearishConfirm = bearishSweep && last.close < last.open &&
            last.close < sweepBar.close && lastBody >= atr * 0.10
        val bullishConfirm = bullishSweep && last.close > last.open &&
            last.close > sweepBar.close && lastBody >= atr * 0.10
        return when {
            bearishConfirm -> Sweep(false, sweepUpper, lastBody, PriceMath.candlePosition(last))
            bullishConfirm -> Sweep(true, sweepLower, lastBody, PriceMath.candlePosition(last))
            else -> null
        }
    }

    private fun rejected(reason: String) = FiveStrategyDecision(
        SignalDirection.WAIT, 0, "False Breakout / Liquidity Sweep",
        "لا يوجد سحب سيولة مؤكد", MarketRegime.SWEEP, reason
    )
}

/* -------------------------------------------------------------------------
 * 4. BOLLINGER BANDS SQUEEZE
 * ---------------------------------------------------------------------- */

enum class BollingerSqueezePattern(val label: String) {
    SQUEEZE_BREAKOUT("اختراق بعد انكماش النطاق"),
    BREAKOUT_RETEST("إعادة اختبار حد بولينجر بعد الاختراق"),
    BANDWIDTH_EXPANSION("اتساع النطاق مع شمعة زخم")
}

object BollingerSqueezeEngine {
    private data class Bands(val middle: Double, val upper: Double, val lower: Double, val width: Double)

    fun evaluate(candles: List<MarketCandle>, mode: SignalMode = SignalMode.ACTIVE): FiveStrategyDecision {
        val found = BollingerSqueezePattern.values().mapNotNull { evaluatePattern(candles, it) }
        return found.maxByOrNull { it.score } ?: rejected("لا يوجد ضغط نطاق يتبعه انفراج مؤكد.")
    }

    fun evaluatePattern(candles: List<MarketCandle>, pattern: BollingerSqueezePattern): FiveStrategyDecision? {
        if (candles.size < 55 || candles.any { !it.isValid() }) return null
        val i = candles.lastIndex
        val last = candles[i]
        val atr = PriceMath.atr(candles)
        if (!atr.isFinite() || atr <= 1e-9) return null
        val previousBands = bandsAt(candles, i - 1) ?: return null
        val olderBands = bandsAt(candles, i - 2) ?: return null
        val bodyAtr = abs(last.close - last.open) / atr
        val squeeze = isSqueezed(candles, i - 1)
        val breakoutUp = last.close > previousBands.upper + atr * 0.025 && last.close > last.open
        val breakoutDown = last.close < previousBands.lower - atr * 0.025 && last.close < last.open

        val bull = when (pattern) {
            BollingerSqueezePattern.SQUEEZE_BREAKOUT -> squeeze && breakoutUp && bodyAtr >= 0.16
            BollingerSqueezePattern.BREAKOUT_RETEST -> {
                val breakout = candles[i - 1]
                val level = olderBands.upper
                val priorSqueeze = isSqueezed(candles, i - 2)
                priorSqueeze && breakout.close > level + atr * 0.02 &&
                    last.low <= level + atr * 0.25 && last.close > level &&
                    last.close > last.open
            }
            BollingerSqueezePattern.BANDWIDTH_EXPANSION ->
                squeeze && breakoutUp && bodyAtr >= 0.36 &&
                    previousBands.width > olderBands.width * 1.08
        }
        val bear = when (pattern) {
            BollingerSqueezePattern.SQUEEZE_BREAKOUT -> squeeze && breakoutDown && bodyAtr >= 0.16
            BollingerSqueezePattern.BREAKOUT_RETEST -> {
                val breakout = candles[i - 1]
                val level = olderBands.lower
                val priorSqueeze = isSqueezed(candles, i - 2)
                priorSqueeze && breakout.close < level - atr * 0.02 &&
                    last.high >= level - atr * 0.25 && last.close < level &&
                    last.close < last.open
            }
            BollingerSqueezePattern.BANDWIDTH_EXPANSION ->
                squeeze && breakoutDown && bodyAtr >= 0.36 &&
                    previousBands.width > olderBands.width * 1.08
        }
        if (!bull && !bear) return null
        val overshoot = if (bull) (last.close - previousBands.upper) / atr
            else (previousBands.lower - last.close) / atr
        val score = (56.0 + PriceMath.clamp(bodyAtr / 0.9) * 15.0 +
            PriceMath.clamp((1.1 - overshoot) / 1.1) * 12.0 +
            (if (pattern == BollingerSqueezePattern.BANDWIDTH_EXPANSION) 8.0 else 5.0))
            .toInt().coerceIn(0, 100)
        return FiveStrategyDecision(
            if (bull) SignalDirection.CALL else SignalDirection.PUT,
            score, "Bollinger Bands Squeeze", pattern.label, MarketRegime.SQUEEZE,
            "تم رصد انكماش سابق في Bandwidth ثم توسع وإغلاق خارج النطاق؛ لا يتم التداول لمجرد لمس الحد."
        )
    }

    private fun bandsAt(candles: List<MarketCandle>, end: Int): Bands? {
        if (end < 19 || end >= candles.size) return null
        val values = (end - 19..end).map { candles[it].close }
        val middle = values.average()
        val deviation = sqrt(values.map { (it - middle) * (it - middle) }.average())
        if (!deviation.isFinite()) return null
        val width = deviation * 4.0
        return Bands(middle, middle + deviation * 2.0, middle - deviation * 2.0, width)
    }

    private fun isSqueezed(candles: List<MarketCandle>, end: Int): Boolean {
        if (end < 39) return false
        val widths = (end - 19..end).mapNotNull { index ->
            val bands = bandsAt(candles, index) ?: return@mapNotNull null
            val atr = PriceMath.atr(candles.take(index + 1))
            if (!atr.isFinite() || atr <= 1e-9) null else bands.width / atr
        }
        if (widths.size < 20) return false
        val older = widths.dropLast(5).average()
        val recent = widths.takeLast(5).average()
        return older > 1e-8 && recent <= older * 0.78
    }

    private fun rejected(reason: String) = FiveStrategyDecision(
        SignalDirection.WAIT, 0, "Bollinger Bands Squeeze",
        "لا يوجد انفراج ضغط مكتمل", MarketRegime.SQUEEZE, reason
    )
}

/* -------------------------------------------------------------------------
 * 5. MULTI-TIMEFRAME ANALYSIS (M1 base, derived M5 and M15)
 * ---------------------------------------------------------------------- */

enum class MultiTimeframePattern(val label: String) {
    M1_EMA_PULLBACK("تصحيح M1 مع توافق M5 وM15"),
    M1_BREAK_RETEST("اختراق وإعادة اختبار M1 مع اتجاه M5/M15"),
    M1_PAUSE_BREAKOUT("استمرار M1 بعد توقف قصير مع توافق الإطارين الأعلى")
}

object MultiTimeframeEngine {
    fun evaluate(candles: List<MarketCandle>, mode: SignalMode = SignalMode.ACTIVE): FiveStrategyDecision {
        val found = MultiTimeframePattern.values().mapNotNull { evaluatePattern(candles, it) }
        return found.maxByOrNull { it.score } ?: rejected(
            if (candles.size < FiveStrategyCoordinator.MTF_MIN_CANDLES)
                "يلزم 75 شمعة M1 مغلقة لبناء M5 وM15 المشتقين؛ لم تُخترع بيانات غير موجودة."
            else "اتجاه M5 وM15 غير متوافق، أو لا يوجد محفز دخول مستقل على M1."
        )
    }

    fun evaluatePattern(candles: List<MarketCandle>, pattern: MultiTimeframePattern): FiveStrategyDecision? {
        if (candles.size < FiveStrategyCoordinator.MTF_MIN_CANDLES || candles.any { !it.isValid() }) return null
        // Use the same latest complete 15-minute-aligned M1 window for both higher frames.
        val alignedBaseSize = (candles.size / 15) * 15
        val alignedBase = candles.takeLast(alignedBaseSize)
        val m5 = aggregate(alignedBase, 5)
        val m15 = aggregate(alignedBase, 15)
        if (m5.size < 12 || m15.size < 5) return null
        val m5Direction = higherTimeframeDirection(m5, 4, 8)
        val m15Direction = higherTimeframeDirection(m15, 3, 5)
        if (m5Direction == 0 || m5Direction != m15Direction) return null

        val i = candles.lastIndex
        val last = candles[i]
        val previous = candles[i - 1]
        val atr = PriceMath.atr(candles)
        if (!atr.isFinite() || atr <= 1e-9) return null
        val ema9 = PriceMath.ema(candles.map { it.close }, 9)
        val localDirection = if (ema9[i] > ema9[i - 3]) 1 else if (ema9[i] < ema9[i - 3]) -1 else 0
        if (localDirection != m5Direction) return null

        val bullish = m5Direction > 0
        val bodyAtr = abs(last.close - last.open) / atr
        val trigger = when (pattern) {
            MultiTimeframePattern.M1_EMA_PULLBACK -> if (bullish) {
                last.low <= ema9[i] + atr * 0.25 && last.close > ema9[i] &&
                    last.close > last.open && last.close >= previous.close
            } else {
                last.high >= ema9[i] - atr * 0.25 && last.close < ema9[i] &&
                    last.close < last.open && last.close <= previous.close
            }
            MultiTimeframePattern.M1_BREAK_RETEST -> if (bullish) {
                val level = candles.dropLast(2).takeLast(10).maxOf { it.high }
                candles[i - 1].close > level + atr * 0.03 &&
                    last.low <= level + atr * 0.24 && last.close > level && last.close > last.open
            } else {
                val level = candles.dropLast(2).takeLast(10).minOf { it.low }
                candles[i - 1].close < level - atr * 0.03 &&
                    last.high >= level - atr * 0.24 && last.close < level && last.close < last.open
            }
            MultiTimeframePattern.M1_PAUSE_BREAKOUT -> if (bullish) {
                abs(previous.close - previous.open) <= atr * 0.45 &&
                    last.close > last.open && last.close > previous.high && bodyAtr >= 0.20
            } else {
                abs(previous.close - previous.open) <= atr * 0.45 &&
                    last.close < last.open && last.close < previous.low && bodyAtr >= 0.20
            }
        }
        if (!trigger) return null
        val m5Strength = abs(m5.last().close - m5[m5.size - 6].close) /
            max(PriceMath.atr(m5), 1e-9)
        val m15Strength = abs(m15.last().close - m15.first().close) /
            max(PriceMath.atr(m15), 1e-9)
        val score = (59.0 + PriceMath.clamp(m5Strength / 1.6) * 12.0 +
            PriceMath.clamp(m15Strength / 1.8) * 12.0 +
            PriceMath.clamp(bodyAtr / 0.8) * 8.0)
            .toInt().coerceIn(0, 100)
        return FiveStrategyDecision(
            if (bullish) SignalDirection.CALL else SignalDirection.PUT,
            score, "Multi-Timeframe Analysis", pattern.label,
            MarketRegime.MULTI_TIMEFRAME,
            "اتجاه M5 وM15 متوافقان مع محفز M1. إطارا M5 وM15 مشتقان من شموع M1 الظاهرة، وليسا بيانات مستقلة من وسيط التداول."
        )
    }

    private fun aggregate(candles: List<MarketCandle>, size: Int): List<MarketCandle> {
        val usable = (candles.size / size) * size
        if (usable < size) return emptyList()
        val aligned = candles.takeLast(usable)
        return (0 until usable step size).map { start ->
            val group = aligned.subList(start, start + size)
            MarketCandle(
                open = group.first().open,
                high = group.maxOf { it.high },
                low = group.minOf { it.low },
                close = group.last().close
            )
        }
    }

    private fun higherTimeframeDirection(candles: List<MarketCandle>, fastPeriod: Int, slowPeriod: Int): Int {
        val closes = candles.map { it.close }
        val fast = PriceMath.ema(closes, fastPeriod)
        val slow = PriceMath.ema(closes, slowPeriod)
        val i = closes.lastIndex
        if (!fast[i].isFinite() || !slow[i].isFinite()) return 0
        return when {
            fast[i] > slow[i] && fast[i] > fast[i - 1] -> 1
            fast[i] < slow[i] && fast[i] < fast[i - 1] -> -1
            else -> 0
        }
    }

    private fun rejected(reason: String) = FiveStrategyDecision(
        SignalDirection.WAIT, 0, "Multi-Timeframe Analysis",
        "لا يوجد توافق زمني مكتمل", MarketRegime.MULTI_TIMEFRAME, reason
    )
}

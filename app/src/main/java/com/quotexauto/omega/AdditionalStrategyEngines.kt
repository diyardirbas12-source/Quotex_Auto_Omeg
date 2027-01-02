package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/*
 * Eight additional entry engines. Each engine has its own pattern detector.
 * The regime router selects one engine before the selected engine evaluates
 * its entries. These engines do not vote, merge scores, or call one another.
 */

private fun a15Wait(name: String, regime: MarketRegime, reason: String) =
    FiveStrategyDecision(SignalDirection.WAIT, 0, name, "WAIT", regime, reason)

private fun a15Decision(
    bullish: Boolean,
    score: Int,
    name: String,
    pattern: String,
    regime: MarketRegime,
    reason: String
) = FiveStrategyDecision(
    if (bullish) SignalDirection.CALL else SignalDirection.PUT,
    score.coerceIn(0, 100),
    name,
    pattern,
    regime,
    reason
)

private fun a15Atr(candles: List<MarketCandle>): Double {
    val value = PriceMath.atr(candles, 14)
    return if (value.isFinite() && value > 1e-9) value else Double.NaN
}

private fun a15Midpoint(candles: List<MarketCandle>, end: Int, period: Int): Double {
    if (end + 1 < period) return Double.NaN
    val slice = candles.subList(end - period + 1, end + 1)
    return (slice.maxOf { it.high } + slice.minOf { it.low }) / 2.0
}

/* -------------------------------------------------------------------------
 * 8. RSI DIVERGENCE REVERSAL
 * ---------------------------------------------------------------------- */

enum class RsiDivergencePattern(val label: String) {
    REGULAR_BULLISH("دايفرجنس إيجابي منتظم"),
    REGULAR_BEARISH("دايفرجنس سلبي منتظم"),
    HIDDEN_BULLISH("دايفرجنس إيجابي خفي مع الاتجاه"),
    HIDDEN_BEARISH("دايفرجنس سلبي خفي مع الاتجاه")
}

object RsiDivergenceEngine {
    private const val NAME = "RSI Divergence Reversal"
    private const val MIN_HISTORY = 40

    private fun pivots(candles: List<MarketCandle>, lows: Boolean): List<Int> {
        if (candles.size < MIN_HISTORY) return emptyList()
        val start = max(2, candles.size - 34)
        val end = candles.lastIndex - 3
        if (start > end) return emptyList()
        return (start..end).filter { index ->
            val value = if (lows) candles[index].low else candles[index].high
            val leftOne = if (lows) candles[index - 1].low else candles[index - 1].high
            val leftTwo = if (lows) candles[index - 2].low else candles[index - 2].high
            val rightOne = if (lows) candles[index + 1].low else candles[index + 1].high
            val rightTwo = if (lows) candles[index + 2].low else candles[index + 2].high
            if (lows) value <= leftOne && value < leftTwo && value <= rightOne && value < rightTwo
            else value >= leftOne && value > leftTwo && value >= rightOne && value > rightTwo
        }
    }

    private fun divergence(candles: List<MarketCandle>, bullish: Boolean, hidden: Boolean): Boolean {
        if (candles.size < MIN_HISTORY || candles.any { !it.isValid() }) return false
        val atr = a15Atr(candles)
        if (!atr.isFinite()) return false
        val indices = pivots(candles, lows = bullish).takeLast(2)
        if (indices.size < 2) return false
        val first = candles[indices[0]]
        val second = candles[indices[1]]
        val firstRsi = PriceMath.rsi(candles.take(indices[0] + 1).map { it.close }, 7)
        val secondRsi = PriceMath.rsi(candles.take(indices[1] + 1).map { it.close }, 7)
        val priceCondition = when {
            bullish && !hidden -> second.low < first.low - atr * 0.04
            !bullish && !hidden -> second.high > first.high + atr * 0.04
            bullish && hidden -> second.low > first.low + atr * 0.04
            else -> second.high < first.high - atr * 0.04
        }
        val rsiCondition = if (hidden) {
            if (bullish) secondRsi < firstRsi - 2.0 else secondRsi > firstRsi + 2.0
        } else {
            if (bullish) secondRsi > firstRsi + 2.0 else secondRsi < firstRsi - 2.0
        }
        if (!priceCondition || !rsiCondition) return false
        if (hidden) {
            val closes = candles.map { it.close }
            val ema = PriceMath.ema(closes, 20)
            val slope = ema.last() - ema[ema.lastIndex - 5]
            return if (bullish) slope > 0.0 else slope < 0.0
        }
        return true
    }

    fun hasContext(candles: List<MarketCandle>): Boolean =
        divergence(candles, true, false) || divergence(candles, false, false) ||
            divergence(candles, true, true) || divergence(candles, false, true)

    fun evaluate(
        candles: List<MarketCandle>,
        mode: SignalMode = SignalMode.ACTIVE
    ): FiveStrategyDecision {
        val found = RsiDivergencePattern.values().mapNotNull { evaluatePattern(candles, it) }
        return found.maxByOrNull { it.score } ?: a15Wait(
            NAME, MarketRegime.RSI_DIVERGENCE,
            "لم يكتمل اختلاف مؤكد بين حركة السعر وRSI مع إغلاق تأكيدي."
        )
    }

    fun evaluatePattern(candles: List<MarketCandle>, pattern: RsiDivergencePattern): FiveStrategyDecision? {
        if (candles.size < MIN_HISTORY || candles.any { !it.isValid() }) return null
        val bullish = pattern == RsiDivergencePattern.REGULAR_BULLISH ||
            pattern == RsiDivergencePattern.HIDDEN_BULLISH
        val hidden = pattern == RsiDivergencePattern.HIDDEN_BULLISH ||
            pattern == RsiDivergencePattern.HIDDEN_BEARISH
        if (!divergence(candles, bullish, hidden)) return null
        val last = candles.last()
        val previous = candles[candles.lastIndex - 1]
        val confirmed = if (bullish) {
            last.close > previous.high && last.close > last.open
        } else {
            last.close < previous.low && last.close < last.open
        }
        if (!confirmed) return null
        val atr = a15Atr(candles)
        val body = abs(last.close - last.open) / atr
        val score = (64.0 + PriceMath.clamp(body / 0.65) * 15.0 +
            (if (hidden) 7.0 else 10.0) +
            (if (PriceMath.candlePosition(last) > 0.78 || PriceMath.candlePosition(last) < 0.22) 5.0 else 0.0))
            .toInt()
        return a15Decision(
            bullish, score, NAME, pattern.label, MarketRegime.RSI_DIVERGENCE,
            "ظهر اختلاف بين قمم/قيعان السعر وRSI، ثم أغلق السعر متجاوزاً محفز التأكيد. لا تُستخدم قيمة RSI منفردة كإشارة."
        )
    }
}

/* -------------------------------------------------------------------------
 * 9. STOCHASTIC OSCILLATOR REVERSAL
 * ---------------------------------------------------------------------- */

enum class StochasticReversalPattern(val label: String) {
    OVERSOLD_KD_CROSS("تقاطع صاعد من منطقة التشبع البيعي"),
    OVERBOUGHT_KD_CROSS("تقاطع هابط من منطقة التشبع الشرائي"),
    OVERSOLD_RECOVERY_BREAK("استعادة مستوى 20 ثم كسر قمة قريبة"),
    OVERBOUGHT_ROLLDOWN_BREAK("هبوط من 80 ثم كسر قاع قريب")
}

object StochasticReversalEngine {
    private const val NAME = "Stochastic Oscillator Reversal"

    private fun kValues(candles: List<MarketCandle>, period: Int = 14): DoubleArray =
        DoubleArray(candles.size) { index ->
            if (index + 1 < period) Double.NaN else {
                val window = candles.subList(index - period + 1, index + 1)
                val high = window.maxOf { it.high }
                val low = window.minOf { it.low }
                if (high - low <= 1e-12) 50.0
                else ((candles[index].close - low) / (high - low) * 100.0).coerceIn(0.0, 100.0)
            }
        }

    private fun dValues(k: DoubleArray): DoubleArray =
        DoubleArray(k.size) { index ->
            if (index < 2 || (index - 2..index).any { !k[it].isFinite() }) Double.NaN
            else (k[index] + k[index - 1] + k[index - 2]) / 3.0
        }

    fun hasContext(candles: List<MarketCandle>): Boolean {
        if (candles.size < 20 || candles.any { !it.isValid() }) return false
        val k = kValues(candles)
        val d = dValues(k)
        val i = candles.lastIndex
        if (!k[i].isFinite() || !d[i].isFinite() || !k[i - 1].isFinite() || !d[i - 1].isFinite()) return false
        val recent = k.takeLast(6).filter { it.isFinite() }
        val bull = (k[i - 1] <= d[i - 1] && k[i] > d[i] && recent.minOrNull()!! <= 25.0) ||
            (recent.minOrNull()!! <= 12.0 && k[i] >= 25.0)
        val bear = (k[i - 1] >= d[i - 1] && k[i] < d[i] && recent.maxOrNull()!! >= 75.0) ||
            (recent.maxOrNull()!! >= 88.0 && k[i] <= 75.0)
        return bull || bear
    }

    fun evaluate(
        candles: List<MarketCandle>,
        mode: SignalMode = SignalMode.ACTIVE
    ): FiveStrategyDecision {
        val found = StochasticReversalPattern.values().mapNotNull { evaluatePattern(candles, it) }
        return found.maxByOrNull { it.score } ?: a15Wait(
            NAME, MarketRegime.STOCHASTIC_REVERSAL,
            "لم يكتمل تقاطع Stochastic من منطقة تشبع مع تأكيد سعري."
        )
    }

    fun evaluatePattern(candles: List<MarketCandle>, pattern: StochasticReversalPattern): FiveStrategyDecision? {
        if (candles.size < 20 || candles.any { !it.isValid() }) return null
        val k = kValues(candles)
        val d = dValues(k)
        val i = candles.lastIndex
        if (!k[i].isFinite() || !d[i].isFinite() || !k[i - 1].isFinite() || !d[i - 1].isFinite()) return null
        val last = candles[i]
        val previous = candles[i - 1]
        val recent = k.takeLast(6).filter { it.isFinite() }
        val bullish = when (pattern) {
            StochasticReversalPattern.OVERSOLD_KD_CROSS ->
                k[i - 1] <= d[i - 1] && k[i] > d[i] && recent.minOrNull()!! <= 25.0 &&
                    last.close > last.open && last.close >= previous.close
            StochasticReversalPattern.OVERBOUGHT_KD_CROSS ->
                k[i - 1] >= d[i - 1] && k[i] < d[i] && recent.maxOrNull()!! >= 75.0 &&
                    last.close < last.open && last.close <= previous.close
            StochasticReversalPattern.OVERSOLD_RECOVERY_BREAK ->
                recent.minOrNull()!! <= 12.0 && k[i] >= 25.0 &&
                    last.close > previous.high && last.close > last.open
            StochasticReversalPattern.OVERBOUGHT_ROLLDOWN_BREAK ->
                recent.maxOrNull()!! >= 88.0 && k[i] <= 75.0 &&
                    last.close < previous.low && last.close < last.open
        }
        if (!bullish) return null
        val score = (63.0 + PriceMath.clamp(abs(k[i] - k[i - 1]) / 25.0) * 17.0 +
            (if (pattern == StochasticReversalPattern.OVERSOLD_RECOVERY_BREAK ||
                pattern == StochasticReversalPattern.OVERBOUGHT_ROLLDOWN_BREAK) 8.0 else 5.0))
            .toInt()
        val isBull = pattern == StochasticReversalPattern.OVERSOLD_KD_CROSS ||
            pattern == StochasticReversalPattern.OVERSOLD_RECOVERY_BREAK
        return a15Decision(
            isBull, score, NAME, pattern.label, MarketRegime.STOCHASTIC_REVERSAL,
            "تقاطع %K و%D جاء بعد منطقة تشبع، وتوافق معه إغلاق سعري. التشبع وحده ليس إشارة انعكاس."
        )
    }
}

/* -------------------------------------------------------------------------
 * 10. MACD MOMENTUM SHIFT
 * ---------------------------------------------------------------------- */

enum class MacdMomentumPattern(val label: String) {
    SIGNAL_LINE_CROSS("تقاطع MACD مع خط الإشارة"),
    ZERO_LINE_CROSS("عبور خط MACD لخط الصفر"),
    HISTOGRAM_TURN("انعطاف مدرج MACD من الانكماش"),
    HISTOGRAM_CONTINUATION("عودة توسع المدرج بعد تراجع قصير")
}

object MacdMomentumEngine {
    private const val NAME = "MACD Momentum Shift"

    private data class MacdData(val line: DoubleArray, val signal: DoubleArray, val histogram: DoubleArray)

    private fun data(candles: List<MarketCandle>): MacdData? {
        if (candles.size < 35 || candles.any { !it.isValid() }) return null
        val closes = candles.map { it.close }
        val fast = PriceMath.ema(closes, 12)
        val slow = PriceMath.ema(closes, 26)
        val line = DoubleArray(candles.size) { fast[it] - slow[it] }
        val signal = PriceMath.ema(line.toList(), 9)
        val histogram = DoubleArray(candles.size) { line[it] - signal[it] }
        if (!line.last().isFinite() || !signal.last().isFinite()) return null
        return MacdData(line, signal, histogram)
    }

    fun hasContext(candles: List<MarketCandle>): Boolean {
        val m = data(candles) ?: return false
        val i = candles.lastIndex
        val cross = (m.histogram[i - 1] <= 0.0 && m.histogram[i] > 0.0) ||
            (m.histogram[i - 1] >= 0.0 && m.histogram[i] < 0.0)
        val zero = (m.line[i - 1] <= 0.0 && m.line[i] > 0.0) ||
            (m.line[i - 1] >= 0.0 && m.line[i] < 0.0)
        val turn = (m.histogram[i - 2] < m.histogram[i - 1] && m.histogram[i] > m.histogram[i - 1]) ||
            (m.histogram[i - 2] > m.histogram[i - 1] && m.histogram[i] < m.histogram[i - 1])
        return cross || zero || turn
    }

    fun evaluate(
        candles: List<MarketCandle>,
        mode: SignalMode = SignalMode.ACTIVE
    ): FiveStrategyDecision {
        val found = MacdMomentumPattern.values().mapNotNull { evaluatePattern(candles, it) }
        return found.maxByOrNull { it.score } ?: a15Wait(
            NAME, MarketRegime.MACD_SHIFT,
            "لم يظهر تحول موثق في MACD مع تأكيد من إغلاق السعر."
        )
    }

    fun evaluatePattern(candles: List<MarketCandle>, pattern: MacdMomentumPattern): FiveStrategyDecision? {
        val m = data(candles) ?: return null
        val i = candles.lastIndex
        val last = candles[i]
        val previous = candles[i - 1]
        val h0 = m.histogram[i]
        val h1 = m.histogram[i - 1]
        val h2 = m.histogram[i - 2]
        val bullish = when (pattern) {
            MacdMomentumPattern.SIGNAL_LINE_CROSS ->
                h1 <= 0.0 && h0 > 0.0 && last.close > last.open && last.close >= previous.close
            MacdMomentumPattern.ZERO_LINE_CROSS ->
                m.line[i - 1] <= 0.0 && m.line[i] > 0.0 &&
                    h0 > h1 && last.close > last.open
            MacdMomentumPattern.HISTOGRAM_TURN ->
                h2 < h1 && h0 > h1 && h0 < 0.0 &&
                    last.close > last.open && last.close > previous.close
            MacdMomentumPattern.HISTOGRAM_CONTINUATION ->
                h0 > 0.0 && h0 > h1 && h1 < h2 &&
                    last.close > previous.high && last.close > last.open
        }
        val bearish = when (pattern) {
            MacdMomentumPattern.SIGNAL_LINE_CROSS ->
                h1 >= 0.0 && h0 < 0.0 && last.close < last.open && last.close <= previous.close
            MacdMomentumPattern.ZERO_LINE_CROSS ->
                m.line[i - 1] >= 0.0 && m.line[i] < 0.0 &&
                    h0 < h1 && last.close < last.open
            MacdMomentumPattern.HISTOGRAM_TURN ->
                h2 > h1 && h0 < h1 && h0 > 0.0 &&
                    last.close < last.open && last.close < previous.close
            MacdMomentumPattern.HISTOGRAM_CONTINUATION ->
                h0 < 0.0 && h0 < h1 && h1 > h2 &&
                    last.close < previous.low && last.close < last.open
        }
        if (!bullish && !bearish) return null
        val atr = a15Atr(candles)
        val body = abs(last.close - last.open) / atr
        val score = (62.0 + PriceMath.clamp(abs(h0 - h1) / max(atr * 0.08, 1e-9)) * 18.0 +
            PriceMath.clamp(body / 0.7) * 10.0 +
            (if (pattern == MacdMomentumPattern.ZERO_LINE_CROSS) 5.0 else 2.0)).toInt()
        return a15Decision(
            bullish, score, NAME, pattern.label, MarketRegime.MACD_SHIFT,
            "تغيرت بنية خط MACD أو مدرجه، وتوافق التحول مع إغلاق السعر. لا يُعتمد التقاطع دون تأكيد."
        )
    }
}

/* -------------------------------------------------------------------------
 * 11. ICHIMOKU CLOUD STRUCTURE
 * ---------------------------------------------------------------------- */

enum class IchimokuPattern(val label: String) {
    KUMO_BREAKOUT_BULL("إغلاق صاعد أعلى سحابة الكومو"),
    KUMO_BREAKOUT_BEAR("إغلاق هابط أسفل سحابة الكومو"),
    KUMO_RETEST_BULL("إعادة اختبار الحد العلوي للسحابة"),
    KUMO_RETEST_BEAR("إعادة اختبار الحد السفلي للسحابة"),
    TENKAN_KIJUN_CROSS("تقاطع تنكان/كيجون مع اتجاه السحابة"),
    KIJUN_RECLAIM("استعادة خط كيجون")
}

object IchimokuCloudEngine {
    private const val NAME = "Ichimoku Cloud Structure"

    private data class Cloud(val tenkan: Double, val kijun: Double, val top: Double, val bottom: Double)

    private fun cloud(candles: List<MarketCandle>, end: Int): Cloud? {
        if (end + 1 < 52) return null
        val tenkan = a15Midpoint(candles, end, 9)
        val kijun = a15Midpoint(candles, end, 26)
        val spanB = a15Midpoint(candles, end, 52)
        val spanA = (tenkan + kijun) / 2.0
        if (!tenkan.isFinite() || !kijun.isFinite() || !spanA.isFinite() || !spanB.isFinite()) return null
        return Cloud(tenkan, kijun, max(spanA, spanB), min(spanA, spanB))
    }

    fun hasContext(candles: List<MarketCandle>): Boolean {
        if (candles.size < 53 || candles.any { !it.isValid() }) return false
        val i = candles.lastIndex
        val now = cloud(candles, i) ?: return false
        val before = cloud(candles, i - 1) ?: return false
        val last = candles[i]
        val atr = a15Atr(candles)
        if (!atr.isFinite()) return false
        return (last.close > now.top && candles[i - 1].close <= before.top) ||
            (last.close < now.bottom && candles[i - 1].close >= before.bottom) ||
            (last.low <= now.top + atr * 0.25 && last.close > now.top) ||
            (last.high >= now.bottom - atr * 0.25 && last.close < now.bottom) ||
            (now.tenkan > now.kijun && before.tenkan <= before.kijun) ||
            (now.tenkan < now.kijun && before.tenkan >= before.kijun) ||
            (candles[i - 1].close <= before.kijun && last.close > now.kijun) ||
            (candles[i - 1].close >= before.kijun && last.close < now.kijun)
    }

    fun evaluate(
        candles: List<MarketCandle>,
        mode: SignalMode = SignalMode.ACTIVE
    ): FiveStrategyDecision {
        val found = IchimokuPattern.values().mapNotNull { evaluatePattern(candles, it) }
        return found.maxByOrNull { it.score } ?: a15Wait(
            NAME, MarketRegime.ICHIMOKU,
            "السعر لم يؤكد اختراق السحابة أو إعادة اختبارها أو تقاطع خطوط إيشيموكو."
        )
    }

    fun evaluatePattern(candles: List<MarketCandle>, pattern: IchimokuPattern): FiveStrategyDecision? {
        if (candles.size < 53 || candles.any { !it.isValid() }) return null
        val i = candles.lastIndex
        val last = candles[i]
        val previous = candles[i - 1]
        val now = cloud(candles, i) ?: return null
        val before = cloud(candles, i - 1) ?: return null
        val atr = a15Atr(candles)
        if (!atr.isFinite()) return null
        val bullish = when (pattern) {
            IchimokuPattern.KUMO_BREAKOUT_BULL ->
                previous.close <= before.top && last.close > now.top + atr * 0.03 &&
                    last.close > last.open
            IchimokuPattern.KUMO_BREAKOUT_BEAR ->
                previous.close >= before.bottom && last.close < now.bottom - atr * 0.03 &&
                    last.close < last.open
            IchimokuPattern.KUMO_RETEST_BULL ->
                previous.close > before.top && last.low <= now.top + atr * 0.24 &&
                    last.close > now.top && last.close > last.open
            IchimokuPattern.KUMO_RETEST_BEAR ->
                previous.close < before.bottom && last.high >= now.bottom - atr * 0.24 &&
                    last.close < now.bottom && last.close < last.open
            IchimokuPattern.TENKAN_KIJUN_CROSS ->
                ((now.tenkan > now.kijun && before.tenkan <= before.kijun && last.close > now.top && last.close > last.open) ||
                    (now.tenkan < now.kijun && before.tenkan >= before.kijun && last.close < now.bottom && last.close < last.open))
            IchimokuPattern.KIJUN_RECLAIM ->
                ((previous.close <= before.kijun && last.close > now.kijun && last.close > now.top && last.close > last.open) ||
                    (previous.close >= before.kijun && last.close < now.kijun && last.close < now.bottom && last.close < last.open))
        }
        if (!bullish) return null
        val isBull = when (pattern) {
            IchimokuPattern.KUMO_BREAKOUT_BULL, IchimokuPattern.KUMO_RETEST_BULL -> true
            IchimokuPattern.KUMO_BREAKOUT_BEAR, IchimokuPattern.KUMO_RETEST_BEAR -> false
            IchimokuPattern.TENKAN_KIJUN_CROSS -> now.tenkan > now.kijun
            IchimokuPattern.KIJUN_RECLAIM -> last.close > now.kijun
        }
        val body = abs(last.close - last.open) / atr
        val score = (64.0 + PriceMath.clamp(body / 0.8) * 14.0 +
            (if (pattern == IchimokuPattern.KUMO_RETEST_BULL || pattern == IchimokuPattern.KUMO_RETEST_BEAR) 8.0 else 5.0) +
            (if (abs(now.tenkan - now.kijun) / atr > 0.12) 5.0 else 0.0)).toInt()
        return a15Decision(
            isBull, score, NAME, pattern.label, MarketRegime.ICHIMOKU,
            "تم استخدام خطوط تنكان/كيجون وسحابة الكومو المحسوبة من الشموع المكتملة؛ لم تُستخدم قيم مستقبلية مزاحة."
        )
    }
}

/* -------------------------------------------------------------------------
 * 12. PARABOLIC SAR TREND FLIP
 * ---------------------------------------------------------------------- */

enum class ParabolicSarPattern(val label: String) {
    BULLISH_TREND_FLIP("انعكاس SAR إلى الاتجاه الصاعد"),
    BEARISH_TREND_FLIP("انعكاس SAR إلى الاتجاه الهابط"),
    BULLISH_SAR_RETEST("ارتداد صاعد من موضع SAR"),
    BEARISH_SAR_RETEST("ارتداد هابط من موضع SAR")
}

object ParabolicSarEngine {
    private const val NAME = "Parabolic SAR Trend Flip"

    private data class State(
        val previousTrend: Int,
        val trend: Int,
        val sar: Double,
        val acceleration: Double
    )

    private fun state(candles: List<MarketCandle>): State? {
        if (candles.size < 12 || candles.any { !it.isValid() }) return null
        var trend = if (candles[1].close >= candles[0].close) 1 else -1
        var sar = if (trend > 0) min(candles[0].low, candles[1].low)
            else max(candles[0].high, candles[1].high)
        var extreme = if (trend > 0) max(candles[0].high, candles[1].high)
            else min(candles[0].low, candles[1].low)
        var acceleration = 0.02
        var previousTrend = trend
        for (i in 2 until candles.size) {
            previousTrend = trend
            var candidate = sar + acceleration * (extreme - sar)
            if (trend > 0) {
                candidate = min(candidate, min(candles[i - 1].low, candles[i - 2].low))
                if (candles[i].low < candidate) {
                    trend = -1
                    sar = extreme
                    extreme = candles[i].low
                    acceleration = 0.02
                } else {
                    sar = candidate
                    if (candles[i].high > extreme) {
                        extreme = candles[i].high
                        acceleration = min(0.20, acceleration + 0.02)
                    }
                }
            } else {
                candidate = max(candidate, max(candles[i - 1].high, candles[i - 2].high))
                if (candles[i].high > candidate) {
                    trend = 1
                    sar = extreme
                    extreme = candles[i].high
                    acceleration = 0.02
                } else {
                    sar = candidate
                    if (candles[i].low < extreme) {
                        extreme = candles[i].low
                        acceleration = min(0.20, acceleration + 0.02)
                    }
                }
            }
        }
        return State(previousTrend, trend, sar, acceleration)
    }

    fun hasContext(candles: List<MarketCandle>): Boolean {
        val s = state(candles) ?: return false
        val last = candles.last()
        val atr = a15Atr(candles)
        if (!atr.isFinite()) return false
        val flip = s.previousTrend != s.trend
        val touch = if (s.trend > 0) {
            last.low <= s.sar + atr * 0.32 && last.close > s.sar && last.close > last.open
        } else {
            last.high >= s.sar - atr * 0.32 && last.close < s.sar && last.close < last.open
        }
        return flip || touch
    }

    fun evaluate(
        candles: List<MarketCandle>,
        mode: SignalMode = SignalMode.ACTIVE
    ): FiveStrategyDecision {
        val found = ParabolicSarPattern.values().mapNotNull { evaluatePattern(candles, it) }
        return found.maxByOrNull { it.score } ?: a15Wait(
            NAME, MarketRegime.PARABOLIC_SAR,
            "لم يحدث انقلاب اتجاه SAR أو إعادة اختبار صالحة لموضعه."
        )
    }

    fun evaluatePattern(candles: List<MarketCandle>, pattern: ParabolicSarPattern): FiveStrategyDecision? {
        val s = state(candles) ?: return null
        val last = candles.last()
        val atr = a15Atr(candles)
        if (!atr.isFinite()) return null
        val bullish = when (pattern) {
            ParabolicSarPattern.BULLISH_TREND_FLIP ->
                s.previousTrend < 0 && s.trend > 0 && last.close > s.sar && last.close > last.open
            ParabolicSarPattern.BEARISH_TREND_FLIP ->
                s.previousTrend > 0 && s.trend < 0 && last.close < s.sar && last.close < last.open
            ParabolicSarPattern.BULLISH_SAR_RETEST ->
                s.trend > 0 && last.low <= s.sar + atr * 0.32 &&
                    last.close > s.sar && last.close > last.open
            ParabolicSarPattern.BEARISH_SAR_RETEST ->
                s.trend < 0 && last.high >= s.sar - atr * 0.32 &&
                    last.close < s.sar && last.close < last.open
        }
        if (!bullish) return null
        val isBull = pattern == ParabolicSarPattern.BULLISH_TREND_FLIP ||
            pattern == ParabolicSarPattern.BULLISH_SAR_RETEST
        val score = (64.0 + PriceMath.clamp(s.acceleration / 0.16) * 12.0 +
            PriceMath.clamp(abs(last.close - s.sar) / atr) * 8.0 +
            (if (s.previousTrend != s.trend) 9.0 else 4.0)).toInt()
        return a15Decision(
            isBull, score, NAME, pattern.label, MarketRegime.PARABOLIC_SAR,
            "تغير موضع SAR بالنسبة للسعر أو أعاد السعر اختباره مع إغلاق في اتجاه المحرك."
        )
    }
}

/* -------------------------------------------------------------------------
 * 13. DONCHIAN CHANNEL BREAKOUT
 * ---------------------------------------------------------------------- */

enum class DonchianBreakoutPattern(val label: String) {
    UPPER_CHANNEL_BREAK("إغلاق أعلى قناة دونشيان"),
    LOWER_CHANNEL_BREAK("إغلاق أسفل قناة دونشيان"),
    UPPER_CHANNEL_RETEST("إعادة اختبار حد القناة العلوي"),
    LOWER_CHANNEL_RETEST("إعادة اختبار حد القناة السفلي")
}

object DonchianChannelEngine {
    private const val NAME = "Donchian Channel Breakout"

    private data class Channel(val upper: Double, val lower: Double, val atr: Double)

    private fun channel(candles: List<MarketCandle>, exclude: Int = 1): Channel? {
        if (candles.size < 25 || candles.any { !it.isValid() }) return null
        val prior = candles.dropLast(exclude).takeLast(20)
        if (prior.size < 20) return null
        val atr = a15Atr(candles)
        if (!atr.isFinite()) return null
        return Channel(prior.maxOf { it.high }, prior.minOf { it.low }, atr)
    }

    fun hasContext(candles: List<MarketCandle>): Boolean {
        val ch = channel(candles, 1) ?: return false
        val last = candles.last()
        val bodyAtr = abs(last.close - last.open) / ch.atr
        val previousChannel = channel(candles, 2)
        // Strong impulses belong to Momentum Breakout and are claimed before
        // this moderate Donchian continuation channel route.
        val breakout = ((last.close > ch.upper + ch.atr * 0.04) ||
            (last.close < ch.lower - ch.atr * 0.04)) && bodyAtr in 0.12..0.49
        val retest = if (previousChannel == null) false else {
            val priorBar = candles[candles.lastIndex - 1]
            (priorBar.close > previousChannel.upper + ch.atr * 0.04 &&
                last.low <= previousChannel.upper + ch.atr * 0.24 && last.close > previousChannel.upper) ||
                (priorBar.close < previousChannel.lower - ch.atr * 0.04 &&
                    last.high >= previousChannel.lower - ch.atr * 0.24 && last.close < previousChannel.lower)
        }
        return breakout || retest
    }

    fun evaluate(
        candles: List<MarketCandle>,
        mode: SignalMode = SignalMode.ACTIVE
    ): FiveStrategyDecision {
        val found = DonchianBreakoutPattern.values().mapNotNull { evaluatePattern(candles, it) }
        return found.maxByOrNull { it.score } ?: a15Wait(
            NAME, MarketRegime.DONCHIAN,
            "لم يغلق السعر خارج قناة العشرين شمعة أو يؤكد إعادة اختبارها."
        )
    }

    fun evaluatePattern(candles: List<MarketCandle>, pattern: DonchianBreakoutPattern): FiveStrategyDecision? {
        val ch = channel(candles, if (pattern == DonchianBreakoutPattern.UPPER_CHANNEL_RETEST ||
            pattern == DonchianBreakoutPattern.LOWER_CHANNEL_RETEST) 2 else 1) ?: return null
        val i = candles.lastIndex
        val last = candles[i]
        val previous = candles[i - 1]
        val bullish = when (pattern) {
            DonchianBreakoutPattern.UPPER_CHANNEL_BREAK ->
                last.close > ch.upper + ch.atr * 0.04 && last.close > last.open &&
                    abs(last.close - last.open) / ch.atr in 0.12..0.72
            DonchianBreakoutPattern.LOWER_CHANNEL_BREAK ->
                last.close < ch.lower - ch.atr * 0.04 && last.close < last.open &&
                    abs(last.close - last.open) / ch.atr in 0.12..0.72
            DonchianBreakoutPattern.UPPER_CHANNEL_RETEST ->
                previous.close > ch.upper + ch.atr * 0.04 &&
                    last.low <= ch.upper + ch.atr * 0.24 &&
                    last.close > ch.upper && last.close > last.open
            DonchianBreakoutPattern.LOWER_CHANNEL_RETEST ->
                previous.close < ch.lower - ch.atr * 0.04 &&
                    last.high >= ch.lower - ch.atr * 0.24 &&
                    last.close < ch.lower && last.close < last.open
        }
        if (!bullish) return null
        val isBull = pattern == DonchianBreakoutPattern.UPPER_CHANNEL_BREAK ||
            pattern == DonchianBreakoutPattern.UPPER_CHANNEL_RETEST
        val body = abs(last.close - last.open) / ch.atr
        val score = (63.0 + PriceMath.clamp(body / 0.65) * 16.0 +
            (if (pattern == DonchianBreakoutPattern.UPPER_CHANNEL_RETEST ||
                pattern == DonchianBreakoutPattern.LOWER_CHANNEL_RETEST) 8.0 else 5.0)).toInt()
        return a15Decision(
            isBull, score, NAME, pattern.label, MarketRegime.DONCHIAN,
            "تم كسر أعلى/أدنى نطاق العشرين شمعة أو إعادة اختباره. يشترط المحرك إغلاقاً خارج القناة ولا يدمج إشارات محركات أخرى."
        )
    }
}

/* -------------------------------------------------------------------------
 * 14. KELTNER ATR CHANNEL BREAKOUT
 * ---------------------------------------------------------------------- */

enum class KeltnerBreakoutPattern(val label: String) {
    UPPER_CHANNEL_EXPANSION("توسع وإغلاق أعلى قناة كيلتنر"),
    LOWER_CHANNEL_EXPANSION("توسع وإغلاق أسفل قناة كيلتنر"),
    UPPER_CHANNEL_RETEST("إعادة اختبار القناة العلوية"),
    LOWER_CHANNEL_RETEST("إعادة اختبار القناة السفلية")
}

object KeltnerChannelEngine {
    private const val NAME = "Keltner Channel Breakout"

    private data class Bands(val upper: Double, val lower: Double, val middle: Double, val atr: Double)

    private fun bands(candles: List<MarketCandle>, end: Int = candles.lastIndex): Bands? {
        if (candles.size < 25 || end < 20) return null
        val closes = candles.take(end + 1).map { it.close }
        val ema = PriceMath.ema(closes, 20).last()
        val atr = a15Atr(candles.take(end + 1))
        if (!ema.isFinite() || !atr.isFinite()) return null
        return Bands(ema + atr * 1.5, ema - atr * 1.5, ema, atr)
    }

    fun hasContext(candles: List<MarketCandle>): Boolean {
        if (candles.size < 25 || candles.any { !it.isValid() }) return false
        val current = bands(candles) ?: return false
        val previous = bands(candles, candles.lastIndex - 1) ?: return false
        val last = candles.last()
        val prior = candles[candles.lastIndex - 1]
        val bodyAtr = abs(last.close - last.open) / current.atr
        val expansion = ((last.close > current.upper) || (last.close < current.lower)) &&
            bodyAtr in 0.15..0.85
        val retest = (prior.close > previous.upper && last.low <= current.upper + current.atr * 0.25 &&
            last.close > current.upper - current.atr * 0.05) ||
            (prior.close < previous.lower && last.high >= current.lower - current.atr * 0.25 &&
                last.close < current.lower + current.atr * 0.05)
        return expansion || retest
    }

    fun evaluate(
        candles: List<MarketCandle>,
        mode: SignalMode = SignalMode.ACTIVE
    ): FiveStrategyDecision {
        val found = KeltnerBreakoutPattern.values().mapNotNull { evaluatePattern(candles, it) }
        return found.maxByOrNull { it.score } ?: a15Wait(
            NAME, MarketRegime.KELTNER,
            "لم يثبت إغلاق خارج قناة كيلتنر أو نجاح إعادة اختبارها."
        )
    }

    fun evaluatePattern(candles: List<MarketCandle>, pattern: KeltnerBreakoutPattern): FiveStrategyDecision? {
        if (candles.size < 25 || candles.any { !it.isValid() }) return null
        val i = candles.lastIndex
        val last = candles[i]
        val prior = candles[i - 1]
        val current = bands(candles) ?: return null
        val previous = bands(candles, i - 1) ?: return null
        val bullish = when (pattern) {
            KeltnerBreakoutPattern.UPPER_CHANNEL_EXPANSION ->
                last.close > current.upper && last.close > last.open &&
                    abs(last.close - last.open) / current.atr in 0.15..0.85
            KeltnerBreakoutPattern.LOWER_CHANNEL_EXPANSION ->
                last.close < current.lower && last.close < last.open &&
                    abs(last.close - last.open) / current.atr in 0.15..0.85
            KeltnerBreakoutPattern.UPPER_CHANNEL_RETEST ->
                prior.close > previous.upper && last.low <= current.upper + current.atr * 0.25 &&
                    last.close > current.upper - current.atr * 0.05 && last.close > last.open
            KeltnerBreakoutPattern.LOWER_CHANNEL_RETEST ->
                prior.close < previous.lower && last.high >= current.lower - current.atr * 0.25 &&
                    last.close < current.lower + current.atr * 0.05 && last.close < last.open
        }
        if (!bullish) return null
        val isBull = pattern == KeltnerBreakoutPattern.UPPER_CHANNEL_EXPANSION ||
            pattern == KeltnerBreakoutPattern.UPPER_CHANNEL_RETEST
        val body = abs(last.close - last.open) / current.atr
        val score = (62.0 + PriceMath.clamp(body / 0.8) * 15.0 +
            (if (pattern == KeltnerBreakoutPattern.UPPER_CHANNEL_RETEST ||
                pattern == KeltnerBreakoutPattern.LOWER_CHANNEL_RETEST) 8.0 else 4.0) +
            PriceMath.clamp(abs(last.close - current.middle) / current.atr) * 4.0).toInt()
        return a15Decision(
            isBull, score, NAME, pattern.label, MarketRegime.KELTNER,
            "توسع السعر خارج قناة EMA20 مع نطاق ATR أو إعادة اختبار القناة. هذا محرك قناة تقلب وليس تصويتاً مع Bollinger."
        )
    }
}

/* -------------------------------------------------------------------------
 * 15. HEIKIN-ASHI TREND TRANSITION
 * ---------------------------------------------------------------------- */

enum class HeikinAshiPattern(val label: String) {
    BULLISH_COLOR_FLIP("تحول شمعة هيكن آشي إلى الصعود"),
    BEARISH_COLOR_FLIP("تحول شمعة هيكن آشي إلى الهبوط"),
    BULLISH_DOJI_BREAK("كسر صاعد بعد تردد هيكن آشي"),
    BEARISH_DOJI_BREAK("كسر هابط بعد تردد هيكن آشي"),
    THREE_BAR_ALIGNMENT("تتابع ثلاث شموع هيكن آشي في اتجاه واحد")
}

object HeikinAshiEngine {
    private const val NAME = "Heikin-Ashi Trend Transition"

    private data class HaBar(val open: Double, val close: Double, val high: Double, val low: Double)

    private fun bars(candles: List<MarketCandle>): List<HaBar> {
        if (candles.isEmpty()) return emptyList()
        val result = ArrayList<HaBar>(candles.size)
        var priorOpen = (candles[0].open + candles[0].close) / 2.0
        var priorClose = (candles[0].open + candles[0].high + candles[0].low + candles[0].close) / 4.0
        result += HaBar(
            priorOpen, priorClose,
            max(candles[0].high, max(priorOpen, priorClose)),
            min(candles[0].low, min(priorOpen, priorClose))
        )
        for (i in 1 until candles.size) {
            val c = candles[i]
            val haClose = (c.open + c.high + c.low + c.close) / 4.0
            val haOpen = (priorOpen + priorClose) / 2.0
            result += HaBar(
                haOpen, haClose,
                max(c.high, max(haOpen, haClose)),
                min(c.low, min(haOpen, haClose))
            )
            priorOpen = haOpen
            priorClose = haClose
        }
        return result
    }

    fun hasContext(candles: List<MarketCandle>): Boolean {
        if (candles.size < 8 || candles.any { !it.isValid() }) return false
        val ha = bars(candles)
        val i = ha.lastIndex
        val atr = a15Atr(candles)
        if (!atr.isFinite()) return false
        val previous = ha[i - 1]
        val last = ha[i]
        val flip = (previous.close <= previous.open && last.close > last.open) ||
            (previous.close >= previous.open && last.close < last.open)
        val dojiThenBreak = abs(previous.close - previous.open) <= atr * 0.12
        val priorHigh = candles.dropLast(1).takeLast(3).maxOf { it.high }
        val priorLow = candles.dropLast(1).takeLast(3).minOf { it.low }
        val breakAfterDoji = dojiThenBreak &&
            ((last.close > last.open && candles.last().close > priorHigh) ||
                (last.close < last.open && candles.last().close < priorLow))
        val three = ha.takeLast(3)
        val priorDoji = ha.dropLast(3).takeLast(5).any {
            abs(it.close - it.open) <= atr * 0.10
        }
        val threeBarRun = priorDoji && (
            (three.all { it.close > it.open } && candles.last().close > candles[candles.lastIndex - 1].high) ||
                (three.all { it.close < it.open } && candles.last().close < candles[candles.lastIndex - 1].low)
            )
        return flip || breakAfterDoji || threeBarRun
    }

    fun evaluate(
        candles: List<MarketCandle>,
        mode: SignalMode = SignalMode.ACTIVE
    ): FiveStrategyDecision {
        val found = HeikinAshiPattern.values().mapNotNull { evaluatePattern(candles, it) }
        return found.maxByOrNull { it.score } ?: a15Wait(
            NAME, MarketRegime.HEIKIN_ASHI,
            "لم يظهر تحول لون مؤكد أو كسر بعد شمعة تردد في هيكن آشي."
        )
    }

    fun evaluatePattern(candles: List<MarketCandle>, pattern: HeikinAshiPattern): FiveStrategyDecision? {
        if (candles.size < 8 || candles.any { !it.isValid() }) return null
        val ha = bars(candles)
        val i = ha.lastIndex
        val last = ha[i]
        val previous = ha[i - 1]
        val atr = a15Atr(candles)
        if (!atr.isFinite()) return null
        val bullish = when (pattern) {
            HeikinAshiPattern.BULLISH_COLOR_FLIP ->
                previous.close <= previous.open && last.close > last.open &&
                    last.close - last.open >= atr * 0.18 &&
                    candles.last().close > candles[candles.lastIndex - 1].close
            HeikinAshiPattern.BEARISH_COLOR_FLIP ->
                previous.close >= previous.open && last.close < last.open &&
                    last.open - last.close >= atr * 0.18 &&
                    candles.last().close < candles[candles.lastIndex - 1].close
            HeikinAshiPattern.BULLISH_DOJI_BREAK ->
                abs(previous.close - previous.open) <= atr * 0.12 &&
                    last.close > last.open &&
                    candles.last().close > candles.dropLast(1).takeLast(3).maxOf { it.high }
            HeikinAshiPattern.BEARISH_DOJI_BREAK ->
                abs(previous.close - previous.open) <= atr * 0.12 &&
                    last.close < last.open &&
                    candles.last().close < candles.dropLast(1).takeLast(3).minOf { it.low }
            HeikinAshiPattern.THREE_BAR_ALIGNMENT -> {
                val three = ha.takeLast(3)
                val priorDoji = ha.dropLast(3).takeLast(5).any {
                    abs(it.close - it.open) <= atr * 0.10
                }
                priorDoji && three.all { it.close > it.open } &&
                    candles.last().close > candles[candles.lastIndex - 1].high ||
                    (priorDoji && three.all { it.close < it.open } &&
                        candles.last().close < candles[candles.lastIndex - 1].low)
            }
        }
        if (!bullish) return null
        val isBull = when (pattern) {
            HeikinAshiPattern.BULLISH_COLOR_FLIP, HeikinAshiPattern.BULLISH_DOJI_BREAK -> true
            HeikinAshiPattern.BEARISH_COLOR_FLIP, HeikinAshiPattern.BEARISH_DOJI_BREAK -> false
            HeikinAshiPattern.THREE_BAR_ALIGNMENT -> last.close > last.open
        }
        val body = abs(last.close - last.open) / atr
        val score = (62.0 + PriceMath.clamp(body / 0.65) * 16.0 +
            (if (pattern == HeikinAshiPattern.THREE_BAR_ALIGNMENT) 7.0 else 5.0)).toInt()
        return a15Decision(
            isBull, score, NAME, pattern.label, MarketRegime.HEIKIN_ASHI,
            "تم تحليل شموع Heikin-Ashi المشتقة من OHLC المكتمل لتأكيد انتقال اللون/الزخم. لا تُستبدل بها بيانات الشموع الأصلية."
        )
    }
}

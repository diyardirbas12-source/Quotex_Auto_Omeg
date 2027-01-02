package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class MarketRegime(val label: String, val strategyName: String) {
    STRONG_TREND("اتجاه قوي", "Williams Alligator"),
    ORDERLY_TREND("اتجاه منتظم", "EMA Pullback"),
    RANGE("سوق عرضي", "Bollinger Reversal"),
    BREAKOUT("اختراق مؤكد", "Donchian Breakout"),
    SWEEP("اصطياد سيولة / اختراق كاذب", "False Breakout"),
    UNSTABLE("سوق غير مستقر", "لا يوجد محرك مناسب"),
    INSUFFICIENT("بيانات غير كافية", "لا يوجد محرك مناسب")
}

data class FiveStrategyDecision(
    val direction: AlligatorDirection,
    val score: Int,
    val strategyName: String,
    val setup: String,
    val regime: MarketRegime,
    val reason: String
) {
    val hasSignal: Boolean get() = direction != AlligatorDirection.WAIT
}

/** Chooses one engine by market regime. Engines never vote or fall back to each other. */
object FiveStrategyCoordinator {
    const val MIN_CANDLES = 55

    fun evaluate(
        candles: List<AlligatorCandle>,
        mode: AlligatorMode = AlligatorMode.FREQUENT
    ): FiveStrategyDecision {
        if (candles.size < MIN_CANDLES) {
            return wait(MarketRegime.INSUFFICIENT,
                "يلزم 55 شمعة مغلقة على الأقل؛ لا أستنتج بيانات غير ظاهرة.")
        }
        if (candles.any { !it.isValid() }) {
            return wait(MarketRegime.UNSTABLE, "قراءة OHLC غير متسقة؛ تم إيقاف جميع المحركات.")
        }

        val regime = MarketRegimeClassifier.classify(candles)
        val selected = when (regime) {
            MarketRegime.STRONG_TREND -> AlligatorEngine.evaluate(candles, mode).let { result ->
                FiveStrategyDecision(
                    result.direction, result.score, "Williams Alligator",
                    result.pattern?.label ?: "لا يوجد تفعيل", regime, result.reason
                )
            }
            MarketRegime.ORDERLY_TREND -> EmaPullbackEngine.evaluate(candles, mode)
            MarketRegime.RANGE -> BollingerReversalEngine.evaluate(candles, mode)
            MarketRegime.BREAKOUT -> DonchianBreakoutEngine.evaluate(candles, mode)
            MarketRegime.SWEEP -> FalseBreakoutEngine.evaluate(candles, mode)
            MarketRegime.UNSTABLE, MarketRegime.INSUFFICIENT ->
                wait(regime, "لم تتطابق حالة السوق مع بيئة مناسبة لأي محرك.")
        }

        if (!selected.hasSignal) return selected
        if (selected.score < mode.minimumScore) {
            return selected.copy(
                direction = AlligatorDirection.WAIT,
                reason = "المحرك " + selected.strategyName + " وجد إعداداً، لكن الجودة " +
                    selected.score + "/100 أقل من حد " + mode.minimumScore + " في وضع " + mode.label + "."
            )
        }
        return selected
    }

    private fun wait(regime: MarketRegime, reason: String) = FiveStrategyDecision(
        AlligatorDirection.WAIT, 0, regime.strategyName, "WAIT", regime, reason
    )
}

/** Regime selection is separate from entry logic. Sweep/breakout precede trend. */
object MarketRegimeClassifier {
    fun classify(candles: List<AlligatorCandle>): MarketRegime {
        if (candles.size < FiveStrategyCoordinator.MIN_CANDLES ||
            candles.any { !it.isValid() }
        ) return MarketRegime.INSUFFICIENT

        val atr = PriceMath.atr(candles, 14)
        if (!atr.isFinite() || atr <= 1e-8) return MarketRegime.UNSTABLE

        val last = candles.last()
        val previousWindow = candles.dropLast(1).takeLast(20)
        val priorHigh = previousWindow.maxOf { it.high }
        val priorLow = previousWindow.minOf { it.low }
        val body = abs(last.close - last.open)
        val upperWick = last.high - max(last.open, last.close)
        val lowerWick = min(last.open, last.close) - last.low
        val range = last.high - last.low
        val closePosition = if (range > 1e-9) (last.close - last.low) / range else 0.5

        if (FalseBreakoutEngine.hasAnySweep(candles)) return MarketRegime.SWEEP

        if (DonchianBreakoutEngine.hasAnyBreakout(candles)) return MarketRegime.BREAKOUT
        if (BollingerReversalEngine.hasSqueezeRelease(candles)) return MarketRegime.RANGE

        val recent = candles.takeLast(30)
        val path = recent.zipWithNext().sumOf { pair -> abs(pair.second.close - pair.first.close) }
        val efficiency = if (path <= 1e-9) 0.0 else abs(recent.last().close - recent.first().close) / path
        val closes = candles.map { it.close }
        val ema20 = PriceMath.ema(closes, 20)
        val ema50 = PriceMath.ema(closes, 50)
        val separation = abs(ema20.last() - ema50.last()) / atr
        val slope = abs(ema20.last() - ema20[ema20.lastIndex - 5]) / atr
        val trendDirection = (ema20.last() - ema50.last()) *
            (ema20.last() - ema20[ema20.lastIndex - 5])

        if (efficiency >= 0.43 && separation >= 0.38 && slope >= 0.11 &&
            trendDirection > 0.0
        ) return MarketRegime.STRONG_TREND

        // A recent confirmed EMA20/EMA50 crossover followed by a pullback
        // belongs to the EMA engine even before the longer trend thresholds mature.
        if (EmaPullbackEngine.hasRecentCross(candles)) return MarketRegime.ORDERLY_TREND

        if (efficiency >= 0.29 && separation >= 0.18 && slope >= 0.045 &&
            trendDirection > 0.0
        ) return MarketRegime.ORDERLY_TREND

        val rangeWindow = candles.takeLast(20)
        val rangeWidthInAtr = (rangeWindow.maxOf { it.high } - rangeWindow.minOf { it.low }) / atr
        if (efficiency <= 0.24 || (rangeWidthInAtr <= 5.2 && separation < 0.24)) {
            return MarketRegime.RANGE
        }
        return MarketRegime.UNSTABLE
    }
}

enum class EmaEntryPattern(val label: String) {
    EMA20_PULLBACK("ارتداد EMA20"),
    EMA50_RECLAIM("استعادة EMA50"),
    CROSS_RETEST("إعادة اختبار تقاطع EMA20/EMA50")
}

object EmaPullbackEngine {
    fun evaluate(candles: List<AlligatorCandle>, mode: AlligatorMode): FiveStrategyDecision {
        val candidates = EmaEntryPattern.values().mapNotNull { evaluatePattern(candles, it, mode) }
        return candidates.maxByOrNull { it.score }
            ?: rejected("لا يوجد ارتداد أو استعادة أو إعادة اختبار EMA مكتملة.")
    }

    /** Evaluate one pattern in isolation; null means that pattern did not trigger. */
    fun evaluatePattern(
        candles: List<AlligatorCandle>,
        pattern: EmaEntryPattern,
        mode: AlligatorMode = AlligatorMode.FREQUENT
    ): FiveStrategyDecision? {
        if (candles.size < 55 || candles.any { !it.isValid() }) return null
        val closes = candles.map { it.close }
        val fast = PriceMath.ema(closes, 20)
        val slow = PriceMath.ema(closes, 50)
        val atr = PriceMath.atr(candles, 14)
        val i = candles.lastIndex
        if (!atr.isFinite() || atr <= 1e-9) return null
        val last = candles[i]
        val previous = candles[i - 1]
        val bullish = fast[i] > slow[i] &&
            fast[i] > fast[i - 5] && slow[i] >= slow[i - 5]
        val bearish = fast[i] < slow[i] &&
            fast[i] < fast[i - 5] && slow[i] <= slow[i - 5]
        val bodyAtr = abs(last.close - last.open) / atr
        val distanceFast = abs(last.close - fast[i]) / atr

        val bull = when (pattern) {
            EmaEntryPattern.EMA20_PULLBACK ->
                bullish && last.low <= fast[i] + atr * 0.28 &&
                    last.close > fast[i] && last.close > last.open &&
                    last.close >= previous.close && distanceFast <= 1.10
            EmaEntryPattern.EMA50_RECLAIM ->
                bullish && previous.close <= slow[i - 1] + atr * 0.08 &&
                    last.close > slow[i] + atr * 0.04 &&
                    last.close > last.open && distanceFast <= 1.35
            EmaEntryPattern.CROSS_RETEST ->
                bullish && hadBullishCross(fast, slow, i) &&
                    last.low <= fast[i] + atr * 0.32 &&
                    last.close > fast[i] && last.close > last.open &&
                    distanceFast <= 0.90
        }
        val bear = when (pattern) {
            EmaEntryPattern.EMA20_PULLBACK ->
                bearish && last.high >= fast[i] - atr * 0.28 &&
                    last.close < fast[i] && last.close < last.open &&
                    last.close <= previous.close && distanceFast <= 1.10
            EmaEntryPattern.EMA50_RECLAIM ->
                bearish && previous.close >= slow[i - 1] - atr * 0.08 &&
                    last.close < slow[i] - atr * 0.04 &&
                    last.close < last.open && distanceFast <= 1.35
            EmaEntryPattern.CROSS_RETEST ->
                bearish && hadBearishCross(fast, slow, i) &&
                    last.high >= fast[i] - atr * 0.32 &&
                    last.close < fast[i] && last.close < last.open &&
                    distanceFast <= 0.90
        }
        if (!bull && !bear) return null

        val slopeAtr = abs(fast[i] - fast[i - 5]) / atr
        val separationAtr = abs(fast[i] - slow[i]) / atr
        val proximityPoints = PriceMath.clamp((1.35 - distanceFast) / 1.35) * 12.0
        val bodyPoints = if (bodyAtr in 0.10..0.95) 12.0 else 5.0
        val patternBonus = when (pattern) {
            EmaEntryPattern.EMA20_PULLBACK -> 5.0
            EmaEntryPattern.EMA50_RECLAIM -> 3.0
            EmaEntryPattern.CROSS_RETEST -> 6.0
        }
        val score = (47.0 +
            PriceMath.clamp(slopeAtr / 0.32) * 12.0 +
            PriceMath.clamp(separationAtr / 0.80) * 12.0 +
            proximityPoints + bodyPoints + patternBonus).toInt().coerceIn(0, 100)
        return FiveStrategyDecision(
            if (bull) AlligatorDirection.CALL else AlligatorDirection.PUT,
            score, "EMA Pullback", pattern.label, MarketRegime.ORDERLY_TREND,
            "تم تأكيد نمط " + pattern.label +
                " مع اتجاه EMA20/EMA50 وميل المتوسطات؛ هذه درجة جودة إعداد وليست احتمال ربح."
        )
    }

    fun hasRecentCross(candles: List<AlligatorCandle>): Boolean {
        if (candles.size < 55 || candles.any { !it.isValid() }) return false
        val closes = candles.map { it.close }
        val fast = PriceMath.ema(closes, 20)
        val slow = PriceMath.ema(closes, 50)
        val i = candles.lastIndex
        return hadBullishCross(fast, slow, i) || hadBearishCross(fast, slow, i)
    }

    private fun hadBullishCross(fast: DoubleArray, slow: DoubleArray, i: Int): Boolean =
        (max(1, i - 5) until i).any { k ->
            fast[k - 1] <= slow[k - 1] && fast[k] > slow[k]
        }

    private fun hadBearishCross(fast: DoubleArray, slow: DoubleArray, i: Int): Boolean =
        (max(1, i - 5) until i).any { k ->
            fast[k - 1] >= slow[k - 1] && fast[k] < slow[k]
        }

    private fun rejected(reason: String) = FiveStrategyDecision(
        AlligatorDirection.WAIT, 0, "EMA Pullback", "لا يوجد نمط EMA مكتمل",
        MarketRegime.ORDERLY_TREND, reason
    )
}

enum class BollingerEntryPattern(val label: String) {
    OUTER_BAND_REJECTION("رفض الحد الخارجي"),
    MID_BAND_RECLAIM("استعادة الخط الأوسط"),
    SQUEEZE_RELEASE("انفراج بعد ضغط النطاق")
}

object BollingerReversalEngine {
    private data class Bands(val middle: Double, val upper: Double, val lower: Double, val width: Double)

    fun evaluate(candles: List<AlligatorCandle>, mode: AlligatorMode): FiveStrategyDecision {
        val candidates = BollingerEntryPattern.values().mapNotNull { evaluatePattern(candles, it, mode) }
        return candidates.maxByOrNull { it.score }
            ?: rejected("لا يوجد رفض أو استعادة للوسط أو انفراج ضغط مكتمل.")
    }

    /** Evaluate a single Bollinger setup without invoking its sibling patterns. */
    fun evaluatePattern(
        candles: List<AlligatorCandle>,
        pattern: BollingerEntryPattern,
        mode: AlligatorMode = AlligatorMode.FREQUENT
    ): FiveStrategyDecision? {
        if (candles.size < 55 || candles.any { !it.isValid() }) return null
        val i = candles.lastIndex
        val last = candles[i]
        val previous = candles[i - 1]
        val atr = PriceMath.atr(candles, 14)
        if (!atr.isFinite() || atr <= 1e-9) return null
        val bands = bandsAt(candles, i - 1) ?: return null
        val closes = candles.map { it.close }
        val rsi = PriceMath.rsi(closes, 7)
        val bodyAtr = abs(last.close - last.open) / atr

        val bull = when (pattern) {
            BollingerEntryPattern.OUTER_BAND_REJECTION ->
                last.low <= bands.lower + atr * 0.12 &&
                    last.close > bands.lower && last.close > last.open &&
                    last.close >= previous.close && rsi <= 44.0
            BollingerEntryPattern.MID_BAND_RECLAIM ->
                previous.close < bands.middle && last.close > bands.middle &&
                    last.close > last.open && last.close < bands.upper &&
                    rsi in 35.0..58.0
            BollingerEntryPattern.SQUEEZE_RELEASE ->
                isSqueezedBefore(candles, i - 1) &&
                    last.close > bands.upper + atr * 0.035 &&
                    last.close > last.open && bodyAtr in 0.20..1.35
        }
        val bear = when (pattern) {
            BollingerEntryPattern.OUTER_BAND_REJECTION ->
                last.high >= bands.upper - atr * 0.12 &&
                    last.close < bands.upper && last.close < last.open &&
                    last.close <= previous.close && rsi >= 56.0
            BollingerEntryPattern.MID_BAND_RECLAIM ->
                previous.close > bands.middle && last.close < bands.middle &&
                    last.close < last.open && last.close > bands.lower &&
                    rsi in 42.0..65.0
            BollingerEntryPattern.SQUEEZE_RELEASE ->
                isSqueezedBefore(candles, i - 1) &&
                    last.close < bands.lower - atr * 0.035 &&
                    last.close < last.open && bodyAtr in 0.20..1.35
        }
        if (!bull && !bear) return null

        val distance = if (bull) abs(last.close - bands.lower) else abs(last.close - bands.upper)
        val distancePoints = PriceMath.clamp(1.0 - distance / (atr * 2.2)) * 10.0
        val bodyPoints = if (bodyAtr in 0.14..1.0) 10.0 else 4.0
        val patternPoints = when (pattern) {
            BollingerEntryPattern.OUTER_BAND_REJECTION -> 7.0
            BollingerEntryPattern.MID_BAND_RECLAIM -> 4.0
            BollingerEntryPattern.SQUEEZE_RELEASE -> 8.0
        }
        val rsiPoints = when {
            bull -> PriceMath.clamp((50.0 - rsi) / 25.0) * 12.0
            else -> PriceMath.clamp((rsi - 50.0) / 25.0) * 12.0
        }
        val score = (48.0 + distancePoints + bodyPoints + patternPoints + rsiPoints).toInt().coerceIn(0, 100)
        return FiveStrategyDecision(
            if (bull) AlligatorDirection.CALL else AlligatorDirection.PUT,
            score, "Bollinger Bands", pattern.label, MarketRegime.RANGE,
            "تم تفعيل " + pattern.label + " وفق نطاقات محسوبة من الشموع السابقة فقط، وليس من إغلاق الشمعة الجاري اختبارها."
        )
    }

    fun hasSqueezeRelease(candles: List<AlligatorCandle>): Boolean =
        evaluatePattern(candles, BollingerEntryPattern.SQUEEZE_RELEASE) != null

    private fun bandsAt(candles: List<AlligatorCandle>, endIndex: Int): Bands? {
        if (endIndex < 19 || endIndex >= candles.size) return null
        val values = (endIndex - 19..endIndex).map { candles[it].close }
        val middle = values.average()
        val deviation = sqrt(values.map { (it - middle) * (it - middle) }.average())
        if (!deviation.isFinite() || deviation <= 1e-9) return null
        val upper = middle + 2.0 * deviation
        val lower = middle - 2.0 * deviation
        return Bands(middle, upper, lower, upper - lower)
    }

    private fun isSqueezedBefore(candles: List<AlligatorCandle>, endIndex: Int): Boolean {
        if (endIndex < 39) return false
        val widths = (endIndex - 19..endIndex).mapNotNull { index ->
            val bands = bandsAt(candles, index) ?: return@mapNotNull null
            val atr = PriceMath.atr(candles.take(index + 1), 14)
            if (atr <= 1e-9) null else bands.width / atr
        }
        if (widths.size < 20) return false
        val older = widths.dropLast(5).average()
        val recent = widths.takeLast(5).average()
        return older > 1e-6 && recent <= older * 0.78
    }

    private fun rejected(reason: String) = FiveStrategyDecision(
        AlligatorDirection.WAIT, 0, "Bollinger Bands", "لا يوجد نمط بولينجر مكتمل",
        MarketRegime.RANGE, reason
    )
}

enum class DonchianEntryPattern(val label: String) {
    CHANNEL_CLOSE_BREAKOUT("اختراق وإغلاق خارج القناة"),
    BREAKOUT_RETEST("إعادة اختبار مستوى الاختراق"),
    SQUEEZE_EXPANSION("اختراق قناة ضيقة")
}

object DonchianBreakoutEngine {
    fun evaluate(candles: List<AlligatorCandle>, mode: AlligatorMode): FiveStrategyDecision {
        val candidates = DonchianEntryPattern.values().mapNotNull { evaluatePattern(candles, it, mode) }
        return candidates.maxByOrNull { it.score }
            ?: rejected("لا يوجد إغلاق اختراق أو إعادة اختبار أو توسع قناة مكتمل.")
    }

    /** A pattern-specific Donchian evaluation; it never consults other strategies. */
    fun evaluatePattern(
        candles: List<AlligatorCandle>,
        pattern: DonchianEntryPattern,
        mode: AlligatorMode = AlligatorMode.FREQUENT
    ): FiveStrategyDecision? {
        if (candles.size < 55 || candles.any { !it.isValid() }) return null
        val i = candles.lastIndex
        val last = candles[i]
        val atr = PriceMath.atr(candles, 14)
        if (!atr.isFinite() || atr <= 1e-9) return null
        val prior20 = candles.dropLast(1).takeLast(20)
        val upper = prior20.maxOf { it.high }
        val lower = prior20.minOf { it.low }
        val range = last.high - last.low
        val body = abs(last.close - last.open)
        val position = if (range > 1e-9) (last.close - last.low) / range else 0.5

        val bull = when (pattern) {
            DonchianEntryPattern.CHANNEL_CLOSE_BREAKOUT ->
                last.close > upper + atr * 0.035 && last.close > last.open &&
                    position >= 0.68 && body in (atr * 0.28)..(atr * 1.75) &&
                    last.close - upper <= atr * 1.05
            DonchianEntryPattern.BREAKOUT_RETEST ->
                isBullishRetest(candles, atr)
            DonchianEntryPattern.SQUEEZE_EXPANSION ->
                channelWasCompressed(prior20, atr) &&
                    last.close > upper + atr * 0.035 && last.close > last.open &&
                    position >= 0.68 && body >= atr * 0.24 &&
                    last.close - upper <= atr * 1.20
        }
        val bear = when (pattern) {
            DonchianEntryPattern.CHANNEL_CLOSE_BREAKOUT ->
                last.close < lower - atr * 0.035 && last.close < last.open &&
                    position <= 0.32 && body in (atr * 0.28)..(atr * 1.75) &&
                    lower - last.close <= atr * 1.05
            DonchianEntryPattern.BREAKOUT_RETEST ->
                isBearishRetest(candles, atr)
            DonchianEntryPattern.SQUEEZE_EXPANSION ->
                channelWasCompressed(prior20, atr) &&
                    last.close < lower - atr * 0.035 && last.close < last.open &&
                    position <= 0.32 && body >= atr * 0.24 &&
                    lower - last.close <= atr * 1.20
        }
        if (!bull && !bear) return null

        val bodyRatio = if (range > 1e-9) body / range else 0.0
        val overshoot = if (bull) (last.close - upper) / atr else (lower - last.close) / atr
        val bodyPoints = PriceMath.clamp(bodyRatio / 0.72) * 14.0
        val distancePoints = PriceMath.clamp((1.25 - overshoot) / 1.25) * 14.0
        val bonus = when (pattern) {
            DonchianEntryPattern.CHANNEL_CLOSE_BREAKOUT -> 5.0
            DonchianEntryPattern.BREAKOUT_RETEST -> 8.0
            DonchianEntryPattern.SQUEEZE_EXPANSION -> 7.0
        }
        val score = (51.0 + bodyPoints + distancePoints + bonus).toInt().coerceIn(0, 100)
        return FiveStrategyDecision(
            if (bull) AlligatorDirection.CALL else AlligatorDirection.PUT,
            score, "Donchian Channel", pattern.label, MarketRegime.BREAKOUT,
            "تم تأكيد " + pattern.label + " من مستويات الشموع السابقة، واستُبعدت شمعة التفعيل من حساب الحد."
        )
    }

    fun hasAnyBreakout(candles: List<AlligatorCandle>): Boolean =
        DonchianEntryPattern.values().any { evaluatePattern(candles, it) != null }

    private fun isBullishRetest(candles: List<AlligatorCandle>, atr: Double): Boolean {
        if (candles.size < 22) return false
        val prior = candles.dropLast(2).takeLast(20)
        val level = prior.maxOf { it.high }
        val breakout = candles[candles.lastIndex - 1]
        val retest = candles.last()
        return breakout.close > level + atr * 0.035 &&
            breakout.close > breakout.open &&
            retest.low <= level + atr * 0.28 &&
            retest.close > level + atr * 0.025 &&
            retest.close > retest.open &&
            retest.close - level <= atr * 1.15
    }

    private fun isBearishRetest(candles: List<AlligatorCandle>, atr: Double): Boolean {
        if (candles.size < 22) return false
        val prior = candles.dropLast(2).takeLast(20)
        val level = prior.minOf { it.low }
        val breakout = candles[candles.lastIndex - 1]
        val retest = candles.last()
        return breakout.close < level - atr * 0.035 &&
            breakout.close < breakout.open &&
            retest.high >= level - atr * 0.28 &&
            retest.close < level - atr * 0.025 &&
            retest.close < retest.open &&
            level - retest.close <= atr * 1.15
    }

    private fun channelWasCompressed(candles: List<AlligatorCandle>, atr: Double): Boolean {
        if (candles.isEmpty() || atr <= 1e-9) return false
        return (candles.maxOf { it.high } - candles.minOf { it.low }) / atr <= 3.2
    }

    private fun rejected(reason: String) = FiveStrategyDecision(
        AlligatorDirection.WAIT, 0, "Donchian Channel", "لا يوجد نمط اختراق مكتمل",
        MarketRegime.BREAKOUT, reason
    )
}

enum class FalseBreakoutEntryPattern(val label: String) {
    SWING_FAILURE("فشل اختراق قمة/قاع"),
    EQUAL_LEVEL_SWEEP("سحب سيولة من قمم/قيعان متساوية"),
    TWO_CANDLE_CONFIRMATION("تأكيد الاختراق الكاذب على شمعتين")
}

object FalseBreakoutEngine {
    fun evaluate(candles: List<AlligatorCandle>, mode: AlligatorMode): FiveStrategyDecision {
        val candidates = FalseBreakoutEntryPattern.values().mapNotNull { evaluatePattern(candles, it, mode) }
        return candidates.maxByOrNull { it.score }
            ?: rejected("لم يكتمل سحب قمة/قاع أو تجمع مستويات متساوية أو تأكيد الشمعتين.")
    }

    /** Evaluate one sweep pattern alone. */
    fun evaluatePattern(
        candles: List<AlligatorCandle>,
        pattern: FalseBreakoutEntryPattern,
        mode: AlligatorMode = AlligatorMode.FREQUENT
    ): FiveStrategyDecision? {
        if (candles.size < 55 || candles.any { !it.isValid() }) return null
        val i = candles.lastIndex
        val last = candles[i]
        val atr = PriceMath.atr(candles, 14)
        if (!atr.isFinite() || atr <= 1e-9) return null

        val signal = when (pattern) {
            FalseBreakoutEntryPattern.SWING_FAILURE -> singleSweep(candles, atr)
            FalseBreakoutEntryPattern.EQUAL_LEVEL_SWEEP -> equalLevelSweep(candles, atr)
            FalseBreakoutEntryPattern.TWO_CANDLE_CONFIRMATION -> twoCandleConfirmation(candles, atr)
        } ?: return null

        val (bull, wick, body, position) = signal
        val wickPoints = PriceMath.clamp(wick / (atr * 0.90)) * 17.0
        val bodyPoints = PriceMath.clamp(body / (atr * 0.65)) * 10.0
        val closePoints = if ((bull && position >= 0.62) || (!bull && position <= 0.38)) 8.0 else 4.0
        val bonus = when (pattern) {
            FalseBreakoutEntryPattern.SWING_FAILURE -> 5.0
            FalseBreakoutEntryPattern.EQUAL_LEVEL_SWEEP -> 8.0
            FalseBreakoutEntryPattern.TWO_CANDLE_CONFIRMATION -> 9.0
        }
        val score = (48.0 + wickPoints + bodyPoints + closePoints + bonus).toInt().coerceIn(0, 100)
        return FiveStrategyDecision(
            if (bull) AlligatorDirection.CALL else AlligatorDirection.PUT,
            score, "False Breakout / Swing Sweep", pattern.label, MarketRegime.SWEEP,
            "تأكد " + pattern.label + " بعد تجاوز المستوى والعودة/التأكيد داخله؛ لم يُعتبر الذيل وحده إشارة."
        )
    }

    fun hasAnySweep(candles: List<AlligatorCandle>): Boolean =
        FalseBreakoutEntryPattern.values().any { evaluatePattern(candles, it) != null }

    private data class SweepSignal(
        val bullish: Boolean,
        val wick: Double,
        val body: Double,
        val closePosition: Double
    )

    private fun singleSweep(candles: List<AlligatorCandle>, atr: Double): SweepSignal? {
        val last = candles.last()
        val prior = candles.dropLast(1).takeLast(12)
        val swingHigh = prior.maxOf { it.high }
        val swingLow = prior.minOf { it.low }
        val body = abs(last.close - last.open)
        val upperWick = last.high - max(last.open, last.close)
        val lowerWick = min(last.open, last.close) - last.low
        val range = last.high - last.low
        val position = if (range > 1e-9) (last.close - last.low) / range else 0.5
        val highSweep = last.high > swingHigh + atr * 0.06 &&
            last.close < swingHigh && last.close < last.open &&
            upperWick >= max(body * 0.70, atr * 0.12) && position < 0.62
        val lowSweep = last.low < swingLow - atr * 0.06 &&
            last.close > swingLow && last.close > last.open &&
            lowerWick >= max(body * 0.70, atr * 0.12) && position > 0.38
        return when {
            highSweep -> SweepSignal(false, upperWick, body, position)
            lowSweep -> SweepSignal(true, lowerWick, body, position)
            else -> null
        }
    }

    private fun equalLevelSweep(candles: List<AlligatorCandle>, atr: Double): SweepSignal? {
        val last = candles.last()
        val prior = candles.dropLast(1).takeLast(20)
        val levelHigh = prior.maxOf { it.high }
        val levelLow = prior.minOf { it.low }
        val tolerance = atr * 0.18
        val equalHighs = prior.count { abs(it.high - levelHigh) <= tolerance }
        val equalLows = prior.count { abs(it.low - levelLow) <= tolerance }
        val upperWick = last.high - max(last.open, last.close)
        val lowerWick = min(last.open, last.close) - last.low
        val body = abs(last.close - last.open)
        val range = last.high - last.low
        val position = if (range > 1e-9) (last.close - last.low) / range else 0.5
        val highSweep = equalHighs >= 2 && last.high > levelHigh + atr * 0.06 &&
            last.close < levelHigh && last.close < last.open &&
            upperWick >= max(body * 0.65, atr * 0.12) && position < 0.62
        val lowSweep = equalLows >= 2 && last.low < levelLow - atr * 0.06 &&
            last.close > levelLow && last.close > last.open &&
            lowerWick >= max(body * 0.65, atr * 0.12) && position > 0.38
        return when {
            highSweep -> SweepSignal(false, upperWick, body, position)
            lowSweep -> SweepSignal(true, lowerWick, body, position)
            else -> null
        }
    }

    private fun twoCandleConfirmation(candles: List<AlligatorCandle>, atr: Double): SweepSignal? {
        if (candles.size < 56) return null
        val sweep = candles[candles.lastIndex - 1]
        val last = candles.last()
        val prior = candles.dropLast(2).takeLast(12)
        val high = prior.maxOf { it.high }
        val low = prior.minOf { it.low }
        val sweepUpperWick = sweep.high - max(sweep.open, sweep.close)
        val sweepLowerWick = min(sweep.open, sweep.close) - sweep.low
        val sweepBody = abs(sweep.close - sweep.open)
        val bearishSweep = sweep.high > high + atr * 0.06 &&
            sweep.close < high && sweep.close < sweep.open &&
            sweepUpperWick >= max(sweepBody * 0.65, atr * 0.12)
        val bullishSweep = sweep.low < low - atr * 0.06 &&
            sweep.close > low && sweep.close > sweep.open &&
            sweepLowerWick >= max(sweepBody * 0.65, atr * 0.12)
        val lastBody = abs(last.close - last.open)
        val lastRange = last.high - last.low
        val position = if (lastRange > 1e-9) (last.close - last.low) / lastRange else 0.5
        val confirmBearish = bearishSweep && last.close < last.open &&
            last.close < sweep.open && lastBody >= atr * 0.12
        val confirmBullish = bullishSweep && last.close > last.open &&
            last.close > sweep.open && lastBody >= atr * 0.12
        return when {
            confirmBearish -> SweepSignal(false, sweepUpperWick, lastBody, position)
            confirmBullish -> SweepSignal(true, sweepLowerWick, lastBody, position)
            else -> null
        }
    }

    private fun rejected(reason: String) = FiveStrategyDecision(
        AlligatorDirection.WAIT, 0, "False Breakout / Swing Sweep", "لا يوجد نمط سحب سيولة مكتمل",
        MarketRegime.SWEEP, reason
    )
}

private object PriceMath {
    fun ema(values: List<Double>, period: Int): DoubleArray {
        val result = DoubleArray(values.size)
        if (values.isEmpty()) return result
        val alpha = 2.0 / (period + 1.0)
        var current = values.take(period).average()
        val start = min(period - 1, values.lastIndex)
        for (i in 0..start) result[i] = current
        for (i in period until values.size) {
            current = values[i] * alpha + current * (1.0 - alpha)
            result[i] = current
        }
        return result
    }

    fun atr(candles: List<AlligatorCandle>, period: Int): Double {
        if (candles.size < 2) return 0.0
        val start = max(1, candles.size - period)
        return (start until candles.size).map { i ->
            val current = candles[i]
            val previousClose = candles[i - 1].close
            max(current.high - current.low,
                max(abs(current.high - previousClose), abs(current.low - previousClose)))
        }.average()
    }

    fun rsi(values: List<Double>, period: Int): Double {
        if (values.size <= period) return 50.0
        val changes = (values.lastIndex - period + 1..values.lastIndex).map { i -> values[i] - values[i - 1] }
        val gains = changes.filter { it > 0.0 }.sum() / period
        val losses = abs(changes.filter { it < 0.0 }.sum()) / period
        if (losses <= 1e-10) return if (gains <= 1e-10) 50.0 else 100.0
        val rs = gains / losses
        return 100.0 - 100.0 / (1.0 + rs)
    }

    fun clamp(value: Double): Double = value.coerceIn(0.0, 1.0)
}

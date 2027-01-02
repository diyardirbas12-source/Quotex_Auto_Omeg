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

        val sweptHigh = last.high > priorHigh + atr * 0.06 &&
            last.close < priorHigh && last.close < last.open &&
            upperWick >= max(body * 0.70, atr * 0.12) && closePosition < 0.66
        val sweptLow = last.low < priorLow - atr * 0.06 &&
            last.close > priorLow && last.close > last.open &&
            lowerWick >= max(body * 0.70, atr * 0.12) && closePosition > 0.34
        if (sweptHigh || sweptLow) return MarketRegime.SWEEP

        val brokeUp = last.close > priorHigh + atr * 0.035 &&
            last.close > last.open && closePosition >= 0.68 &&
            body >= atr * 0.28 && body <= atr * 1.75
        val brokeDown = last.close < priorLow - atr * 0.035 &&
            last.close < last.open && closePosition <= 0.32 &&
            body >= atr * 0.28 && body <= atr * 1.75
        if (brokeUp || brokeDown) return MarketRegime.BREAKOUT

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

object EmaPullbackEngine {
    fun evaluate(candles: List<AlligatorCandle>, mode: AlligatorMode): FiveStrategyDecision {
        val regime = MarketRegime.ORDERLY_TREND
        if (candles.size < 55) return rejected(regime, "بيانات EMA غير كافية.")
        val closes = candles.map { it.close }
        val ema20 = PriceMath.ema(closes, 20)
        val ema50 = PriceMath.ema(closes, 50)
        val atr = PriceMath.atr(candles, 14)
        val i = candles.lastIndex
        val last = candles[i]
        val previous = candles[i - 1]
        if (atr <= 1e-9) return rejected(regime, "ATR غير صالح.")
        val bullish = ema20[i] > ema50[i] && ema20[i] > ema20[i - 5]
        val bearish = ema20[i] < ema50[i] && ema20[i] < ema20[i - 5]
        val slopeAtr = abs(ema20[i] - ema20[i - 5]) / atr
        val separationAtr = abs(ema20[i] - ema50[i]) / atr
        val bodyAtr = abs(last.close - last.open) / atr
        val distance = abs(last.close - ema20[i]) / atr
        val pullbackBull = last.low <= ema20[i] + atr * 0.24 &&
            last.close > ema20[i] && last.close > last.open &&
            last.close >= previous.close && distance <= 1.10
        val pullbackBear = last.high >= ema20[i] - atr * 0.24 &&
            last.close < ema20[i] && last.close < last.open &&
            last.close <= previous.close && distance <= 1.10
        val isBull = bullish && pullbackBull
        val isBear = bearish && pullbackBear
        if (!isBull && !isBear) {
            return rejected(regime,
                "لم يكتمل رجوع السعر إلى EMA20 ثم إغلاقه مجدداً مع اتجاه EMA50؛ لا نطارد السعر.")
        }
        val score = (48.0 +
            PriceMath.clamp(slopeAtr / 0.30) * 13.0 +
            PriceMath.clamp(separationAtr / 0.75) * 12.0 +
            (if (bodyAtr in 0.12..0.85) 13.0 else 6.0) +
            (if (distance <= 0.55) 10.0 else 6.0)).toInt().coerceIn(0, 100)
        return FiveStrategyDecision(
            if (isBull) AlligatorDirection.CALL else AlligatorDirection.PUT,
            score, "EMA Pullback", "ارتداد EMA20 مع استمرار اتجاه EMA50",
            regime,
            "اتجاه EMA20/EMA50 متوافق، وحدثت ملامسة لمنطقة EMA20 ثم إغلاق تأكيدي. الدرجة مقياس جودة إعداد وليست احتمال ربح."
        )
    }

    private fun rejected(regime: MarketRegime, reason: String) = FiveStrategyDecision(
        AlligatorDirection.WAIT, 0, "EMA Pullback", "لا يوجد ارتداد مكتمل", regime, reason
    )
}

object BollingerReversalEngine {
    fun evaluate(candles: List<AlligatorCandle>, mode: AlligatorMode): FiveStrategyDecision {
        val regime = MarketRegime.RANGE
        if (candles.size < 55) return rejected(regime, "بيانات Bollinger غير كافية.")
        val closes = candles.map { it.close }
        val window = closes.takeLast(20)
        val middle = window.average()
        val variance = window.map { (it - middle) * (it - middle) }.average()
        val deviation = sqrt(variance)
        val upper = middle + 2.0 * deviation
        val lower = middle - 2.0 * deviation
        val atr = PriceMath.atr(candles, 14)
        if (atr <= 1e-9 || deviation <= 1e-9) {
            return rejected(regime, "النطاق أو التذبذب لا يسمح بقياس موثوق.")
        }
        val last = candles.last()
        val previous = candles[candles.lastIndex - 1]
        val rsi = PriceMath.rsi(closes, 7)
        val lowerRejection = last.low <= lower + atr * 0.10 &&
            last.close > lower && last.close > last.open &&
            last.close >= previous.close && rsi <= 42.0
        val upperRejection = last.high >= upper - atr * 0.10 &&
            last.close < upper && last.close < last.open &&
            last.close <= previous.close && rsi >= 58.0
        if (!lowerRejection && !upperRejection) {
            return rejected(regime, "لم يظهر رفض واضح عند الحد الخارجي لبولينجر مع عودة الإغلاق للداخل.")
        }
        val distanceFromBand = if (lowerRejection) last.close - lower else upper - last.close
        val score = (55.0 +
            PriceMath.clamp((abs(rsi - 50.0) - 8.0) / 22.0) * 16.0 +
            PriceMath.clamp((atr * 0.55 - distanceFromBand) / (atr * 0.55)) * 12.0 +
            (if (abs(last.close - last.open) / atr >= 0.14) 9.0 else 4.0)).toInt().coerceIn(0, 100)
        return FiveStrategyDecision(
            if (lowerRejection) AlligatorDirection.CALL else AlligatorDirection.PUT,
            score, "Bollinger Bands Reversal",
            if (lowerRejection) "رفض الحد السفلي والعودة داخل النطاق" else "رفض الحد العلوي والعودة داخل النطاق",
            regime,
            "إغلاق انعكاسي عند نطاق بولينجر مع فلتر RSI قصير. لا تُستخدم الاستراتيجية في اتجاه قوي."
        )
    }

    private fun rejected(regime: MarketRegime, reason: String) = FiveStrategyDecision(
        AlligatorDirection.WAIT, 0, "Bollinger Bands Reversal", "لا يوجد رفض مكتمل", regime, reason
    )
}

object DonchianBreakoutEngine {
    fun evaluate(candles: List<AlligatorCandle>, mode: AlligatorMode): FiveStrategyDecision {
        val regime = MarketRegime.BREAKOUT
        if (candles.size < 55) return rejected(regime, "بيانات Donchian غير كافية.")
        val last = candles.last()
        val previousWindow = candles.dropLast(1).takeLast(20)
        val upper = previousWindow.maxOf { it.high }
        val lower = previousWindow.minOf { it.low }
        val atr = PriceMath.atr(candles, 14)
        if (atr <= 1e-9) return rejected(regime, "ATR غير صالح.")
        val body = abs(last.close - last.open)
        val range = last.high - last.low
        val position = if (range > 1e-9) (last.close - last.low) / range else 0.5
        val breakoutUp = last.close > upper + atr * 0.035 &&
            last.close > last.open && position >= 0.68 &&
            body >= atr * 0.28 && body <= atr * 1.75 &&
            last.close - upper <= atr * 1.05
        val breakoutDown = last.close < lower - atr * 0.035 &&
            last.close < last.open && position <= 0.32 &&
            body >= atr * 0.28 && body <= atr * 1.75 &&
            lower - last.close <= atr * 1.05
        if (!breakoutUp && !breakoutDown) {
            return rejected(regime,
                "لا يوجد إغلاق واضح خارج قناة Donchian السابقة أو أن شمعة الاختراق متمددة.")
        }
        val bodyRatio = if (range > 1e-9) body / range else 0.0
        val overshoot = if (breakoutUp) (last.close - upper) / atr else (lower - last.close) / atr
        val score = (56.0 +
            PriceMath.clamp(bodyRatio / 0.70) * 15.0 +
            PriceMath.clamp((1.10 - overshoot) / 1.10) * 15.0 +
            (if (position >= 0.82 || position <= 0.18) 8.0 else 4.0)).toInt().coerceIn(0, 100)
        return FiveStrategyDecision(
            if (breakoutUp) AlligatorDirection.CALL else AlligatorDirection.PUT,
            score, "Donchian Breakout", "إغلاق الشمعة خارج أعلى/أدنى 20 شمعة سابقة",
            regime,
            "الاختراق محسوب بالنسبة إلى القناة السابقة، والشمعة الحالية لا تدخل في حساب حد القناة."
        )
    }

    private fun rejected(regime: MarketRegime, reason: String) = FiveStrategyDecision(
        AlligatorDirection.WAIT, 0, "Donchian Breakout", "لا يوجد اختراق مؤكد", regime, reason
    )
}

object FalseBreakoutEngine {
    fun evaluate(candles: List<AlligatorCandle>, mode: AlligatorMode): FiveStrategyDecision {
        val regime = MarketRegime.SWEEP
        if (candles.size < 55) return rejected(regime, "بيانات Swing Sweep غير كافية.")
        val last = candles.last()
        val previousWindow = candles.dropLast(1).takeLast(12)
        val swingHigh = previousWindow.maxOf { it.high }
        val swingLow = previousWindow.minOf { it.low }
        val atr = PriceMath.atr(candles, 14)
        if (atr <= 1e-9) return rejected(regime, "ATR غير صالح.")
        val body = abs(last.close - last.open)
        val upperWick = last.high - max(last.open, last.close)
        val lowerWick = min(last.open, last.close) - last.low
        val range = last.high - last.low
        val position = if (range > 1e-9) (last.close - last.low) / range else 0.5
        val sweepHigh = last.high > swingHigh + atr * 0.06 &&
            last.close < swingHigh && last.close < last.open &&
            upperWick >= max(body * 0.70, atr * 0.12) && position < 0.62
        val sweepLow = last.low < swingLow - atr * 0.06 &&
            last.close > swingLow && last.close > last.open &&
            lowerWick >= max(body * 0.70, atr * 0.12) && position > 0.38
        if (!sweepHigh && !sweepLow) {
            return rejected(regime,
                "لم يحدث تجاوز لقمة/قاع سابق ثم إغلاق عائد داخل المستوى مع شمعة رفض.")
        }
        val wick = if (sweepHigh) upperWick else lowerWick
        val directionalPosition = if (sweepHigh) (0.62 - position) / 0.62 else (position - 0.38) / 0.62
        val score = (58.0 +
            PriceMath.clamp(wick / (atr * 0.85)) * 18.0 +
            PriceMath.clamp(body / (atr * 0.55)) * 9.0 +
            PriceMath.clamp(directionalPosition) * 10.0).toInt().coerceIn(0, 100)
        return FiveStrategyDecision(
            if (sweepLow) AlligatorDirection.CALL else AlligatorDirection.PUT,
            score, "False Breakout / Swing Sweep",
            if (sweepHigh) "سحب سيولة فوق قمة ثم إغلاق هابط داخلها" else "سحب سيولة تحت قاع ثم إغلاق صاعد داخله",
            regime,
            "تم اعتماد شمعة مغلقة تجاوزت مستوى swing ثم عادت وأغلقت داخله؛ لا تُلاحق ذيل الاختراق."
        )
    }

    private fun rejected(regime: MarketRegime, reason: String) = FiveStrategyDecision(
        AlligatorDirection.WAIT, 0, "False Breakout / Swing Sweep", "لا يوجد سحب سيولة مكتمل", regime, reason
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

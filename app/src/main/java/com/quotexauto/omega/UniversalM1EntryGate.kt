package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A single, strategy-agnostic last-mile gate for every M1 engine.
 *
 * The strategy proposes a direction; this gate checks whether the proposed
 * entry is still timely, has directional follow-through, and is not being
 * placed directly into a nearby opposing swing level. It does not create or
 * reverse a signal and does not treat a technical score as a win probability.
 */
data class UniversalM1EntryGateResult(
    val accepted: Boolean,
    val adjustedScore: Int,
    val reason: String,
    val diagnostics: String
)

object UniversalM1EntryGate {
    const val MIN_HISTORY = 35
    const val DEFAULT_MIN_SCORE = IndependentMarketStrategyRouter.MIN_FINAL_SCORE

    private const val ATR_PERIOD = 14
    private const val MAX_TRIGGER_RANGE_ATR = 2.60
    private const val MAX_TREND_EXTENSION_ATR = 1.85
    private const val LATE_MOVE_ATR = 2.10
    private const val SWING_BUFFER_ATR = 0.18

    fun evaluate(
        candidate: IndicatorDecision,
        closedCandles: List<VisualCandle>,
        formingCandle: VisualCandle?,
        minimumScore: Int = DEFAULT_MIN_SCORE
    ): UniversalM1EntryGateResult {
        if (candidate.signal != "UP" && candidate.signal != "DOWN") {
            return reject("لا يوجد اتجاه صالح لتمريره عبر مرشح الدخول العام.")
        }
        if (closedCandles.size < MIN_HISTORY) {
            return reject("التاريخ المغلق غير كافٍ للمرشح العام: ${closedCandles.size}/$MIN_HISTORY.")
        }
        if (closedCandles.any { !valid(it) } ||
            closedCandles.zipWithNext().any { it.first.x >= it.second.x }
        ) {
            return reject("تم رفض تسلسل OHLC مغلق غير صالح قبل تقييم أي استراتيجية.")
        }
        val trigger = formingCandle ?: return reject("شمعة الدخول الجارية غير متاحة.")
        if (!valid(trigger) || trigger.x <= closedCandles.last().x) {
            return reject("شمعة الدخول الجارية غير صالحة أو لا تتبع آخر شمعة مغلقة.")
        }

        val atr = averageTrueRange(closedCandles, ATR_PERIOD)
        if (!atr.isFinite() || atr <= 1e-8) return reject("تعذر حساب ATR موثوق من الشموع المغلقة.")
        val sign = if (candidate.signal == "UP") 1.0 else -1.0
        val bodyRatio = abs(trigger.close - trigger.open) /
            (trigger.high - trigger.low).coerceAtLeast(1e-8)
        val directionalClose = if (sign > 0) closePosition(trigger) else 1.0 - closePosition(trigger)
        val triggerRangeAtr = (trigger.high - trigger.low) / atr
        val directionalProgressAtr = sign * (trigger.close - closedCandles.last().close) / atr
        val family = strategyFamily(candidate)

        if (bodyRatio < 0.12) {
            return reject("جسم شمعة التأكيد ضعيف (${percent(bodyRatio)}%)؛ لا يكفي لتأكيد اتجاه الدخول.")
        }
        if (directionalClose < 0.56) {
            return reject("إغلاق شمعة التأكيد ليس قريباً بما يكفي من طرفها الموافق لـ ${candidate.signal}.")
        }
        if (triggerRangeAtr !in 0.10..MAX_TRIGGER_RANGE_ATR) {
            return reject("مدى شمعة التأكيد غير مناسب: ${decimal(triggerRangeAtr)} ATR.")
        }
        if (directionalProgressAtr < 0.015) {
            return reject("السعر لم يحقق تقدماً فعلياً باتجاه ${candidate.signal} مقارنة بآخر إغلاق.")
        }

        val closes = closedCandles.map { it.close }
        val ema20 = ema(closes, 20).last()
        val trendFamily = family in setOf(
            IndependentStrategyFamily.TREND,
            IndependentStrategyFamily.MOMENTUM,
            IndependentStrategyFamily.BREAKOUT
        )
        val directionalExtensionAtr = sign * (trigger.close - ema20) / atr

        if (trendFamily && directionalExtensionAtr > MAX_TREND_EXTENSION_ATR) {
            return reject(
                "دخول متأخر: السعر ممتد ${decimal(directionalExtensionAtr)} ATR في اتجاه ${candidate.signal} عن EMA20؛ تم حجب مطاردة الحركة."
            )
        }

        val lastEight = closedCandles.takeLast(8)
        val directionalMoveAtr = sign *
            (lastEight.last().close - lastEight.first().close) / atr
        val trailingRun = trailingDirectionalBars(closedCandles, sign)
        val hasRecentPullback = closedCandles.takeLast(5).dropLast(1).any {
            sign * (it.close - it.open) <= -atr * 0.10
        }
        if (trendFamily && trailingRun >= 4 &&
            directionalMoveAtr >= LATE_MOVE_ATR && !hasRecentPullback
        ) {
            return reject(
                "احتمال مطاردة موجة مكتملة: ${trailingRun} شموع متتابعة مع الحركة وإزاحة ${decimal(directionalMoveAtr)} ATR دون تصحيح حديث."
            )
        }

        // Do not open a continuation directly into a nearby opposing swing.
        // A genuine close beyond the swing by 0.12 ATR is treated as a breakout,
        // not as a trade placed immediately in front of support/resistance.
        val swing = closedCandles.takeLast(12)
        val swingHigh = swing.maxOf { it.high }
        val swingLow = swing.minOf { it.low }
        if (sign < 0) {
            val distanceToSupport = (trigger.close - swingLow) / atr
            val confirmedBreakdown = trigger.close < swingLow - atr * 0.12 &&
                directionalClose >= 0.68
            if (distanceToSupport in -0.08..SWING_BUFFER_ATR && !confirmedBreakdown) {
                return reject(
                    "دخول DOWN قريب جداً من دعم/قاع محلي (${decimal(distanceToSupport)} ATR)؛ انتظر كسراً مؤكداً أو ارتداداً جديداً."
                )
            }
        } else {
            val distanceToResistance = (swingHigh - trigger.close) / atr
            val confirmedBreakout = trigger.close > swingHigh + atr * 0.12 &&
                directionalClose >= 0.68
            if (distanceToResistance in -0.08..SWING_BUFFER_ATR && !confirmedBreakout) {
                return reject(
                    "دخول UP قريب جداً من مقاومة/قمة محلية (${decimal(distanceToResistance)} ATR)؛ انتظر اختراقاً مؤكداً أو تصحيحاً."
                )
            }
        }

        val bodyQuality = ((bodyRatio - 0.10) / 0.30).coerceIn(0.0, 1.0)
        val closeQuality = ((directionalClose - 0.50) / 0.38).coerceIn(0.0, 1.0)
        val rangeQuality = (1.0 - abs(triggerRangeAtr - 0.90) / 2.50).coerceIn(0.0, 1.0)
        val progressQuality = (directionalProgressAtr / 0.35).coerceIn(0.0, 1.0)
        val quality = 0.32 * bodyQuality + 0.32 * closeQuality +
            0.20 * rangeQuality + 0.16 * progressQuality
        val qualityScore = (64.0 + 36.0 * quality).roundToInt()
        val extensionPenalty = if (trendFamily) {
            ((directionalExtensionAtr - 1.0).coerceAtLeast(0.0) * 5.0).roundToInt().coerceAtMost(5)
        } else 0
        val adjusted = min(candidate.strengthScore, qualityScore - extensionPenalty).coerceIn(0, 100)
        val diagnostics = "الجسم=${percent(bodyRatio)}% • موضع الإغلاق=${percent(directionalClose)}% • المدى=${decimal(triggerRangeAtr)} ATR • الامتداد الاتجاهي عن EMA20=${decimal(directionalExtensionAtr)} ATR • التقدم=${decimal(directionalProgressAtr)} ATR • المحرك=${family.name}."
        if (adjusted < minimumScore) {
            return UniversalM1EntryGateResult(
                accepted = false,
                adjustedScore = adjusted,
                reason = "جودة الدخول بعد الفحص العام ${adjusted}/100 أقل من حد الإصدار ${minimumScore}/100.",
                diagnostics = diagnostics
            )
        }
        return UniversalM1EntryGateResult(
            accepted = true,
            adjustedScore = adjusted,
            reason = "اجتاز المرشح فحص صلاحية الدخول العام؛ لا توجد مطاردة موجة أو عائق سعري قريب.",
            diagnostics = diagnostics
        )
    }

    private fun reject(reason: String) = UniversalM1EntryGateResult(
        accepted = false,
        adjustedScore = 0,
        reason = reason,
        diagnostics = "لم يجتز المرشح فحص صلاحية الدخول العام."
    )

    internal fun strategyFamily(candidate: IndicatorDecision): IndependentStrategyFamily {
        IndependentStrategyCatalogue.byName(candidate.strategyName)?.let { return it.family }
        val name = candidate.strategyName.uppercase()
        return when {
            name.contains("ALLIGATOR") || name.contains("MOVING AVERAGE") ||
                name.contains("EMA") || name.contains("TREND CONTINUATION") ->
                IndependentStrategyFamily.TREND
            name.contains("BOLLINGER") || name.contains("BBMA") ->
                if (candidate.strategyName.contains("Range", ignoreCase = true) ||
                    candidate.strategyName.contains("Re-entry", ignoreCase = true) ||
                    candidate.marketRegime.contains("عرضي")
                ) IndependentStrategyFamily.RANGE else IndependentStrategyFamily.TREND
            candidate.marketRegime.contains("اختراق") -> IndependentStrategyFamily.BREAKOUT
            candidate.marketRegime.contains("انعكاس") -> IndependentStrategyFamily.REVERSAL
            candidate.marketRegime.contains("زخم") -> IndependentStrategyFamily.MOMENTUM
            candidate.marketRegime.contains("عرضي") -> IndependentStrategyFamily.RANGE
            else -> IndependentStrategyFamily.TREND
        }
    }

    private fun trailingDirectionalBars(bars: List<VisualCandle>, sign: Double): Int {
        var count = 0
        for (candle in bars.asReversed().take(5)) {
            if (sign * (candle.close - candle.open) > 0.0) count++ else break
        }
        return count
    }

    private fun averageTrueRange(bars: List<VisualCandle>, period: Int): Double {
        val start = (bars.lastIndex - period + 1).coerceAtLeast(1)
        if (start > bars.lastIndex) return 0.0
        return (start..bars.lastIndex).map { index ->
            val current = bars[index]
            val previousClose = bars[index - 1].close
            max(
                current.high - current.low,
                max(abs(current.high - previousClose), abs(current.low - previousClose))
            )
        }.average()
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

    private fun valid(candle: VisualCandle): Boolean =
        candle.open.isFinite() && candle.high.isFinite() &&
            candle.low.isFinite() && candle.close.isFinite() &&
            candle.high > candle.low &&
            candle.high >= max(candle.open, candle.close) &&
            candle.low <= min(candle.open, candle.close)

    private fun closePosition(candle: VisualCandle): Double =
        ((candle.close - candle.low) / (candle.high - candle.low).coerceAtLeast(1e-8))
            .coerceIn(0.0, 1.0)

    private fun percent(value: Double): Int = (value * 100.0).roundToInt()
    private fun decimal(value: Double): String =
        String.format(java.util.Locale.US, "%.2f", value)
}

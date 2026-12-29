package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

internal data class CandleTriggerAssessment(
    val accepted: Boolean,
    val direction: String,
    val score: Int,
    val pattern: String,
    val bodyRatio: Double,
    val upperWickRatio: Double,
    val lowerWickRatio: Double,
    val closePosition: Double,
    val rangeAtr: Double,
    val reason: String
)

/**
 * Final price-action gate for the live M1 trigger.
 * The ratios are scale-free because image-derived OHLC values are chart-relative,
 * not broker prices. History classifies context; the forming candle is only the trigger.
 */
internal object CandleTriggerAnalyzer {
    fun evaluate(
        history: List<VisualCandle>,
        trigger: VisualCandle,
        direction: String,
        regime: M1AdvancedStrategyMatrix.Regime
    ): CandleTriggerAssessment {
        if (direction !in setOf("UP", "DOWN") || history.size < 20 ||
            history.any { !valid(it) } || !valid(trigger)
        ) return rejected(direction, "بيانات الشموع غير كافية أو غير صالحة.")

        val range = (trigger.high - trigger.low).coerceAtLeast(1e-10)
        val bodyRatio = (abs(trigger.close - trigger.open) / range).coerceIn(0.0, 1.0)
        val upperWick = ((trigger.high - max(trigger.open, trigger.close)) / range).coerceIn(0.0, 1.0)
        val lowerWick = ((min(trigger.open, trigger.close) - trigger.low) / range).coerceIn(0.0, 1.0)
        val closePosition = ((trigger.close - trigger.low) / range).coerceIn(0.0, 1.0)
        val atr = trueRanges(history).takeLast(14).average().coerceAtLeast(1e-9)
        val rangeAtr = range / atr

        val upCandle = trigger.close > trigger.open
        val downCandle = trigger.close < trigger.open
        val previous = history.last()
        val bullishEngulfing = previous.close < previous.open && upCandle &&
            trigger.open <= previous.close && trigger.close >= previous.open && bodyRatio >= 0.28
        val bearishEngulfing = previous.close > previous.open && downCandle &&
            trigger.open >= previous.close && trigger.close <= previous.open && bodyRatio >= 0.28

        val bullishPin = upCandle && bodyRatio in 0.13..0.42 &&
            lowerWick >= max(bodyRatio * 1.6, 0.38) &&
            upperWick <= 0.22 && closePosition >= 0.62
        val bearishPin = downCandle && bodyRatio in 0.13..0.42 &&
            upperWick >= max(bodyRatio * 1.6, 0.38) &&
            lowerWick <= 0.22 && closePosition <= 0.38

        val reference = history.takeLast(20)
        val priorHigh = reference.maxOf { it.high }
        val priorLow = reference.minOf { it.low }
        val brokeUp = trigger.close > priorHigh + atr * 0.04
        val brokeDown = trigger.close < priorLow - atr * 0.04
        val recentSequence = history.takeLast(4)
        val sequenceBreakUp = trigger.close > recentSequence.maxOf { it.high } + atr * 0.02
        val sequenceBreakDown = trigger.close < recentSequence.minOf { it.low } - atr * 0.02
        val brokeBoundary = if (direction == "UP") {
            brokeUp || sequenceBreakUp
        } else {
            brokeDown || sequenceBreakDown
        }

        val insideExpansion = if (history.size >= 2) {
            val mother = history[history.lastIndex - 1]
            val inside = history.last()
            inside.high <= mother.high && inside.low >= mother.low &&
                if (direction == "UP") brokeBoundary && upCandle && bodyRatio >= 0.22 && closePosition >= 0.62
                else brokeBoundary && downCandle && bodyRatio >= 0.22 && closePosition <= 0.38
        } else false

        val nearSupport = trigger.low <= priorLow + atr * 0.35
        val nearResistance = trigger.high >= priorHigh - atr * 0.35
        val atReversalBoundary = if (direction == "UP") nearSupport else nearResistance
        val alignedEngulfing = if (direction == "UP") bullishEngulfing else bearishEngulfing
        val alignedPin = if (direction == "UP") bullishPin else bearishPin
        val reversalPattern = alignedEngulfing || alignedPin
        val directionalImpulse = if (direction == "UP") {
            upCandle && bodyRatio >= 0.22 && closePosition >= 0.62
        } else {
            downCandle && bodyRatio >= 0.22 && closePosition <= 0.38
        }
        val directionalClose = if (direction == "UP") {
            upCandle && closePosition >= 0.54
        } else {
            downCandle && closePosition <= 0.46
        }

        val pattern = when {
            alignedEngulfing -> if (direction == "UP") "ابتلاع صاعد" else "ابتلاع هابط"
            alignedPin -> if (direction == "UP") "مطرقة صاعدة" else "شمعة رفض هابطة"
            insideExpansion -> "كسر نطاق شمعة داخلية"
            brokeBoundary && directionalImpulse -> "شمعة اختراق/دفع مؤكدة"
            brokeBoundary && directionalClose -> "إغلاق اتجاهي بعد كسر الحد/التسلسل"
            directionalImpulse -> "شمعة زخم قوية"
            else -> "نموذج غير مكتمل"
        }

        val failures = mutableListOf<String>()
        if (bodyRatio < 0.10) failures.add("جسم الشمعة ضعيف أو دوجي؛ لا يوجد حسم سعري.")
        if (rangeAtr < 0.12) failures.add("مدى الشمعة أصغر من أن يثبت حركة قابلة للقياس.")
        if (rangeAtr > 2.80 && !brokeBoundary) failures.add("مدى الشمعة مفرط مقارنة بـ ATR دون اختراق مؤكد.")
        val opposingRejection = if (direction == "UP") {
            upperWick >= 0.62 && closePosition < 0.52
        } else {
            lowerWick >= 0.62 && closePosition > 0.48
        }
        if (opposingRejection) failures.add("ظل معاكس طويل يدل على رفض سعري ضد اتجاه الإشارة.")
        if (!directionalClose && !reversalPattern) {
            failures.add("الإغلاق ومكانه داخل الشمعة لا يؤكدان اتجاه الإشارة.")
        }

        val regimeSuitable = when (regime) {
            M1AdvancedStrategyMatrix.Regime.TREND -> directionalClose || reversalPattern
            M1AdvancedStrategyMatrix.Regime.COMPRESSION ->
                brokeBoundary && directionalClose || insideExpansion
            M1AdvancedStrategyMatrix.Regime.RANGE -> atReversalBoundary && reversalPattern
            M1AdvancedStrategyMatrix.Regime.TRANSITION ->
                brokeBoundary && directionalClose || atReversalBoundary && reversalPattern
            M1AdvancedStrategyMatrix.Regime.HIGH_VOLATILITY,
            M1AdvancedStrategyMatrix.Regime.INSUFFICIENT -> false
        }
        if (!regimeSuitable) {
            failures.add(
                when (regime) {
                    M1AdvancedStrategyMatrix.Regime.TREND ->
                        "الشمعة لا تقدم استمرارية اتجاه أو نموذج رفض واضحاً."
                    M1AdvancedStrategyMatrix.Regime.COMPRESSION ->
                        "لا يوجد إغلاق اختراقي واضح مناسب لمرحلة الانضغاط."
                    M1AdvancedStrategyMatrix.Regime.RANGE ->
                        "نموذج الانعكاس ليس عند حد النطاق؛ لا تُستخدم استراتيجية ارتداد في وسطه."
                    M1AdvancedStrategyMatrix.Regime.TRANSITION ->
                        "السوق انتقالي؛ يلزم إغلاق اتجاهي بعد كسر تسلسل/نطاق أو رفض واضح عند حد سعري."
                    else -> "حالة السوق الحالية لا تسمح بإشارة."
                }
            )
        }

        val alignedCloseQuality = if (direction == "UP") closePosition else 1.0 - closePosition
        val score = (
            bodyRatio * 38.0 +
                alignedCloseQuality * 42.0 +
                (rangeAtr.coerceIn(0.0, 2.0) / 2.0) * 10.0 +
                (if (reversalPattern) 10.0 else 0.0)
            ).toInt().coerceIn(0, 100)
        val detail = "النمط=$pattern؛ جسم=" +
            String.format(java.util.Locale.US, "%.2f", bodyRatio) +
            "؛ موضع الإغلاق=" + String.format(java.util.Locale.US, "%.2f", closePosition) +
            "؛ المدى/ATR=" + String.format(java.util.Locale.US, "%.2f", rangeAtr) +
            "؛ جودة الشمعة=" + score + "/100."

        return CandleTriggerAssessment(
            accepted = failures.isEmpty(),
            direction = direction,
            score = score,
            pattern = pattern,
            bodyRatio = bodyRatio,
            upperWickRatio = upperWick,
            lowerWickRatio = lowerWick,
            closePosition = closePosition,
            rangeAtr = rangeAtr,
            reason = if (failures.isEmpty()) detail else failures.distinct().joinToString(" ") + " " + detail
        )
    }

    private fun rejected(direction: String, reason: String) = CandleTriggerAssessment(
        accepted = false, direction = direction, score = 0, pattern = "بيانات غير كافية",
        bodyRatio = 0.0, upperWickRatio = 0.0, lowerWickRatio = 0.0,
        closePosition = 0.0, rangeAtr = 0.0, reason = reason
    )

    private fun trueRanges(bars: List<VisualCandle>): List<Double> =
        bars.mapIndexed { index, candle ->
            if (index == 0) candle.high - candle.low
            else max(candle.high - candle.low,
                max(abs(candle.high - bars[index - 1].close), abs(candle.low - bars[index - 1].close)))
        }

    private fun valid(c: VisualCandle): Boolean =
        c.open.isFinite() && c.high.isFinite() && c.low.isFinite() && c.close.isFinite() &&
            c.high > c.low && c.high >= max(c.open, c.close) && c.low <= min(c.open, c.close)
}

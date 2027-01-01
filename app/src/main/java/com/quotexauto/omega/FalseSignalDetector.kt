package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class FalseSignalAssessment(
    val blocked: Boolean,
    val riskScore: Int,
    val flags: List<String>,
    val reason: String
)

/** A final invalidation check; it never changes the chosen direction. */
object FalseSignalDetector {
    fun evaluate(
        history: List<VisualCandle>,
        trigger: VisualCandle?,
        direction: String
    ): FalseSignalAssessment {
        if (direction != "UP" && direction != "DOWN" || trigger == null ||
            history.size < 20 || history.takeLast(30).any { !valid(it) } || !valid(trigger)
        ) {
            return FalseSignalAssessment(false, 0, emptyList(), "بيانات غير كافية لكشف الإشارة الكاذبة.")
        }
        val bars = history.takeLast(30)
        val tr = bars.mapIndexed { index, candle ->
            if (index == 0) candle.high - candle.low else max(
                candle.high - candle.low,
                max(abs(candle.high - bars[index - 1].close), abs(candle.low - bars[index - 1].close))
            )
        }
        val atr = tr.takeLast(14).average().coerceAtLeast(1e-10)
        val range = (trigger.high - trigger.low).coerceAtLeast(1e-10)
        val bodyRatio = abs(trigger.close - trigger.open) / range
        val upperWick = (trigger.high - max(trigger.open, trigger.close)) / range
        val lowerWick = (min(trigger.open, trigger.close) - trigger.low) / range
        val closePosition = (trigger.close - trigger.low) / range
        val reference = bars.takeLast(12)
        val priorHigh = reference.maxOf { it.high }
        val priorLow = reference.minOf { it.low }
        val flags = mutableListOf<String>()

        if (direction == "UP") {
            if (trigger.high > priorHigh + atr * 0.04 && trigger.close <= priorHigh && upperWick >= 0.30) {
                flags += "كسر صاعد فشل في الإغلاق فوق المقاومة"
            }
            if (trigger.close < trigger.open && bodyRatio >= 0.62 && closePosition <= 0.28) {
                flags += "شمعة حية هابطة قوية تعاكس إشارة الصعود"
            }
            if (upperWick >= 0.70 && closePosition <= 0.38) {
                flags += "رفض سعري علوي قوي ضد إشارة الصعود"
            }
        } else {
            if (trigger.low < priorLow - atr * 0.04 && trigger.close >= priorLow && lowerWick >= 0.30) {
                flags += "كسر هابط فشل في الإغلاق تحت الدعم"
            }
            if (trigger.close > trigger.open && bodyRatio >= 0.62 && closePosition >= 0.72) {
                flags += "شمعة حية صاعدة قوية تعاكس إشارة الهبوط"
            }
            if (lowerWick >= 0.70 && closePosition >= 0.62) {
                flags += "رفض سعري سفلي قوي ضد إشارة الهبوط"
            }
        }

        val closes = bars.map { it.close }
        val ema20 = calculateEma(closes, 20).last()
        val extension = abs(trigger.close - ema20) / atr
        if (extension >= 2.75 && bodyRatio < 0.72) {
            flags += "امتداد سعري متأخر عن EMA20 بمقدار " +
                String.format(java.util.Locale.US, "%.2f", extension) + " ATR"
        }
        return FalseSignalAssessment(
            blocked = flags.isNotEmpty(),
            riskScore = (flags.size * 34).coerceAtMost(100),
            flags = flags,
            reason = if (flags.isEmpty()) {
                "لم يُكتشف رفض أو اختراق فاشل أو امتداد متأخر واضح."
            } else {
                "تم حجب المرشح: " + flags.joinToString("؛ ")
            }
        )
    }

    private fun calculateEma(values: List<Double>, period: Int): List<Double> {
        val alpha = 2.0 / (period + 1.0)
        val result = ArrayList<Double>(values.size)
        var current = values.firstOrNull() ?: 0.0
        values.forEachIndexed { index, value ->
            current = if (index == 0) value else alpha * value + (1.0 - alpha) * current
            result += current
        }
        return result
    }

    private fun valid(c: VisualCandle): Boolean =
        c.open.isFinite() && c.high.isFinite() && c.low.isFinite() && c.close.isFinite() &&
            c.high > c.low && c.high >= max(c.open, c.close) && c.low <= min(c.open, c.close)
}

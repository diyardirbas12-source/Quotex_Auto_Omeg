package com.quotexauto.omega

/**
 * Confirms the selected M1 engine's direction using directional pressure
 * from the last three fully closed visual candles. The forming candle is
 * intentionally excluded so that an intra-minute flicker cannot flip the gate.
 */
data class PriceActionConfirmationResult(
    val decision: IndicatorDecision?,
    val reason: String,
    val directionalPressure: Double? = null,
    val bullishBodyTotal: Double? = null,
    val bearishBodyTotal: Double? = null
) {
    val confirmed: Boolean
        get() = decision != null
}

class PriceActionConfirmationGate(
    private val minimumDirectionalPressure: Double = 0.18,
    private val minimumScore: Int = IndependentMarketStrategyRouter.MIN_FINAL_SCORE
) {
    init {
        require(minimumDirectionalPressure in 0.0..1.0)
        require(minimumScore in 0..100)
    }

    fun evaluate(
        candidate: IndicatorDecision,
        closedCandles: List<VisualCandle>
    ): PriceActionConfirmationResult {
        if (candidate.signal != "UP" && candidate.signal != "DOWN") {
            return rejected("لا يوجد مرشح اتجاهي UP/DOWN من المحرك المختار.")
        }
        if (candidate.strategyName.isBlank() ||
            candidate.strategyName == "لا توجد استراتيجية نشطة"
        ) {
            return rejected("لا يوجد محرك مستقل مثبت لهذه الدقيقة.")
        }
        if (candidate.strengthScore < minimumScore) {
            return rejected(
                "قوة المرشح " + candidate.strengthScore +
                    "/100 أقل من الحد الثابت " + minimumScore + "/100."
            )
        }

        val candles = closedCandles.takeLast(3)
        if (candles.size != 3) {
            return rejected(
                "تأكيد الضغط يحتاج آخر 3 شموع M1 مغلقة؛ المتاح " +
                    candles.size + " فقط."
            )
        }

        for ((index, candle) in candles.withIndex()) {
            val values = listOf(candle.open, candle.high, candle.low, candle.close)
            if (values.any { !it.isFinite() }) {
                return rejected("بيانات OHLC للشمعة المغلقة رقم " + (index + 1) + " غير رقمية.")
            }
            if (candle.high - candle.low <= 1e-8 ||
                candle.open < candle.low - 0.02 ||
                candle.open > candle.high + 0.02 ||
                candle.close < candle.low - 0.02 ||
                candle.close > candle.high + 0.02
            ) {
                return rejected("مدى أو ترتيب OHLC غير صالح في إحدى الشموع المغلقة الثلاث.")
            }
        }

        val bullishBodyTotal = candles.sumOf { (it.close - it.open).coerceAtLeast(0.0) }
        val bearishBodyTotal = candles.sumOf { (it.open - it.close).coerceAtLeast(0.0) }
        val totalBody = bullishBodyTotal + bearishBodyTotal
        if (!totalBody.isFinite() || totalBody <= 1e-8) {
            return rejected("أجسام الشموع الثلاث صغيرة جداً أو متعادلة؛ لا يمكن إثبات ضغط اتجاهي.")
        }

        val pressure = (bullishBodyTotal - bearishBodyTotal) / totalBody
        val pressureMatches = when (candidate.signal) {
            "UP" -> pressure + 1e-9 >= minimumDirectionalPressure
            "DOWN" -> pressure - 1e-9 <= -minimumDirectionalPressure
            else -> false
        }
        if (!pressureMatches) {
            val threshold = percent(minimumDirectionalPressure * 100.0)
            val required = if (candidate.signal == "UP") "≥ +$threshold%" else "≤ -$threshold%"
            return rejected(
                "تأكيد الضغط مرفوض: ضغط الشموع الثلاث = " + signedPercent(pressure) +
                    "%؛ المطلوب للاتجاه " + candidate.signal + " هو " + required + ".",
                pressure,
                bullishBodyTotal,
                bearishBodyTotal
            )
        }

        val reason = "تأكيد ضغط الشموع تحقق: P=" + signedPercent(pressure) +
            "% من آخر 3 شموع M1 مغلقة؛ أجسام الشراء=" +
            percent(bullishBodyTotal) + " وأجسام البيع=" + percent(bearishBodyTotal) +
            ". الحد المطلوب ±" + percent(minimumDirectionalPressure * 100.0) +
            "%. المحرك المثبت: " + candidate.strategyName + "."
        return PriceActionConfirmationResult(
            decision = candidate.copy(reason = candidate.reason + " " + reason),
            reason = reason,
            directionalPressure = pressure,
            bullishBodyTotal = bullishBodyTotal,
            bearishBodyTotal = bearishBodyTotal
        )
    }

    private fun rejected(
        reason: String,
        pressure: Double? = null,
        bullishBodyTotal: Double? = null,
        bearishBodyTotal: Double? = null
    ) = PriceActionConfirmationResult(
        decision = null,
        reason = reason,
        directionalPressure = pressure,
        bullishBodyTotal = bullishBodyTotal,
        bearishBodyTotal = bearishBodyTotal
    )

    private fun signedPercent(value: Double): String {
        val rounded = kotlin.math.round(value * 100.0).toInt()
        return if (rounded > 0) "+$rounded" else rounded.toString()
    }

    private fun percent(value: Double): Int =
        kotlin.math.round(value).toInt()
}

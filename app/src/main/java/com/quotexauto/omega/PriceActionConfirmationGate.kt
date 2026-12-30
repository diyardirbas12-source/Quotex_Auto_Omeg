package com.quotexauto.omega

/**
 * Confirms a selected M1 engine's direction against the currently forming candle.
 *
 * The candle is still live (not closed) when this check runs 3-8 seconds before
 * the next minute. This is a pre-close price-action filter, not a closed-candle claim.
 */
data class PriceActionConfirmationResult(
    val decision: IndicatorDecision?,
    val reason: String,
    val bodyRatio: Double? = null,
    val closePosition: Double? = null
) {
    val confirmed: Boolean
        get() = decision != null
}

class PriceActionConfirmationGate(
    private val minimumBodyRatio: Double = 0.15,
    private val bullishClosePosition: Double = 0.55,
    private val bearishClosePosition: Double = 0.45,
    private val minimumScore: Int = IndependentMarketStrategyRouter.MIN_FINAL_SCORE
) {
    init {
        require(minimumBodyRatio in 0.0..1.0)
        require(bullishClosePosition in 0.0..1.0)
        require(bearishClosePosition in 0.0..1.0)
        require(minimumScore in 0..100)
    }

    fun evaluate(
        candidate: IndicatorDecision,
        formingCandle: VisualCandle?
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

        val candle = formingCandle ?: return rejected(
            "لم تُقرأ الشمعة الجارية اللازمة لتأكيد حركة السعر."
        )
        val values = listOf(candle.open, candle.high, candle.low, candle.close)
        if (values.any { !it.isFinite() }) {
            return rejected("بيانات OHLC للشمعة الجارية غير رقمية.")
        }

        val range = candle.high - candle.low
        if (range <= 1e-8 ||
            candle.open < candle.low - 0.02 ||
            candle.open > candle.high + 0.02 ||
            candle.close < candle.low - 0.02 ||
            candle.close > candle.high + 0.02
        ) {
            return rejected("مدى الشمعة الجارية أو ترتيب OHLC غير صالح.")
        }

        val bodyRatio = kotlin.math.abs(candle.close - candle.open) / range
        val closePosition = (candle.close - candle.low) / range
        if (bodyRatio + 1e-9 < minimumBodyRatio) {
            return rejected(
                "تأكيد السعر مرفوض: جسم الشمعة " + percent(bodyRatio) +
                    "% أقل من الحد " + percent(minimumBodyRatio) + "%.",
                bodyRatio,
                closePosition
            )
        }

        val directionMatches = when (candidate.signal) {
            "UP" -> candle.bullish && candle.close > candle.open
            "DOWN" -> !candle.bullish && candle.close < candle.open
            else -> false
        }
        if (!directionMatches) {
            return rejected(
                "تأكيد السعر مرفوض: لون واتجاه الشمعة لا يطابقان " +
                    candidate.signal + ".",
                bodyRatio,
                closePosition
            )
        }

        val closePositionMatches = when (candidate.signal) {
            "UP" -> closePosition + 1e-9 >= bullishClosePosition
            "DOWN" -> closePosition - 1e-9 <= bearishClosePosition
            else -> false
        }
        if (!closePositionMatches) {
            val threshold = if (candidate.signal == "UP") {
                bullishClosePosition
            } else {
                bearishClosePosition
            }
            return rejected(
                "تأكيد السعر مرفوض: موضع الإغلاق " + percent(closePosition) +
                    "% لا يحقق حد " + candidate.signal + " (" +
                    percent(threshold) + "%).",
                bodyRatio,
                closePosition
            )
        }

        val reason = "تأكيد حركة السعر تحقق: شمعة " + candidate.signal +
            " بلون واتجاه متوافقين، جسمها " + percent(bodyRatio) +
            "% (الحد " + percent(minimumBodyRatio) + "%)، وإغلاقها عند " +
            percent(closePosition) + "% من المدى. المحرك المثبت: " +
            candidate.strategyName + "."
        return PriceActionConfirmationResult(
            decision = candidate.copy(reason = candidate.reason + " " + reason),
            reason = reason,
            bodyRatio = bodyRatio,
            closePosition = closePosition
        )
    }

    private fun rejected(
        reason: String,
        bodyRatio: Double? = null,
        closePosition: Double? = null
    ) = PriceActionConfirmationResult(
        decision = null,
        reason = reason,
        bodyRatio = bodyRatio,
        closePosition = closePosition
    )

    private fun percent(value: Double): Int = kotlin.math.round(value * 100.0).toInt()
}

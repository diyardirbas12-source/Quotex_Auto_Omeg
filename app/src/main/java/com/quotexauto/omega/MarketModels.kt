package com.quotexauto.omega

import kotlin.math.max
import kotlin.math.min

data class MarketCandle(
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double
) {
    fun isValid(): Boolean =
        open.isFinite() && high.isFinite() && low.isFinite() && close.isFinite() &&
            high >= max(open, close) && low <= min(open, close) && high > low
}

enum class SignalDirection { CALL, PUT, WAIT }

enum class SignalMode(val label: String, val minimumScore: Int) {
    ACTIVE("نشط متوازن", 62),
    BALANCED("متوازن", 68),
    SELECTIVE("انتقائي", 75)
}

package com.quotexauto.omega

/**
 * One shared actual-outcome definition for imported training, walk-forward
 * scoring and visual paper results. Direction is the target candle body:
 * positive = UP, negative = DOWN. Small bodies are DRAWs.
 */
internal object CandleOutcomeMath {
    const val DRAW_BODY_RANGE_RATIO = 0.03

    /** Returns +1 for UP, -1 for DOWN, 0 for DRAW, and null for invalid OHLC. */
    fun direction(open: Double, high: Double, low: Double, close: Double): Int? {
        if (!open.isFinite() || !high.isFinite() || !low.isFinite() || !close.isFinite()) return null
        if (high <= low || high < maxOf(open, close) || low > minOf(open, close)) return null
        val range = high - low
        val body = close - open
        if (kotlin.math.abs(body) <= range * DRAW_BODY_RANGE_RATIO) return 0
        return if (body > 0.0) 1 else -1
    }
}

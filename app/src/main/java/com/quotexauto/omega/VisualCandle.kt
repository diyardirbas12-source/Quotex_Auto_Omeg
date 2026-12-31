package com.quotexauto.omega

/** Normalized OHLC candle reconstructed from the visible chart area. */
data class VisualCandle(
    val x: Int,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val bullish: Boolean,
    val detectionConfidence: Double,
    val colorPurity: Double
)

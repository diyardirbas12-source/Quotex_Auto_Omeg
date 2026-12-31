package com.quotexauto.omega

/** Compatibility models retained for source files from the previous edition. */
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

data class IndicatorDecision(
    val strategyName: String,
    val signal: String,
    val strengthScore: Int,
    val reason: String
)

package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class SmartCandlePatternReport(
    val bullishPatterns: List<String>,
    val bearishPatterns: List<String>,
    val neutralPatterns: List<String>,
    val confidencePercent: Int
) {
    val primaryPattern: String
        get() = bullishPatterns.firstOrNull() ?: bearishPatterns.firstOrNull()
            ?: neutralPatterns.firstOrNull() ?: "لا يوجد نموذج واضح"

    fun summary(): String = primaryPattern + " · موثوقية شكلية " + confidencePercent + "%"
}

/** Pattern recognition is diagnostic; it never votes with or replaces the selected strategy. */
object SmartCandlePatternRecognizer {
    fun recognize(history: List<VisualCandle>, trigger: VisualCandle?): SmartCandlePatternReport {
        if (trigger == null || history.size < 2 || !valid(trigger) || history.takeLast(3).any { !valid(it) }) {
            return SmartCandlePatternReport(emptyList(), emptyList(), listOf("بيانات غير كافية"), 0)
        }

        val bullish = mutableListOf<String>()
        val bearish = mutableListOf<String>()
        val neutral = mutableListOf<String>()
        val current = shape(trigger)
        val previous = shape(history.last())
        val prior = history.getOrNull(history.lastIndex - 1)?.let(::shape)

        if (current.body <= 0.06) {
            when {
                current.lowerWick >= 0.62 && current.upperWick <= 0.12 -> neutral += "دوجي اليعسوب"
                current.upperWick >= 0.62 && current.lowerWick <= 0.12 -> neutral += "دوجي شاهد القبر"
                else -> neutral += "دوجي"
            }
        }
        if (current.body in 0.10..0.42 && current.lowerWick >= max(0.42, current.body * 1.7) &&
            current.upperWick <= 0.24 && current.closePosition >= 0.58
        ) bullish += "مطرقة"
        if (current.body in 0.10..0.42 && current.upperWick >= max(0.42, current.body * 1.7) &&
            current.lowerWick <= 0.24 && current.closePosition <= 0.42
        ) bearish += "شهاب / نجمة ساقطة"

        val prevCandle = history.last()
        val bullishEngulfing = prevCandle.close < prevCandle.open && trigger.close > trigger.open &&
            trigger.open <= prevCandle.close && trigger.close >= prevCandle.open && current.body >= 0.30
        val bearishEngulfing = prevCandle.close > prevCandle.open && trigger.close < trigger.open &&
            trigger.open >= prevCandle.close && trigger.close <= prevCandle.open && current.body >= 0.30
        if (bullishEngulfing) bullish += "ابتلاع صاعد"
        if (bearishEngulfing) bearish += "ابتلاع هابط"

        val inside = trigger.high <= prevCandle.high && trigger.low >= prevCandle.low
        if (inside) neutral += "شمعة داخلية"
        val bullishHarami = previous.bearish && current.bullish && current.body < previous.body * 0.55 &&
            trigger.high < prevCandle.open && trigger.low > prevCandle.close
        val bearishHarami = previous.bullish && current.bearish && current.body < previous.body * 0.55 &&
            trigger.high < prevCandle.close && trigger.low > prevCandle.open
        if (bullishHarami) bullish += "هارامي صاعد"
        if (bearishHarami) bearish += "هارامي هابط"

        if (prior != null) {
            val midpointPrior = (history[history.lastIndex - 1].open + history[history.lastIndex - 1].close) / 2.0
            val morningStar = prior.bearish && previous.body <= 0.35 && current.bullish &&
                trigger.close > midpointPrior && current.body >= 0.28
            val eveningStar = prior.bullish && previous.body <= 0.35 && current.bearish &&
                trigger.close < midpointPrior && current.body >= 0.28
            if (morningStar) bullish += "نجمة الصباح"
            if (eveningStar) bearish += "نجمة المساء"
        }

        val priorMidpoint = (prevCandle.open + prevCandle.close) / 2.0
        if (previous.bearish && current.bullish && trigger.open < prevCandle.low &&
            trigger.close > priorMidpoint && trigger.close < prevCandle.open
        ) bullish += "خط الثقب"
        if (previous.bullish && current.bearish && trigger.open > prevCandle.high &&
            trigger.close < priorMidpoint && trigger.close > prevCandle.open
        ) bearish += "غطاء السحابة الداكنة"

        if (bullish.isEmpty() && bearish.isEmpty() && neutral.isEmpty()) neutral += "لا يوجد نموذج كلاسيكي مكتمل"
        val strongest = (bullish.size + bearish.size) * 18 + neutral.size * 8
        val geometry = (trigger.detectionConfidence.coerceIn(0.0, 1.0) * 20.0).toInt()
        return SmartCandlePatternReport(
            bullish.distinct(), bearish.distinct(), neutral.distinct(),
            (strongest + geometry).coerceIn(0, 95)
        )
    }

    private data class Shape(
        val bullish: Boolean,
        val bearish: Boolean,
        val body: Double,
        val upperWick: Double,
        val lowerWick: Double,
        val closePosition: Double
    )

    private fun shape(candle: VisualCandle): Shape {
        val range = (candle.high - candle.low).coerceAtLeast(1e-10)
        return Shape(
            bullish = candle.close > candle.open,
            bearish = candle.close < candle.open,
            body = (abs(candle.close - candle.open) / range).coerceIn(0.0, 1.0),
            upperWick = ((candle.high - max(candle.open, candle.close)) / range).coerceIn(0.0, 1.0),
            lowerWick = ((min(candle.open, candle.close) - candle.low) / range).coerceIn(0.0, 1.0),
            closePosition = ((candle.close - candle.low) / range).coerceIn(0.0, 1.0)
        )
    }

    private fun valid(c: VisualCandle): Boolean =
        c.open.isFinite() && c.high.isFinite() && c.low.isFinite() && c.close.isFinite() &&
            c.high > c.low && c.high >= max(c.open, c.close) && c.low <= min(c.open, c.close)
}

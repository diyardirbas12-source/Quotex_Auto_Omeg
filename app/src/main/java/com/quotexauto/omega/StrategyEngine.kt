package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

data class StrategyResult(
    val signal: String,
    val strategyName: String,
    val reason: String,
    val strengthScore: Int
)

/**
 * The app intentionally exposes only two setups:
 * 1) Trend pullback continuation (EMA 9/21/50 + RSI + MACD momentum).
 * 2) Bollinger range reversal (flat regime + band re-entry + RSI + candle rejection).
 *
 * These are rule definitions, not claims of profitability. Inputs are screen-derived
 * chart-relative values, not broker OHLC quotes.
 */
object StrategyEngine {
    const val TREND_PULLBACK = "الاتجاه مع تصحيح EMA"
    const val RANGE_REVERSAL = "انعكاس النطاق Bollinger"
    val activeStrategies: List<String> = listOf(TREND_PULLBACK, RANGE_REVERSAL)

    private const val MIN_CANDLES = 50
    private const val RSI_PERIOD = 14
    private const val BAND_PERIOD = 20

    fun evaluate(closes: List<Double>, candles: List<VisualCandle>): StrategyResult {
        val values = closes.filter { it.isFinite() }
        if (values.size < MIN_CANDLES) {
            return StrategyResult(
                "WAIT",
                "الاستراتيجيتان بانتظار البيانات",
                "يلزم 50 شمعة مغلقة لتصفية الاتجاه العام واختبار الاستراتيجيتين.",
                0
            )
        }

        val ema9 = ema(values, 9)
        val ema21 = ema(values, 21)
        val ema50 = ema(values, 50)
        val rsiValues = rsiSeries(values, RSI_PERIOD)
        val macdHistogram = macdHistogram(values)
        val averageMove = values.zipWithNext().takeLast(20)
            .map { abs(it.second - it.first) }.average().coerceAtLeast(0.01)

        val last = values.lastIndex
        val prev = last - 1
        val rsiNow = rsiValues[last]
        val rsiPrev = rsiValues[prev]
        val histogramNow = macdHistogram[last]
        val histogramPrev = macdHistogram[prev]
        val lastCandle = candles.lastOrNull()
        val emaBull = ema9[last] > ema21[last] && ema21[last] > ema50[last]
        val emaBear = ema9[last] < ema21[last] && ema21[last] < ema50[last]

        // Strategy 1: trend structure, a recent return toward EMA9, then a confirmed
        // close back through EMA9 with RSI and MACD histogram supporting the move.
        val touchedPullback = (max(0, last - 6)..prev).any {
            abs(values[it] - ema9[it]) <= averageMove * 1.65
        }
        val bullTrendPullback = emaBull &&
            touchedPullback &&
            values[prev] <= ema9[prev] + averageMove * 0.18 &&
            values[last] > ema9[last] &&
            rsiNow in 50.0..68.0 &&
            rsiNow >= rsiPrev &&
            histogramNow > 0.0 &&
            histogramNow >= histogramPrev &&
            (lastCandle == null || lastCandle.bullish)
        val bearTrendPullback = emaBear &&
            touchedPullback &&
            values[prev] >= ema9[prev] - averageMove * 0.18 &&
            values[last] < ema9[last] &&
            rsiNow in 32.0..50.0 &&
            rsiNow <= rsiPrev &&
            histogramNow < 0.0 &&
            histogramNow <= histogramPrev &&
            (lastCandle == null || !lastCandle.bullish)

        if (bullTrendPullback || bearTrendPullback) {
            val direction = if (bullTrendPullback) "UP" else "DOWN"
            val strength = (
                68 +
                    (if (abs(ema9[last] - ema21[last]) > averageMove * 0.8) 8 else 0) +
                    (if (abs(histogramNow) > abs(histogramPrev)) 8 else 0) +
                    (if ((direction == "UP" && rsiNow in 54.0..64.0) ||
                        (direction == "DOWN" && rsiNow in 36.0..46.0)) 8 else 0)
                ).coerceIn(0, 92)
            return StrategyResult(
                direction,
                TREND_PULLBACK,
                "استراتيجية الاتجاه مع تصحيح EMA: اتجاه 9/21/50 متوافق، عودة من التصحيح، وRSI وMACD يؤكدان الحركة.",
                strength
            )
        }

        // Strategy 2: use only in a compressed/flat regime. The prior close must
        // pierce a 2-deviation Bollinger band; the latest close must return inside it.
        val bands = bollinger(values, BAND_PERIOD, 2.0)
        val flatRegime = abs(ema21[last] - ema50[last]) <= averageMove * 1.55 &&
            abs(ema9[last] - ema21[last]) <= averageMove * 1.35
        val lowerWick = lastCandle?.let {
            max(0.0, minOf(it.open, it.close) - it.low)
        } ?: 0.0
        val upperWick = lastCandle?.let {
            max(0.0, it.high - maxOf(it.open, it.close))
        } ?: 0.0
        val body = lastCandle?.let { abs(it.close - it.open) } ?: 0.0
        val bullRejection = lastCandle != null && lastCandle.bullish &&
            lowerWick >= max(body * 0.65, 0.03)
        val bearRejection = lastCandle != null && !lastCandle.bullish &&
            upperWick >= max(body * 0.65, 0.03)

        val lowerBandReentry = values[prev] <= bands.lower[prev] &&
            values[last] > bands.lower[last]
        val upperBandReentry = values[prev] >= bands.upper[prev] &&
            values[last] < bands.upper[last]
        val bullRangeReversal = flatRegime &&
            lowerBandReentry &&
            rsiNow in 27.0..43.0 &&
            rsiNow > rsiPrev &&
            bullRejection
        val bearRangeReversal = flatRegime &&
            upperBandReentry &&
            rsiNow in 57.0..73.0 &&
            rsiNow < rsiPrev &&
            bearRejection

        if (bullRangeReversal || bearRangeReversal) {
            val direction = if (bullRangeReversal) "UP" else "DOWN"
            val strength = (
                64 +
                    (if (abs(rsiNow - 50.0) >= 15.0) 8 else 0) +
                    (if ((direction == "UP" && lowerWick > body) ||
                        (direction == "DOWN" && upperWick > body)) 8 else 0)
                ).coerceIn(0, 88)
            return StrategyResult(
                direction,
                RANGE_REVERSAL,
                "استراتيجية انعكاس النطاق: السوق عرضي، إغلاق عاد داخل نطاق Bollinger مع رفض سعري وتحوّل RSI.",
                strength
            )
        }

        val state = when {
            emaBull -> "الاتجاه العام صاعد، لكن شرط التصحيح والعودة لم يكتمل"
            emaBear -> "الاتجاه العام هابط، لكن شرط التصحيح والعودة لم يكتمل"
            !flatRegime -> "السوق ليس في نطاق عرضي واضح؛ تم استبعاد انعكاس Bollinger"
            else -> "لا يوجد اختراق نطاق وعودة مؤكدة مع رفض سعري"
        }
        val directionalScore = (
            abs(ema9[last] - ema21[last]) / (averageMove * 2.5) * 55.0 +
                abs(histogramNow) / averageMove * 25.0 +
                abs(rsiNow - 50.0) / 50.0 * 20.0
            ).toInt().coerceIn(0, 99)
        return StrategyResult(
            "WAIT",
            "مراقبة الاستراتيجيتين المختارتين",
            "$state. لا توجد إشارة دخول مكتملة من الاستراتيجيتين.",
            directionalScore
        )
    }

    private data class Bands(val lower: List<Double>, val upper: List<Double>)

    private fun ema(values: List<Double>, period: Int): List<Double> {
        val alpha = 2.0 / (period + 1.0)
        val output = ArrayList<Double>(values.size)
        var current = values.first()
        output.add(current)
        for (i in 1 until values.size) {
            current = values[i] * alpha + current * (1.0 - alpha)
            output.add(current)
        }
        return output
    }

    private fun rsiSeries(values: List<Double>, period: Int): List<Double> {
        val result = MutableList(values.size) { 50.0 }
        if (values.size <= period) return result
        var gain = 0.0
        var loss = 0.0
        for (i in 1..period) {
            val delta = values[i] - values[i - 1]
            if (delta >= 0.0) gain += delta else loss -= delta
        }
        var avgGain = gain / period
        var avgLoss = loss / period
        result[period] = rsiValue(avgGain, avgLoss)
        for (i in (period + 1) until values.size) {
            val delta = values[i] - values[i - 1]
            avgGain = (avgGain * (period - 1) + max(0.0, delta)) / period
            avgLoss = (avgLoss * (period - 1) + max(0.0, -delta)) / period
            result[i] = rsiValue(avgGain, avgLoss)
        }
        for (i in 0 until period) result[i] = result[period]
        return result
    }

    private fun rsiValue(gain: Double, loss: Double): Double = when {
        loss == 0.0 && gain == 0.0 -> 50.0
        loss == 0.0 -> 100.0
        gain == 0.0 -> 0.0
        else -> 100.0 - 100.0 / (1.0 + gain / loss)
    }

    private fun macdHistogram(values: List<Double>): List<Double> {
        val fast = ema(values, 12)
        val slow = ema(values, 26)
        val line = fast.indices.map { fast[it] - slow[it] }
        val signal = ema(line, 9)
        return line.indices.map { line[it] - signal[it] }
    }

    private fun bollinger(values: List<Double>, period: Int, deviations: Double): Bands {
        val lower = MutableList(values.size) { values.first() }
        val upper = MutableList(values.size) { values.first() }
        for (i in values.indices) {
            val start = max(0, i - period + 1)
            val window = values.subList(start, i + 1)
            val mean = window.average()
            val variance = window.map { (it - mean) * (it - mean) }.average()
            val width = sqrt(variance) * deviations
            lower[i] = mean - width
            upper[i] = mean + width
        }
        return Bands(lower, upper)
    }
}

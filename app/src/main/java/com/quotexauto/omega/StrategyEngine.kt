package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max

data class StrategyResult(
    val signal: String,
    val strategyName: String,
    val reason: String,
    val strengthScore: Int
)

/**
 * The only entry strategy: EMA 9/21 trend + RSI 50-line confirmation.
 * The latest fully closed candle must agree with the direction.
 * MACD is an optional strength bonus and never blocks a signal.
 *
 * Inputs are reconstructed from screen pixels, not broker OHLC quotes.
 */
object StrategyEngine {
    const val SIMPLE_MOMENTUM = "EMA 9/21 + RSI M1"

    private const val MIN_CANDLES = 30
    private const val RSI_PERIOD = 14

    fun evaluate(closes: List<Double>, candles: List<VisualCandle>): StrategyResult {
        if (closes.size < MIN_CANDLES) {
            return wait("يلزم 30 شمعة مغلقة على الأقل؛ المتوفر ${closes.size}.", 0)
        }
        if (closes.any { !it.isFinite() } ||
            candles.size < closes.size ||
            candles.takeLast(closes.size).any {
                !it.open.isFinite() || !it.high.isFinite() ||
                    !it.low.isFinite() || !it.close.isFinite()
            }
        ) {
            return wait("بيانات الشموع المرئية غير مكتملة؛ انتظر اكتمال القراءة.", 0)
        }

        val values = closes
        val bars = candles.takeLast(values.size)
        val ema9 = ema(values, 9)
        val ema21 = ema(values, 21)
        val rsi = rsiSeries(values, RSI_PERIOD)
        val macd = macdHistogram(values)

        val last = values.lastIndex
        val current = bars[last]
        val currentRsi = rsi[last]
        val histogram = macd[last]
        val averageMove = values.zipWithNext().takeLast(20)
            .map { abs(it.second - it.first) }.average().coerceAtLeast(0.01)
        val emaGap = abs(ema9[last] - ema21[last])

        val upTrend = ema9[last] > ema21[last] && current.close > ema9[last]
        val downTrend = ema9[last] < ema21[last] && current.close < ema9[last]

        // Three of four directional votes; a flat EMA spread is not a trend.
        val upVotes = listOf(ema9[last] > ema21[last], current.close > ema9[last],
            currentRsi >= 50.0, current.bullish).count { it }
        val downVotes = listOf(ema9[last] < ema21[last], current.close < ema9[last],
            currentRsi < 50.0, !current.bullish).count { it }
        val upSignal = ema9[last] > ema21[last] && upVotes >= 3 && upVotes > downVotes
        val downSignal = ema9[last] < ema21[last] && downVotes >= 3 && downVotes > upVotes

        if (upSignal) {
            return StrategyResult("UP", SIMPLE_MOMENTUM,
                "UP: ثلاثة من أربعة شروط على الأقل متوافقة؛ اتجاه EMA صاعد.",
                signalStrength(emaGap, currentRsi - 50.0, histogram > 0.0, averageMove))
        }
        if (downSignal) {
            return StrategyResult("DOWN", SIMPLE_MOMENTUM,
                "DOWN: ثلاثة من أربعة شروط على الأقل متوافقة؛ اتجاه EMA هابط.",
                signalStrength(emaGap, 50.0 - currentRsi, histogram < 0.0, averageMove))
        }

        val reason = when {
            !upTrend && !downTrend -> "لا يوجد اتجاه واضح بين EMA9 وEMA21؛ انتظر."
            upTrend && !current.bullish -> "الاتجاه يميل للصعود، لكن آخر شمعة مغلقة هابطة."
            downTrend && current.bullish -> "الاتجاه يميل للهبوط، لكن آخر شمعة مغلقة صاعدة."
            upTrend && currentRsi < 50.0 -> "الاتجاه صاعد، لكن RSI لم يتجاوز 50 بعد."
            downTrend && currentRsi >= 50.0 -> "الاتجاه هابط، لكن RSI لم ينخفض دون 50 بعد."
            else -> "لم تتطابق إشارات EMA وRSI والشمعة."
        }

        // A confluence meter (not a probability): 25 EMA direction, 20 price location,
        // 20 RSI zone, 15 candle agreement and 5 optional MACD support.
        // The meter is capped below 70 while no entry signal is present.
        val upConfluence =
            (if (ema9[last] > ema21[last]) 25 else 0) +
            (if (current.close > ema9[last]) 20 else 0) +
            (if (currentRsi >= 50.0) 20 else 0) +
            (if (current.bullish) 15 else 0) +
            (if (histogram > 0.0) 5 else 0)

        val downConfluence =
            (if (ema9[last] < ema21[last]) 25 else 0) +
            (if (current.close < ema9[last]) 20 else 0) +
            (if (currentRsi < 50.0) 20 else 0) +
            (if (!current.bullish) 15 else 0) +
            (if (histogram < 0.0) 5 else 0)

        return wait(reason, max(upConfluence, downConfluence).coerceAtMost(69))
    }

    private fun signalStrength(
        emaGap: Double,
        rsiDistance: Double,
        macdAligned: Boolean,
        averageMove: Double
    ): Int {
        val trendPoints = (emaGap / averageMove * 5.0).toInt().coerceIn(0, 10)
        val rsiPoints = (rsiDistance * 0.35).toInt().coerceIn(0, 8)
        val macdBonus = if (macdAligned) 4 else 0
        return (70 + trendPoints + rsiPoints + macdBonus).coerceIn(70, 92)
    }

    private fun wait(reason: String, strength: Int) =
        StrategyResult("WAIT", SIMPLE_MOMENTUM, reason, strength.coerceIn(0, 69))

    private fun ema(values: List<Double>, period: Int): List<Double> {
        val alpha = 2.0 / (period + 1.0)
        val output = ArrayList<Double>(values.size)
        var current = values.first()
        output.add(current)
        for (index in 1 until values.size) {
            current = values[index] * alpha + current * (1.0 - alpha)
            output.add(current)
        }
        return output
    }

    private fun rsiSeries(values: List<Double>, period: Int): List<Double> {
        val result = MutableList(values.size) { 50.0 }
        if (values.size <= period) return result
        var gain = 0.0
        var loss = 0.0
        for (index in 1..period) {
            val change = values[index] - values[index - 1]
            if (change >= 0.0) gain += change else loss -= change
        }
        var averageGain = gain / period
        var averageLoss = loss / period
        result[period] = rsiValue(averageGain, averageLoss)
        for (index in (period + 1) until values.size) {
            val change = values[index] - values[index - 1]
            averageGain = (averageGain * (period - 1) + max(0.0, change)) / period
            averageLoss = (averageLoss * (period - 1) + max(0.0, -change)) / period
            result[index] = rsiValue(averageGain, averageLoss)
        }
        for (index in 0 until period) result[index] = result[period]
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
}

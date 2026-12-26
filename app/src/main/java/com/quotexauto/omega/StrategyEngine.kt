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
 * The only active M1 model: a weighted directional score built from
 * EMA structure, EMA slope, price location, RSI, MACD, 3-bar momentum,
 * and the latest candle body.
 *
 * With enough valid chart data this model always returns the stronger
 * direction (UP or DOWN). WAIT is reserved for insufficient/invalid data.
 * The score measures indicator agreement, not win probability.
 *
 * Inputs are reconstructed from screen pixels, not broker OHLC quotes.
 */
object StrategyEngine {
    const val SIMPLE_MOMENTUM = "EMA 9/21 + RSI + MACD M1"

    private const val MIN_CANDLES = 30
    private const val RSI_PERIOD = 14

    fun evaluate(closes: List<Double>, candles: List<VisualCandle>): StrategyResult {
        if (closes.size < MIN_CANDLES) {
            return wait("يلزم 30 شمعة مقروءة على الأقل؛ المتوفر ${closes.size}.", 0)
        }
        if (closes.any { !it.isFinite() } ||
            candles.size < closes.size ||
            candles.takeLast(closes.size).any {
                !it.open.isFinite() || !it.high.isFinite() ||
                    !it.low.isFinite() || !it.close.isFinite()
            }
        ) {
            return wait("بيانات الشموع المرئية غير مكتملة؛ لا يمكن تحديد اتجاه موثوق.", 0)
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

        // Use the detected candle range to normalize all screen-relative values.
        val averageRange = bars.takeLast(20)
            .map { max(abs(it.high - it.low), abs(it.close - it.open)) }
            .average()
            .coerceAtLeast(0.02)

        val emaSpread = ema9[last] - ema21[last]
        val emaSlope = ema21[last] - ema21[(last - 4).coerceAtLeast(0)]
        val priceVsEma = current.close - ema9[last]
        val threeBarMove = values[last] - values[last - 3]
        val candleBody = current.close - current.open

        // Signed points add up to 100. Positive favours UP; negative favours DOWN.
        val emaPoints = normalized(emaSpread, averageRange * 1.5) * 24.0
        val slopePoints = normalized(emaSlope, averageRange * 2.0) * 16.0
        val pricePoints = normalized(priceVsEma, averageRange) * 14.0
        val rsiPoints = normalized(currentRsi - 50.0, 18.0) * 14.0
        val macdPoints = normalized(histogram, averageRange * 2.5) * 10.0
        val momentumPoints = normalized(threeBarMove, averageRange * 2.0) * 14.0
        val candlePoints = normalized(candleBody, averageRange) * 8.0

        val directionalScore = emaPoints + slopePoints + pricePoints +
            rsiPoints + macdPoints + momentumPoints + candlePoints

        // In a nearly balanced market, break the tie with recent price movement.
        // This avoids a permanent WAIT while keeping the score low to show weak agreement.
        val tieBreak = normalized(emaSlope, averageRange * 2.0) * 0.45 +
            normalized(threeBarMove, averageRange * 2.0) * 0.40 +
            normalized(candleBody, averageRange) * 0.15
        val signedDirection = when {
            abs(directionalScore) >= 0.75 -> directionalScore
            abs(tieBreak) > 0.001 -> tieBreak
            values[last] >= values.first() -> 0.001
            else -> -0.001
        }

        val isUp = signedDirection > 0.0
        val signal = if (isUp) "UP" else "DOWN"
        val magnitude = max(abs(directionalScore), abs(tieBreak) * 8.0)
        val strength = (50 + (magnitude * 0.45).toInt()).coerceIn(50, 95)
        val quality = when {
            strength >= 80 -> "توافق مرتفع نسبيًا"
            strength >= 65 -> "توافق متوسط"
            else -> "ميل ضعيف؛ الاتجاه المختار هو الأقوى نسبيًا فقط"
        }
        val directionText = if (isUp) "صعود" else "هبوط"
        val reason = "$signal: ميل $directionText محسوب من EMA9/21 وميل EMA21 وRSI وMACD وزخم آخر 3 شموع؛ $quality. التوافق $strength/100 وليس احتمال ربح."

        return StrategyResult(signal, SIMPLE_MOMENTUM, reason, strength)
    }

    private fun normalized(value: Double, scale: Double): Double {
        if (!scale.isFinite() || scale <= 0.0 || !value.isFinite()) return 0.0
        return (value / scale).coerceIn(-1.0, 1.0)
    }

    private fun wait(reason: String, strength: Int) =
        StrategyResult("WAIT", SIMPLE_MOMENTUM, reason, strength.coerceIn(0, 49))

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

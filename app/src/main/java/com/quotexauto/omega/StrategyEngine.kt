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
 * Hybrid precision model:
 * 1) Preserve the previous v1.7 EMA9/21 + 3-of-4 confirmation as the preferred setup.
 * 2) When that strict setup is absent but at least 30 valid candles exist, provide the
 *    stronger directional bias from a multi-factor vote instead of remaining in WAIT.
 * 3) Report indicator confluence separately from measured win rate.
 *
 * Inputs are reconstructed from chart pixels, not official broker OHLC quotes.
 */
object StrategyEngine {
    const val SIMPLE_MOMENTUM = "EMA 9/21 precision + multi-factor fallback M1"

    private const val MIN_CANDLES = 30
    private const val RSI_PERIOD = 14

    fun evaluate(closes: List<Double>, candles: List<VisualCandle>): StrategyResult {
        if (closes.size < MIN_CANDLES) {
            return wait("يلزم 30 شمعة صالحة على الأقل؛ المتوفر ${closes.size}.", 0)
        }
        if (closes.any { !it.isFinite() } ||
            candles.size < closes.size ||
            candles.takeLast(closes.size).any {
                !it.open.isFinite() || !it.high.isFinite() ||
                    !it.low.isFinite() || !it.close.isFinite() ||
                    it.high < it.low
            }
        ) {
            return wait("بيانات الشموع المرئية غير مكتملة أو غير صالحة؛ تعذّر تحديد الاتجاه.", 0)
        }

        val values = closes
        val bars = candles.takeLast(values.size)
        val ema9 = ema(values, 9)
        val ema21 = ema(values, 21)
        val ema50 = if (values.size >= 50) ema(values, 50) else null
        val rsi = rsiSeries(values, RSI_PERIOD)
        val macd = macdHistogram(values)

        val last = values.lastIndex
        val current = bars[last]
        val currentRsi = rsi[last]
        val histogram = macd[last]
        val emaBullish = ema9[last] > ema21[last]
        val emaBearish = ema9[last] < ema21[last]
        val priceAboveFast = current.close > ema9[last]
        val priceBelowFast = current.close < ema9[last]
        val rsiBullish = currentRsi >= 50.0
        val rsiBearish = currentRsi < 50.0
        val macdBullish = histogram > 0.0
        val macdBearish = histogram < 0.0
        val momentum = values[last] - values[last - 3]
        val slope = ema21[last] - ema21[(last - 4).coerceAtLeast(0)]
        val mediumBullish = ema50?.let { ema21[last] > it[last] } ?: (slope > 0.0)
        val mediumBearish = ema50?.let { ema21[last] < it[last] } ?: (slope < 0.0)

        // Preferred setup from v1.7: a clear EMA9/21 trend plus three of four checks.
        val upCoreVotes = listOf(emaBullish, priceAboveFast, rsiBullish, current.bullish).count { it }
        val downCoreVotes = listOf(emaBearish, priceBelowFast, rsiBearish, !current.bullish).count { it }
        val strictUp = emaBullish && upCoreVotes >= 3 && upCoreVotes > downCoreVotes
        val strictDown = emaBearish && downCoreVotes >= 3 && downCoreVotes > upCoreVotes

        // Wider vote set is used only to select a direction when the strict setup is absent.
        // EMA9/21 and the medium trend have extra weight to avoid following one noisy candle.
        val upPoints =
            (if (emaBullish) 2 else 0) +
            (if (mediumBullish) 2 else 0) +
            (if (slope > 0.0) 1 else 0) +
            (if (priceAboveFast) 1 else 0) +
            (if (rsiBullish) 1 else 0) +
            (if (macdBullish) 1 else 0) +
            (if (momentum > 0.0) 1 else 0) +
            (if (current.bullish) 1 else 0)

        val downPoints =
            (if (emaBearish) 2 else 0) +
            (if (mediumBearish) 2 else 0) +
            (if (slope < 0.0) 1 else 0) +
            (if (priceBelowFast) 1 else 0) +
            (if (rsiBearish) 1 else 0) +
            (if (macdBearish) 1 else 0) +
            (if (momentum < 0.0) 1 else 0) +
            (if (!current.bullish) 1 else 0)

        val isUp = when {
            strictUp -> true
            strictDown -> false
            upPoints != downPoints -> upPoints > downPoints
            slope != 0.0 -> slope > 0.0
            momentum != 0.0 -> momentum > 0.0
            else -> current.close >= current.open
        }

        val chosenPoints = if (isUp) upPoints else downPoints
        val opposingPoints = if (isUp) downPoints else upPoints
        val score = (50 + chosenPoints * 5 - opposingPoints * 2)
            .coerceIn(50, 95)

        val strictCore = if (isUp) strictUp else strictDown
        val trendAligned = if (isUp) mediumBullish && slope > 0.0 else mediumBearish && slope < 0.0
        val momentumAligned = if (isUp) macdBullish && momentum > 0.0 else macdBearish && momentum < 0.0
        val quality = when {
            strictCore && trendAligned && momentumAligned && score >= 80 ->
                "نموذج الدخول الأساسي مكتمل وتوافق المؤشرات ${score}/100"
            strictCore && score >= 80 ->
                "نموذج EMA/RSI مكتمل؛ تأكيد الاتجاه المتوسط أو الزخم غير كامل، التوافق ${score}/100"
            strictCore -> "شروط EMA/RSI مكتملة لكن قوة التوافق ${score}/100"
            score >= 80 -> "الاتجاه المرجح مدعوم بتوافق مرتفع نسبيًا ${score}/100"
            else -> "الاتجاه المرجح أضعف من مستوى التوافق 80/100؛ لا تعتبره إشارة عالية الجودة"
        }
        val direction = if (isUp) "UP" else "DOWN"
        val arabicDirection = if (isUp) "صعود" else "هبوط"
        val reason = "$direction: ميل $arabicDirection من EMA9/21 والاتجاه المتوسط وRSI وMACD وزخم 3 شموع. $quality. الرقم توافق مؤشرات وليس نسبة نجاح."

        return StrategyResult(direction, SIMPLE_MOMENTUM, reason, score)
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

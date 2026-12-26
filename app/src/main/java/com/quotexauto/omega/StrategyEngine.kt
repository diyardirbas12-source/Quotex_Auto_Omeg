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
 * The one and only entry strategy: the original v1.7 EMA9/EMA21 + 3-of-4 model.
 *
 * EMA direction is mandatory. The other three votes are:
 * 1) close relative to EMA9,
 * 2) RSI(14) relative to 50,
 * 3) latest candle body direction.
 *
 * EMA21 slope, EMA50, MACD, trend persistence and recent momentum are confirmation
 * and scoring factors only; they never create a second/fallback entry strategy.
 * WAIT is returned when the original EMA + 3-of-4 rule is not satisfied or the
 * screen-derived candle data is insufficient/invalid.
 *
 * The strength score measures technical confluence, not win probability or accuracy.
 */
object StrategyEngine {
    const val SIMPLE_MOMENTUM = "EMA 9/21 · 3-of-4 · RSI M1"

    private const val MIN_CANDLES = 30
    private const val RSI_PERIOD = 14

    fun evaluate(closes: List<Double>, candles: List<VisualCandle>): StrategyResult {
        if (closes.size < MIN_CANDLES) {
            return wait("يلزم 30 شمعة صالحة على الأقل؛ المتوفر ${closes.size}.", 0)
        }

        val bars = candles.takeLast(closes.size)
        if (closes.any { !it.isFinite() } ||
            bars.size != closes.size ||
            bars.any {
                !it.open.isFinite() || !it.high.isFinite() ||
                    !it.low.isFinite() || !it.close.isFinite() ||
                    it.high < it.low ||
                    it.high < max(it.open, it.close) ||
                    it.low > minOf(it.open, it.close)
            }
        ) {
            return wait("بيانات الشموع المرئية غير مكتملة أو غير صالحة؛ تعذّر الحساب.", 0)
        }

        val ema9 = ema(closes, 9)
        val ema21 = ema(closes, 21)
        val ema50 = if (closes.size >= 50) ema(closes, 50) else null
        val rsi = rsiSeries(closes, RSI_PERIOD)
        val histogram = macdHistogram(closes)

        val last = closes.lastIndex
        val current = bars[last]
        val emaUp = ema9[last] > ema21[last]
        val emaDown = ema9[last] < ema21[last]
        val priceUp = current.close > ema9[last]
        val priceDown = current.close < ema9[last]
        val currentRsi = rsi[last]
        val rsiUp = currentRsi >= 50.0
        val rsiDown = currentRsi < 50.0
        val candleUp = current.bullish && current.close > current.open
        val candleDown = !current.bullish && current.close < current.open

        // Original v1.7 rule: EMA direction is compulsory, and at least 3/4 votes align.
        val upVotes = listOf(emaUp, priceUp, rsiUp, candleUp).count { it }
        val downVotes = listOf(emaDown, priceDown, rsiDown, candleDown).count { it }
        val upCore = emaUp && upVotes >= 3 && upVotes > downVotes
        val downCore = emaDown && downVotes >= 3 && downVotes > upVotes

        val averageMove = closes.zipWithNext().takeLast(20)
            .map { abs(it.second - it.first) }.average().coerceAtLeast(0.01)
        val emaGap = abs(ema9[last] - ema21[last])
        val emaGapRatio = emaGap / averageMove
        val emaSlope = ema21[last] - ema21[(last - 4).coerceAtLeast(0)]
        val slopeAlignedUp = emaSlope > 0.0
        val slopeAlignedDown = emaSlope < 0.0
        val emaPersistenceUp = (max(0, last - 2)..last).count { ema9[it] > ema21[it] }
        val emaPersistenceDown = (max(0, last - 2)..last).count { ema9[it] < ema21[it] }

        // Precision upgrade to the same v1.7 strategy: preserve EMA + 3-of-4,
        // and reject weak/flat crosses unless EMA21 slope and recent EMA persistence
        // confirm that same direction. This is a filter, not a second strategy.
        val upSignal = upCore && slopeAlignedUp && emaGapRatio >= 0.55 && emaPersistenceUp >= 2
        val downSignal = downCore && slopeAlignedDown && emaGapRatio >= 0.55 && emaPersistenceDown >= 2

        if (!upSignal && !downSignal) {
            val requiredDirection = when {
                upCore && (!slopeAlignedUp || emaGapRatio < 0.55 || emaPersistenceUp < 2) ->
                    "شروط EMA + 3/4 للصعود متحققة، لكن ميل/قوة EMA غير كافٍ لتأكيد الدخول."
                downCore && (!slopeAlignedDown || emaGapRatio < 0.55 || emaPersistenceDown < 2) ->
                    "شروط EMA + 3/4 للهبوط متحققة، لكن ميل/قوة EMA غير كافٍ لتأكيد الدخول."
                emaUp -> "EMA يميل للصعود لكن شروط الدخول لم تصل إلى 3 من 4 (المتحقق $upVotes/4)."
                emaDown -> "EMA يميل للهبوط لكن شروط الدخول لم تصل إلى 3 من 4 (المتحقق $downVotes/4)."
                else -> "EMA9 وEMA21 متقاربان أو متساويان؛ لا يوجد اتجاه إلزامي صالح للدخول."
            }
            return wait(requiredDirection, max(upVotes, downVotes) * 15)
        }

        val isUp = upSignal
        val direction = if (isUp) "UP" else "DOWN"
        val chosenVotes = if (isUp) upVotes else downVotes
        val slopeAligned = if (isUp) emaSlope > 0.0 else emaSlope < 0.0
        val ema50Aligned = ema50?.let {
            if (isUp) ema21[last] > it[last] else ema21[last] < it[last]
        } ?: false
        val macdAligned = if (isUp) histogram[last] > 0.0 else histogram[last] < 0.0
        val macdRising = if (histogram.size >= 2) {
            if (isUp) histogram[last] > histogram[last - 1]
            else histogram[last] < histogram[last - 1]
        } else false
        val recentMomentum = closes[last] - closes[(last - 3).coerceAtLeast(0)]
        val momentumAligned = if (isUp) recentMomentum > 0.0 else recentMomentum < 0.0
        val emaPersistence = (max(0, last - 2)..last).count {
            if (isUp) ema9[it] > ema21[it] else ema9[it] < ema21[it]
        }

        val trendPoints = (emaGap / averageMove * 5.0).toInt().coerceIn(0, 10)
        val rsiDistance = if (isUp) currentRsi - 50.0 else 50.0 - currentRsi
        val rsiPoints = (rsiDistance * 0.30).toInt().coerceIn(0, 8)
        val confirmationPoints =
            (if (slopeAligned) 4 else 0) +
            (if (ema50Aligned) 4 else 0) +
            (if (macdAligned) 4 else 0) +
            (if (macdRising) 2 else 0) +
            (if (momentumAligned) 3 else 0) +
            emaPersistence
        val score = (70 + trendPoints + rsiPoints + confirmationPoints).coerceIn(70, 95)

        val confirmationCount = listOf(
            slopeAligned, ema50Aligned, macdAligned, momentumAligned
        ).count { it }
        val quality = when {
            score >= 85 && confirmationCount >= 3 ->
                "3/4 متحققة مع اتجاه EMA قوي وتأكيدات متعددة"
            score >= 80 && confirmationCount >= 2 ->
                "3/4 متحققة مع تأكيدات اتجاه وزخم"
            else ->
                "شرط الدخول 3/4 متحقق؛ قوة التأكيد الإضافي متوسطة"
        }
        val reason = "$direction: EMA إلزامي + توافق الشروط $chosenVotes/4. $quality. القوة $score/100 هي توافق فني وليست نسبة نجاح."

        return StrategyResult(direction, SIMPLE_MOMENTUM, reason, score)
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

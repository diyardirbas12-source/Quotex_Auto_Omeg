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
 * Precision-first M1 strategy.
 *
 * The entry condition preserves v1.7 exactly:
 * - EMA9/EMA21 direction is mandatory.
 * - At least 3 of 4 votes must align: EMA direction, close vs EMA9, RSI(14) vs 50,
 *   and the latest candle body.
 *
 * EMA50, EMA21 slope, MACD and 3-candle momentum strengthen the confluence score;
 * they do not veto a valid 3-of-4 entry. If valid candle data exists but the strict
 * 3-of-4 setup is absent, the engine still reports the EMA-led directional bias
 * with a score below 80 instead of remaining in WAIT.
 *
 * Scores are technical-condition confluence, never win probability or accuracy.
 */
object StrategyEngine {
    const val SIMPLE_MOMENTUM = "EMA 9/21 · 3/4 + EMA50/RSI/MACD M1"

    private const val MIN_CANDLES = 30
    private const val RSI_PERIOD = 14
    private const val EPSILON = 1e-9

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
                    it.high + EPSILON < max(it.open, it.close) ||
                    it.low - EPSILON > minOf(it.open, it.close)
            }
        ) {
            return wait("بيانات الشموع المرئية غير مكتملة أو غير صالحة؛ تعذّر الحساب.", 0)
        }

        val ema9 = ema(closes, 9)
        val ema21 = ema(closes, 21)
        val ema50 = if (closes.size >= 50) ema(closes, 50) else null
        val rsi = rsiSeries(closes, RSI_PERIOD)
        val macd = macdHistogram(closes)

        val last = closes.lastIndex
        val current = bars[last]
        val emaSpread = ema9[last] - ema21[last]
        val emaSlope = ema21[last] - ema21[(last - 4).coerceAtLeast(0)]
        val recentMomentum = closes[last] - closes[last - 3]
        val histogram = macd[last]
        val currentRsi = rsi[last]
        val averageMove = closes.zipWithNext().takeLast(20)
            .map { abs(it.second - it.first) }.average().coerceAtLeast(0.01)
        val emaGapRatio = abs(emaSpread) / averageMove
        val emaSlopeRatio = abs(emaSlope) / averageMove

        val emaUp = emaSpread > EPSILON
        val emaDown = emaSpread < -EPSILON
        val priceUp = current.close > ema9[last]
        val priceDown = current.close < ema9[last]
        val rsiUp = currentRsi >= 50.0
        val rsiDown = currentRsi < 50.0
        val candleUp = current.bullish && current.close > current.open
        val candleDown = !current.bullish && current.close < current.open

        // Original v1.7 four-condition vote. EMA side is mandatory, not a weighted hint.
        val upVotes = listOf(emaUp, priceUp, rsiUp, candleUp).count { it }
        val downVotes = listOf(emaDown, priceDown, rsiDown, candleDown).count { it }
        val strictUp = emaUp && upVotes >= 3 && upVotes > downVotes
        val strictDown = emaDown && downVotes >= 3 && downVotes > upVotes

        // Secondary confirmations strengthen (but never block) the strict core.
        val ema50Up = ema50?.let { ema21[last] > it[last] } ?: false
        val ema50Down = ema50?.let { ema21[last] < it[last] } ?: false
        val slopeUp = emaSlope > EPSILON
        val slopeDown = emaSlope < -EPSILON
        val macdUp = histogram > EPSILON
        val macdDown = histogram < -EPSILON
        val momentumUp = recentMomentum > EPSILON
        val momentumDown = recentMomentum < -EPSILON

        // No WAIT for valid data: retain EMA9/21 direction. Only a genuinely flat
        // EMA cross uses EMA21 slope, then EMA50, then recent price movement as a tie-break.
        val directionUp = when {
            strictUp -> true
            strictDown -> false
            emaUp -> true
            emaDown -> false
            slopeUp -> true
            slopeDown -> false
            ema50Up && !ema50Down -> true
            ema50Down && !ema50Up -> false
            recentMomentum > EPSILON -> true
            recentMomentum < -EPSILON -> false
            closes[last] >= closes[last - 1] -> true
            else -> false
        }

        val chosenVotes = if (directionUp) upVotes else downVotes
        val strictCore = if (directionUp) strictUp else strictDown
        val secondaryVotes = if (directionUp) {
            listOf(ema50Up, slopeUp, macdUp, momentumUp).count { it }
        } else {
            listOf(ema50Down, slopeDown, macdDown, momentumDown).count { it }
        }
        val fourthVote = chosenVotes == 4
        val strongEmaStructure = emaGapRatio >= 0.45 && emaSlopeRatio >= 0.45
        val highQualityEntry = strictCore && strongEmaStructure && secondaryVotes >= 2

        // Scores above 80 require the EMA-mandatory 3-of-4 rule plus a meaningful
        // EMA spread/slope and at least two independent secondary confirmations.
        // Valid but weaker conditions still produce a directional bias below 80.
        val score = if (highQualityEntry) {
            (81 + (if (fourthVote) 3 else 0) + secondaryVotes * 2 +
                (abs(currentRsi - 50.0) / 10.0).toInt().coerceIn(0, 2))
                .coerceIn(81, 95)
        } else {
            (55 + chosenVotes * 5 + secondaryVotes * 2 +
                (if (strictCore && strongEmaStructure) 3 else 0))
                .coerceIn(50, 79)
        }

        val direction = if (directionUp) "UP" else "DOWN"
        val arabicDirection = if (directionUp) "صعود" else "هبوط"
        val voteText = "$chosenVotes/4"
        val quality = when {
            highQualityEntry && secondaryVotes >= 3 ->
                "EMA متباعد ومائل بقوة؛ شرط 3 من 4 وتأكيدات إضافية متحققة"
            highQualityEntry ->
                "شرط 3 من 4 واتجاه EMA متحققان مع تأكيدين إضافيين"
            strictCore && !strongEmaStructure ->
                "شرط 3 من 4 متحقق لكن قوة اتجاه EMA غير كافية لدرجة 80+"
            strictCore ->
                "شرط 3 من 4 متحقق لكن التأكيدات الإضافية غير كافية لدرجة 80+"
            emaUp || emaDown ->
                "ميل EMA موجود لكن شرط 3 من 4 غير مكتمل؛ هذه قراءة اتجاهية وليست دخولًا عالي الجودة"
            else ->
                "اتجاه EMA متعادل؛ استُخدم ميل EMA21/الاتجاه السعري ككاسر تعادل، والإشارة ضعيفة"
        }
        val reason = "$direction: اتجاه EMA ${if (emaUp) "صاعد" else if (emaDown) "هابط" else "متعادل"}، توافق الشروط $voteText. $quality. التوافق $score/100 وليس نسبة نجاح."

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

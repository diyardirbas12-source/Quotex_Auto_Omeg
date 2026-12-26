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
 * The single entry model: mandatory EMA9/EMA21 direction + at least 3 of 4 votes.
 * Core trend-quality gates remain strict. RSI band, MACD direction and directional
 * efficiency are a secondary confirmation group: at least 2 of 3 must agree.
 * No secondary indicator can create an entry without the mandatory core setup.
 *
 * The displayed score measures technical confluence, not win probability.
 */
object StrategyEngine {
    const val SIMPLE_MOMENTUM = "EMA 9/21 · 3-of-4 · ADX/DI · RSI M1"

    private const val MIN_CANDLES = 30
    private const val RSI_PERIOD = 14
    private const val ADX_PERIOD = 14
    private const val MIN_ADX = 22.0
    private const val MIN_EMA_GAP_ATR = 0.35
    private const val MIN_EMA_SLOPE_ATR = 0.35
    private const val MIN_EFFICIENCY = 0.25
    private const val MIN_EMA_PERSISTENCE = 2
    private const val REQUIRED_SECONDARY_CONFIRMATIONS = 2

    private data class AdxMetrics(
        val adx: Double,
        val plusDi: Double,
        val minusDi: Double,
        val averageTrueRange: Double
    )

    fun evaluate(closes: List<Double>, candles: List<VisualCandle>): StrategyResult {
        if (closes.size < MIN_CANDLES) {
            return wait("يلزم 30 شمعة مكتملة وصالحة على الأقل؛ المتوفر ${closes.size}.", 0)
        }

        if (candles.size != closes.size ||
            closes.any { !it.isFinite() } ||
            candles.any {
                !it.open.isFinite() || !it.high.isFinite() ||
                    !it.low.isFinite() || !it.close.isFinite() ||
                    it.high <= it.low ||
                    it.high < max(it.open, it.close) ||
                    it.low > minOf(it.open, it.close)
            } ||
            candles.indices.any { abs(candles[it].close - closes[it]) > 0.001 } ||
            candles.zipWithNext().any { it.first.x >= it.second.x }
        ) {
            return wait("بيانات الشموع المرئية غير متسقة أو غير صالحة؛ أُلغيت الإشارة بدلًا من التخمين.", 0)
        }

        val adx = calculateAdx(candles, ADX_PERIOD)
            ?: return wait("تعذر حساب ADX من بيانات OHLC المكتملة؛ لا توجد إشارة.", 0)

        val ema9 = ema(closes, 9)
        val ema21 = ema(closes, 21)
        // EMA50 is a bonus diagnostic only; it is unavailable in shorter visible histories.
        val ema50 = if (closes.size >= 50) ema(closes, 50) else null
        val rsi = rsiSeries(closes, RSI_PERIOD)
        val histogram = macdHistogram(closes)

        val last = closes.lastIndex
        val current = candles[last]
        val emaUp = ema9[last] > ema21[last]
        val emaDown = ema9[last] < ema21[last]
        val priceUp = current.close > ema9[last]
        val priceDown = current.close < ema9[last]
        val currentRsi = rsi[last]
        val rsiUpVote = currentRsi >= 50.0
        val rsiDownVote = currentRsi < 50.0
        val candleUp = current.bullish && current.close > current.open
        val candleDown = !current.bullish && current.close < current.open

        // Original v1.7 voting rule: EMA direction is mandatory, plus 3 of 4 aligned votes.
        val upVotes = listOf(emaUp, priceUp, rsiUpVote, candleUp).count { it }
        val downVotes = listOf(emaDown, priceDown, rsiDownVote, candleDown).count { it }
        val upCore = emaUp && upVotes >= 3 && upVotes > downVotes
        val downCore = emaDown && downVotes >= 3 && downVotes > upVotes

        val atr = adx.averageTrueRange.coerceAtLeast(0.01)
        val emaGapRatio = abs(ema9[last] - ema21[last]) / atr
        val emaSlope = ema21[last] - ema21[(last - 5).coerceAtLeast(0)]
        val emaSlopeRatio = abs(emaSlope) / atr
        val slopeAlignedUp = emaSlope > 0.0
        val slopeAlignedDown = emaSlope < 0.0
        val emaPersistenceUp = (max(0, last - 2)..last).count { ema9[it] > ema21[it] }
        val emaPersistenceDown = (max(0, last - 2)..last).count { ema9[it] < ema21[it] }

        val efficiencyStart = (last - 8).coerceAtLeast(0)
        val pathLength = (efficiencyStart + 1..last)
            .sumOf { abs(closes[it] - closes[it - 1]) }
        val efficiencyRatio = if (pathLength > 0.0) {
            abs(closes[last] - closes[efficiencyStart]) / pathLength
        } else {
            0.0
        }

        val isUpCandidate = when {
            upCore -> true
            downCore -> false
            else -> null
        }

        if (isUpCandidate == null) {
            val voteReason = when {
                emaUp -> "EMA يميل للصعود لكن شرط 3/4 لم يتحقق ($upVotes/4)."
                emaDown -> "EMA يميل للهبوط لكن شرط 3/4 لم يتحقق ($downVotes/4)."
                else -> "EMA9 وEMA21 متساويان أو متقاربان؛ لا يوجد اتجاه إلزامي صالح."
            }
            return wait(voteReason, max(upVotes, downVotes) * 13)
        }

        val direction = if (isUpCandidate) "UP" else "DOWN"
        val chosenVotes = if (isUpCandidate) upVotes else downVotes
        val slopeAligned = if (isUpCandidate) slopeAlignedUp else slopeAlignedDown
        val persistence = if (isUpCandidate) emaPersistenceUp else emaPersistenceDown
        val diAligned = if (isUpCandidate) adx.plusDi > adx.minusDi else adx.minusDi > adx.plusDi
        val rsiInEntryBand = if (isUpCandidate) {
            currentRsi in 53.0..75.0
        } else {
            currentRsi in 25.0..47.0
        }
        val macdAligned = if (isUpCandidate) {
            histogram[last] > 0.0
        } else {
            histogram[last] < 0.0
        }
        val efficiencyConfirmed = efficiencyRatio >= MIN_EFFICIENCY

        // Non-negotiable trend structure: all five must pass.
        val rejectedBy = mutableListOf<String>()
        if (!slopeAligned || emaSlopeRatio < MIN_EMA_SLOPE_ATR) {
            rejectedBy.add("ميل EMA21 ضعيف أو معكوس بالنسبة إلى ATR (المطلوب ≥0.35)")
        }
        if (emaGapRatio < MIN_EMA_GAP_ATR) {
            rejectedBy.add("المسافة بين EMA9 وEMA21 ضعيفة (المطلوب ≥0.35 ATR)")
        }
        if (persistence < MIN_EMA_PERSISTENCE) {
            rejectedBy.add("اتجاه EMA لم يثبت في شمعتين من آخر ثلاث")
        }
        if (adx.adx < MIN_ADX) {
            rejectedBy.add("قوة الاتجاه ADX=${adx.adx.toInt()} أقل من الحد 22")
        }
        if (!diAligned) {
            rejectedBy.add("اتجاه +DI/-DI لا يؤكد اتجاه الإشارة")
        }
        if (rejectedBy.isNotEmpty()) {
            return wait(
                "$direction مرشح وفق EMA و$chosenVotes/4، لكن رُفض: ${rejectedBy.joinToString("؛ ")}.",
                max(0, 68 - rejectedBy.size * 5)
            )
        }

        // Flexible confirmation pack: at least 2/3 are still required.
        // This removes redundant all-or-nothing rejection without weakening the core.
        val secondaryConfirmations = listOf(
            rsiInEntryBand,
            macdAligned,
            efficiencyConfirmed
        ).count { it }
        if (secondaryConfirmations < REQUIRED_SECONDARY_CONFIRMATIONS) {
            val failedChecks = buildList {
                if (!rsiInEntryBand) add("RSI خارج النطاق المحافظ")
                if (!macdAligned) add("MACD Histogram لا يؤكد الاتجاه")
                if (!efficiencyConfirmed) add("حركة السعر متعرجة")
            }
            return wait(
                "$direction مرشح وفق EMA و$chosenVotes/4، لكن التأكيدات الثانوية ${secondaryConfirmations}/3 فقط؛ المطلوب 2/3. ${failedChecks.joinToString("؛ ")}.",
                66
            )
        }

        val ema50Aligned = ema50?.let {
            if (isUpCandidate) ema21[last] > it[last] else ema21[last] < it[last]
        } ?: false
        val macdRising = if (isUpCandidate) {
            histogram[last] > histogram[last - 1]
        } else {
            histogram[last] < histogram[last - 1]
        }
        val momentum = closes[last] - closes[(last - 3).coerceAtLeast(0)]
        val momentumAligned = if (isUpCandidate) momentum > 0.0 else momentum < 0.0

        val trendPoints =
            ((adx.adx - MIN_ADX) / 3.0).toInt().coerceIn(0, 7) +
                (emaGapRatio * 2.0).toInt().coerceIn(0, 5) +
                (emaSlopeRatio * 2.0).toInt().coerceIn(0, 5)
        val confirmationPoints =
            secondaryConfirmations * 3 +
                (if (ema50Aligned) 2 else 0) +
                (if (macdRising) 2 else 0) +
                (if (momentumAligned) 2 else 0) +
                persistence
        val score = (72 + trendPoints + confirmationPoints).coerceIn(70, 95)
        val reason =
            "$direction: EMA إلزامي + توافق $chosenVotes/4؛ ADX=${adx.adx.toInt()}، RSI=${currentRsi.toInt()}، التأكيدات الثانوية=${secondaryConfirmations}/3. القوة $score/100 توافق فني وليست نسبة نجاح."

        return StrategyResult(direction, SIMPLE_MOMENTUM, reason, score)
    }

    private fun wait(reason: String, strength: Int) =
        StrategyResult("WAIT", SIMPLE_MOMENTUM, reason, strength.coerceIn(0, 69))

    private fun calculateAdx(bars: List<VisualCandle>, period: Int): AdxMetrics? {
        if (bars.size < period * 2) return null

        val trueRange = DoubleArray(bars.size)
        val plusDm = DoubleArray(bars.size)
        val minusDm = DoubleArray(bars.size)

        for (index in 1 until bars.size) {
            val previous = bars[index - 1]
            val current = bars[index]
            val upwardMove = current.high - previous.high
            val downwardMove = previous.low - current.low

            trueRange[index] = maxOf(
                current.high - current.low,
                abs(current.high - previous.close),
                abs(current.low - previous.close)
            )
            plusDm[index] = if (upwardMove > downwardMove && upwardMove > 0.0) upwardMove else 0.0
            minusDm[index] = if (downwardMove > upwardMove && downwardMove > 0.0) downwardMove else 0.0
        }

        var smoothedTr = (1..period).sumOf { trueRange[it] }
        var smoothedPlus = (1..period).sumOf { plusDm[it] }
        var smoothedMinus = (1..period).sumOf { minusDm[it] }
        val dxValues = mutableListOf<Double>()
        var plusDi = 0.0
        var minusDi = 0.0

        for (candleIndex in period..bars.lastIndex) {
            if (candleIndex > period) {
                smoothedTr = smoothedTr - smoothedTr / period + trueRange[candleIndex]
                smoothedPlus = smoothedPlus - smoothedPlus / period + plusDm[candleIndex]
                smoothedMinus = smoothedMinus - smoothedMinus / period + minusDm[candleIndex]
            }

            plusDi = if (smoothedTr > 0.0) 100.0 * smoothedPlus / smoothedTr else 0.0
            minusDi = if (smoothedTr > 0.0) 100.0 * smoothedMinus / smoothedTr else 0.0
            val diSum = plusDi + minusDi
            dxValues.add(if (diSum > 0.0) 100.0 * abs(plusDi - minusDi) / diSum else 0.0)
        }

        if (dxValues.size < period) return null
        var adxValue = dxValues.take(period).average()
        for (index in period until dxValues.size) {
            adxValue = (adxValue * (period - 1) + dxValues[index]) / period
        }

        return AdxMetrics(adxValue, plusDi, minusDi, smoothedTr / period)
    }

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
        var averageGain = 0.0
        var averageLoss = 0.0
        for (index in 1..period) {
            val change = values[index] - values[index - 1]
            if (change >= 0.0) averageGain += change else averageLoss -= change
        }
        averageGain /= period
        averageLoss /= period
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

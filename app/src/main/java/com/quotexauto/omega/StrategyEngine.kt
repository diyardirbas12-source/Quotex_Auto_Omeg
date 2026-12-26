package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max

data class StrategyResult(
    val signal: String,
    val strategyName: String,
    val reason: String,
    val strengthScore: Int
)

/** Adaptive M1 trend/continuation model. Score means technical confluence, not win probability. */
object StrategyEngine {
    const val SIMPLE_MOMENTUM = "Adaptive EMA 9/21 · 3-of-4 · ADX/DI · Structure M1"

    private const val MIN_CANDLES = 30
    private const val RSI_PERIOD = 14
    private const val ADX_PERIOD = 14
    private const val MIN_ADX = 17.0
    private const val MIN_EMA_GAP_ATR = 0.12
    private const val MIN_EMA_SLOPE_ATR = 0.10
    private const val MIN_DI_SPREAD = 3.0
    private const val MIN_EFFICIENCY = 0.18
    private const val MIN_EMA_PERSISTENCE = 2
    private const val REQUIRED_SECONDARY_CONFIRMATIONS = 2
    private const val MIN_ENTRY_SCORE = 78
    private const val MAX_EXTENSION_ATR = 2.4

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
            ?: return wait("تحتاج قراءة الاتجاه إلى 28 شمعة OHLC صالحة على الأقل لحساب ADX.", 0)
        val ema9 = ema(closes, 9)
        val ema21 = ema(closes, 21)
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

        val upVotes = listOf(emaUp, priceUp, rsiUpVote, candleUp).count { it }
        val downVotes = listOf(emaDown, priceDown, rsiDownVote, candleDown).count { it }
        val upCore = emaUp && upVotes >= 3 && upVotes > downVotes
        val downCore = emaDown && downVotes >= 3 && downVotes > upVotes

        val atr = adx.averageTrueRange.coerceAtLeast(0.0001)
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
        } else 0.0

        val momentum = closes[last] - closes[(last - 3).coerceAtLeast(0)]
        val structureUp = hasRisingStructure(candles)
        val structureDown = hasFallingStructure(candles)

        val isUpCandidate = when {
            upCore -> true
            downCore -> false
            else -> null
        }

        if (isUpCandidate == null) {
            val maxVotes = max(upVotes, downVotes)
            val directionHint = when {
                emaUp -> "ميل صاعد"
                emaDown -> "ميل هابط"
                else -> "اتجاه EMA غير محسوم"
            }
            val progressiveScore = (38 + maxVotes * 7 +
                (adx.adx / 5.0).toInt().coerceIn(0, 8)).coerceIn(0, 72)
            return wait(
                "$directionHint؛ توافق الأصوات $maxVotes/4، والمطلوب 3/4 مع اتجاه EMA مؤكد.",
                progressiveScore
            )
        }

        val direction = if (isUpCandidate) "UP" else "DOWN"
        val chosenVotes = if (isUpCandidate) upVotes else downVotes
        val slopeAligned = if (isUpCandidate) slopeAlignedUp else slopeAlignedDown
        val persistence = if (isUpCandidate) emaPersistenceUp else emaPersistenceDown
        val diSpread = abs(adx.plusDi - adx.minusDi)
        val diAligned = if (isUpCandidate) adx.plusDi > adx.minusDi else adx.minusDi > adx.plusDi
        val rsiInEntryBand = if (isUpCandidate) currentRsi in 50.0..78.0 else currentRsi in 22.0..50.0
        val macdAligned = if (isUpCandidate) histogram[last] > 0.0 else histogram[last] < 0.0
        val efficiencyConfirmed = efficiencyRatio >= MIN_EFFICIENCY
        val secondaryConfirmations = listOf(rsiInEntryBand, macdAligned, efficiencyConfirmed).count { it }

        val momentumAligned = if (isUpCandidate) momentum > 0.0 else momentum < 0.0
        val structureConfirmed = if (isUpCandidate) structureUp else structureDown
        val candleRange = (current.high - current.low).coerceAtLeast(0.0001)
        val bodyRatio = abs(current.close - current.open) / candleRange
        val closeLocation = if (isUpCandidate) {
            (current.close - current.low) / candleRange
        } else {
            (current.high - current.close) / candleRange
        }
        val candleQuality = bodyRatio >= 0.35 && closeLocation >= 0.62
        val ema50Aligned = ema50?.let {
            if (isUpCandidate) ema21[last] > it[last] else ema21[last] < it[last]
        } ?: false
        val extensionRatio = abs(current.close - ema9[last]) / atr

        val score = confluenceScore(
            votes = chosenVotes,
            adxValue = adx.adx,
            diSpread = diSpread,
            slopeRatio = emaSlopeRatio,
            gapRatio = emaGapRatio,
            persistence = persistence,
            secondaryConfirmations = secondaryConfirmations,
            structureConfirmed = structureConfirmed,
            candleQuality = candleQuality,
            momentumAligned = momentumAligned,
            ema50Aligned = ema50Aligned
        )

        // Volatility-normalized gates are less rigid than 2.2.0, but remain jointly required.
        val rejectedBy = mutableListOf<String>()
        if (!slopeAligned || emaSlopeRatio < MIN_EMA_SLOPE_ATR) rejectedBy.add("ميل EMA21 ضعيف أو معاكس")
        if (emaGapRatio < MIN_EMA_GAP_ATR) rejectedBy.add("تقارب EMA9/EMA21 لا يؤكد اتجاهًا واضحًا")
        if (persistence < MIN_EMA_PERSISTENCE) rejectedBy.add("تقاطع EMA غير مستقر في آخر 3 شموع")
        if (adx.adx < MIN_ADX) rejectedBy.add("ADX=${adx.adx.toInt()}؛ الاتجاه أضعف من الحد التكيفي 17")
        if (!diAligned || diSpread < MIN_DI_SPREAD) rejectedBy.add("فارق +DI/-DI لا يدعم الاتجاه بما يكفي")

        val strongImpulse = adx.adx >= 26.0 && efficiencyRatio >= 0.42 && diSpread >= 8.0
        if (!structureConfirmed && !strongImpulse) rejectedBy.add("بنية القمم والقيعان لا تؤكد استمرار الاتجاه")
        if (!momentumAligned && !structureConfirmed) rejectedBy.add("الزخم اللحظي وبنية السعر لا يتفقان")
        val rsiExtreme = if (isUpCandidate) currentRsi >= 80.0 else currentRsi <= 20.0
        if (rsiExtreme) rejectedBy.add("RSI متطرف؛ احتمال دخول متأخر بعد استنفاد الزخم")
        if (extensionRatio > MAX_EXTENSION_ATR) rejectedBy.add("السعر ممتد عن EMA9؛ دخول متأخر عالي المخاطر")

        if (rejectedBy.isNotEmpty()) {
            return wait(
                "$direction مرشح مبدئي بتوافق فني $score/100، لكن لا دخول: ${rejectedBy.joinToString("؛ ")}.",
                (score - rejectedBy.size * 6).coerceIn(48, 79)
            )
        }

        if (secondaryConfirmations < REQUIRED_SECONDARY_CONFIRMATIONS) {
            val failedChecks = buildList {
                if (!rsiInEntryBand) add("RSI خارج النطاق الاتجاهي")
                if (!macdAligned) add("MACD Histogram لا يؤكد الاتجاه")
                if (!efficiencyConfirmed) add("الحركة متعرجة")
            }
            return wait(
                "$direction مرشح بتوافق فني $score/100، لكن التأكيدات المستقلة $secondaryConfirmations/3 فقط؛ المطلوب 2/3. ${failedChecks.joinToString("؛ ")}.",
                (score - (REQUIRED_SECONDARY_CONFIRMATIONS - secondaryConfirmations) * 7).coerceIn(48, 79)
            )
        }

        if (score < MIN_ENTRY_SCORE) {
            return wait(
                "$direction مرشح، لكن التوافق الإجمالي $score/100 أقل من حد الدخول $MIN_ENTRY_SCORE؛ لا أرفع التصنيف لمجرد زيادة الإشارات.",
                score.coerceAtMost(79)
            )
        }

        val structureLabel = if (structureConfirmed) "مؤكدة" else "اندفاع قوي"
        val reason =
            "$direction: EMA + توافق $chosenVotes/4؛ ADX=${adx.adx.toInt()}، فرق DI=${diSpread.toInt()}، RSI=${currentRsi.toInt()}، التأكيدات $secondaryConfirmations/3، بنية السعر=$structureLabel. توافق فني $score/100 وليس نسبة نجاح."
        return StrategyResult(direction, SIMPLE_MOMENTUM, reason, score)
    }

    private fun confluenceScore(
        votes: Int,
        adxValue: Double,
        diSpread: Double,
        slopeRatio: Double,
        gapRatio: Double,
        persistence: Int,
        secondaryConfirmations: Int,
        structureConfirmed: Boolean,
        candleQuality: Boolean,
        momentumAligned: Boolean,
        ema50Aligned: Boolean
    ): Int {
        var score = 50
        score += if (votes == 4) 10 else 7
        score += ((adxValue - 16.0) / 2.5).toInt().coerceIn(0, 8)
        score += (diSpread / 4.0).toInt().coerceIn(0, 6)
        score += (slopeRatio / 0.20).toInt().coerceIn(0, 6)
        score += (gapRatio / 0.20).toInt().coerceIn(0, 5)
        score += if (persistence >= 3) 6 else 4
        score += secondaryConfirmations * 3
        if (structureConfirmed) score += 5
        if (candleQuality) score += 4
        if (momentumAligned) score += 4
        if (ema50Aligned) score += 3
        return score.coerceIn(0, 98)
    }

    private fun hasRisingStructure(bars: List<VisualCandle>): Boolean {
        if (bars.size < 8) return false
        val prior = bars.subList(bars.size - 8, bars.size - 4)
        val recent = bars.takeLast(4)
        return recent.map { it.high }.average() > prior.map { it.high }.average() &&
            recent.map { it.low }.average() > prior.map { it.low }.average()
    }

    private fun hasFallingStructure(bars: List<VisualCandle>): Boolean {
        if (bars.size < 8) return false
        val prior = bars.subList(bars.size - 8, bars.size - 4)
        val recent = bars.takeLast(4)
        return recent.map { it.high }.average() < prior.map { it.high }.average() &&
            recent.map { it.low }.average() < prior.map { it.low }.average()
    }

    private fun wait(reason: String, strength: Int) =
        StrategyResult("WAIT", SIMPLE_MOMENTUM, reason, strength.coerceIn(0, 79))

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

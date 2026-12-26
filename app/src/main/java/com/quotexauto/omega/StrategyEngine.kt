package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

data class StrategyResult(
    val signal: String,
    val strategyName: String,
    val reason: String,
    val strengthScore: Int
)

/**
 * Adaptive M1 direction engine.
 *
 * With valid candle data it always returns the strongest directional candidate.
 * Data-integrity and warm-up failures still return WAIT; fabricating a direction
 * when the chart cannot be read would be unsafe. Strength is confluence, not win rate.
 */
object StrategyEngine {
    const val SIMPLE_MOMENTUM = "M1 Adaptive Trend + Momentum · EMA 9/21 + DMI + RSI + MACD"
    const val MIN_CANDLES = 20
    const val ENTRY_SCORE_FLOOR = 35

    private const val RSI_PERIOD = 14
    private const val ADX_PERIOD = 10
    private const val MAX_EXTENSION_ATR = 2.8

    private data class AdxMetrics(
        val adx: Double,
        val plusDi: Double,
        val minusDi: Double,
        val averageTrueRange: Double
    )

    fun evaluate(closes: List<Double>, candles: List<VisualCandle>): StrategyResult {
        if (closes.size < MIN_CANDLES) {
            return wait(
                "يلزم $MIN_CANDLES شمعة مرئية صالحة على الأقل؛ المتوفر ${closes.size}.",
                0
            )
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

        val dmi = calculateAdx(candles, ADX_PERIOD)
            ?: return wait("بيانات OHLC غير كافية لحساب ATR وDMI بصورة مستقرة.", 0)

        val ema9 = ema(closes, 9)
        val ema21 = ema(closes, 21)
        val ema50 = if (closes.size >= 50) ema(closes, 50) else null
        val rsi = rsiSeries(closes, RSI_PERIOD)
        val histogram = macdHistogram(closes)

        val last = closes.lastIndex
        val current = candles[last]
        val atr = dmi.averageTrueRange.coerceAtLeast(0.0001)
        val emaSpread = ema9[last] - ema21[last]
        val slope = ema21[last] - ema21[(last - 4).coerceAtLeast(0)]
        val rsiNow = rsi[last]
        val rsiPrior = rsi[(last - 3).coerceAtLeast(0)]
        val momentum = closes[last] - closes[(last - 3).coerceAtLeast(0)]
        val histogramNow = histogram[last]
        val histogramPrior = histogram[(last - 1).coerceAtLeast(0)]
        val diDifference = dmi.plusDi - dmi.minusDi

        val candleRange = (current.high - current.low).coerceAtLeast(0.0001)
        val body = current.close - current.open
        val bodyRatio = abs(body) / candleRange
        val closeLocationUp = (current.close - current.low) / candleRange
        val closeLocationDown = (current.high - current.close) / candleRange

        val upVotes = mutableListOf<Int>()
        val downVotes = mutableListOf<Int>()
        fun vote(value: Double, weight: Int) {
            when {
                value > 0.0 -> upVotes.add(weight)
                value < 0.0 -> downVotes.add(weight)
            }
        }
        fun total(values: List<Int>) = values.sum()

        // Each component contributes evidence; no single indicator is a hard gate.
        vote(emaSpread, 14)
        vote(slope, 9)
        vote(diDifference, 8)
        vote(histogramNow, 7)
        vote(momentum, 7)
        vote(rsiNow - 50.0, 5)
        vote(rsiNow - rsiPrior, 2)
        vote(body, if (bodyRatio >= 0.20) 5 else 2)

        val persistenceUp = (max(0, last - 2)..last).count { ema9[it] > ema21[it] }
        val persistenceDown = (max(0, last - 2)..last).count { ema9[it] < ema21[it] }
        if (persistenceUp >= 2) upVotes.add(4)
        if (persistenceDown >= 2) downVotes.add(4)

        val priceOnTrendSideUp = current.close > ema21[last]
        val priceOnTrendSideDown = current.close < ema21[last]
        if (priceOnTrendSideUp) upVotes.add(5)
        if (priceOnTrendSideDown) downVotes.add(5)

        val structureUp = hasRisingStructure(candles)
        val structureDown = hasFallingStructure(candles)
        if (structureUp) upVotes.add(4)
        if (structureDown) downVotes.add(4)

        val ema50AlignedUp = ema50?.let { ema21[last] > it[last] } ?: false
        val ema50AlignedDown = ema50?.let { ema21[last] < it[last] } ?: false
        if (ema50AlignedUp) upVotes.add(3)
        if (ema50AlignedDown) downVotes.add(3)

        // If the market is nearly flat, choose the latest measurable directional
        // evidence as a deterministic tie-breaker instead of inventing a WAIT.
        val up = total(upVotes)
        val down = total(downVotes)
        val direction = when {
            up > down -> "UP"
            down > up -> "DOWN"
            momentum > 0.0 -> "UP"
            momentum < 0.0 -> "DOWN"
            slope > 0.0 -> "UP"
            slope < 0.0 -> "DOWN"
            body > 0.0 -> "UP"
            body < 0.0 -> "DOWN"
            emaSpread >= 0.0 -> "UP"
            else -> "DOWN"
        }
        val isUp = direction == "UP"
        val dominantVotes = max(up, down)
        val totalVotes = (up + down).coerceAtLeast(1)
        val totalPossibleWeight = 76.0
        val directionalAdvantage = abs(up - down).toDouble() / totalVotes
        val evidenceCoverage = dominantVotes / totalPossibleWeight
        var score = (43.0 + directionalAdvantage * 29.0 + evidenceCoverage * 28.0)
            .roundToInt().coerceIn(35, 96)

        val atrSafe = atr
        val gapRatio = abs(emaSpread) / atrSafe
        val slopeRatio = abs(slope) / atrSafe
        val slopeAligned = if (isUp) slope > 0.0 else slope < 0.0
        val diAligned = if (isUp) dmi.plusDi > dmi.minusDi else dmi.minusDi > dmi.plusDi
        val rsiAligned = if (isUp) rsiNow >= 50.0 else rsiNow <= 50.0
        val macdAligned = if (isUp) histogramNow >= 0.0 else histogramNow <= 0.0
        val macdImproving = if (isUp) histogramNow >= histogramPrior else histogramNow <= histogramPrior
        val momentumAligned = if (isUp) momentum > 0.0 else momentum < 0.0
        val priceOnTrendSide = if (isUp) priceOnTrendSideUp else priceOnTrendSideDown
        val candleQuality = bodyRatio >= 0.25 && (
            if (isUp) closeLocationUp >= 0.55 else closeLocationDown >= 0.55
        )

        val efficiencyStart = (last - 8).coerceAtLeast(0)
        val pathLength = (efficiencyStart + 1..last)
            .sumOf { abs(closes[it] - closes[it - 1]) }
        val efficiency = if (pathLength > 0.0) {
            abs(closes[last] - closes[efficiencyStart]) / pathLength
        } else 0.0

        val extensionRatio = abs(current.close - ema9[last]) / atrSafe
        val trendEvidence = listOf(
            slopeAligned,
            if (isUp) persistenceUp >= 2 else persistenceDown >= 2,
            diAligned,
            dmi.adx >= 13.0
        ).count { it }
        val momentumEvidence = listOf(
            macdAligned,
            rsiAligned,
            momentumAligned,
            candleQuality
        ).count { it }

        val compression = dmi.adx < 14.0 && efficiency < 0.17 && gapRatio < 0.12
        val hardConflict = !diAligned && abs(diDifference) >= 12.0 &&
            !macdAligned && !momentumAligned
        val rsiExtreme = if (isUp) rsiNow >= 84.0 else rsiNow <= 16.0

        // Risk factors lower the strength score, but do not erase a valid directional
        // candidate. The UI can therefore show more directional readings without
        // disguising weak/choppy conditions as strong signals.
        if (!priceOnTrendSide) score -= 7
        if (trendEvidence < 2) score -= 5
        if (momentumEvidence < 2) score -= 5
        if (compression) score -= 13
        if (hardConflict) score -= 12
        if (rsiExtreme) score -= 9
        if (extensionRatio > MAX_EXTENSION_ATR) score -= 8
        if (extensionRatio > 4.0) score -= 5
        if (!slopeAligned) score -= 3
        if (!diAligned) score -= 2
        score = score.coerceIn(35, 96)

        val strengthLabel = when {
            score >= 86 -> "قوي جدًا"
            score >= 76 -> "قوي"
            score >= 63 -> "متوسط"
            score >= 50 -> "ضعيف"
            else -> "ضعيف جدًا"
        }
        val cautions = mutableListOf<String>()
        if (compression) cautions.add("السوق مضغوط/عرضي")
        if (hardConflict) cautions.add("تعارض بين DMI والزخم")
        if (rsiExtreme) cautions.add("RSI متطرف")
        if (extensionRatio > MAX_EXTENSION_ATR) cautions.add("السعر ممتد عن EMA9")
        if (!priceOnTrendSide) cautions.add("السعر على الجانب المقابل لـ EMA21")
        if (momentumEvidence < 2) cautions.add("تأكيد الزخم محدود")
        if (trendEvidence < 2) cautions.add("تأكيد الاتجاه محدود")
        if (!structureUp && isUp || !structureDown && !isUp) cautions.add("بنية القمم/القيعان غير مكتملة")

        val macdText = if (macdAligned) "مؤيد" else "معارض"
        val rsiText = if (rsiAligned) "مؤيد" else "معارض"
        val warningText = if (cautions.isEmpty()) {
            "لا يوجد تعارض فني بارز."
        } else {
            cautions.distinct().joinToString("؛ ") + "."
        }
        val reason =
            "$direction $strengthLabel — EMA9/21 وDMI وRSI وMACD والزخم جُمعت بأوزان متدرجة؛ " +
                "ADX=${dmi.adx.toInt()}، RSI=${rsiNow.toInt()} ($rsiText)، MACD $macdText، " +
                "أدلة الاتجاه $trendEvidence/4 والزخم $momentumEvidence/4؛ " +
                "توافق فني $score/100 وليس احتمال ربح. $warningText"

        return StrategyResult(direction, SIMPLE_MOMENTUM, reason, score)
    }

    private fun wait(reason: String, strength: Int) =
        StrategyResult("WAIT", SIMPLE_MOMENTUM, reason, strength.coerceIn(0, 34))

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

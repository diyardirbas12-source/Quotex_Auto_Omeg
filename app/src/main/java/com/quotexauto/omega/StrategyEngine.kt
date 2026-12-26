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
 * One M1 decision model: trend + pullback/continuation.
 *
 * EMA defines the direction. DMI/ADX, RSI, MACD, short-term momentum and
 * candle structure are confirmations inside the same model, not competing
 * strategies or independent voting systems. The score is technical confluence,
 * never an estimated win probability.
 */
object StrategyEngine {
    const val SIMPLE_MOMENTUM = "M1 Trend-Pullback Continuation · EMA 9/21 + DMI + Momentum"
    const val MIN_CANDLES = 24
    const val ENTRY_SCORE_FLOOR = 74

    private const val RSI_PERIOD = 14
    private const val ADX_PERIOD = 10
    private const val MAX_EXTENSION_ATR = 2.8
    private const val MIN_DI_SPREAD = 1.5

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
        val previous = candles[last - 1]
        val direction = when {
            ema9[last] > ema21[last] -> "UP"
            ema9[last] < ema21[last] -> "DOWN"
            else -> return wait("المتوسطان EMA9 وEMA21 متداخلان؛ لا يوجد اتجاه قابل للفصل حاليًا.", 48)
        }
        val isUp = direction == "UP"

        val atr = dmi.averageTrueRange.coerceAtLeast(0.0001)
        val gapRatio = abs(ema9[last] - ema21[last]) / atr
        val slope = ema21[last] - ema21[(last - 4).coerceAtLeast(0)]
        val slopeRatio = abs(slope) / atr
        val slopeAligned = if (isUp) slope > 0.0 else slope < 0.0
        val persistence = (max(0, last - 2)..last).count {
            if (isUp) ema9[it] > ema21[it] else ema9[it] < ema21[it]
        }

        val diSpread = abs(dmi.plusDi - dmi.minusDi)
        val diAligned = if (isUp) {
            dmi.plusDi > dmi.minusDi && diSpread >= MIN_DI_SPREAD
        } else {
            dmi.minusDi > dmi.plusDi && diSpread >= MIN_DI_SPREAD
        }

        val rsiNow = rsi[last]
        val rsiPrior = rsi[(last - 3).coerceAtLeast(0)]
        val rsiAligned = if (isUp) {
            rsiNow >= 49.0 && rsiNow >= rsiPrior - 2.5
        } else {
            rsiNow <= 51.0 && rsiNow <= rsiPrior + 2.5
        }

        val macdAligned = if (isUp) histogram[last] > 0.0 else histogram[last] < 0.0
        val macdImproving = if (isUp) {
            histogram[last] >= histogram[last - 1]
        } else {
            histogram[last] <= histogram[last - 1]
        }
        val momentum = closes[last] - closes[(last - 3).coerceAtLeast(0)]
        val momentumAligned = if (isUp) momentum > 0.0 else momentum < 0.0

        val candleRange = (current.high - current.low).coerceAtLeast(0.0001)
        val bodyRatio = abs(current.close - current.open) / candleRange
        val closeLocation = if (isUp) {
            (current.close - current.low) / candleRange
        } else {
            (current.high - current.close) / candleRange
        }
        val candleQuality = bodyRatio >= 0.25 && closeLocation >= 0.55
        val priceOnTrendSide = if (isUp) {
            current.close > ema21[last]
        } else {
            current.close < ema21[last]
        }

        val efficiencyStart = (last - 8).coerceAtLeast(0)
        val pathLength = (efficiencyStart + 1..last)
            .sumOf { abs(closes[it] - closes[it - 1]) }
        val efficiency = if (pathLength > 0.0) {
            abs(closes[last] - closes[efficiencyStart]) / pathLength
        } else {
            0.0
        }

        val structureConfirmed = if (isUp) {
            hasRisingStructure(candles)
        } else {
            hasFallingStructure(candles)
        }
        val extensionRatio = abs(current.close - ema9[last]) / atr
        val ema50Aligned = ema50?.let {
            if (isUp) ema21[last] > it[last] else ema21[last] < it[last]
        } ?: false

        // Two independent groups must agree: trend quality and entry momentum.
        // ADX is a graded strength input, not a rigid 17+ gate.
        val trendEvidence = listOf(
            slopeAligned,
            persistence >= 2,
            diAligned,
            dmi.adx >= 13.0
        ).count { it }
        val momentumEvidence = listOf(
            macdAligned,
            rsiAligned,
            momentumAligned,
            candleQuality
        ).count { it }

        if (!priceOnTrendSide) {
            return wait(
                "$direction مرشح، لكن الإغلاق عاد عبر EMA21؛ قد تكون الحركة تصحيحًا لا استمرارًا.",
                58
            )
        }

        if (trendEvidence < 2) {
            return wait(
                "ميل $direction ظاهر، لكن تأكيد الاتجاه غير كافٍ: أدلة الاتجاه $trendEvidence/4.",
                (52 + trendEvidence * 6).coerceAtMost(73)
            )
        }

        if (momentumEvidence < 2) {
            return wait(
                "$direction مرشح، لكن الزخم لا يتفق بما يكفي: تأكيدات RSI/MACD/الحركة/الشمعة $momentumEvidence/4.",
                (54 + momentumEvidence * 7).coerceAtMost(73)
            )
        }

        // Block only a genuinely compressed, low-efficiency range; a modest ADX
        // by itself no longer suppresses every trend continuation.
        if (dmi.adx < 14.0 && efficiency < 0.17 && gapRatio < 0.12) {
            return wait(
                "السوق عرضي ومضغوط: ADX ${dmi.adx.toInt()}، كفاءة الحركة ${(efficiency * 100).toInt()}%؛ انتظر خروجًا واضحًا من النطاق.",
                60
            )
        }

        val hardConflict = !diAligned && diSpread >= 12.0 &&
            !macdAligned && !momentumAligned
        if (hardConflict) {
            return wait("تعارض قوي بين ضغط المشترين/البائعين والزخم؛ لا تُصدر إشارة اتجاهية.", 56)
        }

        val rsiExtreme = if (isUp) rsiNow >= 84.0 else rsiNow <= 16.0
        if (rsiExtreme) {
            return wait("RSI متطرف (${rsiNow.toInt()})؛ الإشارة ستطارد حركة مستنفدة بدل دخول محسوب.", 61)
        }

        if (extensionRatio > MAX_EXTENSION_ATR) {
            return wait(
                "السعر ابتعد عن EMA9 بمقدار ${String.format(java.util.Locale.US, "%.1f", extensionRatio)} ATR؛ الدخول متأخر ومخاطره أعلى.",
                62
            )
        }

        val score = confluenceScore(
            gapRatio = gapRatio,
            slopeAligned = slopeAligned,
            slopeRatio = slopeRatio,
            persistence = persistence,
            adx = dmi.adx,
            diAligned = diAligned,
            diSpread = diSpread,
            macdAligned = macdAligned,
            macdImproving = macdImproving,
            rsiAligned = rsiAligned,
            rsiValue = rsiNow,
            momentumAligned = momentumAligned,
            priceOnTrendSide = priceOnTrendSide,
            candleQuality = candleQuality,
            structureConfirmed = structureConfirmed,
            efficiency = efficiency,
            extensionRatio = extensionRatio,
            ema50Aligned = ema50Aligned
        )

        if (score < ENTRY_SCORE_FLOOR) {
            return wait(
                "$direction مرشح، لكن التوافق الفني $score/100 دون حد الإشارة $ENTRY_SCORE_FLOOR؛ لا أرفع الدرجة اصطناعيًا.",
                score
            )
        }

        val strengthLabel = when {
            score >= 90 -> "قوي جدًا"
            score >= 82 -> "قوي"
            else -> "مقبول"
        }
        val reason =
            "$direction $strengthLabel — EMA9/21 متوافق؛ ADX=${dmi.adx.toInt()}، فرق DI=${diSpread.toInt()}، " +
                "RSI=${rsiNow.toInt()}، MACD ${if (macdAligned) "مؤيد" else "محايد"}، " +
                "أدلة الاتجاه $trendEvidence/4 والزخم $momentumEvidence/4، " +
                "بنية السعر=${if (structureConfirmed) "مؤيدة" else "غير مكتملة"}؛ توافق فني $score/100 وليس نسبة نجاح."
        return StrategyResult(direction, SIMPLE_MOMENTUM, reason, score)
    }

    private fun confluenceScore(
        gapRatio: Double,
        slopeAligned: Boolean,
        slopeRatio: Double,
        persistence: Int,
        adx: Double,
        diAligned: Boolean,
        diSpread: Double,
        macdAligned: Boolean,
        macdImproving: Boolean,
        rsiAligned: Boolean,
        rsiValue: Double,
        momentumAligned: Boolean,
        priceOnTrendSide: Boolean,
        candleQuality: Boolean,
        structureConfirmed: Boolean,
        efficiency: Double,
        extensionRatio: Double,
        ema50Aligned: Boolean
    ): Int {
        var score = 10 // A directional EMA9/21 regime exists.
        score += when {
            gapRatio >= 0.18 -> 8
            gapRatio >= 0.08 -> 5
            else -> 2
        }
        if (slopeAligned) score += 8
        score += when {
            slopeRatio >= 0.15 -> 4
            slopeRatio >= 0.04 -> 2
            else -> 0
        }
        score += when {
            persistence >= 3 -> 7
            persistence >= 2 -> 5
            else -> 0
        }
        score += when {
            adx >= 25.0 -> 8
            adx >= 18.0 -> 6
            adx >= 13.0 -> 4
            else -> 1
        }
        if (diAligned) score += 8
        score += (diSpread / 3.0).toInt().coerceIn(0, 4)
        if (macdAligned) score += 8
        if (macdImproving) score += 2
        score += when {
            rsiAligned && rsiValue in 50.0..72.0 -> 8
            rsiAligned && rsiValue in 28.0..50.0 -> 8
            rsiAligned -> 6
            else -> 0
        }
        if (momentumAligned) score += 6
        if (priceOnTrendSide) score += 8
        if (candleQuality) score += 5
        if (structureConfirmed) score += 4
        score += when {
            efficiency >= 0.25 -> 4
            efficiency >= 0.15 -> 2
            else -> 0
        }
        score += when {
            extensionRatio <= 1.0 -> 6
            extensionRatio <= 1.8 -> 4
            extensionRatio <= MAX_EXTENSION_ATR -> 2
            else -> 0
        }
        if (ema50Aligned) score += 3
        return score.coerceIn(0, 100)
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
        StrategyResult("WAIT", SIMPLE_MOMENTUM, reason, strength.coerceIn(0, ENTRY_SCORE_FLOOR - 1))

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

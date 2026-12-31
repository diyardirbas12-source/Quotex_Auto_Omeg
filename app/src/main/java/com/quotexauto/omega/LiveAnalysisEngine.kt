package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class MarketRegime(val label: String) {
    TREND("اتجاه"),
    RANGE("عرضي"),
    SQUEEZE("انضغاط"),
    UNKNOWN("غير محدد")
}

data class StrategyResult(
    val strategyName: String,
    val direction: String? = null,
    val strengthScore: Int = 0,
    val reason: String = "Conditions not met"
)

data class EngineReport(
    val signal: String = "WAIT",
    val strategyName: String = "—",
    val strengthScore: Int = 0,
    val regime: MarketRegime = MarketRegime.UNKNOWN,
    val reason: String = "لا توجد قراءة كافية.",
    val candleCount: Int = 0,
    val visualQuality: Double = 0.0,
    val strategiesScanned: Int = 10,
    val evaluations: List<StrategyResult> = emptyList()
)

/**
 * Ten separate rule-based strategies. AUTO ADAPTIVE chooses the candidate
 * that fits the detected market regime; scores are setup-quality points,
 * not win probabilities and not measured profitability.
 */
object LiveAnalysisEngine {
    const val MINIMUM_SCORE = 62
    private const val MINIMUM_CANDLES = 25

    fun evaluate(input: List<VisualCandle>, frameQuality: Double): EngineReport {
        val validation = CandleGeometryValidator.validate(input)
        val clean = validation.candles
        val quality = min(frameQuality.coerceIn(0.0, 1.0), validation.geometryQuality)

        if (clean.size < MINIMUM_CANDLES) {
            return EngineReport(
                reason = "WAIT: تحتاج قراءة ما لا يقل عن ${MINIMUM_CANDLES} شمعة واضحة؛ المكتشف الآن ${clean.size}.",
                candleCount = clean.size,
                visualQuality = quality
            )
        }

        // The right-most candle is treated as forming and excluded from indicator
        // calculations. This prevents a partially drawn candle from driving a setup.
        val bars = clean.dropLast(1)
        if (bars.size < MINIMUM_CANDLES - 1) {
            return EngineReport(
                reason = "WAIT: عدد الشموع المغلقة غير كافٍ.",
                candleCount = bars.size,
                visualQuality = quality
            )
        }

        val closes = bars.map { it.close }
        val highs = bars.map { it.high }
        val lows = bars.map { it.low }
        val last = bars.last()
        val previous = bars[bars.lastIndex - 1]
        val atrValues = atrSeries(bars, 14)
        val atr = atrValues.lastOrNull()?.takeIf { it > 0.0001 } ?: 0.1
        val ema9 = ema(closes, 9)
        val ema21 = ema(closes, 21)
        val ema50 = ema(closes, 50)
        val rsiValues = rsiSeries(closes, 14)
        val rsi = rsiValues.lastOrNull() ?: 50.0
        val previousRsi = rsiValues.getOrNull(rsiValues.lastIndex - 1) ?: rsi
        val bands = bollinger(closes, 20, 2.0)
        val priorBands = bollinger(closes.dropLast(1), 20, 2.0)
        val widths = (20..closes.size).mapNotNull { end ->
            val series = closes.take(end)
            bollinger(series, 20, 2.0)?.let { it.upper - it.lower }
        }
        val averageWidth = widths.takeLast(10).average().takeIf { it > 0.0 } ?: (bands?.upper?.minus(bands.lower) ?: 0.0)
        val priorSqueeze = priorBands != null && averageWidth > 0.0 &&
            (priorBands.upper - priorBands.lower) < averageWidth * 0.78
        val lastWidth = bands?.let { it.upper - it.lower } ?: 0.0
        val path = closes.takeLast(13).zipWithNext().sumOf { abs(it.second - it.first) }
        val netMove = if (closes.size >= 13) abs(closes.last() - closes[closes.size - 13]) else 0.0
        val efficiency = if (path <= 0.00001) 0.0 else netMove / path
        val slope = if (ema21.size >= 6) (ema21.last() - ema21[ema21.lastIndex - 5]) / atr else 0.0
        val regime = when {
            priorSqueeze -> MarketRegime.SQUEEZE
            efficiency >= 0.34 && abs(slope) >= 0.16 -> MarketRegime.TREND
            else -> MarketRegime.RANGE
        }

        val evaluations = mutableListOf<StrategyResult>()

        // 1. EMA Pullback — trend continuation after a controlled retracement.
        val bullishEma = ema9.last() > ema21.last() && ema21.last() > ema50.last()
        val bearishEma = ema9.last() < ema21.last() && ema21.last() < ema50.last()
        val emaNearLong = last.low <= ema9.last() + atr * 0.35 && last.close > ema9.last() && last.bullish
        val emaNearShort = last.high >= ema9.last() - atr * 0.35 && last.close < ema9.last() && !last.bullish
        evaluations += when {
            bullishEma && emaNearLong -> result("EMA Pullback", "CALL",
                62 + bonus(ema9.last() - ema21.last() > atr * 0.18, 7) +
                    bonus(rsi in 46.0..68.0, 5) + bonus(last.close > previous.high, 4),
                "ترتيب EMA صاعد مع ارتداد وإغلاق فوق EMA9.")
            bearishEma && emaNearShort -> result("EMA Pullback", "PUT",
                62 + bonus(ema21.last() - ema9.last() > atr * 0.18, 7) +
                    bonus(rsi in 32.0..54.0, 5) + bonus(last.close < previous.low, 4),
                "ترتيب EMA هابط مع ارتداد وإغلاق تحت EMA9.")
            else -> result("EMA Pullback", null, 0, "لا يوجد تراجع مؤكد مع ترتيب EMA.")
        }

        // 2. Supertrend — ATR trailing-band direction.
        val supertrend = supertrendDirection(bars, 10, 2.4)
        evaluations += when {
            supertrend == "CALL" && last.close > ema21.last() && last.bullish ->
                result("Supertrend", "CALL", 64 + bonus(efficiency > 0.42, 8) + bonus(rsi in 48.0..70.0, 5),
                    "اتجاه Supertrend صاعد والسعر أعلى EMA21.")
            supertrend == "PUT" && last.close < ema21.last() && !last.bullish ->
                result("Supertrend", "PUT", 64 + bonus(efficiency > 0.42, 8) + bonus(rsi in 30.0..52.0, 5),
                    "اتجاه Supertrend هابط والسعر أسفل EMA21.")
            else -> result("Supertrend", null, 0, "لا يوجد تأكيد اتجاه من Supertrend.")
        }

        // 3. Alligator — separated Lips / Teeth / Jaw alignment.
        val lips = smma(closes, 5).last()
        val teeth = smma(closes, 8).last()
        val jaw = smma(closes, 13).last()
        val alligatorDistance = abs(lips - jaw)
        evaluations += when {
            lips > teeth && teeth > jaw && last.close > lips && last.bullish ->
                result("Alligator", "CALL", 63 + bonus(alligatorDistance > atr * 0.32, 9) +
                    bonus(last.close > previous.close, 5), "خطوط التمساح مرتبة صعودياً ومتباعدة.")
            lips < teeth && teeth < jaw && last.close < lips && !last.bullish ->
                result("Alligator", "PUT", 63 + bonus(alligatorDistance > atr * 0.32, 9) +
                    bonus(last.close < previous.close, 5), "خطوط التمساح مرتبة هبوطياً ومتباعدة.")
            else -> result("Alligator", null, 0, "فم التمساح غير مفتوح باتجاه واضح.")
        }

        // 4. MACD Histogram — momentum expansion around the zero line.
        val macdLine = subtract(ema(closes, 12), ema(closes, 26))
        val signalLine = ema(macdLine, 9)
        val histogram = subtract(macdLine, signalLine)
        val histNow = histogram.last()
        val histPrevious = histogram.getOrNull(histogram.lastIndex - 1) ?: histNow
        evaluations += when {
            histNow > 0 && histNow > histPrevious && last.close > ema21.last() && last.bullish ->
                result("MACD Histogram", "CALL", 62 + bonus(histNow > abs(histPrevious) * 1.2, 8) +
                    bonus(ema9.last() > ema21.last(), 6), "المدرج موجب ويتوسع فوق خط الصفر.")
            histNow < 0 && histNow < histPrevious && last.close < ema21.last() && !last.bullish ->
                result("MACD Histogram", "PUT", 62 + bonus(abs(histNow) > abs(histPrevious) * 1.2, 8) +
                    bonus(ema9.last() < ema21.last(), 6), "المدرج سالب ويتوسع أسفل خط الصفر.")
            else -> result("MACD Histogram", null, 0, "زخم MACD غير مؤكد.")
        }

        // 5. Bollinger Bands Reversal — close back inside after an outer-band test.
        evaluations += when {
            bands != null && last.low <= bands.lower && last.close > bands.lower && last.bullish && rsi < 55.0 ->
                result("Bollinger Reversal", "CALL", 64 + bonus(last.close > previous.close, 7) +
                    bonus(rsi < 38.0, 6), "اختبار الحد السفلي ثم إغلاق ارتدادي داخله.")
            bands != null && last.high >= bands.upper && last.close < bands.upper && !last.bullish && rsi > 45.0 ->
                result("Bollinger Reversal", "PUT", 64 + bonus(last.close < previous.close, 7) +
                    bonus(rsi > 62.0, 6), "اختبار الحد العلوي ثم إغلاق ارتدادي داخله.")
            else -> result("Bollinger Reversal", null, 0, "لا يوجد رفض واضح لأحد حدي Bollinger.")
        }

        // 6. RSI Mean Reversion — extreme reading plus a confirmed turn.
        evaluations += when {
            rsi < 30.0 && rsi > previousRsi && last.bullish && last.close > previous.close ->
                result("RSI Mean Reversion", "CALL", 63 + bonus(rsi < 25.0, 8) +
                    bonus(last.close > last.open, 5), "RSI في تشبع بيع وبدأ بالصعود.")
            rsi > 70.0 && rsi < previousRsi && !last.bullish && last.close < previous.close ->
                result("RSI Mean Reversion", "PUT", 63 + bonus(rsi > 75.0, 8) +
                    bonus(last.close < last.open, 5), "RSI في تشبع شراء وبدأ بالهبوط.")
            else -> result("RSI Mean Reversion", null, 0, "لا يوجد انعطاف RSI من منطقة متطرفة.")
        }

        // 7. Support / Resistance Rejection — long wick at a recent swing level.
        val srWindow = bars.takeLast(21).dropLast(1)
        val support = srWindow.minOfOrNull { it.low } ?: last.low
        val resistance = srWindow.maxOfOrNull { it.high } ?: last.high
        val bodySize = max(abs(last.close - last.open), 0.03)
        val lowerWick = min(last.open, last.close) - last.low
        val upperWick = last.high - max(last.open, last.close)
        evaluations += when {
            last.low <= support + atr * 0.22 && last.close > support + atr * 0.08 &&
                lowerWick > bodySize * 1.25 && last.bullish ->
                result("S/R Rejection", "CALL", 62 + bonus(lowerWick > bodySize * 1.8, 8) +
                    bonus(last.close > previous.close, 5), "رفض دعم حديث بذيل سفلي طويل.")
            last.high >= resistance - atr * 0.22 && last.close < resistance - atr * 0.08 &&
                upperWick > bodySize * 1.25 && !last.bullish ->
                result("S/R Rejection", "PUT", 62 + bonus(upperWick > bodySize * 1.8, 8) +
                    bonus(last.close < previous.close, 5), "رفض مقاومة حديثة بذيل علوي طويل.")
            else -> result("S/R Rejection", null, 0, "لا يوجد رفض سعري واضح عند مستوى حديث.")
        }

        // 8. Bollinger Squeeze — compression followed by a directional release.
        val priorHigh = highs.dropLast(1).takeLast(20).maxOrNull() ?: last.high
        val priorLow = lows.dropLast(1).takeLast(20).minOrNull() ?: last.low
        evaluations += when {
            priorSqueeze && lastWidth > (priorBands?.upper?.minus(priorBands.lower) ?: lastWidth) * 1.12 &&
                last.close > priorHigh && last.bullish ->
                result("Bollinger Squeeze", "CALL", 65 + bonus(last.close > (bands?.upper ?: last.close), 8) +
                    bonus(efficiency > 0.30, 5), "انضغاط سابق أعقبه توسع واختراق صاعد.")
            priorSqueeze && lastWidth > (priorBands?.upper?.minus(priorBands.lower) ?: lastWidth) * 1.12 &&
                last.close < priorLow && !last.bullish ->
                result("Bollinger Squeeze", "PUT", 65 + bonus(last.close < (bands?.lower ?: last.close), 8) +
                    bonus(efficiency > 0.30, 5), "انضغاط سابق أعقبه توسع واختراق هابط.")
            else -> result("Bollinger Squeeze", null, 0, "لا يوجد خروج مؤكد من نطاق منضغط.")
        }

        // 9. Donchian Breakout — close outside the prior 20-bar channel.
        evaluations += when {
            last.close > priorHigh && last.bullish ->
                result("Donchian Breakout", "CALL", 64 + bonus(last.close - priorHigh > atr * 0.18, 8) +
                    bonus(ema9.last() > ema21.last(), 5), "إغلاق فوق أعلى نطاق Donchian السابق.")
            last.close < priorLow && !last.bullish ->
                result("Donchian Breakout", "PUT", 64 + bonus(priorLow - last.close > atr * 0.18, 8) +
                    bonus(ema9.last() < ema21.last(), 5), "إغلاق تحت أدنى نطاق Donchian السابق.")
            else -> result("Donchian Breakout", null, 0, "لم يغلق السعر خارج قناة Donchian.")
        }

        // 10. False Breakout / Liquidity Sweep — wick through a level, close back in.
        val previousHigh = bars.dropLast(1).takeLast(20).maxOfOrNull { it.high } ?: last.high
        val previousLow = bars.dropLast(1).takeLast(20).minOfOrNull { it.low } ?: last.low
        evaluations += when {
            last.high > previousHigh && last.close < previousHigh && !last.bullish &&
                upperWick > bodySize * 1.1 ->
                result("False Breakout", "PUT", 65 + bonus(last.close < previous.close, 7) +
                    bonus(upperWick > bodySize * 1.8, 6), "سحب سيولة فوق قمة سابقة ثم إغلاق أسفلها.")
            last.low < previousLow && last.close > previousLow && last.bullish &&
                lowerWick > bodySize * 1.1 ->
                result("False Breakout", "CALL", 65 + bonus(last.close > previous.close, 7) +
                    bonus(lowerWick > bodySize * 1.8, 6), "سحب سيولة أسفل قاع سابق ثم إغلاق أعلاه.")
            else -> result("False Breakout", null, 0, "لا يوجد اختراق كاذب مؤكد.")
        }

        if (quality < 0.50) {
            return EngineReport(
                regime = regime,
                reason = "WAIT: جودة قراءة الشموع منخفضة (${(quality * 100).toInt()}/100). اضبط منطقة الشارت.",
                candleCount = bars.size,
                visualQuality = quality,
                evaluations = evaluations
            )
        }

        val allowed = when (regime) {
            MarketRegime.TREND -> setOf("EMA Pullback", "Supertrend", "Alligator", "MACD Histogram", "Donchian Breakout")
            MarketRegime.RANGE -> setOf("Bollinger Reversal", "RSI Mean Reversion", "S/R Rejection", "False Breakout")
            MarketRegime.SQUEEZE -> setOf("Bollinger Squeeze", "Donchian Breakout")
            MarketRegime.UNKNOWN -> emptySet()
        }
        val selected = evaluations
            .filter { it.strategyName in allowed && it.direction != null }
            .maxByOrNull { it.strengthScore }

        if (selected == null || selected.strengthScore < MINIMUM_SCORE) {
            val nearMiss = evaluations.filter { it.strategyName in allowed }.maxByOrNull { it.strengthScore }
            val detail = nearMiss?.let { "أفضل فحص: ${it.strategyName}، ${it.strengthScore}/100." }
                ?: "لا توجد استراتيجية مناسبة لحالة السوق."
            return EngineReport(
                strategyName = nearMiss?.strategyName ?: "—",
                strengthScore = nearMiss?.strengthScore ?: 0,
                regime = regime,
                reason = "WAIT: لم تحقق أي استراتيجية مستقلة عتبة ${MINIMUM_SCORE}/100. ${detail}",
                candleCount = bars.size,
                visualQuality = quality,
                evaluations = evaluations
            )
        }

        return EngineReport(
            signal = selected.direction ?: "WAIT",
            strategyName = selected.strategyName,
            strengthScore = selected.strengthScore.coerceIn(0, 100),
            regime = regime,
            reason = selected.reason,
            candleCount = bars.size,
            visualQuality = quality,
            evaluations = evaluations
        )
    }

    private fun result(name: String, direction: String?, score: Int, reason: String) =
        StrategyResult(name, direction, score.coerceIn(0, 100), reason)

    private fun bonus(condition: Boolean, points: Int) = if (condition) points else 0

    private data class Bands(val upper: Double, val middle: Double, val lower: Double)

    private fun ema(values: List<Double>, period: Int): List<Double> {
        if (values.isEmpty()) return emptyList()
        val alpha = 2.0 / (period + 1.0)
        val output = MutableList(values.size) { values.first() }
        for (i in 1 until values.size) output[i] = alpha * values[i] + (1.0 - alpha) * output[i - 1]
        return output
    }

    private fun smma(values: List<Double>, period: Int): List<Double> {
        if (values.isEmpty()) return emptyList()
        val output = MutableList(values.size) { values.first() }
        var previous = values.take(period).average()
        val firstIndex = min(period - 1, values.lastIndex)
        for (i in 0..firstIndex) output[i] = previous
        for (i in period until values.size) {
            previous = (previous * (period - 1) + values[i]) / period
            output[i] = previous
        }
        return output
    }

    private fun subtract(a: List<Double>, b: List<Double>): List<Double> =
        a.indices.map { a[it] - b[it] }

    private fun bollinger(values: List<Double>, period: Int, multiplier: Double): Bands? {
        if (values.size < period) return null
        val sample = values.takeLast(period)
        val mean = sample.average()
        val variance = sample.sumOf { (it - mean) * (it - mean) } / period
        val deviation = sqrt(variance)
        return Bands(mean + multiplier * deviation, mean, mean - multiplier * deviation)
    }

    private fun rsiSeries(values: List<Double>, period: Int): List<Double> {
        if (values.size < 2) return emptyList()
        return values.indices.map { index ->
            if (index < period) return@map 50.0
            var gains = 0.0
            var losses = 0.0
            for (i in index - period + 1..index) {
                val change = values[i] - values[i - 1]
                if (change >= 0) gains += change else losses -= change
            }
            if (losses <= 0.0000001) 100.0
            else 100.0 - 100.0 / (1.0 + gains / losses)
        }
    }

    private fun atrSeries(bars: List<VisualCandle>, period: Int): List<Double> {
        if (bars.isEmpty()) return emptyList()
        val trueRanges = bars.indices.map { i ->
            val previousClose = bars.getOrNull(i - 1)?.close ?: bars[i].close
            max(
                bars[i].high - bars[i].low,
                max(abs(bars[i].high - previousClose), abs(bars[i].low - previousClose))
            )
        }
        return trueRanges.indices.map { i ->
            trueRanges.subList(max(0, i - period + 1), i + 1).average()
        }
    }

    private fun supertrendDirection(bars: List<VisualCandle>, period: Int, factor: Double): String? {
        if (bars.size < period + 2) return null
        val atr = atrSeries(bars, period)
        val finalUpper = DoubleArray(bars.size)
        val finalLower = DoubleArray(bars.size)
        val direction = IntArray(bars.size) { 1 }
        for (i in period until bars.size) {
            val midpoint = (bars[i].high + bars[i].low) / 2.0
            val basicUpper = midpoint + factor * atr[i]
            val basicLower = midpoint - factor * atr[i]
            if (i == period) {
                finalUpper[i] = basicUpper
                finalLower[i] = basicLower
                direction[i] = 1
            } else {
                val previousClose = bars[i - 1].close
                finalUpper[i] = if (basicUpper < finalUpper[i - 1] || previousClose > finalUpper[i - 1]) basicUpper else finalUpper[i - 1]
                finalLower[i] = if (basicLower > finalLower[i - 1] || previousClose < finalLower[i - 1]) basicLower else finalLower[i - 1]
                direction[i] = when {
                    direction[i - 1] < 0 && bars[i].close > finalUpper[i - 1] -> 1
                    direction[i - 1] > 0 && bars[i].close < finalLower[i - 1] -> -1
                    else -> direction[i - 1]
                }
            }
        }
        return if (direction.last() > 0 && bars.last().close > finalLower.last()) "CALL"
        else if (direction.last() < 0 && bars.last().close < finalUpper.last()) "PUT"
        else null
    }
}

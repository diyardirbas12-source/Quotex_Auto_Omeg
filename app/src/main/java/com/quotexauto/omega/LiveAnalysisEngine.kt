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

data class EngineReport(
    val signal: String = "WAIT",
    val strategyName: String = "المحلل اللحظي المستمر",
    val strengthScore: Int = 0,
    val regime: MarketRegime = MarketRegime.UNKNOWN,
    val reason: String = "لا توجد قراءة كافية.",
    val candleCount: Int = 0,
    val visualQuality: Double = 0.0
)

/**
 * One continuous adaptive analyzer.
 *
 * It estimates one directional setup score from the same candle stream using
 * trend, momentum, price structure, volatility and rejection measurements.
 * 62/100 is a setup-quality threshold, not a win probability.
 */
object LiveAnalysisEngine {
    const val MINIMUM_SCORE = 62
    private const val MINIMUM_CANDLES = 26
    private const val ENGINE_NAME = "المحلل اللحظي المستمر"

    fun evaluate(input: List<VisualCandle>, frameQuality: Double): EngineReport {
        val validation = CandleGeometryValidator.validate(input)
        val clean = validation.candles
        val quality = min(frameQuality.coerceIn(0.0, 1.0), validation.geometryQuality)

        if (clean.size < MINIMUM_CANDLES) {
            return EngineReport(
                reason = "WAIT: الشموع الواضحة غير كافية. المطلوب " +
                    MINIMUM_CANDLES + " والمكتشف " + clean.size + ".",
                candleCount = clean.size,
                visualQuality = quality
            )
        }

        // Exclude the right-most forming candle from the closed-candle baseline.
        val bars = clean.dropLast(1)
        if (bars.size < MINIMUM_CANDLES - 1) {
            return EngineReport(
                reason = "WAIT: عدد الشموع المغلقة غير كافٍ.",
                candleCount = bars.size,
                visualQuality = quality
            )
        }

        if (quality < 0.50) {
            return EngineReport(
                reason = "WAIT: جودة قراءة الشموع منخفضة (" +
                    (quality * 100.0).toInt() + "/100). اضبط منطقة الشارت.",
                candleCount = bars.size,
                visualQuality = quality
            )
        }

        val closes = bars.map { it.close }
        val highs = bars.map { it.high }
        val lows = bars.map { it.low }
        val last = bars.last()
        val previous = bars[bars.lastIndex - 1]

        val ema9 = ema(closes, 9)
        val ema21 = ema(closes, 21)
        val atrValues = atrSeries(bars, 14)
        val atr = atrValues.lastOrNull()?.takeIf { it > 0.0001 } ?: 0.1
        val rsi = rsi(closes, 14)

        val path = closes.takeLast(11).zipWithNext().sumOf { abs(it.second - it.first) }
        val netMove = if (closes.size >= 11) closes.last() - closes[closes.size - 11] else 0.0
        val efficiency = if (path <= 0.00001) 0.0 else abs(netMove) / path
        val emaSlope = if (ema21.size >= 6) {
            (ema21.last() - ema21[ema21.lastIndex - 5]) / atr
        } else 0.0

        val atrBaseline = atrValues.takeLast(10).average().takeIf { it > 0.0001 } ?: atr
        val isSqueezed = atr < atrBaseline * 0.78
        val regime = when {
            isSqueezed -> MarketRegime.SQUEEZE
            efficiency >= 0.34 && abs(emaSlope) >= 0.16 -> MarketRegime.TREND
            else -> MarketRegime.RANGE
        }

        // Every input contributes to one score; no strategy switching or voting.
        val regimeTrendWeight = when (regime) {
            MarketRegime.TREND -> 1.00
            MarketRegime.SQUEEZE -> 0.72
            MarketRegime.RANGE -> 0.42
            MarketRegime.UNKNOWN -> 0.50
        }

        val emaAlignment = clamp((ema9.last() - ema21.last()) / atr, -1.0, 1.0)
        val slopeSignal = clamp(emaSlope, -1.0, 1.0)
        val momentumSignal = clamp(netMove / (atr * 2.4), -1.0, 1.0)

        val recent = bars.takeLast(6)
        val earlier = bars.dropLast(6).takeLast(6)
        val structureSignal = when {
            recent.maxOf { it.high } > earlier.maxOf { it.high } &&
                recent.minOf { it.low } > earlier.minOf { it.low } -> 1.0
            recent.maxOf { it.high } < earlier.maxOf { it.high } &&
                recent.minOf { it.low } < earlier.minOf { it.low } -> -1.0
            else -> 0.0
        }

        val candleRange = max(last.high - last.low, 0.001)
        val candleBodySignal = clamp((last.close - last.open) / candleRange, -1.0, 1.0)

        val previousHigh = bars.dropLast(1).takeLast(20).maxOfOrNull { it.high } ?: last.high
        val previousLow = bars.dropLast(1).takeLast(20).minOfOrNull { it.low } ?: last.low
        val breakoutSignal = when {
            last.close > previousHigh && last.bullish -> 1.0
            last.close < previousLow && !last.bullish -> -1.0
            else -> 0.0
        }

        val bodySize = max(abs(last.close - last.open), candleRange * 0.04)
        val lowerWick = min(last.open, last.close) - last.low
        val upperWick = last.high - max(last.open, last.close)
        val rejectionSignal = when {
            lowerWick > bodySize * 1.45 && last.close > last.low + candleRange * 0.62 -> 1.0
            upperWick > bodySize * 1.45 && last.close < last.low + candleRange * 0.38 -> -1.0
            else -> 0.0
        }

        val rsiSignal = clamp((rsi - 50.0) / 25.0, -1.0, 1.0)
        val rangeWeight = if (regime == MarketRegime.RANGE) 1.35 else 0.78
        val breakoutWeight = if (regime == MarketRegime.SQUEEZE) 1.35 else 0.85

        var directionalEvidence =
            (emaAlignment * 13.0 + slopeSignal * 14.0 + momentumSignal * 14.0) * regimeTrendWeight +
            structureSignal * 12.0 +
            candleBodySignal * 8.0 +
            rsiSignal * 6.0 * rangeWeight +
            rejectionSignal * 9.0 * rangeWeight +
            breakoutSignal * 15.0 * breakoutWeight

        // Extreme momentum exhaustion and abnormal single bars reduce a setup score.
        if (rsi >= 78.0 && directionalEvidence > 0.0) directionalEvidence -= 7.0
        if (rsi <= 22.0 && directionalEvidence < 0.0) directionalEvidence += 7.0
        val lastRangeRatio = candleRange / atr
        if (lastRangeRatio > 2.8) directionalEvidence *= 0.78

        val callScore = (50.0 + directionalEvidence * 0.52).toInt().coerceIn(0, 100)
        val putScore = (50.0 - directionalEvidence * 0.52).toInt().coerceIn(0, 100)
        val difference = abs(callScore - putScore)
        val selectedScore = max(callScore, putScore)
        val direction = if (callScore >= putScore) "CALL" else "PUT"

        val reason = buildString {
            append("حالة السوق: ").append(regime.label)
            append("؛ الاتجاه EMA ").append(if (emaAlignment > 0.08) "صاعد" else if (emaAlignment < -0.08) "هابط" else "محايد")
            append("؛ الزخم RSI ").append(rsi.toInt())
            append("؛ بنية السعر ").append(
                when {
                    structureSignal > 0.0 -> "صاعدة"
                    structureSignal < 0.0 -> "هابطة"
                    else -> "غير حاسمة"
                }
            )
            append("؛ جودة الإطار ").append((quality * 100.0).toInt()).append("/100")
        }

        if (selectedScore < MINIMUM_SCORE || difference < 10) {
            val waitReason = if (difference < 10) {
                "WAIT: اتجاه السعر غير حاسم؛ الفارق بين CALL وPUT أقل من 10 نقاط. "
            } else {
                "WAIT: لم يصل التقييم الفني إلى عتبة " + MINIMUM_SCORE + "/100. "
            }
            return EngineReport(
                signal = "WAIT",
                strategyName = ENGINE_NAME,
                strengthScore = selectedScore,
                regime = regime,
                reason = waitReason + reason,
                candleCount = bars.size,
                visualQuality = quality
            )
        }

        return EngineReport(
            signal = direction,
            strategyName = ENGINE_NAME,
            strengthScore = selectedScore,
            regime = regime,
            reason = reason + "؛ الإشارة اجتازت عتبة المحرك.",
            candleCount = bars.size,
            visualQuality = quality
        )
    }

    private fun ema(values: List<Double>, period: Int): List<Double> {
        if (values.isEmpty()) return emptyList()
        val alpha = 2.0 / (period + 1.0)
        val output = MutableList(values.size) { values.first() }
        for (i in 1 until values.size) {
            output[i] = alpha * values[i] + (1.0 - alpha) * output[i - 1]
        }
        return output
    }

    private fun rsi(values: List<Double>, period: Int): Double {
        if (values.size <= period) return 50.0
        var gains = 0.0
        var losses = 0.0
        for (i in values.size - period until values.size) {
            val change = values[i] - values[i - 1]
            if (change >= 0.0) gains += change else losses -= change
        }
        if (losses <= 0.0000001) return 100.0
        return 100.0 - 100.0 / (1.0 + gains / losses)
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

    private fun clamp(value: Double, minimum: Double, maximum: Double): Double =
        value.coerceIn(minimum, maximum)
}

package com.quotexauto.omega

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * One signal method only:
 * 1) determine the directional regime from completed M5 candles built from five
 *    consecutive timestamped M1 candles;
 * 2) time entry with an M1 pullback-and-rejection continuation setup.
 *
 * The screen archive is explicitly estimated from Android timing and relative
 * chart geometry. These are not broker-supplied OHLC prices.
 */
data class ScreenM1Candle(
    val timestampMillis: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double
)

data class FiveMinuteBar(
    val timestampMillis: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double
) {
    fun asVisualCandle(index: Int) = VisualCandle(
        x = index,
        open = open,
        high = high,
        low = low,
        close = close,
        bullish = close >= open
    )
}

object FiveMinuteTrendEntryEngine {
    const val MIN_ENTRY_SCORE = 70
    const val MIN_M1_CANDLES = 45
    const val MIN_M5_CANDLES = 8

    private const val MINUTE_MS = 60_000L
    private const val FIVE_MINUTES_MS = 300_000L
    private const val STRATEGY_NAME = "M5 Trend + M1 Pullback Continuation"

    /** Only complete five-minute buckets containing five consecutive M1 bars survive. */
    fun aggregateFiveMinute(history: List<ScreenM1Candle>): List<FiveMinuteBar> {
        val valid = history
            .filter(::valid)
            .distinctBy { it.timestampMillis }
            .sortedBy { it.timestampMillis }

        return valid.groupBy {
            Math.floorDiv(it.timestampMillis, FIVE_MINUTES_MS) * FIVE_MINUTES_MS
        }.toSortedMap().mapNotNull { (bucketStart, rows) ->
            val ordered = rows.sortedBy { it.timestampMillis }
            if (ordered.size != 5) return@mapNotNull null
            for (index in 0 until 5) {
                if (ordered[index].timestampMillis != bucketStart + index * MINUTE_MS) {
                    return@mapNotNull null
                }
            }
            FiveMinuteBar(
                timestampMillis = bucketStart,
                open = ordered.first().open,
                high = ordered.maxOf { it.high },
                low = ordered.minOf { it.low },
                close = ordered.last().close
            )
        }
    }

    fun evaluate(
        history: List<ScreenM1Candle>,
        formingCandle: VisualCandle?,
        diagnosticBase: IndicatorDecision
    ): IndicatorDecision {
        val continuous = contiguousTail(history)
        if (continuous.size < MIN_M1_CANDLES) {
            return scan(
                diagnosticBase,
                "يجمع التطبيق تاريخ الدقيقة؛ المتاح " + continuous.size +
                    "/" + MIN_M1_CANDLES + " شمعة دقيقة متصلة قبل تحليل اتجاه 5 دقائق."
            )
        }

        val m5 = aggregateFiveMinute(continuous)
        if (m5.size < MIN_M5_CANDLES) {
            return scan(
                diagnosticBase,
                "بيانات إطار 5 دقائق غير مكتملة؛ المتاح " + m5.size +
                    "/" + MIN_M5_CANDLES + " شموع خمس دقائق مكتملة."
            )
        }

        val m5Closes = m5.map { it.close }
        val m5Fast = ema(m5Closes, 3)
        val m5Slow = ema(m5Closes, 8)
        val m5Atr = atr(m5.mapIndexed { index, bar ->
            bar.asVisualCandle(index)
        }, 8).coerceAtLeast(0.0001)

        val m5Last = m5.lastIndex
        val spread = m5Fast[m5Last] - m5Slow[m5Last]
        val slowSlope = m5Slow[m5Last] - m5Slow[(m5Last - 3).coerceAtLeast(0)]
        val recentMoves = m5Closes.takeLast(4).zipWithNext()
        val upMoves = recentMoves.count { it.second > it.first }
        val downMoves = recentMoves.count { it.second < it.first }

        val direction = when {
            spread > m5Atr * 0.035 && slowSlope > m5Atr * 0.015 && upMoves >= 2 -> "UP"
            spread < -m5Atr * 0.035 && slowSlope < -m5Atr * 0.015 && downMoves >= 2 -> "DOWN"
            else -> null
        }
        if (direction == null) {
            return scan(
                diagnosticBase,
                "اتجاه 5 دقائق غير حاسم أو عرضي؛ لا توجد أفضلية اتجاهية واضحة، لذلك لا يُسمح بدخول الدقيقة."
            ).copy(
                marketRegime = "اتجاه 5 دقائق غير حاسم",
                strategyConsensus = "محرك واحد؛ لم يجتز مرشح اتجاه M5"
            )
        }

        val m1 = continuous.takeLast(60)
        val m1Closes = m1.map { it.close }
        val m1Fast = ema(m1Closes, 9)
        val m1Slow = ema(m1Closes, 21)
        val m1Atr = atr(m1.mapIndexed { index, bar ->
            VisualCandle(
                x = index,
                open = bar.open,
                high = bar.high,
                low = bar.low,
                close = bar.close,
                bullish = bar.close >= bar.open
            )
        }, 14).coerceAtLeast(0.0001)

        val m1Last = m1.lastIndex
        val m1Slope = m1Fast[m1Last] - m1Fast[(m1Last - 3).coerceAtLeast(0)]
        val m1Aligned = if (direction == "UP") {
            m1Fast[m1Last] > m1Slow[m1Last] && m1Slope > 0.0
        } else {
            m1Fast[m1Last] < m1Slow[m1Last] && m1Slope < 0.0
        }
        if (!m1Aligned) {
            return scan(
                diagnosticBase,
                "اتجاه 5 دقائق " + direction +
                    " لكن متوسطات الدقيقة أو ميلها لا يؤكدانه؛ تم حجب التعارض بدلاً من التصويت باستراتيجيات مختلفة."
            ).copy(
                marketRegime = regimeLabel(direction),
                overallTrend = trendLabel(direction) + " (M5)",
                strategyConsensus = "اتجاه M5 موجود؛ تأكيد M1 غير متوافق"
            )
        }

        val fastNow = m1Fast[m1Last]
        val slowNow = m1Slow[m1Last]
        val recentClosed = m1.takeLast(5)
        val pullbackFound = if (direction == "UP") {
            recentClosed.any {
                it.low <= fastNow + m1Atr * 0.55 &&
                    it.close >= slowNow - m1Atr * 0.45
            }
        } else {
            recentClosed.any {
                it.high >= fastNow - m1Atr * 0.55 &&
                    it.close <= slowNow + m1Atr * 0.45
            }
        }
        if (!pullbackFound) {
            return scan(
                diagnosticBase,
                "اتجاه M5 وM1 متوافق، لكن لم يظهر تصحيح سعري مناسب قرب EMA9؛ ينتظر المحرك نقطة دخول أفضل."
            ).copy(
                marketRegime = regimeLabel(direction),
                overallTrend = trendLabel(direction) + " (M5)",
                strategyConsensus = "اتجاه M5 + اتجاه M1؛ ينتظر Pullback"
            )
        }

        if (formingCandle == null || !valid(formingCandle)) {
            return scan(
                diagnosticBase,
                "الاتجاه والتصحيح متوافقان، لكن الشمعة الحالية غير صالحة للتأكيد البصري."
            ).copy(
                marketRegime = regimeLabel(direction),
                overallTrend = trendLabel(direction) + " (M5)"
            )
        }

        val triggerRange = (formingCandle.high - formingCandle.low).coerceAtLeast(0.0001)
        val triggerBody = abs(formingCandle.close - formingCandle.open) / triggerRange
        val closePosition = ((formingCandle.close - formingCandle.low) / triggerRange)
            .coerceIn(0.0, 1.0)
        val triggerAligned = if (direction == "UP") {
            formingCandle.close > formingCandle.open &&
                closePosition >= 0.55 &&
                triggerBody >= 0.15 &&
                formingCandle.close >= fastNow - m1Atr * 0.35
        } else {
            formingCandle.close < formingCandle.open &&
                closePosition <= 0.45 &&
                triggerBody >= 0.15 &&
                formingCandle.close <= fastNow + m1Atr * 0.35
        }
        if (!triggerAligned) {
            return scan(
                diagnosticBase,
                "اكتمل اتجاه M5 والتصحيح على M1، لكن شمعة التوقيت لم تُظهر رفضاً سعرياً كافياً بعد."
            ).copy(
                marketRegime = regimeLabel(direction),
                overallTrend = trendLabel(direction) + " (M5)",
                strategyConsensus = "اتجاه M5 + Pullback M1؛ ينتظر شمعة تأكيد"
            )
        }

        val currentRsi = rsi(m1Closes, 14)
        val rsiHealthy = currentRsi != null && if (direction == "UP") {
            currentRsi in 43.0..76.0
        } else {
            currentRsi in 24.0..57.0
        }
        if (!rsiHealthy) {
            return scan(
                diagnosticBase,
                "اتجاه M5 والتصحيح وإشارة الشمعة متوافقة، لكن RSI متطرف أو لا يدعم التوقيت؛ تجنب مطاردة الحركة."
            ).copy(
                rsi = currentRsi,
                marketRegime = regimeLabel(direction),
                overallTrend = trendLabel(direction) + " (M5)"
            )
        }

        val spreadBonus = (abs(spread) / m5Atr * 10.0).coerceIn(0.0, 10.0)
        val slopeBonus = (abs(slowSlope) / m5Atr * 8.0).coerceIn(0.0, 8.0)
        val consistencyBonus = if ((if (direction == "UP") upMoves else downMoves) >= 3) 4 else 2
        val score = (
            38.0 + spreadBonus + slopeBonus + consistencyBonus +
                8.0 + 8.0 + (triggerBody * 8.0).coerceAtMost(8.0) + 4.0
            ).toInt().coerceIn(MIN_ENTRY_SCORE, 92)

        val reason = direction + " — فرصة " +
            (if (score >= 84) "قوية" else "جيدة") +
            " وفق استراتيجية واحدة: اتجاه M5 مؤكد (" + m5.size +
            " شموع مكتملة)، اتجاه M1 متوافق، تصحيح قرب EMA9، ورفض سعري في الشمعة الحالية؛ " +
            "RSI=" + String.format(Locale.US, "%.1f", currentRsi) +
            "؛ التوافق الفني " + score + "/100 وليس احتمال ربح."

        return diagnosticBase.copy(
            signal = direction,
            rsi = currentRsi,
            emaTrend = direction,
            directionBias = trendLabel(direction) + " — اتجاه 5د يؤيد توقيت 1د",
            strengthScore = score,
            instantTrend = trendLabel(direction) + " (M1)",
            overallTrend = trendLabel(direction) + " (M5)",
            strategyName = STRATEGY_NAME,
            trendFeature = if (direction == "UP") 0.65 else -0.65,
            momentumFeature = if (direction == "UP") 0.45 else -0.45,
            priceActionFeature = if (direction == "UP") 0.55 else -0.55,
            secondaryFeature = 0.0,
            marketRegime = regimeLabel(direction),
            falseBreakout = null,
            strategyConsensus = "استراتيجية واحدة فقط: M5 Trend → M1 Pullback → M1 Rejection",
            modelPrediction = null,
            reason = reason
        )
    }

    private fun contiguousTail(history: List<ScreenM1Candle>): List<ScreenM1Candle> {
        val sorted = history.filter(::valid).distinctBy { it.timestampMillis }.sortedBy { it.timestampMillis }
        if (sorted.isEmpty()) return emptyList()
        val reversed = mutableListOf<ScreenM1Candle>()
        for (index in sorted.indices.reversed()) {
            val current = sorted[index]
            if (reversed.isNotEmpty() &&
                reversed.last().timestampMillis - current.timestampMillis != MINUTE_MS
            ) break
            reversed.add(current)
        }
        return reversed.asReversed()
    }

    private fun ema(values: List<Double>, period: Int): List<Double> {
        if (values.isEmpty()) return emptyList()
        val alpha = 2.0 / (period + 1.0)
        val result = ArrayList<Double>(values.size)
        var current = values.first()
        result.add(current)
        for (index in 1 until values.size) {
            current = values[index] * alpha + current * (1.0 - alpha)
            result.add(current)
        }
        return result
    }

    private fun atr(bars: List<VisualCandle>, period: Int): Double {
        if (bars.isEmpty()) return 0.0
        val ranges = bars.mapIndexed { index, bar ->
            if (index == 0) bar.high - bar.low
            else max(
                bar.high - bar.low,
                max(abs(bar.high - bars[index - 1].close), abs(bar.low - bars[index - 1].close))
            )
        }
        return ranges.takeLast(period).average()
    }

    private fun rsi(values: List<Double>, period: Int): Double? {
        if (values.size <= period) return null
        var gain = 0.0
        var loss = 0.0
        for (index in 1..period) {
            val change = values[index] - values[index - 1]
            if (change > 0.0) gain += change else loss -= change
        }
        var averageGain = gain / period
        var averageLoss = loss / period
        for (index in (period + 1) until values.size) {
            val change = values[index] - values[index - 1]
            averageGain = (averageGain * (period - 1) + max(0.0, change)) / period
            averageLoss = (averageLoss * (period - 1) + max(0.0, -change)) / period
        }
        return when {
            averageLoss <= 1e-12 && averageGain <= 1e-12 -> 50.0
            averageLoss <= 1e-12 -> 100.0
            averageGain <= 1e-12 -> 0.0
            else -> 100.0 - 100.0 / (1.0 + averageGain / averageLoss)
        }
    }

    private fun valid(bar: ScreenM1Candle): Boolean =
        bar.timestampMillis >= 0L &&
            bar.open.isFinite() && bar.high.isFinite() && bar.low.isFinite() && bar.close.isFinite() &&
            bar.high > bar.low && bar.high >= max(bar.open, bar.close) && bar.low <= min(bar.open, bar.close)

    private fun valid(bar: VisualCandle): Boolean =
        bar.open.isFinite() && bar.high.isFinite() && bar.low.isFinite() && bar.close.isFinite() &&
            bar.high > bar.low && bar.high >= max(bar.open, bar.close) && bar.low <= min(bar.open, bar.close)

    private fun trendLabel(direction: String): String = if (direction == "UP") "صاعد" else "هابط"
    private fun regimeLabel(direction: String): String =
        if (direction == "UP") "اتجاه صاعد (5 دقائق)" else "اتجاه هابط (5 دقائق)"

    private fun scan(base: IndicatorDecision, reason: String): IndicatorDecision = base.copy(
        signal = "SCAN",
        strengthScore = 0,
        directionBias = "محايد",
        strategyName = STRATEGY_NAME,
        trendFeature = 0.0,
        momentumFeature = 0.0,
        priceActionFeature = 0.0,
        secondaryFeature = 0.0,
        strategyConsensus = "محرك واحد؛ لا توجد إشارة دخول مكتملة",
        reason = reason
    )
}

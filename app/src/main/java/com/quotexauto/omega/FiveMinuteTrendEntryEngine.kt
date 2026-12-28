package com.quotexauto.omega

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The only entry strategy used by Q-LENS:
 * completed M5 EMA20/EMA50 trend + M1 pullback to a repeated S/R zone +
 * M1 rejection candle + RSI/MACD momentum + ATR volatility filter.
 *
 * Candle values are extracted from the visible chart and normalized to its
 * vertical range. They are not broker-supplied prices.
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
    const val MIN_ENTRY_SCORE = 80
    const val MIN_M1_CANDLES = 250
    const val MIN_M5_CANDLES = 50
    const val MAX_HISTORY_CANDLES = 1_000

    private const val MINUTE_MS = 60_000L
    private const val FIVE_MINUTES_MS = 300_000L
    private const val STRATEGY_NAME = "M5 EMA20/50 + M1 S/R Rejection"

    private data class LevelCluster(val price: Double, val touches: Int)
    private data class MacdValues(
        val line: Double,
        val signal: Double,
        val histogram: Double,
        val previousHistogram: Double
    )

    /** Builds only complete M5 buckets containing five consecutive M1 bars. */
    fun aggregateFiveMinute(history: List<ScreenM1Candle>): List<FiveMinuteBar> {
        val valid = history.filter(::valid)
            .distinctBy { it.timestampMillis }
            .sortedBy { it.timestampMillis }

        return valid.groupBy {
            Math.floorDiv(it.timestampMillis, FIVE_MINUTES_MS) * FIVE_MINUTES_MS
        }.toSortedMap().mapNotNull { (bucketStart, rows) ->
            val ordered = rows.sortedBy { it.timestampMillis }
            if (ordered.size != 5) return@mapNotNull null
            if (ordered.indices.any { ordered[it].timestampMillis != bucketStart + it * MINUTE_MS }) {
                return@mapNotNull null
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
                "يجمع التطبيق شموع M1 متصلة؛ المتاح ${continuous.size}/${MIN_M1_CANDLES}. " +
                    "يلزم نحو 250 شمعة دقيقة لبناء EMA20/EMA50 على M5."
            )
        }

        val m5 = aggregateFiveMinute(continuous)
        if (m5.size < MIN_M5_CANDLES) {
            return scan(
                diagnosticBase,
                "بيانات M5 المكتملة ${m5.size}/${MIN_M5_CANDLES}؛ لا يصدر اتجاه قبل اكتمال EMA50."
            )
        }

        val m5Bars = m5.mapIndexed { index, bar -> bar.asVisualCandle(index) }
        val m5Closes = m5.map { it.close }
        val ema20 = ema(m5Closes, 20)
        val ema50 = ema(m5Closes, 50)
        val m5AtrSeries = trueRanges(m5Bars)
        val m5Atr = m5AtrSeries.takeLast(14).average().coerceAtLeast(1e-6)
        val m5ReferenceAtr = m5AtrSeries.takeLast(50).average().coerceAtLeast(1e-6)
        val m5VolatilityRatio = m5Atr / m5ReferenceAtr
        val lastM5 = m5.lastIndex
        val ema20Slope = ema20[lastM5] - ema20[(lastM5 - 3).coerceAtLeast(0)]

        val direction = when {
            ema20[lastM5] > ema50[lastM5] &&
                ema20Slope > 0.0 &&
                m5Closes[lastM5] > ema20[lastM5] -> "UP"
            ema20[lastM5] < ema50[lastM5] &&
                ema20Slope < 0.0 &&
                m5Closes[lastM5] < ema20[lastM5] -> "DOWN"
            else -> null
        }
        if (direction == null) {
            return scan(
                diagnosticBase,
                "اتجاه M5 غير مؤكد: يلزم توافق EMA20/EMA50 وميل EMA20 وموقع الإغلاق."
            ).copy(
                overallTrend = "غير حاسم (M5)",
                marketRegime = "اتجاه M5 غير حاسم"
            )
        }

        if (m5VolatilityRatio !in 0.55..2.10) {
            return scan(
                diagnosticBase,
                "مرشح ATR على M5 استبعد السوق: التذبذب منخفض جدًا أو مرتفع بصورة غير اعتيادية."
            ).copy(
                overallTrend = trendLabel(direction) + " (M5)",
                marketRegime = "تذبذب M5 غير مناسب",
                volatilityRatio = m5VolatilityRatio
            )
        }

        val m1 = continuous.takeLast(100)
        val m1Bars = m1.mapIndexed { index, bar ->
            VisualCandle(index, bar.open, bar.high, bar.low, bar.close, bar.close >= bar.open)
        }
        val m1Closes = m1.map { it.close }
        val rsi = calculateRsi(m1Closes, 14)
        val macd = calculateMacd(m1Closes)
        val m1Tr = trueRanges(m1Bars)
        val m1Atr = m1Tr.takeLast(14).average().coerceAtLeast(1e-6)
        val m1ReferenceAtr = m1Tr.takeLast(60).average().coerceAtLeast(1e-6)
        val volatilityRatio = m1Atr / m1ReferenceAtr

        if (volatilityRatio !in 0.60..1.85) {
            return scan(
                diagnosticBase,
                "مرشح ATR على M1 استبعد السوق: نسبة التذبذب " +
                    String.format(Locale.US, "%.2f", volatilityRatio) + " خارج النطاق."
            ).copy(
                overallTrend = trendLabel(direction) + " (M5)",
                marketRegime = "تذبذب M1 غير مناسب",
                volatilityRatio = volatilityRatio,
                rsi = rsi,
                macdLine = macd?.line,
                macdSignal = macd?.signal,
                macdHistogram = macd?.histogram
            )
        }

        val current = formingCandle
        if (current == null || !valid(current)) {
            return scan(diagnosticBase, "اتجاه M5 موجود؛ بانتظار شمعة M1 جارية صالحة لتأكيد الرفض.")
                .copy(overallTrend = trendLabel(direction) + " (M5)", rsi = rsi, volatilityRatio = volatilityRatio)
        }

        val srTolerance = max(m1Atr * 0.38, 0.04)
        val pivots = m1.takeLast(80)
        val support = findClusteredLevel(pivots, useHigh = false, tolerance = srTolerance)
        val resistance = findClusteredLevel(pivots, useHigh = true, tolerance = srTolerance)

        val selectedLevel = if (direction == "UP") support else resistance
        if (selectedLevel == null || selectedLevel.touches < 2) {
            return scan(
                diagnosticBase,
                "لم تتكوّن منطقة دعم/مقاومة متكررة بلمستين على الأقل؛ لا يُسمح بالدخول."
            ).copy(
                overallTrend = trendLabel(direction) + " (M5)",
                marketRegime = "انتظار منطقة دعم/مقاومة",
                supportLevel = support?.price,
                resistanceLevel = resistance?.price,
                rsi = rsi,
                macdLine = macd?.line,
                macdSignal = macd?.signal,
                macdHistogram = macd?.histogram,
                volatilityRatio = volatilityRatio
            )
        }

        val touchedAndHeld = if (direction == "UP") {
            current.low <= selectedLevel.price + srTolerance &&
                current.close >= selectedLevel.price - srTolerance * 0.20
        } else {
            current.high >= selectedLevel.price - srTolerance &&
                current.close <= selectedLevel.price + srTolerance * 0.20
        }
        if (!touchedAndHeld) {
            return scan(
                diagnosticBase,
                if (direction == "UP")
                    "اتجاه M5 صاعد؛ ينتظر ارتداد M1 من دعم متكرر."
                else "اتجاه M5 هابط؛ ينتظر رفض M1 من مقاومة متكررة."
            ).copy(
                overallTrend = trendLabel(direction) + " (M5)",
                marketRegime = "انتظار اختبار منطقة السعر",
                supportLevel = support?.price,
                resistanceLevel = resistance?.price,
                rsi = rsi,
                macdLine = macd?.line,
                macdSignal = macd?.signal,
                macdHistogram = macd?.histogram,
                volatilityRatio = volatilityRatio
            )
        }

        val range = (current.high - current.low).coerceAtLeast(1e-6)
        val body = abs(current.close - current.open)
        val bodyRatio = body / range
        val closePosition = ((current.close - current.low) / range).coerceIn(0.0, 1.0)
        val lowerWickRatio = (min(current.open, current.close) - current.low).coerceAtLeast(0.0) / range
        val upperWickRatio = (current.high - max(current.open, current.close)).coerceAtLeast(0.0) / range

        val candleConfirmed = if (direction == "UP") {
            current.close > current.open &&
                closePosition >= 0.65 &&
                lowerWickRatio >= 0.30 &&
                bodyRatio >= 0.10
        } else {
            current.close < current.open &&
                closePosition <= 0.35 &&
                upperWickRatio >= 0.30 &&
                bodyRatio >= 0.10
        }
        if (!candleConfirmed) {
            return scan(
                diagnosticBase,
                "وصل السعر إلى منطقة ${if (direction == "UP") "الدعم" else "المقاومة"}، لكن شمعة M1 لم تؤكد الرفض بعد."
            ).copy(
                overallTrend = trendLabel(direction) + " (M5)",
                marketRegime = "انتظار تأكيد الشمعة",
                supportLevel = support?.price,
                resistanceLevel = resistance?.price,
                rsi = rsi,
                macdLine = macd?.line,
                macdSignal = macd?.signal,
                macdHistogram = macd?.histogram,
                volatilityRatio = volatilityRatio
            )
        }

        val rsiConfirmed = rsi != null && if (direction == "UP") {
            rsi > 50.0 && rsi <= 76.0
        } else {
            rsi >= 24.0 && rsi < 50.0
        }
        if (!rsiConfirmed) {
            return scan(
                diagnosticBase,
                "RSI(14) لا يؤكد الزخم ${if (direction == "UP") "الصاعد" else "الهابط"} أو دخل منطقة إنهاك."
            ).copy(
                overallTrend = trendLabel(direction) + " (M5)",
                marketRegime = "زخم RSI غير مؤكد",
                supportLevel = support?.price,
                resistanceLevel = resistance?.price,
                rsi = rsi,
                macdLine = macd?.line,
                macdSignal = macd?.signal,
                macdHistogram = macd?.histogram,
                volatilityRatio = volatilityRatio
            )
        }

        val macdConfirmed = macd != null && if (direction == "UP") {
            macd.line > macd.signal && macd.histogram > 0.0 &&
                macd.histogram >= macd.previousHistogram
        } else {
            macd.line < macd.signal && macd.histogram < 0.0 &&
                macd.histogram <= macd.previousHistogram
        }
        if (!macdConfirmed) {
            return scan(
                diagnosticBase,
                "MACD(12,26,9) لا يؤكد اتجاه الزخم الحالي؛ تم حجب الإشارة."
            ).copy(
                overallTrend = trendLabel(direction) + " (M5)",
                marketRegime = "زخم MACD غير مؤكد",
                supportLevel = support?.price,
                resistanceLevel = resistance?.price,
                rsi = rsi,
                macdLine = macd?.line,
                macdSignal = macd?.signal,
                macdHistogram = macd?.histogram,
                volatilityRatio = volatilityRatio
            )
        }

        val srQuality = (selectedLevel.touches / 4.0).coerceIn(0.0, 1.0)
        val rejectionWick = if (direction == "UP") lowerWickRatio else upperWickRatio
        val candleQuality = (
            0.40 * closePositionQuality(direction, closePosition) +
                0.35 * (rejectionWick / 0.55).coerceIn(0.35, 1.0) +
                0.25 * (bodyRatio / 0.35).coerceIn(0.35, 1.0)
            ).coerceIn(0.0, 1.0)
        val momentumQuality = if (direction == "UP") {
            ((rsi!! - 50.0) / 20.0).coerceIn(0.0, 1.0)
        } else {
            ((50.0 - rsi!!) / 20.0).coerceIn(0.0, 1.0)
        }
        val macdQuality = (
            abs(macd!!.histogram) / max(m1Atr, 1e-6) * 5.0
            ).coerceIn(0.0, 1.0)
        val volatilityQuality = (1.0 - abs(1.0 - volatilityRatio) / 0.85).coerceIn(0.0, 1.0)
        val trendQuality = (
            abs(ema20[lastM5] - ema50[lastM5]) / m5Atr
            ).coerceIn(0.0, 1.0)

        // Weights: trend 20, S/R 20, candle 20, momentum 15, MACD 10, RSI 10, ATR 5.
        val score = (
            20.0 * trendQuality +
                20.0 * srQuality +
                20.0 * candleQuality +
                15.0 * momentumQuality +
                10.0 * macdQuality +
                10.0 * (if (rsiConfirmed) 1.0 else 0.0) +
                5.0 * volatilityQuality
            ).toInt().coerceIn(0, 100)

        if (score < MIN_ENTRY_SCORE) {
            return scan(
                diagnosticBase,
                "اجتازت الشروط الأساسية لكن درجة توافق الاستراتيجية ${score}/100 أقل من ${MIN_ENTRY_SCORE}."
            ).copy(
                overallTrend = trendLabel(direction) + " (M5)",
                marketRegime = "قوة الإعداد دون الحد",
                supportLevel = support?.price,
                resistanceLevel = resistance?.price,
                rsi = rsi,
                macdLine = macd.line,
                macdSignal = macd.signal,
                macdHistogram = macd.histogram,
                volatilityRatio = volatilityRatio
            )
        }

        val label = trendLabel(direction)
        val reason = "${if (direction == "UP") "صعود UP" else "هبوط DOWN"} — اجتازت استراتيجية واحدة جميع الشروط: " +
            "اتجاه M5 عبر EMA20/EMA50؛ اختبار ${if (direction == "UP") "دعم" else "مقاومة"} عند " +
            String.format(Locale.US, "%.2f", selectedLevel.price) + " بعد " + selectedLevel.touches +
            " لمسات؛ شمعة M1 رفض؛ RSI=" + String.format(Locale.US, "%.1f", rsi) +
            "؛ MACD مؤيد؛ ATR مناسب؛ التوافق الفني " + score + "/100 وليس احتمال ربح."

        return diagnosticBase.copy(
            signal = direction,
            rsi = rsi,
            emaTrend = direction,
            macdTrend = direction,
            macdLine = macd.line,
            macdSignal = macd.signal,
            macdHistogram = macd.histogram,
            directionBias = label + " — اتجاه M5 وتأكيد M1 متوافقان",
            strengthScore = score,
            instantTrend = label + " (M1 rejection)",
            overallTrend = label + " (M5 EMA20/50)",
            strategyName = STRATEGY_NAME,
            trendFeature = if (direction == "UP") trendQuality else -trendQuality,
            momentumFeature = if (direction == "UP") momentumQuality else -momentumQuality,
            priceActionFeature = if (direction == "UP") candleQuality else -candleQuality,
            secondaryFeature = 0.0,
            marketRegime = if (direction == "UP") "اتجاه صاعد — ارتداد من دعم" else "اتجاه هابط — رفض مقاومة",
            supportLevel = support?.price,
            resistanceLevel = resistance?.price,
            supportZoneLow = support?.let { it.price - srTolerance },
            supportZoneHigh = support?.let { it.price + srTolerance },
            resistanceZoneLow = resistance?.let { it.price - srTolerance },
            resistanceZoneHigh = resistance?.let { it.price + srTolerance },
            falseBreakout = null,
            strategyConsensus = "محرك واحد فقط: M5 EMA20/50 → M1 دعم/مقاومة → رفض شمعة → RSI/MACD/ATR",
            volatilityRatio = volatilityRatio,
            modelPrediction = null,
            reason = reason
        )
    }

    private fun findClusteredLevel(
        bars: List<ScreenM1Candle>,
        useHigh: Boolean,
        tolerance: Double
    ): LevelCluster? {
        if (bars.size < 5) return null
        val pivots = mutableListOf<Double>()
        for (index in 1 until bars.lastIndex) {
            val value = if (useHigh) bars[index].high else bars[index].low
            val previous = if (useHigh) bars[index - 1].high else bars[index - 1].low
            val next = if (useHigh) bars[index + 1].high else bars[index + 1].low
            val isPivot = if (useHigh) value >= previous && value >= next
                else value <= previous && value <= next
            if (isPivot) pivots.add(value)
        }
        if (pivots.size < 2) return null

        val clusters = mutableListOf<MutableList<Double>>()
        pivots.sorted().forEach { level ->
            val cluster = clusters.minByOrNull { group -> abs(group.average() - level) }
            if (cluster != null && abs(cluster.average() - level) <= tolerance) {
                cluster.add(level)
            } else {
                clusters.add(mutableListOf(level))
            }
        }
        return clusters.filter { it.size >= 2 }
            .maxByOrNull { group -> group.size * 10.0 - abs(group.average() - bars.last().close) }
            ?.let { LevelCluster(it.average(), it.size) }
    }

    private fun closePositionQuality(direction: String, position: Double): Double =
        if (direction == "UP") ((position - 0.5) * 2.0).coerceIn(0.0, 1.0)
        else ((0.5 - position) * 2.0).coerceIn(0.0, 1.0)

    private fun contiguousTail(history: List<ScreenM1Candle>): List<ScreenM1Candle> {
        val sorted = history.filter(::valid).distinctBy { it.timestampMillis }.sortedBy { it.timestampMillis }
            .takeLast(MAX_HISTORY_CANDLES)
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

    private fun trueRanges(bars: List<VisualCandle>): List<Double> =
        bars.mapIndexed { index, bar ->
            if (index == 0) bar.high - bar.low
            else max(
                bar.high - bar.low,
                max(abs(bar.high - bars[index - 1].close), abs(bar.low - bars[index - 1].close))
            )
        }

    private fun calculateRsi(values: List<Double>, period: Int): Double? {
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

    private fun calculateMacd(values: List<Double>): MacdValues? {
        if (values.size < 35) return null
        val fast = ema(values, 12)
        val slow = ema(values, 26)
        val line = fast.indices.map { fast[it] - slow[it] }
        val signal = ema(line, 9)
        val last = values.lastIndex
        val histogram = line[last] - signal[last]
        val previous = line[last - 1] - signal[last - 1]
        return MacdValues(line[last], signal[last], histogram, previous)
    }

    private fun valid(bar: ScreenM1Candle): Boolean =
        bar.timestampMillis >= 0L &&
            bar.open.isFinite() && bar.high.isFinite() && bar.low.isFinite() && bar.close.isFinite() &&
            bar.high > bar.low &&
            bar.high >= max(bar.open, bar.close) &&
            bar.low <= min(bar.open, bar.close)

    private fun valid(bar: VisualCandle): Boolean =
        bar.open.isFinite() && bar.high.isFinite() && bar.low.isFinite() && bar.close.isFinite() &&
            bar.high > bar.low && bar.high >= max(bar.open, bar.close) && bar.low <= min(bar.open, bar.close)

    private fun trendLabel(direction: String): String = if (direction == "UP") "صاعد" else "هابط"

    private fun scan(base: IndicatorDecision, reason: String): IndicatorDecision = base.copy(
        signal = "SCAN",
        strengthScore = 0,
        directionBias = "محايد — لا توجد فرصة مكتملة",
        strategyName = STRATEGY_NAME,
        trendFeature = 0.0,
        momentumFeature = 0.0,
        priceActionFeature = 0.0,
        secondaryFeature = 0.0,
        strategyConsensus = "استراتيجية واحدة فقط؛ لم تكتمل شروط الدخول",
        supportLevel = null,
        resistanceLevel = null,
        supportZoneLow = null,
        supportZoneHigh = null,
        resistanceZoneLow = null,
        resistanceZoneHigh = null,
        falseBreakout = null,
        modelPrediction = null,
        reason = reason
    )
}

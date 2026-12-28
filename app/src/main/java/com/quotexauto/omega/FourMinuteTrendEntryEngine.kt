package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class FourMinuteBar(
    val timestampMillis: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double
)

object FourMinuteTrendEntryEngine {
    const val MIN_ENTRY_SCORE = 60
    const val MIN_CONTEXT_SCORE = 66
    const val MIN_M1_CANDLES = 24
    const val MIN_M4_CANDLES = 8

    private const val MINUTE_MS = 60_000L
    private const val FOUR_MINUTES_MS = 240_000L
    private const val STRATEGY_NAME = "M4 Market Context Filter"

    enum class Regime(val label: String) {
        TREND("اتجاهي"),
        RANGE("عرضي"),
        COMPRESSION("انضغاط"),
        TRANSITION("انتقالي"),
        HIGH_VOLATILITY("تذبذب مرتفع"),
        INSUFFICIENT("بيانات غير كافية")
    }

    data class ContextMetrics(
        val regime: Regime,
        val direction: String?,
        val efficiency: Double,
        val volatilityRatio: Double,
        val spreadAtr: Double,
        val slopeAtr: Double,
        val structuralVotes: Int,
        val recentDirectionalBars: Int
    )

    fun aggregateFourMinute(history: List<ScreenM1Candle>): List<FourMinuteBar> {
        return history.filter(::valid)
            .distinctBy { it.timestampMillis }
            .sortedBy { it.timestampMillis }
            .groupBy { Math.floorDiv(it.timestampMillis, FOUR_MINUTES_MS) * FOUR_MINUTES_MS }
            .toSortedMap()
            .mapNotNull { (bucketStart, rows) ->
                val bars = rows.sortedBy { it.timestampMillis }
                if (bars.size != 4) return@mapNotNull null
                for (i in 0 until 4) {
                    if (bars[i].timestampMillis != bucketStart + i * MINUTE_MS) {
                        return@mapNotNull null
                    }
                }
                FourMinuteBar(
                    timestampMillis = bucketStart,
                    open = bars.first().open,
                    high = bars.maxOf { it.high },
                    low = bars.minOf { it.low },
                    close = bars.last().close
                )
            }
    }

    /** Classifies only completed M4 bars; the live M1 candle cannot rewrite M4 regime. */
    fun analyzeContext(bars: List<FourMinuteBar>): ContextMetrics? {
        if (bars.size < MIN_M4_CANDLES || !bars.all(::valid)) return null

        val closes = bars.map { it.close }
        val fast = ema(closes, 3)
        val slow = ema(closes, 6)
        val ranges = bars.mapIndexed { index, bar ->
            if (index == 0) bar.high - bar.low
            else max(bar.high - bar.low,
                max(abs(bar.high - bars[index - 1].close), abs(bar.low - bars[index - 1].close)))
        }
        val atr = ranges.takeLast(8).average().coerceAtLeast(1e-9)
        val fastAtr = ranges.takeLast(3).average().coerceAtLeast(1e-9)
        val baseAtr = ranges.takeLast(8).average().coerceAtLeast(1e-9)
        val volatilityRatio = fastAtr / baseAtr
        val last = closes.lastIndex
        val spread = fast[last] - slow[last]
        val slope = slow[last] - slow[(last - 2).coerceAtLeast(0)]
        val spreadAtr = abs(spread) / atr
        val slopeAtr = abs(slope) / atr

        val sample = closes.takeLast(7)
        val path = sample.zipWithNext().sumOf { abs(it.second - it.first) }
        val efficiency = if (path <= 1e-9) 0.0 else abs(sample.last() - sample.first()) / path

        val preliminaryDirection = when {
            spread > atr * 0.015 && slope >= 0.0 && efficiency >= 0.18 -> "UP"
            spread < -atr * 0.015 && slope <= 0.0 && efficiency >= 0.18 -> "DOWN"
            else -> null
        }
        val recent = bars.takeLast(4)
        val recentDirectionalBars = preliminaryDirection?.let { direction ->
            recent.count { if (direction == "UP") it.close > it.open else it.close < it.open }
        } ?: 0
        val structuralVotes = preliminaryDirection?.let { direction ->
            (1 until recent.size).count { index ->
                if (direction == "UP") {
                    recent[index].high > recent[index - 1].high &&
                        recent[index].low >= recent[index - 1].low
                } else {
                    recent[index].low < recent[index - 1].low &&
                        recent[index].high <= recent[index - 1].high
                }
            }
        } ?: 0

        val regime = when {
            volatilityRatio >= 1.80 -> Regime.HIGH_VOLATILITY
            preliminaryDirection != null && efficiency >= 0.38 &&
                spreadAtr >= 0.06 && slopeAtr >= 0.015 &&
                (structuralVotes >= 2 || recentDirectionalBars >= 3) -> Regime.TREND
            volatilityRatio <= 0.68 -> Regime.COMPRESSION
            efficiency <= 0.20 && spreadAtr <= 0.08 -> Regime.RANGE
            else -> Regime.TRANSITION
        }
        val direction = if (regime == Regime.HIGH_VOLATILITY) null else preliminaryDirection
        return ContextMetrics(
            regime = regime,
            direction = direction,
            efficiency = efficiency.coerceIn(0.0, 1.0),
            volatilityRatio = volatilityRatio,
            spreadAtr = spreadAtr,
            slopeAtr = slopeAtr,
            structuralVotes = structuralVotes,
            recentDirectionalBars = recentDirectionalBars
        )
    }

    fun evaluate(
        history: List<ScreenM1Candle>,
        formingCandle: VisualCandle?,
        diagnosticBase: IndicatorDecision
    ): IndicatorDecision {
        val continuous = contiguousTail(history)
        val m4 = aggregateFourMinute(continuous)
        if (continuous.size < MIN_M1_CANDLES || m4.size < MIN_M4_CANDLES) {
            return scan(
                diagnosticBase, m4.size,
                "يلزم سياق M4 مكتمل؛ المتاح " + m4.size + " من " + MIN_M4_CANDLES +
                    " شموع أربع دقائق، مع " + continuous.size + " شمعة M1 متصلة."
            )
        }

        val context = analyzeContext(m4)
            ?: return scan(diagnosticBase, m4.size, "تعذّر تصنيف شموع M4 المكتملة.")
        if (context.regime == Regime.HIGH_VOLATILITY) {
            return scan(
                diagnosticBase, m4.size,
                "حُجب سياق M4 بسبب قفزة تذبذب غير اعتيادية؛ نسبة ATR القصير/المرجعي=" +
                    format(context.volatilityRatio) + "."
            ).copy(marketRegime = "M4: " + context.regime.label)
        }

        val direction = context.direction
        if (direction == null) {
            return scan(
                diagnosticBase, m4.size,
                "سياق الأربع دقائق غير اتجاهي بوضوح؛ التصنيف=" + context.regime.label +
                    "؛ الكفاءة=" + format(context.efficiency) +
                    "؛ يستمر تحليل M1 دون فرض اتجاه."
            ).copy(
                overallTrend = "غير حاسم (M4)",
                marketRegime = "M4: " + context.regime.label,
                strategyConsensus = contextSummary(context)
            )
        }

        val m1Votes = continuous.takeLast(3).count {
            if (direction == "UP") it.close > it.open else it.close < it.open
        }
        val formingAligned = formingCandle?.let { candle ->
            if (!valid(candle)) return@let false
            val range = (candle.high - candle.low).coerceAtLeast(1e-9)
            val bodyRatio = abs(candle.close - candle.open) / range
            val closePosition = (candle.close - candle.low) / range
            if (direction == "UP") {
                candle.close > candle.open && closePosition >= 0.58 && bodyRatio >= 0.16
            } else {
                candle.close < candle.open && closePosition <= 0.42 && bodyRatio >= 0.16
            }
        } ?: false

        // Two closed M1 bars confirm the M4 bias; a strong live candle may
        // supplement, but never replace, the completed M1 evidence.
        if (m1Votes < 2 && !formingAligned) {
            return scan(
                diagnosticBase, m4.size,
                "ميل M4 هو " + direction + "، لكن آخر ثلاث شموع M1 المغلقة لا تؤكد السياق بعد."
            ).copy(
                overallTrend = trendLabel(direction) + " (M4)",
                marketRegime = "M4: " + context.regime.label,
                strategyConsensus = contextSummary(context) + "؛ تأييد M1=" + m1Votes + "/3."
            )
        }

        val recentBonus = if (context.recentDirectionalBars >= 3) 4 else 0
        val structureBonus = if (context.structuralVotes >= 2) 4 else 0
        val score = (
            58.0 +
                context.spreadAtr.coerceIn(0.0, 1.0) * 9.0 +
                context.slopeAtr.coerceIn(0.0, 1.0) * 7.0 +
                context.efficiency * 12.0 +
                recentBonus + structureBonus +
                (if (m1Votes >= 2) 5 else 0) +
                (if (formingAligned) 2 else 0)
            ).roundToInt().coerceIn(MIN_ENTRY_SCORE, 100)

        return diagnosticBase.copy(
            signal = direction,
            closedCandles = m4.size,
            emaTrend = direction,
            directionBias = trendLabel(direction) + " (M4)",
            strengthScore = score,
            instantTrend = trendLabel(direction) + " (M1)",
            overallTrend = trendLabel(direction) + " (M4) · " + context.regime.label,
            strategyName = STRATEGY_NAME,
            trendFeature = if (direction == "UP") 0.60 else -0.60,
            momentumFeature = if (direction == "UP") 0.35 else -0.35,
            priceActionFeature = if (direction == "UP") 0.45 else -0.45,
            secondaryFeature = 0.0,
            marketRegime = "M4: " + context.regime.label,
            strategyConsensus = contextSummary(context) +
                "؛ اتجاه=" + direction + "؛ تأييد M1=" + m1Votes + "/3؛ درجة السياق=" + score + "/100.",
            falseBreakout = null,
            reason = "سياق M4=" + context.regime.label + " مع اتجاه " + direction +
                "؛ EMA3/EMA6 والميل وكفاءة المسار والبنية وآخر شموع M4 متوافقة، ثم تم التحقق من تأييد شموع M1."
        )
    }

    private fun contextSummary(c: ContextMetrics): String =
        "تصنيف M4=" + c.regime.label +
            "؛ كفاءة المسار=" + format(c.efficiency) +
            "؛ ATR ratio=" + format(c.volatilityRatio) +
            "؛ فصل EMA/ATR=" + format(c.spreadAtr) +
            "؛ ميل EMA/ATR=" + format(c.slopeAtr) +
            "؛ توافق البنية=" + c.structuralVotes + "/3."

    private fun format(value: Double): String =
        String.format(java.util.Locale.US, "%.2f", value)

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

    private fun valid(c: ScreenM1Candle): Boolean =
        c.timestampMillis >= 0L && c.open.isFinite() && c.high.isFinite() &&
            c.low.isFinite() && c.close.isFinite() && c.high > c.low &&
            c.high >= max(c.open, c.close) && c.low <= min(c.open, c.close)

    private fun valid(c: FourMinuteBar): Boolean =
        c.timestampMillis >= 0L && c.open.isFinite() && c.high.isFinite() &&
            c.low.isFinite() && c.close.isFinite() && c.high > c.low &&
            c.high >= max(c.open, c.close) && c.low <= min(c.open, c.close)

    private fun valid(c: VisualCandle): Boolean =
        c.open.isFinite() && c.high.isFinite() && c.low.isFinite() && c.close.isFinite() &&
            c.high > c.low && c.high >= max(c.open, c.close) && c.low <= min(c.open, c.close)

    private fun trendLabel(direction: String) = if (direction == "UP") "صاعد" else "هابط"

    private fun scan(base: IndicatorDecision, count: Int, reason: String) = base.copy(
        signal = "SCAN",
        closedCandles = count,
        directionBias = "محايد",
        strengthScore = 0,
        strategyName = STRATEGY_NAME,
        trendFeature = 0.0,
        momentumFeature = 0.0,
        priceActionFeature = 0.0,
        secondaryFeature = 0.0,
        strategyConsensus = "M4 context gate؛ لم يكتمل اتجاه موثوق.",
        reason = reason
    )
}

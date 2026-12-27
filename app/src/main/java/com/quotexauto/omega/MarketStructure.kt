package com.quotexauto.omega

import kotlin.math.*

data class StructurePriceZone(
    val low: Double, val high: Double, val midpoint: Double,
    val strength: Double, val kind: String
)
data class StructureLiquidityPool(
    val price: Double, val lowerBound: Double, val upperBound: Double,
    val touches: Int, val distanceAtr: Double
)
data class StructureContext(
    val regime: String, val event: String?, val sweep: String?,
    val fvg: String?, val zone: String?, val momentumWeak: Boolean,
    val direction: String?, val score: Double,
    val liquidityAbove: StructureLiquidityPool? = null,
    val liquidityBelow: StructureLiquidityPool? = null,
    val demandZone: StructurePriceZone? = null,
    val supplyZone: StructurePriceZone? = null,
    val fvgLow: Double? = null,
    val fvgHigh: Double? = null,
    val falseBreakout: String? = null,
    val reversalWarning: String? = null,
    val repeatedPattern: String? = null
)

/** Closed-candle structure analysis. Pivots are confirmed only after two right-hand candles. */
object MarketStructure {
    fun evaluate(b: List<VisualCandle>): StructureContext {
        val empty = StructureContext("غير محدد", null, null, null, null, false, null, 0.0)
        if (b.size < 30 || b.any { !valid(it) }) return empty
        val n = b.lastIndex
        val tr = b.mapIndexed { i, c ->
            if (i == 0) c.high - c.low
            else max(c.high - c.low, max(abs(c.high - b[i - 1].close), abs(c.low - b[i - 1].close)))
        }
        val atr = tr.takeLast(14).average().coerceAtLeast(1e-10)
        val atrLong = tr.takeLast(50).average().coerceAtLeast(1e-10)
        val volatilityRatio = atr / atrLong
        val highs = mutableListOf<Int>()
        val lows = mutableListOf<Int>()
        for (i in max(2, n - 90)..n - 2) {
            if ((i - 2..i + 2).all { it == i || b[i].high > b[it].high }) highs.add(i)
            if ((i - 2..i + 2).all { it == i || b[i].low < b[it].low }) lows.add(i)
        }
        val hh = highs.size >= 2 && b[highs.last()].high > b[highs[highs.lastIndex - 1]].high
        val hl = lows.size >= 2 && b[lows.last()].low > b[lows[lows.lastIndex - 1]].low
        val lh = highs.size >= 2 && b[highs.last()].high < b[highs[highs.lastIndex - 1]].high
        val ll = lows.size >= 2 && b[lows.last()].low < b[lows[lows.lastIndex - 1]].low
        val priorTrend = when { hh && hl -> 1; lh && ll -> -1; else -> 0 }

        val c = b.last()
        val p = b[n - 1]
        val pivotHigh = highs.lastOrNull()?.let { b[it].high }
        val pivotLow = lows.lastOrNull()?.let { b[it].low }
        val upBreak = pivotHigh != null && c.close > pivotHigh && p.close <= pivotHigh
        val downBreak = pivotLow != null && c.close < pivotLow && p.close >= pivotLow
        val event = when {
            upBreak && priorTrend < 0 -> "CHoCH UP"
            downBreak && priorTrend > 0 -> "CHoCH DOWN"
            upBreak -> "BOS UP"
            downBreak -> "BOS DOWN"
            else -> null
        }
        val above = pool(highs.map { b[it].high }, c.close, atr, true)
        val below = pool(lows.map { b[it].low }, c.close, atr, false)
        val channel = b.takeLast(21).dropLast(1)
        val channelHigh = channel.maxOf { it.high }
        val channelLow = channel.minOf { it.low }
        val range = (c.high - c.low).coerceAtLeast(1e-10)
        val upperWick = (c.high - max(c.open, c.close)) / range
        val lowerWick = (min(c.open, c.close) - c.low) / range

        val sweep = when {
            above != null && c.high > above.upperBound && c.close < above.price -> "سحب سيولة أعلى من قمة متساوية"
            below != null && c.low < below.lowerBound && c.close > below.price -> "سحب سيولة أسفل قاع متساوٍ"
            c.high > channelHigh && c.close < channelHigh && upperWick > 0.30 -> "سحب سيولة أعلى مع رفض"
            c.low < channelLow && c.close > channelLow && lowerWick > 0.30 -> "سحب سيولة أسفل مع رفض"
            else -> null
        }
        val falseBreakout = when {
            c.high > channelHigh && c.close < channelHigh && upperWick >= 0.28 ->
                "اختراق صاعد كاذب؛ عاد الإغلاق داخل النطاق"
            c.low < channelLow && c.close > channelLow && lowerWick >= 0.28 ->
                "اختراق هابط كاذب؛ عاد الإغلاق داخل النطاق"
            else -> null
        }
        val fvg = when { c.low > b[n - 2].high -> "FVG UP"; c.high < b[n - 2].low -> "FVG DOWN"; else -> null }
        val fvgLow = when (fvg) { "FVG UP" -> b[n - 2].high; "FVG DOWN" -> c.high; else -> null }
        val fvgHigh = when (fvg) { "FVG UP" -> c.low; "FVG DOWN" -> b[n - 2].low; else -> null }
        val demand = findDisplacementZone(b, atr, demand = true)
        val supply = findDisplacementZone(b, atr, demand = false)
        val activeZone = when {
            demand != null && abs(c.close - demand.midpoint) <= atr * 1.8 -> "منطقة طلب محتملة"
            supply != null && abs(c.close - supply.midpoint) <= atr * 1.8 -> "منطقة عرض محتملة"
            else -> null
        }
        val priorMove = abs(b[n - 3].close - b[n - 6].close)
        val recentMove = abs(c.close - b[n - 3].close)
        val momentumWeak = priorMove > atr * 0.05 && recentMove < priorMove * 0.60
        val reversal = when {
            momentumWeak && upperWick >= 0.42 && c.close < c.open ->
                "تباطؤ زخم صاعد مع رفض؛ راقب انعكاساً هابطاً"
            momentumWeak && lowerWick >= 0.42 && c.close > c.open ->
                "تباطؤ زخم هابط مع رفض؛ راقب انعكاساً صاعداً"
            momentumWeak -> "الزخم يتباطأ مقارنة بالدفع السابق"
            else -> null
        }
        val path = (n - 19..n).sumOf { abs(b[it].close - b[it - 1].close) }
        val efficiency = if (path > 0.0) abs(c.close - b[n - 20].close) / path else 0.0
        val recentPushes = listOf(c.close - b[n - 4].close, b[n - 4].close - b[n - 8].close,
            b[n - 8].close - b[n - 12].close)
        val trendStrength = when {
            priorTrend > 0 && recentPushes.count { it > 0 } >= 2 -> 1
            priorTrend < 0 && recentPushes.count { it < 0 } >= 2 -> -1
            else -> 0
        }
        val regime = when {
            efficiency >= 0.43 && trendStrength != 0 -> if (trendStrength > 0) "اتجاهي صاعد" else "اتجاهي هابط"
            efficiency <= 0.20 && volatilityRatio < 1.35 -> "عرضي"
            volatilityRatio >= 1.85 -> "تقلب مرتفع/انتقالي"
            volatilityRatio <= 0.58 -> "انضغاط سعري"
            else -> "انتقالي"
        }
        val score = when {
            event == "CHoCH UP" -> 0.82
            event == "CHoCH DOWN" -> -0.82
            event == "BOS UP" -> 0.70
            event == "BOS DOWN" -> -0.70
            sweep?.contains("أعلى") == true -> -0.55
            sweep?.contains("أسفل") == true -> 0.55
            reversal?.contains("هابطاً") == true -> -0.42
            reversal?.contains("صاعداً") == true -> 0.42
            trendStrength != 0 -> trendStrength * (0.25 + efficiency * 0.25)
            else -> 0.0
        }.coerceIn(-1.0, 1.0)
        val pattern = PairMlFeatureExtractor.extract(b)?.pattern
        return StructureContext(
            regime, event, sweep, fvg, activeZone, momentumWeak,
            if (score > 0.08) "UP" else if (score < -0.08) "DOWN" else null,
            score, above, below, demand, supply, fvgLow, fvgHigh, falseBreakout, reversal, pattern
        )
    }

    private fun pool(values: List<Double>, current: Double, atr: Double, above: Boolean): StructureLiquidityPool? {
        val candidates = values.filter { if (above) it > current else it < current }
        if (candidates.size < 2) return null
        val tolerance = atr * 0.16
        val groups = mutableListOf<MutableList<Double>>()
        candidates.sorted().forEach { value ->
            val g = groups.firstOrNull { abs(it.average() - value) <= tolerance }
            if (g == null) groups.add(mutableListOf(value)) else g.add(value)
        }
        return groups.filter { it.size >= 2 }.map { group ->
            val low = group.minOrNull() ?: group.average()
            val high = group.maxOrNull() ?: group.average()
            val centre = group.average()
            StructureLiquidityPool(centre, low - tolerance * 0.2, high + tolerance * 0.2,
                group.size, abs(current - centre) / atr)
        }.minByOrNull { it.distanceAtr }
    }

    private fun findDisplacementZone(b: List<VisualCandle>, atr: Double, demand: Boolean): StructurePriceZone? {
        val last = b.lastIndex
        val start = (last - 35).coerceAtLeast(2)
        for (i in last - 3 downTo start) {
            val base = b[i]
            val displacement = b.subList(i + 1, min(last + 1, i + 4))
            if (displacement.isEmpty()) continue
            val move = displacement.last().close - base.close
            val ok = if (demand) move > atr * 1.15 && base.close <= base.open
                else move < -atr * 1.15 && base.close >= base.open
            if (ok) {
                val low = min(base.open, base.close).coerceAtLeast(base.low)
                val high = max(base.open, base.close).coerceAtMost(base.high)
                if (high > low) return StructurePriceZone(low, high, (low + high) / 2.0,
                    (abs(move) / (atr * 2.2)).coerceIn(0.0, 1.0), if (demand) "DEMAND" else "SUPPLY")
            }
        }
        return null
    }

    private fun valid(c: VisualCandle): Boolean =
        c.open.isFinite() && c.high.isFinite() && c.low.isFinite() && c.close.isFinite() &&
            c.high > c.low && c.high >= max(c.open, c.close) && c.low <= min(c.open, c.close)
}

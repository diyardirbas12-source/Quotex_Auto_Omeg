package com.quotexauto.omega

import kotlin.math.*

data class StructureContext(
    val regime: String, val event: String?, val sweep: String?,
    val fvg: String?, val zone: String?, val momentumWeak: Boolean,
    val direction: String?, val score: Double
)

/** Closed candles only. A pivot is confirmed two bars later; never backdate signals. */
object MarketStructure {
    fun evaluate(b: List<VisualCandle>): StructureContext {
        val empty = StructureContext("غير محدد", null, null, null, null, false, null, 0.0)
        if (b.size < 25 || b.any { !it.high.isFinite() || !it.low.isFinite() ||
            !it.open.isFinite() || !it.close.isFinite() || it.high <= it.low ||
            it.high < max(it.open,it.close) || it.low > min(it.open,it.close) }) return empty
        val n = b.lastIndex
        val atr = (n-13..n).map { i -> max(b[i].high-b[i].low,
            max(abs(b[i].high-b[i-1].close),abs(b[i].low-b[i-1].close))) }.average().coerceAtLeast(1e-10)
        val highs = mutableListOf<Int>()
        val lows = mutableListOf<Int>()
        for (i in max(2,n-80)..n-2) {
            if ((i-2..i+2).all { it==i || b[i].high > b[it].high }) highs.add(i)
            if ((i-2..i+2).all { it==i || b[i].low < b[it].low }) lows.add(i)
        }
        val hh = highs.size >= 2 && b[highs.last()].high > b[highs[highs.lastIndex-1]].high
        val hl = lows.size >= 2 && b[lows.last()].low > b[lows[lows.lastIndex-1]].low
        val lh = highs.size >= 2 && b[highs.last()].high < b[highs[highs.lastIndex-1]].high
        val ll = lows.size >= 2 && b[lows.last()].low < b[lows[lows.lastIndex-1]].low
        val trend = if (hh && hl) 1 else if (lh && ll) -1 else 0
        val c = b.last()
        val h = highs.lastOrNull()?.let { b[it].high }
        val l = lows.lastOrNull()?.let { b[it].low }
        val up = h != null && c.close > h && b[n-1].close <= h
        val down = l != null && c.close < l && b[n-1].close >= l
        val event = when {
            up -> if (trend < 0) "CHoCH UP" else "BOS UP"
            down -> if (trend > 0) "CHoCH DOWN" else "BOS DOWN"
            else -> null
        }
        val sweep = when {
            h != null && c.high > h && c.close < h -> "سحب سيولة أعلى"
            l != null && c.low < l && c.close > l -> "سحب سيولة أسفل"
            else -> null
        }
        val fvg = when {
            c.low > b[n-2].high -> "FVG UP"
            c.high < b[n-2].low -> "FVG DOWN"
            else -> null
        }
        val zone = when {
            l != null && abs(c.close-l) <= atr*0.5 -> "طلب محتمل"
            h != null && abs(c.close-h) <= atr*0.5 -> "عرض محتمل"
            else -> null
        }
        val recent = abs(b[n].close-b[n-3].close)
        val prior = abs(b[n-3].close-b[n-6].close)
        val weak = recent < prior*0.6
        val path = (n-19..n).sumOf { abs(b[it].close-b[it-1].close) }
        val efficiency = if(path>0) abs(c.close-b[n-20].close)/path else 0.0
        val regime = if (efficiency >= 0.42 && trend != 0) "اتجاهي" else if(efficiency <= 0.22) "عرضي" else "انتقالي"
        val score = when {
            up -> 0.75
            down -> -0.75
            sweep == "سحب سيولة أعلى" -> -0.55
            sweep == "سحب سيولة أسفل" -> 0.55
            else -> trend*0.35
        }
        return StructureContext(regime,event,sweep,fvg,zone,weak,
            if(score>0) "UP" else if(score<0) "DOWN" else null,score)
    }
}

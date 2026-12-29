package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal data class M1PatternVote(
    val direction: String,
    val score: Int,
    val name: String,
    val reason: String
)

internal data class M1FalseBreakoutAssessment(
    val direction: String,
    val score: Int,
    val label: String,
    val reason: String
)

/**
 * The two and only two price-action setups in the live engine.
 * Calculations use image-derived candles; completed candles define structure,
 * while the currently forming candle is only an entry confirmation.
 */
internal object M1SequenceStructureAnalyzer {

    /**
     * Trend pullback continuation:
     * EMA 9 > EMA 21 > EMA 34 (or the reverse), directional EMA21 slope,
     * a recent impulse, a pullback into the EMA21 area, then an M1 candle
     * resuming the direction without excessive extension.
     */
    fun trendContinuation(
        history: List<VisualCandle>,
        trigger: VisualCandle,
        direction: String
    ): M1PatternVote? {
        if (history.size < 35 || direction !in setOf("UP", "DOWN") ||
            !history.all(::valid) || !valid(trigger)
        ) return null

        val atr = atr(history).coerceAtLeast(1e-9)
        val closes = history.map { it.close }
        val e9 = ema(closes, 9)
        val e21 = ema(closes, 21)
        val e34 = ema(closes, 34)
        val slope21 = e21.last() - e21[(e21.lastIndex - 4).coerceAtLeast(0)]
        val recentMove = history.last().close - history[history.lastIndex - 6].close
        val pullback = history.takeLast(6).any {
            it.low <= e21.last() + atr * 0.42 && it.high >= e21.last() - atr * 0.42
        }
        val body = bodyRatio(trigger)
        val closePosition = closePosition(trigger)
        val distanceFromMean = abs(trigger.close - e21.last()) / atr
        val triggerRangeAtr = (trigger.high - trigger.low) / atr
        // Professional location filter: do not chase a continuation directly
        // into a nearby, already-confirmed opposing swing/liquidity level.
        val liquidityRoomAtr = roomToNextLiquidityAtr(history, trigger.close, direction, atr)
        val hasRoomToObstacle = liquidityRoomAtr == null || liquidityRoomAtr >= 0.35
        val triggerRangeIsTradable = triggerRangeAtr in 0.18..1.80

        val up = direction == "UP" &&
            e9.last() > e21.last() && e21.last() > e34.last() &&
            slope21 > atr * 0.018 && recentMove > atr * 0.35 &&
            pullback && trigger.close > trigger.open &&
            trigger.close > e9.last() && body >= 0.24 &&
            closePosition >= 0.66 && distanceFromMean <= 1.8 &&
            triggerRangeIsTradable && hasRoomToObstacle
        val down = direction == "DOWN" &&
            e9.last() < e21.last() && e21.last() < e34.last() &&
            slope21 < -atr * 0.018 && recentMove < -atr * 0.35 &&
            pullback && trigger.close < trigger.open &&
            trigger.close < e9.last() && body >= 0.24 &&
            closePosition <= 0.34 && distanceFromMean <= 1.8 &&
            triggerRangeIsTradable && hasRoomToObstacle
        if (!up && !down) return null

        val directionalClose = if (up) closePosition else 1.0 - closePosition
        val score = (82.0 + body * 7.0 + directionalClose * 5.0 +
            (abs(slope21) / atr).coerceIn(0.0, 0.8) * 5.0)
            .roundToInt().coerceIn(82, 96)
        return M1PatternVote(
            direction = direction,
            score = score,
            name = "M1 Trend Pullback Continuation",
            reason = "ترتيب EMA9/21/34 وميل EMA21 يؤكدان الاتجاه؛ عاد السعر إلى منطقة EMA21 ثم استأنف الحركة بإغلاق M1 قوي. اجتاز الدخول فحص امتداد الشمعة وممر السيولة/القمة أو القاع المعاكس، لتجنب مطاردة الحركة قرب عائق سعري."
        )
    }

    /**
     * Failed breakout reversal:
     * the last completed candle trades beyond the prior 20-bar high/low,
     * closes back inside the range and leaves a rejection wick.
     * The router requires the next forming M1 candle to confirm follow-through.
     */
    fun falseBreakoutFilter(history: List<VisualCandle>): M1FalseBreakoutAssessment? {
        if (history.size < 22 || !history.all(::valid)) return null
        val last = history.last()
        val prior = history.dropLast(1).takeLast(20)
        val priorHigh = prior.maxOf { it.high }
        val priorLow = prior.minOf { it.low }
        val atr = atr(history).coerceAtLeast(1e-9)
        val range = (last.high - last.low).coerceAtLeast(1e-9)
        val upperWick = (last.high - max(last.open, last.close)) / range
        val lowerWick = (min(last.open, last.close) - last.low) / range

        val failedUp = last.high > priorHigh + atr * 0.04 &&
            last.close < priorHigh && upperWick >= 0.25 &&
            (last.close < last.open || upperWick >= 0.38)
        val failedDown = last.low < priorLow - atr * 0.04 &&
            last.close > priorLow && lowerWick >= 0.25 &&
            (last.close > last.open || lowerWick >= 0.38)
        if (failedUp == failedDown) return null

        val direction = if (failedUp) "DOWN" else "UP"
        val wick = if (failedUp) upperWick else lowerWick
        val penetration = if (failedUp) {
            (last.high - priorHigh) / atr
        } else {
            (priorLow - last.low) / atr
        }
        val reversedBody = if (failedUp) last.close < last.open else last.close > last.open
        val score = (74.0 + penetration.coerceIn(0.0, 1.2) * 8.0 +
            wick.coerceIn(0.0, 1.0) * 18.0 + (if (reversedBody) 5.0 else 0.0))
            .roundToInt().coerceIn(74, 96)
        val label = if (failedUp) {
            "اختراق صاعد كاذب؛ عاد إغلاق الشمعة المغلقة أسفل قمة النطاق"
        } else {
            "اختراق هابط كاذب؛ عاد إغلاق الشمعة المغلقة أعلى قاع النطاق"
        }
        return M1FalseBreakoutAssessment(
            direction = direction,
            score = score,
            label = label,
            reason = "فشل تجاوز حد آخر 20 شمعة مغلقة، وعاد الإغلاق داخل النطاق مع ظل رفض واضح."
        )
    }

    /**
     * Distance in ATR units to the nearest confirmed opposing swing.
     * A pivot is only considered after two candles have formed on its right,
     * preventing use of an unconfirmed turning point.
     *
     * Returns null when no opposing liquidity level is visible ahead.
     */
    internal fun roomToNextLiquidityAtr(
        history: List<VisualCandle>,
        entryPrice: Double,
        direction: String,
        atr: Double
    ): Double? {
        if (history.size < 7 || !entryPrice.isFinite() || !atr.isFinite() ||
            atr <= 1e-9 || direction !in setOf("UP", "DOWN") ||
            !history.all(::valid)
        ) return null

        val start = (history.lastIndex - 28).coerceAtLeast(2)
        val end = history.lastIndex - 2
        if (start > end) return null

        val levels = (start..end).mapNotNull { index ->
            val pivot = history[index]
            val neighbours = (index - 2..index + 2).filter { it != index }
            val pivotHigh = neighbours.all { pivot.high > history[it].high }
            val pivotLow = neighbours.all { pivot.low < history[it].low }
            when {
                direction == "UP" && pivotHigh && pivot.high > entryPrice -> pivot.high
                direction == "DOWN" && pivotLow && pivot.low < entryPrice -> pivot.low
                else -> null
            }
        }
        val nearest = when (direction) {
            "UP" -> levels.minOrNull()
            "DOWN" -> levels.maxOrNull()
            else -> null
        } ?: return null
        return abs(nearest - entryPrice) / atr
    }

    private fun atr(bars: List<VisualCandle>): Double {
        val ranges = bars.mapIndexed { index, candle ->
            if (index == 0) candle.high - candle.low
            else max(
                candle.high - candle.low,
                max(
                    abs(candle.high - bars[index - 1].close),
                    abs(candle.low - bars[index - 1].close)
                )
            )
        }
        return ranges.takeLast(14).average()
    }

    private fun ema(values: List<Double>, period: Int): List<Double> {
        val alpha = 2.0 / (period + 1.0)
        val out = ArrayList<Double>(values.size)
        var current = values.first()
        out.add(current)
        for (index in 1 until values.size) {
            current = values[index] * alpha + current * (1.0 - alpha)
            out.add(current)
        }
        return out
    }

    private fun bodyRatio(c: VisualCandle): Double =
        abs(c.close - c.open) / (c.high - c.low).coerceAtLeast(1e-9)

    private fun closePosition(c: VisualCandle): Double =
        ((c.close - c.low) / (c.high - c.low).coerceAtLeast(1e-9)).coerceIn(0.0, 1.0)

    private fun valid(c: VisualCandle): Boolean =
        c.open.isFinite() && c.high.isFinite() && c.low.isFinite() && c.close.isFinite() &&
            c.high > c.low && c.high >= max(c.open, c.close) && c.low <= min(c.open, c.close)
}

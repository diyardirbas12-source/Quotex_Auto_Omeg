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
 * Price-action specialists used by the M1 router.
 *
 * Inputs are image-derived OHLC only. Completed history is used for sequences,
 * swing structure and failed-break detection; the still-forming candle is used
 * only as the final continuation trigger.
 */
internal object M1SequenceStructureAnalyzer {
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

        val up = direction == "UP" &&
            e9.last() > e21.last() && e21.last() > e34.last() &&
            slope21 > atr * 0.018 && recentMove > atr * 0.35 &&
            pullback && trigger.close > trigger.open &&
            trigger.close > e9.last() && body >= 0.24 &&
            closePosition >= 0.66 && distanceFromMean <= 2.2
        val down = direction == "DOWN" &&
            e9.last() < e21.last() && e21.last() < e34.last() &&
            slope21 < -atr * 0.018 && recentMove < -atr * 0.35 &&
            pullback && trigger.close < trigger.open &&
            trigger.close < e9.last() && body >= 0.24 &&
            closePosition <= 0.34 && distanceFromMean <= 2.2
        if (!up && !down) return null

        val directionalClose = if (up) closePosition else 1.0 - closePosition
        val score = (82.0 + body * 7.0 + directionalClose * 5.0 +
            (abs(slope21) / atr).coerceIn(0.0, 0.8) * 5.0)
            .roundToInt().coerceIn(82, 96)
        return M1PatternVote(
            direction = direction,
            score = score,
            name = "M1 Trend Continuation",
            reason = "ترتيب EMA9/21/34 وميل EMA21 يؤكدان الاتجاه؛ حدثت إعادة اختبار للمتوسط ثم استئناف بإغلاق M1 قوي دون مطاردة امتداد سعري مفرط."
        )
    }

    fun candleSequence(
        history: List<VisualCandle>,
        trigger: VisualCandle,
        direction: String
    ): M1PatternVote? {
        if (history.size < 8 || direction !in setOf("UP", "DOWN") ||
            !history.all(::valid) || !valid(trigger)
        ) return null

        val sequence = history.takeLast(4)
        val atr = atr(history).coerceAtLeast(1e-9)
        val upCount = sequence.count { it.close > it.open }
        val downCount = sequence.count { it.close < it.open }
        val higherLows = (1 until sequence.size).count {
            sequence[it].low >= sequence[it - 1].low - atr * 0.10
        }
        val lowerHighs = (1 until sequence.size).count {
            sequence[it].high <= sequence[it - 1].high + atr * 0.10
        }
        val upwardProgress = sequence.last().close - sequence.first().close
        val downwardProgress = sequence.first().close - sequence.last().close
        val body = bodyRatio(trigger)
        val closePosition = closePosition(trigger)

        val up = direction == "UP" && upCount >= 3 && higherLows >= 2 &&
            upwardProgress >= atr * 0.28 && trigger.close > trigger.open &&
            trigger.close > sequence.last().high && body >= 0.22 &&
            closePosition >= 0.66
        val down = direction == "DOWN" && downCount >= 3 && lowerHighs >= 2 &&
            downwardProgress >= atr * 0.28 && trigger.close < trigger.open &&
            trigger.close < sequence.last().low && body >= 0.22 &&
            closePosition <= 0.34
        if (!up && !down) return null

        val progress = if (up) upwardProgress else downwardProgress
        val quality = if (up) closePosition else 1.0 - closePosition
        val score = (82.0 + body * 7.0 + quality * 5.0 +
            (progress / atr / 2.0).coerceIn(0.0, 0.8) * 5.0)
            .roundToInt().coerceIn(82, 96)
        return M1PatternVote(
            direction = direction,
            score = score,
            name = "Candle Sequence Analysis",
            reason = "تسلسل أربع شموع مغلقة يُظهر تقدماً واتساقاً في القمم/القيعان، ثم تجاوزت شمعة M1 الجارية حد التسلسل بإغلاق اتجاهي قوي."
        )
    }

    /**
     * Confirms a failed break using the last completed candle against the prior
     * 20-bar range. An unfinished candle never triggers this safety filter.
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
            "اختراق صاعد كاذب؛ إغلاق الشمعة المغلقة عاد أسفل قمة النطاق"
        } else {
            "اختراق هابط كاذب؛ إغلاق الشمعة المغلقة عاد أعلى قاع النطاق"
        }
        return M1FalseBreakoutAssessment(
            direction = direction,
            score = score,
            label = label,
            reason = "فشل تجاوز حد آخر 20 شمعة مغلقة، وعاد الإغلاق داخل النطاق مع ظل رفض واضح؛ درجة قوة الدليل=$score/100."
        )
    }

    /**
     * Uses MarketStructure's confirmed two-sided pivots on closed M1 bars only.
     * CHoCH is a structure-shift vote, not an ordinary momentum continuation.
     */
    fun changeOfCharacter(history: List<VisualCandle>): M1PatternVote? {
        val structure = MarketStructure.evaluate(history)
        val direction = when (structure.event) {
            "CHoCH UP" -> "UP"
            "CHoCH DOWN" -> "DOWN"
            else -> return null
        }
        val score = (82.0 + abs(structure.score) * 12.0).roundToInt().coerceIn(82, 96)
        return M1PatternVote(
            direction = direction,
            score = score,
            name = "Change of Character (CHoCH)",
            reason = "كُسر آخر مستوى هيكلي مؤكد في اتجاه معاكس للبنية السابقة؛ الإشارة مبنية على شموع M1 مغلقة ونقاط ارتكاز مؤكدة."
        )
    }

    private fun atr(bars: List<VisualCandle>): Double {
        val ranges = bars.mapIndexed { index, candle ->
            if (index == 0) candle.high - candle.low
            else max(candle.high - candle.low,
                max(abs(candle.high - bars[index - 1].close), abs(candle.low - bars[index - 1].close)))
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

package com.freeanalyzer.app

import kotlin.math.abs

data class Candle(val time: Long, val open: Double, val high: Double, val low: Double, val close: Double)

data class AnalysisResult(
    val direction: String,
    val reason: String,
    val upVotes: Int,
    val downVotes: Int,
    val rsi: Double,
    val ema9: Double,
    val ema21: Double,
    val macdLine: Double,
    val macdSignal: Double,
    val macdHistogram: Double,
    val lastClose: Double,
    val lastTime: Long,
    val candleCount: Int
)

/** Deterministic indicator rules. No ML model, training stage, API, or network access. */
object MarketAnalyzer {
    fun rsi(values: List<Double>, period: Int = 14): Double {
        require(period > 0 && values.size > period) { "بيانات غير كافية لحساب RSI." }
        var gain = 0.0
        var loss = 0.0
        for (i in 1..period) {
            val change = values[i] - values[i - 1]
            gain += maxOf(change, 0.0) / period
            loss += maxOf(-change, 0.0) / period
        }
        for (i in (period + 1) until values.size) {
            val change = values[i] - values[i - 1]
            gain = (gain * (period - 1) + maxOf(change, 0.0)) / period
            loss = (loss * (period - 1) + maxOf(-change, 0.0)) / period
        }
        return when {
            gain == 0.0 && loss == 0.0 -> 50.0
            loss == 0.0 -> 100.0
            gain == 0.0 -> 0.0
            else -> 100.0 - 100.0 / (1.0 + gain / loss)
        }
    }

    fun ema(values: List<Double>, period: Int): Double {
        require(period > 0 && values.isNotEmpty()) { "بيانات EMA غير صالحة." }
        val alpha = 2.0 / (period + 1.0)
        var current = values.first()
        for (i in 1 until values.size) current += alpha * (values[i] - current)
        return current
    }

    fun analyze(input: List<Candle>, nowEpochSeconds: Long = System.currentTimeMillis() / 1000L): AnalysisResult {
        require(input.size >= 60) { "يلزم 60 شمعة دقيقة مغلقة على الأقل." }
        val bars = input.sortedBy { it.time }
        require(bars.zipWithNext().all { (a, b) -> b.time - a.time == 60L }) {
            "توجد فجوة أو تكرار في تسلسل الدقائق. استورد شموع M1 متصلة."
        }
        require(bars.all {
            it.time > 0 && it.open.isFinite() && it.high.isFinite() && it.low.isFinite() && it.close.isFinite() &&
                it.open > 0.0 && it.high > 0.0 && it.low > 0.0 && it.close > 0.0 &&
                it.high >= maxOf(it.open, it.close, it.low) && it.low <= minOf(it.open, it.close, it.high)
        }) { "ملف OHLC يحتوي قيماً غير صحيحة." }

        val last = bars.last()
        require(last.time + 60L <= nowEpochSeconds) { "الشمعة الأخيرة لم تغلق بعد؛ انتظر إغلاقها ثم أعد التحليل." }

        val closes = bars.map { it.close }
        val ema9Values = emaSeries(closes, 9)
        val ema21Values = emaSeries(closes, 21)
        val macd = macdSeries(closes)
        val rsiValue = rsi(closes, 14)
        val ema9Value = ema9Values.last()
        val ema21Value = ema21Values.last()
        val previousEma21 = ema21Values[ema21Values.lastIndex - 4]
        val histogram = macd.histogram.last()
        val previousHistogram = macd.histogram[macd.histogram.lastIndex - 1]

        var up = 0
        var down = 0
        if (ema9Value > ema21Value) up++ else if (ema9Value < ema21Value) down++
        if (ema21Value > previousEma21) up++ else if (ema21Value < previousEma21) down++
        if (rsiValue in 52.0..68.0) up++ else if (rsiValue in 32.0..48.0) down++
        if (histogram > 0.0 && histogram > previousHistogram) up++
        else if (histogram < 0.0 && histogram < previousHistogram) down++
        if (last.close > ema21Value) up++ else if (last.close < ema21Value) down++

        val range = last.high - last.low
        val bodyRatio = if (range > 0.0) abs(last.close - last.open) / range else 0.0
        if (bodyRatio >= 0.25 && last.close > last.open) up++
        else if (bodyRatio >= 0.25 && last.close < last.open) down++

        val direction: String
        val reason: String
        when {
            rsiValue >= 70.0 || rsiValue <= 30.0 -> {
                direction = "WAIT"
                reason = "RSI في منطقة تشبع؛ تجنب الدخول المتأخر."
            }
            up >= 4 && up - down >= 3 -> {
                direction = "UP"
                reason = "توافق صاعد بين EMA وRSI وMACD وإغلاق الشمعة."
            }
            down >= 4 && down - up >= 3 -> {
                direction = "DOWN"
                reason = "توافق هابط بين EMA وRSI وMACD وإغلاق الشمعة."
            }
            else -> {
                direction = "WAIT"
                reason = "المؤشرات غير متوافقة بما يكفي؛ لا توجد إشارة واضحة."
            }
        }

        return AnalysisResult(
            direction, reason, up, down, rsiValue, ema9Value, ema21Value,
            macd.line.last(), macd.signal.last(), histogram, last.close, last.time, bars.size
        )
    }

    private fun emaSeries(values: List<Double>, period: Int): List<Double> {
        val alpha = 2.0 / (period + 1.0)
        val out = ArrayList<Double>(values.size)
        var current = values.first()
        out.add(current)
        for (i in 1 until values.size) {
            current += alpha * (values[i] - current)
            out.add(current)
        }
        return out
    }

    private data class MacdSeries(val line: List<Double>, val signal: List<Double>, val histogram: List<Double>)

    private fun macdSeries(values: List<Double>): MacdSeries {
        val fast = emaSeries(values, 12)
        val slow = emaSeries(values, 26)
        val line = values.indices.map { fast[it] - slow[it] }
        val signal = emaSeries(line, 9)
        val histogram = line.indices.map { line[it] - signal[it] }
        return MacdSeries(line, signal, histogram)
    }
}

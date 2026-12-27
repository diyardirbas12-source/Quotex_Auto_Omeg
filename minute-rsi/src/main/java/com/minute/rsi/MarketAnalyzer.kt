package com.minute.rsi

data class Candle(val time: Long, val open: Double, val high: Double, val low: Double, val close: Double)

data class TechnicalResult(
    val direction: String, val reason: String, val upVotes: Int, val downVotes: Int,
    val rsi: Double, val ema9: Double, val ema21: Double, val macdHistogram: Double,
    val atr: Double, val support: Double, val resistance: Double,
    val lastClose: Double, val lastTime: Long
)

/** Deterministic rule-based M1 analysis, not a trained predictive model. */
object MarketAnalyzer {
    fun rsi(values: List<Double>, period: Int = 14): Double {
        require(period > 0 && values.size > period) { "بيانات غير كافية لحساب RSI" }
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
        require(period > 0 && values.isNotEmpty()) { "بيانات EMA غير صالحة" }
        val alpha = 2.0 / (period + 1.0)
        var value = values.first()
        for (i in 1 until values.size) value += alpha * (values[i] - value)
        return value
    }

    fun analyze(candles: List<Candle>, nowEpochSeconds: Long, marketOpen: Boolean? = null): TechnicalResult {
        require(candles.size >= 60) { "يلزم 60 شمعة مغلقة على الأقل قبل التحليل" }
        val bars = candles.sortedBy { it.time }
        require(bars.zipWithNext().all { (a, b) -> b.time - a.time == 60L }) {
            "توجد فجوة زمنية بين الشموع؛ أوقف إصدار الإشارة"
        }
        require(bars.all {
            it.time > 0 && it.open.isFinite() && it.high.isFinite() && it.low.isFinite() && it.close.isFinite() &&
            it.open > 0 && it.high > 0 && it.low > 0 && it.close > 0 &&
            it.high >= maxOf(it.open, it.close, it.low) &&
            it.low <= minOf(it.open, it.close, it.high)
        }) { "بيانات OHLC غير سليمة" }

        val last = bars.last()
        require(last.time + 60L <= nowEpochSeconds) { "الشمعة الأخيرة لم تغلق بعد" }
        require(nowEpochSeconds - (last.time + 60L) <= 120L) {
            "آخر شمعة قديمة؛ لا تستخدم بيانات متأخرة"
        }

        val closes = bars.map { it.close }
        val ema9Series = emaSeries(closes, 9)
        val ema21Series = emaSeries(closes, 21)
        val ema9 = ema9Series.last()
        val ema21 = ema21Series.last()
        val rsiValue = rsi(closes, 14)
        val hist = macdHistogram(closes)
        val previousHist = macdHistogram(closes.dropLast(1))
        val atrValue = atr(bars, 14)
        val previousEma21 = ema21Series[ema21Series.lastIndex - 4]

        var up = 0
        var down = 0
        if (ema9 > ema21) up++ else if (ema9 < ema21) down++
        if (ema21 > previousEma21) up++ else if (ema21 < previousEma21) down++
        if (rsiValue in 52.0..68.0) up++ else if (rsiValue in 32.0..48.0) down++
        if (hist > 0.0 && hist > previousHist) up++
        else if (hist < 0.0 && hist < previousHist) down++

        val body = kotlin.math.abs(last.close - last.open)
        val range = last.high - last.low
        val bodyRatio = if (range > 0.0) body / range else 0.0
        if (bodyRatio >= 0.25 && last.close > last.open) up++
        else if (bodyRatio >= 0.25 && last.close < last.open) down++
        if (last.close > ema21) up++ else if (last.close < ema21) down++

        val rangeToAtr = if (atrValue > 0.0) range / atrValue else 0.0
        val distanceToEma = if (atrValue > 0.0) kotlin.math.abs(last.close - ema21) / atrValue else 0.0

        val direction: String
        val reason: String
        when {
            marketOpen == false -> {
                direction = "WAIT"
                reason = "الزوج مغلق بحسب حالة المصدر."
            }
            atrValue <= 0.0 -> {
                direction = "WAIT"
                reason = "التذبذب غير كافٍ للحساب."
            }
            rangeToAtr > 2.2 -> {
                direction = "WAIT"
                reason = "الشمعة الأخيرة واسعة بصورة غير طبيعية مقارنة بمتوسط الحركة."
            }
            distanceToEma > 1.35 -> {
                direction = "WAIT"
                reason = "السعر ممتد بعيدًا عن EMA 21؛ تجنّب مطاردة الحركة."
            }
            rsiValue >= 70.0 || rsiValue <= 30.0 -> {
                direction = "WAIT"
                reason = "RSI في منطقة تطرف؛ لا توجد إشارة دخول محافظة."
            }
            up >= 4 && up - down >= 3 -> {
                direction = "UP"
                reason = "توافق صاعد بين الاتجاه والزخم وRSI والشمعة المغلقة."
            }
            down >= 4 && down - up >= 3 -> {
                direction = "DOWN"
                reason = "توافق هابط بين الاتجاه والزخم وRSI والشمعة المغلقة."
            }
            else -> {
                direction = "WAIT"
                reason = "التوافق بين المؤشرات غير كافٍ؛ لا توجد أفضلية واضحة."
            }
        }

        val recent = bars.takeLast(20)
        return TechnicalResult(
            direction, reason, up, down, rsiValue, ema9, ema21, hist, atrValue,
            recent.minOf { it.low }, recent.maxOf { it.high }, last.close, last.time
        )
    }

    private fun emaSeries(values: List<Double>, period: Int): List<Double> {
        val alpha = 2.0 / (period + 1.0)
        val out = ArrayList<Double>(values.size)
        var value = values.first()
        out.add(value)
        for (i in 1 until values.size) {
            value += alpha * (values[i] - value)
            out.add(value)
        }
        return out
    }

    private fun macdHistogram(values: List<Double>): Double {
        val fast = emaSeries(values, 12)
        val slow = emaSeries(values, 26)
        val macd = values.indices.map { fast[it] - slow[it] }
        val signal = emaSeries(macd, 9)
        return macd.last() - signal.last()
    }

    private fun atr(bars: List<Candle>, period: Int): Double {
        val trueRanges = (1 until bars.size).map { i ->
            val current = bars[i]
            val previousClose = bars[i - 1].close
            maxOf(
                current.high - current.low,
                kotlin.math.abs(current.high - previousClose),
                kotlin.math.abs(current.low - previousClose)
            )
        }
        if (trueRanges.size < period) return 0.0
        var value = trueRanges.take(period).average()
        for (i in period until trueRanges.size) {
            value = (value * (period - 1) + trueRanges[i]) / period
        }
        return value
    }
}

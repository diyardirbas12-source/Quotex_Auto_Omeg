package com.quotexauto.omega

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class StrategyResult(
    val signal: String,
    val strategyName: String,
    val reason: String,
    val strengthScore: Int
)

/**
 * The only enabled entry system: EMA trend + pullback + closed-candle breakout,
 * confirmed by RSI, MACD histogram and Wilder directional movement (ADX/DI).
 *
 * Prices are reconstructed from screen pixels and normalized to chart coordinates.
 * This is not a broker OHLC feed and the score is not a win probability.
 */
object StrategyEngine {
    const val TREND_PULLBACK = "EMA Trend-Pullback M1"

    private const val MIN_CANDLES = 50
    private const val RSI_PERIOD = 14
    private const val DMI_PERIOD = 14
    private const val MIN_ADX = 18.0

    private data class Dmi(
        val adx: Double,
        val plusDi: Double,
        val minusDi: Double,
        val atr: Double
    )

    fun evaluate(closes: List<Double>, candles: List<VisualCandle>): StrategyResult {
        if (closes.size < MIN_CANDLES) {
            return wait(
                "بيانات غير كافية: يلزم 50 شمعة مغلقة؛ المتوفر ${closes.size}.",
                0
            )
        }
        if (closes.any { !it.isFinite() } || candles.size < closes.size) {
            return wait("بيانات OHLC المرئية غير مكتملة؛ لا تُصدر إشارة قبل اكتمال الشموع.", 0)
        }

        val values = closes
        val bars = candles.takeLast(values.size)
        val dmi = calculateDmi(bars, DMI_PERIOD)
            ?: return wait("لا تكفي بيانات High/Low لحساب ADX وATR بصورة مستقرة.", 0)

        val ema9 = ema(values, 9)
        val ema21 = ema(values, 21)
        val ema50 = ema(values, 50)
        val rsi = rsiSeries(values, RSI_PERIOD)
        val histogram = macdHistogram(values)

        val last = values.lastIndex
        val previous = last - 1
        val current = bars[last]
        val prior = bars[previous]
        val currentRsi = rsi[last]
        val previousRsi = rsi[previous]
        val currentHist = histogram[last]
        val previousHist = histogram[previous]
        val atr = dmi.atr.coerceAtLeast(0.0001)
        val body = abs(current.close - current.open)

        val upTrend =
            ema9[last] > ema21[last] &&
            ema21[last] > ema50[last] &&
            ema21[last] > ema21[last - 3]

        val downTrend =
            ema9[last] < ema21[last] &&
            ema21[last] < ema50[last] &&
            ema21[last] < ema21[last - 3]

        // A valid pullback must approach EMA9 during the last five closed candles,
        // but must not structurally break EMA50.
        val pullbackStart = max(0, last - 5)
        val upPullback = (pullbackStart until last).any { index ->
            bars[index].low <= ema9[index] + atr * 0.25 &&
                bars[index].close >= ema50[index] - atr * 0.25
        } && prior.close <= ema9[previous] + atr * 0.35

        val downPullback = (pullbackStart until last).any { index ->
            bars[index].high >= ema9[index] - atr * 0.25 &&
                bars[index].close <= ema50[index] + atr * 0.25
        } && prior.close >= ema9[previous] - atr * 0.35

        // Require an actually closed confirmation candle to clear the preceding
        // candle's high/low. Ignore late entries already stretched away from EMA9.
        val upConfirmation =
            current.bullish &&
            current.close > ema9[last] &&
            current.close > prior.high &&
            body >= atr * 0.15 &&
            current.close - ema9[last] <= atr * 1.35

        val downConfirmation =
            !current.bullish &&
            current.close < ema9[last] &&
            current.close < prior.low &&
            body >= atr * 0.15 &&
            ema9[last] - current.close <= atr * 1.35

        val upMomentum =
            currentRsi in 50.0..67.0 &&
            currentRsi > previousRsi &&
            currentHist > 0.0 &&
            currentHist > previousHist

        val downMomentum =
            currentRsi in 33.0..50.0 &&
            currentRsi < previousRsi &&
            currentHist < 0.0 &&
            currentHist < previousHist

        val upDmi = dmi.adx >= MIN_ADX && dmi.plusDi > dmi.minusDi
        val downDmi = dmi.adx >= MIN_ADX && dmi.minusDi > dmi.plusDi

        val upSignal = upTrend && upPullback && upConfirmation && upMomentum && upDmi
        val downSignal = downTrend && downPullback && downConfirmation && downMomentum && downDmi

        val dmiText = String.format(
            Locale.US,
            "ADX %.1f | DI+ %.1f | DI- %.1f",
            dmi.adx,
            dmi.plusDi,
            dmi.minusDi
        )

        if (upSignal) {
            return StrategyResult(
                signal = "UP",
                strategyName = TREND_PULLBACK,
                reason = "UP: اتجاه صاعد + تصحيح EMA9 + إغلاق فوق قمة الشمعة السابقة + تأكيد RSI/MACD. $dmiText",
                strengthScore = signalStrength(dmi.adx, currentRsi, currentHist, previousHist, body, atr)
            )
        }
        if (downSignal) {
            return StrategyResult(
                signal = "DOWN",
                strategyName = TREND_PULLBACK,
                reason = "DOWN: اتجاه هابط + تصحيح EMA9 + إغلاق تحت قاع الشمعة السابقة + تأكيد RSI/MACD. $dmiText",
                strengthScore = signalStrength(dmi.adx, currentRsi, currentHist, previousHist, body, atr)
            )
        }

        val reason = when {
            !upTrend && !downTrend -> "ترتيب EMA9/21/50 أو ميل EMA21 لا يؤكد اتجاهًا واضحًا."
            dmi.adx < MIN_ADX -> "قوة الاتجاه ضعيفة: ADX أقل من ${MIN_ADX.toInt()}."
            upTrend && !upPullback -> "الاتجاه صاعد، لكن لم يكتمل تصحيح صالح باتجاه EMA9."
            downTrend && !downPullback -> "الاتجاه هابط، لكن لم يكتمل تصحيح صالح باتجاه EMA9."
            upTrend && !upConfirmation -> "التصحيح الصاعد موجود، لكن شمعة التأكيد لم تغلق فوق قمة السابقة أو أصبحت ممتدة."
            downTrend && !downConfirmation -> "التصحيح الهابط موجود، لكن شمعة التأكيد لم تغلق تحت قاع السابقة أو أصبحت ممتدة."
            upTrend && (!upMomentum || !upDmi) -> "الاتجاه الصاعد موجود، لكن RSI/MACD/DI لم تؤكد الصعود بعد."
            downTrend && (!downMomentum || !downDmi) -> "الاتجاه الهابط موجود، لكن RSI/MACD/DI لم تؤكد الهبوط بعد."
            else -> "لم تكتمل شروط الدخول في استراتيجية EMA Trend-Pullback."
        }

        val partialScore = partialConfluence(
            upTrend, downTrend, upPullback, downPullback,
            upConfirmation, downConfirmation, upMomentum, downMomentum,
            upDmi, downDmi
        )
        return StrategyResult(
            signal = "WAIT",
            strategyName = TREND_PULLBACK,
            reason = "$reason $dmiText",
            strengthScore = partialScore
        )
    }

    private fun signalStrength(
        adx: Double,
        rsi: Double,
        histogram: Double,
        previousHistogram: Double,
        body: Double,
        atr: Double
    ): Int {
        val adxPoints = ((adx - MIN_ADX).coerceIn(0.0, 25.0) * 0.45).toInt()
        val rsiPoints = if (rsi in 54.0..64.0 || rsi in 36.0..46.0) 7 else 3
        val macdPoints = if (abs(histogram) > abs(previousHistogram)) 7 else 3
        val candlePoints = if (body >= atr * 0.45) 6 else 3
        return (70 + adxPoints + rsiPoints + macdPoints + candlePoints).coerceIn(70, 95)
    }

    private fun partialConfluence(
        upTrend: Boolean,
        downTrend: Boolean,
        upPullback: Boolean,
        downPullback: Boolean,
        upConfirmation: Boolean,
        downConfirmation: Boolean,
        upMomentum: Boolean,
        downMomentum: Boolean,
        upDmi: Boolean,
        downDmi: Boolean
    ): Int {
        val up = listOf(upTrend, upPullback, upConfirmation, upMomentum, upDmi).count { it }
        val down = listOf(downTrend, downPullback, downConfirmation, downMomentum, downDmi).count { it }
        return max(up, down) * 12
    }

    private fun wait(reason: String, strength: Int) =
        StrategyResult("WAIT", TREND_PULLBACK, reason, strength)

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

    private fun rsiSeries(values: List<Double>, period: Int): List<Double> {
        val result = MutableList(values.size) { 50.0 }
        if (values.size <= period) return result
        var gain = 0.0
        var loss = 0.0
        for (index in 1..period) {
            val change = values[index] - values[index - 1]
            if (change >= 0.0) gain += change else loss -= change
        }
        var averageGain = gain / period
        var averageLoss = loss / period
        result[period] = rsiValue(averageGain, averageLoss)
        for (index in (period + 1) until values.size) {
            val change = values[index] - values[index - 1]
            averageGain = (averageGain * (period - 1) + max(0.0, change)) / period
            averageLoss = (averageLoss * (period - 1) + max(0.0, -change)) / period
            result[index] = rsiValue(averageGain, averageLoss)
        }
        for (index in 0 until period) result[index] = result[period]
        return result
    }

    private fun rsiValue(gain: Double, loss: Double): Double = when {
        loss == 0.0 && gain == 0.0 -> 50.0
        loss == 0.0 -> 100.0
        gain == 0.0 -> 0.0
        else -> 100.0 - 100.0 / (1.0 + gain / loss)
    }

    private fun macdHistogram(values: List<Double>): List<Double> {
        val fast = ema(values, 12)
        val slow = ema(values, 26)
        val line = fast.indices.map { fast[it] - slow[it] }
        val signal = ema(line, 9)
        return line.indices.map { line[it] - signal[it] }
    }

    private fun calculateDmi(candles: List<VisualCandle>, period: Int): Dmi? {
        if (candles.size < period * 2 + 1) return null

        val trueRange = ArrayList<Double>(candles.size - 1)
        val plusDm = ArrayList<Double>(candles.size - 1)
        val minusDm = ArrayList<Double>(candles.size - 1)

        for (index in 1 until candles.size) {
            val previous = candles[index - 1]
            val current = candles[index]
            val upwardMove = current.high - previous.high
            val downwardMove = previous.low - current.low
            trueRange.add(
                max(
                    current.high - current.low,
                    max(abs(current.high - previous.close), abs(current.low - previous.close))
                )
            )
            plusDm.add(if (upwardMove > downwardMove && upwardMove > 0.0) upwardMove else 0.0)
            minusDm.add(if (downwardMove > upwardMove && downwardMove > 0.0) downwardMove else 0.0)
        }

        var smoothedTr = trueRange.take(period).sum()
        var smoothedPlus = plusDm.take(period).sum()
        var smoothedMinus = minusDm.take(period).sum()

        fun plusDi(): Double = if (smoothedTr > 0.0) 100.0 * smoothedPlus / smoothedTr else 0.0
        fun minusDi(): Double = if (smoothedTr > 0.0) 100.0 * smoothedMinus / smoothedTr else 0.0
        fun dx(): Double {
            val total = plusDi() + minusDi()
            return if (total > 0.0) 100.0 * abs(plusDi() - minusDi()) / total else 0.0
        }

        val dxValues = mutableListOf(dx())
        for (index in period until trueRange.size) {
            smoothedTr = smoothedTr - smoothedTr / period + trueRange[index]
            smoothedPlus = smoothedPlus - smoothedPlus / period + plusDm[index]
            smoothedMinus = smoothedMinus - smoothedMinus / period + minusDm[index]
            dxValues.add(dx())
        }
        if (dxValues.size < period) return null

        var adx = dxValues.take(period).average()
        for (index in period until dxValues.size) {
            adx = (adx * (period - 1) + dxValues[index]) / period
        }

        return Dmi(
            adx = adx,
            plusDi = plusDi(),
            minusDi = minusDi(),
            atr = smoothedTr / period
        )
    }
}

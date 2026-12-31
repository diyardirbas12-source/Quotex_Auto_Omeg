package com.quotexauto.omega

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * One-candle directional forecast. Its score is technical directional strength,
 * never a probability of profit or an instruction to place a trade.
 */
data class CandleForecast(
    val direction: String,
    val strength: Int,
    val grade: String,
    val marketRegime: String,
    val explanation: String
)

data class CandleForecastStats(
    val resolved: Int,
    val wins: Int,
    val draws: Int,
    val accuracyPercent: Double
) {
    fun displayText(): String = if (resolved == 0) {
        "لا توجد نتائج توقعات محسومة لهذا الزوج بعد"
    } else {
        String.format(
            Locale.US,
            "آخر %d توقعًا: دقة اتجاه تاريخية %.1f%% (%d/%d)؛ تعادلات %d",
            resolved, accuracyPercent, wins, resolved, draws
        )
    }
}

/**
 * Always produces UP or DOWN after sufficient valid M1 history, including when
 * none of the ten entry strategies has a qualified setup. Entry qualification
 * remains separate: this forecast must never be treated as an automatic trade.
 */
object EveryCandleForecastEngine {
    const val MIN_CLOSED_CANDLES = 40

    fun predict(
        closedCandles: List<VisualCandle>,
        formingCandle: VisualCandle?
    ): CandleForecast? {
        if (closedCandles.size < MIN_CLOSED_CANDLES || formingCandle == null) return null
        val closed = closedCandles.takeLast(80)
        if (closed.any { !valid(it) } ||
            closed.zipWithNext().any { it.first.x >= it.second.x } ||
            !valid(formingCandle) ||
            formingCandle.x <= closed.last().x
        ) return null

        val closes = closed.map { it.close } + formingCandle.close
        val trueRanges = closed.mapIndexed { index, candle ->
            if (index == 0) candle.high - candle.low
            else max(
                candle.high - candle.low,
                max(
                    abs(candle.high - closed[index - 1].close),
                    abs(candle.low - closed[index - 1].close)
                )
            )
        }
        val atr = trueRanges.takeLast(14).average()
        if (!atr.isFinite() || atr <= 1e-10) return null

        val ema8 = ema(closes, 8)
        val ema21 = ema(closes, 21)
        val ema34 = ema(closes, 34)
        val last = closes.lastIndex
        val slopeIndex = (last - 3).coerceAtLeast(0)
        val trend = tanh(
            (ema8[last] - ema21[last]) / atr * 1.35 +
                (ema21[last] - ema34[last]) / atr * 0.70 +
                (ema21[last] - ema21[slopeIndex]) / atr * 2.0
        ).coerceIn(-1.0, 1.0)

        val ret3 = (closes[last] - closes[(last - 3).coerceAtLeast(0)]) / atr
        val ret6 = (closes[last] - closes[(last - 6).coerceAtLeast(0)]) / atr
        val momentum = tanh(ret3 * 0.90 + ret6 * 0.40).coerceIn(-1.0, 1.0)

        val structureStart = (last - 8).coerceAtLeast(0)
        val drift = closes[last] - closes[structureStart]
        val path = (structureStart + 1..last)
            .sumOf { index -> abs(closes[index] - closes[index - 1]) }
            .coerceAtLeast(1e-10)
        val efficiency = (abs(drift) / path).coerceIn(0.0, 1.0)
        val structure = (if (drift >= 0.0) 1.0 else -1.0) * efficiency

        val liveRange = (formingCandle.high - formingCandle.low).coerceAtLeast(1e-10)
        val liveBody = formingCandle.close - formingCandle.open
        val liveBodyRatio = (abs(liveBody) / liveRange).coerceIn(0.0, 1.0)
        val closePosition = ((formingCandle.close - formingCandle.low) / liveRange).coerceIn(0.0, 1.0)
        val liveDirection = if (liveBody >= 0.0) 1.0 else -1.0
        val directionalClose = if (liveDirection > 0) closePosition else 1.0 - closePosition
        val livePressure = liveDirection *
            tanh(abs(liveBody) / atr * 1.25) *
            (0.30 + 0.70 * directionalClose) *
            (0.45 + 0.55 * liveBodyRatio)

        val meanWindow = closes.takeLast(20)
        val mean = meanWindow.average()
        val variance = meanWindow.sumOf { (it - mean) * (it - mean) } / meanWindow.size
        val standardDeviation = sqrt(variance).coerceAtLeast(atr * 0.18)
        val zScore = ((closes.last() - mean) / standardDeviation).coerceIn(-3.0, 3.0)
        val rsi = rsi(closes)
        val meanReversion = tanh(-zScore * 0.65 + (50.0 - rsi) / 55.0 * 0.35)

        val regime = AutoAdaptiveTenMarketClassifier.classify(closed, formingCandle).regime
        val weights = when (regime) {
            AutoAdaptiveTenRegime.RANGE -> doubleArrayOf(0.10, 0.10, 0.10, 0.22, 0.48)
            AutoAdaptiveTenRegime.UPTREND,
            AutoAdaptiveTenRegime.DOWNTREND -> doubleArrayOf(0.34, 0.26, 0.17, 0.23, 0.0)
            AutoAdaptiveTenRegime.STRONG_MOMENTUM -> doubleArrayOf(0.25, 0.31, 0.16, 0.28, 0.0)
            AutoAdaptiveTenRegime.TRUE_BREAKOUT,
            AutoAdaptiveTenRegime.FALSE_BREAKOUT -> doubleArrayOf(0.16, 0.28, 0.14, 0.42, 0.0)
            AutoAdaptiveTenRegime.COMPRESSION -> doubleArrayOf(0.18, 0.20, 0.14, 0.26, 0.22)
            else -> doubleArrayOf(0.22, 0.20, 0.16, 0.24, 0.18)
        }
        val rawScore = (
            trend * weights[0] +
                momentum * weights[1] +
                structure * weights[2] +
                livePressure * weights[3] +
                meanReversion * weights[4]
            ).coerceIn(-1.0, 1.0)

        val direction = when {
            rawScore > 0.025 -> "UP"
            rawScore < -0.025 -> "DOWN"
            abs(momentum) > 0.025 -> if (momentum > 0.0) "UP" else "DOWN"
            abs(livePressure) > 0.025 -> if (livePressure > 0.0) "UP" else "DOWN"
            formingCandle.close >= formingCandle.open -> "UP"
            else -> "DOWN"
        }
        var strength = (abs(rawScore) * 100.0).toInt().coerceIn(0, 100)
        if (regime == AutoAdaptiveTenRegime.ABNORMAL_VOLATILITY) {
            strength = min(strength, 24)
        }
        val grade = when {
            strength >= 50 -> "قوي نسبيًا"
            strength >= 25 -> "متوسط"
            else -> "ضعيف"
        }
        val explanation = String.format(
            Locale.US,
            "توقع %s من محرك اتجاه مستقل؛ نظام السوق %s؛ قوة اتجاه %d/100؛ EMA %.2f، زخم %.2f، بنية %.2f، ضغط الشمعة %.2f، ارتداد %.2f. هذه درجة فنية وليست احتمال نجاح.",
            if (direction == "UP") "صعود" else "هبوط",
            regime.label, strength, trend, momentum, structure, livePressure, meanReversion
        )
        return CandleForecast(direction, strength, grade, regime.label, explanation)
    }

    private fun ema(values: List<Double>, period: Int): List<Double> {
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

    private fun rsi(values: List<Double>): Double {
        val changes = values.takeLast(15).zipWithNext { a, b -> b - a }
        if (changes.isEmpty()) return 50.0
        val gains = changes.filter { it > 0.0 }.sum() / changes.size
        val losses = changes.filter { it < 0.0 }.sumOf { abs(it) } / changes.size
        if (losses <= 1e-12) return if (gains <= 1e-12) 50.0 else 100.0
        val relativeStrength = gains / losses
        return (100.0 - 100.0 / (1.0 + relativeStrength)).coerceIn(0.0, 100.0)
    }

    private fun valid(candle: VisualCandle): Boolean =
        candle.open.isFinite() && candle.high.isFinite() &&
            candle.low.isFinite() && candle.close.isFinite() &&
            candle.high > candle.low &&
            candle.high >= max(candle.open, candle.close) &&
            candle.low <= min(candle.open, candle.close)
}

/** Holds one locked forecast for one target M1 candle and one pair. */
class MinuteForecastLatch {
    private var activePair = ""
    private var targetIntervalId = Long.MIN_VALUE
    private var lockedForecast: CandleForecast? = null

    @Synchronized
    fun lock(pair: String, targetId: Long, forecast: CandleForecast): Boolean {
        val key = pair.trim().uppercase(Locale.ROOT)
        if (key.isBlank() || targetId <= 0L) return false
        if (key == activePair && targetId <= targetIntervalId) return false
        activePair = key
        targetIntervalId = targetId
        lockedForecast = forecast
        return true
    }

    @Synchronized
    fun current(pair: String, targetId: Long): CandleForecast? =
        if (pair.trim().uppercase(Locale.ROOT) == activePair &&
            targetId == targetIntervalId
        ) lockedForecast else null

    @Synchronized
    fun reset() {
        activePair = ""
        targetIntervalId = Long.MIN_VALUE
        lockedForecast = null
    }
}

/**
 * Records the first locked forecast for each target candle, then scores it against
 * that candle's observed close/open direction. The latest 100 resolved predictions
 * are retained separately for each pair.
 */
object EveryCandleForecastJournal {
    private const val PREFS = "q_every_candle_forecast_v1"
    private const val MAX_HISTORY = 100

    private fun pairKey(pair: String): String =
        pair.trim().uppercase(Locale.ROOT).replace(Regex("[^A-Z0-9_-]"), "_")

    private fun pendingKey(pair: String) = "pending_" + pairKey(pair)
    private fun historyKey(pair: String) = "history_" + pairKey(pair)

    @Synchronized
    fun recordPending(
        context: Context,
        pair: String,
        targetIntervalId: Long,
        forecast: CandleForecast
    ) {
        val key = pairKey(pair)
        if (key.isBlank() || targetIntervalId <= 0L) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val pending = safeArray(prefs.getString(pendingKey(pair), "[]"))
        for (index in 0 until pending.length()) {
            if (pending.optJSONObject(index)?.optLong("target") == targetIntervalId) return
        }
        pending.put(
            JSONObject()
                .put("target", targetIntervalId)
                .put("direction", forecast.direction)
                .put("strength", forecast.strength)
        )
        val trimmed = JSONArray()
        val start = (pending.length() - 4).coerceAtLeast(0)
        for (index in start until pending.length()) trimmed.put(pending.getJSONObject(index))
        prefs.edit().putString(pendingKey(pair), trimmed.toString()).apply()
    }

    @Synchronized
    fun resolvePrevious(
        context: Context,
        pair: String,
        currentIntervalId: Long,
        previousClosedCandle: VisualCandle?
    ) {
        val candle = previousClosedCandle ?: return
        if (currentIntervalId <= 1L || !valid(candle)) return
        val targetId = currentIntervalId - 1L
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val pending = safeArray(prefs.getString(pendingKey(pair), "[]"))
        var matched: JSONObject? = null
        val remaining = JSONArray()
        for (index in 0 until pending.length()) {
            val item = pending.optJSONObject(index) ?: continue
            val target = item.optLong("target", -1L)
            if (target == targetId) matched = item
            else if (target > targetId) remaining.put(item)
        }
        val prediction = matched ?: return
        val actual = when {
            candle.close > candle.open -> "UP"
            candle.close < candle.open -> "DOWN"
            else -> "FLAT"
        }
        val history = safeArray(prefs.getString(historyKey(pair), "[]"))
        history.put(
            JSONObject()
                .put("target", targetId)
                .put("predicted", prediction.optString("direction"))
                .put("actual", actual)
                .put("correct", actual != "FLAT" && actual == prediction.optString("direction"))
                .put("strength", prediction.optInt("strength", 0))
        )
        val trimmed = JSONArray()
        val start = (history.length() - MAX_HISTORY).coerceAtLeast(0)
        for (index in start until history.length()) trimmed.put(history.getJSONObject(index))
        prefs.edit()
            .putString(historyKey(pair), trimmed.toString())
            .putString(pendingKey(pair), remaining.toString())
            .apply()
    }

    @Synchronized
    fun stats(context: Context, pair: String): CandleForecastStats {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val history = safeArray(prefs.getString(historyKey(pair), "[]"))
        var resolved = 0
        var wins = 0
        var draws = 0
        for (index in 0 until history.length()) {
            val item = history.optJSONObject(index) ?: continue
            val actual = item.optString("actual")
            if (actual == "FLAT") {
                draws++
            } else {
                resolved++
                if (item.optBoolean("correct", false)) wins++
            }
        }
        val accuracy = if (resolved == 0) 0.0 else wins * 100.0 / resolved
        return CandleForecastStats(resolved, wins, draws, accuracy)
    }

    private fun safeArray(raw: String?): JSONArray =
        try { JSONArray(raw ?: "[]") } catch (_: Exception) { JSONArray() }

    private fun valid(candle: VisualCandle): Boolean =
        candle.open.isFinite() && candle.high.isFinite() &&
            candle.low.isFinite() && candle.close.isFinite() &&
            candle.high > candle.low &&
            candle.high >= max(candle.open, candle.close) &&
            candle.low <= min(candle.open, candle.close)
}

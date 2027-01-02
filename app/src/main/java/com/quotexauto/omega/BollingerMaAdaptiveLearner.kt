package com.quotexauto.omega

import android.content.Context
import java.util.Locale

/**
 * Small, local-only calibration layer.
 * It records outcomes from exact, screen-observed paper candles and applies
 * bounded changes to entry strictness only after a minimum sample is available.
 */
object BollingerMaAdaptiveLearner {
    const val MIN_SAMPLES_FOR_ADAPTATION = 20
    private const val MAX_HISTORY = 30
    private const val PREFS = "q_lens_bbma_adaptation"

    data class Tuning(
        val minimumScore: Int,
        val minimumBodyRatio: Double,
        val pullbackToleranceAtr: Double,
        val maximumExtensionAtr: Double,
        val examples: Int,
        val winRate: Double?
    )

    internal fun baseMinimumScore(setup: String): Int = when (setup) {
        MovingAverageOnlyStrategy.SETUP_KEY ->
            ProfessionalStrategyQualityGate.baseEngineScore("MOVING_AVERAGE")
        BollingerBandsOnlyStrategy.SETUP_KEY ->
            ProfessionalStrategyQualityGate.baseEngineScore("BOLLINGER")
        M1AlligatorStrategy.SETUP_KEY -> M1AlligatorStrategy.MIN_SCORE
        else -> 56
    }

    fun tuning(context: Context, setup: String, pair: String): Tuning {
        val baseMinimum = baseMinimumScore(setup)
        val history = readHistory(context, setup, pair)
        val decisive = history.length
        val wins = history.count { it == 'W' }
        val rate = if (decisive > 0) wins.toDouble() / decisive else null

        if (decisive < MIN_SAMPLES_FOR_ADAPTATION || rate == null) {
            return Tuning(baseMinimum, 0.08, 0.50, 2.70, decisive, rate)
        }

        return when {
            rate < 0.47 -> Tuning(64, 0.12, 0.44, 2.30, decisive, rate)
            rate >= 0.62 -> Tuning(baseMinimum, 0.08, 0.50, 2.70, decisive, rate)
            else -> Tuning(59, 0.10, 0.46, 2.50, decisive, rate)
        }
    }

    @Synchronized
    fun recordOutcome(context: Context, setup: String, pair: String, outcome: String) {
        val marker = when (outcome.uppercase(Locale.ROOT)) {
            "WIN" -> 'W'
            "LOSS" -> 'L'
            else -> return
        }
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = historyKey(setup, pair)
        val updated = (prefs.getString(key, "") ?: "") + marker
        prefs.edit().putString(key, updated.takeLast(MAX_HISTORY)).apply()
    }

    fun sampleCount(context: Context, pair: String): Int =
        readHistory(context, MovingAverageOnlyStrategy.SETUP_KEY, pair).length +
            readHistory(context, BollingerBandsOnlyStrategy.SETUP_KEY, pair).length +
            readHistory(context, M1AlligatorStrategy.SETUP_KEY, pair).length

    fun isAdaptationActive(context: Context, pair: String): Boolean =
        readHistory(context, MovingAverageOnlyStrategy.SETUP_KEY, pair).length >= MIN_SAMPLES_FOR_ADAPTATION ||
            readHistory(context, BollingerBandsOnlyStrategy.SETUP_KEY, pair).length >= MIN_SAMPLES_FOR_ADAPTATION ||
            readHistory(context, M1AlligatorStrategy.SETUP_KEY, pair).length >= MIN_SAMPLES_FOR_ADAPTATION

    fun describe(context: Context, pair: String): String {
        val trend = tuning(context, MovingAverageOnlyStrategy.SETUP_KEY, pair)
        val range = tuning(context, BollingerBandsOnlyStrategy.SETUP_KEY, pair)
        val alligator = tuning(context, M1AlligatorStrategy.SETUP_KEY, pair)
        val total = trend.examples + range.examples + alligator.examples
        return if (total == 0) {
            "المعايرة المحلية مستقلة لكل محرك؛ تنتظر نتائج ورقية موثقة."
        } else {
            "عينات محكومة لهذا الأصل: ${total}؛ استراتيجية MA: ${trend.examples}، استراتيجية BB: ${range.examples}، استراتيجية Alligator: ${alligator.examples}؛ " +
                if (isAdaptationActive(context, pair)) "تعديل الحدود مفعّل ضمن نطاق آمن."
                else "جمع البيانات فقط؛ لم يبلغ الحد الأدنى للتكيّف بعد."
        }
    }

    private fun readHistory(context: Context, setup: String, pair: String): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return (prefs.getString(historyKey(setup, pair), "") ?: "")
            .filter { it == 'W' || it == 'L' }
            .takeLast(MAX_HISTORY)
    }

    private fun historyKey(setup: String, pair: String): String {
        val cleanSetup = setup.replace(Regex("[^A-Za-z0-9]"), "_")
        val cleanPair = pair.uppercase(Locale.ROOT).replace(Regex("[^A-Z0-9]"), "_")
        return "outcomes_${cleanSetup}_${cleanPair}"
    }
}

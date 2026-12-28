package com.quotexauto.omega

import android.content.Context
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tanh

/**
 * Online, outcome-supervised calibration of the four strategy evidence groups.
 * The model learns only after a paper outcome has matured; it never sees the
 * candle being predicted. Weights remain at baseline until a minimum sample
 * has been collected and are bounded/regularized to limit overfitting.
 */
data class StrategyWeights(
    val trend: Double,
    val momentum: Double,
    val priceAction: Double,
    val secondary: Double,
    val trainedExamples: Int = 0
) {
    val isAdaptive: Boolean get() = trainedExamples >= OnlineStrategyTrainer.MIN_ACTIVE_EXAMPLES

    companion object {
        val DEFAULT = StrategyWeights(0.3696, 0.3344, 0.1760, 0.1200, 0)
    }
}

object StrategyWeightMath {
    private const val LEARNING_RATE = 0.018
    private const val REGULARIZATION = 0.002
    private const val MIN_WEIGHT = 0.04
    private const val MAX_WEIGHT = 0.70

    fun update(
        current: StrategyWeights,
        trend: Double,
        momentum: Double,
        priceAction: Double,
        secondary: Double,
        actualDirection: Int
    ): StrategyWeights {
        require(actualDirection == -1 || actualDirection == 1)
        val features = listOf(trend, momentum, priceAction, secondary)
            .map { if (it.isFinite()) it.coerceIn(-1.0, 1.0) else 0.0 }
        val baseline = listOf(
            StrategyWeights.DEFAULT.trend,
            StrategyWeights.DEFAULT.momentum,
            StrategyWeights.DEFAULT.priceAction,
            StrategyWeights.DEFAULT.secondary
        )
        val weights = listOf(current.trend, current.momentum, current.priceAction, current.secondary)
        val z = weights.zip(features).sumOf { it.first * it.second }
        val error = actualDirection.toDouble() - tanh(2.0 * z)
        val rate = LEARNING_RATE / (1.0 + current.trainedExamples / 250.0)
        val adjusted = weights.indices.map { index ->
            val next = weights[index] +
                rate * error * features[index] -
                REGULARIZATION * (weights[index] - baseline[index])
            next.coerceIn(MIN_WEIGHT, MAX_WEIGHT)
        }
        val sum = adjusted.sum().coerceAtLeast(0.0001)
        return StrategyWeights(
            trend = adjusted[0] / sum,
            momentum = adjusted[1] / sum,
            priceAction = adjusted[2] / sum,
            secondary = adjusted[3] / sum,
            trainedExamples = current.trainedExamples + 1
        )
    }

    fun areValid(weights: StrategyWeights): Boolean {
        val values = listOf(weights.trend, weights.momentum, weights.priceAction, weights.secondary)
        return values.all { it.isFinite() && it in 0.0..1.0 } &&
            abs(values.sum() - 1.0) < 0.000001
    }
}

object OnlineStrategyTrainer {
    const val MIN_ACTIVE_EXAMPLES = 25
    private const val PREFS = "q_lens_online_trainer"
    private fun pairKey(pair: String): String = pair.trim().uppercase(java.util.Locale.ROOT)
        .map { if (it.isLetterOrDigit()) it else '_' }.joinToString("").ifBlank { "GLOBAL" }
    private fun pref(name: String, pair: String): String = name + "_" + pairKey(pair)

    @Synchronized
    fun read(context: Context, pair: String = "GLOBAL"): StrategyWeights {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val examples = prefs.getInt(pref("examples", pair), 0)
        val loaded = StrategyWeights(
            trend = prefs.getFloat(pref("trend", pair), StrategyWeights.DEFAULT.trend.toFloat()).toDouble(),
            momentum = prefs.getFloat(pref("momentum", pair), StrategyWeights.DEFAULT.momentum.toFloat()).toDouble(),
            priceAction = prefs.getFloat(pref("price", pair), StrategyWeights.DEFAULT.priceAction.toFloat()).toDouble(),
            secondary = prefs.getFloat(pref("secondary", pair), StrategyWeights.DEFAULT.secondary.toFloat()).toDouble(),
            trainedExamples = examples
        )
        return if (StrategyWeightMath.areValid(loaded)) loaded else StrategyWeights.DEFAULT.copy(trainedExamples = examples)
    }

    /** Updates only after a resolved WIN/LOSS; DRAW and unresolved samples are ignored. */
    @Synchronized
    fun recordOutcome(
        context: Context,
        trend: Double,
        momentum: Double,
        priceAction: Double,
        secondary: Double,
        outcome: String,
        predictedDirection: String,
        pair: String = "GLOBAL"
    ): StrategyWeights? {
        if (outcome != "WIN" && outcome != "LOSS") return null
        if (pair.isBlank() || pair.equals("غير محدد", ignoreCase = true)) return null
        val label = when {
            outcome == "WIN" && predictedDirection == "UP" -> 1
            outcome == "WIN" && predictedDirection == "DOWN" -> -1
            outcome == "LOSS" && predictedDirection == "UP" -> -1
            outcome == "LOSS" && predictedDirection == "DOWN" -> 1
            else -> return null
        }
        val current = read(context, pair)
        val next = StrategyWeightMath.update(
            current, trend, momentum, priceAction, secondary, label
        )
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putFloat(pref("trend", pair), next.trend.toFloat())
            .putFloat(pref("momentum", pair), next.momentum.toFloat())
            .putFloat(pref("price", pair), next.priceAction.toFloat())
            .putFloat(pref("secondary", pair), next.secondary.toFloat())
            .putInt(pref("examples", pair), next.trainedExamples)
            .apply()
        return next
    }

    /** Until 25 matured examples, the prediction engine uses the fixed baseline. */
    fun weightsForPrediction(context: Context, pair: String = "GLOBAL"): StrategyWeights {
        val learned = read(context, pair)
        return if (learned.isAdaptive) learned else StrategyWeights.DEFAULT
    }
}

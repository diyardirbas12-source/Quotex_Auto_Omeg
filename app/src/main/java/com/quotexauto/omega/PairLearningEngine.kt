package com.quotexauto.omega

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.content.ContentValues
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

data class CandleLearningFeatures(val technical: List<Double>, val sequence: List<Double>, val pattern: String) {
    // Compact deterministic storage format; avoids android.util/org.json test stubs.
    fun encode(): String {
        val tech = technical.joinToString(",") { if (it.isFinite()) it.toString() else "0.0" }
        val sequenceValues = sequence.joinToString(",") { if (it.isFinite()) it.toString() else "0.0" }
        val safePattern = pattern.replace("%", "%25").replace("#", "%23")
        return tech + "#" + sequenceValues + "#" + safePattern
    }

    companion object {
        fun decode(raw: String): CandleLearningFeatures? {
            return try {
                val fields = raw.split('#', limit = 3)
                if (fields.size != 3) {
                    null
                } else {
                    val technical = fields[0].split(',').map { it.toDouble() }
                    val sequence = fields[1].split(',').map { it.toDouble() }
                    if (technical.size != PairMlFeatureExtractor.TECHNICAL_SIZE ||
                        sequence.size != PairMlFeatureExtractor.SEQUENCE_SIZE ||
                        technical.any { !it.isFinite() } || sequence.any { !it.isFinite() }) {
                        null
                    } else {
                        CandleLearningFeatures(
                            technical,
                            sequence,
                            fields[2].replace("%23", "#").replace("%25", "%")
                        )
                    }
                }
            } catch (_: Exception) {
                null
            }
        }
    }
}

/** Fixed feature contract. Only the supplied candle prefix is inspected. */
object PairMlFeatureExtractor {
    const val TECHNICAL_SIZE = 32
    const val SEQUENCE_SIZE = 48
    const val SEQUENCE_CANDLES = 12

    fun extract(input: List<VisualCandle>): CandleLearningFeatures? {
        val bars = input.takeLast(180)
        if (bars.size < 30 || bars.any { !valid(it) }) return null
        val closes = bars.map { it.close }
        val last = bars.lastIndex
        val current = bars.last()
        val atrSeries = bars.mapIndexed { index, bar ->
            if (index == 0) bar.high - bar.low
            else max(bar.high - bar.low, max(abs(bar.high - bars[index - 1].close), abs(bar.low - bars[index - 1].close)))
        }
        val atr = atrSeries.takeLast(14).average().coerceAtLeast(1e-10)
        val longAtr = atrSeries.takeLast(50).average().coerceAtLeast(1e-10)
        val range = (current.high - current.low).coerceAtLeast(1e-10)
        val body = current.close - current.open
        val upperWick = (current.high - max(current.open, current.close)) / range
        val lowerWick = (min(current.open, current.close) - current.low) / range
        val closePosition = ((current.close - current.low) / range).coerceIn(0.0, 1.0)
        val ema9 = ema(closes, 9)
        val ema21 = ema(closes, 21)
        val ema50 = ema(closes, 50)
        val rsi = rsi(closes, 14)
        val efficiency20 = efficiency(closes, 20)
        val highest20 = bars.takeLast(20).dropLast(1).maxOf { it.high }
        val lowest20 = bars.takeLast(20).dropLast(1).minOf { it.low }
        val previous = bars.takeLast(21).dropLast(1)
        val channelHigh = previous.maxOf { it.high }
        val channelLow = previous.minOf { it.low }
        val falseUp = current.high > channelHigh && current.close < channelHigh && upperWick > 0.28
        val falseDown = current.low < channelLow && current.close > channelLow && lowerWick > 0.28
        val pattern = discoverPattern(bars)
        val swingHigh = lastPivot(bars, highs = true)
        val swingLow = lastPivot(bars, highs = false)
        val structureScore = when {
            swingHigh != null && current.close > swingHigh -> 1.0
            swingLow != null && current.close < swingLow -> -1.0
            else -> 0.0
        }
        val recent5 = bars.takeLast(5)
        val recent12 = bars.takeLast(12)
        val recentRange = recent5.map { it.high - it.low }.average()
        val previousRange = bars.dropLast(5).takeLast(10).map { it.high - it.low }.average().coerceAtLeast(1e-10)
        val fvgUp = current.low > bars[last - 2].high
        val fvgDown = current.high < bars[last - 2].low
        val priorMove = abs(closes[last - 3] - closes[last - 6])
        val recentMove = abs(closes[last] - closes[last - 3])
        val weakMomentum = if (priorMove > atr * 0.05 && recentMove < priorMove * 0.60) 1.0 else 0.0
        val highTouches = bars.takeLast(70).count { abs(it.high - highest20) <= atr * 0.18 }
        val lowTouches = bars.takeLast(70).count { abs(it.low - lowest20) <= atr * 0.18 }
        val nearestHighDistance = (highest20 - current.close) / atr
        val nearestLowDistance = (current.close - lowest20) / atr
        val bullishRatio5 = recent5.count { it.close >= it.open }.toDouble() / recent5.size
        val bullishRatio12 = recent12.count { it.close >= it.open }.toDouble() / recent12.size

        val tech = listOf(
            normalizedReturn(closes, 1, atr), normalizedReturn(closes, 2, atr),
            normalizedReturn(closes, 3, atr), normalizedReturn(closes, 5, atr),
            (body / range).coerceIn(-1.0, 1.0), (closePosition * 2.0 - 1.0).coerceIn(-1.0, 1.0),
            upperWick.coerceIn(0.0, 1.0), lowerWick.coerceIn(0.0, 1.0),
            (range / atr).coerceIn(0.0, 8.0) / 8.0,
            ((rsi - 50.0) / 50.0).coerceIn(-1.0, 1.0),
            ((ema9 - ema21) / atr).coerceIn(-4.0, 4.0) / 4.0,
            ((ema21 - ema50) / atr).coerceIn(-4.0, 4.0) / 4.0,
            efficiency20.coerceIn(0.0, 1.0),
            ((atr / longAtr) - 1.0).coerceIn(-1.0, 3.0) / 3.0,
            bullishRatio5 * 2.0 - 1.0, bullishRatio12 * 2.0 - 1.0,
            (nearestHighDistance / 8.0).coerceIn(-1.0, 1.0),
            (nearestLowDistance / 8.0).coerceIn(-1.0, 1.0),
            if (current.close > highest20) 1.0 else 0.0,
            if (current.close < lowest20) 1.0 else 0.0,
            if (falseUp) 1.0 else 0.0, if (falseDown) 1.0 else 0.0,
            (highTouches / 8.0).coerceIn(0.0, 1.0),
            (lowTouches / 8.0).coerceIn(0.0, 1.0),
            structureScore, if (fvgUp) 1.0 else 0.0, if (fvgDown) 1.0 else 0.0,
            weakMomentum, (pattern.matches / 12.0).coerceIn(0.0, 1.0),
            pattern.nextDirectionBias.coerceIn(-1.0, 1.0),
            (recentRange / previousRange - 1.0).coerceIn(-1.0, 3.0) / 3.0,
            (lowerWick - upperWick).coerceIn(-1.0, 1.0)
        ).map { if (it.isFinite()) it else 0.0 }

        val sequence = ArrayList<Double>(SEQUENCE_SIZE)
        for (index in bars.size - SEQUENCE_CANDLES until bars.size) {
            val bar = bars[index]
            val previousClose = bars[(index - 1).coerceAtLeast(0)].close
            val candleRange = (bar.high - bar.low).coerceAtLeast(1e-10)
            sequence.addAll(listOf(
                ((bar.close - previousClose) / atr).coerceIn(-4.0, 4.0) / 4.0,
                ((bar.close - bar.open) / candleRange).coerceIn(-1.0, 1.0),
                (((bar.close - bar.low) / candleRange) * 2.0 - 1.0).coerceIn(-1.0, 1.0),
                ((candleRange / atr).coerceIn(0.0, 8.0) / 4.0) - 1.0
            ))
        }
        if (tech.size != TECHNICAL_SIZE || sequence.size != SEQUENCE_SIZE) return null
        return CandleLearningFeatures(tech, sequence, pattern.label)
    }

    private data class PatternInsight(val label: String, val matches: Int, val nextDirectionBias: Double)

    private fun discoverPattern(bars: List<VisualCandle>): PatternInsight {
        val width = 6
        if (bars.size < width + 3) return PatternInsight("نمط غير كافٍ", 0, 0.0)
        fun signature(endExclusive: Int): String {
            val start = endExclusive - width
            return (start until endExclusive).joinToString("") { index ->
                val bar = bars[index]
                when {
                    bar.close > bar.open -> "U"
                    bar.close < bar.open -> "D"
                    else -> "N"
                }
            }
        }
        val current = signature(bars.size)
        var matches = 0
        var signedNextMove = 0.0
        for (end in width until bars.size - 1) {
            if (signature(end) == current) {
                val move = bars[end + 1].close - bars[end].close
                val scale = (bars[end].high - bars[end].low).coerceAtLeast(1e-10)
                signedNextMove += (move / scale).coerceIn(-1.0, 1.0)
                matches++
            }
        }
        val bias = if (matches == 0) 0.0 else (signedNextMove / matches).coerceIn(-1.0, 1.0)
        val label = when {
            matches >= 3 && bias >= 0.18 -> "نمط متكرر بميل صاعد"
            matches >= 3 && bias <= -0.18 -> "نمط متكرر بميل هابط"
            matches >= 2 -> "نمط متكرر بلا ميل تاريخي واضح"
            else -> "لا يوجد تكرار كافٍ للنمط"
        }
        return PatternInsight(label, matches, bias)
    }

    private fun lastPivot(bars: List<VisualCandle>, highs: Boolean): Double? {
        for (index in bars.lastIndex - 2 downTo max(2, bars.size - 70)) {
            val value = if (highs) bars[index].high else bars[index].low
            val confirmed = (index - 2..index + 2).all { other ->
                other == index || if (highs) value > bars[other].high else value < bars[other].low
            }
            if (confirmed) return value
        }
        return null
    }

    private fun normalizedReturn(closes: List<Double>, periods: Int, atr: Double): Double {
        val index = (closes.lastIndex - periods).coerceAtLeast(0)
        return ((closes.last() - closes[index]) / atr).coerceIn(-4.0, 4.0) / 4.0
    }

    private fun efficiency(values: List<Double>, period: Int): Double {
        val start = (values.lastIndex - period).coerceAtLeast(0)
        val path = (start + 1..values.lastIndex).sumOf { abs(values[it] - values[it - 1]) }
        return if (path <= 0.0) 0.0 else abs(values.last() - values[start]) / path
    }

    private fun ema(values: List<Double>, period: Int): Double {
        val alpha = 2.0 / (period + 1.0)
        var value = values.first()
        for (i in 1 until values.size) value = values[i] * alpha + value * (1.0 - alpha)
        return value
    }

    private fun rsi(values: List<Double>, period: Int): Double {
        if (values.size <= period) return 50.0
        var gain = 0.0
        var loss = 0.0
        for (i in values.size - period until values.size) {
            val delta = values[i] - values[i - 1]
            if (delta > 0.0) gain += delta else loss -= delta
        }
        return when {
            gain + loss <= 0.0 -> 50.0
            loss <= 0.0 -> 100.0
            else -> 100.0 - 100.0 / (1.0 + gain / loss)
        }
    }

    private fun valid(bar: VisualCandle): Boolean =
        bar.open.isFinite() && bar.high.isFinite() && bar.low.isFinite() && bar.close.isFinite() &&
            bar.high > bar.low && bar.high >= max(bar.open, bar.close) && bar.low <= min(bar.open, bar.close)
}

data class PairModelSample(
    val pair: String, val createdAt: Long, val features: CandleLearningFeatures,
    val label: Int, val predictedProbability: Double = -1.0
)

data class DecisionStump(val featureIndex: Int, val threshold: Double, val leftValue: Double, val rightValue: Double)

data class PairModelSnapshot(
    val pair: String, val baseLogit: Double, val stumps: List<DecisionStump>,
    val sequenceWeights: List<Double>, val sequenceBias: Double,
    val calibrationSlope: Double, val calibrationIntercept: Double,
    val validationAccuracy: Double, val validationLogLoss: Double,
    val baselineLogLoss: Double, val validationBrier: Double,
    val validationSamples: Int, val trainedSamples: Int, val approved: Boolean,
    val externalAccuracy: Double = 0.0, val externalLogLoss: Double = 0.0, val externalSamples: Int = 0,
    val ensembleWeights: List<Double> = listOf(0.55, 0.45, 0.0),
    val tcnModel: TinyTcnSnapshot? = null
)

data class PairModelPrediction(
    val probabilityUp: Double, val probabilityDown: Double, val confidence: Double,
    val patternLabel: String, val validationAccuracy: Double, val modelSamples: Int,
    val modelAgreementPercent: Int = 0,
    val tcnProbabilityUp: Double? = null,
    val ensembleWeights: List<Double> = listOf(0.55, 0.45, 0.0),
    val validationLogLoss: Double = 0.0,
    val baselineLogLoss: Double = 0.0,
    val validationBrier: Double = 0.0
)

data class PairModelTrainingReport(
    val pair: String, val trainingSamples: Int, val holdoutSamples: Int,
    val accuracyPercent: Double?, val baselineAccuracyPercent: Double?,
    val logLoss: Double?, val approved: Boolean, val message: String
)

object PairLearningEngine {
    const val MIN_TRAINING_SAMPLES = 240
    private const val MIN_VALIDATION_SAMPLES = 30
    internal fun canTrainImportedHistory(timeframe: String): Boolean =
        timeframe.trim().uppercase(Locale.ROOT) == "M1"
    private const val TREE_ROUNDS = 36
    private const val TREE_LEARNING_RATE = 0.075
    private const val TREE_MIN_LEAF = 8
    private const val SEQUENCE_EPOCHS = 260

    fun train(pair: String, input: List<PairModelSample>): PairModelSnapshot? {
        val requestedPair = canonicalPair(pair)
        // Do not mix per-pair histories, and collapse duplicate candle timestamps
        // (for example, when a CSV file has been imported twice under new names).
        val samples = input.asSequence()
            .filter { (it.label == -1 || it.label == 1) && canonicalPair(it.pair) == requestedPair }
            .sortedBy { it.createdAt }
            .distinctBy { it.createdAt }
            .toList()
        if (samples.size < MIN_TRAINING_SAMPLES) return null
        if (samples.any {
                it.features.technical.size != PairMlFeatureExtractor.TECHNICAL_SIZE ||
                    it.features.sequence.size != PairMlFeatureExtractor.SEQUENCE_SIZE
            }) return null
        val trainEnd = (samples.size * 0.70).toInt().coerceAtLeast(150)
        val calibrationEnd = (samples.size * 0.85).toInt()
        val train = samples.take(trainEnd)
        val calibration = samples.subList(trainEnd, calibrationEnd)
        val validation = samples.drop(calibrationEnd)
        if (calibration.size < MIN_VALIDATION_SAMPLES ||
            validation.size < MIN_VALIDATION_SAMPLES) return null

        val positives = train.count { it.label > 0 }
        val prevalence = (positives.toDouble() / train.size).coerceIn(0.02, 0.98)
        val baseLogit = logit(prevalence)
        val tree = fitBoostedStumps(train, baseLogit)
        val sequence = fitSequenceModel(train)
        // The small causal TCN is trained on the training prefix only and never
        // sees calibration or validation labels.
        val tcn = TinyCausalTcn.train(train.takeLast(600))

        // Calibrate per-pair ensemble weights on the middle chronological slice.
        // Final performance is still measured only on the untouched last 15%.
        val calibrationComponents = calibration.map { sample ->
            componentProbabilities(sample.features, baseLogit, tree, sequence.first, sequence.second, tcn)
        }
        val calibrationLabels = calibration.map { if (it.label > 0) 1.0 else 0.0 }
        val ensembleWeights = fitEnsembleWeights(calibrationComponents, calibrationLabels, tcn != null)

        // Fit Platt calibration only on the separate calibration slice.
        val rawCalibration = calibrationComponents.map { combineProbabilities(it, ensembleWeights) }
        val calibrator = fitCalibration(rawCalibration, calibrationLabels)

        // This later slice is not used for fitting weights or the calibrator.
        val calibrated = validation.map { sample ->
            val components = componentProbabilities(sample.features, baseLogit, tree, sequence.first, sequence.second, tcn)
            calibrate(combineProbabilities(components, ensembleWeights), calibrator.first, calibrator.second)
        }
        val labels = validation.map { if (it.label > 0) 1.0 else 0.0 }
        val modelLogLoss = logLoss(calibrated, labels)
        val modelBrier = brier(calibrated, labels)
        val modelAccuracy = accuracy(calibrated, labels)
        val baselinePredictUp = prevalence >= 0.5
        val baselineAccuracy = labels.count { (it >= 0.5) == baselinePredictUp }.toDouble() / labels.size
        val baselineLogLoss = logLoss(List(validation.size) { prevalence }, labels)
        val approved = validation.size >= MIN_VALIDATION_SAMPLES &&
            modelLogLoss < baselineLogLoss * 0.985 &&
            modelAccuracy >= max(0.50, baselineAccuracy - 0.03)

        return PairModelSnapshot(
            pair = pair, baseLogit = baseLogit, stumps = tree,
            sequenceWeights = sequence.first.toList(), sequenceBias = sequence.second,
            calibrationSlope = calibrator.first, calibrationIntercept = calibrator.second,
            validationAccuracy = modelAccuracy, validationLogLoss = modelLogLoss,
            baselineLogLoss = baselineLogLoss, validationBrier = modelBrier,
            validationSamples = validation.size, trainedSamples = samples.size, approved = approved,
            ensembleWeights = ensembleWeights, tcnModel = tcn
        )
    }

    fun predict(features: CandleLearningFeatures, model: PairModelSnapshot): PairModelPrediction? {
        if (!model.approved || features.technical.size != PairMlFeatureExtractor.TECHNICAL_SIZE ||
            features.sequence.size != PairMlFeatureExtractor.SEQUENCE_SIZE) return null
        val components = componentProbabilities(
            features, model.baseLogit, model.stumps,
            model.sequenceWeights.toDoubleArray(), model.sequenceBias, model.tcnModel
        )
        val weights = normalizeEnsembleWeights(model.ensembleWeights, model.tcnModel != null)
        val raw = combineProbabilities(components, weights.toList())
        val up = calibrate(raw, model.calibrationSlope, model.calibrationIntercept).coerceIn(0.01, 0.99)
        val activeComponents = components.indices.filter { weights[it] > 0.025 }
        val activeWeight = activeComponents.sumOf { weights[it] }.coerceAtLeast(1e-9)
        val agreeingWeight = activeComponents.filter {
            (components[it] >= 0.5) == (up >= 0.5)
        }.sumOf { weights[it] }
        val agreement = (agreeingWeight * 100.0 / activeWeight).toInt().coerceIn(0, 100)
        return PairModelPrediction(
            probabilityUp = up, probabilityDown = 1.0 - up, confidence = max(up, 1.0 - up),
            patternLabel = features.pattern, validationAccuracy = model.validationAccuracy,
            modelSamples = model.trainedSamples, modelAgreementPercent = agreement,
            tcnProbabilityUp = if (model.tcnModel != null) components[2] else null,
            ensembleWeights = weights.toList(),
            validationLogLoss = model.validationLogLoss,
            baselineLogLoss = model.baselineLogLoss,
            validationBrier = model.validationBrier
        )
    }

    fun evaluateExternal(model: PairModelSnapshot, samples: List<PairModelSample>): PairModelTrainingReport {
        val modelPair = canonicalPair(model.pair)
        val valid = samples.filter {
            (it.label == -1 || it.label == 1) && canonicalPair(it.pair) == modelPair
        }.distinctBy { it.createdAt }.sortedBy { it.createdAt }
        if (valid.size < MIN_VALIDATION_SAMPLES) {
            return PairModelTrainingReport(model.pair, model.trainedSamples, valid.size, null, null, null, false,
                "الاختبار الخارجي يحتاج إلى 30 عينة حاسمة على الأقل.")
        }
        val probabilities = valid.map { sample ->
            predict(sample.features, model)?.probabilityUp ?: return PairModelTrainingReport(
                model.pair, model.trainedSamples, valid.size, null, null, null, false,
                "تعذّر حساب تنبؤات الاختبار الخارجي."
            )
        }
        val labels = valid.map { if (it.label > 0) 1.0 else 0.0 }
        val modelLoss = logLoss(probabilities, labels)
        val trainingPrevalence = 1.0 / (1.0 + kotlin.math.exp(-model.baseLogit))
        val baseLoss = logLoss(List(valid.size) { trainingPrevalence.coerceIn(0.01, 0.99) }, labels)
        val acc = accuracy(probabilities, labels)
        val baselinePredictUp = trainingPrevalence >= 0.5
        val baselineAcc = labels.count { (it >= 0.5) == baselinePredictUp }.toDouble() / labels.size
        val approved = model.approved &&
            modelLoss < baseLoss * 0.99 &&
            acc >= max(0.50, baselineAcc - 0.03)
        return PairModelTrainingReport(
            pair = model.pair, trainingSamples = model.trainedSamples, holdoutSamples = valid.size,
            accuracyPercent = acc * 100.0, baselineAccuracyPercent = baselineAcc * 100.0,
            logLoss = modelLoss, approved = approved,
            message = if (approved) "اجتاز الاختبار الخارجي ولم يستخدم عينات الاختبار في التدريب."
                else "لم يجتز الاختبار الخارجي؛ لن يُفعّل هذا النموذج."
        )
    }

    private fun componentProbabilities(
        features: CandleLearningFeatures,
        baseLogit: Double,
        stumps: List<DecisionStump>,
        sequenceWeights: DoubleArray,
        sequenceBias: Double,
        tcnModel: TinyTcnSnapshot?
    ): DoubleArray {
        var treeLogit = baseLogit
        stumps.forEach { stump ->
            val value = features.technical[stump.featureIndex]
            treeLogit += if (value <= stump.threshold) stump.leftValue else stump.rightValue
        }
        val treeProbability = sigmoid(treeLogit)
        val sequenceProbability = sigmoid(dot(sequenceWeights, features.sequence) + sequenceBias)
        val tcnProbability = tcnModel?.let { TinyCausalTcn.predict(features, it) } ?: 0.5
        return doubleArrayOf(treeProbability, sequenceProbability, tcnProbability)
    }

    private fun fitEnsembleWeights(
        components: List<DoubleArray>,
        labels: List<Double>,
        includeTcn: Boolean
    ): List<Double> {
        if (components.isEmpty() || components.size != labels.size) {
            return if (includeTcn) listOf(1.0 / 3, 1.0 / 3, 1.0 / 3) else listOf(0.5, 0.5, 0.0)
        }
        val active = if (includeTcn) 3 else 2
        val prior = if (includeTcn) doubleArrayOf(1.0 / 3, 1.0 / 3, 1.0 / 3)
            else doubleArrayOf(0.5, 0.5, 0.0)
        val weights = prior.copyOf()
        repeat(320) {
            val gradient = DoubleArray(3)
            components.indices.forEach { row ->
                val prediction = (0 until active).sumOf { index ->
                    weights[index] * components[row][index].coerceIn(0.001, 0.999)
                }.coerceIn(0.01, 0.99)
                val target = labels[row]
                val derivative = ((prediction - target) /
                    (prediction * (1.0 - prediction)).coerceAtLeast(0.02))
                for (index in 0 until active) {
                    gradient[index] += derivative * components[row][index]
                }
            }
            for (index in 0 until active) {
                val averageGradient = gradient[index] / components.size
                val shrinkToPrior = 0.015 * (weights[index] - prior[index])
                weights[index] = (weights[index] - 0.045 * (averageGradient + shrinkToPrior))
                    .coerceIn(0.02, 0.96)
            }
            val total = (0 until active).sumOf { weights[it] }.coerceAtLeast(1e-9)
            for (index in 0 until active) weights[index] /= total
        }
        return weights.toList()
    }

    private fun normalizeEnsembleWeights(raw: List<Double>, includeTcn: Boolean): DoubleArray {
        val active = if (includeTcn) 3 else 2
        if (raw.size != 3 || raw.any { !it.isFinite() || it < 0.0 }) {
            return if (includeTcn) doubleArrayOf(1.0 / 3, 1.0 / 3, 1.0 / 3)
                else doubleArrayOf(0.5, 0.5, 0.0)
        }
        val total = (0 until active).sumOf { raw[it] }
        if (total <= 1e-9) return if (includeTcn) doubleArrayOf(1.0 / 3, 1.0 / 3, 1.0 / 3)
            else doubleArrayOf(0.5, 0.5, 0.0)
        return DoubleArray(3) { index -> if (index < active) raw[index] / total else 0.0 }
    }

    private fun combineProbabilities(components: DoubleArray, weights: List<Double>): Double {
        val activeWeights = normalizeEnsembleWeights(weights, weights.getOrNull(2)?.let { it > 0.0 } == true)
        return (0..2).sumOf { activeWeights[it] * components[it] }.coerceIn(0.001, 0.999)
    }

    private fun fitBoostedStumps(train: List<PairModelSample>, baseLogit: Double): List<DecisionStump> {
        val matrix = train.map { it.features.technical }
        val labels = train.map { if (it.label > 0) 1.0 else 0.0 }
        val logits = DoubleArray(train.size) { baseLogit }
        val stumps = mutableListOf<DecisionStump>()
        // Feature orderings never change between boosting rounds; sort them once
        // to reduce CPU and allocation pressure on mid-range Android devices.
        val sortedIndices = Array(PairMlFeatureExtractor.TECHNICAL_SIZE) { feature ->
            matrix.indices.sortedBy { matrix[it][feature] }.toIntArray()
        }
        repeat(TREE_ROUNDS) {
            val probabilities = logits.map { sigmoid(it) }
            val gradients = labels.indices.map { labels[it] - probabilities[it] }
            val hessians = probabilities.map { max(0.02, it * (1.0 - it)) }
            var bestGain = 0.0
            var best: DecisionStump? = null
            for (feature in 0 until PairMlFeatureExtractor.TECHNICAL_SIZE) {
                val ordered = sortedIndices[feature]
                var gradLeft = 0.0
                var hessLeft = 0.0
                val totalGrad = gradients.sum()
                val totalHess = hessians.sum()
                for (cut in 1 until ordered.size) {
                    val previousIndex = ordered[cut - 1]
                    gradLeft += gradients[previousIndex]
                    hessLeft += hessians[previousIndex]
                    if (cut < TREE_MIN_LEAF || ordered.size - cut < TREE_MIN_LEAF) continue
                    val leftValue = matrix[previousIndex][feature]
                    val rightValue = matrix[ordered[cut]][feature]
                    if (rightValue - leftValue < 1e-8) continue
                    val gradRight = totalGrad - gradLeft
                    val hessRight = totalHess - hessLeft
                    val gain = gradLeft * gradLeft / (hessLeft + 2.0) +
                        gradRight * gradRight / (hessRight + 2.0) -
                        totalGrad * totalGrad / (totalHess + 2.0)
                    if (gain > bestGain) {
                        bestGain = gain
                        val leftLeaf = (TREE_LEARNING_RATE * gradLeft / (hessLeft + 2.0)).coerceIn(-0.65, 0.65)
                        val rightLeaf = (TREE_LEARNING_RATE * gradRight / (hessRight + 2.0)).coerceIn(-0.65, 0.65)
                        best = DecisionStump(feature, (leftValue + rightValue) / 2.0, leftLeaf, rightLeaf)
                    }
                }
            }
            val chosen = best ?: return@repeat
            stumps.add(chosen)
            for (i in logits.indices) {
                val value = matrix[i][chosen.featureIndex]
                logits[i] += if (value <= chosen.threshold) chosen.leftValue else chosen.rightValue
            }
        }
        return stumps
    }

    private fun fitSequenceModel(train: List<PairModelSample>): Pair<DoubleArray, Double> {
        val weights = DoubleArray(PairMlFeatureExtractor.SEQUENCE_SIZE)
        var bias = 0.0
        val learningRate = 0.035
        repeat(SEQUENCE_EPOCHS) {
            val gradients = DoubleArray(weights.size)
            var biasGradient = 0.0
            train.forEach { sample ->
                val p = sigmoid(dot(weights, sample.features.sequence) + bias)
                val target = if (sample.label > 0) 1.0 else 0.0
                val error = target - p
                for (j in weights.indices) gradients[j] += error * sample.features.sequence[j]
                biasGradient += error
            }
            val scale = learningRate / train.size
            for (j in weights.indices) {
                weights[j] = (weights[j] + scale * gradients[j] - 0.002 * weights[j]).coerceIn(-2.5, 2.5)
            }
            bias = (bias + scale * biasGradient).coerceIn(-3.0, 3.0)
        }
        return weights to bias
    }

    private fun fitCalibration(raw: List<Double>, labels: List<Double>): Pair<Double, Double> {
        var slope = 1.0
        var intercept = 0.0
        repeat(240) {
            var gradA = 0.0
            var gradB = 0.0
            raw.indices.forEach { i ->
                val x = logit(raw[i])
                val prediction = sigmoid(slope * x + intercept)
                val error = prediction - labels[i]
                gradA += error * x
                gradB += error
            }
            val scale = 0.035 / raw.size
            slope = (slope - scale * gradA).coerceIn(0.15, 3.5)
            intercept = (intercept - scale * gradB).coerceIn(-2.5, 2.5)
        }
        return slope to intercept
    }

    private fun rawProbability(
        features: CandleLearningFeatures, baseLogit: Double, stumps: List<DecisionStump>,
        sequenceWeights: DoubleArray, sequenceBias: Double
    ): Double {
        var treeLogit = baseLogit
        stumps.forEach { stump ->
            val value = features.technical[stump.featureIndex]
            treeLogit += if (value <= stump.threshold) stump.leftValue else stump.rightValue
        }
        val treeProbability = sigmoid(treeLogit)
        val sequenceProbability = sigmoid(dot(sequenceWeights, features.sequence) + sequenceBias)
        return (0.55 * treeProbability + 0.45 * sequenceProbability).coerceIn(0.001, 0.999)
    }

    private fun calibrate(raw: Double, slope: Double, intercept: Double): Double =
        sigmoid(slope * logit(raw) + intercept)
    private fun dot(weights: DoubleArray, features: List<Double>): Double {
        var result = 0.0
        for (i in weights.indices) result += weights[i] * features[i]
        return result
    }
    private fun sigmoid(x: Double): Double = 1.0 / (1.0 + exp(-x.coerceIn(-18.0, 18.0)))
    private fun logit(p: Double): Double {
        val safe = p.coerceIn(0.001, 0.999)
        return ln(safe / (1.0 - safe))
    }
    private fun logLoss(probabilities: List<Double>, labels: List<Double>): Double {
        if (probabilities.isEmpty()) return 1.0
        return probabilities.indices.map { i ->
            val p = probabilities[i].coerceIn(0.001, 0.999)
            -(labels[i] * ln(p) + (1.0 - labels[i]) * ln(1.0 - p))
        }.average()
    }
    private fun brier(probabilities: List<Double>, labels: List<Double>): Double =
        if (probabilities.isEmpty()) 1.0 else probabilities.indices.map { i ->
            val d = probabilities[i] - labels[i]
            d * d
        }.average()
    private fun accuracy(probabilities: List<Double>, labels: List<Double>): Double =
        if (probabilities.isEmpty()) 0.0 else probabilities.indices.count {
            (probabilities[it] >= 0.5) == (labels[it] >= 0.5)
        }.toDouble() / probabilities.size

    private fun canonicalPair(pair: String): String =
        pair.trim().uppercase(Locale.ROOT).replace(Regex("\\s+"), " ")
}

/**
 * Per-symbol training store. Only matured labels or the first 70% of an imported
 * history are retained as supervised examples. The final 30% remains an external holdout.
 */
object PairLearningRepository {
    private const val DATABASE = "q_lens_pair_learning.db"
    private const val DATABASE_VERSION = 2
    private const val TABLE = "pair_samples"
    private const val ARCHIVE_TABLE = "market_candles"
    private const val PREFS = "q_lens_pair_models"
    private const val MODEL_PREFIX = "approved_model_"
    private const val DEGRADED_PREFIX = "degraded_"
    private const val MODEL_CONTRACT_PREFIX = "model_data_contract_"
    private const val MODEL_DATA_CONTRACT_VERSION = 3
    private const val MAX_SAMPLES_PER_PAIR = 10_000
    private val trainingExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "q-lens-pair-training").apply { isDaemon = true }
    }

    @Synchronized
    fun approvedModel(context: Context, pair: String): PairModelSnapshot? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = modelKey(pair)
        if (prefs.getBoolean(DEGRADED_PREFIX + key, false)) return null
        // Models saved before timeframe-isolated training may contain mixed M1/M5
        // samples. Do not silently reuse them after tightening the training contract.
        if (prefs.getInt(MODEL_CONTRACT_PREFIX + key, 0) != MODEL_DATA_CONTRACT_VERSION) return null
        val raw = prefs.getString(MODEL_PREFIX + key, null) ?: return null
        return decodeModel(raw)?.takeIf { it.approved && it.pair == pair }
    }

    @Synchronized
    fun recordMaturedOutcome(
        context: Context, pair: String, featureJson: String, actualDirection: Int,
        predictedProbabilityUp: Double, timestampMillis: Long
    ) {
        val features = CandleLearningFeatures.decode(featureJson) ?: return
        if (actualDirection != -1 && actualDirection != 1) return
        if (timestampMillis <= 0L) return
        // Supervise the model with the actual price direction, not trade success.
        // A successful DOWN signal is a negative market-direction label.
        val label = actualDirection
        val canonicalPair = canonicalPair(pair)
        if (canonicalPair.isBlank()) return
        val db = Database(context.applicationContext).writableDatabase
        val key = "LIVE_M1_V3|" + canonicalPair + "|" + timestampMillis
        val values = ContentValues().apply {
            put("sample_key", key)
            put("pair", canonicalPair)
            put("created_at", timestampMillis)
            put("technical", encodeArray(features.technical))
            put("sequence", encodeArray(features.sequence))
            put("pattern", features.pattern)
            put("label", label)
            put("predicted_up", predictedProbabilityUp.takeIf { it.isFinite() && it in 0.0..1.0 } ?: -1.0)
            put("source", "LIVE_M1_V3")
        }
        val insertedId = try {
            val result = db.insertWithOnConflict(TABLE, null, values, SQLiteDatabase.CONFLICT_IGNORE)
            trimPair(db, canonicalPair)
            result
        } finally {
            db.close()
        }
        // Duplicate outcomes are ignored and must not advance the retraining cadence.
        if (insertedId == -1L) return
        updateDrift(context.applicationContext, canonicalPair)
        val count = sampleCount(context.applicationContext, canonicalPair)
        if (count >= PairLearningEngine.MIN_TRAINING_SAMPLES) {
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val cadenceKey = "new_labels_since_retrain_" + modelKey(canonicalPair)
            val pendingNewLabels = prefs.getInt(cadenceKey, 0) + 1
            val shouldRetrain = pendingNewLabels >= 20
            prefs.edit().putInt(cadenceKey, if (shouldRetrain) 0 else pendingNewLabels).apply()
            if (shouldRetrain) {
                trainingExecutor.execute {
                    runCatching { retrain(context.applicationContext, canonicalPair) }
                }
            }
        }
    }

    /** Train on first 70%; test on frozen last 30%. Features stop before each target. */
    @Synchronized
    fun importHistory(context: Context, history: OhlcHistory): PairModelTrainingReport {
        archiveHistory(context.applicationContext, history, "CSV_IMPORT")
        if (!PairLearningEngine.canTrainImportedHistory(history.timeframe)) {
            return PairModelTrainingReport(
                pair = history.asset,
                trainingSamples = 0,
                holdoutSamples = 0,
                accuracyPercent = null,
                baselineAccuracyPercent = null,
                logLoss = null,
                approved = false,
                message = "حُفظت بيانات " + history.timeframe +
                    " في الأرشيف، لكن لم تُستخدم لتدريب نموذج M1 حتى لا تختلط أطر زمنية مختلفة."
            )
        }
        val bars = history.bars.mapIndexed { index, bar ->
            VisualCandle(index, bar.open, bar.high, bar.low, bar.close, bar.close >= bar.open)
        }
        if (bars.size < 420) return PairModelTrainingReport(
            history.asset, 0, 0, null, null, null, false,
            "يلزم 420 شمعة مبدئياً لتجاوز فترة الإحماء وتكوين 240 عينة مؤهلة؛ استوردت " +
                bars.size + " فقط، وقد يلزم أكثر عند وجود فجوات زمنية."
        )
        val cut = (bars.size * 0.70).toInt().coerceAtLeast(100)
        val samples = ArrayList<PairModelSample>()
        for (targetIndex in 51 until cut) {
            if (!isContinuous(history, targetIndex)) continue
            val previous = bars[targetIndex - 1]
            val target = bars[targetIndex]
            if (abs(target.close - previous.close) <= max(1e-10, (previous.high - previous.low) * 0.005)) continue
            val features = PairMlFeatureExtractor.extract(bars.subList(0, targetIndex)) ?: continue
            samples.add(PairModelSample(
                pair = canonicalPair(history.asset), createdAt = history.bars[targetIndex].timestampMillis,
                features = features, label = if (target.close > previous.close) 1 else -1
            ))
        }
        if (samples.size < PairLearningEngine.MIN_TRAINING_SAMPLES) return PairModelTrainingReport(
            history.asset, samples.size, 0, null, null, null, false,
            "بعد استبعاد العينات غير الصالحة، لم يتبقّ عدد كافٍ للتدريب."
        )
        insertSamples(context.applicationContext, samples)
        val model = PairLearningEngine.train(history.asset, samples)
            ?: return PairModelTrainingReport(history.asset, samples.size, 0, null, null, null, false,
                "لم يتمكن النموذج من تكوين اختبار تحقق زمني صالح.")
        val holdout = ArrayList<PairModelSample>()
        for (targetIndex in cut until bars.size) {
            if (!isContinuous(history, targetIndex)) continue
            val previous = bars[targetIndex - 1]
            val target = bars[targetIndex]
            if (abs(target.close - previous.close) <= max(1e-10, (previous.high - previous.low) * 0.005)) continue
            val features = PairMlFeatureExtractor.extract(bars.subList(0, targetIndex)) ?: continue
            holdout.add(PairModelSample(
                pair = canonicalPair(history.asset), createdAt = history.bars[targetIndex].timestampMillis,
                features = features, label = if (target.close > previous.close) 1 else -1
            ))
        }
        val external = PairLearningEngine.evaluateExternal(model, holdout)
        val qualified = model.copy(
            approved = external.approved,
            externalAccuracy = external.accuracyPercent?.div(100.0) ?: 0.0,
            externalLogLoss = external.logLoss ?: 0.0,
            externalSamples = external.holdoutSamples
        )
        if (external.approved) saveBestModel(context.applicationContext, qualified)
        return external.copy(
            pair = history.asset, trainingSamples = samples.size,
            message = external.message + " · تدريب زمني على أول 70% واختبار مستقل على آخر 30%."
        )
    }

    @Synchronized
    fun archiveCount(
        context: Context,
        pair: String,
        timeframe: String = "M1",
        source: String? = null
    ): Int {
        val db = Database(context.applicationContext).readableDatabase
        val sql = if (source == null) {
            "SELECT COUNT(*) FROM $ARCHIVE_TABLE WHERE pair=? AND timeframe=?"
        } else {
            "SELECT COUNT(*) FROM $ARCHIVE_TABLE WHERE pair=? AND timeframe=? AND source=?"
        }
        val args = if (source == null) {
            arrayOf(canonicalPair(pair), timeframe.uppercase(Locale.ROOT))
        } else {
            arrayOf(canonicalPair(pair), timeframe.uppercase(Locale.ROOT), source)
        }
        val count = db.rawQuery(sql, args).use { if (it.moveToFirst()) it.getInt(0) else 0 }
        db.close()
        return count
    }

    /**
     * Seeds/re-aligns the currently visible closed M1 history to Android's minute
     * boundary. Values remain screen-relative; this is only a local history for
     * rolling M5 aggregation and is never represented as broker OHLC.
     */
    @Synchronized
    fun seedScreenClosedCandles(
        context: Context,
        pair: String,
        latestClosedOpenTimeMillis: Long,
        candles: List<VisualCandle>
    ) {
        if (latestClosedOpenTimeMillis <= 0L || candles.isEmpty()) return
        val ordered = candles.sortedBy { it.x }.takeLast(300)
        if (ordered.any {
                !it.open.isFinite() || !it.high.isFinite() || !it.low.isFinite() || !it.close.isFinite() ||
                    it.high <= it.low || it.high < max(it.open, it.close) || it.low > min(it.open, it.close)
            }) return

        val canonical = canonicalPair(pair)
        val db = Database(context.applicationContext).writableDatabase
        db.beginTransaction()
        try {
            ordered.forEachIndexed { index, candle ->
                val timestamp = latestClosedOpenTimeMillis -
                    (ordered.lastIndex - index) * 60_000L
                val values = ContentValues().apply {
                    put("pair", canonical)
                    put("timeframe", "M1")
                    put("timestamp_ms", timestamp)
                    put("open", candle.open)
                    put("high", candle.high)
                    put("low", candle.low)
                    put("close", candle.close)
                    put("source", "SCREEN_ESTIMATED_M1")
                }
                db.insertWithOnConflict(
                    ARCHIVE_TABLE, null, values, SQLiteDatabase.CONFLICT_REPLACE
                )
            }
            db.execSQL(
                "DELETE FROM $ARCHIVE_TABLE WHERE pair=? AND timeframe=? AND id NOT IN " +
                    "(SELECT id FROM $ARCHIVE_TABLE WHERE pair=? AND timeframe=? " +
                    "ORDER BY timestamp_ms DESC LIMIT 50000)",
                arrayOf(canonical, "M1", canonical, "M1")
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
            db.close()
        }
    }

    /** Reads only screen-derived M1 bars for the selected pair, newest 1,500 at most. */
    @Synchronized
    fun loadScreenM1History(
        context: Context,
        pair: String,
        limit: Int = 1_500
    ): List<ScreenM1Candle> {
        val safeLimit = limit.coerceIn(FiveMinuteTrendEntryEngine.MIN_M1_CANDLES, 5_000)
        val db = Database(context.applicationContext).readableDatabase
        val result = mutableListOf<ScreenM1Candle>()
        try {
            db.rawQuery(
                "SELECT timestamp_ms,open,high,low,close FROM $ARCHIVE_TABLE " +
                    "WHERE pair=? AND timeframe='M1' AND source='SCREEN_ESTIMATED_M1' " +
                    "ORDER BY timestamp_ms DESC LIMIT ?",
                arrayOf(canonicalPair(pair), safeLimit.toString())
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    result.add(
                        ScreenM1Candle(
                            timestampMillis = cursor.getLong(0),
                            open = cursor.getDouble(1),
                            high = cursor.getDouble(2),
                            low = cursor.getDouble(3),
                            close = cursor.getDouble(4)
                        )
                    )
                }
            }
        } finally {
            db.close()
        }
        return result.asReversed()
    }

    /**
     * Stores only the newest closed candle detected visually. Its minute timestamp
     * is estimated from Android's clock and values are chart-relative screen geometry,
     * not broker OHLC. These rows are never merged into CSV training labels.
     */
    @Synchronized
    fun recordScreenClosedCandle(
        context: Context,
        pair: String,
        timeframe: String,
        estimatedOpenTimeMillis: Long,
        candle: VisualCandle
    ) {
        if (timeframe.uppercase(Locale.ROOT) != "M1" || estimatedOpenTimeMillis <= 0L) return
        val valid = candle.open.isFinite() && candle.high.isFinite() &&
            candle.low.isFinite() && candle.close.isFinite() &&
            candle.high > candle.low && candle.high >= max(candle.open, candle.close) &&
            candle.low <= min(candle.open, candle.close)
        if (!valid) return
        val db = Database(context.applicationContext).writableDatabase
        try {
            val values = ContentValues().apply {
                put("pair", canonicalPair(pair))
                put("timeframe", "M1")
                put("timestamp_ms", estimatedOpenTimeMillis)
                put("open", candle.open)
                put("high", candle.high)
                put("low", candle.low)
                put("close", candle.close)
                put("source", "SCREEN_ESTIMATED_M1")
            }
            db.insertWithOnConflict(
                ARCHIVE_TABLE, null, values, SQLiteDatabase.CONFLICT_IGNORE
            )
            db.execSQL(
                "DELETE FROM $ARCHIVE_TABLE WHERE pair=? AND timeframe=? AND id NOT IN " +
                    "(SELECT id FROM $ARCHIVE_TABLE WHERE pair=? AND timeframe=? " +
                    "ORDER BY timestamp_ms DESC LIMIT 50000)",
                arrayOf(canonicalPair(pair), "M1", canonicalPair(pair), "M1")
            )
        } finally {
            db.close()
        }
    }

    /**
     * Durable, timestamped OHLC archive. Re-imports update matching timestamps,
     * so repeated API pulls append new candles without duplicating old intervals.
     */
    @Synchronized
    private fun archiveHistory(context: Context, history: OhlcHistory, source: String) {
        val pair = canonicalPair(history.asset)
        val timeframe = history.timeframe.uppercase(Locale.ROOT)
        val db = Database(context).writableDatabase
        db.beginTransaction()
        try {
            history.bars.forEach { candle ->
                val values = ContentValues().apply {
                    put("pair", pair)
                    put("timeframe", timeframe)
                    put("timestamp_ms", candle.timestampMillis)
                    put("open", candle.open)
                    put("high", candle.high)
                    put("low", candle.low)
                    put("close", candle.close)
                    put("source", source)
                }
                db.insertWithOnConflict(
                    ARCHIVE_TABLE, null, values, SQLiteDatabase.CONFLICT_REPLACE
                )
            }
            db.execSQL(
                "DELETE FROM $ARCHIVE_TABLE WHERE pair=? AND timeframe=? AND timestamp_ms NOT IN " +
                    "(SELECT timestamp_ms FROM $ARCHIVE_TABLE WHERE pair=? AND timeframe=? " +
                    "ORDER BY timestamp_ms DESC LIMIT 50000)",
                arrayOf(pair, timeframe, pair, timeframe)
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
            db.close()
        }
    }

    private fun isContinuous(history: OhlcHistory, targetIndex: Int): Boolean {
        val interval = history.expectedIntervalMillis ?: return true
        val start = (targetIndex - 180).coerceAtLeast(1)
        for (index in start..targetIndex) {
            val elapsed = history.bars[index].timestampMillis -
                history.bars[index - 1].timestampMillis
            if (!OhlcCsvImporter.matchesExpectedInterval(elapsed, interval)) return false
        }
        return true
    }

    @Synchronized
    fun retrain(context: Context, pair: String): PairModelTrainingReport {
        val samples = readSamples(context.applicationContext, pair)
        val candidate = PairLearningEngine.train(pair, samples)
            ?: return PairModelTrainingReport(pair, samples.size, 0, null, null, null, false,
                "العينات غير كافية لإعادة تدريب النموذج.")
        if (!candidate.approved) return PairModelTrainingReport(
            pair, candidate.trainedSamples, candidate.validationSamples,
            candidate.validationAccuracy * 100.0, null, candidate.validationLogLoss, false,
            "فشل اختبار التحقق الزمني؛ بقي النموذج السابق دون تغيير."
        )
        val saved = saveBestModel(context.applicationContext, candidate)
        return PairModelTrainingReport(
            pair, candidate.trainedSamples, candidate.validationSamples,
            candidate.validationAccuracy * 100.0, null, candidate.validationLogLoss, saved,
            if (saved) "اجتاز النموذج التحقق الزمني وتم حفظ أفضل نسخة للزوج."
            else "لم يتحسن النموذج الجديد عن أفضل نسخة محفوظة؛ لم يتم استبدالها."
        )
    }

    @Synchronized
    fun sampleCount(context: Context, pair: String): Int {
        val db = Database(context.applicationContext).readableDatabase
        val count = db.rawQuery(
            "SELECT COUNT(DISTINCT created_at) FROM $TABLE WHERE pair=? AND source IN ('LIVE_M1_V3','CSV_M1')",
            arrayOf(canonicalPair(pair))
        ).use {
            if (it.moveToFirst()) it.getInt(0) else 0
        }
        db.close()
        return count
    }

    private fun readSamples(context: Context, pair: String): List<PairModelSample> {
        val db = Database(context).readableDatabase
        val result = mutableListOf<PairModelSample>()
        db.rawQuery(
            "SELECT created_at, technical, sequence, pattern, label, predicted_up FROM $TABLE " +
                "WHERE pair=? AND source IN ('LIVE_M1_V3','CSV_M1') ORDER BY created_at ASC LIMIT ?",
            arrayOf(canonicalPair(pair), MAX_SAMPLES_PER_PAIR.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val technical = decodeArray(cursor.getString(1), PairMlFeatureExtractor.TECHNICAL_SIZE) ?: continue
                val sequence = decodeArray(cursor.getString(2), PairMlFeatureExtractor.SEQUENCE_SIZE) ?: continue
                result.add(PairModelSample(
                    pair = canonicalPair(pair), createdAt = cursor.getLong(0),
                    features = CandleLearningFeatures(technical, sequence, cursor.getString(3) ?: ""),
                    label = cursor.getInt(4), predictedProbability = cursor.getDouble(5)
                ))
            }
        }
        db.close()
        return result
    }

    private fun insertSamples(context: Context, samples: List<PairModelSample>) {
        val db = Database(context).writableDatabase
        db.beginTransaction()
        try {
            val importedPairs = samples.map { canonicalPair(it.pair) }.distinct()
            // Treat the latest imported CSV as the authoritative CSV sample set
            // for each pair. A shorter/corrected re-import must not leave orphaned
            // labels from an older file in the same model-training pool.
            importedPairs.forEach { pair ->
                db.delete(TABLE, "pair=? AND source='CSV_M1'", arrayOf(pair))
            }
            samples.forEach { sample ->
                val values = ContentValues().apply {
                    // Re-importing the same M1 history must replace the sample
                    // for the same candle timestamp, not inflate the training count.
                    put(
                        "sample_key",
                        "CSV_M1|" + canonicalPair(sample.pair) + "|" + sample.createdAt
                    )
                    put("pair", canonicalPair(sample.pair))
                    put("created_at", sample.createdAt)
                    put("technical", encodeArray(sample.features.technical))
                    put("sequence", encodeArray(sample.features.sequence))
                    put("pattern", sample.features.pattern)
                    put("label", sample.label)
                    put("predicted_up", -1.0)
                    put("source", "CSV_M1")
                }
                db.insertWithOnConflict(TABLE, null, values, SQLiteDatabase.CONFLICT_REPLACE)
            }
            samples.map { canonicalPair(it.pair) }.distinct().forEach { pair ->
                // Keep one authoritative M1 sample for each candle timestamp.
                // Imported OHLC replaces a live row if they describe the same bar.
                db.delete(
                    TABLE,
                    "pair=? AND source='LIVE_M1_V3' AND created_at IN " +
                        "(SELECT created_at FROM $TABLE WHERE pair=? AND source='CSV_M1')",
                    arrayOf(pair, pair)
                )
                db.execSQL(
                    "DELETE FROM $TABLE WHERE pair=? AND source='CSV_M1' AND id NOT IN " +
                        "(SELECT MAX(id) FROM $TABLE WHERE pair=? AND source='CSV_M1' GROUP BY created_at)",
                    arrayOf(pair, pair)
                )
                trimPair(db, pair)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
            db.close()
        }
    }

    private fun trimPair(db: SQLiteDatabase, pair: String) {
        db.execSQL(
            "DELETE FROM $TABLE WHERE pair=? AND source IN ('LIVE_M1_V3','CSV_M1') AND id NOT IN " +
                "(SELECT id FROM $TABLE WHERE pair=? AND source IN ('LIVE_M1_V3','CSV_M1') ORDER BY created_at DESC LIMIT ?)",
            arrayOf(pair, pair, MAX_SAMPLES_PER_PAIR)
        )
    }

    private fun updateDrift(context: Context, pair: String) {
        val db = Database(context).readableDatabase
        val probabilities = mutableListOf<Pair<Double, Int>>()
        db.rawQuery(
            "SELECT predicted_up,label FROM $TABLE WHERE pair=? AND source='LIVE_M1_V3' AND predicted_up>=0 ORDER BY created_at DESC LIMIT 50",
            arrayOf(pair)
        ).use {
            while (it.moveToNext()) probabilities.add(it.getDouble(0) to it.getInt(1))
        }
        db.close()
        if (probabilities.size < 30) return
        val brier = probabilities.map { (p, label) ->
            val target = if (label > 0) 1.0 else 0.0
            (p - target) * (p - target)
        }.average()
        val accuracy = probabilities.count { (p, label) -> (p >= 0.5) == (label > 0) }.toDouble() / probabilities.size
        val degraded = brier > 0.30 || accuracy < 0.46
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(DEGRADED_PREFIX + modelKey(pair), degraded).apply()
    }

    private fun saveBestModel(context: Context, candidate: PairModelSnapshot): Boolean {
        if (!candidate.approved) return false
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = modelKey(candidate.pair)
        val current = if (
            prefs.getInt(MODEL_CONTRACT_PREFIX + key, 0) == MODEL_DATA_CONTRACT_VERSION
        ) decodeModel(prefs.getString(MODEL_PREFIX + key, null) ?: "") else null
        val isBetter = current == null || !current.approved ||
            candidate.validationLogLoss < current.validationLogLoss * 0.995
        if (!isBetter) return false
        prefs.edit().putString(MODEL_PREFIX + key, encodeModel(candidate))
            .putInt(MODEL_CONTRACT_PREFIX + key, MODEL_DATA_CONTRACT_VERSION)
            .putBoolean(DEGRADED_PREFIX + key, false).apply()
        return true
    }

    private fun modelKey(pair: String): String =
        AssetDataKey.of(canonicalPair(pair))
    private fun canonicalPair(pair: String): String =
        pair.trim().uppercase(Locale.ROOT).replace(Regex("\\s+"), " ")
    private fun encodeArray(values: List<Double>): String =
        values.joinToString(",") { String.format(Locale.US, "%.6f", it) }
    private fun decodeArray(raw: String, expected: Int): List<Double>? {
        val values = raw.split(',').mapNotNull { it.toDoubleOrNull() }
        return values.takeIf { it.size == expected && it.all(Double::isFinite) }
    }

    private fun encodeModel(model: PairModelSnapshot): String = JSONObject().apply {
        put("pair", model.pair)
        put("base", model.baseLogit)
        put("stumps", JSONArray().apply {
            model.stumps.forEach { stump ->
                put(JSONArray().put(stump.featureIndex).put(stump.threshold).put(stump.leftValue).put(stump.rightValue))
            }
        })
        put("sequenceWeights", JSONArray(model.sequenceWeights))
        put("sequenceBias", model.sequenceBias)
        put("calibrationSlope", model.calibrationSlope)
        put("calibrationIntercept", model.calibrationIntercept)
        put("validationAccuracy", model.validationAccuracy)
        put("validationLogLoss", model.validationLogLoss)
        put("baselineLogLoss", model.baselineLogLoss)
        put("validationBrier", model.validationBrier)
        put("validationSamples", model.validationSamples)
        put("trainedSamples", model.trainedSamples)
        put("approved", model.approved)
        put("externalAccuracy", model.externalAccuracy)
        put("externalLogLoss", model.externalLogLoss)
        put("externalSamples", model.externalSamples)
        put("ensembleWeights", JSONArray(model.ensembleWeights))
        model.tcnModel?.let { tcn ->
            put("tcnModel", JSONObject().apply {
                put("convolutionWeights", JSONArray(tcn.convolutionWeights))
                put("convolutionBiases", JSONArray(tcn.convolutionBiases))
                put("headWeights", JSONArray(tcn.headWeights))
                put("headBias", tcn.headBias)
            })
        }
    }.toString()

    private fun decodeModel(raw: String): PairModelSnapshot? {
        return try {
            val root = JSONObject(raw)
            val stumpsJson = root.getJSONArray("stumps")
            val stumps = (0 until stumpsJson.length()).map { i ->
                val row = stumpsJson.getJSONArray(i)
                DecisionStump(row.getInt(0), row.getDouble(1), row.getDouble(2), row.getDouble(3))
            }
            val weightsJson = root.getJSONArray("sequenceWeights")
            val weights = (0 until weightsJson.length()).map { weightsJson.getDouble(it) }
            val ensembleJson = root.optJSONArray("ensembleWeights")
            val ensembleWeights = if (ensembleJson != null && ensembleJson.length() == 3) {
                (0 until 3).map { ensembleJson.getDouble(it) }
            } else listOf(0.55, 0.45, 0.0)
            val tcnJson = root.optJSONObject("tcnModel")
            val tcn = tcnJson?.let {
                val convolutionWeights = it.optJSONArray("convolutionWeights")
                val convolutionBiases = it.optJSONArray("convolutionBiases")
                val headWeights = it.optJSONArray("headWeights")
                if (convolutionWeights == null || convolutionBiases == null || headWeights == null) null
                else TinyTcnSnapshot(
                    convolutionWeights = (0 until convolutionWeights.length()).map { index -> convolutionWeights.getDouble(index) },
                    convolutionBiases = (0 until convolutionBiases.length()).map { index -> convolutionBiases.getDouble(index) },
                    headWeights = (0 until headWeights.length()).map { index -> headWeights.getDouble(index) },
                    headBias = it.optDouble("headBias", 0.0)
                ).takeIf { candidate -> candidate.isValid() }
            }
            if (weights.size != PairMlFeatureExtractor.SEQUENCE_SIZE ||
                ensembleWeights.size != 3 || ensembleWeights.any { !it.isFinite() || it < 0.0 } ||
                stumps.any { it.featureIndex !in 0 until PairMlFeatureExtractor.TECHNICAL_SIZE }) {
                null
            } else {
                PairModelSnapshot(
                    pair = root.getString("pair"), baseLogit = root.getDouble("base"),
                    stumps = stumps, sequenceWeights = weights,
                    sequenceBias = root.getDouble("sequenceBias"),
                    calibrationSlope = root.getDouble("calibrationSlope"),
                    calibrationIntercept = root.getDouble("calibrationIntercept"),
                    validationAccuracy = root.getDouble("validationAccuracy"),
                    validationLogLoss = root.getDouble("validationLogLoss"),
                    baselineLogLoss = root.getDouble("baselineLogLoss"),
                    validationBrier = root.getDouble("validationBrier"),
                    validationSamples = root.getInt("validationSamples"),
                    trainedSamples = root.getInt("trainedSamples"), approved = root.getBoolean("approved"),
                    externalAccuracy = root.optDouble("externalAccuracy", 0.0),
                    externalLogLoss = root.optDouble("externalLogLoss", 0.0),
                    externalSamples = root.optInt("externalSamples", 0),
                    ensembleWeights = ensembleWeights, tcnModel = tcn
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private class Database(context: Context) : SQLiteOpenHelper(context, DATABASE, null, DATABASE_VERSION) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE $TABLE (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                    "sample_key TEXT NOT NULL UNIQUE," +
                    "pair TEXT NOT NULL," +
                    "created_at INTEGER NOT NULL," +
                    "technical TEXT NOT NULL," +
                    "sequence TEXT NOT NULL," +
                    "pattern TEXT NOT NULL," +
                    "label INTEGER NOT NULL," +
                    "predicted_up REAL NOT NULL DEFAULT -1," +
                    "source TEXT NOT NULL)"
            )
            db.execSQL("CREATE INDEX idx_pair_samples ON $TABLE(pair,created_at)")
            createArchiveTable(db)
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) createArchiveTable(db)
        }

        private fun createArchiveTable(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS $ARCHIVE_TABLE (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                    "pair TEXT NOT NULL," +
                    "timeframe TEXT NOT NULL," +
                    "timestamp_ms INTEGER NOT NULL," +
                    "open REAL NOT NULL," +
                    "high REAL NOT NULL," +
                    "low REAL NOT NULL," +
                    "close REAL NOT NULL," +
                    "source TEXT NOT NULL)"
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS idx_market_candle_unique " +
                    "ON $ARCHIVE_TABLE(pair,timeframe,timestamp_ms)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_market_candle_time " +
                    "ON $ARCHIVE_TABLE(pair,timeframe,timestamp_ms)"
            )
        }
    }
}

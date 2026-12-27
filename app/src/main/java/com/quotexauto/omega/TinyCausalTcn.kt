package com.quotexauto.omega

import kotlin.math.max
import kotlin.math.tanh

/**
 * Compact, fully local causal temporal-convolution model.
 * Three dilated causal convolution blocks (dilation 1, 2, 4), 8 channels each,
 * followed by a small classification head. This is a genuine trainable TCN,
 * not an LSTM and not a wrapper around a remote inference service.
 */
data class TinyTcnSnapshot(
    val convolutionWeights: List<Double>,
    val convolutionBiases: List<Double>,
    val headWeights: List<Double>,
    val headBias: Double
) {
    fun isValid(): Boolean =
        convolutionWeights.size == TinyCausalTcn.WEIGHT_COUNT &&
            convolutionBiases.size == TinyCausalTcn.BIAS_COUNT &&
            headWeights.size == TinyCausalTcn.CHANNELS &&
            convolutionWeights.all { it.isFinite() } &&
            convolutionBiases.all { it.isFinite() } &&
            headWeights.all { it.isFinite() } && headBias.isFinite()
}

object TinyCausalTcn {
    const val CHANNELS = 8
    private const val STEPS = 12
    private const val INPUT_CHANNELS = 4
    private val dilations = intArrayOf(1, 2, 4)
    private val inputChannels = intArrayOf(INPUT_CHANNELS, CHANNELS, CHANNELS)
    const val WEIGHT_COUNT = 64 + 128 + 128
    const val BIAS_COUNT = 24
    private const val EPOCHS = 24
    private const val LEARNING_RATE = 0.012

    private data class ForwardPass(
        val activations: Array<Array<DoubleArray>>,
        val probability: Double
    )

    fun train(samples: List<PairModelSample>): TinyTcnSnapshot? {
        if (samples.size < 120 || samples.any {
                it.features.sequence.size != PairMlFeatureExtractor.SEQUENCE_SIZE ||
                    it.label !in setOf(-1, 1)
            }) return null

        val weights = Array(3) { layer ->
            val count = CHANNELS * inputChannels[layer] * 2
            DoubleArray(count) { index ->
                val scale = 0.20 / kotlin.math.sqrt(inputChannels[layer] * 2.0)
                kotlin.math.sin((index + 1) * 12.9898 + layer * 78.233) * scale
            }
        }
        val biases = Array(3) { DoubleArray(CHANNELS) }
        val headWeights = DoubleArray(CHANNELS) { index ->
            kotlin.math.sin((index + 2) * 7.13) * 0.08
        }
        var headBias = 0.0

        repeat(EPOCHS) { epoch ->
            // Deterministic permutation avoids learning only the chronological
            // ordering while keeping reproducible models and low allocation cost.
            val offset = (epoch * 17) % samples.size
            for (position in samples.indices) {
                val sample = samples[(position + offset) % samples.size]
                val pass = forward(sample.features.sequence, weights, biases, headWeights, headBias)
                val target = if (sample.label > 0) 1.0 else 0.0
                val outputError = pass.probability - target

                val gradWeights = Array(3) { weights[it].let { values -> DoubleArray(values.size) } }
                val gradBiases = Array(3) { DoubleArray(CHANNELS) }
                val gradHead = DoubleArray(CHANNELS)
                for (channel in 0 until CHANNELS) {
                    gradHead[channel] = outputError * pass.activations[2][STEPS - 1][channel]
                }
                val delta = Array(3) { Array(STEPS) { DoubleArray(CHANNELS) } }
                for (channel in 0 until CHANNELS) {
                    delta[2][STEPS - 1][channel] = outputError * headWeights[channel]
                }

                for (layer in 2 downTo 0) {
                    val previous = if (layer == 0) {
                        inputMatrix(sample.features.sequence)
                    } else {
                        pass.activations[layer - 1]
                    }
                    val inCount = inputChannels[layer]
                    val dilation = dilations[layer]
                    for (time in STEPS - 1 downTo 0) {
                        for (out in 0 until CHANNELS) {
                            val activation = pass.activations[layer][time][out]
                            val dz = delta[layer][time][out] * (1.0 - activation * activation)
                            gradBiases[layer][out] += dz
                            for (tap in 0..1) {
                                val sourceTime = time - tap * dilation
                                if (sourceTime < 0) continue
                                for (input in 0 until inCount) {
                                    val index = weightIndex(out, input, tap, inCount)
                                    gradWeights[layer][index] += dz * previous[sourceTime][input]
                                    if (layer > 0) {
                                        delta[layer - 1][sourceTime][input] += dz * weights[layer][index]
                                    }
                                }
                            }
                        }
                    }
                }

                for (channel in 0 until CHANNELS) {
                    headWeights[channel] = (headWeights[channel] - LEARNING_RATE * (
                        gradHead[channel] + 0.0005 * headWeights[channel]
                    )).coerceIn(-3.0, 3.0)
                }
                headBias = (headBias - LEARNING_RATE * outputError).coerceIn(-3.0, 3.0)
                for (layer in 0..2) {
                    for (index in weights[layer].indices) {
                        weights[layer][index] = (weights[layer][index] - LEARNING_RATE * (
                            gradWeights[layer][index] + 0.0005 * weights[layer][index]
                        )).coerceIn(-3.5, 3.5)
                    }
                    for (channel in 0 until CHANNELS) {
                        biases[layer][channel] = (biases[layer][channel] -
                            LEARNING_RATE * gradBiases[layer][channel]).coerceIn(-3.0, 3.0)
                    }
                }
            }
        }

        val snapshot = TinyTcnSnapshot(
            convolutionWeights = weights.flatMap { it.toList() },
            convolutionBiases = biases.flatMap { it.toList() },
            headWeights = headWeights.toList(),
            headBias = headBias
        )
        return snapshot.takeIf { it.isValid() }
    }

    fun predict(features: CandleLearningFeatures, snapshot: TinyTcnSnapshot): Double? {
        if (!snapshot.isValid() || features.sequence.size != PairMlFeatureExtractor.SEQUENCE_SIZE ||
            features.sequence.any { !it.isFinite() }) return null
        val weights = decodeWeights(snapshot.convolutionWeights)
        val biases = decodeBiases(snapshot.convolutionBiases)
        return forward(features.sequence, weights, biases, snapshot.headWeights.toDoubleArray(), snapshot.headBias)
            .probability
    }

    private fun forward(
        sequence: List<Double>,
        weights: Array<DoubleArray>,
        biases: Array<DoubleArray>,
        headWeights: DoubleArray,
        headBias: Double
    ): ForwardPass {
        var previous = inputMatrix(sequence)
        val activations = Array(3) { Array(STEPS) { DoubleArray(CHANNELS) } }
        for (layer in 0..2) {
            val inCount = inputChannels[layer]
            val dilation = dilations[layer]
            for (time in 0 until STEPS) {
                for (out in 0 until CHANNELS) {
                    var value = biases[layer][out]
                    for (tap in 0..1) {
                        val sourceTime = time - tap * dilation
                        if (sourceTime < 0) continue
                        for (input in 0 until inCount) {
                            value += previous[sourceTime][input] *
                                weights[layer][weightIndex(out, input, tap, inCount)]
                        }
                    }
                    activations[layer][time][out] = tanh(value)
                }
            }
            previous = activations[layer]
        }
        var logit = headBias
        for (channel in 0 until CHANNELS) {
            logit += headWeights[channel] * activations[2][STEPS - 1][channel]
        }
        return ForwardPass(activations, sigmoid(logit))
    }

    private fun inputMatrix(sequence: List<Double>): Array<DoubleArray> =
        Array(STEPS) { time ->
            DoubleArray(INPUT_CHANNELS) { channel ->
                sequence[time * INPUT_CHANNELS + channel].coerceIn(-1.0, 1.0)
            }
        }

    private fun decodeWeights(flat: List<Double>): Array<DoubleArray> {
        var offset = 0
        return Array(3) { layer ->
            val size = CHANNELS * inputChannels[layer] * 2
            DoubleArray(size) { index -> flat[offset + index] }.also { offset += size }
        }
    }

    private fun decodeBiases(flat: List<Double>): Array<DoubleArray> =
        Array(3) { layer -> DoubleArray(CHANNELS) { channel -> flat[layer * CHANNELS + channel] } }

    private fun weightIndex(out: Int, input: Int, tap: Int, inCount: Int): Int =
        (out * inCount + input) * 2 + tap

    private fun sigmoid(value: Double): Double =
        1.0 / (1.0 + kotlin.math.exp(-value.coerceIn(-16.0, 16.0)))
}

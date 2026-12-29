package com.quotexauto.omega

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.sin

class PairLearningEngineTest {
    private fun bars(seed: Int, size: Int = 90): List<VisualCandle> {
        var price = 100.0 + seed
        return (0 until size).map { i ->
            val wave = sin((i + seed) * 0.19) * 0.35
            val drift = if ((i + seed) % 17 < 9) 0.20 else -0.12
            val open = price
            val close = open + drift + wave
            val high = maxOf(open, close) + 0.12
            val low = minOf(open, close) - 0.12
            price = close
            VisualCandle(i, open, high, low, close, close >= open)
        }
    }

    @Test
    fun featureExtractorProducesStableSizedTechnicalAndSequenceVectors() {
        val features = PairMlFeatureExtractor.extract(bars(1))
        assertNotNull(features)
        assertEquals(PairMlFeatureExtractor.TECHNICAL_SIZE, features!!.technical.size)
        assertEquals(PairMlFeatureExtractor.SEQUENCE_SIZE, features.sequence.size)
        assertTrue(features.technical.all { it.isFinite() })
        assertTrue(features.sequence.all { it.isFinite() })
    }

    @Test
    fun encodedFeaturesRoundTrip() {
        val original = PairMlFeatureExtractor.extract(bars(2))!!
        val decoded = CandleLearningFeatures.decode(original.encode())
        assertNotNull(decoded)
        assertEquals(original.technical.size, decoded!!.technical.size)
        assertEquals(original.sequence.size, decoded.sequence.size)
        assertEquals(original.pattern, decoded.pattern)
    }

    @Test
    fun modelRefusesSmallTrainingSets() {
        val features = PairMlFeatureExtractor.extract(bars(3))!!
        val samples = (0 until 80).map {
            PairModelSample("EUR/USD OTC", it.toLong(), features, if (it % 2 == 0) 1 else -1)
        }
        assertNull(PairLearningEngine.train("EUR/USD OTC", samples))
    }

    @Test
    fun modelUsesChronologicalSplitAndCalibratedProbabilitiesWhenTrained() {
        val samples = (0 until 360).map { i ->
            val features = PairMlFeatureExtractor.extract(bars(i % 41, 90))!!
            val signal = features.technical[0] * 0.45 +
                features.technical[10] * 0.35 +
                features.sequence.takeLast(12).sum() * 0.02
            PairModelSample("EUR/USD OTC", i.toLong(), features, if (signal >= 0) 1 else -1)
        }
        val model = PairLearningEngine.train("EUR/USD OTC", samples)
        assertNotNull(model)
        assertTrue(model!!.validationSamples >= 30)
        assertEquals(PairMlFeatureExtractor.SEQUENCE_SIZE, model.sequenceWeights.size)
        assertTrue(model.calibrationSlope in 0.15..3.5)
        assertEquals(3, model.ensembleWeights.size)
        assertEquals(1.0, model.ensembleWeights.sum(), 0.0001)
        assertTrue(model.tcnModel?.isValid() == true)
        val prediction = PairLearningEngine.predict(samples.last().features, model.copy(approved = true))
        assertNotNull(prediction)
        assertTrue(prediction!!.probabilityUp in 0.01..0.99)
        assertTrue(prediction.modelAgreementPercent in 0..100)
        assertTrue(prediction.ensembleWeights.sum() in 0.99..1.01)
    }

    @Test
    fun modelTrainingAcceptsOnlyTheM1TimeframeUsedByLiveSignals() {
        assertTrue(PairLearningEngine.canTrainImportedHistory("M1"))
        assertTrue(!PairLearningEngine.canTrainImportedHistory("M4"))
        assertTrue(!PairLearningEngine.canTrainImportedHistory("M5"))
        assertTrue(!PairLearningEngine.canTrainImportedHistory("H1"))
    }

    @Test
    fun shortHistoryCannotProduceLearningFeatures() {
        assertNull(PairMlFeatureExtractor.extract(bars(4, 20)))
    }
}

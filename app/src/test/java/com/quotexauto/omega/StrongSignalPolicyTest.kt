package com.quotexauto.omega

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StrongSignalPolicyTest {
    private fun strongDecision() = IndicatorDecision(
        signal = "UP", rsi = 61.0, emaTrend = "UP", macdTrend = "UP",
        reason = "strong test", closedCandles = 40, strengthScore = 90,
        instantTrend = "صاعد", overallTrend = "صاعد",
        trendFeature = 0.31, momentumFeature = 0.24, priceActionFeature = 0.17,
        marketRegime = "TRENDING"
    )

    private fun goodDiagnostics() = FrameDiagnostics(
        acceptedCandles = 41, detectionQuality = 0.92, geometryQuality = 0.88,
        rejectedCandles = 0, trackingContinuity = 0.91, visualFreezeFrames = 0
    )

    @Test fun acceptsOnlyStrongMultiSourceCandidate() {
        val result = StrongSignalPolicy.assess(strongDecision(), goodDiagnostics())
        assertTrue(result.eligible)
        assertTrue(result.technicalAgreementPercent >= 75)
        assertTrue(result.reliabilityPercent >= StrongSignalPolicy.MIN_RELIABILITY)
    }

    @Test fun rejectsWeakCandidateInsteadOfForcingDirection() {
        val result = StrongSignalPolicy.assess(
            strongDecision().copy(strengthScore = 78), goodDiagnostics()
        )
        assertFalse(result.eligible)
        assertTrue(result.rejectionReasons.any { it.contains("القوة الفنية") })
    }

    @Test fun rejectsConflictingMomentumAndIndicators() {
        val result = StrongSignalPolicy.assess(
            strongDecision().copy(macdTrend = "DOWN", momentumFeature = -0.2),
            goodDiagnostics()
        )
        assertFalse(result.eligible)
        assertTrue(result.rejectionReasons.any { it.contains("MACD") })
        assertTrue(result.rejectionReasons.any { it.contains("الزخم") })
    }

    @Test fun rejectsLowVisionQualityFrozenChartAndBadGeometry() {
        val result = StrongSignalPolicy.assess(
            strongDecision(),
            goodDiagnostics().copy(
                detectionQuality = 0.50, geometryQuality = 0.40,
                trackingContinuity = 0.30, visualFreezeFrames = 4,
                rejectedCandles = 12
            )
        )
        assertFalse(result.eligible)
        assertTrue(result.rejectionReasons.size >= 4)
    }

    @Test fun rejectsModelThatOpposesTechnicalDirection() {
        val model = PairModelPrediction(
            probabilityUp = 0.42, probabilityDown = 0.58, confidence = 0.58,
            patternLabel = "test", validationAccuracy = 0.61,
            modelSamples = 700, modelAgreementPercent = 80
        )
        val result = StrongSignalPolicy.assess(
            strongDecision().copy(modelPrediction = model), goodDiagnostics()
        )
        assertFalse(result.eligible)
        assertTrue(result.rejectionReasons.any { it.contains("نموذج الزوج") })
    }
}

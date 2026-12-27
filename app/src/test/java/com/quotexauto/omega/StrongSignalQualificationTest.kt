package com.quotexauto.omega

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StrongSignalQualificationTest {
    private fun strongDecision(
        direction: String = "UP",
        score: Int = 91,
        regime: String = "اتجاه صاعد"
    ) = IndicatorDecision(
        signal = direction,
        rsi = if (direction == "UP") 62.0 else 38.0,
        emaTrend = direction,
        macdTrend = direction,
        reason = "strong test",
        closedCandles = 60,
        directionBias = if (direction == "UP") "صاعد" else "هابط",
        strengthScore = score,
        instantTrend = if (direction == "UP") "صاعد" else "هابط",
        overallTrend = if (direction == "UP") "صاعد" else "هابط",
        trendFeature = if (direction == "UP") 0.72 else -0.72,
        momentumFeature = if (direction == "UP") 0.61 else -0.61,
        priceActionFeature = if (direction == "UP") 0.44 else -0.44,
        secondaryFeature = if (direction == "UP") 0.30 else -0.30,
        marketRegime = regime,
        volatilityRatio = 1.0
    )

    private fun goodDiagnostics() = FrameDiagnostics(
        acceptedCandles = 61,
        detectionQuality = 0.95,
        geometryQuality = 0.93,
        rejectedCandles = 0,
        trackingContinuity = 0.92,
        visualFreezeFrames = 0
    )

    @Test
    fun acceptsOnlyWhenAllStrongIndependentConditionsAgree() {
        val result = StrongSignalQualification.evaluate(
            strongDecision(), goodDiagnostics(), closedCandleCount = 60
        )
        assertTrue(result.accepted)
        assertTrue(result.agreementPercent >= 80)
        assertTrue(result.reliabilityPercent >= 82)
        assertTrue(result.alignedCoreGroups >= 3)
    }

    @Test
    fun rejectsWeakScoreEvenWhenDirectionIndicatorsAgree() {
        val result = StrongSignalQualification.evaluate(
            strongDecision(score = 80), goodDiagnostics(), 60
        )
        assertFalse(result.accepted)
        assertTrue(result.summary().contains("القوة الفنية"))
    }

    @Test
    fun rejectsSidewaysMarketAndInsufficientHistory() {
        val sideways = StrongSignalQualification.evaluate(
            strongDecision(regime = "عرضي"), goodDiagnostics(), 60
        )
        val short = StrongSignalQualification.evaluate(
            strongDecision(), goodDiagnostics(), 25
        )
        assertFalse(sideways.accepted)
        assertFalse(short.accepted)
    }

    @Test
    fun rejectsPoorVisualGeometryAndFrozenChart() {
        val badVision = goodDiagnostics().copy(
            detectionQuality = 0.60,
            geometryQuality = 0.40,
            trackingContinuity = 0.30,
            visualFreezeFrames = 8
        )
        val result = StrongSignalQualification.evaluate(strongDecision(), badVision, 60)
        assertFalse(result.accepted)
        assertTrue(result.summary().contains("جودة اكتشاف الشموع"))
    }

    @Test
    fun supportsDownDirectionWithMatchingIndependentIndicators() {
        val result = StrongSignalQualification.evaluate(
            strongDecision(direction = "DOWN", regime = "اتجاه هابط"),
            goodDiagnostics(),
            60
        )
        assertTrue(result.accepted)
    }
}

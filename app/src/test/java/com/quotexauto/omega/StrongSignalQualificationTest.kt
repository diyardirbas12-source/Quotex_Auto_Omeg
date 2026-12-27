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

    private fun structure(
        direction: String = "UP",
        score: Double = 0.72,
        falseBreakout: String? = null
    ) = StructureContext(
        regime = if (direction == "UP") "اتجاهي صاعد" else "اتجاهي هابط",
        event = if (direction == "UP") "BOS UP" else "BOS DOWN",
        sweep = null,
        fvg = null,
        zone = null,
        momentumWeak = false,
        direction = direction,
        score = if (direction == "UP") score else -score,
        falseBreakout = falseBreakout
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
            strongDecision(), goodDiagnostics(), closedCandleCount = 60, structure = structure()
        )
        assertTrue(result.accepted)
        assertTrue(result.agreementPercent >= 80)
        assertTrue(result.reliabilityPercent >= 82)
        assertTrue(result.alignedCoreGroups >= 3)
    }

    @Test
    fun threeOfFourCoreGroupsCanPassButTwoCannot() {
        val threeAligned = strongDecision().copy(secondaryFeature = 0.0)
        val result = StrongSignalQualification.evaluate(
            threeAligned, goodDiagnostics(), 60, structure()
        )
        assertTrue(result.accepted)
        assertTrue(result.alignedCoreGroups == 3)

        val twoAligned = strongDecision().copy(
            momentumFeature = 0.0,
            secondaryFeature = 0.0
        )
        val rejected = StrongSignalQualification.evaluate(
            twoAligned, goodDiagnostics(), 60, structure()
        )
        assertFalse(rejected.accepted)
        assertTrue(rejected.summary().contains("المجموعات الفنية"))
    }

    @Test
    fun rejectsWeakScoreEvenWhenDirectionIndicatorsAgree() {
        val result = StrongSignalQualification.evaluate(
            strongDecision(score = 80), goodDiagnostics(), 60, structure()
        )
        assertFalse(result.accepted)
        assertTrue(result.summary().contains("القوة الفنية"))
    }

    @Test
    fun rejectsSidewaysMarketAndInsufficientHistory() {
        val sideways = StrongSignalQualification.evaluate(
            strongDecision(regime = "عرضي"), goodDiagnostics(), 60, structure()
        )
        val short = StrongSignalQualification.evaluate(
            strongDecision(), goodDiagnostics(), 49, structure()
        )
        assertFalse(sideways.accepted)
        assertFalse(short.accepted)
        assertTrue(short.summary().contains("50"))
    }

    @Test
    fun rejectsContradictoryOrWeakMarketStructure() {
        val opposite = StrongSignalQualification.evaluate(
            strongDecision(), goodDiagnostics(), 60, structure(direction = "DOWN")
        )
        val weak = StrongSignalQualification.evaluate(
            strongDecision(), goodDiagnostics(), 60, structure(score = 0.18)
        )
        assertFalse(opposite.accepted)
        assertFalse(weak.accepted)
        assertTrue(opposite.summary().contains("بنية السوق"))
    }

    @Test
    fun rejectsWeakeningOrReversingMarketStructure() {
        val weakening = StrongSignalQualification.evaluate(
            strongDecision(), goodDiagnostics(), 60,
            structure().copy(momentumWeak = true)
        )
        val reversal = StrongSignalQualification.evaluate(
            strongDecision(), goodDiagnostics(), 60,
            structure().copy(reversalWarning = "تحذير انعكاس هابط")
        )
        assertFalse(weakening.accepted)
        assertFalse(reversal.accepted)
    }

    @Test
    fun rejectsFalseBreakoutsAndPoorVisualGeometry() {
        val falseBreakout = StrongSignalQualification.evaluate(
            strongDecision(), goodDiagnostics(), 60,
            structure(falseBreakout = "اختراق صاعد كاذب")
        )
        val badVision = goodDiagnostics().copy(
            detectionQuality = 0.60,
            geometryQuality = 0.40,
            trackingContinuity = 0.30,
            visualFreezeFrames = 8
        )
        val poorVision = StrongSignalQualification.evaluate(
            strongDecision(), badVision, 60, structure()
        )
        assertFalse(falseBreakout.accepted)
        assertFalse(poorVision.accepted)
        assertTrue(poorVision.summary().contains("جودة اكتشاف الشموع"))
    }

    @Test
    fun supportsDownDirectionWithMatchingIndependentIndicators() {
        val result = StrongSignalQualification.evaluate(
            strongDecision(direction = "DOWN", regime = "اتجاه هابط"),
            goodDiagnostics(),
            60,
            structure(direction = "DOWN")
        )
        assertTrue(result.accepted)
    }
}

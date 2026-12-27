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

    private fun twoMinute(direction: String = "UP"): TwoMinuteTrendAssessment {
        val candles = if (direction == "UP") listOf(
            VisualCandle(0, 40.0, 42.0, 39.0, 41.0, true),
            VisualCandle(1, 41.0, 44.0, 40.0, 43.0, true)
        ) else listOf(
            VisualCandle(0, 43.0, 44.0, 41.0, 42.0, false),
            VisualCandle(1, 42.0, 43.0, 39.0, 40.0, false)
        )
        return TwoMinuteTrendConfirmation.evaluate(candles)
    }

    private fun goodDiagnostics() = FrameDiagnostics(
        acceptedCandles = 61,
        detectionQuality = 0.95,
        geometryQuality = 0.93,
        rejectedCandles = 0,
        trackingContinuity = 0.92,
        visualFreezeFrames = 0
    )

    private fun assess(
        decision: IndicatorDecision = strongDecision(),
        diagnostics: FrameDiagnostics = goodDiagnostics(),
        candleCount: Int = 60,
        market: StructureContext = structure(),
        recentTwoMinutes: TwoMinuteTrendAssessment = twoMinute()
    ) = StrongSignalQualification.evaluate(
        decision, diagnostics, candleCount, market, recentTwoMinutes
    )

    @Test
    fun acceptsOnlyWhenAllStrongIndependentConditionsAgree() {
        val result = assess()
        assertTrue(result.accepted)
        assertTrue(result.agreementPercent >= 80)
        assertTrue(result.reliabilityPercent >= 82)
        assertTrue(result.alignedCoreGroups >= 3)
    }

    @Test
    fun threeOfFourCoreGroupsCanPassButTwoCannot() {
        val threeAligned = assess(decision = strongDecision().copy(secondaryFeature = 0.0))
        assertTrue(threeAligned.accepted)
        assertTrue(threeAligned.alignedCoreGroups == 3)

        val twoAligned = assess(decision = strongDecision().copy(
            momentumFeature = 0.0,
            secondaryFeature = 0.0
        ))
        assertFalse(twoAligned.accepted)
        assertTrue(twoAligned.summary().contains("المجموعات الفنية"))
    }

    @Test
    fun rejectsWeakScoreEvenWhenDirectionIndicatorsAgree() {
        val result = assess(decision = strongDecision(score = 80))
        assertFalse(result.accepted)
        assertTrue(result.summary().contains("القوة الفنية"))
    }

    @Test
    fun rejectsSidewaysMarketAndInsufficientHistory() {
        val sideways = assess(decision = strongDecision(regime = "عرضي"))
        val short = assess(candleCount = 49)
        assertFalse(sideways.accepted)
        assertFalse(short.accepted)
        assertTrue(short.summary().contains("50"))
    }

    @Test
    fun rejectsContradictoryOrWeakMarketStructure() {
        val opposite = assess(market = structure(direction = "DOWN"))
        val weak = assess(market = structure(score = 0.18))
        assertFalse(opposite.accepted)
        assertFalse(weak.accepted)
        assertTrue(opposite.summary().contains("بنية السوق"))
    }

    @Test
    fun rejectsWeakeningOrReversingMarketStructure() {
        val weakening = assess(market = structure().copy(momentumWeak = true))
        val reversal = assess(market = structure().copy(reversalWarning = "تحذير انعكاس هابط"))
        assertFalse(weakening.accepted)
        assertFalse(reversal.accepted)
    }

    @Test
    fun rejectsFalseBreakoutsAndPoorVisualGeometry() {
        val falseBreakout = assess(market = structure(falseBreakout = "اختراق صاعد كاذب"))
        val badVision = goodDiagnostics().copy(
            detectionQuality = 0.60,
            geometryQuality = 0.40,
            trackingContinuity = 0.30,
            visualFreezeFrames = 8
        )
        val poorVision = assess(diagnostics = badVision)
        assertFalse(falseBreakout.accepted)
        assertFalse(poorVision.accepted)
        assertTrue(poorVision.summary().contains("جودة اكتشاف الشموع"))
    }

    @Test
    fun rejectsTwoMinuteConfirmationOpposingTheM1Signal() {
        val result = assess(recentTwoMinutes = twoMinute("DOWN"))
        assertFalse(result.accepted)
        assertTrue(result.summary().contains("آخر دقيقتين"))
    }

    @Test
    fun supportsDownDirectionWithMatchingIndependentIndicators() {
        val result = assess(
            decision = strongDecision(direction = "DOWN", regime = "اتجاه هابط"),
            market = structure(direction = "DOWN"),
            recentTwoMinutes = twoMinute("DOWN")
        )
        assertTrue(result.accepted)
    }
}

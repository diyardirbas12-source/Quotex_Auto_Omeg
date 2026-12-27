package com.quotexauto.omega

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StrongSignalGateTest {
    private fun decision(
        direction: String = "UP",
        score: Int = 91,
        bars: Int = 55,
        regime: String = if (direction == "UP") "اتجاه صاعد" else "اتجاه هابط"
    ) = IndicatorDecision(
        signal = direction,
        rsi = if (direction == "UP") 62.0 else 38.0,
        emaTrend = direction,
        macdTrend = direction,
        reason = "test",
        closedCandles = bars,
        strengthScore = score,
        instantTrend = if (direction == "UP") "صاعد" else "هابط",
        overallTrend = if (direction == "UP") "صاعد" else "هابط",
        trendFeature = if (direction == "UP") 0.65 else -0.65,
        momentumFeature = if (direction == "UP") 0.50 else -0.50,
        priceActionFeature = if (direction == "UP") 0.35 else -0.35,
        secondaryFeature = if (direction == "UP") 0.28 else -0.28,
        marketRegime = regime
    )

    private fun diagnostics() = FrameDiagnostics(
        acceptedCandles = 58,
        detectionQuality = 0.95,
        geometryQuality = 0.94,
        rejectedCandles = 1,
        trackingContinuity = 0.92
    )

    @Test fun acceptsOnlyStrongMultiSourceAndMatureSetup() {
        val result = StrongSignalGate.evaluate(decision(), decision(), diagnostics())
        assertTrue(result.accepted)
        assertTrue(result.qualityScore >= 85)
        assertTrue(result.confirmationReasons.isNotEmpty())
    }

    @Test fun rejectsWeakTechnicalStrength() {
        val result = StrongSignalGate.evaluate(decision(score = 80), decision(), diagnostics())
        assertFalse(result.accepted)
        assertTrue(result.rejectionReasons.any { it.contains("القوة الفنية") })
    }

    @Test fun rejectsClosedCandlesThatDisagree() {
        val result = StrongSignalGate.evaluate(decision(), decision("DOWN"), diagnostics())
        assertFalse(result.accepted)
        assertTrue(result.rejectionReasons.any { it.contains("الشموع المغلقة") })
    }

    @Test fun rejectsShortHistory() {
        val result = StrongSignalGate.evaluate(decision(bars = 34), decision(bars = 34), diagnostics())
        assertFalse(result.accepted)
        assertTrue(result.rejectionReasons.any { it.contains("50 شمعة") })
    }

    @Test fun rejectsRangeOrOppositeRegime() {
        val result = StrongSignalGate.evaluate(
            decision(regime = "عرضي"), decision(), diagnostics()
        )
        assertFalse(result.accepted)
        assertTrue(result.rejectionReasons.any { it.contains("ليس في اتجاه واضح") })
    }

    @Test fun rejectsFrozenChartAndWeakTracking() {
        val weakDiagnostics = diagnostics().copy(
            visualFreezeFrames = 7,
            trackingContinuity = 0.4
        )
        val result = StrongSignalGate.evaluate(decision(), decision(), weakDiagnostics)
        assertFalse(result.accepted)
        assertTrue(result.rejectionReasons.any { it.contains("متجمّد") })
        assertTrue(result.rejectionReasons.any { it.contains("تتبع") })
    }
}

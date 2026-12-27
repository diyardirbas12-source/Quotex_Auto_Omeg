package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Test

class SignalQualityDiagnosticsTest {
    @Test fun agreementAndReliabilityAreSeparateMetrics() {
        val decision = IndicatorDecision(
            signal = "UP", rsi = 62.0, emaTrend = "UP", macdTrend = "UP",
            reason = "test", closedCandles = 40, instantTrend = "صاعد",
            overallTrend = "هابط", strengthScore = 82
        )
        val diagnostics = FrameDiagnostics(
            acceptedCandles = 30, detectionQuality = 0.90
        )
        val report = SignalQualityDiagnostics.evaluate(decision, diagnostics)
        assertEquals(75, report.agreementPercent)
        assertEquals(86, report.reliabilityPercent)
        assertEquals(3, report.directionVotes)
        assertEquals(4, report.availableVotes)
    }
}

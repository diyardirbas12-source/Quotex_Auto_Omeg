package com.quotexauto.omega

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalFrameQualityGateTest {
    private fun diagnostics() = FrameDiagnostics(
        acceptedCandles = 51,
        detectionQuality = 0.90,
        geometryQuality = 0.88,
        rejectedCandles = 4,
        trackingContinuity = 0.84,
        visualFreezeFrames = 0
    )

    @Test
    fun acceptsOnlyACompleteStableAndCleanFrame() {
        val result = SignalFrameQualityGate.evaluate(diagnostics(), 50, 50)
        assertTrue(result.accepted)
        assertTrue(result.qualityPercent >= 80)
    }

    @Test
    fun rejectsMissingFormingCandleOrInsufficientHistory() {
        val noForming = diagnostics().copy(acceptedCandles = 50)
        assertFalse(SignalFrameQualityGate.evaluate(noForming, 50, 50).accepted)
        assertFalse(SignalFrameQualityGate.evaluate(diagnostics(), 49, 50).accepted)
    }

    @Test
    fun rejectsLowDetectionGeometryOrTrackingQuality() {
        assertFalse(SignalFrameQualityGate.evaluate(
            diagnostics().copy(detectionQuality = 0.69), 50, 50
        ).accepted)
        assertFalse(SignalFrameQualityGate.evaluate(
            diagnostics().copy(geometryQuality = 0.69), 50, 50
        ).accepted)
        assertFalse(SignalFrameQualityGate.evaluate(
            diagnostics().copy(trackingContinuity = 0.59), 50, 50
        ).accepted)
    }

    @Test
    fun rejectsExcessiveRejectedComponentsAndFrozenFrames() {
        assertFalse(SignalFrameQualityGate.evaluate(
            diagnostics().copy(rejectedCandles = 23), 50, 50
        ).accepted)
        assertFalse(SignalFrameQualityGate.evaluate(
            diagnostics().copy(visualFreezeFrames = 7), 50, 50
        ).accepted)
    }

    @Test
    fun rejectsNonFiniteDiagnosticValues() {
        assertFalse(SignalFrameQualityGate.evaluate(
            diagnostics().copy(geometryQuality = Double.NaN), 50, 50
        ).accepted)
    }
}

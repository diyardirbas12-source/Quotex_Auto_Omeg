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
        val result = SignalFrameQualityGate.evaluate(diagnostics(), 40, 40)
        assertTrue(result.accepted)
        assertTrue(result.qualityPercent >= 80)
    }

    @Test
    fun rejectsMissingFormingCandleOrInsufficientHistory() {
        val noForming = diagnostics().copy(acceptedCandles = 40)
        assertFalse(SignalFrameQualityGate.evaluate(noForming, 40, 40).accepted)
        assertFalse(SignalFrameQualityGate.evaluate(diagnostics(), 39, 40).accepted)
    }

    @Test
    fun acceptsOnlyFramesAtOrAboveTheConservativeVisualThresholds() {
        assertTrue(SignalFrameQualityGate.evaluate(
            diagnostics().copy(detectionQuality = 0.80), 40, 40
        ).accepted)
        assertTrue(SignalFrameQualityGate.evaluate(
            diagnostics().copy(geometryQuality = 0.75), 40, 40
        ).accepted)
        assertTrue(SignalFrameQualityGate.evaluate(
            diagnostics().copy(trackingContinuity = 0.55), 40, 40
        ).accepted)
    }

    @Test
    fun rejectsFramesBelowAnyConservativeVisualThreshold() {
        assertFalse(SignalFrameQualityGate.evaluate(
            diagnostics().copy(detectionQuality = 0.79), 40, 40
        ).accepted)
        assertFalse(SignalFrameQualityGate.evaluate(
            diagnostics().copy(geometryQuality = 0.74), 40, 40
        ).accepted)
        assertFalse(SignalFrameQualityGate.evaluate(
            diagnostics().copy(trackingContinuity = 0.54), 40, 40
        ).accepted)
    }

    @Test
    fun rejectsNegativeDiagnosticCountersAndTooManyFreezeFrames() {
        assertFalse(SignalFrameQualityGate.evaluate(
            diagnostics().copy(acceptedCandles = -1), 40, 40
        ).accepted)
        assertFalse(SignalFrameQualityGate.evaluate(
            diagnostics().copy(rejectedCandles = -1), 40, 40
        ).accepted)
        assertFalse(SignalFrameQualityGate.evaluate(
            diagnostics().copy(visualFreezeFrames = SignalFrameQualityGate.MAX_FREEZE_FRAMES + 1),
            40, 40
        ).accepted)
    }

    @Test
    fun rejectsExcessiveRejectedComponentsAndFrozenFrames() {
        assertFalse(SignalFrameQualityGate.evaluate(
            diagnostics().copy(rejectedCandles = 52), 40, 40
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

package com.quotexauto.omega

import org.junit.Assert.assertEquals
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
        assertFalse(SignalFrameQualityGate.evaluate(diagnostics(), 40, 0).accepted)
    }

    @Test
    fun acceptsFramesAtTheAdaptiveVisualThresholds() {
        val base = diagnostics()
        assertTrue(SignalFrameQualityGate.evaluate(
            base.copy(detectionQuality = SignalFrameQualityGate.MIN_DETECTION_QUALITY), 40, 40
        ).accepted)
        assertTrue(SignalFrameQualityGate.evaluate(
            base.copy(geometryQuality = SignalFrameQualityGate.MIN_GEOMETRY_QUALITY), 40, 40
        ).accepted)
        assertTrue(SignalFrameQualityGate.evaluate(
            base.copy(trackingContinuity = SignalFrameQualityGate.MIN_TRACKING_CONTINUITY), 40, 40
        ).accepted)
    }

    @Test
    fun rejectsFramesJustBelowEveryAdaptiveVisualThreshold() {
        val base = diagnostics()
        assertFalse(SignalFrameQualityGate.evaluate(
            base.copy(detectionQuality = SignalFrameQualityGate.MIN_DETECTION_QUALITY - 0.01), 40, 40
        ).accepted)
        assertFalse(SignalFrameQualityGate.evaluate(
            base.copy(geometryQuality = SignalFrameQualityGate.MIN_GEOMETRY_QUALITY - 0.01), 40, 40
        ).accepted)
        assertFalse(SignalFrameQualityGate.evaluate(
            base.copy(trackingContinuity = SignalFrameQualityGate.MIN_TRACKING_CONTINUITY - 0.01), 40, 40
        ).accepted)
    }

    @Test
    fun acceptsRejectedComponentRatioAt35PercentAndRejectsAboveIt() {
        val atLimit = diagnostics().copy(acceptedCandles = 52, rejectedCandles = 28)
        val accepted = SignalFrameQualityGate.evaluate(atLimit, 40, 40)
        assertTrue(accepted.accepted)
        assertEquals(35, accepted.rejectedRatioPercent)

        val aboveLimit = atLimit.copy(rejectedCandles = 29)
        val rejected = SignalFrameQualityGate.evaluate(aboveLimit, 40, 40)
        assertFalse(rejected.accepted)
        assertTrue(rejected.reason.contains("35%"))
    }

    @Test
    fun allowsFiveFreezeFramesButRejectsSix() {
        assertTrue(SignalFrameQualityGate.evaluate(
            diagnostics().copy(visualFreezeFrames = SignalFrameQualityGate.MAX_FREEZE_FRAMES),
            40, 40
        ).accepted)
        assertFalse(SignalFrameQualityGate.evaluate(
            diagnostics().copy(visualFreezeFrames = SignalFrameQualityGate.MAX_FREEZE_FRAMES + 1),
            40, 40
        ).accepted)
    }

    @Test
    fun rejectsNegativeDiagnosticCounters() {
        assertFalse(SignalFrameQualityGate.evaluate(
            diagnostics().copy(acceptedCandles = -1), 40, 40
        ).accepted)
        assertFalse(SignalFrameQualityGate.evaluate(
            diagnostics().copy(rejectedCandles = -1), 40, 40
        ).accepted)
        assertFalse(SignalFrameQualityGate.evaluate(
            diagnostics().copy(visualFreezeFrames = -1), 40, 40
        ).accepted)
    }

    @Test
    fun rejectsExcessiveRejectedComponents() {
        assertFalse(SignalFrameQualityGate.evaluate(
            diagnostics().copy(rejectedCandles = 52), 40, 40
        ).accepted)
    }

    @Test
    fun rejectsNonFiniteDiagnosticValues() {
        assertFalse(SignalFrameQualityGate.evaluate(
            diagnostics().copy(geometryQuality = Double.NaN), 50, 50
        ).accepted)
        assertFalse(SignalFrameQualityGate.evaluate(
            diagnostics().copy(detectionQuality = Double.POSITIVE_INFINITY), 50, 50
        ).accepted)
        assertFalse(SignalFrameQualityGate.evaluate(
            diagnostics().copy(trackingContinuity = Double.NaN), 50, 50
        ).accepted)
    }
}

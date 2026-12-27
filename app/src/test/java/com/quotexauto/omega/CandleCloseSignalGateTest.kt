package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandleCloseSignalGateTest {
    @Test
    fun collectsForTwentySecondsAndFinalizesTenSecondsBeforeBoundary() {
        val gate = CandleCloseSignalGate()
        assertFalse(gate.isInPublishWindow(39_999L))
        assertTrue(gate.isInPublishWindow(40_000L))
        assertTrue(gate.isInPublishWindow(49_999L))
        assertTrue(gate.isInPublishWindow(58_500L))
        assertTrue(gate.isInPublishWindow(59_999L))
        assertFalse(gate.isInPublishWindow(60_000L))
        assertTrue(gate.isInPublishWindow(100_000L))

        assertFalse(gate.isFinalizationTime(49_999L))
        assertTrue(gate.isFinalizationTime(50_000L))
        assertTrue(gate.isFinalizationTime(59_999L))
    }

    @Test
    fun allowsConsensusToBeCollectedAcrossSeveralFrames() {
        val gate = CandleCloseSignalGate()
        assertTrue(gate.isInPublishWindow(50_000L))
        assertTrue(gate.isInPublishWindow(52_000L))
        assertTrue(gate.isInPublishWindow(55_000L))
        assertTrue(gate.isInPublishWindow(58_000L))
    }

    @Test
    fun finalizationStartsExactlyWhenTenSecondsRemain() {
        val gate = CandleCloseSignalGate()
        assertFalse(gate.isFinalizationTime(49_999L))
        assertTrue(gate.isFinalizationTime(50_000L))
        assertTrue(gate.isFinalizationTime(52_501L))
        assertTrue(gate.isFinalizationTime(59_999L))
        assertFalse(gate.isFinalizationTime(60_000L))
    }

    @Test
    fun intervalIdsChangeAtMinuteBoundaries() {
        val gate = CandleCloseSignalGate()
        assertEquals(0L, gate.intervalId(59_999L))
        assertEquals(1L, gate.intervalId(60_000L))
        assertEquals(2L, gate.intervalId(120_000L))
    }

    @Test
    fun remainingTimeIsExactForMinuteWindow() {
        val gate = CandleCloseSignalGate()
        assertEquals(20_000L, gate.remainingMillis(40_000L))
        assertEquals(10_000L, gate.remainingMillis(50_000L))
        assertEquals(1L, gate.remainingMillis(59_999L))
        assertEquals(60_000L, gate.remainingMillis(60_000L))
    }
}

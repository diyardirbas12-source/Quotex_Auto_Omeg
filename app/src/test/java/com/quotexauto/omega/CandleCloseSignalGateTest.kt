package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandleCloseSignalGateTest {
    @Test
    fun collectsForThirtySecondsAndFinalizesFiveSecondsBeforeBoundary() {
        val gate = CandleCloseSignalGate()
        assertFalse(gate.isInPublishWindow(29_999L))
        assertTrue(gate.isInPublishWindow(30_000L))
        assertTrue(gate.isInPublishWindow(54_999L))
        assertTrue(gate.isInPublishWindow(58_500L))
        assertTrue(gate.isInPublishWindow(59_999L))
        assertFalse(gate.isInPublishWindow(60_000L))
        assertTrue(gate.isInPublishWindow(100_000L))

        assertFalse(gate.isFinalizationTime(54_999L))
        assertTrue(gate.isFinalizationTime(55_000L))
        assertTrue(gate.isFinalizationTime(57_000L))
        assertTrue(gate.isFinalizationTime(59_999L))
    }

    @Test
    fun allowsConsensusToBeCollectedAcrossSeveralFrames() {
        val gate = CandleCloseSignalGate()
        assertTrue(gate.isInPublishWindow(30_000L))
        assertTrue(gate.isInPublishWindow(56_000L))
        assertTrue(gate.isInPublishWindow(55_000L))
        assertTrue(gate.isInPublishWindow(58_000L))
    }

    @Test
    fun finalizationStartsExactlyWhenFiveSecondsRemain() {
        val gate = CandleCloseSignalGate()
        assertFalse(gate.isFinalizationTime(54_999L))
        assertTrue(gate.isFinalizationTime(55_000L))
        assertTrue(gate.isFinalizationTime(57_501L))
        assertTrue(gate.isFinalizationTime(59_999L))
        assertFalse(gate.isFinalizationTime(60_000L))
    }

    @Test
    fun strongSignalWindowCollectsAndPublishesThirtyToThirtyFiveSecondsBeforeEntry() {
        val gate = CandleCloseSignalGate(
            intervalMillis = 60_000L,
            leadMillis = 45_000L,
            finalizationMillis = 35_000L,
            finalizationFloorMillis = 30_000L
        )
        assertTrue(gate.isInPublishWindow(15_000L)) // 45 seconds left
        assertTrue(gate.isInPublishWindow(20_000L)) // 40 seconds left
        assertTrue(gate.isInPublishWindow(25_000L)) // 35 seconds left
        assertTrue(gate.isFinalizationTime(25_000L))
        assertTrue(gate.isFinalizationTime(30_000L)) // 30 seconds left
        assertFalse(gate.isInPublishWindow(30_001L)) // under 30 seconds: too late
        assertFalse(gate.isFinalizationTime(30_001L))
    }

    @Test
    fun lateCandidateIsNotPublishedAfterPreEntryWindowCloses() {
        val gate = CandleCloseSignalGate(
            intervalMillis = 60_000L,
            leadMillis = 45_000L,
            finalizationMillis = 35_000L,
            finalizationFloorMillis = 30_000L
        )
        assertFalse(gate.isInPublishWindow(35_000L)) // 25 seconds left
        assertFalse(gate.isFinalizationTime(35_000L))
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
        assertEquals(30_000L, gate.remainingMillis(30_000L))
        assertEquals(5_000L, gate.remainingMillis(55_000L))
        assertEquals(1L, gate.remainingMillis(59_999L))
        assertEquals(60_000L, gate.remainingMillis(60_000L))
    }
}

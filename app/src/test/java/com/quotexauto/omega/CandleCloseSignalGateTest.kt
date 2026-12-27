package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandleCloseSignalGateTest {
    @Test
    fun opensFortySecondsBeforeEntryAndLocksAroundThirtySecondsBeforeEntry() {
        val gate = CandleCloseSignalGate()
        assertFalse(gate.isInPublishWindow(19_999L))
        assertTrue(gate.isInPublishWindow(20_000L))
        assertTrue(gate.isInPublishWindow(25_000L))
        assertTrue(gate.isInPublishWindow(30_000L))
        assertTrue(gate.isInPublishWindow(32_500L))
        assertFalse(gate.isInPublishWindow(32_501L))

        assertFalse(gate.isFinalizationTime(29_999L))
        assertTrue(gate.isFinalizationTime(30_000L))
        assertTrue(gate.isFinalizationTime(31_250L))
        assertTrue(gate.isFinalizationTime(32_500L))
        assertFalse(gate.isFinalizationTime(32_501L))
    }

    @Test
    fun missedDeadlineSkipsTheTargetMinuteInsteadOfPublishingLate() {
        val gate = CandleCloseSignalGate()
        assertFalse(gate.isDeadlineMissed(32_500L))
        assertFalse(gate.isDeadlineMissed(32_501L))
        assertTrue(gate.isDeadlineMissed(32_501L + 1L))
        assertTrue(gate.isDeadlineMissed(45_000L))
        assertFalse(gate.isDeadlineMissed(60_000L))
    }

    @Test
    fun nextMinuteCreatesANewCandidateWindow() {
        val gate = CandleCloseSignalGate()
        assertEquals(0L, gate.intervalId(59_999L))
        assertEquals(1L, gate.intervalId(60_000L))
        assertTrue(gate.isInPublishWindow(80_000L))
        assertTrue(gate.isFinalizationTime(90_000L))
    }

    @Test
    fun remainingTimeIsExactForTheThirtyToFortySecondEntryLead() {
        val gate = CandleCloseSignalGate()
        assertEquals(40_000L, gate.remainingMillis(20_000L))
        assertEquals(30_000L, gate.remainingMillis(30_000L))
        assertEquals(1L, gate.remainingMillis(59_999L))
        assertEquals(60_000L, gate.remainingMillis(60_000L))
    }
}

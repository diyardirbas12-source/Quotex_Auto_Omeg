package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandleCloseSignalGateTest {
    @Test
    fun opensElevenSecondsBeforeAndLocksBetweenEightAndThreeSecondsBeforeEntry() {
        val gate = CandleCloseSignalGate()
        assertFalse(gate.isInPublishWindow(48_999L))
        assertTrue(gate.isInPublishWindow(49_000L))
        assertTrue(gate.isInPublishWindow(54_000L))
        assertTrue(gate.isFinalizationTime(52_000L)) // 8s remaining
        assertTrue(gate.isFinalizationTime(54_000L)) // 6s remaining
        assertTrue(gate.isFinalizationTime(56_000L)) // 4s remaining, as in the field screenshot
        assertTrue(gate.isFinalizationTime(57_000L)) // 3s remaining
        assertFalse(gate.isFinalizationTime(57_001L))
    }

    @Test
    fun skipsMinuteOnlyAfterTheThreeSecondFinalizationDeadline() {
        val gate = CandleCloseSignalGate()
        assertFalse(gate.isDeadlineMissed(52_000L))
        assertFalse(gate.isDeadlineMissed(57_000L))
        assertTrue(gate.isDeadlineMissed(57_001L))
        assertTrue(gate.isDeadlineMissed(59_000L))
        assertFalse(gate.isDeadlineMissed(60_000L))
    }

    @Test
    fun startsANewWindowForTheNextMinute() {
        val gate = CandleCloseSignalGate()
        assertEquals(0L, gate.intervalId(59_999L))
        assertEquals(1L, gate.intervalId(60_000L))
        assertTrue(gate.isInPublishWindow(109_000L))
        assertTrue(gate.isFinalizationTime(112_000L))
        assertTrue(gate.isFinalizationTime(117_000L))
    }

    @Test
    fun remainingTimeIsExactForTheExpandedFinalizationWindow() {
        val gate = CandleCloseSignalGate()
        assertEquals(11_000L, gate.remainingMillis(49_000L))
        assertEquals(8_000L, gate.remainingMillis(52_000L))
        assertEquals(6_000L, gate.remainingMillis(54_000L))
        assertEquals(4_000L, gate.remainingMillis(56_000L))
        assertEquals(3_000L, gate.remainingMillis(57_000L))
        assertEquals(1L, gate.remainingMillis(59_999L))
        assertEquals(60_000L, gate.remainingMillis(60_000L))
    }
}

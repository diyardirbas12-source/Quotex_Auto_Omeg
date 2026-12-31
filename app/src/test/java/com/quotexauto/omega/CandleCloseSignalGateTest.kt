package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandleCloseSignalGateTest {
    @Test
    fun opensElevenSecondsBeforeAndLocksOnlyBetweenFiveAndFourPointFiveSecondsBeforeEntry() {
        val gate = CandleCloseSignalGate()
        assertFalse(gate.isInPublishWindow(48_999L))
        assertTrue(gate.isInPublishWindow(49_000L))
        assertTrue(gate.isInPublishWindow(55_500L))
        assertFalse(gate.isFinalizationTime(54_999L))
        assertTrue(gate.isFinalizationTime(55_000L)) // exactly 5.0s remaining
        assertTrue(gate.isFinalizationTime(55_500L)) // exactly 4.5s remaining
        assertFalse(gate.isFinalizationTime(55_501L))
    }

    @Test
    fun skipsMinuteOnlyAfterTheFourPointFiveSecondDeadline() {
        val gate = CandleCloseSignalGate()
        assertFalse(gate.isDeadlineMissed(55_000L))
        assertFalse(gate.isDeadlineMissed(55_500L))
        assertTrue(gate.isDeadlineMissed(55_501L))
        assertTrue(gate.isDeadlineMissed(59_000L))
        assertFalse(gate.isDeadlineMissed(60_000L))
    }

    @Test
    fun startsANewWindowForTheNextMinute() {
        val gate = CandleCloseSignalGate()
        assertEquals(0L, gate.intervalId(59_999L))
        assertEquals(1L, gate.intervalId(60_000L))
        assertTrue(gate.isInPublishWindow(109_000L))
        assertTrue(gate.isFinalizationTime(115_000L))
        assertTrue(gate.isFinalizationTime(115_500L))
    }

    @Test
    fun remainingTimeIsExactForTheFiveToFourPointFiveSecondWindow() {
        val gate = CandleCloseSignalGate()
        assertEquals(11_000L, gate.remainingMillis(49_000L))
        assertEquals(5_000L, gate.remainingMillis(55_000L))
        assertEquals(4_500L, gate.remainingMillis(55_500L))
        assertEquals(4_000L, gate.remainingMillis(56_000L))
        assertEquals(1L, gate.remainingMillis(59_999L))
        assertEquals(60_000L, gate.remainingMillis(60_000L))
    }
}

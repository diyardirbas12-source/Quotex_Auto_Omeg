package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandleCloseSignalGateTest {
    @Test
    fun opensEightSecondsBeforeAndLocksFiveSecondsBeforeEntry() {
        val gate = CandleCloseSignalGate()
        assertFalse(gate.isInPublishWindow(51_999L))
        assertTrue(gate.isInPublishWindow(52_000L))
        assertTrue(gate.isInPublishWindow(54_000L))
        assertTrue(gate.isFinalizationTime(55_000L))
        assertTrue(gate.isFinalizationTime(56_000L))
        assertFalse(gate.isFinalizationTime(56_001L))
    }

    @Test
    fun skipsMinuteWhenTheFiveSecondDeadlineWasMissed() {
        val gate = CandleCloseSignalGate()
        assertFalse(gate.isDeadlineMissed(56_000L))
        assertTrue(gate.isDeadlineMissed(56_001L))
        assertTrue(gate.isDeadlineMissed(59_000L))
        assertFalse(gate.isDeadlineMissed(60_000L))
    }

    @Test
    fun startsANewWindowForTheNextMinute() {
        val gate = CandleCloseSignalGate()
        assertEquals(0L, gate.intervalId(59_999L))
        assertEquals(1L, gate.intervalId(60_000L))
        assertTrue(gate.isInPublishWindow(112_000L))
        assertTrue(gate.isFinalizationTime(115_000L))
    }

    @Test
    fun remainingTimeIsExactForTheFiveSecondLead() {
        val gate = CandleCloseSignalGate()
        assertEquals(8_000L, gate.remainingMillis(52_000L))
        assertEquals(5_000L, gate.remainingMillis(55_000L))
        assertEquals(1L, gate.remainingMillis(59_999L))
        assertEquals(60_000L, gate.remainingMillis(60_000L))
    }
}

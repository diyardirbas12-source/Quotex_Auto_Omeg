package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandleCloseSignalGateTest {
    @Test
    fun opensElevenSecondsBeforeAndLocksCloseToFiveSecondsBeforeEntry() {
        val gate = CandleCloseSignalGate()
        assertFalse(gate.isInPublishWindow(48_999L))
        assertTrue(gate.isInPublishWindow(49_000L))
        assertTrue(gate.isInPublishWindow(54_000L))
        assertTrue(gate.isFinalizationTime(55_000L))
        assertTrue(gate.isFinalizationTime(55_500L))
        assertFalse(gate.isFinalizationTime(55_501L))
    }

    @Test
    fun skipsMinuteWhenTheFiveSecondPublicationWindowWasMissed() {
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
    }

    @Test
    fun remainingTimeIsExactForTheFiveSecondTarget() {
        val gate = CandleCloseSignalGate()
        assertEquals(11_000L, gate.remainingMillis(49_000L))
        assertEquals(5_000L, gate.remainingMillis(55_000L))
        assertEquals(4_500L, gate.remainingMillis(55_500L))
        assertEquals(1L, gate.remainingMillis(59_999L))
        assertEquals(60_000L, gate.remainingMillis(60_000L))
    }
}

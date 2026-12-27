package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandleCloseSignalGateTest {
    @Test
    fun opensAtTwelveSecondsAndLocksAtTenSecondsBeforeEntry() {
        val gate = CandleCloseSignalGate()
        assertFalse(gate.isInPublishWindow(47_999L))
        assertTrue(gate.isInPublishWindow(48_000L))
        assertTrue(gate.isInPublishWindow(49_000L))
        assertTrue(gate.isInPublishWindow(50_000L))
        assertTrue(gate.isFinalizationTime(50_000L))
        assertTrue(gate.isFinalizationTime(51_000L))
        assertTrue(gate.isFinalizationTime(51_500L))
        assertFalse(gate.isFinalizationTime(51_501L))
    }

    @Test
    fun skipsMinuteWhenTheTenSecondDeadlineWasMissed() {
        val gate = CandleCloseSignalGate()
        assertFalse(gate.isDeadlineMissed(51_500L))
        assertTrue(gate.isDeadlineMissed(51_501L))
        assertTrue(gate.isDeadlineMissed(55_000L))
        assertFalse(gate.isDeadlineMissed(60_000L))
    }

    @Test
    fun startsANewWindowForTheNextMinute() {
        val gate = CandleCloseSignalGate()
        assertEquals(0L, gate.intervalId(59_999L))
        assertEquals(1L, gate.intervalId(60_000L))
        assertTrue(gate.isInPublishWindow(108_000L))
        assertTrue(gate.isFinalizationTime(110_000L))
    }

    @Test
    fun remainingTimeIsExactForTheTenSecondLead() {
        val gate = CandleCloseSignalGate()
        assertEquals(12_000L, gate.remainingMillis(48_000L))
        assertEquals(10_000L, gate.remainingMillis(50_000L))
        assertEquals(1L, gate.remainingMillis(59_999L))
        assertEquals(60_000L, gate.remainingMillis(60_000L))
    }
}

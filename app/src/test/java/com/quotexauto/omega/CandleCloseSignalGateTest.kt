package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandleCloseSignalGateTest {
    @Test
    fun opensQualificationWindowFortySecondsBeforeAndFinalizesAtThirty() {
        val gate = CandleCloseSignalGate()
        assertFalse(gate.isInPublishWindow(19_999L))
        assertTrue(gate.isInPublishWindow(20_000L))
        assertTrue(gate.isInPublishWindow(29_999L))
        assertTrue(gate.isInPublishWindow(30_000L))
        assertFalse(gate.isInPublishWindow(30_001L))
        assertFalse(gate.isInPublishWindow(60_000L))
        assertTrue(gate.isInPublishWindow(80_000L))
        assertFalse(gate.isInPublishWindow(90_001L))

        assertFalse(gate.isFinalizationTime(29_999L))
        assertTrue(gate.isFinalizationTime(30_000L))
        assertTrue(gate.isFinalizationTime(59_999L))
        assertFalse(gate.isFinalizationTime(60_000L))
    }

    @Test
    fun finalizationIsThirtySecondsBeforeTheNextMinute() {
        val gate = CandleCloseSignalGate()
        assertEquals(40_000L, gate.remainingMillis(20_000L))
        assertEquals(30_000L, gate.remainingMillis(30_000L))
        assertTrue(gate.isFinalizationTime(30_000L))
        assertFalse(gate.isFinalizationTime(29_999L))
    }

    @Test
    fun intervalIdsChangeAtMinuteBoundaries() {
        val gate = CandleCloseSignalGate()
        assertEquals(0L, gate.intervalId(59_999L))
        assertEquals(1L, gate.intervalId(60_000L))
        assertEquals(2L, gate.intervalId(120_000L))
    }

    @Test
    fun finalizationWindowDoesNotExtendToLastFiveSeconds() {
        val gate = CandleCloseSignalGate()
        assertFalse(gate.isFinalizationTime(55_000L))
        assertTrue(gate.isFinalizationTime(30_000L))
        assertTrue(gate.isFinalizationTime(50_000L))
        assertFalse(gate.isFinalizationTime(60_000L))
    }
}

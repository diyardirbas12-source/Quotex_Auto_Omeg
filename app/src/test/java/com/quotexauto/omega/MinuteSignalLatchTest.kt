package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MinuteSignalLatchTest {
    private fun decision(direction: String, score: Int): IndicatorDecision =
        IndicatorEngine.waitDecision("test", 0).copy(signal = direction, strengthScore = score)

    @Test
    fun sameTargetMinuteCannotBeOverwritten() {
        val latch = MinuteSignalLatch()
        val first = decision("UP", 82)
        val laterConflictingRead = decision("DOWN", 94)

        assertTrue(latch.lock(1_000L, first))
        assertFalse(latch.lock(1_000L, laterConflictingRead))
        assertEquals("UP", latch.decisionFor(1_000L)?.signal)
        assertEquals(82, latch.decisionFor(1_000L)?.strengthScore)
    }

    @Test
    fun nextMinuteCanReceiveItsOwnNewLockedDecision() {
        val latch = MinuteSignalLatch()
        assertTrue(latch.lock(1_000L, decision("UP", 80)))
        assertTrue(latch.lock(1_001L, decision("DOWN", 86)))
        assertNull(latch.decisionFor(1_000L))
        assertEquals("DOWN", latch.decisionFor(1_001L)?.signal)
    }

    @Test
    fun scanAndOutOfOrderTargetCannotReplaceLock() {
        val latch = MinuteSignalLatch()
        assertTrue(latch.lock(12L, decision("DOWN", 73)))
        assertFalse(latch.lock(13L, decision("SCAN", 0)))
        assertFalse(latch.lock(11L, decision("UP", 99)))
        assertEquals("DOWN", latch.decisionFor(12L)?.signal)
        assertTrue(latch.isLockedFor(12L))
        assertFalse(latch.isLockedFor(13L))
    }

    @Test
    fun resetAllowsFreshSession() {
        val latch = MinuteSignalLatch()
        latch.lock(100L, decision("UP", 70))
        latch.reset()
        assertNull(latch.decisionFor(100L))
        assertTrue(latch.lock(1L, decision("DOWN", 71)))
    }
}

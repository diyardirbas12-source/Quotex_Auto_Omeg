package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StrategyOwnerLatchRestoreTest {
    @Test
    fun restoresPairOwnerAndPendingRegimeAfterServiceRestart() {
        val enabled = setOf("T01", "T02")
        val original = StrategyOwnerLatch()
        original.observe("EURUSD", 100L, "TREND", enabled)
        assertTrue(original.commit("EURUSD", 100L, "TREND", "T01"))
        original.observe("EURUSD", 101L, "RANGE", enabled)
        val persisted = original.currentState()

        val restored = StrategyOwnerLatch()
        restored.restore("EURUSD", persisted)
        val afterRestart = restored.observe("EURUSD", 101L, "RANGE", enabled)
        assertEquals("T01", afterRestart.strategyId)
        assertEquals("RANGE", afterRestart.pendingRegime)
        assertEquals(1, afterRestart.pendingIntervals)
        assertFalse(afterRestart.mayChooseNewOwner)
    }
}

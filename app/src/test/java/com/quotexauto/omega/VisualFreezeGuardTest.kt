package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VisualFreezeGuardTest {
    @Test
    fun staticCandlesWithFreshQuotexClockAreNotClassifiedAsFrozen() {
        assertFalse(VisualFreezeGuard.isFrozen(40, quotexClockReady = true))
        assertEquals(0, VisualFreezeGuard.diagnosticFrameCount(40, quotexClockReady = true))
    }

    @Test
    fun repeatedPixelsWithStaleClockAreClassifiedAsFrozenAfterThreshold() {
        assertFalse(
            VisualFreezeGuard.isFrozen(
                VisualFreezeGuard.REQUIRED_UNCHANGED_FRAMES - 1,
                quotexClockReady = false
            )
        )
        assertTrue(
            VisualFreezeGuard.isFrozen(
                VisualFreezeGuard.REQUIRED_UNCHANGED_FRAMES,
                quotexClockReady = false
            )
        )
        assertEquals(
            VisualFreezeGuard.REQUIRED_UNCHANGED_FRAMES,
            VisualFreezeGuard.diagnosticFrameCount(
                VisualFreezeGuard.REQUIRED_UNCHANGED_FRAMES,
                quotexClockReady = false
            )
        )
    }

    @Test
    fun changingPixelsAreNotClassifiedAsFrozenEvenWhenClockIsNotReady() {
        assertFalse(VisualFreezeGuard.isFrozen(0, quotexClockReady = false))
    }
}

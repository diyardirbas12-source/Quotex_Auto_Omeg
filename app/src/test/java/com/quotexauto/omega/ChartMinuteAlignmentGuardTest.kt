package com.quotexauto.omega

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartMinuteAlignmentGuardTest {
    @Test
    fun requiresThePriorFormingTrackToBecomeTheNewestClosedCandle() {
        val guard = ChartMinuteAlignmentGuard()
        assertFalse(guard.observe(10L, 9L, 10L))
        assertFalse(guard.observe(10L, 9L, 10L))
        assertTrue(guard.observe(11L, 10L, 11L))
        assertTrue(guard.isAlignedFor(11L))
        assertFalse(guard.isAlignedFor(10L))
    }

    @Test
    fun refusesAStaleChartEvenWhenTheVisibleClockMovesToANewMinute() {
        val guard = ChartMinuteAlignmentGuard()
        assertFalse(guard.observe(20L, 99L, 100L))
        assertFalse(guard.observe(21L, 99L, 100L))
        assertFalse(guard.isAlignedFor(21L))
        assertFalse(guard.observe(21L, 99L, 100L))
    }

    @Test
    fun canRecoverWhenTheExpectedCandleAppearsLaterWithinTheSameMinute() {
        val guard = ChartMinuteAlignmentGuard()
        assertFalse(guard.observe(30L, 199L, 200L))
        assertFalse(guard.observe(31L, 199L, 200L))
        assertTrue(guard.observe(31L, 200L, 201L))
    }

    @Test
    fun rejectsLateCandleRolloverAfterMoreThanOneMinute() {
        val guard = ChartMinuteAlignmentGuard()
        assertFalse(guard.observe(40L, 299L, 300L))
        assertFalse(guard.observe(41L, 299L, 300L))
        assertFalse(guard.observe(42L, 300L, 301L))
        // Rebase on the currently visible candle; only the next exact rollover qualifies.
        assertFalse(guard.observe(42L, 300L, 301L))
        assertTrue(guard.observe(43L, 301L, 302L))
    }

    @Test
    fun invalidatesAlignmentIfTheFormingTrackChangesMidMinute() {
        val guard = ChartMinuteAlignmentGuard()
        assertFalse(guard.observe(50L, 399L, 400L))
        assertTrue(guard.observe(51L, 400L, 401L))
        assertFalse(guard.observe(51L, 400L, 402L))
        assertFalse(guard.isAlignedFor(51L))
        assertTrue(guard.observe(52L, 402L, 403L))
    }

    @Test
    fun invalidatesAlignmentIfTheNewestClosedTrackChangesMidMinute() {
        val guard = ChartMinuteAlignmentGuard()
        assertFalse(guard.observe(55L, 499L, 500L))
        assertTrue(guard.observe(56L, 500L, 501L))
        assertFalse(guard.observe(56L, 502L, 501L))
        assertFalse(guard.isAlignedFor(56L))
    }

    @Test
    fun resetRequiresANewVerifiedRollover() {
        val guard = ChartMinuteAlignmentGuard()
        assertFalse(guard.observe(60L, 499L, 500L))
        assertTrue(guard.observe(61L, 500L, 501L))
        guard.reset()
        assertFalse(guard.observe(61L, 500L, 501L))
        assertFalse(guard.isAlignedFor(61L))
    }
}

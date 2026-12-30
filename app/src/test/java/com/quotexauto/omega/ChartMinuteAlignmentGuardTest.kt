package com.quotexauto.omega

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartMinuteAlignmentGuardTest {
    @Test
    fun alignsWithinTheSameMinuteAfterTwoStableCandleIdentityReads() {
        val guard = ChartMinuteAlignmentGuard()
        assertFalse(guard.observe(10L, latestClosedTrackId = 9L, currentFormingTrackId = 10L))
        assertTrue(guard.observe(10L, latestClosedTrackId = 9L, currentFormingTrackId = 10L))
        assertTrue(guard.isAlignedFor(10L))
        assertTrue(guard.observe(10L, latestClosedTrackId = 9L, currentFormingTrackId = 10L))
    }

    @Test
    fun resetsAlignmentAtTheNextMinuteAndReconfirmsTheNewCandlePair() {
        val guard = ChartMinuteAlignmentGuard()
        assertFalse(guard.observe(20L, 19L, 20L))
        assertTrue(guard.observe(20L, 19L, 20L))
        assertTrue(guard.isAlignedFor(20L))

        assertFalse(guard.observe(21L, 20L, 21L))
        assertFalse(guard.isAlignedFor(21L))
        assertTrue(guard.observe(21L, 20L, 21L))
        assertTrue(guard.isAlignedFor(21L))
    }

    @Test
    fun trackReassignmentOnlyRequiresTwoFreshReadsNotAnotherMinute() {
        val guard = ChartMinuteAlignmentGuard()
        assertFalse(guard.observe(30L, 29L, 30L))
        assertTrue(guard.observe(30L, 29L, 30L))
        assertTrue(guard.isAlignedFor(30L))

        assertFalse(guard.observe(30L, 29L, 31L))
        assertFalse(guard.isAlignedFor(30L))
        assertTrue(guard.observe(30L, 29L, 31L))
        assertTrue(guard.isAlignedFor(30L))
    }

    @Test
    fun neverAlignsWhenClosedAndFormingIdsAreTheSame() {
        val guard = ChartMinuteAlignmentGuard()
        repeat(5) {
            assertFalse(guard.observe(40L, latestClosedTrackId = 400L, currentFormingTrackId = 400L))
        }
        assertFalse(guard.isAlignedFor(40L))
    }

    @Test
    fun requiresNonZeroCandleIdentity() {
        val guard = ChartMinuteAlignmentGuard()
        assertFalse(guard.observe(50L, 0L, 501L))
        assertFalse(guard.observe(50L, 500L, 0L))
        assertFalse(guard.isAlignedFor(50L))
    }

    @Test
    fun trackerVerifiedRolloverCanAlignImmediately() {
        val guard = ChartMinuteAlignmentGuard()
        assertFalse(guard.observe(60L, 599L, 600L))
        assertTrue(
            guard.observe(
                61L,
                latestClosedTrackId = 1601L,
                currentFormingTrackId = 1602L,
                rolloverVerifiedByTracker = true
            )
        )
        assertTrue(guard.isAlignedFor(61L))
    }

    @Test
    fun invalidTrackerEvidenceDoesNotAlignWhenTrackIdsAreEqual() {
        val guard = ChartMinuteAlignmentGuard()
        assertFalse(
            guard.observe(
                70L,
                latestClosedTrackId = 700L,
                currentFormingTrackId = 700L,
                rolloverVerifiedByTracker = true
            )
        )
        assertFalse(guard.isAlignedFor(70L))
    }

    @Test
    fun resetRequiresTwoNewStableReads() {
        val guard = ChartMinuteAlignmentGuard()
        assertFalse(guard.observe(80L, 799L, 800L))
        assertTrue(guard.observe(80L, 799L, 800L))
        guard.reset()
        assertFalse(guard.observe(80L, 799L, 800L))
        assertFalse(guard.isAlignedFor(80L))
        assertTrue(guard.observe(80L, 799L, 800L))
    }

    @Test
    fun oneOrMoreSkippedIntervalsDoNotReuseOldAlignment() {
        val guard = ChartMinuteAlignmentGuard()
        assertFalse(guard.observe(90L, 899L, 900L))
        assertTrue(guard.observe(90L, 899L, 900L))
        assertFalse(guard.observe(92L, 901L, 902L))
        assertFalse(guard.isAlignedFor(92L))
        assertTrue(guard.observe(92L, 901L, 902L))
    }
}

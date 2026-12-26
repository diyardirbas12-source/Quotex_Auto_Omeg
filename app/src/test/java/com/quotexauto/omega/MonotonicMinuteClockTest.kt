package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MonotonicMinuteClockTest {
    @Test
    fun minuteClockRemainsStableWhenWallClockChangesAfterStart() {
        val clock = MonotonicMinuteClock()
        clock.start(wallEpochMillis = 1_700_000_050_000L, elapsedRealtimeMillis = 10_000L)

        assertEquals(1_700_000_055_000L, clock.now(15_000L))
        assertTrue(clock.detectWallClockChange(1_700_000_100_000L, 15_000L))
        assertEquals(1_700_000_060_000L, clock.now(20_000L))
        assertTrue(clock.hasWallClockChanged())
    }

    @Test
    fun reportsSignedWallClockOffsetAgainstMonotonicSessionAnchor() {
        val clock = MonotonicMinuteClock()
        clock.start(wallEpochMillis = 1_700_000_000_000L, elapsedRealtimeMillis = 10_000L)

        // Five seconds elapsed monotonically, but Android wall time advanced by seven.
        assertEquals(2_000L, clock.wallClockOffsetMillis(1_700_000_007_000L, 15_000L))
        assertTrue(clock.detectWallClockChange(1_700_000_007_000L, 15_000L))
        assertTrue(clock.hasWallClockChanged())
    }

    @Test
    fun smallWallClockDifferenceDoesNotTriggerWarning() {
        val clock = MonotonicMinuteClock()
        clock.start(1_700_000_000_000L, 500L)

        assertFalse(clock.detectWallClockChange(1_700_000_000_500L, 1_000L))
    }
}

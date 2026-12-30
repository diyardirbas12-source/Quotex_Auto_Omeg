package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class QuotexClockSynchronizerTest {
    @Test
    fun syncsFromTwoConsistentVisibleUtcClockReads() {
        val sync = QuotexClockSynchronizer()
        val base = LocalDateTime.of(2026, 12, 28, 22, 36, 50)
            .toInstant(ZoneOffset.UTC).toEpochMilli()
        assertFalse(sync.observe("22:36:50\nUTC", base))
        assertTrue(sync.observe("22:36:55\nUTC", base + 5_000L))
        assertEquals(base + 5_000L, sync.now(base + 5_000L))
    }

    @Test
    fun syncsFromTwoConsistentUnlabelledClockReadsWhenUnique() {
        val sync = QuotexClockSynchronizer()
        val base = LocalDateTime.of(2026, 12, 28, 22, 36, 50)
            .toInstant(ZoneOffset.UTC).toEpochMilli()
        assertFalse(sync.observe("22:36:50", base))
        assertTrue(sync.observe("22:36:55", base + 5_000L))
        assertEquals(base + 5_000L, sync.now(base + 5_000L))
    }

    @Test
    fun refusesAmbiguousUnlabelledScreenTimes() {
        val sync = QuotexClockSynchronizer()
        val now = LocalDateTime.of(2026, 12, 28, 22, 36, 50)
            .toInstant(ZoneOffset.UTC).toEpochMilli()
        assertFalse(sync.observe("22:36:50 00:01:00", now))
        assertEquals(null, sync.now(now))
    }

    @Test
    fun synchronizationExpiresWhenClockIsNotVisible() {
        val sync = QuotexClockSynchronizer()
        val base = LocalDateTime.of(2026, 12, 28, 22, 36, 50)
            .toInstant(ZoneOffset.UTC).toEpochMilli()
        sync.observe("22:36:50 UTC", base)
        sync.observe("22:36:55 UTC", base + 5_000L)
        assertEquals(null, sync.now(base + 21_000L))
    }
    @Test
    fun selectsStablePlatformClockWhenAnExpiryTimerIsAlsoVisible() {
        val sync = QuotexClockSynchronizer()
        val base = LocalDateTime.of(2026, 12, 28, 22, 36, 50)
            .toInstant(ZoneOffset.UTC).toEpochMilli()
        assertFalse(sync.observe("22:36:50 00:01:00", base))
        assertFalse(sync.observe("22:36:55 00:00:55", base + 5_000L))
        assertTrue(sync.observe("22:37:00 00:00:50", base + 10_000L))
        assertEquals(base + 10_000L, sync.now(base + 10_000L))
    }

    @Test
    fun countdownAloneCannotSynchronizeAsAClock() {
        val sync = QuotexClockSynchronizer()
        val base = LocalDateTime.of(2026, 12, 28, 22, 36, 50)
            .toInstant(ZoneOffset.UTC).toEpochMilli()
        assertFalse(sync.observe("00:01:00", base))
        assertFalse(sync.observe("00:00:55", base + 5_000L))
        assertEquals(null, sync.now(base + 5_000L))
    }

}

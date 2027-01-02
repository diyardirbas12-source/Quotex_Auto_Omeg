package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuotexClockTest {
    @Test
    fun parsesScreenClockAndOneMinuteCountdown() {
        val clock = QuotexClockParser.parseClock("13:43:17")
        val remaining = QuotexClockParser.parseM1Countdown("00:43")
        assertNotNull(clock)
        assertEquals(13, clock!!.hour)
        assertEquals(43, clock.minute)
        assertEquals(17, clock.second)
        assertEquals(43, remaining)
    }

    @Test
    fun parsesArabicDigitsAndOcrColonConfusion() {
        val clock = QuotexClockParser.parseClock("١٣.٤٣.١٧")
        val remaining = QuotexClockParser.parseM1Countdown("OO:43")
        assertNotNull(clock)
        assertEquals("13:43:17", clock!!.display)
        assertEquals(43, remaining)
    }

    @Test
    fun findsCountdownEvenWhenOtherChartTimesAppearFirst() {
        val remaining = QuotexClockParser.parseM1Countdown(
            "18:24 19:12 00:05 19:44 20:00"
        )
        assertEquals(5, remaining)
    }

    @Test
    fun detectsExplicitUtcLabelBesideClock() {
        assertTrue(QuotexClockParser.hasUtcTimezoneLabel("19:33:55\nUTC"))
        assertTrue(QuotexClockParser.hasUtcTimezoneLabel("19:33:55 utc"))
        assertFalse(QuotexClockParser.hasUtcTimezoneLabel("19:33:55 GMT"))
    }

    @Test
    fun preservesReadableClockWhenCountdownIsMissing() {
        val sync = QuotexClockSynchronizer()
        val snapshot = sync.observe("19:33:55 UTC", null, 10_000L)
        assertEquals(QuotexClockSyncStatus.NOT_READABLE, snapshot.status)
        assertEquals("19:33:55", snapshot.platformClockText)
        assertEquals(19, snapshot.hour)
        assertTrue(snapshot.reason.contains("عداد"))
    }

    @Test
    fun parsesVisibleScreenshotClockAndCountdownPair() {
        val sync = QuotexClockSynchronizer()
        val first = sync.observe("19:33:55\nUTC", "18:24 00:05", 10_000L)
        val second = sync.observe("19:33:56\nUTC", "00:04 19:44", 11_000L)
        assertEquals(QuotexClockSyncStatus.VERIFYING, first.status)
        assertEquals(QuotexClockSyncStatus.SYNCHRONIZED, second.status)
        assertEquals("19:33:56", second.platformClockText)
    }

    @Test
    fun rejectsExpiryDurationsLongerThanOneMinute() {
        assertEquals(null, QuotexClockParser.parseM1Countdown("02:43"))
    }

    @Test
    fun twoConsecutiveConsistentReadingsAreRequiredForSync() {
        val sync = QuotexClockSynchronizer()
        val first = sync.observe("13:43:17", "00:43", 10_000L)
        val second = sync.observe("13:43:18", "00:42", 11_000L)
        assertEquals(QuotexClockSyncStatus.VERIFYING, first.status)
        assertEquals(QuotexClockSyncStatus.SYNCHRONIZED, second.status)
        assertTrue(second.isSynchronized)
    }

    @Test
    fun clockAndCandleCountdownMismatchFailsClosed() {
        val sync = QuotexClockSynchronizer()
        val snapshot = sync.observe("13:43:18", "00:47", 10_000L)
        assertEquals(QuotexClockSyncStatus.MISMATCH, snapshot.status)
        assertFalse(snapshot.isSynchronized)
    }

    @Test
    fun nonSequentialSamplesDoNotEstablishSynchronization() {
        val sync = QuotexClockSynchronizer()
        sync.observe("13:43:17", "00:43", 10_000L)
        val second = sync.observe("13:43:25", "00:35", 11_000L)
        assertEquals(QuotexClockSyncStatus.VERIFYING, second.status)
    }
}

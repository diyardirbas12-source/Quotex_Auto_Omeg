package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class M1EntryTimingTest {
    private fun syncedClock(
        hour: Int = 13,
        minute: Int = 43,
        second: Int,
        remaining: Int = 60 - second
    ) = QuotexClockSnapshot(
        status = QuotexClockSyncStatus.SYNCHRONIZED,
        hour = hour,
        minute = minute,
        second = second,
        remainingSeconds = remaining,
        platformClockText = "%02d:%02d:%02d".format(hour, minute, second),
        statusLabel = "متزامنة مع ساعة Quotex والعداد",
        reason = "متزامنة",
        observedElapsedMs = 100_000L
    )

    @Test
    fun entryWindowUsesQuotexUtcSecondsNotDeviceWallClock() {
        val snapshot = M1EntryTiming.lock(
            SignalDirection.CALL, syncedClock(second = 4, remaining = 56),
            nowElapsedMs = 5_000L, utcConfirmed = true
        )
        assertEquals(EntryWindowStatus.OPEN, snapshot.status)
        assertEquals("13:43", snapshot.minuteLabel)
        assertEquals(11_000L, snapshot.deadlineElapsedMs)
    }

    @Test
    fun signalArrivingAfterFirstTenUtcSecondsIsExpired() {
        val snapshot = M1EntryTiming.lock(
            SignalDirection.PUT, syncedClock(second = 14, remaining = 46),
            nowElapsedMs = 8_000L, utcConfirmed = true
        )
        assertEquals(EntryWindowStatus.EXPIRED, snapshot.status)
    }

    @Test
    fun noEntryIsShownWhenClockIsNotSynchronized() {
        val unsynced = QuotexClockSnapshot.unavailable("تعذرت قراءة ساعة المنصة.")
        val snapshot = M1EntryTiming.lock(SignalDirection.CALL, unsynced, 1_000L, true)
        val presentation = M1EntryTiming.present(snapshot, SignalDirection.CALL, 2_000L, unsynced, true)
        assertEquals(EntryWindowStatus.CLOCK_UNSYNCED, snapshot.status)
        assertEquals(EntryWindowStatus.CLOCK_UNSYNCED, presentation.status)
        assertTrue(presentation.title.contains("غير متزامنة"))
    }

    @Test
    fun utcMustBeConfirmedBeforeEntryTimingIsDisplayed() {
        val clock = syncedClock(second = 3, remaining = 57)
        val snapshot = M1EntryTiming.lock(SignalDirection.CALL, clock, 1_000L, false)
        val presentation = M1EntryTiming.present(snapshot, SignalDirection.CALL, 2_000L, clock, false)
        assertEquals(EntryWindowStatus.UTC_UNCONFIRMED, snapshot.status)
        assertEquals(EntryWindowStatus.UTC_UNCONFIRMED, presentation.status)
    }

    @Test
    fun waitNeverGetsAnEntryWindow() {
        val snapshot = M1EntryTiming.lock(
            SignalDirection.WAIT, syncedClock(second = 2, remaining = 58),
            nowElapsedMs = 1_000L, utcConfirmed = true
        )
        assertEquals(EntryWindowStatus.NO_SIGNAL, snapshot.status)
    }

    @Test
    fun repeatedPresentationCountsDownUsingMonotonicElapsedTime() {
        val clock = syncedClock(second = 6, remaining = 54)
        val snapshot = M1EntryTiming.lock(SignalDirection.CALL, clock, 10_000L, true)
        val presentation = M1EntryTiming.present(snapshot, SignalDirection.CALL, 12_000L, clock, true)
        assertEquals(EntryWindowStatus.OPEN, presentation.status)
        assertTrue(presentation.title.contains("تبقى 2 ث"))
    }
}

package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class M1EntryTimingTest {
    @Test
    fun signalInsideOpeningWindowShowsEntryNowAndCountdown() {
        val minuteOpen = 1_800_000L
        val snapshot = M1EntryTiming.lock(SignalDirection.CALL, minuteOpen + 3_200L)
        val view = M1EntryTiming.present(snapshot, SignalDirection.CALL, minuteOpen + 4_100L)

        assertEquals(EntryWindowStatus.OPEN, snapshot.status)
        assertEquals(EntryWindowStatus.OPEN, view.status)
        assertTrue(view.title.contains("الدخول الآن"))
        assertTrue(view.title.contains("6 ث"))
        val formatter = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        assertTrue(view.detail.contains(formatter.format(Date(minuteOpen))))
        assertTrue(view.detail.contains(formatter.format(Date(minuteOpen + M1EntryTiming.ENTRY_WINDOW_MS))))
    }

    @Test
    fun signalDetectedAfterOpeningWindowIsExpiredImmediately() {
        val minuteOpen = 1_800_000L
        val snapshot = M1EntryTiming.lock(SignalDirection.PUT, minuteOpen + 12_000L)
        val view = M1EntryTiming.present(snapshot, SignalDirection.PUT, minuteOpen + 12_000L)

        assertEquals(EntryWindowStatus.EXPIRED, snapshot.status)
        assertEquals(EntryWindowStatus.EXPIRED, view.status)
        assertTrue(view.title.contains("انتهت نافذة الإشارة"))
        assertTrue(view.detail.contains("لا تدخل متأخراً"))
    }

    @Test
    fun expiredTimingCannotReopenOnFollowingMinute() {
        val minuteOpen = 1_800_000L
        val snapshot = M1EntryTiming.lock(SignalDirection.CALL, minuteOpen + 12_000L)
        val later = M1EntryTiming.present(
            snapshot,
            SignalDirection.CALL,
            minuteOpen + M1EntryTiming.M1_INTERVAL_MS + 2_000L
        )
        assertEquals(EntryWindowStatus.EXPIRED, later.status)
    }

    @Test
    fun waitHasNoEntryTiming() {
        val snapshot = M1EntryTiming.lock(SignalDirection.WAIT, 1_800_000L)
        val view = M1EntryTiming.present(snapshot, SignalDirection.WAIT, 1_800_000L)
        assertEquals(EntryWindowStatus.NO_SIGNAL, snapshot.status)
        assertEquals(EntryWindowStatus.NO_SIGNAL, view.status)
        assertTrue(view.title.contains("لا توجد إشارة"))
    }
}

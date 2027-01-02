package com.quotexauto.omega

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class M1EntryTimingTest {
    private fun syncedClock() = QuotexClockSnapshot(
        status = QuotexClockSyncStatus.SYNCHRONIZED,
        hour = 13,
        minute = 43,
        second = 17,
        remainingSeconds = 43,
        platformClockText = "13:43:17",
        statusLabel = "متزامنة مع ساعة Quotex والعداد",
        reason = "متزامنة",
        observedElapsedMs = 100_000L
    )

    @Test
    fun strategyAnalysisStartsOnlyWhenQuotexClockIsSynchronizedAndUtcIsConfirmed() {
        assertTrue(M1EntryTiming.canAnalyze(syncedClock(), utcConfirmed = true))
        assertFalse(M1EntryTiming.canAnalyze(syncedClock(), utcConfirmed = false))
        assertFalse(
            M1EntryTiming.canAnalyze(
                QuotexClockSnapshot.unavailable("تعذرت قراءة ساعة المنصة."),
                utcConfirmed = true
            )
        )
    }

    @Test
    fun synchronizedClockPresentationShowsUtcWithoutEntryAdvice() {
        val presentation = M1EntryTiming.present(syncedClock(), utcConfirmed = true)
        assertTrue(presentation.title.contains("UTC"))
        assertTrue(presentation.detail.contains("13:43:17"))
        assertFalse(presentation.title.contains("الدخول الآن"))
        assertFalse(presentation.detail.contains("نافذة دخول"))
    }

    @Test
    fun unsynchronizedClockBlocksAnalysisAndExplainsWhy() {
        val presentation = M1EntryTiming.present(
            QuotexClockSnapshot.unavailable("ساعة Quotex غير مقروءة."),
            utcConfirmed = true
        )
        assertTrue(presentation.title.contains("لم يبدأ التحليل"))
        assertTrue(presentation.detail.contains("لن يصدر التطبيق"))
    }

    @Test
    fun utcConfirmationIsRequiredEvenWhenClockIsReadable() {
        val presentation = M1EntryTiming.present(syncedClock(), utcConfirmed = false)
        assertTrue(presentation.title.contains("أكّد UTC"))
        assertFalse(M1EntryTiming.canAnalyze(syncedClock(), utcConfirmed = false))
    }
}

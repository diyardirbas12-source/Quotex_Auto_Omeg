package com.quotexauto.omega

import kotlin.math.ceil

enum class EntryWindowStatus {
    NO_SIGNAL,
    OPEN,
    EXPIRED,
    CLOCK_UNSYNCED,
    UTC_UNCONFIRMED
}

data class EntryTimingSnapshot(
    val status: EntryWindowStatus,
    val minuteLabel: String = "",
    val deadlineElapsedMs: Long = 0L,
    val reason: String = ""
)

data class EntryTimingPresentation(
    val title: String,
    val detail: String,
    val status: EntryWindowStatus
)

object M1EntryTiming {
    const val M1_INTERVAL_MS = 60_000L
    const val ENTRY_WINDOW_MS = 10_000L

    fun lock(
        direction: SignalDirection,
        clock: QuotexClockSnapshot,
        nowElapsedMs: Long,
        utcConfirmed: Boolean
    ): EntryTimingSnapshot {
        if (direction == SignalDirection.WAIT) return EntryTimingSnapshot(EntryWindowStatus.NO_SIGNAL)
        val minuteLabel = clock.minuteLabel
        val second = clock.second
        if (!clock.isSynchronized || minuteLabel == null || second == null) {
            return EntryTimingSnapshot(
                status = EntryWindowStatus.CLOCK_UNSYNCED,
                reason = clock.reason
            )
        }
        if (!utcConfirmed) {
            return EntryTimingSnapshot(
                status = EntryWindowStatus.UTC_UNCONFIRMED,
                minuteLabel = minuteLabel,
                reason = "اضبط Quotex على UTC من Profile ثم أكّد ذلك في التطبيق."
            )
        }

        val deadline = nowElapsedMs + ((10 - second).coerceAtLeast(0) * 1_000L)
        val status = if (second < 10) EntryWindowStatus.OPEN else EntryWindowStatus.EXPIRED
        return EntryTimingSnapshot(status, minuteLabel, deadline)
    }

    fun present(
        snapshot: EntryTimingSnapshot?,
        direction: SignalDirection,
        nowElapsedMs: Long,
        clock: QuotexClockSnapshot,
        utcConfirmed: Boolean
    ): EntryTimingPresentation {
        if (direction == SignalDirection.WAIT || snapshot == null ||
            snapshot.status == EntryWindowStatus.NO_SIGNAL
        ) {
            return EntryTimingPresentation(
                "وقت الدخول: لا توجد إشارة",
                "لا يوجد إعداد تداول معتمد من المحرك المختار.",
                EntryWindowStatus.NO_SIGNAL
            )
        }

        if (!clock.isSynchronized) {
            return EntryTimingPresentation(
                "لا تدخل — ساعة Quotex غير متزامنة",
                clock.reason + " لا تستخدم توقيت الهاتف بدلاً منها.",
                EntryWindowStatus.CLOCK_UNSYNCED
            )
        }

        if (!utcConfirmed || snapshot.status == EntryWindowStatus.UTC_UNCONFIRMED) {
            return EntryTimingPresentation(
                "لا تدخل — لم يتم تأكيد UTC",
                "اختر UTC في Quotex: Profile > Time zone، ثم فعّل تأكيد UTC في التطبيق.",
                EntryWindowStatus.UTC_UNCONFIRMED
            )
        }

        if (snapshot.status == EntryWindowStatus.CLOCK_UNSYNCED) {
            return EntryTimingPresentation(
                "لا تدخل — لم تكتمل مزامنة الساعة",
                snapshot.reason.ifBlank { clock.reason },
                EntryWindowStatus.CLOCK_UNSYNCED
            )
        }

        val expired = snapshot.status == EntryWindowStatus.EXPIRED ||
            nowElapsedMs >= snapshot.deadlineElapsedMs
        if (expired) {
            val window = "نافذة UTC كانت " + snapshot.minuteLabel + ":00 إلى " +
                snapshot.minuteLabel + ":10. انتظر إشارة جديدة من شمعة مكتملة."
            return EntryTimingPresentation(
                "لا تدخل — انتهت نافذة الإشارة",
                window,
                EntryWindowStatus.EXPIRED
            )
        }

        val secondsLeft = ceil(
            (snapshot.deadlineElapsedMs - nowElapsedMs).coerceAtLeast(0L) / 1000.0
        ).toLong()
        return EntryTimingPresentation(
            "الدخول الآن • تبقى " + secondsLeft + " ث",
            "نافذة شمعة M1 حسب ساعة Quotex UTC: " + snapshot.minuteLabel + ":00 إلى " +
                snapshot.minuteLabel + ":10.",
            EntryWindowStatus.OPEN
        )
    }
}

package com.quotexauto.omega

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class EntryWindowStatus {
    NO_SIGNAL,
    OPEN,
    EXPIRED
}

data class EntryTimingSnapshot(
    val status: EntryWindowStatus,
    val candleOpenAtMs: Long,
    val deadlineAtMs: Long
)

data class EntryTimingPresentation(
    val title: String,
    val detail: String,
    val status: EntryWindowStatus
)

/**
 * M1 timing policy for a decision made from the last completed candle.
 *
 * The app has no broker-native timestamp feed. This window is aligned to the
 * Android device clock, clearly labeled as estimated, and must be checked
 * against the visible Quotex candle countdown before use.
 */
object M1EntryTiming {
    const val M1_INTERVAL_MS = 60_000L
    const val ENTRY_WINDOW_MS = 10_000L

    fun lock(direction: SignalDirection, nowMs: Long): EntryTimingSnapshot {
        if (direction == SignalDirection.WAIT) {
            return EntryTimingSnapshot(EntryWindowStatus.NO_SIGNAL, 0L, 0L)
        }
        val minuteOpen = nowMs - Math.floorMod(nowMs, M1_INTERVAL_MS)
        val deadline = minuteOpen + ENTRY_WINDOW_MS
        val status = if (nowMs < deadline) EntryWindowStatus.OPEN else EntryWindowStatus.EXPIRED
        return EntryTimingSnapshot(status, minuteOpen, deadline)
    }

    fun present(
        snapshot: EntryTimingSnapshot?,
        direction: SignalDirection,
        nowMs: Long
    ): EntryTimingPresentation {
        if (direction == SignalDirection.WAIT || snapshot == null ||
            snapshot.status == EntryWindowStatus.NO_SIGNAL
        ) {
            return EntryTimingPresentation(
                title = "وقت الدخول: لا توجد إشارة",
                detail = "انتظر إشارة جديدة من محرك السوق المختار.",
                status = EntryWindowStatus.NO_SIGNAL
            )
        }

        val formatter = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        val openText = formatter.format(Date(snapshot.candleOpenAtMs))
        val deadlineText = formatter.format(Date(snapshot.deadlineAtMs))
        val expired = snapshot.status == EntryWindowStatus.EXPIRED || nowMs >= snapshot.deadlineAtMs

        return if (!expired) {
            val secondsLeft = ((snapshot.deadlineAtMs - nowMs + 999L) / 1000L).coerceAtLeast(0L)
            EntryTimingPresentation(
                title = "الدخول الآن • تبقى $secondsLeft ث",
                detail = "نافذة هذه الإشارة: $openText إلى $deadlineText. التوقيت حسب ساعة الهاتف ويجب مطابقته مع عداد Quotex.",
                status = EntryWindowStatus.OPEN
            )
        } else {
            EntryTimingPresentation(
                title = "لا تدخل • انتهت نافذة الإشارة",
                detail = "انتهت نافذة الدخول عند $deadlineText. لا تدخل متأخراً على هذه الإشارة؛ انتظر إغلاق شمعة M1 وقراراً جديداً.",
                status = EntryWindowStatus.EXPIRED
            )
        }
    }
}

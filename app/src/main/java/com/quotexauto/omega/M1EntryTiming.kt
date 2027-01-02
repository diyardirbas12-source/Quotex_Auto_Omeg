package com.quotexauto.omega

data class EntryTimingPresentation(
    val title: String,
    val detail: String
)

/**
 * UTC gate for starting M1 analysis. It deliberately does not recommend
 * an entry time or show an entry countdown.
 */
object M1EntryTiming {
    fun canAnalyze(clock: QuotexClockSnapshot, utcConfirmed: Boolean): Boolean =
        utcConfirmed && clock.isSynchronized &&
            clock.minuteLabel != null && clock.second != null

    fun present(
        clock: QuotexClockSnapshot,
        utcConfirmed: Boolean
    ): EntryTimingPresentation {
        if (!utcConfirmed) {
            return EntryTimingPresentation(
                title = "لم يبدأ التحليل — أكّد UTC",
                detail = "اضبط Quotex على UTC من Profile > Time zone، ثم أكّد ذلك في التطبيق."
            )
        }
        if (!clock.isSynchronized || clock.minuteLabel == null || clock.second == null) {
            return EntryTimingPresentation(
                title = "لم يبدأ التحليل — ساعة Quotex غير متزامنة",
                detail = clock.reason + " لن يصدر التطبيق CALL أو PUT قبل استعادة المزامنة."
            )
        }
        return EntryTimingPresentation(
            title = "تحليل M1 يعمل وفق ساعة Quotex UTC",
            detail = "وقت المنصة: " + clock.platformClockText +
                " UTC. لا يعرض التطبيق وقتًا موصى به لدخول الصفقة."
        )
    }
}

package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.roundToInt

data class QuotexClockText(
    val clockText: String?,
    val countdownText: String?,
    val utcLabelDetected: Boolean = false
)

enum class QuotexClockSyncStatus { NOT_READABLE, VERIFYING, SYNCHRONIZED, MISMATCH }

data class QuotexClockSnapshot(
    val status: QuotexClockSyncStatus,
    val hour: Int? = null,
    val minute: Int? = null,
    val second: Int? = null,
    val remainingSeconds: Int? = null,
    val platformClockText: String = "غير مقروءة",
    val statusLabel: String = "بانتظار قراءة ساعة Quotex",
    val reason: String = "لم تُقرأ ساعة المنصة وعداد شمعة M1 بعد.",
    val observedElapsedMs: Long = 0L
) {
    val isSynchronized: Boolean get() = status == QuotexClockSyncStatus.SYNCHRONIZED
    val minuteLabel: String?
        get() = if (hour != null && minute != null) "%02d:%02d".format(hour, minute) else null

    companion object {
        fun unavailable(reason: String = "لم تُقرأ ساعة Quotex بوضوح.") =
            QuotexClockSnapshot(
                status = QuotexClockSyncStatus.NOT_READABLE,
                reason = reason,
                statusLabel = "ساعة Quotex غير مقروءة"
            )
    }
}

object QuotexClockParser {
    data class TimeOfDay(val hour: Int, val minute: Int, val second: Int) {
        val daySeconds: Int get() = hour * 3600 + minute * 60 + second
        val display: String get() = "%02d:%02d:%02d".format(hour, minute, second)
    }

    fun parseClock(raw: String?): TimeOfDay? {
        val text = normalize(raw ?: return null)
        val match = Regex("""(?<!\d)([01]?\d|2[0-3]):([0-5]\d):([0-5]\d)(?!\d)""")
            .find(text) ?: return null
        return runCatching {
            TimeOfDay(
                match.groupValues[1].toInt(),
                match.groupValues[2].toInt(),
                match.groupValues[3].toInt()
            )
        }.getOrNull()
    }

    /**
     * The clock OCR region is deliberately limited to the clock and its
     * adjacent timezone marker. Only an explicit UTC token confirms UTC.
     */
    fun hasUtcTimezoneLabel(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        return Regex("""(?i)(?<![A-Z])UTC(?![A-Z])""").containsMatchIn(raw)
    }

    /**
     * Search every time-like token in the OCR result. The countdown scan is
     * intentionally tall and may also see chart labels such as 18:24 or 20:00;
     * accept only a one-minute countdown (00:00..01:00).
     */
    fun parseM1Countdown(raw: String?): Int? {
        val text = normalize(raw ?: return null)
        val pattern = Regex("""(?<!\d)(\d{1,2}):([0-5]\d)(?!\d)""")
        for (match in pattern.findAll(text)) {
            val minutes = match.groupValues[1].toIntOrNull() ?: continue
            val seconds = match.groupValues[2].toIntOrNull() ?: continue
            val total = minutes * 60 + seconds
            if (minutes in 0..1 && total in 0..60) return total
        }
        return null
    }

    private fun normalize(value: String): String = buildString(value.length) {
        value.forEach { ch ->
            append(
                when (ch) {
                    '٠' -> '0'; '١' -> '1'; '٢' -> '2'; '٣' -> '3'; '٤' -> '4'
                    '٥' -> '5'; '٦' -> '6'; '٧' -> '7'; '٨' -> '8'; '٩' -> '9'
                    '۰' -> '0'; '۱' -> '1'; '۲' -> '2'; '۳' -> '3'; '۴' -> '4'
                    '۵' -> '5'; '۶' -> '6'; '۷' -> '7'; '۸' -> '8'; '۹' -> '9'
                    'O', 'o' -> '0'
                    'I', 'l', '|' -> '1'
                    '.', '：', '﹕' -> ':'
                    else -> ch
                }
            )
        }
    }
}

/**
 * Validates the OCR'd Quotex clock against the visible M1 countdown and then
 * checks that both advance at the same rate on consecutive screen captures.
 * It never falls back to the Android wall clock.
 */
class QuotexClockSynchronizer {
    private data class Sample(val daySeconds: Int, val remainingSeconds: Int, val elapsedMs: Long)
    private var previous: Sample? = null
    private var consecutiveGoodSamples = 0

    fun reset() {
        previous = null
        consecutiveGoodSamples = 0
    }

    fun observe(clockText: String?, countdownText: String?, elapsedRealtimeMs: Long): QuotexClockSnapshot {
        val clock = QuotexClockParser.parseClock(clockText)
        if (clock == null) {
            reset()
            return QuotexClockSnapshot.unavailable(
                "لم أتعرف على ساعة Quotex بصيغة HH:mm:ss داخل منطقة الساعة أعلى يسار المخطط."
            )
        }

        val remaining = QuotexClockParser.parseM1Countdown(countdownText)
        if (remaining == null) {
            reset()
            return QuotexClockSnapshot(
                status = QuotexClockSyncStatus.NOT_READABLE,
                hour = clock.hour,
                minute = clock.minute,
                second = clock.second,
                platformClockText = clock.display,
                statusLabel = "الساعة مقروءة؛ عداد M1 غير مقروء",
                reason = "قرأت ساعة Quotex (" + clock.display +
                    ")، لكن لم أتعرف على عداد MM:SS المتحرك على خط السعر. لم تبدأ مزامنة UTC بعد.",
                observedElapsedMs = elapsedRealtimeMs
            )
        }

        val expectedSecond = Math.floorMod(60 - remaining, 60)
        if (circularDifference(clock.second, expectedSecond, 60) > 2) {
            reset()
            return QuotexClockSnapshot(
                status = QuotexClockSyncStatus.MISMATCH,
                hour = clock.hour,
                minute = clock.minute,
                second = clock.second,
                remainingSeconds = remaining,
                platformClockText = clock.display,
                statusLabel = "تعارض ساعة/عداد Quotex",
                reason = "ساعة Quotex " + clock.display + " لا تتوافق مع عداد M1؛ أوقفت التحليل.",
                observedElapsedMs = elapsedRealtimeMs
            )
        }

        val current = Sample(clock.daySeconds, remaining, elapsedRealtimeMs)
        val old = previous
        if (old == null) {
            consecutiveGoodSamples = 1
        } else {
            val deltaMs = elapsedRealtimeMs - old.elapsedMs
            if (deltaMs in 500L..2_500L) {
                val elapsedSeconds = (deltaMs / 1000.0).roundToInt().coerceIn(1, 3)
                val expectedClock = Math.floorMod(old.daySeconds + elapsedSeconds, 86_400)
                val expectedRemaining = Math.floorMod(old.remainingSeconds - elapsedSeconds, 60)
                val clockContinues = circularDifference(clock.daySeconds, expectedClock, 86_400) <= 2
                val countdownContinues = circularDifference(remaining % 60, expectedRemaining, 60) <= 2
                consecutiveGoodSamples = if (clockContinues && countdownContinues) {
                    consecutiveGoodSamples + 1
                } else 1
            } else {
                consecutiveGoodSamples = 1
            }
        }
        previous = current

        val synchronized = consecutiveGoodSamples >= 2
        return QuotexClockSnapshot(
            status = if (synchronized) QuotexClockSyncStatus.SYNCHRONIZED else QuotexClockSyncStatus.VERIFYING,
            hour = clock.hour,
            minute = clock.minute,
            second = clock.second,
            remainingSeconds = remaining,
            platformClockText = clock.display,
            statusLabel = if (synchronized) "متزامنة مع ساعة Quotex والعداد" else "جارٍ التحقق من ساعة Quotex",
            reason = if (synchronized) {
                "تطابقت ساعة الشاشة مع عداد M1 في قراءتين متتاليتين."
            } else {
                "انتظر قراءة ثانية متتابعة متوافقة قبل اعتماد UTC."
            },
            observedElapsedMs = elapsedRealtimeMs
        )
    }

    private fun circularDifference(first: Int, second: Int, modulus: Int): Int {
        val raw = abs(first - second) % modulus
        return minOf(raw, modulus - raw)
    }
}

package com.quotexauto.omega

import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.util.ArrayDeque
import kotlin.math.abs

/**
 * Estimates the offset between Android epoch time and the UTC clock visibly
 * rendered by Quotex. The source timestamp is the frame-capture epoch, not the
 * later OCR callback time. Synchronization needs repeated low-jitter samples
 * and expires quickly if the clock is no longer visible.
 */
class QuotexClockSynchronizer(
    private val maxSampleAgeMillis: Long = 15_000L,
    private val maxOffsetSpreadMillis: Long = 2_500L
) {
    private val offsets = ArrayDeque<Long>()
    private var lastSampleDeviceEpochMillis = 0L

    @Synchronized
    fun observe(ocrText: String, frameDeviceEpochMillis: Long): Boolean {
        // Prefer a clearly labelled UTC clock, but accept an unlabelled clock only
        // when OCR found exactly one distinct HH:mm:ss value on the screen. This
        // accommodates platform time-zone settings without guessing between timers.
        val matches = CLOCK_REGEX.findAll(ocrText).toList()
        val distinctTimes = matches.map {
            it.groupValues[1] + ":" + it.groupValues[2] + ":" + it.groupValues[3]
        }.distinct()
        if (distinctTimes.size != 1) return false
        val match = matches.firstOrNull {
            it.groupValues[1] + ":" + it.groupValues[2] + ":" + it.groupValues[3] == distinctTimes.single()
        } ?: return false
        val hour = match.groupValues[1].toIntOrNull() ?: return false
        val minute = match.groupValues[2].toIntOrNull() ?: return false
        val second = match.groupValues[3].toIntOrNull() ?: return false
        if (hour !in 0..23 || minute !in 0..59 || second !in 0..59) return false

        val deviceDate = Instant.ofEpochMilli(frameDeviceEpochMillis)
            .atZone(ZoneOffset.UTC).toLocalDate()
        var platformDateTime = LocalDateTime.of(
            deviceDate, LocalTime.of(hour, minute, second)
        )
        var candidateEpoch = platformDateTime.toInstant(ZoneOffset.UTC).toEpochMilli()
        val dayDelta = candidateEpoch - frameDeviceEpochMillis
        if (dayDelta > 12L * 60L * 60L * 1000L) {
            platformDateTime = platformDateTime.minusDays(1)
            candidateEpoch = platformDateTime.toInstant(ZoneOffset.UTC).toEpochMilli()
        } else if (dayDelta < -12L * 60L * 60L * 1000L) {
            platformDateTime = platformDateTime.plusDays(1)
            candidateEpoch = platformDateTime.toInstant(ZoneOffset.UTC).toEpochMilli()
        }

        val newOffset = candidateEpoch - frameDeviceEpochMillis
        if (offsets.isNotEmpty()) {
            val current = median(offsets.toList())
            if (abs(newOffset - current) > maxOffsetSpreadMillis) offsets.clear()
        }
        offsets.addLast(newOffset)
        while (offsets.size > 3) offsets.removeFirst()
        lastSampleDeviceEpochMillis = frameDeviceEpochMillis
        return isSynchronized(frameDeviceEpochMillis)
    }

    @Synchronized
    fun now(deviceEpochMillis: Long): Long? {
        if (!isSynchronized(deviceEpochMillis)) return null
        return deviceEpochMillis + median(offsets.toList())
    }

    @Synchronized
    fun isSynchronized(deviceEpochMillis: Long): Boolean =
        offsets.size >= 2 &&
            deviceEpochMillis >= lastSampleDeviceEpochMillis &&
            deviceEpochMillis - lastSampleDeviceEpochMillis <= maxSampleAgeMillis &&
            (offsets.maxOrNull()!! - offsets.minOrNull()!! <= maxOffsetSpreadMillis)

    @Synchronized
    fun offsetMillis(deviceEpochMillis: Long): Long? =
        if (isSynchronized(deviceEpochMillis)) median(offsets.toList()) else null

    @Synchronized
    fun reset() {
        offsets.clear()
        lastSampleDeviceEpochMillis = 0L
    }

    private fun median(values: List<Long>): Long {
        val sorted = values.sorted()
        return sorted[sorted.size / 2]
    }

    companion object {
        private val CLOCK_REGEX = Regex(
            """(?:\bUTC\s*)?(\d{1,2}):(\d{2}):(\d{2})(?:\s*\bUTC)?""",
            RegexOption.IGNORE_CASE
        )
    }
}

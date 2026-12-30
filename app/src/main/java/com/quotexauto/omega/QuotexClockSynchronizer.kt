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
    private var pendingCandidateOffsets = emptyList<Long>()
    private var lastSampleDeviceEpochMillis = 0L

    @Synchronized
    fun observe(ocrText: String, frameDeviceEpochMillis: Long): Boolean {
        // Prefer a clock labelled UTC. If the screen has several HH:mm:ss values
        // (for example a clock plus an expiry timer), identify the one whose
        // offset from the captured device time remains stable across reads.
        val times = CLOCK_REGEX.findAll(ocrText).map { match ->
            match.groupValues[1] + ":" + match.groupValues[2] + ":" + match.groupValues[3]
        }.distinct().toList()

        val candidates = times.mapNotNull { token ->
            val parts = token.split(":")
            val hour = parts.getOrNull(0)?.toIntOrNull() ?: return@mapNotNull null
            val minute = parts.getOrNull(1)?.toIntOrNull() ?: return@mapNotNull null
            val second = parts.getOrNull(2)?.toIntOrNull() ?: return@mapNotNull null
            if (hour !in 0..23 || minute !in 0..59 || second !in 0..59) return@mapNotNull null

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
            candidateEpoch - frameDeviceEpochMillis
        }.distinct().toList()

        if (candidates.isEmpty()) return false
        val hadPreviousCandidates = pendingCandidateOffsets.isNotEmpty()
        val stableCandidates: List<Long> = if (!hadPreviousCandidates) {
            emptyList()
        } else {
            candidates.filter { current ->
                pendingCandidateOffsets.any { previous ->
                    abs(current - previous) <= maxOffsetSpreadMillis
                }
            }
        }
        pendingCandidateOffsets = candidates

        // A single visible clock value can seed synchronization immediately;
        // the next stable read completes it. When multiple time values are
        // visible, wait until one proves stable across successive captures.
        val newOffset = when {
            stableCandidates.isNotEmpty() -> {
                val spread = (stableCandidates.maxOrNull() ?: return false) -
                    (stableCandidates.minOrNull() ?: return false)
                if (spread > 1_000L) return false
                median(stableCandidates)
            }
            !hadPreviousCandidates && candidates.size == 1 -> candidates.single()
            else -> return false
        }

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
        pendingCandidateOffsets = emptyList()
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

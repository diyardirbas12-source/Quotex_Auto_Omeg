package com.quotexauto.omega

/**
 * Verifies that the latest visible candle actually rolls over with the
 * synchronized M1 clock. A fresh clock alone cannot prove that the chart image
 * has advanced; the previous forming track must become the newest closed bar
 * while a different forming track appears in the immediately following minute.
 */
internal class ChartMinuteAlignmentGuard {
    private var observedIntervalId = Long.MIN_VALUE
    private var formingTrackId = 0L
    private var formingTrackSinceInterval = Long.MIN_VALUE
    private var expectedClosedTrackId = 0L
    private var expectedCloseIntervalId = Long.MIN_VALUE
    private var alignedIntervalId = Long.MIN_VALUE
    private var alignedClosedTrackId = 0L

    @Synchronized
    fun observe(
        intervalId: Long,
        latestClosedTrackId: Long,
        currentFormingTrackId: Long,
        rolloverVerifiedByTracker: Boolean = false
    ): Boolean {
        if (intervalId <= 0L || latestClosedTrackId <= 0L || currentFormingTrackId <= 0L) {
            alignedIntervalId = Long.MIN_VALUE
            return false
        }

        if (observedIntervalId == Long.MIN_VALUE || intervalId < observedIntervalId) {
            reset()
            observedIntervalId = intervalId
            formingTrackId = currentFormingTrackId
            formingTrackSinceInterval = intervalId
            return false
        }

        if (intervalId > observedIntervalId) {
            val previousFormingTrack = formingTrackId
            val previousTrackAge = intervalId - formingTrackSinceInterval
            val isConsecutiveMinute = intervalId == observedIntervalId + 1L &&
                previousTrackAge == 1L
            expectedClosedTrackId = if (isConsecutiveMinute) previousFormingTrack else 0L
            expectedCloseIntervalId = intervalId
            observedIntervalId = intervalId
            alignedIntervalId = Long.MIN_VALUE

            val closedExactlyPreviousTrack = expectedClosedTrackId > 0L &&
                latestClosedTrackId == expectedClosedTrackId &&
                currentFormingTrackId != expectedClosedTrackId
            val verifiedBySequence = isConsecutiveMinute &&
                rolloverVerifiedByTracker &&
                latestClosedTrackId != currentFormingTrackId
            if (closedExactlyPreviousTrack || verifiedBySequence) {
                alignedIntervalId = intervalId
                alignedClosedTrackId = latestClosedTrackId
                expectedClosedTrackId = 0L
                formingTrackId = currentFormingTrackId
                formingTrackSinceInterval = intervalId
                return true
            }

            // Do not rebase onto an unchanged stale candle. A genuinely new
            // forming track can become the baseline for the next exact minute.
            if (currentFormingTrackId != previousFormingTrack) {
                formingTrackId = currentFormingTrackId
                formingTrackSinceInterval = intervalId
            }
            return false
        }

        if (alignedIntervalId == intervalId) {
            if (currentFormingTrackId != formingTrackId ||
                latestClosedTrackId != alignedClosedTrackId
            ) {
                // Candle tracking or the newest closed bar changed during the
                // minute; invalidate this minute until the next exact rollover.
                alignedIntervalId = Long.MIN_VALUE
                alignedClosedTrackId = 0L
                expectedClosedTrackId = 0L
                formingTrackId = currentFormingTrackId
                formingTrackSinceInterval = intervalId
                return false
            }
            return true
        }

        val closedExpectedTrack = expectedCloseIntervalId == intervalId &&
            expectedClosedTrackId > 0L &&
            latestClosedTrackId == expectedClosedTrackId &&
            currentFormingTrackId != expectedClosedTrackId
        val verifiedLateRollover = expectedCloseIntervalId == intervalId &&
            rolloverVerifiedByTracker &&
            latestClosedTrackId != currentFormingTrackId
        if (closedExpectedTrack || verifiedLateRollover) {
            alignedIntervalId = intervalId
            alignedClosedTrackId = latestClosedTrackId
            expectedClosedTrackId = 0L
            formingTrackId = currentFormingTrackId
            formingTrackSinceInterval = intervalId
            return true
        }

        if (currentFormingTrackId != formingTrackId) {
            formingTrackId = currentFormingTrackId
            formingTrackSinceInterval = intervalId
        }
        return false
    }

    @Synchronized
    fun isAlignedFor(intervalId: Long): Boolean = alignedIntervalId == intervalId

    @Synchronized
    fun reset() {
        observedIntervalId = Long.MIN_VALUE
        formingTrackId = 0L
        formingTrackSinceInterval = Long.MIN_VALUE
        expectedClosedTrackId = 0L
        expectedCloseIntervalId = Long.MIN_VALUE
        alignedIntervalId = Long.MIN_VALUE
        alignedClosedTrackId = 0L
    }
}

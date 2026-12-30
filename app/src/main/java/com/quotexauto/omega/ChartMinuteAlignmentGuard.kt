package com.quotexauto.omega

/**
 * Establishes M1 chart alignment from a synchronized Quotex clock plus a
 * stable visual identity pair (latest closed candle, current forming candle).
 *
 * The old implementation invalidated alignment whenever either track ID
 * changed and then waited for the next exact rollover. That could keep the
 * pre-close signal window permanently blocked if candle tracking briefly
 * reassigned an ID during the minute. We now require two consecutive frames
 * with the same valid pair. A tracker-proven rollover can still align at once.
 *
 * The service separately checks clock synchronization, M1 timeframe, candle
 * history, image quality and visual-freeze diagnostics before publishing.
 */
internal class ChartMinuteAlignmentGuard(
    private val requiredStableFrames: Int = 2
) {
    private var observedIntervalId = Long.MIN_VALUE
    private var candidateClosedTrackId = 0L
    private var candidateFormingTrackId = 0L
    private var stableFrames = 0
    private var alignedIntervalId = Long.MIN_VALUE
    private var alignedClosedTrackId = 0L
    private var alignedFormingTrackId = 0L

    init {
        require(requiredStableFrames >= 2)
    }

    @Synchronized
    fun observe(
        intervalId: Long,
        latestClosedTrackId: Long,
        currentFormingTrackId: Long,
        rolloverVerifiedByTracker: Boolean = false
    ): Boolean {
        if (intervalId <= 0L ||
            latestClosedTrackId <= 0L ||
            currentFormingTrackId <= 0L ||
            latestClosedTrackId == currentFormingTrackId
        ) {
            clearCandidate()
            alignedIntervalId = Long.MIN_VALUE
            alignedClosedTrackId = 0L
            alignedFormingTrackId = 0L
            return false
        }

        if (intervalId < observedIntervalId) {
            reset()
        }

        if (intervalId != observedIntervalId) {
            observedIntervalId = intervalId
            clearCandidate()
            alignedIntervalId = Long.MIN_VALUE
            alignedClosedTrackId = 0L
            alignedFormingTrackId = 0L
        }

        if (rolloverVerifiedByTracker) {
            candidateClosedTrackId = latestClosedTrackId
            candidateFormingTrackId = currentFormingTrackId
            stableFrames = requiredStableFrames
            alignedIntervalId = intervalId
            alignedClosedTrackId = latestClosedTrackId
            alignedFormingTrackId = currentFormingTrackId
            return true
        }

        if (candidateClosedTrackId == latestClosedTrackId &&
            candidateFormingTrackId == currentFormingTrackId
        ) {
            stableFrames++
        } else {
            candidateClosedTrackId = latestClosedTrackId
            candidateFormingTrackId = currentFormingTrackId
            stableFrames = 1
        }

        if (stableFrames >= requiredStableFrames) {
            alignedIntervalId = intervalId
            alignedClosedTrackId = latestClosedTrackId
            alignedFormingTrackId = currentFormingTrackId
            return true
        }

        alignedIntervalId = Long.MIN_VALUE
        alignedClosedTrackId = 0L
        alignedFormingTrackId = 0L
        return false
    }

    @Synchronized
    fun isAlignedFor(intervalId: Long): Boolean =
        alignedIntervalId == intervalId &&
            alignedClosedTrackId > 0L &&
            alignedFormingTrackId > 0L &&
            alignedClosedTrackId != alignedFormingTrackId

    private fun clearCandidate() {
        candidateClosedTrackId = 0L
        candidateFormingTrackId = 0L
        stableFrames = 0
    }

    @Synchronized
    fun reset() {
        observedIntervalId = Long.MIN_VALUE
        clearCandidate()
        alignedIntervalId = Long.MIN_VALUE
        alignedClosedTrackId = 0L
        alignedFormingTrackId = 0L
    }
}

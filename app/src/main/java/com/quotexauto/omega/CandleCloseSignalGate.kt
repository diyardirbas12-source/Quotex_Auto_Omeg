package com.quotexauto.omega

/**
 * Time-window helper for the final seconds of each one-minute interval.
 * It evaluates a potential entry from 40 seconds to 30 seconds before the next
 * device-clock minute, then finalizes once. A missed window is skipped, not delayed.
 *
 * Uses device epoch time; it cannot verify Quotex server-clock synchronization.
 */
class CandleCloseSignalGate(
    private val intervalMillis: Long = 60_000L,
    private val leadMillis: Long = 40_000L,
    private val finalizationMillis: Long = 30_000L
) {
    init {
        require(intervalMillis > 0L)
        require(leadMillis in 1 until intervalMillis)
        require(finalizationMillis in 1..leadMillis)
    }

    fun intervalId(nowMillis: Long): Long =
        Math.floorDiv(nowMillis, intervalMillis)

    fun remainingMillis(nowMillis: Long): Long =
        intervalMillis - Math.floorMod(nowMillis, intervalMillis)

    /** Broad pre-entry window; remains true through the finalization range. */
    fun isInPublishWindow(nowMillis: Long): Boolean =
        remainingMillis(nowMillis) in 1..leadMillis

    /** Exact evidence-collection band, e.g. 40 to 30 seconds before M1 entry. */
    fun isInQualificationWindow(nowMillis: Long): Boolean =
        remainingMillis(nowMillis) in finalizationMillis..leadMillis

    fun isFinalizationTime(nowMillis: Long): Boolean =
        remainingMillis(nowMillis) in 1..finalizationMillis

    fun reset() {
        // Stateless helper. Kept for the service lifecycle call sites.
    }
}

package com.quotexauto.omega

/**
 * Selects the next M1 entry only when 30–40 seconds remain before its opening.
 * A short grace interval protects against screen-capture frame jitter near the
 * 30-second lock point. Missing that deadline skips the target minute entirely.
 */
class CandleCloseSignalGate(
    private val intervalMillis: Long = 60_000L,
    private val leadMillis: Long = 40_000L,
    private val finalizationMillis: Long = 30_000L,
    private val finalizationGraceMillis: Long = 2_500L
) {
    init {
        require(intervalMillis > 0L)
        require(leadMillis in 1 until intervalMillis)
        require(finalizationMillis in 1..leadMillis)
        require(finalizationGraceMillis in 1 until finalizationMillis)
    }

    fun intervalId(nowMillis: Long): Long =
        Math.floorDiv(nowMillis, intervalMillis)

    fun remainingMillis(nowMillis: Long): Long =
        intervalMillis - Math.floorMod(nowMillis, intervalMillis)

    /** Candidate collection opens with 40 seconds remaining and ends at the lock deadline. */
    fun isInPublishWindow(nowMillis: Long): Boolean =
        remainingMillis(nowMillis) in (finalizationMillis - finalizationGraceMillis)..leadMillis

    /** Lock at the 30-second boundary, allowing a brief capture-jitter grace. */
    fun isFinalizationTime(nowMillis: Long): Boolean =
        remainingMillis(nowMillis) in (finalizationMillis - finalizationGraceMillis)..finalizationMillis

    /** Once the grace period expires, the target minute is skipped, never entered late. */
    fun isDeadlineMissed(nowMillis: Long): Boolean =
        remainingMillis(nowMillis) in 1 until (finalizationMillis - finalizationGraceMillis)

    fun reset() {
        // Stateless helper. Kept for the service lifecycle call sites.
    }
}

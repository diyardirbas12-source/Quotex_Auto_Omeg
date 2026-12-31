package com.quotexauto.omega

/**
 * Opens an 11-second candidate window and locks only in the 5.0-to-4.5-second
 * pre-boundary interval. Candidates that miss the finalization window are skipped.
 */
class CandleCloseSignalGate(
    private val intervalMillis: Long = 60_000L,
    private val leadMillis: Long = 11_000L,
    private val finalizationMillis: Long = 5_000L,
    private val finalizationGraceMillis: Long = 500L
) {
    init {
        require(intervalMillis > 0L)
        require(leadMillis in 1 until intervalMillis)
        require(finalizationMillis in 1..leadMillis)
        require(finalizationGraceMillis in 1 until finalizationMillis)
    }

    fun intervalId(nowMillis: Long): Long = Math.floorDiv(nowMillis, intervalMillis)
    fun remainingMillis(nowMillis: Long): Long = intervalMillis - Math.floorMod(nowMillis, intervalMillis)

    fun isInPublishWindow(nowMillis: Long): Boolean =
        remainingMillis(nowMillis) in (finalizationMillis - finalizationGraceMillis)..leadMillis

    fun isFinalizationTime(nowMillis: Long): Boolean =
        remainingMillis(nowMillis) in (finalizationMillis - finalizationGraceMillis)..finalizationMillis

    fun isDeadlineMissed(nowMillis: Long): Boolean =
        remainingMillis(nowMillis) in 1 until (finalizationMillis - finalizationGraceMillis)

    fun reset() { /* Stateless helper retained for service lifecycle calls. */ }
}

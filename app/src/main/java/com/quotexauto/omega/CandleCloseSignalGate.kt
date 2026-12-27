package com.quotexauto.omega

/**
 * Selects a narrow pre-entry window. The service can collect candidates from
 * leadMillis down to finalizationFloorMillis, then can publish only inside the
 * finalization band. Device time is used; broker-server synchronization is not verified.
 */
class CandleCloseSignalGate(
    private val intervalMillis: Long = 60_000L,
    private val leadMillis: Long = 30_000L,
    private val finalizationMillis: Long = 5_000L,
    private val finalizationFloorMillis: Long = 1L
) {
    init {
        require(intervalMillis > 0L)
        require(leadMillis in 1 until intervalMillis)
        require(finalizationMillis in 1..leadMillis)
        require(finalizationFloorMillis in 1..finalizationMillis)
    }

    fun intervalId(nowMillis: Long): Long =
        Math.floorDiv(nowMillis, intervalMillis)

    fun remainingMillis(nowMillis: Long): Long =
        intervalMillis - Math.floorMod(nowMillis, intervalMillis)

    /** Candidate collection window, measured as time remaining to the entry minute. */
    fun isInPublishWindow(nowMillis: Long): Boolean =
        remainingMillis(nowMillis) in finalizationFloorMillis..leadMillis

    /** Narrow band in which a qualified and repeatedly confirmed candidate may be locked. */
    fun isFinalizationTime(nowMillis: Long): Boolean =
        remainingMillis(nowMillis) in finalizationFloorMillis..finalizationMillis

    fun reset() {
        // Stateless helper. Kept for service lifecycle call sites.
    }
}

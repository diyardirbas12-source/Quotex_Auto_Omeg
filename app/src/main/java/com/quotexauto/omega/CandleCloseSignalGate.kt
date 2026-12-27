package com.quotexauto.omega

/**
 * Time-window helper for the final seconds of each one-minute interval.
 * It collects independent frame reads during the final 20 seconds of the minute,
 * then finalizes once 10 seconds remain before the next device-clock minute.
 *
 * Uses device epoch time; it cannot verify Quotex server-clock synchronization.
 */
class CandleCloseSignalGate(
    private val intervalMillis: Long = 60_000L,
    private val leadMillis: Long = 20_000L,
    private val finalizationMillis: Long = 10_000L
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

    fun isInPublishWindow(nowMillis: Long): Boolean =
        remainingMillis(nowMillis) in 1..leadMillis

    fun isFinalizationTime(nowMillis: Long): Boolean =
        remainingMillis(nowMillis) in 1..finalizationMillis

    fun reset() {
        // Stateless helper. Kept for the service lifecycle call sites.
    }
}

package com.quotexauto.omega

/**
 * Emits one scheduling event per local one-minute wall-clock interval,
 * only during the final 10,000 ms before the next minute boundary.
 *
 * The device clock is only an approximation of the broker's candle clock.
 */
class CandleCloseSignalGate(
    private val intervalMillis: Long = 60_000L,
    private val leadMillis: Long = 10_000L
) {
    private var lastPublishedInterval: Long = Long.MIN_VALUE

    init {
        require(intervalMillis > 0L)
        require(leadMillis in 1 until intervalMillis)
    }

    @Synchronized
    fun shouldPublish(nowMillis: Long): Boolean {
        val intervalId = Math.floorDiv(nowMillis, intervalMillis)
        val elapsed = Math.floorMod(nowMillis, intervalMillis)
        val remaining = intervalMillis - elapsed
        if (remaining !in 1..leadMillis) return false
        if (intervalId == lastPublishedInterval) return false
        lastPublishedInterval = intervalId
        return true
    }

    @Synchronized
    fun reset() {
        lastPublishedInterval = Long.MIN_VALUE
    }
}

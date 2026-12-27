package com.quotexauto.omega

import kotlin.math.abs

/**
 * Converts Android's wall-clock epoch anchor into monotonic elapsed time.
 * This prevents a user/system wall-clock adjustment from shifting a minute
 * interval after capture starts. It does NOT synchronize to the Quotex server.
 */
class MonotonicMinuteClock(
    private val wallJumpToleranceMillis: Long = 1_500L
) {
    private var anchorEpochMillis: Long? = null
    private var anchorElapsedMillis: Long? = null
    private var wallClockChanged = false

    @Synchronized
    fun start(wallEpochMillis: Long, elapsedRealtimeMillis: Long) {
        require(wallEpochMillis > 0L)
        require(elapsedRealtimeMillis >= 0L)
        anchorEpochMillis = wallEpochMillis
        anchorElapsedMillis = elapsedRealtimeMillis
        wallClockChanged = false
    }

    @Synchronized
    fun now(elapsedRealtimeMillis: Long): Long {
        val epoch = anchorEpochMillis ?: error("Clock has not been started")
        val elapsed = anchorElapsedMillis ?: error("Clock has not been started")
        require(elapsedRealtimeMillis >= elapsed)
        return epoch + (elapsedRealtimeMillis - elapsed)
    }

    /**
     * Difference between Android wall time and the session's monotonic epoch.
     * This detects local clock adjustments/drift since capture began; it is
     * not a measurement against the Quotex server clock.
     */
    @Synchronized
    fun wallClockOffsetMillis(wallEpochMillis: Long, elapsedRealtimeMillis: Long): Long =
        wallEpochMillis - now(elapsedRealtimeMillis)

    @Synchronized
    fun detectWallClockChange(wallEpochMillis: Long, elapsedRealtimeMillis: Long): Boolean {
        val changed = abs(wallClockOffsetMillis(wallEpochMillis, elapsedRealtimeMillis)) > wallJumpToleranceMillis
        if (changed) wallClockChanged = true
        return changed
    }

    @Synchronized
    fun hasWallClockChanged(): Boolean = wallClockChanged

    @Synchronized
    fun reset() {
        anchorEpochMillis = null
        anchorElapsedMillis = null
        wallClockChanged = false
    }
}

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

    @Synchronized
    fun detectWallClockChange(wallEpochMillis: Long, elapsedRealtimeMillis: Long): Boolean {
        val estimated = now(elapsedRealtimeMillis)
        val changed = abs(wallEpochMillis - estimated) > wallJumpToleranceMillis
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

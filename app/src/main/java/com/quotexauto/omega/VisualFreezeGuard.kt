package com.quotexauto.omega

/**
 * Repeated chart pixels alone do not prove a frozen capture: a quiet market can
 * leave candles unchanged. The visible Quotex UTC clock must also have gone stale.
 */
internal object VisualFreezeGuard {
    const val REQUIRED_UNCHANGED_FRAMES = 12

    fun isFrozen(unchangedFrames: Int, quotexClockReady: Boolean): Boolean =
        unchangedFrames >= REQUIRED_UNCHANGED_FRAMES && !quotexClockReady

    fun diagnosticFrameCount(unchangedFrames: Int, quotexClockReady: Boolean): Int =
        if (isFrozen(unchangedFrames, quotexClockReady)) unchangedFrames else 0
}

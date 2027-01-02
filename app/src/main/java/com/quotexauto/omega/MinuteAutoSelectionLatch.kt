package com.quotexauto.omega

import java.util.Locale

/**
 * During the final publication window the current candle is about to expire,
 * so AUTO must lock its choice against the next target interval. On ordinary
 * frames the current interval remains the key. At the next open, that target
 * interval becomes current and the existing lock is reused.
 */
internal object StrategySelectionInterval {
    fun forFrame(currentIntervalId: Long, isInPublishWindow: Boolean): Long =
        if (isInPublishWindow) currentIntervalId + 1L else currentIntervalId
}

/**
 * Holds the first valid AUTO engine selection for one source M1 interval.
 * Null/WAIT selections are deliberately not latched: AUTO may keep scanning
 * until an eligible setup appears, then the selected engine remains fixed.
 */
internal class MinuteAutoSelectionLatch {
    private var activePair: String = ""
    private var activeIntervalId: Long = Long.MIN_VALUE
    private var lockedSelection: AtlasAutoSelectionResult? = null

    @Synchronized
    fun current(pair: String, intervalId: Long): AtlasAutoSelectionResult? =
        if (pairKey(pair) == activePair && intervalId == activeIntervalId) {
            lockedSelection
        } else {
            null
        }

    @Synchronized
    fun lock(
        pair: String,
        intervalId: Long,
        candidate: AtlasAutoSelectionResult
    ): AtlasAutoSelectionResult {
        if (candidate.option == null) return candidate

        val key = pairKey(pair)
        if (key != activePair || intervalId != activeIntervalId) {
            activePair = key
            activeIntervalId = intervalId
            lockedSelection = candidate
            return candidate
        }

        val existing = lockedSelection
        if (existing != null) return existing
        lockedSelection = candidate
        return candidate
    }

    @Synchronized
    fun reset() {
        activePair = ""
        activeIntervalId = Long.MIN_VALUE
        lockedSelection = null
    }

    private fun pairKey(pair: String): String = pair.trim().uppercase(Locale.ROOT)
}

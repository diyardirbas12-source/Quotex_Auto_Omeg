package com.quotexauto.omega

/**
 * One immutable direction per target M1 interval.
 *
 * The current minute may continue showing its already-locked decision while
 * the next-minute candidate is collected. A second candidate can never replace
 * the decision already committed for the same target interval.
 */
class MinuteSignalLatch {
    private var targetIntervalId: Long = Long.MIN_VALUE
    private var lockedDecision: IndicatorDecision? = null

    @Synchronized
    fun lock(targetId: Long, candidate: IndicatorDecision): Boolean {
        if (candidate.signal != "UP" && candidate.signal != "DOWN") return false
        if (targetId <= targetIntervalId) return false
        targetIntervalId = targetId
        lockedDecision = candidate
        return true
    }

    @Synchronized
    fun isLockedFor(targetId: Long): Boolean =
        targetIntervalId == targetId && lockedDecision != null

    @Synchronized
    fun decisionFor(targetId: Long): IndicatorDecision? =
        if (targetIntervalId == targetId) lockedDecision else null

    @Synchronized
    fun reset() {
        targetIntervalId = Long.MIN_VALUE
        lockedDecision = null
    }
}

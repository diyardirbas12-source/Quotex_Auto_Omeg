package com.quotexauto.omega

/**
 * Final publication boundary for an already-evaluated, independent strategy.
 *
 * The selected engine has already applied its own setup rules and score threshold.
 * This class does not recalculate technical quality or impose a shared score floor;
 * it only protects publication from invalid chart readiness or a non-directional result.
 */
object StrategySignalAdmission {
    /** Minimum technical setup score required before any strategy can publish an entry. */
    const val MINIMUM_ENTRY_SCORE = 70

    fun canPublish(frameReady: Boolean, decision: IndicatorDecision): Boolean =
        frameReady &&
            (decision.signal == "UP" || decision.signal == "DOWN") &&
            decision.strengthScore >= MINIMUM_ENTRY_SCORE
}

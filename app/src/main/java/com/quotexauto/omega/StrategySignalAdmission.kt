package com.quotexauto.omega

/**
 * Final publication boundary for an already-evaluated, independent strategy.
 *
 * The selected engine has already applied its own setup rules and score threshold.
 * This class does not recalculate technical quality or impose a shared score floor;
 * it only protects publication from invalid chart readiness or a non-directional result.
 */
object StrategySignalAdmission {
    fun canPublish(frameReady: Boolean, decision: IndicatorDecision): Boolean =
        frameReady && (decision.signal == "UP" || decision.signal == "DOWN")
}

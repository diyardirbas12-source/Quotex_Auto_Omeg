package com.quotexauto.omega

/**
 * Final publication boundary for an already-evaluated, independent strategy.
 *
 * The selected engine applies its own setup rules first. This final boundary then
 * enforces a shared minimum technical score and valid chart readiness before
 * allowing any strategy to publish an entry. The score is not a win probability.
 */
object StrategySignalAdmission {
    /** Minimum technical setup score required before any strategy can publish an entry. */
    const val MINIMUM_ENTRY_SCORE = 70

    fun canPublish(frameReady: Boolean, decision: IndicatorDecision): Boolean =
        frameReady &&
            (decision.signal == "UP" || decision.signal == "DOWN") &&
            decision.strengthScore >= MINIMUM_ENTRY_SCORE

    /**
     * Revalidates all non-directional admission gates at the actual entry boundary.
     * Risk checks may reject a setup; they never replace its selected direction.
     */
    fun canConfirmEntry(
        frameReady: Boolean,
        decision: IndicatorDecision,
        noiseBlocked: Boolean,
        falseSignalBlocked: Boolean,
        payoutAllowed: Boolean
    ): Boolean =
        canPublish(frameReady, decision) &&
            !noiseBlocked &&
            !falseSignalBlocked &&
            payoutAllowed
}

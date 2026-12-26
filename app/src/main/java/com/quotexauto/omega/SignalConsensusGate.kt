package com.quotexauto.omega

/**
 * Short rolling confirmation for valid directional candidates.
 * The adaptive engine already scores mixed evidence, so confirmation is based
 * on recent directional agreement rather than a high score gate.
 */
class SignalConsensusGate(
    private val windowSize: Int = 3,
    private val requiredMatches: Int = 2,
    private val minimumScore: Int = StrategyEngine.ENTRY_SCORE_FLOOR
) {
    private val history = mutableListOf<IndicatorDecision?>()

    init {
        require(windowSize > 0)
        require(requiredMatches in 1..windowSize)
        require(minimumScore in 0..100)
    }

    @Synchronized
    fun observe(candidate: IndicatorDecision): IndicatorDecision? {
        val accepted = candidate.takeIf {
            it.signal in setOf("UP", "DOWN") && it.strengthScore >= minimumScore
        }
        history.add(accepted)
        while (history.size > windowSize) history.removeAt(0)

        val direction = listOf("UP", "DOWN").firstOrNull { target ->
            history.count { it?.signal == target } >= requiredMatches
        } ?: return null

        val matching = history.filterNotNull().filter { it.signal == direction }
        val best = matching.maxByOrNull { it.strengthScore } ?: return null
        return best.copy(
            reason = best.reason + " • تأكيد قصير: $direction في ${matching.size}/$windowSize إطارات."
        )
    }

    @Synchronized
    fun reset() {
        history.clear()
    }
}

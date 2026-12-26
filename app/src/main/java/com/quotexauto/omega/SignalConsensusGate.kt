package com.quotexauto.omega

/**
 * Rejects one-frame spikes. A direction must appear in 3 of the last 5 analyzed frames.
 * Each accepted frame must already pass the strategy's minimum confluence score.
 */
class SignalConsensusGate(
    private val windowSize: Int = 5,
    private val requiredMatches: Int = 3,
    private val minimumScore: Int = 78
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
            it.signal == "UP" || (it.signal == "DOWN" && it.strengthScore >= minimumScore)
        }?.takeIf { it.strengthScore >= minimumScore }
        history.add(accepted)
        while (history.size > windowSize) history.removeAt(0)

        val direction = listOf("UP", "DOWN").firstOrNull { target ->
            history.count { it?.signal == target } >= requiredMatches
        } ?: return null

        val matching = history.filterNotNull().filter { it.signal == direction }
        val best = matching.maxByOrNull { it.strengthScore } ?: return null
        return best.copy(
            reason = best.reason + " • ثبات زمني: $direction في ${matching.size}/${windowSize} إطارات."
        )
    }

    @Synchronized
    fun reset() {
        history.clear()
    }
}

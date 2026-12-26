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
        if (matching.size < requiredMatches) return null

        // Use the mean of agreeing frames rather than the single best frame:
        // this prevents one unusually high reading from overstating confirmation.
        val meanScore = matching.map { it.strengthScore }.average().toInt()
        val opposing = history.count { it != null && it.signal != direction }
        val confirmedScore = (meanScore - opposing * 3).coerceIn(
            StrategyEngine.ENTRY_SCORE_FLOOR,
            96
        )
        val bestReason = matching.maxByOrNull { it.strengthScore }?.reason ?: return null
        return matching.last().copy(
            strengthScore = confirmedScore,
            reason = bestReason +
                " • توافق متكرر: $direction في ${matching.size}/$windowSize إطارات؛ " +
                "متوسط القوة ${meanScore}/100" +
                if (opposing > 0) " مع ${opposing} قراءة معاكسة." else "."
        )
    }

    @Synchronized
    fun reset() {
        history.clear()
    }
}

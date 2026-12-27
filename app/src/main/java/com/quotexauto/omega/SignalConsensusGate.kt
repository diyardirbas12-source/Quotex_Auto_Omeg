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

    /**
     * Best consensus available at the hard publication deadline.
     * Prefers the majority direction, then the higher mean score. A sparse
     * sample is explicitly penalized rather than presented as strong agreement.
     */
    @Synchronized
    fun bestAvailable(minimumMatches: Int = 1): IndicatorDecision? {
        require(minimumMatches in 1..windowSize)
        val valid = history.filterNotNull()
        if (valid.isEmpty()) return null
        val up = valid.filter { it.signal == "UP" }
        val down = valid.filter { it.signal == "DOWN" }
        val selected = when {
            up.size > down.size -> up
            down.size > up.size -> down
            up.isEmpty() -> return null
            up.map { it.strengthScore }.average() >= down.map { it.strengthScore }.average() + 5.0 -> up
            down.map { it.strengthScore }.average() >= up.map { it.strengthScore }.average() + 5.0 -> down
            else -> return null
        }
        if (selected.size < minimumMatches) return null
        val opposing = valid.size - selected.size
        val meanScore = selected.map { it.strengthScore }.average().toInt()
        val samplePenalty = (requiredMatches - selected.size).coerceAtLeast(0) * 4
        val confirmedScore = (meanScore - samplePenalty - opposing * 3 - 6).coerceIn(
            StrategyEngine.ENTRY_SCORE_FLOOR,
            96
        )
        val direction = selected.first().signal
        return selected.last().copy(
            strengthScore = confirmedScore,
            reason = selected.last().reason +
                " • تثبيت الموعد: أغلبية $direction في ${selected.size}/${windowSize} قراءات صالحة؛ " +
                "متوسطها $meanScore/100 مع تخفيض تحفظي لعدم اكتمال شرط ${requiredMatches}/${windowSize}."
        )
    }

    @Synchronized
    fun reset() {
        history.clear()
    }
}

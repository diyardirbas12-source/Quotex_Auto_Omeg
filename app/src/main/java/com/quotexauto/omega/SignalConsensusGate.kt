package com.quotexauto.omega

/**
 * Rolling signal confirmation.
 *
 * A confirmation requires the same direction AND the same selected strategy
 * name across the required number of observations. This prevents a changing
 * router choice from being presented as one stable recommendation.
 */
class SignalConsensusGate(
    private val windowSize: Int = 7,
    private val requiredMatches: Int = 5,
    private val minimumScore: Int = 82
) {
    private val history = mutableListOf<IndicatorDecision?>()

    init {
        require(windowSize > 0)
        require(requiredMatches in 1..windowSize)
        require(minimumScore in 0..100)
    }

    private fun strategyKey(decision: IndicatorDecision): String =
        decision.strategyName.trim().ifBlank { "UNSPECIFIED" }

    private fun voteKey(decision: IndicatorDecision): Pair<String, String> =
        decision.signal to strategyKey(decision)

    @Synchronized
    fun observe(candidate: IndicatorDecision): IndicatorDecision? {
        val accepted = candidate.takeIf {
            it.signal in setOf("UP", "DOWN") && it.strengthScore >= minimumScore
        }
        history.add(accepted)
        while (history.size > windowSize) history.removeAt(0)

        val groups = history.filterNotNull().groupBy(::voteKey)
        val winner = groups.entries
            .filter { it.value.size >= requiredMatches }
            .maxWithOrNull(
                compareBy<Map.Entry<Pair<String, String>, List<IndicatorDecision>>> { it.value.size }
                    .thenBy { group -> group.value.map { it.strengthScore }.average() }
            ) ?: return null

        val direction = winner.key.first
        val strategy = winner.key.second
        val matching = winner.value
        val opposing = history.count { it != null && it.signal != direction }
        val strategySwitches = history.count {
            it != null && it.signal == direction && strategyKey(it) != strategy
        }
        val meanScore = matching.map { it.strengthScore }.average().toInt()
        val confirmedScore = (meanScore - opposing * 3 - strategySwitches * 2).coerceIn(0, 100)
        val best = matching.maxByOrNull { it.strengthScore } ?: return null

        return best.copy(
            strengthScore = confirmedScore,
            reason = best.reason +
                " • ثبات الاتجاه والاستراتيجية: $direction / $strategy في " +
                "${matching.size}/$windowSize قراءات؛ متوسط التوافق ${meanScore}/100" +
                if (opposing > 0 || strategySwitches > 0) {
                    "؛ قراءات متعارضة/متبدلة: ${opposing + strategySwitches}."
                } else "."
        )
    }

    /**
     * Conservative deadline check. The fallback still requires the requested
     * number of observations for the same direction and same strategy.
     */
    @Synchronized
    fun bestAvailable(minimumMatches: Int = requiredMatches): IndicatorDecision? {
        require(minimumMatches in 1..windowSize)
        val valid = history.filterNotNull()
        if (valid.isEmpty()) return null

        val groups = valid.groupBy(::voteKey).entries
            .sortedWith(
                compareByDescending<Map.Entry<Pair<String, String>, List<IndicatorDecision>>> { it.value.size }
                    .thenByDescending { group -> group.value.map { it.strengthScore }.average() }
            )
        val winner = groups.firstOrNull() ?: return null
        if (winner.value.size < minimumMatches) return null

        val runnerUp = groups.getOrNull(1)
        if (runnerUp != null && runnerUp.value.size == winner.value.size) {
            val scoreGap = kotlin.math.abs(
                winner.value.map { it.strengthScore }.average() -
                    runnerUp.value.map { it.strengthScore }.average()
            )
            if (scoreGap < 5.0) return null
        }

        val direction = winner.key.first
        val strategy = winner.key.second
        val selected = winner.value
        val otherDirections = valid.count { it.signal != direction }
        val otherStrategies = valid.count {
            it.signal == direction && strategyKey(it) != strategy
        }
        val meanScore = selected.map { it.strengthScore }.average().toInt()
        val samplePenalty = (requiredMatches - selected.size).coerceAtLeast(0) * 4
        val confirmedScore = (
            meanScore - samplePenalty - otherDirections * 3 - otherStrategies * 2 - 6
        ).coerceIn(0, 100)

        return selected.maxByOrNull { it.strengthScore }?.copy(
            strengthScore = confirmedScore,
            reason = selected.last().reason +
                " • تثبيت الموعد: نفس الاستراتيجية $strategy أعطت $direction في " +
                "${selected.size}/$windowSize قراءات؛ متوسطها $meanScore/100."
        )
    }

    @Synchronized
    fun reset() {
        history.clear()
    }
}

package com.quotexauto.omega

/**
 * Repeated-read confirmation for one standalone engine.
 * A valid confirmation requires both direction AND strategy identity to remain
 * stable. Results from different engines are never pooled as votes.
 */
class SignalConsensusGate(
    private val windowSize: Int = 3,
    private val requiredMatches: Int = 2,
    private val minimumScore: Int = 0
) {
    private val history = mutableListOf<IndicatorDecision?>()

    init {
        require(windowSize > 0)
        require(requiredMatches in 1..windowSize)
        require(minimumScore in 0..100)
    }

    private data class EngineDirection(val strategy: String, val direction: String)

    private fun key(decision: IndicatorDecision) =
        EngineDirection(decision.strategyName, decision.signal)

    @Synchronized
    fun observe(candidate: IndicatorDecision): IndicatorDecision? {
        val accepted = candidate.takeIf {
            it.signal in setOf("UP", "DOWN") &&
                it.strategyName.isNotBlank() &&
                it.strategyName != "لا توجد استراتيجية نشطة" &&
                it.strengthScore >= minimumScore
        }
        history.add(accepted)
        while (history.size > windowSize) history.removeAt(0)

        val groups = history.filterNotNull().groupBy { key(it) }
        val winner = groups.entries
            .sortedWith(
                compareByDescending<Map.Entry<EngineDirection, List<IndicatorDecision>>> { it.value.size }
                    .thenByDescending { group -> group.value.map { it.strengthScore }.average() }
            )
            .firstOrNull { it.value.size >= requiredMatches } ?: return null

        val matching = winner.value
        val engine = winner.key
        val sameEngineOpposition = history.filterNotNull().count {
            it.strategyName == engine.strategy && it.signal != engine.direction
        }
        val meanScore = matching.map { it.strengthScore }.average().toInt()
        val confirmedScore = (meanScore - sameEngineOpposition * 4).coerceIn(0, 100)
        val latest = matching.lastOrNull() ?: return null

        return latest.copy(
            strengthScore = confirmedScore,
            reason = latest.reason +
                " • ثبات المحرك والاتجاه: " + engine.strategy + " / " + engine.direction +
                " في " + matching.size + "/" + windowSize +
                " قراءات؛ متوسط القوة " + meanScore + "/100. لم تدخل نتائج محركات أخرى في التثبيت."
        )
    }

    /** Deadline fallback still requires the same strategy and direction. */
    @Synchronized
    fun bestAvailable(minimumMatches: Int = 1): IndicatorDecision? {
        require(minimumMatches in 1..windowSize)
        val valid = history.filterNotNull()
        if (valid.isEmpty()) return null

        val winner = valid.groupBy { key(it) }.entries
            .sortedWith(
                compareByDescending<Map.Entry<EngineDirection, List<IndicatorDecision>>> { it.value.size }
                    .thenByDescending { group -> group.value.map { it.strengthScore }.average() }
            )
            .firstOrNull() ?: return null
        if (winner.value.size < minimumMatches) return null

        val engine = winner.key
        val selected = winner.value
        val sameEngineOpposition = valid.count {
            it.strategyName == engine.strategy && it.signal != engine.direction
        }
        val meanScore = selected.map { it.strengthScore }.average().toInt()
        val samplePenalty = (minimumMatches - selected.size).coerceAtLeast(0) * 3
        val confirmedScore = (
            meanScore - samplePenalty - sameEngineOpposition * 4 - 4
        ).coerceIn(0, 100)

        return selected.lastOrNull()?.copy(
            strengthScore = confirmedScore,
            reason = selected.last().reason +
                " • أغلبية " + engine.direction + " للمحرك نفسه " + engine.strategy +
                " في " + selected.size + "/" + windowSize +
                " قراءات؛ متوسط القوة " + meanScore +
                "/100. لا تُجمع إشارات استراتيجيات مختلفة."
        )
    }

    @Synchronized
    fun reset() {
        history.clear()
    }
}

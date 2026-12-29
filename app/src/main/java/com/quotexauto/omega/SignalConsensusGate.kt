package com.quotexauto.omega

/**
 * Rolling signal confirmation.
 *
 * The direction must remain stable. The selected strategy name may change
 * because the router adapts to the market regime; identity changes alone are
 * not disagreement and must not suppress a valid directional consensus.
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

    @Synchronized
    fun observe(candidate: IndicatorDecision): IndicatorDecision? {
        val accepted = candidate.takeIf {
            it.signal in setOf("UP", "DOWN") && it.strengthScore >= minimumScore
        }
        history.add(accepted)
        while (history.size > windowSize) history.removeAt(0)

        val groups = history.filterNotNull().groupBy { it.signal }
        val ranked = groups.entries.sortedWith(
            compareByDescending<Map.Entry<String, List<IndicatorDecision>>> { it.value.size }
                .thenByDescending { group -> group.value.map { it.strengthScore }.average() }
        )
        val winner = ranked.firstOrNull { it.value.size >= requiredMatches } ?: return null
        val runnerUp = ranked.getOrNull(1)
        if (runnerUp != null && runnerUp.value.size == winner.value.size) {
            val scoreGap = kotlin.math.abs(
                winner.value.map { it.strengthScore }.average() -
                    runnerUp.value.map { it.strengthScore }.average()
            )
            if (scoreGap < 5.0) return null
        }

        val direction = winner.key
        val matching = winner.value
        val opposing = history.count { it != null && it.signal != direction }
        val meanScore = matching.map { it.strengthScore }.average().toInt()
        val confirmedScore = (meanScore - opposing * 4).coerceIn(0, 100)
        val latest = matching.lastOrNull() ?: return null

        return latest.copy(
            strengthScore = confirmedScore,
            reason = latest.reason +
                " • ثبات الاتجاه: $direction في ${matching.size}/$windowSize قراءات؛ " +
                "متوسط القوة ${meanScore}/100. اختيار الاستراتيجية يتكيف مع حالة السوق."
        )
    }

    /**
     * Deadline fallback: use the direction with the clearest majority. A changing
     * strategy label is allowed, but a tied directional window remains ambiguous.
     */
    @Synchronized
    fun bestAvailable(minimumMatches: Int = 1): IndicatorDecision? {
        require(minimumMatches in 1..windowSize)
        val valid = history.filterNotNull()
        if (valid.isEmpty()) return null

        val groups = valid.groupBy { it.signal }.entries.sortedWith(
            compareByDescending<Map.Entry<String, List<IndicatorDecision>>> { it.value.size }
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

        val direction = winner.key
        val selected = winner.value
        val otherDirections = valid.count { it.signal != direction }
        val meanScore = selected.map { it.strengthScore }.average().toInt()
        val samplePenalty = (minimumMatches - selected.size).coerceAtLeast(0) * 3
        val confirmedScore = (
            meanScore - samplePenalty - otherDirections * 4 - 4
        ).coerceIn(0, 100)

        return selected.lastOrNull()?.copy(
            strengthScore = confirmedScore,
            reason = selected.last().reason +
                " • تثبيت الاتجاه: أغلبية $direction في " +
                "${selected.size}/$windowSize قراءات؛ الاستراتيجية تتكيف تلقائياً مع السوق."
        )
    }

    @Synchronized
    fun reset() {
        history.clear()
    }
}

package com.quotexauto.omega

/**
 * Stabilizes the regime and standalone engine for one M1 interval.
 *
 * The classifier may be called on every screen frame. A small visual-detection
 * fluctuation must not switch the selected strategy several times within the
 * same minute, so a selection is locked after consecutive identical readings
 * and is not reconsidered until the next M1 interval.
 */
internal class MinuteStrategySelectionLatch(
    private val requiredStableReads: Int = 3
) {
    data class Selection(
        val intervalId: Long,
        val state: MarketStrategyState,
        val stableReads: Int,
        val locked: Boolean
    )

    private data class SelectionKey(
        val regime: IndependentMarketRegime,
        val strategyName: String?
    )

    private var activeIntervalId = Long.MIN_VALUE
    private var candidateKey: SelectionKey? = null
    private var candidateState: MarketStrategyState? = null
    private var stableReads = 0
    private var lockedSelection: Selection? = null

    init {
        require(requiredStableReads >= 1)
    }

    @Synchronized
    fun observe(intervalId: Long, closedCandles: List<VisualCandle>): Selection? {
        if (intervalId <= 0L) return null
        if (intervalId != activeIntervalId) {
            activeIntervalId = intervalId
            candidateKey = null
            candidateState = null
            stableReads = 0
            lockedSelection = null
        }
        lockedSelection?.let { return it }

        val state = IndependentMarketRegimeClassifier.classify(closedCandles)
        if (state.regime == IndependentMarketRegime.INSUFFICIENT_DATA) {
            return candidateState?.let {
                Selection(intervalId, it, stableReads, locked = false)
            }
        }

        val key = SelectionKey(state.regime, state.strategyName)
        if (key == candidateKey) {
            stableReads++
        } else {
            candidateKey = key
            candidateState = state
            stableReads = 1
        }

        val selected = candidateState ?: state
        if (stableReads >= requiredStableReads) {
            return Selection(intervalId, selected, stableReads, locked = true).also {
                lockedSelection = it
            }
        }
        return Selection(intervalId, selected, stableReads, locked = false)
    }

    @Synchronized
    fun current(): Selection? = lockedSelection
        ?: candidateState?.let {
            Selection(activeIntervalId, it, stableReads, locked = false)
        }

    @Synchronized
    fun reset() {
        activeIntervalId = Long.MIN_VALUE
        candidateKey = null
        candidateState = null
        stableReads = 0
        lockedSelection = null
    }
}

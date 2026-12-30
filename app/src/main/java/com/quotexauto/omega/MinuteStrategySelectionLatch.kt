package com.quotexauto.omega

/**
 * Locks one standalone strategy for an M1 interval and applies regime hysteresis
 * across interval boundaries. Small changes in the last candle cannot rotate
 * engines every minute: a new regime/engine must be observed in two consecutive
 * completed M1 intervals before replacing the committed engine.
 */
internal class MinuteStrategySelectionLatch(
    private val requiredStableReads: Int = 3,
    private val requiredRegimeChangeIntervals: Int = 2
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

    // Cross-minute committed selection and pending change confirmation.
    private var committedKey: SelectionKey? = null
    private var committedState: MarketStrategyState? = null
    private var pendingKey: SelectionKey? = null
    private var pendingIntervalCount = 0
    private var lastPendingIntervalId = Long.MIN_VALUE

    init {
        require(requiredStableReads >= 1)
        require(requiredRegimeChangeIntervals >= 1)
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
            return committedState?.let {
                Selection(intervalId, it, requiredStableReads, locked = true).also { locked ->
                    lockedSelection = locked
                }
            } ?: candidateState?.let {
                Selection(intervalId, it, stableReads, locked = false)
            }
        }

        val key = SelectionKey(state.regime, state.strategyName)
        val currentCommittedKey = committedKey
        val currentCommittedState = committedState

        if (currentCommittedKey != null && currentCommittedState != null) {
            if (key == currentCommittedKey) {
                // Same engine still fits; retain it and refresh only its regime metrics.
                pendingKey = null
                pendingIntervalCount = 0
                lastPendingIntervalId = Long.MIN_VALUE
                committedState = state
                return Selection(
                    intervalId, state, requiredStableReads, locked = true
                ).also { lockedSelection = it }
            }

            // A change must persist across consecutive M1 intervals. Repeated
            // screen frames in one interval cannot increment this counter.
            if (key == pendingKey && lastPendingIntervalId == intervalId - 1L) {
                pendingIntervalCount++
            } else {
                pendingKey = key
                pendingIntervalCount = 1
            }
            lastPendingIntervalId = intervalId

            if (pendingIntervalCount < requiredRegimeChangeIntervals) {
                return Selection(
                    intervalId,
                    currentCommittedState,
                    requiredStableReads,
                    locked = true
                ).also { lockedSelection = it }
            }

            // New regime was independently observed in consecutive completed
            // intervals; now commit it for this interval and future intervals.
            committedKey = key
            committedState = state
            pendingKey = null
            pendingIntervalCount = 0
            lastPendingIntervalId = Long.MIN_VALUE
            return Selection(
                intervalId, state, requiredStableReads, locked = true
            ).also { lockedSelection = it }
        }

        // Initial selection: require several stable reads within the first interval.
        if (key == candidateKey) {
            stableReads++
        } else {
            candidateKey = key
            candidateState = state
            stableReads = 1
        }

        val selected = candidateState ?: state
        if (stableReads >= requiredStableReads) {
            committedKey = key
            committedState = selected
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
        committedKey = null
        committedState = null
        pendingKey = null
        pendingIntervalCount = 0
        lastPendingIntervalId = Long.MIN_VALUE
    }
}

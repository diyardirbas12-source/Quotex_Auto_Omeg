package com.quotexauto.omega

/**
 * Locks one standalone strategy for an M1 interval and applies regime hysteresis
 * across interval boundaries.
 *
 * Regime changes still require confirmation across consecutive M1 intervals.
 * A strategy change inside an already stable regime is a smaller decision:
 * it is stabilized by repeated reads inside the current interval, rather than
 * incorrectly waiting for the same strategy identity across two full minutes.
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
    // Once a frame is invalid, the prior committed key may not immediately
    // relock on the first recovered frame. Require fresh stable reads first.
    private var requiresFreshStabilityAfterInvalidData = false

    // Cross-minute committed selection and pending regime-change confirmation.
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
    fun observe(intervalId: Long, closedCandles: List<VisualCandle>): Selection? =
        observeClassified(intervalId, IndependentMarketRegimeClassifier.classify(closedCandles))

    /**
     * Accepts an already classified state so selection hysteresis can be tested
     * independently from the mathematical market-regime classifier.
     */
    @Synchronized
    internal fun observeClassified(
        intervalId: Long,
        state: MarketStrategyState
    ): Selection? {
        if (intervalId <= 0L) return null

        if (intervalId != activeIntervalId) {
            activeIntervalId = intervalId
            candidateKey = null
            candidateState = null
            stableReads = 0
            lockedSelection = null
        }
        // An invalid or incomplete read must never inherit the previous
        // interval's committed regime/engine. In particular, do this before
        // returning lockedSelection so a later bad frame cannot keep a stale
        // selection alive for the remainder of the same minute.
        if (state.regime == IndependentMarketRegime.INSUFFICIENT_DATA) {
            candidateKey = null
            candidateState = null
            stableReads = 0
            lockedSelection = null
            requiresFreshStabilityAfterInvalidData = true
            pendingKey = null
            pendingIntervalCount = 0
            lastPendingIntervalId = Long.MIN_VALUE
            return Selection(intervalId, state, stableReads = 0, locked = false)
        }

        lockedSelection?.let { return it }

        val key = SelectionKey(state.regime, state.strategyName)

        // Recovery from invalid data starts a new stability sequence, even if
        // the recovered regime and engine match the last committed selection.
        if (requiresFreshStabilityAfterInvalidData) {
            if (key == candidateKey) {
                stableReads++
                candidateState = state
            } else {
                candidateKey = key
                candidateState = state
                stableReads = 1
            }
            val proposed = candidateState ?: state
            if (stableReads >= requiredStableReads) {
                committedKey = key
                committedState = proposed
                requiresFreshStabilityAfterInvalidData = false
                candidateKey = null
                candidateState = null
                stableReads = 0
                return Selection(
                    intervalId, proposed, requiredStableReads, locked = true
                ).also { lockedSelection = it }
            }
            return Selection(intervalId, proposed, stableReads, locked = false)
        }
        val currentCommittedKey = committedKey
        val currentCommittedState = committedState

        if (currentCommittedKey != null && currentCommittedState != null) {
            if (key.regime == currentCommittedKey.regime) {
                // The market regime is unchanged. If its preferred engine changed,
                // stabilize that new engine within this M1 interval instead of
                // treating it as a new market regime requiring two whole intervals.
                pendingKey = null
                pendingIntervalCount = 0
                lastPendingIntervalId = Long.MIN_VALUE

                if (key.strategyName == currentCommittedKey.strategyName) {
                    candidateKey = null
                    candidateState = null
                    stableReads = 0
                    committedState = state
                    return Selection(
                        intervalId, state, requiredStableReads, locked = true
                    ).also { lockedSelection = it }
                }

                if (key == candidateKey) {
                    stableReads++
                    candidateState = state
                } else {
                    candidateKey = key
                    candidateState = state
                    stableReads = 1
                }

                val proposed = candidateState ?: state
                if (stableReads >= requiredStableReads) {
                    committedKey = key
                    committedState = proposed
                    candidateKey = null
                    candidateState = null
                    stableReads = 0
                    return Selection(
                        intervalId, proposed, requiredStableReads, locked = true
                    ).also { lockedSelection = it }
                }

                // Keep the new engine visible as a preview, but do not evaluate it
                // for entry until the same regime/engine is stable for N reads.
                return Selection(intervalId, proposed, stableReads, locked = false)
            }

            // Only a genuine regime change must persist across consecutive M1
            // intervals. The strategy name may legitimately differ between those
            // intervals, so it must not reset the regime confirmation counter.
            if (key.regime == pendingKey?.regime &&
                lastPendingIntervalId == intervalId - 1L
            ) {
                pendingIntervalCount++
            } else {
                pendingIntervalCount = 1
            }
            pendingKey = key
            lastPendingIntervalId = intervalId

            if (pendingIntervalCount < requiredRegimeChangeIntervals) {
                return Selection(
                    intervalId,
                    currentCommittedState,
                    requiredStableReads,
                    locked = true
                ).also { lockedSelection = it }
            }

            // The new regime was independently observed in consecutive completed
            // intervals. Commit its current single-engine choice for this interval.
            committedKey = key
            committedState = state
            pendingKey = null
            pendingIntervalCount = 0
            lastPendingIntervalId = Long.MIN_VALUE
            candidateKey = null
            candidateState = null
            stableReads = 0
            return Selection(
                intervalId, state, requiredStableReads, locked = true
            ).also { lockedSelection = it }
        }

        // Initial selection: require several stable reads within the first interval.
        if (key == candidateKey) {
            stableReads++
            candidateState = state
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
        requiresFreshStabilityAfterInvalidData = false
    }
}

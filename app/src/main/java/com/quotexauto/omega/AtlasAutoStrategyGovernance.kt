package com.quotexauto.omega

import java.util.Locale

/** AUTO route for the complete 100-engine catalogue, keeping each rule independent. */
internal object AtlasAutoStrategyPool {
    fun allIds(): List<String> = IndependentStrategyCatalogue.all().map { it.id }

    fun candidateIdsFor(regime: AutoAdaptiveTenRegime): List<String> =
        candidateIdsFor(regime, 0.0, 0.0, 1.0)

    fun candidateIdsFor(state: AutoAdaptiveTenMarketState): List<String> =
        candidateIdsFor(
            state.regime, state.efficiencyRatio, state.displacementAtr, state.compressionRatio
        )

    private fun candidateIdsFor(
        regime: AutoAdaptiveTenRegime,
        efficiencyRatio: Double,
        displacementAtr: Double,
        compressionRatio: Double
    ): List<String> {
        val family = when (regime) {
            AutoAdaptiveTenRegime.UPTREND,
            AutoAdaptiveTenRegime.DOWNTREND -> IndependentStrategyFamily.TREND
            AutoAdaptiveTenRegime.RANGE -> IndependentStrategyFamily.RANGE
            AutoAdaptiveTenRegime.STRONG_MOMENTUM -> IndependentStrategyFamily.MOMENTUM
            AutoAdaptiveTenRegime.COMPRESSION,
            AutoAdaptiveTenRegime.TRUE_BREAKOUT -> IndependentStrategyFamily.BREAKOUT
            AutoAdaptiveTenRegime.FALSE_BREAKOUT -> IndependentStrategyFamily.REVERSAL
            AutoAdaptiveTenRegime.TRANSITIONAL ->
                if (efficiencyRatio >= 0.40 && displacementAtr >= 0.62) {
                    IndependentStrategyFamily.TREND
                } else {
                    IndependentStrategyFamily.RANGE
                }
            AutoAdaptiveTenRegime.LOW_VOLATILITY ->
                if (compressionRatio <= 0.90) IndependentStrategyFamily.BREAKOUT
                else IndependentStrategyFamily.RANGE
            AutoAdaptiveTenRegime.ABNORMAL_VOLATILITY,
            AutoAdaptiveTenRegime.INSUFFICIENT_DATA -> null
        }
        return family?.let { selected ->
            IndependentStrategyCatalogue.all()
                .asSequence()
                .filter { it.family == selected }
                .map { it.id }
                .toList()
        }.orEmpty()
    }

    fun displayName(id: String): String =
        IndependentStrategyCatalogue.byId(id)?.name ?: id
}

/** Current AUTO owner remains fixed until a different market regime is confirmed. */
internal data class StrategyOwnerState(
    val strategyId: String?,
    val committedRegime: String,
    val pendingRegime: String?,
    val pendingIntervals: Int,
    val mayChooseNewOwner: Boolean,
    val lastObservedInterval: Long = Long.MIN_VALUE
)

internal class StrategyOwnerLatch(
    private val requiredStableRegimeIntervals: Int = 2
) {
    private var activePair = ""
    private var committedRegime = ""
    private var ownerId: String? = null
    private var lastObservedInterval = Long.MIN_VALUE
    private var pendingRegime: String? = null
    private var pendingIntervals = 0

    init {
        require(requiredStableRegimeIntervals >= 1)
    }

    @Synchronized
    fun observe(
        pair: String,
        intervalId: Long,
        regime: String,
        enabledIds: Set<String>
    ): StrategyOwnerState {
        val pairKey = pair.trim().uppercase(Locale.ROOT)
        val regimeKey = regime.trim().uppercase(Locale.ROOT)
        if (pairKey.isBlank() || intervalId <= 0L || regimeKey.isBlank()) {
            return snapshot(ownerId == null)
        }
        if (pairKey != activePair) {
            clearState()
            activePair = pairKey
        }

        // An explicit manual disable releases this owner; ordinary WAIT does not.
        if (ownerId != null && ownerId !in enabledIds) {
            ownerId = null
            committedRegime = regimeKey
            clearPending()
        }

        if (lastObservedInterval == Long.MIN_VALUE) {
            lastObservedInterval = intervalId
            if (committedRegime.isBlank()) committedRegime = regimeKey
        } else if (intervalId > lastObservedInterval) {
            if (ownerId == null) {
                committedRegime = regimeKey
                clearPending()
            } else if (regimeKey == committedRegime) {
                clearPending()
            } else {
                val consecutive = intervalId == lastObservedInterval + 1L
                if (pendingRegime == regimeKey && consecutive) {
                    pendingIntervals++
                } else {
                    pendingRegime = regimeKey
                    pendingIntervals = 1
                }
                if (pendingIntervals >= requiredStableRegimeIntervals) {
                    committedRegime = regimeKey
                    ownerId = null
                    clearPending()
                }
            }
            lastObservedInterval = intervalId
        }
        return snapshot(ownerId == null)
    }

    @Synchronized
    fun commit(pair: String, intervalId: Long, regime: String, strategyId: String): Boolean {
        val pairKey = pair.trim().uppercase(Locale.ROOT)
        val regimeKey = regime.trim().uppercase(Locale.ROOT)
        if (pairKey.isBlank() || intervalId <= 0L ||
            regimeKey.isBlank() || strategyId.isBlank()
        ) return false

        if (pairKey != activePair) {
            clearState()
            activePair = pairKey
            committedRegime = regimeKey
        }
        val existing = ownerId
        if (existing != null) return existing == strategyId
        if (committedRegime.isNotBlank() && committedRegime != regimeKey) return false

        ownerId = strategyId
        committedRegime = regimeKey
        lastObservedInterval = maxOf(lastObservedInterval, intervalId)
        clearPending()
        return true
    }

    @Synchronized
    fun restore(pair: String, state: StrategyOwnerState) {
        val pairKey = pair.trim().uppercase(Locale.ROOT)
        if (pairKey.isBlank() || pairKey == "غير محدد") return
        clearState()
        activePair = pairKey
        committedRegime = state.committedRegime.trim().uppercase(Locale.ROOT)
        ownerId = state.strategyId
        pendingRegime = state.pendingRegime
        pendingIntervals = state.pendingIntervals.coerceAtLeast(0)
        lastObservedInterval = state.lastObservedInterval
    }

    @Synchronized
    fun currentState(): StrategyOwnerState = snapshot(ownerId == null)

    @Synchronized
    fun currentOwner(pair: String): String? =
        if (pair.trim().uppercase(Locale.ROOT) == activePair) ownerId else null

    @Synchronized
    fun reset() = clearState()

    private fun snapshot(mayChoose: Boolean) = StrategyOwnerState(
        strategyId = ownerId,
        committedRegime = committedRegime,
        pendingRegime = pendingRegime,
        pendingIntervals = pendingIntervals,
        mayChooseNewOwner = mayChoose,
        lastObservedInterval = lastObservedInterval
    )

    private fun clearPending() {
        pendingRegime = null
        pendingIntervals = 0
    }

    private fun clearState() {
        activePair = ""
        committedRegime = ""
        ownerId = null
        lastObservedInterval = Long.MIN_VALUE
        clearPending()
    }
}

internal data class StrategyDiversityResult(
    val retainedIds: List<String>,
    val suppressedBy: Map<String, String>
)

/**
 * Detects behavioral duplicates by comparing their independently generated
 * direction/no-signal fingerprints on the same historical candle windows.
 */
internal object StrategyDiversityGuard {
    const val MIN_SHARED_SIGNALS = 8
    const val MIN_DIRECTION_AGREEMENT = 0.88
    const val MIN_SIGNAL_JACCARD = 0.72

    fun distinctOrderedIds(
        rankedIds: List<String>,
        fingerprints: Map<String, List<String?>>
    ): StrategyDiversityResult {
        val retained = mutableListOf<String>()
        val suppressed = linkedMapOf<String, String>()
        for (candidate in rankedIds.distinct()) {
            val signature = fingerprints[candidate]
            val duplicateOf = if (signature == null) null else retained.firstOrNull { accepted ->
                val acceptedSignature = fingerprints[accepted] ?: return@firstOrNull false
                areBehaviorallySimilar(signature, acceptedSignature)
            }
            if (duplicateOf == null) retained += candidate
            else suppressed[candidate] = duplicateOf
        }
        return StrategyDiversityResult(retained, suppressed)
    }

    fun countSimilarPairs(
        universeIds: List<String>,
        fingerprints: Map<String, List<String?>>
    ): Int {
        var matches = 0
        for (i in universeIds.indices) {
            val leftId = universeIds[i]
            val left = fingerprints[leftId] ?: continue
            for (j in i + 1 until universeIds.size) {
                val rightId = universeIds[j]
                val right = fingerprints[rightId] ?: continue
                // The audit compares all catalogue pairs, including different families.
                // Live suppression still operates only within the active regime candidate set.
                if (areBehaviorallySimilar(left, right)) matches++
            }
        }
        return matches
    }

    internal fun areBehaviorallySimilar(
        left: List<String?>,
        right: List<String?>
    ): Boolean {
        if (left.isEmpty() || right.isEmpty()) return false
        val count = minOf(left.size, right.size)
        var bothActive = 0
        var sameDirection = 0
        var eitherActive = 0
        for (index in 0 until count) {
            val a = left[left.size - count + index]
            val b = right[right.size - count + index]
            if (a != null || b != null) eitherActive++
            if (a != null && b != null) {
                bothActive++
                if (a == b) sameDirection++
            }
        }
        if (bothActive < MIN_SHARED_SIGNALS || eitherActive == 0) return false
        val agreement = sameDirection.toDouble() / bothActive
        val jaccard = sameDirection.toDouble() / eitherActive
        return agreement >= MIN_DIRECTION_AGREEMENT &&
            jaccard >= MIN_SIGNAL_JACCARD
    }
}

package com.quotexauto.omega

/** Candidate window opens 12s before M1 boundary; finalization is 6.0–4.5s before it. */
class CandleCloseSignalGate(
    private val intervalMillis: Long = 60_000L,
    private val leadMillis: Long = 12_000L,
    private val finalizationMillis: Long = 6_000L,
    private val finalizationGraceMillis: Long = 1_500L
) {
    init {
        require(intervalMillis > 0L)
        require(leadMillis in 1 until intervalMillis)
        require(finalizationMillis in 1..leadMillis)
        require(finalizationGraceMillis in 1 until finalizationMillis)
    }
    fun intervalId(nowMillis: Long): Long = Math.floorDiv(nowMillis, intervalMillis)
    fun remainingMillis(nowMillis: Long): Long = intervalMillis - Math.floorMod(nowMillis, intervalMillis)
    fun isInPublishWindow(nowMillis: Long): Boolean =
        remainingMillis(nowMillis) in (finalizationMillis-finalizationGraceMillis)..leadMillis
    fun isFinalizationTime(nowMillis: Long): Boolean =
        remainingMillis(nowMillis) in (finalizationMillis-finalizationGraceMillis)..finalizationMillis
    fun isDeadlineMissed(nowMillis: Long): Boolean =
        remainingMillis(nowMillis) in 1 until (finalizationMillis-finalizationGraceMillis)
    fun reset() { /* Stateless helper retained for service lifecycle calls. */ }
}

/** Confirms same-direction candidates on two distinct, fresh frames for one target minute. */
class PreCloseSignalStabilityGate(
    private val requiredObservations: Int = 2,
    private val minimumObservationSpacingMillis: Long = 150L,
    private val maximumObservationGapMillis: Long = 1_200L
) {
    private var scopeKey: String? = null
    private var targetIntervalId = Long.MIN_VALUE
    private var direction: String? = null
    private var lastFrameSequence = Long.MIN_VALUE
    private var lastObservedAtMillis = Long.MIN_VALUE
    private var observations = 0

    init {
        require(requiredObservations >= 2)
        require(minimumObservationSpacingMillis >= 0L)
        require(maximumObservationGapMillis > minimumObservationSpacingMillis)
    }

    @Synchronized
    fun observe(
        scopeKey: String,
        directionNow: String,
        targetInterval: Long,
        frameSequence: Long,
        observedAtMillis: Long
    ): Boolean {
        if (scopeKey.isBlank() || (directionNow != "UP" && directionNow != "DOWN") ||
            targetInterval <= 0L || frameSequence < 0L || observedAtMillis < 0L
        ) {
            reset()
            return false
        }
        val resetSequence = this.scopeKey != scopeKey || targetIntervalId != targetInterval ||
            direction != directionNow || lastObservedAtMillis == Long.MIN_VALUE ||
            observedAtMillis < lastObservedAtMillis ||
            observedAtMillis-lastObservedAtMillis > maximumObservationGapMillis
        if (resetSequence) {
            this.scopeKey=scopeKey
            targetIntervalId=targetInterval
            direction=directionNow
            lastFrameSequence=frameSequence
            lastObservedAtMillis=observedAtMillis
            observations=1
            return false
        }
        if (frameSequence <= lastFrameSequence) return false
        if (observedAtMillis-lastObservedAtMillis < minimumObservationSpacingMillis) {
            lastFrameSequence=frameSequence
            return false
        }
        lastFrameSequence=frameSequence
        lastObservedAtMillis=observedAtMillis
        observations=(observations+1).coerceAtMost(requiredObservations)
        return observations >= requiredObservations
    }

    @Synchronized fun reject(targetInterval: Long) {
        if (targetIntervalId == targetInterval) reset()
    }
    @Synchronized fun reset() {
        scopeKey=null
        targetIntervalId=Long.MIN_VALUE
        direction=null
        lastFrameSequence=Long.MIN_VALUE
        lastObservedAtMillis=Long.MIN_VALUE
        observations=0
    }
}

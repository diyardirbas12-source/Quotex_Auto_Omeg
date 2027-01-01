package com.quotexauto.omega

internal enum class EntryConfirmationStatus {
    WAITING, CONFIRMED, CANCELLED
}

internal data class EntryConfirmationAssessment(
    val status: EntryConfirmationStatus,
    val observations: Int,
    val opposingObservations: Int,
    val elapsedMillis: Long,
    val reason: String
)

/**
 * Second-stage entry validation. A pre-close candidate is only a preparation
 * signal; it becomes an entry only after the new target candle has started and
 * its live body/close location agrees across two fresh, independent screen frames.
 *
 * OHLC values are chart-relative coordinates supplied by ChartVisionAnalyzer.
 * This gate validates observed direction; it cannot predict future price moves.
 */
internal class EntryConfirmationGate(
    private val intervalMillis: Long = 60_000L,
    private val minimumDelayMillis: Long = 1_500L,
    private val confirmationDeadlineMillis: Long = 6_000L,
    private val requiredObservations: Int = 2,
    private val minimumFrameSpacingMillis: Long = 150L,
    private val maximumFrameGapMillis: Long = 1_200L,
    private val minimumBodyRatio: Double = 0.12,
    private val minimumClosePosition: Double = 0.55,
    private val opposingClosePosition: Double = 0.45,
    private val opposingBodyRatio: Double = 0.14,
    private val requiredOpposingObservations: Int = 2
) {
    private var scopeKey: String? = null
    private var targetIntervalId = Long.MIN_VALUE
    private var expectedDirection: String? = null
    private var lastFrameSequence = Long.MIN_VALUE
    private var lastObservedAtMillis = Long.MIN_VALUE
    private var matchingObservations = 0
    private var opposingObservations = 0
    private var terminalStatus: EntryConfirmationStatus? = null

    init {
        require(intervalMillis > 0L)
        require(minimumDelayMillis in 0 until confirmationDeadlineMillis)
        require(confirmationDeadlineMillis < intervalMillis)
        require(requiredObservations >= 2)
        require(minimumFrameSpacingMillis >= 0L)
        require(maximumFrameGapMillis > minimumFrameSpacingMillis)
        require(minimumBodyRatio in 0.0..1.0)
        require(minimumClosePosition in 0.5..1.0)
        require(opposingClosePosition in 0.0..0.5)
        require(opposingBodyRatio in 0.0..1.0)
        require(requiredOpposingObservations >= 2)
    }

    @Synchronized
    fun observe(
        scopeKey: String,
        targetIntervalId: Long,
        direction: String,
        frameSequence: Long,
        observedAtMillis: Long,
        formingCandle: VisualCandle?
    ): EntryConfirmationAssessment {
        if (scopeKey.isBlank() || targetIntervalId <= 0L ||
            direction !in setOf("UP", "DOWN") ||
            frameSequence < 0L || observedAtMillis < 0L
        ) {
            reset()
            return assessment(
                EntryConfirmationStatus.CANCELLED, 0L,
                "بيانات التحقق من الدخول غير صالحة؛ أُلغيت الإشارة."
            )
        }

        val boundary = try {
            Math.multiplyExact(targetIntervalId, intervalMillis)
        } catch (_: ArithmeticException) {
            reset()
            return assessment(
                EntryConfirmationStatus.CANCELLED, 0L,
                "توقيت الدقيقة المستهدفة خارج النطاق؛ أُلغيت الإشارة."
            )
        }
        val elapsed = observedAtMillis - boundary
        if (elapsed < 0L) {
            return assessment(
                EntryConfirmationStatus.WAITING, elapsed,
                "الإشارة مبدئية؛ ننتظر بداية شمعة الدقيقة المستهدفة."
            )
        }

        bindScope(scopeKey, targetIntervalId, direction)
        terminalStatus?.let { terminal ->
            return assessment(
                terminal, elapsed,
                if (terminal == EntryConfirmationStatus.CONFIRMED)
                    "تم تثبيت تأكيد الدخول لهذه الدقيقة."
                else "انتهت صلاحية تأكيد الدخول؛ لا توجد صفقة."
            )
        }

        if (elapsed > confirmationDeadlineMillis) {
            terminalStatus = EntryConfirmationStatus.CANCELLED
            return assessment(
                EntryConfirmationStatus.CANCELLED, elapsed,
                "لم يتأكد اتجاه الشمعة خلال أول ${confirmationDeadlineMillis / 1_000L} ثوانٍ؛ أُلغيت الإشارة وأُعيدت الحالة إلى WAIT."
            )
        }

        if (frameSequence <= lastFrameSequence) {
            return assessment(
                EntryConfirmationStatus.WAITING, elapsed,
                "إطار الشاشة مكرر؛ لا يُحتسب تأكيد جديد."
            )
        }

        val timeWentBackwards = lastObservedAtMillis != Long.MIN_VALUE &&
            observedAtMillis < lastObservedAtMillis
        val observationGap = if (lastObservedAtMillis == Long.MIN_VALUE) 0L
            else observedAtMillis - lastObservedAtMillis
        if (timeWentBackwards || observationGap > maximumFrameGapMillis) {
            matchingObservations = 0
            opposingObservations = 0
        }

        if (lastObservedAtMillis != Long.MIN_VALUE &&
            !timeWentBackwards && observationGap < minimumFrameSpacingMillis
        ) {
            lastFrameSequence = frameSequence
            return assessment(
                EntryConfirmationStatus.WAITING, elapsed,
                "الإطارات متقاربة زمنياً أكثر من اللازم؛ ننتظر عينة مستقلة جديدة."
            )
        }

        lastFrameSequence = frameSequence
        lastObservedAtMillis = observedAtMillis

        if (elapsed < minimumDelayMillis) {
            matchingObservations = 0
            opposingObservations = 0
            return assessment(
                EntryConfirmationStatus.WAITING, elapsed,
                "بدأت شمعة الهدف؛ ننتظر ${minimumDelayMillis / 1_000.0} ثانية قبل تقييم اتجاهها."
            )
        }

        val candle = formingCandle
        if (candle == null || !valid(candle)) {
            matchingObservations = 0
            opposingObservations = 0
            return assessment(
                EntryConfirmationStatus.WAITING, elapsed,
                "شمعة الهدف أو بيانات OHLC غير مكتملة؛ لا يُسمح بالدخول بعد."
            )
        }

        val range = candle.high - candle.low
        val bodyRatio = kotlin.math.abs(candle.close - candle.open) / range
        val closePosition = ((candle.close - candle.low) / range).coerceIn(0.0, 1.0)
        val bullish = candle.bullish && candle.close > candle.open
        val bearish = !candle.bullish && candle.close < candle.open

        val aligned = when (direction) {
            "UP" -> bullish && bodyRatio >= minimumBodyRatio &&
                closePosition >= minimumClosePosition
            "DOWN" -> bearish && bodyRatio >= minimumBodyRatio &&
                closePosition <= 1.0 - minimumClosePosition
            else -> false
        }
        val stronglyOpposing = when (direction) {
            "UP" -> bearish && bodyRatio >= opposingBodyRatio &&
                closePosition <= opposingClosePosition
            "DOWN" -> bullish && bodyRatio >= opposingBodyRatio &&
                closePosition >= 1.0 - opposingClosePosition
            else -> false
        }

        when {
            aligned -> {
                matchingObservations = (matchingObservations + 1).coerceAtMost(requiredObservations)
                opposingObservations = 0
            }
            stronglyOpposing -> {
                opposingObservations = (opposingObservations + 1).coerceAtMost(requiredOpposingObservations)
                matchingObservations = 0
            }
            else -> {
                matchingObservations = 0
                opposingObservations = 0
            }
        }

        if (opposingObservations >= requiredOpposingObservations) {
            terminalStatus = EntryConfirmationStatus.CANCELLED
            return assessment(
                EntryConfirmationStatus.CANCELLED, elapsed,
                "ظهرت شمعة هدف قوية بعكس اتجاه المرشح في إطارين مستقلين؛ أُلغيت الإشارة لمنع دخول معاكس."
            )
        }

        if (matchingObservations >= requiredObservations) {
            terminalStatus = EntryConfirmationStatus.CONFIRMED
            val directionLabel = if (direction == "UP") "CALL" else "PUT"
            return assessment(
                EntryConfirmationStatus.CONFIRMED, elapsed,
                "تأكد اتجاه $directionLabel بعد بداية شمعة الهدف عبر $requiredObservations إطارات مستقلة."
            )
        }

        if (elapsed >= confirmationDeadlineMillis) {
            terminalStatus = EntryConfirmationStatus.CANCELLED
            return assessment(
                EntryConfirmationStatus.CANCELLED, elapsed,
                "لم تحصل الإشارة على تأكيد متتابع كافٍ قبل انتهاء المهلة؛ أُلغيت وأُعيدت الحالة إلى WAIT."
            )
        }

        return assessment(
            EntryConfirmationStatus.WAITING, elapsed,
            "تأكيد ما بعد الافتتاح $matchingObservations/$requiredObservations؛ لا تدخل حتى اكتمال التأكيد."
        )
    }

    private fun bindScope(scope: String, target: Long, direction: String) {
        if (this.scopeKey == scope && targetIntervalId == target && expectedDirection == direction) return
        scopeKey = scope
        targetIntervalId = target
        expectedDirection = direction
        lastFrameSequence = Long.MIN_VALUE
        lastObservedAtMillis = Long.MIN_VALUE
        matchingObservations = 0
        opposingObservations = 0
        terminalStatus = null
    }

    private fun valid(candle: VisualCandle): Boolean =
        candle.open.isFinite() && candle.high.isFinite() &&
            candle.low.isFinite() && candle.close.isFinite() &&
            candle.high - candle.low > 1e-8 &&
            candle.open >= candle.low - 0.02 &&
            candle.open <= candle.high + 0.02 &&
            candle.close >= candle.low - 0.02 &&
            candle.close <= candle.high + 0.02

    private fun assessment(
        status: EntryConfirmationStatus,
        elapsed: Long,
        reason: String
    ) = EntryConfirmationAssessment(
        status = status,
        observations = matchingObservations,
        opposingObservations = opposingObservations,
        elapsedMillis = elapsed,
        reason = reason
    )

    @Synchronized
    fun reset() {
        scopeKey = null
        targetIntervalId = Long.MIN_VALUE
        expectedDirection = null
        lastFrameSequence = Long.MIN_VALUE
        lastObservedAtMillis = Long.MIN_VALUE
        matchingObservations = 0
        opposingObservations = 0
        terminalStatus = null
    }
}

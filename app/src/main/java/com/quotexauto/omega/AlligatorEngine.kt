package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class AlligatorCandle(
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double
) {
    fun isValid(): Boolean =
        open.isFinite() && high.isFinite() && low.isFinite() && close.isFinite() &&
            high >= max(open, close) && low <= min(open, close) && high > low
}

enum class AlligatorMode(val label: String, val minimumScore: Int) {
    FREQUENT("متوازن نشط", 64),
    BALANCED("متوازن", 69),
    STRICT("انتقائي", 76)
}

enum class AlligatorDirection { CALL, PUT, WAIT }

enum class AlligatorPattern(val label: String) {
    AWAKENING("استيقاظ التمساح"),
    PULLBACK("ارتداد من الأسنان"),
    REENTRY("استعادة الاتجاه"),
    JAW_BREAKOUT("اختراق خط الفك"),
    LIPS_TEETH_CROSS("تقاطع الشفاه والأسنان"),
    CONTINUATION("استمرار الاتجاه")
}

data class AlligatorDecision(
    val direction: AlligatorDirection,
    val score: Int,
    val pattern: AlligatorPattern?,
    val mouthState: String,
    val reason: String,
    val jaw: Double? = null,
    val teeth: Double? = null,
    val lips: Double? = null,
    val atr: Double? = null
) {
    val hasSignal: Boolean get() = direction != AlligatorDirection.WAIT
}

/**
 * Williams Alligator only. No RSI, MACD, EMA, Bollinger, voting or secondary
 * strategy is involved. Decisions use causal SMMA values at the candle close.
 * The visual forward offsets (8/5/3) are display offsets only and are not
 * used as future data in this decision engine.
 */
object AlligatorEngine {
    const val JAW_PERIOD = 13
    const val TEETH_PERIOD = 8
    const val LIPS_PERIOD = 5
    const val JAW_SHIFT = 8
    const val TEETH_SHIFT = 5
    const val LIPS_SHIFT = 3
    const val MIN_CANDLES = 36
    private const val ATR_PERIOD = 14

    fun evaluate(
        source: List<AlligatorCandle>,
        mode: AlligatorMode = AlligatorMode.BALANCED
    ): AlligatorDecision {
        if (source.size < MIN_CANDLES) {
            return wait("يلزم ظهور 36 شمعة مغلقة على الأقل لحساب التمساح بثبات.")
        }
        if (source.any { !it.isValid() }) {
            return wait("بيانات OHLC غير متسقة؛ أوقفت الإشارة.")
        }

        val median = source.map { (it.high + it.low) / 2.0 }
        val jaw = smma(median, JAW_PERIOD)
        val teeth = smma(median, TEETH_PERIOD)
        val lips = smma(median, LIPS_PERIOD)
        val last = source.last()
        val previous = source[source.lastIndex - 1]
        val atr = averageTrueRange(source, ATR_PERIOD)
        if (!atr.isFinite() || atr <= 1e-9) {
            return wait("التذبذب غير كافٍ أو بيانات السعر ثابتة.", "فم مغلق")
        }

        val i = source.lastIndex
        val j = jaw[i]
        val t = teeth[i]
        val l = lips[i]
        val prevL = lips[i - 1]
        val spread = abs(l - j) / atr
        val previousSpread = abs(prevL - jaw[i - 1]) / atr
        val widthDelta = spread - previousSpread

        val bullishOrder = l > t && t > j
        val bearishOrder = l < t && t < j
        val bullishSlope = l > lips[i - 3] && t >= teeth[i - 3] && j >= jaw[i - 3]
        val bearishSlope = l < lips[i - 3] && t <= teeth[i - 3] && j <= jaw[i - 3]

        if (spread < 0.13) {
            return wait("التمساح نائم؛ الخطوط متقاربة ولا توجد بنية اتجاه كافية.", "نائم", j, t, l, atr)
        }
        if (!bullishOrder && !bearishOrder) {
            return wait("خطوط الفك والأسنان والشفاه متشابكة؛ لا تدخل أثناء التشابك.", "متشابك", j, t, l, atr)
        }

        val bullish = bullishOrder && bullishSlope
        val bearish = bearishOrder && bearishSlope
        if (!bullish && !bearish) {
            return wait("ترتيب الخطوط لم يتأكد بميل متوافق بعد.", "اتجاه غير ناضج", j, t, l, atr)
        }

        val favorableBody = if (bullish) last.close > last.open else last.close < last.open
        val closeBeyondLips = if (bullish) last.close > l else last.close < l
        val closeBeyondPrevious = if (bullish) last.close > previous.close else last.close < previous.close
        val bodyAtr = abs(last.close - last.open) / atr
        val distanceFromTeeth = abs(last.close - t) / atr
        val distanceFromLips = abs(last.close - l) / atr
        val notOverextended = distanceFromTeeth <= 1.75 && distanceFromLips <= 2.10

        val recentInsideMouth = source.subList(max(0, i - 4), i).any { candle ->
            candle.close >= min(j, l) - atr * 0.12 &&
                candle.close <= max(j, l) + atr * 0.12
        }
        val awakening = isAwakening(
            previousSpread, spread, widthDelta, closeBeyondLips,
            favorableBody, notOverextended
        )
        val pullback = isTeethPullback(
            bullish, last.low, last.high, last.close, t, atr,
            favorableBody, closeBeyondPrevious, notOverextended
        )
        val reentry = isMouthReentry(
            recentInsideMouth, closeBeyondLips, favorableBody,
            closeBeyondPrevious, notOverextended
        )
        val jawBreakout = isJawBreakout(
            previousClose = previous.close,
            currentClose = last.close,
            previousJaw = jaw[i - 1],
            jaw = j,
            atr = atr,
            bullish = bullish,
            favorableBody = favorableBody,
            closeBeyondPrevious = closeBeyondPrevious,
            withinTeethBuffer = if (bullish) last.low > t - atr * 0.20 else last.high < t + atr * 0.20,
            notOverextended = notOverextended
        )

        val lipsTeethCross = isLipsTeethCross(
            previousLips = lips[i - 1],
            previousTeeth = teeth[i - 1],
            lips = l,
            teeth = t,
            jaw = j,
            bullish = bullish,
            favorableBody = favorableBody,
            closeBeyondLips = closeBeyondLips,
            closeBeyondPrevious = closeBeyondPrevious,
            notOverextended = notOverextended
        )

        val continuation = isContinuation(
            closeBeyondLips, favorableBody, closeBeyondPrevious,
            bodyAtr, notOverextended
        )

        val pattern = when {
            awakening -> AlligatorPattern.AWAKENING
            pullback -> AlligatorPattern.PULLBACK
            reentry -> AlligatorPattern.REENTRY
            jawBreakout -> AlligatorPattern.JAW_BREAKOUT
            lipsTeethCross -> AlligatorPattern.LIPS_TEETH_CROSS
            continuation -> AlligatorPattern.CONTINUATION
            else -> null
        }
        if (pattern == null) {
            val reason = when {
                !notOverextended -> "السعر ابتعد كثيراً عن فم التمساح؛ تجنب مطاردة الحركة."
                !closeBeyondLips -> "الإغلاق لم يتجاوز خط الشفاه في اتجاه التمساح."
                !favorableBody -> "شمعة التأكيد أغلقت بعكس اتجاه التمساح."
                else -> "الاتجاه قائم، لكن لا توجد شمعة تفعيل مناسبة بعد."
            }
            return wait(reason, "مفتوح " + if (bullish) "صاعد" else "هابط", j, t, l, atr)
        }

        val spreadPoints = clamp((spread - 0.10) / 1.35) * 18.0
        val slopeAtr = (
            abs(l - lips[i - 3]) +
                abs(t - teeth[i - 3]) +
                abs(j - jaw[i - 3])
            ) / (3.0 * atr)
        val slopePoints = clamp(slopeAtr / 0.36) * 15.0
        val expansionPoints = when {
            widthDelta >= 0.12 -> 15.0
            widthDelta >= 0.045 -> 11.0
            widthDelta > 0.0 -> 7.0
            else -> 3.0
        }
        val triggerPoints = clamp(bodyAtr / 0.48) * 17.0 +
            (if (closeBeyondPrevious) 3.0 else 0.0)
        val distancePoints = when {
            distanceFromTeeth <= 0.55 -> 10.0
            distanceFromTeeth <= 1.00 -> 8.0
            distanceFromTeeth <= 1.45 -> 5.0
            else -> 2.0
        }
        val patternPoints = when (pattern) {
            AlligatorPattern.AWAKENING -> 4.0
            AlligatorPattern.PULLBACK -> 5.0
            AlligatorPattern.REENTRY -> 4.0
            AlligatorPattern.JAW_BREAKOUT -> 4.0
            AlligatorPattern.LIPS_TEETH_CROSS -> 5.0
            AlligatorPattern.CONTINUATION -> 2.0
        }
        val score = (20.0 + spreadPoints + slopePoints + expansionPoints +
            triggerPoints + distancePoints + patternPoints).toInt().coerceIn(0, 100)

        if (score < mode.minimumScore) {
            return wait(
                "الإعداد صحيح مبدئياً لكن جودته " + score + "/100، والحد في وضع " +
                    mode.label + " هو " + mode.minimumScore + ".",
                "مفتوح " + if (bullish) "صاعد" else "هابط",
                j, t, l, atr, score
            )
        }

        return AlligatorDecision(
            direction = if (bullish) AlligatorDirection.CALL else AlligatorDirection.PUT,
            score = score,
            pattern = pattern,
            mouthState = "مفتوح " + if (bullish) "صاعد" else "هابط",
            reason = "ترتيب وميل التمساح متوافقان، وظهرت شمعة تفعيل عند الإغلاق.",
            jaw = j,
            teeth = t,
            lips = l,
            atr = atr
        )
    }

    /** Alligator mouth expansion after a compressed state. */
    fun isAwakening(
        previousSpread: Double,
        spread: Double,
        widthDelta: Double,
        closeBeyondLips: Boolean,
        favorableBody: Boolean,
        notOverextended: Boolean
    ): Boolean =
        previousSpread < 0.30 &&
            spread >= max(0.30, previousSpread * 1.18) &&
            widthDelta > 0.035 && closeBeyondLips &&
            favorableBody && notOverextended

    /** Price retests the teeth and closes back in the aligned direction. */
    fun isTeethPullback(
        bullish: Boolean,
        low: Double,
        high: Double,
        close: Double,
        teeth: Double,
        atr: Double,
        favorableBody: Boolean,
        closeBeyondPrevious: Boolean,
        notOverextended: Boolean
    ): Boolean {
        if (!atr.isFinite() || atr <= 1e-9) return false
        val touchedAndRecovered = if (bullish) {
            low <= teeth + atr * 0.38 && close > teeth
        } else {
            high >= teeth - atr * 0.38 && close < teeth
        }
        return touchedAndRecovered && favorableBody &&
            closeBeyondPrevious && notOverextended
    }

    /** Re-entry after a prior close moved back inside the Alligator mouth. */
    fun isMouthReentry(
        recentInsideMouth: Boolean,
        closeBeyondLips: Boolean,
        favorableBody: Boolean,
        closeBeyondPrevious: Boolean,
        notOverextended: Boolean
    ): Boolean =
        recentInsideMouth && closeBeyondLips && favorableBody &&
            closeBeyondPrevious && notOverextended

    /** Continuation candle beyond the lips, only when body size is meaningful. */
    fun isContinuation(
        closeBeyondLips: Boolean,
        favorableBody: Boolean,
        closeBeyondPrevious: Boolean,
        bodyAtr: Double,
        notOverextended: Boolean
    ): Boolean =
        closeBeyondLips && favorableBody && closeBeyondPrevious &&
            bodyAtr >= 0.16 && notOverextended

    /** Pure, independently testable jaw-breakout trigger used by this engine only. */
    fun isJawBreakout(
        previousClose: Double,
        currentClose: Double,
        previousJaw: Double,
        jaw: Double,
        atr: Double,
        bullish: Boolean,
        favorableBody: Boolean,
        closeBeyondPrevious: Boolean,
        withinTeethBuffer: Boolean,
        notOverextended: Boolean
    ): Boolean {
        if (!atr.isFinite() || atr <= 1e-9) return false
        val crossed = if (bullish) {
            previousClose <= previousJaw + atr * 0.08 &&
                currentClose > jaw + atr * 0.08
        } else {
            previousClose >= previousJaw - atr * 0.08 &&
                currentClose < jaw - atr * 0.08
        }
        return crossed && favorableBody && closeBeyondPrevious &&
            withinTeethBuffer && notOverextended
    }

    /** Pure, independently testable lips/teeth crossover confirmation. */
    fun isLipsTeethCross(
        previousLips: Double,
        previousTeeth: Double,
        lips: Double,
        teeth: Double,
        jaw: Double,
        bullish: Boolean,
        favorableBody: Boolean,
        closeBeyondLips: Boolean,
        closeBeyondPrevious: Boolean,
        notOverextended: Boolean
    ): Boolean {
        val crossedAndAligned = if (bullish) {
            previousLips <= previousTeeth && lips > teeth && teeth > jaw
        } else {
            previousLips >= previousTeeth && lips < teeth && teeth < jaw
        }
        return crossedAndAligned && favorableBody && closeBeyondLips &&
            closeBeyondPrevious && notOverextended
    }

    private fun smma(values: List<Double>, period: Int): DoubleArray {
        val result = DoubleArray(values.size) { Double.NaN }
        if (values.size < period) return result
        var current = values.take(period).average()
        result[period - 1] = current
        for (index in period until values.size) {
            current = (current * (period - 1) + values[index]) / period
            result[index] = current
        }
        return result
    }

    private fun averageTrueRange(candles: List<AlligatorCandle>, period: Int): Double {
        val start = max(1, candles.size - period)
        val ranges = (start until candles.size).map { index ->
            val current = candles[index]
            val previousClose = candles[index - 1].close
            max(
                current.high - current.low,
                max(abs(current.high - previousClose), abs(current.low - previousClose))
            )
        }
        return ranges.average()
    }

    private fun clamp(value: Double): Double = value.coerceIn(0.0, 1.0)

    private fun wait(
        reason: String,
        mouth: String = "غير محدد",
        jaw: Double? = null,
        teeth: Double? = null,
        lips: Double? = null,
        atr: Double? = null,
        score: Int = 0
    ) = AlligatorDecision(
        AlligatorDirection.WAIT, score, null, mouth, reason, jaw, teeth, lips, atr
    )
}

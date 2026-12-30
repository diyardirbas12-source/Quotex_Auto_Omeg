package com.quotexauto.omega

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Single M1 strategy: Bill Williams Alligator (SMMA 13/8/5) + Awesome Oscillator
 * (5/34) + RSI(14) + pullback/three-bar breakout + ATR regime filter.
 *
 * It evaluates the last 50 CLOSED candles visible in the current chart frame.
 * Alligator line shifts are presentation offsets only; calculations use past data
 * and never shift values into the future.
 *
 * OHLC values come from the chart image and are normalized to the visible chart
 * range. They are not broker-supplied prices or a guarantee of execution/results.
 */
object M1AlligatorStrategy {
    const val REQUIRED_CANDLES = 50
    const val MIN_SCORE = 70
    const val STRATEGY_NAME = "Alligator Trend Continuation"
    const val SETUP_KEY = "ALLIGATOR · Mature Trend Continuation"

    private const val RSI_PERIOD = 14
    private const val ATR_PERIOD = 14
    private const val MAX_EXTENSION_ATR = 2.20

    fun waitDecision(reason: String, candleCount: Int = 0): IndicatorDecision =
        IndicatorDecision(
            signal = "SCAN",
            rsi = null,
            emaTrend = "غير محسوم",
            macdTrend = "غير محسوم",
            reason = reason,
            closedCandles = candleCount,
            directionBias = "محايد — لا توجد إشارة مكتملة",
            strengthScore = 0,
            instantTrend = "بانتظار اكتمال شروط M1",
            overallTrend = "بانتظار Alligator M1",
            strategyName = STRATEGY_NAME,
            strategyConsensus = "محرك واحد فقط؛ يتطلب 50 شمعة M1 مغلقة"
        )

    fun evaluate(
        visibleClosedCandles: List<VisualCandle>,
        diagnosticBase: IndicatorDecision = waitDecision("جارٍ تحليل الرسم"),
        learnedWeights: StrategyWeights = StrategyWeights.DEFAULT,
        formingCandle: VisualCandle? = null,
        minimumScore: Int = MIN_SCORE
    ): IndicatorDecision {
        val count = visibleClosedCandles.size
        if (count < REQUIRED_CANDLES) {
            return waitDecision(
                "البيانات المرئية غير كافية: $count/$REQUIRED_CANDLES شمعة M1 مغلقة. " +
                    "وسّع الرسم لإظهار 50 شمعة دقيقة على الأقل؛ لا حاجة لانتظار أربع ساعات إذا كانت الشموع التاريخية ظاهرة.",
                count
            )
        }

        val closed = visibleClosedCandles.takeLast(REQUIRED_CANDLES)
        if (closed.any { !valid(it) } ||
            closed.zipWithNext().any { it.first.x >= it.second.x }
        ) {
            return waitDecision(
                "فشل التحقق من OHLC أو ترتيب الشموع؛ لا يصدر المحرك إشارة من بيانات مشوهة.",
                count
            )
        }
        if (formingCandle != null &&
            (!valid(formingCandle) || formingCandle.x <= closed.last().x)
        ) {
            return waitDecision(
                "الشمعة الجارية غير صالحة أو ترتيبها لا يتبع آخر شمعة مغلقة؛ تم حجب الدخول.",
                count
            )
        }
        // 50 completed bars form history; the visible forming bar is the live entry trigger.
        val candles = if (formingCandle != null) closed + formingCandle else closed
        val median = candles.map { (it.high + it.low) / 2.0 }
        val closes = candles.map { it.close }
        val jaw = smma(median, 13)
        val teeth = smma(median, 8)
        val lips = smma(median, 5)
        val trueRanges = candles.mapIndexed { index, candle ->
            if (index == 0) candle.high - candle.low
            else max(
                candle.high - candle.low,
                max(
                    abs(candle.high - candles[index - 1].close),
                    abs(candle.low - candles[index - 1].close)
                )
            )
        }
        val atr = trueRanges.takeLast(ATR_PERIOD).average().coerceAtLeast(1e-8)
        val referenceAtr = trueRanges.average().coerceAtLeast(1e-8)
        val volatilityRatio = atr / referenceAtr

        val last = candles.lastIndex
        val current = candles[last]
        val jawSlope = jaw[last] - jaw[last - 3]
        val teethSlope = teeth[last] - teeth[last - 3]
        val lipsSlope = lips[last] - lips[last - 3]
        val mouthWidth = abs(lips[last] - jaw[last]) / atr

        val bullishAlligator =
            lips[last] > teeth[last] &&
                teeth[last] > jaw[last] &&
                lipsSlope > 0.0 &&
                teethSlope >= -atr * 0.03 &&
                jawSlope >= -atr * 0.03 &&
                mouthWidth >= 0.10
        val bearishAlligator =
            lips[last] < teeth[last] &&
                teeth[last] < jaw[last] &&
                lipsSlope < 0.0 &&
                teethSlope <= atr * 0.03 &&
                jawSlope <= atr * 0.03 &&
                mouthWidth >= 0.10
        val direction = when {
            bullishAlligator -> "UP"
            bearishAlligator -> "DOWN"
            else -> null
        }
        if (direction == null) {
            return scan(
                diagnosticBase, count,
                "Alligator غير مصطفٍّ أو فمه غير مفتوح؛ لا يوجد اتجاه قوي واضح.",
                volatilityRatio = volatilityRatio
            )
        }

        val ao = (0..last).map { index ->
            if (index < 33) 0.0 else smaAt(median, index, 5) - smaAt(median, index, 34)
        }
        val aoNow = ao[last]
        val aoTwoBarsAgo = ao[last - 2]
        val aoConfirmed = if (direction == "UP") {
            aoNow > 0.0 && aoNow >= aoTwoBarsAgo * 0.75
        } else {
            aoNow < 0.0 && aoNow <= aoTwoBarsAgo * 0.75
        }
        if (!aoConfirmed) {
            return scan(
                diagnosticBase, count,
                "Awesome Oscillator لا يؤكد اتجاه Alligator أو أن الزخم يتباطأ.",
                direction, volatilityRatio, aoNow, aoTwoBarsAgo
            )
        }

        val rsi = calculateRsi(closes, RSI_PERIOD)
        val rsiConfirmed = if (direction == "UP") rsi in 50.0..80.0 else rsi in 20.0..50.0
        if (!rsiConfirmed) {
            return scan(
                diagnosticBase, count,
                "RSI(14) لا يؤكد الزخم ضمن نطاق صحي؛ قد يكون السوق ضعيفاً أو مفرط الامتداد.",
                direction, volatilityRatio, aoNow, aoTwoBarsAgo, rsi
            )
        }

        if (volatilityRatio !in 0.45..2.10) {
            return scan(
                diagnosticBase, count,
                "مرشح ATR استبعد السوق: التذبذب منخفض جداً أو مرتفع مقارنة بمتوسط آخر 50 شمعة.",
                direction, volatilityRatio, aoNow, aoTwoBarsAgo, rsi
            )
        }

        // Require an actual pullback toward the Alligator lips/teeth before the
        // latest closed candle breaks the preceding two-candle structure.
        val pullbackRange = (last - 6 until last)
        val pullbackConfirmed = pullbackRange.any { index ->
            val midLine = (lips[index] + teeth[index]) / 2.0
            if (direction == "UP") {
                candles[index].low <= midLine + atr * 0.45 &&
                    candles[index].low >= jaw[index] - atr * 0.85
            } else {
                candles[index].high >= midLine - atr * 0.45 &&
                    candles[index].high <= jaw[index] + atr * 0.85
            }
        }
        if (!pullbackConfirmed) {
            return scan(
                diagnosticBase, count,
                "الاتجاه قائم لكن لم يحدث ارتداد منظم إلى منطقة Alligator؛ تم حجب الدخول.",
                direction, volatilityRatio, aoNow, aoTwoBarsAgo, rsi
            )
        }

        val previousHigh = (last - 2 until last).maxOf { candles[it].high }
        val previousLow = (last - 2 until last).minOf { candles[it].low }
        val breakoutConfirmed = if (direction == "UP") {
            current.close > previousHigh && current.close > lips[last]
        } else {
            current.close < previousLow && current.close < lips[last]
        }
        if (!breakoutConfirmed) {
            return scan(
                diagnosticBase, count,
                "لم يغلق آخر شريط M1 خارج نطاق الشموع الثلاث السابقة؛ الاختراق غير مؤكد.",
                direction, volatilityRatio, aoNow, aoTwoBarsAgo, rsi
            )
        }

        val range = (current.high - current.low).coerceAtLeast(1e-8)
        val bodyRatio = abs(current.close - current.open) / range
        val closePosition = ((current.close - current.low) / range).coerceIn(0.0, 1.0)
        val candleConfirmed = if (direction == "UP") {
            current.close > current.open && bodyRatio >= 0.25 && closePosition >= 0.56
        } else {
            current.close < current.open && bodyRatio >= 0.25 && closePosition <= 0.44
        }
        if (!candleConfirmed) {
            return scan(
                diagnosticBase, count,
                "جسم آخر شمعة أو موضع إغلاقها لا يؤكد ضغط المشترين/البائعين.",
                direction, volatilityRatio, aoNow, aoTwoBarsAgo, rsi
            )
        }

        val extensionAtr = abs(current.close - lips[last]) / atr
        if (extensionAtr > MAX_EXTENSION_ATR) {
            return scan(
                diagnosticBase, count,
                "السعر ابتعد كثيراً عن Alligator؛ مطاردة الحركة ترفع مخاطرة الدخول المتأخر.",
                direction, volatilityRatio, aoNow, aoTwoBarsAgo, rsi
            )
        }

        val trendQuality = 0.65 + ((mouthWidth - 0.10) / 0.65).coerceIn(0.0, 0.35)
        val aoQuality = 0.65 + (abs(aoNow) / atr / 1.8).coerceIn(0.0, 0.35)
        val rsiQuality = if (direction == "UP") {
            ((rsi - 50.0) / 22.0).coerceIn(0.60, 1.0)
        } else {
            ((50.0 - rsi) / 22.0).coerceIn(0.60, 1.0)
        }
        val breakoutDistance = if (direction == "UP") current.close - previousHigh else previousLow - current.close
        val breakoutQuality = 0.70 + (breakoutDistance / atr / 0.40).coerceIn(0.0, 0.30)
        val candleDirectionQuality = if (direction == "UP") {
            0.55 * ((closePosition - 0.50) * 2.0).coerceIn(0.0, 1.0) +
                0.45 * (bodyRatio / 0.70).coerceIn(0.0, 1.0)
        } else {
            0.55 * ((0.50 - closePosition) * 2.0).coerceIn(0.0, 1.0) +
                0.45 * (bodyRatio / 0.70).coerceIn(0.0, 1.0)
        }
        val volatilityQuality = (1.0 - abs(1.0 - volatilityRatio) / 0.85).coerceIn(0.0, 1.0)
        val priceActionQuality = ((breakoutQuality + candleDirectionQuality) / 2.0).coerceIn(0.0, 1.0)
        val secondaryQuality = ((rsiQuality + volatilityQuality) / 2.0).coerceIn(0.0, 1.0)
        val baseScore = (
            25.0 * trendQuality +
                20.0 * aoQuality +
                10.0 * rsiQuality +
                15.0 * breakoutQuality +
                15.0 * candleDirectionQuality +
                10.0 +
                5.0 * volatilityQuality
            ).roundToInt().coerceIn(0, 100)
        val safeWeights = learnedWeights.takeIf { StrategyWeightMath.areValid(it) } ?: StrategyWeights.DEFAULT
        val baselineQuality =
            StrategyWeights.DEFAULT.trend * trendQuality +
                StrategyWeights.DEFAULT.momentum * aoQuality +
                StrategyWeights.DEFAULT.priceAction * priceActionQuality +
                StrategyWeights.DEFAULT.secondary * secondaryQuality
        val learnedQuality =
            safeWeights.trend * trendQuality +
                safeWeights.momentum * aoQuality +
                safeWeights.priceAction * priceActionQuality +
                safeWeights.secondary * secondaryQuality
        val learningAdjustment = if (safeWeights.isAdaptive) {
            ((learnedQuality - baselineQuality) * 60.0).roundToInt().coerceIn(-5, 5)
        } else 0
        val score = (baseScore + learningAdjustment).coerceIn(0, 100)

        val requiredScore = minimumScore.coerceIn(MIN_SCORE, 90)
        if (score < requiredScore) {
            return scan(
                diagnosticBase, count,
                "اكتملت الشروط الأساسية لكن توافقها ${score}/100 أقل من حد الإشارة القوية ${requiredScore}/100.",
                direction, volatilityRatio, aoNow, aoTwoBarsAgo, rsi
            )
        }

        val label = if (direction == "UP") "صاعد" else "هابط"
        val aoDelta = aoNow - aoTwoBarsAgo
        val reason =
            "${if (direction == "UP") "صعود UP" else "هبوط DOWN"} — قراءة 50 شمعة M1 مغلقة: " +
                "ترتيب Alligator وميله متوافقان؛ AO=${fmt(aoNow)} ويتحسن؛ " +
                "RSI=${fmt(rsi)}؛ ارتداد ثم إغلاق خارج نطاق شمعتين؛ " +
                "ATR ratio=${fmt(volatilityRatio)}؛ الامتداد=${fmt(extensionAtr)} ATR. " +
                "تعديل التعلم=$learningAdjustment؛ أمثلة محسومة=${safeWeights.trainedExamples}. " +
                "التوافق الفني $score/100 وليس احتمال ربح أو ضماناً."

        return diagnosticBase.copy(
            signal = direction,
            rsi = rsi,
            emaTrend = direction,
            macdTrend = if (direction == "UP") "AO موجب ومتزايد" else "AO سالب ومتراجع",
            macdLine = aoNow,
            macdSignal = aoTwoBarsAgo,
            macdHistogram = aoDelta,
            directionBias = "$label — Alligator + الزخم + الاختراق متوافقة",
            strengthScore = score,
            instantTrend = "$label — إغلاق شمعة M1 مؤكِّد",
            overallTrend = "$label — Alligator SMMA(13/8/5)",
            strategyName = STRATEGY_NAME,
            trendFeature = if (direction == "UP") trendQuality else -trendQuality,
            momentumFeature = if (direction == "UP") aoQuality else -aoQuality,
            priceActionFeature = if (direction == "UP") priceActionQuality else -priceActionQuality,
            secondaryFeature = if (direction == "UP") secondaryQuality else -secondaryQuality,
            marketRegime = if (direction == "UP") "اتجاه صاعد وزخم متزايد" else "اتجاه هابط وزخم متزايد",
            supportLevel = null,
            resistanceLevel = null,
            supportZoneLow = null,
            supportZoneHigh = null,
            resistanceZoneLow = null,
            resistanceZoneHigh = null,
            falseBreakout = null,
            strategyConsensus = "الاستراتيجية الوحيدة: Alligator Trend Continuation؛ AO(5/34) + RSI(14) + Pullback/Breakout + ATR؛ " +
                "نتائج التعلم لهذا الزوج=${safeWeights.trainedExamples}؛ " +
                if (safeWeights.isAdaptive) "الأوزان التكيفية نشطة" else "الأوزان الأساسية حتى 25 نتيجة",
            volatilityRatio = volatilityRatio,
            modelPrediction = null,
            reason = reason,
            closedCandles = count
        )
    }

    private fun scan(
        base: IndicatorDecision,
        candleCount: Int,
        reason: String,
        direction: String? = null,
        volatilityRatio: Double = 1.0,
        aoNow: Double? = null,
        aoPrevious: Double? = null,
        rsi: Double? = null
    ): IndicatorDecision = base.copy(
        signal = "SCAN",
        rsi = rsi,
        emaTrend = direction ?: "غير محسوم",
        macdTrend = if (aoNow == null) "غير محسوم" else "AO غير مؤكد",
        macdLine = aoNow,
        macdSignal = aoPrevious,
        macdHistogram = if (aoNow != null && aoPrevious != null) aoNow - aoPrevious else null,
        reason = reason,
        closedCandles = candleCount,
        directionBias = "محايد — لم تكتمل شروط الإشارة القوية",
        strengthScore = 0,
        instantTrend = "لا يوجد تأكيد دخول",
        overallTrend = direction?.let { if (it == "UP") "ميل صاعد (غير مؤكد)" else "ميل هابط (غير مؤكد)" } ?: "اتجاه غير محسوم",
        strategyName = STRATEGY_NAME,
        trendFeature = 0.0,
        momentumFeature = 0.0,
        priceActionFeature = 0.0,
        secondaryFeature = 0.0,
        marketRegime = "لا توجد فرصة مستوفية",
        strategyConsensus = "استراتيجية واحدة فقط؛ تم حجب الإشارة لعدم اكتمال التأكيد",
        supportLevel = null,
        resistanceLevel = null,
        supportZoneLow = null,
        supportZoneHigh = null,
        resistanceZoneLow = null,
        resistanceZoneHigh = null,
        falseBreakout = null,
        volatilityRatio = volatilityRatio,
        modelPrediction = null
    )

    private fun smma(values: List<Double>, period: Int): List<Double> {
        val output = MutableList(values.size) { 0.0 }
        if (values.size < period) return output
        var current = values.take(period).average()
        output[period - 1] = current
        for (index in period until values.size) {
            current = (current * (period - 1) + values[index]) / period
            output[index] = current
        }
        return output
    }

    private fun smaAt(values: List<Double>, endIndex: Int, period: Int): Double =
        values.subList(endIndex - period + 1, endIndex + 1).average()

    private fun calculateRsi(values: List<Double>, period: Int): Double {
        var averageGain = 0.0
        var averageLoss = 0.0
        for (index in 1..period) {
            val change = values[index] - values[index - 1]
            averageGain += max(0.0, change)
            averageLoss += max(0.0, -change)
        }
        averageGain /= period
        averageLoss /= period
        for (index in (period + 1) until values.size) {
            val change = values[index] - values[index - 1]
            averageGain = (averageGain * (period - 1) + max(0.0, change)) / period
            averageLoss = (averageLoss * (period - 1) + max(0.0, -change)) / period
        }
        return when {
            averageLoss <= 1e-12 && averageGain <= 1e-12 -> 50.0
            averageLoss <= 1e-12 -> 100.0
            averageGain <= 1e-12 -> 0.0
            else -> 100.0 - 100.0 / (1.0 + averageGain / averageLoss)
        }
    }

    private fun valid(candle: VisualCandle): Boolean =
        candle.x >= 0 &&
            candle.open.isFinite() && candle.high.isFinite() &&
            candle.low.isFinite() && candle.close.isFinite() &&
            candle.high > candle.low &&
            candle.high >= max(candle.open, candle.close) &&
            candle.low <= min(candle.open, candle.close)

    private fun fmt(value: Double): String =
        String.format(Locale.US, "%.3f", value)
}

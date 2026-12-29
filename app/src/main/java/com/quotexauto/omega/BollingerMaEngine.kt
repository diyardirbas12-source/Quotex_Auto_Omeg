package com.quotexauto.omega

import android.content.Context
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.roundToInt

/**
 * Single active strategy family: Bollinger Bands + Moving Averages.
 *
 * It selects one of two market modes inside the same BB/MA framework:
 * - directional market: pullback to EMA20, aligned with EMA40, then continuation;
 * - flat market: rejection at an outer Bollinger Band and a confirmed return
 *   toward the middle band.
 *
 * No RSI, MACD, oscillator voting, or legacy strategy router is used here.
 * Candle values are inferred from the user's screen, not broker OHLC data.
 */
object BollingerMaEngine {
    const val REQUIRED_CANDLES = 40
    const val MIN_FINAL_SCORE = 72
    const val STRATEGY_NAME = "Bollinger Bands + Moving Average"

    const val TREND_SETUP_NAME = "BBMA · Trend Continuation"
    const val RANGE_SETUP_NAME = "BBMA · Bollinger Re-entry"

    private const val BB_PERIOD = 20
    private const val BB_DEVIATIONS = 2.0
    private const val FAST_MA = 20
    private const val SLOW_MA = 40
    private const val ATR_PERIOD = 14

    private data class Bands(
        val middle: Double,
        val upper: Double,
        val lower: Double,
        val width: Double
    )

    private data class Candidate(
        val direction: String,
        val score: Int,
        val setup: String,
        val reason: String,
        val regime: String,
        val tuning: BollingerMaAdaptiveLearner.Tuning
    )

    fun waitDecision(
        reason: String,
        candleCount: Int = 0,
        regime: String = "بانتظار تصنيف السوق",
        details: String = ""
    ): IndicatorDecision = IndicatorDecision(
        signal = "SCAN",
        rsi = null,
        emaTrend = "غير محسوم",
        macdTrend = "غير مستخدم",
        reason = reason,
        closedCandles = candleCount,
        directionBias = "محايد — لا توجد إشارة BB/MA مكتملة",
        strengthScore = 0,
        instantTrend = "بانتظار تأكيد شمعة M1",
        overallTrend = regime,
        strategyName = STRATEGY_NAME,
        marketRegime = regime,
        strategyConsensus = details.ifBlank {
            "محرك واحد فقط: Bollinger Bands(20,2) + EMA20/EMA40."
        }
    )

    fun evaluate(
        visibleClosedCandles: List<VisualCandle>,
        formingCandle: VisualCandle?,
        quotexNowMillis: Long,
        activePair: String,
        diagnosticBase: IndicatorDecision
    ): IndicatorDecision {
        val count = visibleClosedCandles.size
        if (count < REQUIRED_CANDLES) {
            return waitDecision(
                "يلزم ظهور $REQUIRED_CANDLES شمعة M1 مغلقة؛ المتاح $count. وسّع الرسم لإظهار تاريخ كافٍ.",
                count,
                "بيانات M1 غير مكتملة"
            )
        }

        val closed = visibleClosedCandles.takeLast(REQUIRED_CANDLES)
        if (closed.any { !valid(it) } ||
            closed.zipWithNext().any { it.first.x >= it.second.x } ||
            !hasConsistentHorizontalCadence(closed)
        ) {
            return waitDecision(
                "تم رفض تسلسل الشموع أو هندسة OHLC؛ لن يُحسب BB/MA من بيانات بصرية غير منتظمة.",
                count,
                "بيانات الرسم مرفوضة"
            )
        }

        val trigger = formingCandle ?: return waitDecision(
            "لم تُكتشف شمعة M1 الجارية؛ لن نستبدلها بشمعة مغلقة.",
            count,
            "شمعة الدخول غير متاحة"
        )
        if (!valid(trigger) || trigger.x <= closed.last().x ||
            !hasConsistentFormingCandleSpacing(closed, trigger)
        ) {
            return waitDecision(
                "قراءة شمعة M1 الجارية غير صالحة أو غير متصلة بالتسلسل.",
                count,
                "تسلسل الشموع غير متصل"
            )
        }

        if (mapClosedBarsToQuotexMinutes(closed, quotexNowMillis) == null) {
            return waitDecision(
                "تعذرت محاذاة الشموع المغلقة مع حدود UTC؛ أُوقفت الإشارة لمنع توقيت دخول خاطئ.",
                count,
                "مزامنة M1 غير مكتملة"
            )
        }

        val closes = closed.map { it.close }
        val highs = closed.map { it.high }
        val lows = closed.map { it.low }
        val bands = bollinger(closes)
        val fastMa = ema(closes, FAST_MA)
        val slowMa = ema(closes, SLOW_MA)
        val atr = averageTrueRange(closed).coerceAtLeast(1e-9)
        val lastIndex = closed.lastIndex
        val lastClosed = closed.last()
        val currentRangeAtr = (lastClosed.high - lastClosed.low) / atr
        val bandWidthAtr = bands.width / atr
        val maSpreadAtr = (fastMa.last() - slowMa.last()) / atr
        val slopeIndex = (lastIndex - 4).coerceAtLeast(0)
        val maSlopeAtr = (fastMa.last() - fastMa[slopeIndex]) / atr

        val regime = when {
            currentRangeAtr > 2.6 || bandWidthAtr > 5.2 -> "تذبذب مرتفع"
            maSpreadAtr >= 0.10 && maSlopeAtr >= 0.035 -> "اتجاه صاعد"
            maSpreadAtr <= -0.10 && maSlopeAtr <= -0.035 -> "اتجاه هابط"
            abs(maSpreadAtr) <= 0.12 && abs(maSlopeAtr) <= 0.075 &&
                bandWidthAtr in 0.45..4.8 -> "عرضي"
            else -> "انتقالي"
        }

        if (regime == "تذبذب مرتفع") {
            return waitDecision(
                "توسع النطاق أو حجم الشمعة غير اعتيادي؛ انتظر استقرار التذبذب قبل استخدام BB/MA.",
                count,
                regime,
                describeMetrics(bands, fastMa.last(), slowMa.last(), bandWidthAtr)
            ).copy(volatilityRatio = bandWidthAtr)
        }

        val candidate = when (regime) {
            "اتجاه صاعد" -> trendContinuation(
                closed, trigger, "UP", bands, fastMa, slowMa, atr, maSlopeAtr,
                activePair, BollingerMaAdaptiveLearner.tuning(
                    diagnosticContext(diagnosticBase), TREND_SETUP_NAME, activePair
                )
            )
            "اتجاه هابط" -> trendContinuation(
                closed, trigger, "DOWN", bands, fastMa, slowMa, atr, maSlopeAtr,
                activePair, BollingerMaAdaptiveLearner.tuning(
                    diagnosticContext(diagnosticBase), TREND_SETUP_NAME, activePair
                )
            )
            "عرضي" -> bandReentry(
                closed, trigger, bands, atr, activePair,
                BollingerMaAdaptiveLearner.tuning(
                    diagnosticContext(diagnosticBase), RANGE_SETUP_NAME, activePair
                )
            )
            else -> null
        }

        if (candidate == null) {
            val why = when (regime) {
                "عرضي" -> "السوق عرضي، لكن لا يوجد رفض مكتمل عند أحد نطاقي Bollinger مع تأكيد الشمعة التالية."
                "اتجاه صاعد", "اتجاه هابط" ->
                    "الاتجاه محدد بموضعي EMA20/EMA40 وميل المتوسط، لكن لا يوجد تصحيح واستئناف صالحان بعد."
                else -> "السوق انتقالي؛ لا يملك BB/MA أفضلية اتجاهية أو ارتداداً واضحاً."
            }
            return waitDecision(
                why,
                count,
                regime,
                describeMetrics(bands, fastMa.last(), slowMa.last(), bandWidthAtr)
            ).copy(
                emaTrend = regime,
                supportLevel = bands.lower,
                resistanceLevel = bands.upper,
                volatilityRatio = bandWidthAtr
            )
        }

        if (candidate.score < candidate.tuning.minimumScore) {
            return waitDecision(
                candidate.reason + " الجودة الفنية ${candidate.score}/100 أقل من حد التكيّف الحالي ${candidate.tuning.minimumScore}/100.",
                count,
                candidate.regime,
                describeMetrics(bands, fastMa.last(), slowMa.last(), bandWidthAtr) +
                    "؛ عينات هذا الإعداد: ${candidate.tuning.examples}."
            ).copy(
                emaTrend = candidate.regime,
                supportLevel = bands.lower,
                resistanceLevel = bands.upper,
                volatilityRatio = bandWidthAtr
            )
        }

        val up = candidate.direction == "UP"
        val directionLabel = if (up) "صعود UP" else "هبوط DOWN"
        val winRateText = candidate.tuning.winRate?.let {
            String.format(java.util.Locale.US, "%.1f%%", it * 100.0)
        } ?: "غير كافٍ"
        val adaptiveText = if (candidate.tuning.examples >=
            BollingerMaAdaptiveLearner.MIN_SAMPLES_FOR_ADAPTATION
        ) "تكيّف محلي محدود" else "جمع نتائج فقط"

        return diagnosticBase.copy(
            signal = candidate.direction,
            rsi = null,
            emaTrend = if (maSpreadAtr >= 0.0) "EMA20 أعلى EMA40" else "EMA20 أسفل EMA40",
            macdTrend = "غير مستخدم",
            macdLine = null,
            macdSignal = null,
            macdHistogram = null,
            reason = directionLabel + " — " + candidate.reason +
                "؛ الجودة الفنية ${candidate.score}/100 وليست احتمال نجاح أو ضماناً.",
            closedCandles = count,
            directionBias = directionLabel + " — ${candidate.regime}",
            strengthScore = candidate.score,
            instantTrend = "تأكيد دخول M1 عبر Bollinger/MA",
            overallTrend = candidate.regime,
            strategyName = candidate.setup,
            trendFeature = if (up) abs(maSlopeAtr).coerceIn(0.0, 1.0) else -abs(maSlopeAtr).coerceIn(0.0, 1.0),
            momentumFeature = if (up) 0.35 else -0.35,
            priceActionFeature = if (up) 0.65 else -0.65,
            secondaryFeature = 0.0,
            marketRegime = candidate.regime,
            supportLevel = bands.lower,
            resistanceLevel = bands.upper,
            supportZoneLow = bands.lower,
            supportZoneHigh = bands.middle,
            resistanceZoneLow = bands.middle,
            resistanceZoneHigh = bands.upper,
            falseBreakout = null,
            strategyConsensus = describeMetrics(bands, fastMa.last(), slowMa.last(), bandWidthAtr) +
                "؛ الإعداد=${candidate.setup}؛ حد القبول=${candidate.tuning.minimumScore}/100؛ " +
                "المعايرة=$adaptiveText؛ عينات=${candidate.tuning.examples}؛ معدل نتائج ورقية=$winRateText.",
            volatilityRatio = bandWidthAtr,
            modelPrediction = null
        )
    }

    private fun trendContinuation(
        closed: List<VisualCandle>,
        trigger: VisualCandle,
        direction: String,
        bands: Bands,
        fastMa: List<Double>,
        slowMa: List<Double>,
        atr: Double,
        slopeAtr: Double,
        pair: String,
        tuning: BollingerMaAdaptiveLearner.Tuning
    ): Candidate? {
        val lastIndex = closed.lastIndex
        val up = direction == "UP"
        val pullbackStart = (lastIndex - 5).coerceAtLeast(0)
        val pullback = (pullbackStart..lastIndex).any { index ->
            val tolerance = atr * tuning.pullbackToleranceAtr
            closed[index].low <= fastMa[index] + tolerance &&
                closed[index].high >= fastMa[index] - tolerance
        }
        val impulseIndex = (lastIndex - 5).coerceAtLeast(0)
        val impulse = if (up) {
            closed.last().close - closed[impulseIndex].close
        } else {
            closed[impulseIndex].close - closed.last().close
        }
        val body = bodyRatio(trigger)
        val closePos = closePosition(trigger)
        val triggerRangeAtr = (trigger.high - trigger.low) / atr
        val extensionAtr = abs(trigger.close - fastMa.last()) / atr
        val directionalClose = if (up) closePos else 1.0 - closePos
        val maAligned = if (up) {
            fastMa.last() > slowMa.last() && slopeAtr > 0.0
        } else {
            fastMa.last() < slowMa.last() && slopeAtr < 0.0
        }
        val triggerAligned = if (up) {
            trigger.close > trigger.open && trigger.close > closed.last().close &&
                trigger.close > fastMa.last() && trigger.close < bands.upper + atr * 0.10 &&
                (bands.upper - trigger.close) / atr >= 0.12
        } else {
            trigger.close < trigger.open && trigger.close < closed.last().close &&
                trigger.close < fastMa.last() && trigger.close > bands.lower - atr * 0.10 &&
                (trigger.close - bands.lower) / atr >= 0.12
        }

        if (!maAligned || !pullback || impulse < atr * 0.30 ||
            !triggerAligned || body < tuning.minimumBodyRatio ||
            directionalClose < 0.62 || triggerRangeAtr !in 0.15..2.0 ||
            extensionAtr > tuning.maximumExtensionAtr
        ) return null

        val bodyQuality = ((body - tuning.minimumBodyRatio) /
            (1.0 - tuning.minimumBodyRatio)).coerceIn(0.0, 1.0)
        val impulseQuality = (impulse / (atr * 1.4)).coerceIn(0.0, 1.0)
        val slopeQuality = (abs(slopeAtr) / 0.22).coerceIn(0.0, 1.0)
        val room = if (up) (bands.upper - trigger.close) / atr
            else (trigger.close - bands.lower) / atr
        val roomQuality = (room / 1.5).coerceIn(0.0, 1.0)
        val quality = bodyQuality * 0.25 + directionalClose * 0.30 +
            impulseQuality * 0.20 + slopeQuality * 0.15 + roomQuality * 0.10
        val score = (72.0 + quality * 23.0).roundToInt().coerceIn(72, 95)
        return Candidate(
            direction,
            score,
            TREND_SETUP_NAME,
            "اتجاه صاعد · EMA20/EMA40".takeIf { up } ?: "اتجاه هابط · EMA20/EMA40",
            "EMA20 وEMA40 متوافقان مع ميل المتوسط؛ عاد السعر إلى EMA20 ثم استأنف الاتجاه بشمعة M1 ذات جسم وإغلاق واضحين، دون امتداد مفرط أو دخول ملاصق لنطاق Bollinger المعاكس.",
            tuning
        )
    }

    private fun bandReentry(
        closed: List<VisualCandle>,
        trigger: VisualCandle,
        bands: Bands,
        atr: Double,
        pair: String,
        tuning: BollingerMaAdaptiveLearner.Tuning
    ): Candidate? {
        val rejection = closed.last()
        val rejectionRange = (rejection.high - rejection.low).coerceAtLeast(1e-9)
        val upperWick = (rejection.high - max(rejection.open, rejection.close)) / rejectionRange
        val lowerWick = (min(rejection.open, rejection.close) - rejection.low) / rejectionRange
        val upReject = rejection.low <= bands.lower + atr * 0.08 &&
            rejection.close > bands.lower && lowerWick >= 0.30 &&
            (rejection.close > rejection.open || lowerWick >= 0.45)
        val downReject = rejection.high >= bands.upper - atr * 0.08 &&
            rejection.close < bands.upper && upperWick >= 0.30 &&
            (rejection.close < rejection.open || upperWick >= 0.45)

        val triggerRangeAtr = (trigger.high - trigger.low) / atr
        val body = bodyRatio(trigger)
        val closePos = closePosition(trigger)
        val up = upReject && trigger.close > trigger.open &&
            trigger.close > rejection.close &&
            trigger.close <= bands.middle - atr * 0.12 &&
            closePos >= 0.60 && body >= tuning.minimumBodyRatio
        val down = downReject && trigger.close < trigger.open &&
            trigger.close < rejection.close &&
            trigger.close >= bands.middle + atr * 0.12 &&
            closePos <= 0.40 && body >= tuning.minimumBodyRatio
        if (up == down || triggerRangeAtr !in 0.12..1.90) return null

        val direction = if (up) "UP" else "DOWN"
        val wick = if (up) lowerWick else upperWick
        val directionalClose = if (up) closePos else 1.0 - closePos
        val wickQuality = (wick / 0.70).coerceIn(0.0, 1.0)
        val bodyQuality = ((body - tuning.minimumBodyRatio) /
            (1.0 - tuning.minimumBodyRatio)).coerceIn(0.0, 1.0)
        val meanRoom = abs(bands.middle - trigger.close) / atr
        val roomQuality = (meanRoom / 1.2).coerceIn(0.0, 1.0)
        val quality = wickQuality * 0.34 + directionalClose * 0.30 +
            bodyQuality * 0.18 + roomQuality * 0.18
        val score = (72.0 + quality * 23.0).roundToInt().coerceIn(72, 95)
        return Candidate(
            direction,
            score,
            RANGE_SETUP_NAME,
            "عرضي · ارتداد Bollinger",
            if (up) {
                "لامس السعر الحد السفلي لـ Bollinger ورفضه بذيل سفلي، ثم أكدت شمعة M1 التالية العودة الصاعدة باتجاه الخط الأوسط."
            } else {
                "لامس السعر الحد العلوي لـ Bollinger ورفضه بذيل علوي، ثم أكدت شمعة M1 التالية العودة الهابطة باتجاه الخط الأوسط."
            },
            tuning
        )
    }

    private fun bollinger(values: List<Double>): Bands {
        val sample = values.takeLast(BB_PERIOD)
        val middle = sample.average()
        val variance = sample.sumOf { (it - middle) * (it - middle) } / sample.size
        val deviation = sqrt(variance.coerceAtLeast(0.0))
        val upper = middle + BB_DEVIATIONS * deviation
        val lower = middle - BB_DEVIATIONS * deviation
        return Bands(middle, upper, lower, upper - lower)
    }

    private fun averageTrueRange(candles: List<VisualCandle>): Double {
        val start = (candles.lastIndex - ATR_PERIOD + 1).coerceAtLeast(1)
        return (start..candles.lastIndex).map { index ->
            val current = candles[index]
            val previous = candles[index - 1]
            max(
                current.high - current.low,
                max(abs(current.high - previous.close), abs(current.low - previous.close))
            )
        }.average().takeIf { it.isFinite() && it > 0.0 } ?: 0.0
    }

    private fun ema(values: List<Double>, period: Int): List<Double> {
        val output = ArrayList<Double>(values.size)
        val alpha = 2.0 / (period + 1.0)
        var current = values.first()
        output.add(current)
        for (index in 1 until values.size) {
            current = values[index] * alpha + current * (1.0 - alpha)
            output.add(current)
        }
        return output
    }

    internal fun mapClosedBarsToQuotexMinutes(
        candles: List<VisualCandle>,
        quotexNowMillis: Long
    ): List<ScreenM1Candle>? {
        if (candles.isEmpty() || quotexNowMillis <= 0L || candles.any { !valid(it) }) return null
        val ordered = candles.sortedBy { it.x }
        if (ordered.zipWithNext().any { it.first.x >= it.second.x } ||
            !hasConsistentHorizontalCadence(ordered)
        ) return null

        val lastClosedMinute = Math.floorDiv(quotexNowMillis, 60_000L) * 60_000L - 60_000L
        val firstMinute = lastClosedMinute - (ordered.size - 1L) * 60_000L
        return ordered.mapIndexed { index, candle ->
            ScreenM1Candle(
                timestampMillis = firstMinute + index * 60_000L,
                open = candle.open,
                high = candle.high,
                low = candle.low,
                close = candle.close
            )
        }
    }

    internal fun hasConsistentHorizontalCadence(candles: List<VisualCandle>): Boolean {
        if (candles.size < 4) return false
        val gaps = candles.zipWithNext { a, b -> b.x - a.x }
        if (gaps.any { it <= 0 }) return false
        val typical = gaps.sorted()[gaps.size / 2].toDouble()
        return typical.isFinite() && typical > 0.0 &&
            gaps.all { it >= typical * 0.35 && it <= typical * 1.65 }
    }

    internal fun hasConsistentFormingCandleSpacing(
        closed: List<VisualCandle>,
        forming: VisualCandle
    ): Boolean {
        if (closed.size < 4 || !valid(forming)) return false
        val gaps = closed.zipWithNext { a, b -> b.x - a.x }
        if (gaps.any { it <= 0 }) return false
        val typical = gaps.sorted()[gaps.size / 2].toDouble()
        val formingGap = forming.x - closed.last().x
        return typical.isFinite() && typical > 0.0 && formingGap > 0 &&
            formingGap >= typical * 0.35 && formingGap <= typical * 1.65
    }

    private fun bodyRatio(candle: VisualCandle): Double =
        abs(candle.close - candle.open) / (candle.high - candle.low).coerceAtLeast(1e-9)

    private fun closePosition(candle: VisualCandle): Double =
        ((candle.close - candle.low) / (candle.high - candle.low).coerceAtLeast(1e-9))
            .coerceIn(0.0, 1.0)

    private fun valid(candle: VisualCandle): Boolean =
        candle.x >= 0 &&
            candle.open.isFinite() && candle.high.isFinite() &&
            candle.low.isFinite() && candle.close.isFinite() &&
            candle.high > candle.low &&
            candle.high >= max(candle.open, candle.close) &&
            candle.low <= min(candle.open, candle.close)

    private fun describeMetrics(
        bands: Bands,
        ema20: Double,
        ema40: Double,
        widthAtr: Double
    ): String = String.format(
        java.util.Locale.US,
        "BB الوسط %.5f · الحد العلوي %.5f · الحد السفلي %.5f؛ EMA20 %.5f · EMA40 %.5f؛ عرض BB/ATR %.2f",
        bands.middle, bands.upper, bands.lower, ema20, ema40, widthAtr
    )

    private fun diagnosticContext(base: IndicatorDecision): Context = ContextHolder.applicationContext
        ?: throw IllegalStateException("يجب تهيئة سياق التطبيق قبل التعلّم")

    private object ContextHolder {
        var applicationContext: Context? = null
    }
}

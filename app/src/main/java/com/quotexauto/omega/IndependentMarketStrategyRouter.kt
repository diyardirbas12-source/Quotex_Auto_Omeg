package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class IndependentMarketRegime(val label: String) {
    TREND("اتجاه واضح"), RANGE("سوق عرضي"), BREAKOUT("اختراق / توسع نطاق"),
    REVERSAL("انعكاس / فشل اختراق"), MOMENTUM("زخم سعري"),
    TRANSITIONAL("سوق انتقالي"), HIGH_VOLATILITY("تذبذب مرتفع"),
    INSUFFICIENT_DATA("بيانات غير كافية")
}

data class MarketStrategyState(
    val regime: IndependentMarketRegime,
    val strategyName: String?,
    val efficiencyRatio: Double,
    val displacementAtr: Double,
    val volatilityRatio: Double
)

/** Classifies the market only; it never creates or combines signal votes. */
object IndependentMarketRegimeClassifier {
    fun classify(
        bars: List<VisualCandle>,
        forming: VisualCandle? = null,
        honorUserEnablement: Boolean = true,
        selectCandidate: Boolean = true
    ): MarketStrategyState {
        if (bars.size < 24 || bars.any { !valid(it) }) return state(IndependentMarketRegime.INSUFFICIENT_DATA)
        val atr = averageTrueRange(bars, 14)
        if (!atr.isFinite() || atr <= 1e-6) return state(IndependentMarketRegime.INSUFFICIENT_DATA)
        val volatility = (bars.last().high - bars.last().low) / atr
        if (volatility >= 2.65) return state(IndependentMarketRegime.HIGH_VOLATILITY, volatility = volatility)

        val sample = bars.takeLast(13)
        val path = sample.zipWithNext().sumOf { abs(it.second.close - it.first.close) }
        val displacement = abs(sample.last().close - sample.first().close)
        val efficiency = if (path > 1e-8) (displacement / path).coerceIn(0.0, 1.0) else 0.0
        val displacementAtr = displacement / atr
        // Softer boundaries leave a much narrower TRANSITIONAL zone.
        val basicRegime = when {
            efficiency >= 0.42 && displacementAtr >= 0.68 -> IndependentMarketRegime.TREND
            efficiency <= 0.35 || displacementAtr <= 0.58 -> IndependentMarketRegime.RANGE
            else -> IndependentMarketRegime.TRANSITIONAL
        }
        val detectedSpecial = IndependentStrategyPack100.detectSpecialRegime(bars, atr)
        val specialFamily = detectedSpecial?.let { IndependentStrategyPack100.familyFor(it) }
        // A special label is only routed when at least one enabled engine in
        // that family has a closed-candle setup. This discovers eligibility;
        // it does not select the first engine or combine signals.
        val specialHasSetup = specialFamily?.let { family ->
            IndependentStrategyPack100.qualifiedCandidates(
                family = family,
                bars = bars,
                honorEnablement = honorUserEnablement
            ).isNotEmpty()
        } ?: false
        if (!selectCandidate) {
            return MarketStrategyState(
                if (detectedSpecial != null && specialHasSetup) detectedSpecial else basicRegime,
                null, efficiency, displacementAtr, volatility
            )
        }
        val regime = if (detectedSpecial != null && specialHasSetup) detectedSpecial else basicRegime
        val trendMature = bars.size >= M1AlligatorStrategy.REQUIRED_CANDLES &&
            efficiency >= 0.48 && displacementAtr >= 0.75
        // Alligator is a specialist, not an automatic default for every mature trend.
        // Require its own closed-candle setup before locking it; otherwise choose one
        // eligible trend-family engine so a valid trend is not stranded by Alligator's
        // extra pullback/oscillator filters.
        val alligatorClosedSetup = trendMature && run {
            val candidate = M1AlligatorStrategy.evaluate(
                visibleClosedCandles = bars.takeLast(M1AlligatorStrategy.REQUIRED_CANDLES),
                diagnosticBase = M1AlligatorStrategy.waitDecision(
                    "فحص جاهزية Alligator من الشموع المغلقة"
                ),
                formingCandle = null
            )
            candidate.signal == "UP" || candidate.signal == "DOWN"
        }
        val selected = when (regime) {
            IndependentMarketRegime.TREND -> when {
                alligatorClosedSetup -> M1AlligatorStrategy.STRATEGY_NAME
                else -> IndependentStrategyPack100.select(
                    IndependentStrategyFamily.TREND, bars, null, regime.label, honorUserEnablement
                )?.name
                    ?: MovingAverageOnlyStrategy.NAME
            }
            IndependentMarketRegime.RANGE ->
                IndependentStrategyPack100.select(
                    IndependentStrategyFamily.RANGE, bars, null, regime.label, honorUserEnablement
                )?.name
                    ?: BollingerBandsOnlyStrategy.NAME
            IndependentMarketRegime.BREAKOUT,
            IndependentMarketRegime.REVERSAL,
            IndependentMarketRegime.MOMENTUM -> {
                val family = IndependentStrategyPack100.familyFor(regime)
                if (family == null) null else IndependentStrategyPack100.select(
                    family, bars, null, regime.label, honorUserEnablement
                )?.name
            }
            else -> null
        }
        return MarketStrategyState(regime, selected, efficiency, displacementAtr, volatility)
    }

    private fun state(regime: IndependentMarketRegime, volatility: Double = 0.0) =
        MarketStrategyState(regime, null, 0.0, 0.0, volatility)

    internal fun valid(c: VisualCandle): Boolean =
        c.open.isFinite() && c.high.isFinite() && c.low.isFinite() && c.close.isFinite() &&
            c.high > c.low && c.high >= max(c.open, c.close) && c.low <= min(c.open, c.close)

    internal fun averageTrueRange(bars: List<VisualCandle>, period: Int): Double {
        if (bars.size < 2) return 0.0
        val start = (bars.lastIndex - period + 1).coerceAtLeast(1)
        return (start..bars.lastIndex).map { i ->
            val c = bars[i]; val p = bars[i - 1].close
            max(c.high - c.low, max(abs(c.high - p), abs(c.low - p)))
        }.average().takeIf { it.isFinite() } ?: 0.0
    }

    internal fun ema(values: List<Double>, period: Int): List<Double> {
        val alpha = 2.0 / (period + 1.0)
        val out = ArrayList<Double>(values.size)
        var current = values.first()
        out.add(current)
        for (i in 1 until values.size) {
            current = values[i] * alpha + current * (1.0 - alpha)
            out.add(current)
        }
        return out
    }

    internal fun body(c: VisualCandle): Double =
        abs(c.close - c.open) / (c.high - c.low).coerceAtLeast(1e-8)

    internal fun closePosition(c: VisualCandle): Double =
        ((c.close - c.low) / (c.high - c.low).coerceAtLeast(1e-8)).coerceIn(0.0, 1.0)
}

/** EMA-only continuation engine. It does not read or calculate Bollinger Bands. */
object MovingAverageOnlyStrategy {
    const val NAME = "Moving Average · EMA20/EMA40 Trend Pullback"
    const val SETUP_KEY = "MA · Trend Continuation"

    fun evaluate(
        closed: List<VisualCandle>, trigger: VisualCandle?,
        tuning: BollingerMaAdaptiveLearner.Tuning, base: IndicatorDecision
    ): IndicatorDecision {
        if (closed.size < 35 || trigger == null) return wait(base, closed.size, "استراتيجية المتوسطات مختارة؛ بانتظار شمعة تأكيد.")
        val closes = closed.map { it.close }
        val fast = IndependentMarketRegimeClassifier.ema(closes, 20)
        val slow = IndependentMarketRegimeClassifier.ema(closes, 40)
        val atr = IndependentMarketRegimeClassifier.averageTrueRange(closed, 14)
        if (atr <= 1e-6) return wait(base, closed.size, "تعذر قياس ATR لاستراتيجية المتوسطات.")
        val i = closed.lastIndex
        val slope = (fast.last() - fast[(i - 4).coerceAtLeast(0)]) / atr
        val direction = when {
            fast.last() > slow.last() && slope >= 0.015 -> "UP"
            fast.last() < slow.last() && slope <= -0.015 -> "DOWN"
            else -> return wait(base, closed.size, "اصطفاف EMA20/EMA40 غير مؤكد؛ لم تُستخدم Bollinger.")
        }
        val up = direction == "UP"
        val tolerance = atr * tuning.pullbackToleranceAtr.coerceIn(0.25, 0.75)
        val pullback = (i - 5..i).firstOrNull {
            closed[it].low <= fast[it] + tolerance && closed[it].high >= fast[it] - tolerance
        } ?: return wait(base, closed.size, "الاتجاه واضح، لكن لا يوجد تصحيح إلى EMA20.")
        val impulseEnd = (pullback - 1).coerceAtLeast(1)
        val impulseStart = (impulseEnd - 4).coerceAtLeast(0)
        val impulse = if (up) closed[impulseEnd].close - closed[impulseStart].close
            else closed[impulseStart].close - closed[impulseEnd].close
        val body = IndependentMarketRegimeClassifier.body(trigger)
        val closePos = IndependentMarketRegimeClassifier.closePosition(trigger)
        val directionalClose = if (up) closePos else 1.0 - closePos
        val rangeAtr = (trigger.high - trigger.low) / atr
        val extension = abs(trigger.close - fast.last()) / atr
        val aligned = if (up) trigger.close > trigger.open && trigger.close > fast.last()
            else trigger.close < trigger.open && trigger.close < fast.last()
        if (!aligned || impulse < atr * 0.12 || body < tuning.minimumBodyRatio ||
            directionalClose < 0.50 || rangeAtr !in 0.10..3.0 || extension > tuning.maximumExtensionAtr
        ) return wait(base, closed.size, "استراتيجية المتوسطات فقط: شروط استمرار الاتجاه بعد التصحيح غير مكتملة.")
        val score = (58.0 + body.coerceIn(0.0, 1.0) * 13.0 +
            directionalClose * 10.0 + abs(slope).coerceIn(0.0, 0.55) * 16.0 +
            (impulse / atr).coerceIn(0.0, 0.8) * 5.0).toInt().coerceIn(0, 96)
        if (score < tuning.minimumScore) return wait(base, closed.size, "جودة إعداد المتوسطات " + score + "/100 أقل من الحد المحلي " + tuning.minimumScore + "/100.")
        return base.copy(
            signal = direction, rsi = null,
            emaTrend = if (up) "EMA20 أعلى EMA40" else "EMA20 أسفل EMA40",
            macdTrend = "غير مستخدم", macdLine = null, macdSignal = null, macdHistogram = null,
            reason = "إشارة " + direction + " من المتوسطات وحدها: اتجاه EMA20/EMA40 وتصحيح ثم استئناف. الجودة الفنية " + score + "/100 وليست احتمال نجاح.",
            closedCandles = closed.size,
            directionBias = if (up) "صعود UP — اتجاه" else "هبوط DOWN — اتجاه",
            strengthScore = score, instantTrend = "استمرار الاتجاه عبر المتوسطات فقط",
            overallTrend = "اتجاه واضح", strategyName = NAME,
            trendFeature = if (up) abs(slope).coerceIn(0.0, 1.0) else -abs(slope).coerceIn(0.0, 1.0),
            momentumFeature = if (up) 0.35 else -0.35,
            priceActionFeature = if (up) 0.65 else -0.65, secondaryFeature = 0.0,
            marketRegime = "اتجاه واضح",
            strategyConsensus = "المحدد: " + NAME + " فقط؛ لم تدخل Bollinger Bands في القرار.",
            falseBreakout = null, supportLevel = null, resistanceLevel = null,
            volatilityRatio = rangeAtr, modelPrediction = null
        )
    }

    private fun wait(base: IndicatorDecision, count: Int, reason: String) = base.copy(
        signal = "SCAN", rsi = null, macdTrend = "غير مستخدم",
        macdLine = null, macdSignal = null, macdHistogram = null,
        reason = reason, closedCandles = count,
        directionBias = "محايد — استراتيجية المتوسطات فقط", strengthScore = 0,
        strategyName = NAME, marketRegime = "اتجاه واضح",
        strategyConsensus = "محرك المتوسطات مستقل؛ لا توجد أصوات أو مصادقة من استراتيجية أخرى.",
        supportLevel = null, resistanceLevel = null, modelPrediction = null
    )
}

/** Bollinger-only range re-entry engine. It does not read or calculate moving averages. */
object BollingerBandsOnlyStrategy {
    const val NAME = "Bollinger Bands · Range Reversal"
    const val SETUP_KEY = "BB · Range Reversal"
    private data class Bands(val middle: Double, val upper: Double, val lower: Double)

    fun evaluate(
        closed: List<VisualCandle>, trigger: VisualCandle?,
        tuning: BollingerMaAdaptiveLearner.Tuning, base: IndicatorDecision
    ): IndicatorDecision {
        if (closed.size < 35 || trigger == null) return wait(base, closed.size, "استراتيجية Bollinger مختارة؛ بانتظار تأكيد شمعة الارتداد.")
        val sample = closed.takeLast(20).map { it.close }
        val mean = sample.average()
        val deviation = sqrt(sample.sumOf { (it - mean) * (it - mean) } / sample.size)
        val bands = Bands(mean, mean + 2.0 * deviation, mean - 2.0 * deviation)
        val atr = IndependentMarketRegimeClassifier.averageTrueRange(closed, 14)
        if (atr <= 1e-6) return wait(base, closed.size, "تعذر قياس النطاق لتقييم ارتداد Bollinger.")
        val last = closed.last()
        val lastRange = (last.high - last.low).coerceAtLeast(1e-8)
        val lowerWick = (min(last.open, last.close) - last.low) / lastRange
        val upperWick = (last.high - max(last.open, last.close)) / lastRange
        val lastPos = IndependentMarketRegimeClassifier.closePosition(last)
        val triggerPos = IndependentMarketRegimeClassifier.closePosition(trigger)
        val lowerReject = last.low <= bands.lower + atr * 0.35 && last.close > bands.lower &&
            lowerWick >= 0.14 && lastPos >= 0.48
        val upperReject = last.high >= bands.upper - atr * 0.35 && last.close < bands.upper &&
            upperWick >= 0.14 && lastPos <= 0.52
        val up = lowerReject && trigger.close > trigger.open && trigger.close > last.close && triggerPos >= 0.52
        val down = upperReject && trigger.close < trigger.open && trigger.close < last.close && triggerPos <= 0.48
        if (!up && !down) return wait(base, closed.size, "السوق عرضي؛ لا يوجد رفض عند الحد الخارجي لـ Bollinger ثم تأكيد العودة.")
        val wick = if (up) lowerWick else upperWick
        val rejection = if (up) lastPos else 1.0 - lastPos
        val triggerClose = if (up) triggerPos else 1.0 - triggerPos
        val body = IndependentMarketRegimeClassifier.body(trigger)
        val score = (58.0 + wick.coerceIn(0.0, 0.8) * 14.0 + rejection * 10.0 +
            triggerClose * 9.0 + body.coerceIn(0.0, 0.8) * 9.0).toInt().coerceIn(0, 94)
        if (body < tuning.minimumBodyRatio || score < tuning.minimumScore)
            return wait(base, closed.size, "ارتداد Bollinger لم يبلغ حد الجودة المطلوب: " + score + "/100.")
        val direction = if (up) "UP" else "DOWN"
        return base.copy(
            signal = direction, rsi = null,
            emaTrend = "غير مستخدم — Bollinger مستقلة",
            macdTrend = "غير مستخدم", macdLine = null, macdSignal = null, macdHistogram = null,
            reason = "إشارة " + direction + " من Bollinger Bands وحدها: رفض الحد الخارجي وعودة السعر مع تأكيد. الجودة الفنية " + score + "/100 وليست احتمال نجاح.",
            closedCandles = closed.size,
            directionBias = if (up) "صعود UP — ارتداد نطاق" else "هبوط DOWN — ارتداد نطاق",
            strengthScore = score, instantTrend = "تأكيد الارتداد عبر Bollinger فقط",
            overallTrend = "سوق عرضي", strategyName = NAME,
            trendFeature = 0.0, momentumFeature = 0.0,
            priceActionFeature = if (up) 0.65 else -0.65, secondaryFeature = 0.0,
            marketRegime = "سوق عرضي",
            supportLevel = bands.lower, resistanceLevel = bands.upper,
            supportZoneLow = bands.lower, supportZoneHigh = bands.middle,
            resistanceZoneLow = bands.middle, resistanceZoneHigh = bands.upper,
            falseBreakout = null,
            strategyConsensus = "المحدد: " + NAME + " فقط؛ لم تدخل المتوسطات المتحركة في القرار.",
            volatilityRatio = (bands.upper - bands.lower) / atr, modelPrediction = null
        )
    }

    private fun wait(base: IndicatorDecision, count: Int, reason: String) = base.copy(
        signal = "SCAN", rsi = null, emaTrend = "غير مستخدم — Bollinger مستقلة",
        macdTrend = "غير مستخدم", macdLine = null, macdSignal = null, macdHistogram = null,
        reason = reason, closedCandles = count,
        directionBias = "محايد — استراتيجية Bollinger فقط", strengthScore = 0,
        strategyName = NAME, marketRegime = "سوق عرضي",
        strategyConsensus = "محرك Bollinger مستقل؛ لا توجد أصوات أو مصادقة من استراتيجية أخرى.",
        supportLevel = null, resistanceLevel = null, modelPrediction = null
    )
}

/** One regime -> one engine. No strategy voting, merging, or cross-validation. */
object IndependentMarketStrategyRouter {
    const val REQUIRED_CANDLES = 40
    const val MAX_HISTORY_CANDLES = 80
    const val MIN_FINAL_SCORE = 75

    fun waitDecision(reason: String, candleCount: Int = 0, regime: String = "بانتظار تصنيف السوق", details: String = "") =
        IndicatorDecision(
            signal = "SCAN", rsi = null, emaTrend = "غير محسوم", macdTrend = "غير مستخدم",
            reason = reason, closedCandles = candleCount,
            directionBias = "محايد — لا توجد إشارة مستقلة مكتملة", strengthScore = 0,
            instantTrend = "بانتظار تصنيف السوق", overallTrend = regime,
            strategyName = "لا توجد استراتيجية نشطة", marketRegime = regime,
            strategyConsensus = details.ifBlank { "استراتيجية واحدة فقط لكل تحليل." }
        )

    /**
     * Classifies closed candles and previews the selected engine without issuing an
     * entry. This remains available while the visual chart is waiting for its next
     * clock-aligned rollover, so the UI can distinguish "strategy not selected"
     * from "strategy selected, timing not aligned".
     */
    fun preview(
        visibleClosedCandles: List<VisualCandle>,
        selectedState: MarketStrategyState? = null,
        selectionLocked: Boolean = false,
        formingCandle: VisualCandle? = null,
        tuningForSetup: (String) -> BollingerMaAdaptiveLearner.Tuning = {
            BollingerMaAdaptiveLearner.Tuning(
                minimumScore = BollingerMaAdaptiveLearner.baseMinimumScore(it),
                minimumBodyRatio = 0.22,
                pullbackToleranceAtr = 0.36,
                maximumExtensionAtr = 1.80,
                examples = 0,
                winRate = null
            )
        }
    ): IndicatorDecision {
        val count = visibleClosedCandles.size
        if (count < REQUIRED_CANDLES) {
            return waitDecision(
                "يلزم ظهور " + REQUIRED_CANDLES + " شمعة M1 مغلقة قبل تصنيف السوق؛ المتاح " + count + ".",
                count,
                "بيانات M1 غير مكتملة"
            )
        }
        val closed = visibleClosedCandles.takeLast(MAX_HISTORY_CANDLES)
        if (closed.any { !IndependentMarketRegimeClassifier.valid(it) } ||
            closed.zipWithNext().any { it.first.x >= it.second.x }
        ) {
            return waitDecision("تسلسل الشموع أو هندسة OHLC غير صالحين؛ لم يُحدّد محرك.", count, "بيانات بصرية غير صالحة")
        }
        val state = selectedState ?: IndependentMarketRegimeClassifier.classify(closed)
        val strategy = state.strategyName ?: when (state.regime) {
            IndependentMarketRegime.TREND -> MovingAverageOnlyStrategy.NAME
            IndependentMarketRegime.RANGE -> BollingerBandsOnlyStrategy.NAME
            else -> null
        }
        val detail = if (strategy != null) {
            (if (selectionLocked) "المحرك المثبت لهذه الدقيقة: " else "المحرك المرشح: ") +
                strategy + "؛ التصنيف: " + state.regime.label +
                ". لا يُنشر دخول قبل اكتمال تثبيت المحرك وشروط شمعة الدخول."
        } else {
            "حالة السوق: " + state.regime.label + "؛ لم يُختَر محرك حتى الآن."
        }
        val summary = waitDecision(
            "تصنيف السوق جاهز؛ يجري تقييم الشمعة الجارية كمرشح مستقل دون تحويل التقييم إلى دخول.",
            count,
            state.regime.label,
            detail
        ).copy(
            strategyName = strategy ?: "لا توجد استراتيجية نشطة",
            marketRegime = state.regime.label,
            overallTrend = state.regime.label,
            instantTrend = strategy ?: "لا يوجد محرك مرشح"
        )

        // Evaluate the forming candle on every visual update even while the
        // engine-selection latch is collecting stable reads. Keep this as SCAN:
        // a preview is never allowed to publish or journal a live entry.
        if (strategy == null || formingCandle == null) return summary
        val candidate = evaluateFixedSelection(
            state = state.copy(strategyName = strategy),
            closed = closed,
            formingCandle = formingCandle,
            tuningForSetup = tuningForSetup,
            diagnosticBase = summary,
            count = count
        )
        val hasDirection = candidate.signal == "UP" || candidate.signal == "DOWN"
        if (!hasDirection) {
            return summary.copy(
                reason = "تقييم الشمعة الجارية: لا يوجد مرشح دخول مكتمل بعد. " + candidate.reason,
                strategyName = candidate.strategyName.ifBlank { strategy },
                strategyConsensus = detail + "؛ فُحصت الشمعة الجارية، ولم تكتمل قاعدة الإعداد أو التأكيد."
            )
        }
        val directionLabel = if (candidate.signal == "UP") "صعود UP" else "هبوط DOWN"
        return summary.copy(
            reason = "تقييم الشمعة الجارية — توقع مبدئي غير مقفل: " + directionLabel +
                "؛ القوة الفنية " + candidate.strengthScore + "/100. هذا ليس دخولاً؛ " +
                "تبقى إشارة الصفقة خاضعة لحد القبول النهائي وثبات التوقيت. " + candidate.reason,
            directionBias = "تقييم الشمعة: مرشح " + candidate.signal + " — غير مقفل",
            strengthScore = candidate.strengthScore,
            instantTrend = candidate.instantTrend,
            strategyName = candidate.strategyName.ifBlank { strategy },
            strategyConsensus = detail + "؛ تقييم الشمعة الجارية: " + candidate.signal +
                " بقوة فنية " + candidate.strengthScore +
                "/100؛ لا تُحوّل المعاينة إلى إشارة دخول."
        )
    }

    private fun evaluateFixedSelection(
        state: MarketStrategyState,
        closed: List<VisualCandle>,
        formingCandle: VisualCandle?,
        tuningForSetup: (String) -> BollingerMaAdaptiveLearner.Tuning,
        diagnosticBase: IndicatorDecision,
        count: Int
    ): IndicatorDecision {
        // The minute latch has already selected one regime and one engine.
        // Do not re-dispatch to another engine while the current M1 candle forms.
        return when (state.regime) {
            IndependentMarketRegime.TREND -> {
                if (state.strategyName == M1AlligatorStrategy.STRATEGY_NAME) {
                    val tuning = tuningForSetup(M1AlligatorStrategy.SETUP_KEY)
                    M1AlligatorStrategy.evaluate(
                        visibleClosedCandles = closed,
                        diagnosticBase = diagnosticBase,
                        learnedWeights = StrategyWeights.DEFAULT,
                        formingCandle = formingCandle,
                        minimumScore = tuning.minimumScore.coerceAtLeast(M1AlligatorStrategy.MIN_SCORE)
                    ).copy(
                        marketRegime = state.regime.label,
                        strategyConsensus = "المحرك المثبت لهذه الدقيقة: " +
                            M1AlligatorStrategy.STRATEGY_NAME + " وحده؛ لا تبديل حتى الدقيقة التالية."
                    )
                } else {
                    val engine = state.strategyName?.let { IndependentStrategyPack100.engineByName(it) }
                    if (engine != null) {
                        engine.evaluate(closed, formingCandle, diagnosticBase)
                            .copy(marketRegime = state.regime.label)
                    } else {
                        MovingAverageOnlyStrategy.evaluate(
                            closed.takeLast(REQUIRED_CANDLES),
                            formingCandle,
                            tuningForSetup(MovingAverageOnlyStrategy.SETUP_KEY),
                            diagnosticBase
                        ).copy(
                            marketRegime = state.regime.label,
                            strategyName = MovingAverageOnlyStrategy.NAME,
                            strategyConsensus = "المحرك المثبت لهذه الدقيقة: " +
                                MovingAverageOnlyStrategy.NAME + "؛ لا تبديل حتى الدقيقة التالية."
                        )
                    }
                }
            }
            IndependentMarketRegime.RANGE -> {
                val engine = state.strategyName?.let { IndependentStrategyPack100.engineByName(it) }
                if (engine != null) {
                    engine.evaluate(closed, formingCandle, diagnosticBase)
                        .copy(marketRegime = state.regime.label)
                } else {
                    BollingerBandsOnlyStrategy.evaluate(
                        closed.takeLast(REQUIRED_CANDLES),
                        formingCandle,
                        tuningForSetup(BollingerBandsOnlyStrategy.SETUP_KEY),
                        diagnosticBase
                    ).copy(
                        marketRegime = state.regime.label,
                        strategyName = BollingerBandsOnlyStrategy.NAME,
                        strategyConsensus = "المحرك المثبت لهذه الدقيقة: " +
                            BollingerBandsOnlyStrategy.NAME + "؛ لا تبديل حتى الدقيقة التالية."
                    )
                }
            }
            IndependentMarketRegime.BREAKOUT,
            IndependentMarketRegime.REVERSAL,
            IndependentMarketRegime.MOMENTUM -> {
                val engine = state.strategyName?.let { IndependentStrategyPack100.engineByName(it) }
                if (engine != null) {
                    engine.evaluate(closed, formingCandle, diagnosticBase)
                        .copy(marketRegime = state.regime.label)
                } else {
                    waitDecision(
                        "لم يعد المحرك المثبت لهذه الدقيقة متاحاً في العائلة المصنفة؛ لم يتم التحويل إلى استراتيجية أخرى.",
                        count,
                        state.regime.label,
                        "المحرك ثابت لهذه الدقيقة؛ يعاد الاختيار عند الدقيقة التالية فقط."
                    )
                }
            }
            IndependentMarketRegime.HIGH_VOLATILITY,
            IndependentMarketRegime.TRANSITIONAL,
            IndependentMarketRegime.INSUFFICIENT_DATA -> waitDecision(
                "حالة السوق المثبتة لا تسمح بدخول آمن حالياً؛ يعاد التصنيف عند الدقيقة التالية.",
                count,
                state.regime.label,
                "لا يوجد تبديل بين المحركات خلال الدقيقة الحالية."
            )
        }
    }

    fun evaluate(
        visibleClosedCandles: List<VisualCandle>,
        formingCandle: VisualCandle?,
        tuningForSetup: (String) -> BollingerMaAdaptiveLearner.Tuning,
        diagnosticBase: IndicatorDecision,
        selectedState: MarketStrategyState? = null,
        fixedSelection: Boolean = false
    ): IndicatorDecision {
        val count = visibleClosedCandles.size
        if (count < REQUIRED_CANDLES) return waitDecision(
            "يلزم ظهور " + REQUIRED_CANDLES + " شمعة M1 مغلقة؛ المتاح " + count + ".",
            count, "بيانات M1 غير مكتملة"
        )
        val closed = visibleClosedCandles.takeLast(MAX_HISTORY_CANDLES)
        if (closed.any { !IndependentMarketRegimeClassifier.valid(it) } ||
            closed.zipWithNext().any { it.first.x >= it.second.x }
        ) return waitDecision("تم رفض تسلسل الشموع أو هندسة OHLC غير الصالحة؛ لم تُشغّل أي استراتيجية.", count, "بيانات بصرية غير صالحة")
        val state = selectedState ?: IndependentMarketRegimeClassifier.classify(closed, formingCandle)
        if (fixedSelection) {
            return evaluateFixedSelection(
                state = state,
                closed = closed,
                formingCandle = formingCandle,
                tuningForSetup = tuningForSetup,
                diagnosticBase = diagnosticBase,
                count = count
            )
        }
        return when (state.regime) {
            IndependentMarketRegime.TREND -> {
                if (state.strategyName == M1AlligatorStrategy.STRATEGY_NAME) {
                    val tuning = tuningForSetup(M1AlligatorStrategy.SETUP_KEY)
                    val alligator = M1AlligatorStrategy.evaluate(
                        visibleClosedCandles = closed,
                        diagnosticBase = diagnosticBase,
                        learnedWeights = StrategyWeights.DEFAULT,
                        formingCandle = formingCandle,
                        minimumScore = tuning.minimumScore.coerceAtLeast(M1AlligatorStrategy.MIN_SCORE)
                    )
                    if (alligator.signal == "UP" || alligator.signal == "DOWN") {
                        alligator.copy(
                            marketRegime = state.regime.label,
                            strategyConsensus = "تصنيف السوق: اتجاه ناضج؛ تعمل " +
                                M1AlligatorStrategy.STRATEGY_NAME + " وحدها. تم استبعاد EMA وBollinger."
                        )
                    } else if (formingCandle == null) {
                        // Without a live trigger, preserve the mature-trend classification
                        // for diagnostics; fallback dispatch is only for a live M1 entry.
                        alligator.copy(
                            marketRegime = state.regime.label,
                            strategyConsensus = "تصنيف السوق: اتجاه ناضج؛ تعمل استراتيجية " +
                                M1AlligatorStrategy.STRATEGY_NAME + " وحدها. بانتظار شمعة M1 جارية للتأكيد."
                        )
                    } else {
                        // If Alligator's extra oscillator/pullback filters reject the live
                        // trigger, try one independently eligible trend engine rather than
                        // letting the first non-confirming engine block the whole family.
                        val liveTrend = IndependentStrategyPack100.select(
                            IndependentStrategyFamily.TREND, closed, formingCandle, state.regime.label
                        ) ?: state.strategyName?.let { IndependentStrategyPack100.engineByName(it) }
                        if (liveTrend != null) {
                            liveTrend.evaluate(closed, formingCandle, diagnosticBase)
                                .copy(marketRegime = state.regime.label)
                        } else {
                            MovingAverageOnlyStrategy.evaluate(
                                closed.takeLast(REQUIRED_CANDLES), formingCandle,
                                tuningForSetup(MovingAverageOnlyStrategy.SETUP_KEY), diagnosticBase
                            ).copy(marketRegime = state.regime.label)
                        }
                    }
                } else {
                    val liveTrend = IndependentStrategyPack100.select(
                        IndependentStrategyFamily.TREND, closed, formingCandle, state.regime.label
                    )
                    val standalone = liveTrend ?: state.strategyName?.let {
                        IndependentStrategyPack100.engineByName(it)
                    }
                    if (standalone != null) {
                        standalone.evaluate(closed, formingCandle, diagnosticBase)
                            .copy(marketRegime = state.regime.label)
                    } else {
                        MovingAverageOnlyStrategy.evaluate(
                            closed.takeLast(REQUIRED_CANDLES), formingCandle,
                            tuningForSetup(MovingAverageOnlyStrategy.SETUP_KEY), diagnosticBase
                        )
                    }
                }
            }
            IndependentMarketRegime.RANGE -> {
                val liveRange = IndependentStrategyPack100.select(
                    IndependentStrategyFamily.RANGE, closed, formingCandle, state.regime.label
                )
                if (liveRange != null) {
                    liveRange.evaluate(closed, formingCandle, diagnosticBase)
                        .copy(marketRegime = state.regime.label)
                } else {
                    BollingerBandsOnlyStrategy.evaluate(
                        closed.takeLast(REQUIRED_CANDLES), formingCandle,
                        tuningForSetup(BollingerBandsOnlyStrategy.SETUP_KEY), diagnosticBase
                    ).copy(marketRegime = state.regime.label)
                }
            }
            IndependentMarketRegime.BREAKOUT,
            IndependentMarketRegime.REVERSAL,
            IndependentMarketRegime.MOMENTUM -> {
                val family = IndependentStrategyPack100.familyFor(state.regime)
                val liveEngine = family?.let {
                    IndependentStrategyPack100.select(it, closed, formingCandle, state.regime.label)
                }
                val standalone = liveEngine ?: state.strategyName?.let {
                    IndependentStrategyPack100.engineByName(it)
                }
                if (standalone != null) {
                    standalone.evaluate(closed, formingCandle, diagnosticBase)
                        .copy(marketRegime = state.regime.label)
                } else {
                    waitDecision(
                        "تم تصنيف السوق على أنه " + state.regime.label + "، لكن لا يوجد إعداد مؤهل داخل استراتيجيات هذه الحالة.",
                        count, state.regime.label,
                        "لم تُصدر إشارة ولم تُشغّل محركات من حالات سوق أخرى."
                    )
                }
            }
            IndependentMarketRegime.HIGH_VOLATILITY -> waitDecision(
                "اتساع الشمعة غير طبيعي؛ تم تعطيل جميع محركات الدخول حتى يهدأ التذبذب.",
                count, state.regime.label, "لم تُشغّل أي استراتيجية ولم تُدمج المؤشرات."
            )
            IndependentMarketRegime.TRANSITIONAL -> waitDecision(
                "السوق انتقالي ولا يملك اتجاهاً أو نطاقاً أو اختراقاً مستقراً؛ لن يتم فرض إشارة.",
                count, state.regime.label, "لم تُشغّل أي استراتيجية؛ منعاً لتضارب الأنظمة."
            )
            IndependentMarketRegime.INSUFFICIENT_DATA -> waitDecision(
                "بيانات الشموع لا تكفي لتصنيف السوق بصورة موثوقة.", count, state.regime.label
            )
        }
    }
}

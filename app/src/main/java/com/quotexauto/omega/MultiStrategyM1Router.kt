package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Multi-strategy M1 router.
 *
 * A completed M4 trend is aggregated from four consecutive M1 bars and anchored
 * to the synchronized Quotex UTC minute. M4 is a direction/regime filter; M1
 * strategies must independently confirm that direction before an entry is
 * eligible. The visible OHLC source remains chart-image extraction.
 */
object MultiStrategyM1Router {
    const val REQUIRED_CANDLES = 50
    const val MIN_SCORE = 82
    const val MIN_M4_CONTEXT_SCORE = 66
    const val MIN_MATCHING_STRATEGIES = 2
    const val STRATEGY_NAME = "Adaptive · M1 Multi-Strategy Router"

    data class Candidate(
        val direction: String,
        val score: Int,
        val name: String,
        val reason: String,
        val decision: IndicatorDecision,
        val evidenceGroup: String = name,
        val regime: String = "ALL"
    )

    fun waitDecision(
        reason: String,
        candleCount: Int = 0,
        regime: String = "بانتظار تحليل M4",
        details: String = "موجّه M4/M1 يجمع الأدلة من الاستراتيجيات السابقة والجديدة"
    ): IndicatorDecision = IndicatorDecision(
        signal = "SCAN",
        rsi = null,
        emaTrend = "غير محسوم",
        macdTrend = "غير محسوم",
        reason = reason,
        closedCandles = candleCount,
        directionBias = "محايد — لا توجد إشارة دخول مكتملة",
        strengthScore = 0,
        instantTrend = "بانتظار توافق الدقيقة",
        overallTrend = regime,
        strategyName = STRATEGY_NAME,
        marketRegime = regime,
        strategyConsensus = details
    )

    fun evaluate(
        visibleClosedCandles: List<VisualCandle>,
        formingCandle: VisualCandle?,
        quotexNowMillis: Long,
        diagnosticBase: IndicatorDecision,
        learnedWeights: StrategyWeights = StrategyWeights.DEFAULT,
        donchianWeights: StrategyWeights = StrategyWeights.DEFAULT
    ): IndicatorDecision {
        val count = visibleClosedCandles.size
        if (count < REQUIRED_CANDLES) {
            return waitDecision(
                "يلزم إظهار 50 شمعة M1 مغلقة على الأقل؛ المتاح " + count +
                    ". وسّع الرسم للخلف حتى تكتمل العينة.",
                count,
                "عينة M1 غير مكتملة"
            )
        }

        val closed = visibleClosedCandles.takeLast(REQUIRED_CANDLES)
        if (closed.any { !valid(it) } ||
            closed.zipWithNext().any { it.first.x >= it.second.x }
        ) {
            return waitDecision(
                "تم رفض OHLC أو ترتيب الشموع؛ لا يصدر الموجّه قراراً من بيانات مرئية غير متسقة.",
                count,
                "بيانات M1 مرفوضة"
            )
        }
        if (formingCandle == null) {
            return waitDecision(
                "لم تُكتشف شمعة M1 الجارية؛ لن أستخدم آخر شمعة مغلقة كبديل لإشارة مبكرة.",
                count,
                "شمعة الدخول الجارية غير متاحة"
            )
        }
        if (!valid(formingCandle) || formingCandle.x <= closed.last().x) {
            return waitDecision(
                "الشمعة الجارية غير صالحة أو تسبق آخر شمعة مغلقة؛ تم إيقاف فحص الدخول.",
                count,
                "قراءة الشمعة الجارية مرفوضة"
            )
        }

        if (!hasConsistentFormingCandleSpacing(closed, formingCandle)) {
            return waitDecision(
                "تم رفض الشمعة الجارية: موقعها الأفقي لا يتصل بإيقاع الشموع المغلقة؛ قد تكون شمعة مفقودة أو قراءة الرسم غير مستقرة.",
                count,
                "تسلسل الشموع غير متصل"
            )
        }

        val screenHistory = mapClosedBarsToQuotexMinutes(closed, quotexNowMillis)
            ?: return waitDecision(
                "تعذّرت محاذاة شموع M1 مع ساعة Quotex UTC أو كُشفت فجوة في مواقع الشموع؛ لا يتم اختراع طوابع زمنية لشموع مفقودة.",
                count,
                "مزامنة توقيت M4 غير مكتملة"
            )

        val base = diagnosticBase.copy(closedCandles = count)
        val m4 = FourMinuteTrendEntryEngine.evaluate(
            history = screenHistory,
            formingCandle = formingCandle,
            diagnosticBase = base
        )
        if (m4.signal !in setOf("UP", "DOWN") ||
            m4.strengthScore < MIN_M4_CONTEXT_SCORE
        ) {
            return waitDecision(
                "تحليل الأربع دقائق لم يثبت اتجاهاً واضحاً بدرجة كافية؛ " +
                    "اتجاه M4=" + m4.signal + "، الدرجة=" + m4.strengthScore +
                    "/100. تستمر المراقبة دون فرض اتجاه للدقيقة التالية.",
                count,
                m4.marketRegime,
                m4.strategyConsensus
            ).copy(
                rsi = base.rsi,
                macdLine = base.macdLine,
                macdSignal = base.macdSignal,
                macdHistogram = base.macdHistogram,
                volatilityRatio = base.volatilityRatio
            )
        }

        val analysisBars = closed + formingCandle
        val marketContext = AdvancedMarketAnalytics.evaluate(analysisBars)
        // Pivots, CHoCH and failed-break decisions are based on completed candles only.
        val closedStructure = MarketStructure.evaluate(closed)
        val falseBreakoutAssessment = M1SequenceStructureAnalyzer.falseBreakoutFilter(closed)
        val matrix = M1AdvancedStrategyMatrix.evaluate(analysisBars)
        if (matrix.regime == M1AdvancedStrategyMatrix.Regime.HIGH_VOLATILITY) {
            return waitDecision(
                "تم حجب الدخول مؤقتاً: التذبذب الحالي أعلى بكثير من خطه المرجعي؛ قد تكون حركة M1 غير مستقرة.",
                count,
                matrix.regime.label,
                "نسبة ATR القصير/المرجعي=" + String.format(java.util.Locale.US, "%.2f", matrix.atrRatio) +
                    "؛ لا تُفعّل استراتيجيات الاتجاه أو الارتداد أثناء الاندفاع غير الطبيعي."
            )
        }

        // Two independent classifiers inspect the same price series. If one sees
        // a mature trend while the other sees a range (or vice versa), directional
        // candidates are not mixed until the disagreement resolves.
        val contextRegime = normalizeContextRegime(marketContext.regime)
        if (hasMaterialRegimeConflict(matrix.regime, contextRegime, marketContext.fusedStrength)) {
            return waitDecision(
                "تم تعليق الإشارة: تصنيف حالة السوق غير متفق بين محرك M1 الأساسي والتحليل المستقل.",
                count,
                matrix.regime.label,
                "تصنيف المصفوفة=" + matrix.regime.label +
                    "؛ تصنيف التحليل المستقل=" + marketContext.regime +
                    "؛ قوة اختلاف التصنيف=" + (marketContext.fusedStrength * 100.0).roundToInt() +
                    "/100. يلزم استقرار التصنيف قبل اختيار الاستراتيجية."
            )
        }
        // Treat independent directional context as a hard safety gate, not another vote.
        if (hasStrongDirectionConflict(
                marketContext.fusedDirection, m4.signal, marketContext.fusedStrength, 0.78
            )
        ) {
            return waitDecision(
                "تم حجب الإشارة: التحليل المستقل للسوق يدعم الاتجاه المعاكس بقوة.",
                count,
                matrix.regime.label,
                "M4=" + m4.signal + "؛ Advanced Market Analytics=" +
                    marketContext.fusedDirection + "؛ قوة الاتجاه المعاكس=" +
                    (marketContext.fusedStrength * 100.0).roundToInt() + "/100."
            )
        }
        if (hasStrongDirectionConflict(
                closedStructure.direction, m4.signal, abs(closedStructure.score), 0.68
            )
        ) {
            return waitDecision(
                "تم حجب الإشارة: بنية القمم والقيعان المؤكدة على شموع M1 المغلقة تعارض اتجاه M4.",
                count,
                matrix.regime.label,
                "M4=" + m4.signal + "؛ اتجاه البنية المغلقة=" + closedStructure.direction +
                    "؛ قوة البنية=" + (abs(closedStructure.score) * 100.0).roundToInt() + "/100."
            )
        }

        val triggerAssessment = CandleTriggerAnalyzer.evaluate(
            history = closed,
            trigger = formingCandle,
            direction = m4.signal,
            regime = matrix.regime
        )
        if (!triggerAssessment.accepted) {
            return waitDecision(
                "لم تجتز شمعة الدخول بوابة جودة الشموع: " + triggerAssessment.reason,
                count,
                matrix.regime.label,
                "تم تحديد نظام السوق أولاً؛ لا تُفعّل استراتيجية لا يلائمها شكل الشمعة أو موضع إغلاقها."
            ).copy(
                rsi = base.rsi,
                macdLine = base.macdLine,
                macdSignal = base.macdSignal,
                macdHistogram = base.macdHistogram,
                volatilityRatio = matrix.atrRatio
            )
        }

        val candidates = mutableListOf<Candidate>()

        // A continuation setup is eligible only in a classified trend regime.
        val trendContinuationVote = if (matrix.regime == M1AdvancedStrategyMatrix.Regime.TREND) {
            M1SequenceStructureAnalyzer.trendContinuation(closed, formingCandle, m4.signal)
        } else null
        trendContinuationVote?.let { vote ->
            val sign = if (vote.direction == "UP") 1.0 else -1.0
            val decision = base.copy(
                signal = vote.direction, strengthScore = vote.score,
                strategyName = vote.name, reason = vote.reason,
                directionBias = vote.direction, trendFeature = sign * 0.78,
                momentumFeature = sign * 0.64, priceActionFeature = sign * 0.72,
                secondaryFeature = sign * 0.52, marketRegime = matrix.regime.label
            )
            addDecisionCandidate(candidates, decision, vote.name, MIN_SCORE,
                "TREND_STRUCTURE", matrix.regime.key)
        }

        // Candle-sequence confirmation is used in directional/transitional
        // conditions, not in the middle of a range or during abnormal volatility.
        val sequenceVote = if (matrix.regime in setOf(
                M1AdvancedStrategyMatrix.Regime.TREND,
                M1AdvancedStrategyMatrix.Regime.TRANSITION,
                M1AdvancedStrategyMatrix.Regime.COMPRESSION
            )
        ) M1SequenceStructureAnalyzer.candleSequence(closed, formingCandle, m4.signal) else null
        sequenceVote?.let { vote ->
            val sign = if (vote.direction == "UP") 1.0 else -1.0
            val decision = base.copy(
                signal = vote.direction, strengthScore = vote.score,
                strategyName = vote.name, reason = vote.reason,
                directionBias = vote.direction, trendFeature = sign * 0.62,
                momentumFeature = sign * 0.58, priceActionFeature = sign * 0.82,
                secondaryFeature = sign * 0.48, marketRegime = matrix.regime.label
            )
            addDecisionCandidate(candidates, decision, vote.name, MIN_SCORE,
                "CANDLE_SEQUENCE", matrix.regime.key)
        }

        // CHoCH is a structure-shift candidate computed from closed M1 bars.
        // If it points against M4, it remains an opposing vote and can block entry.
        val chochVote = if (matrix.regime !in setOf(
                M1AdvancedStrategyMatrix.Regime.HIGH_VOLATILITY,
                M1AdvancedStrategyMatrix.Regime.INSUFFICIENT
            )
        ) M1SequenceStructureAnalyzer.changeOfCharacter(closed) else null
        chochVote?.let { vote ->
            val sign = if (vote.direction == "UP") 1.0 else -1.0
            val decision = base.copy(
                signal = vote.direction, strengthScore = vote.score,
                strategyName = vote.name, reason = vote.reason,
                directionBias = vote.direction, trendFeature = sign * 0.58,
                momentumFeature = sign * 0.60, priceActionFeature = sign * 0.84,
                secondaryFeature = sign * 0.42, marketRegime = matrix.regime.label
            )
            addDecisionCandidate(candidates, decision, vote.name, MIN_SCORE,
                "STRUCTURE_SHIFT", matrix.regime.key)
        }

        // A failed-break reversal is a RANGE/TRANSITION tool. It shares the
        // existing price-level reversal evidence family to prevent double-counting
        // with liquidity sweeps and swing-rejection strategies.
        if (falseBreakoutAssessment != null &&
            falseBreakoutAssessment.score >= MIN_SCORE &&
            falseBreakoutAssessment.direction == m4.signal &&
            matrix.regime in setOf(
                M1AdvancedStrategyMatrix.Regime.RANGE,
                M1AdvancedStrategyMatrix.Regime.TRANSITION
            )
        ) {
            val vote = falseBreakoutAssessment
            val sign = if (vote.direction == "UP") 1.0 else -1.0
            val decision = base.copy(
                signal = vote.direction, strengthScore = vote.score,
                strategyName = "False Breakout Filter", reason = vote.reason,
                directionBias = vote.direction, trendFeature = sign * 0.50,
                momentumFeature = sign * 0.55, priceActionFeature = sign * 0.86,
                secondaryFeature = sign * 0.42, marketRegime = matrix.regime.label,
                falseBreakout = vote.label
            )
            addDecisionCandidate(candidates, decision, "False Breakout Filter", MIN_SCORE,
                "LEVEL_REVERSAL", matrix.regime.key)
        }

        // Current adaptive router: Alligator, Bollinger/RSI/Stochastic,
        // Donchian/ATR, squeeze breakout and EMA/MACD momentum.
        val adaptive = AdaptiveM1Strategy.evaluate(
            visibleClosedCandles = closed,
            formingCandle = formingCandle,
            diagnosticBase = base
        )
        addDecisionCandidate(candidates, adaptive, "Adaptive M1 · خمس عائلات", MIN_SCORE,
            "ADAPTIVE_BLEND", matrix.regime.key)

        // Alligator is a continuation engine: do not count it in range,
        // compression or transition regimes where its assumptions do not fit.
        if (matrix.regime == M1AdvancedStrategyMatrix.Regime.TREND) {
            val legacyAlligator = M1AlligatorStrategy.evaluate(
                visibleClosedCandles = closed,
                diagnosticBase = base,
                learnedWeights = learnedWeights,
                formingCandle = formingCandle
            )
            addDecisionCandidate(
                candidates, legacyAlligator, "Legacy M1 Alligator + AO", MIN_SCORE,
                "TREND_STRUCTURE", matrix.regime.key
            )
        }

        // Preserve the live-path Donchian engine and its learned weights inside
        // the complete regime-aware router. It shares the BREAKOUT evidence
        // family with related channel/expansion methods, so it cannot inflate
        // independent confirmation by repeating the same underlying evidence.
        if (matrix.regime != M1AdvancedStrategyMatrix.Regime.RANGE) {
            val donchian = DonchianContinuation.evaluate(
                closed, formingCandle, base, donchianWeights
            )
            addDecisionCandidate(
                candidates, donchian, DonchianContinuation.NAME, MIN_SCORE,
                "BREAKOUT_STRUCTURE", matrix.regime.key
            )
        }

        // Preserve the multi-horizon engine. It already includes the independent
        // regime-adaptive price-action vote, AdvancedMarketAnalytics and structure.
        val multiHorizon = StrategyEngine.evaluate(
            closes = analysisBars.map { it.close },
            candles = analysisBars
        )
        if (multiHorizon.signal in setOf("UP", "DOWN") &&
            multiHorizon.strengthScore >= MIN_SCORE
        ) {
            val decision = base.copy(
                signal = multiHorizon.signal,
                strengthScore = multiHorizon.strengthScore,
                strategyName = multiHorizon.strategyName,
                reason = multiHorizon.reason,
                directionBias = multiHorizon.signal,
                trendFeature = multiHorizon.trendFeature,
                momentumFeature = multiHorizon.momentumFeature,
                priceActionFeature = multiHorizon.priceActionFeature,
                secondaryFeature = multiHorizon.secondaryFeature,
                marketRegime = multiHorizon.marketRegime,
                supportLevel = multiHorizon.supportLevel,
                resistanceLevel = multiHorizon.resistanceLevel,
                supportZoneLow = multiHorizon.supportZoneLow,
                supportZoneHigh = multiHorizon.supportZoneHigh,
                resistanceZoneLow = multiHorizon.resistanceZoneLow,
                resistanceZoneHigh = multiHorizon.resistanceZoneHigh,
                falseBreakout = multiHorizon.falseBreakout,
                strategyConsensus = multiHorizon.strategyConsensus,
                volatilityRatio = multiHorizon.volatilityRatio,
                modelPrediction = multiHorizon.modelPrediction
            )
            addDecisionCandidate(candidates, decision, "M1 Multi-Horizon + PA", MIN_SCORE,
                "MARKET_STRUCTURE", matrix.regime.key)
        }

        // Added specialist families, all constrained to the M4 direction.
        M1SpecialistStrategyLibrary.evaluate(
            closed = closed,
            forming = formingCandle,
            requiredDirection = m4.signal
        ).filter { specialistApplicable(it.name, matrix.regime) }.forEach { vote ->
            val sign = if (vote.direction == "UP") 1.0 else -1.0
            val decision = base.copy(
                signal = vote.direction,
                strengthScore = vote.score,
                strategyName = vote.name,
                reason = vote.reason,
                directionBias = vote.direction,
                trendFeature = sign * 0.72,
                momentumFeature = sign * 0.66,
                priceActionFeature = sign * 0.70,
                secondaryFeature = sign * 0.58,
                marketRegime = m4.marketRegime
            )
            addDecisionCandidate(
                candidates, decision, vote.name, MIN_SCORE,
                specialistEvidenceGroup(vote.name), matrix.regime.key
            )
        }

        // Twenty additional strategies are evaluated only in the market regime
        // they were designed for. They can challenge M4, but irrelevant regimes
        // do not vote against the current setup.
        matrix.votes.forEach { vote ->
            val sign = if (vote.direction == "UP") 1.0 else -1.0
            val decision = base.copy(
                signal = vote.direction,
                strengthScore = vote.score,
                strategyName = vote.name,
                reason = vote.reason,
                directionBias = vote.direction,
                trendFeature = sign * 0.70,
                momentumFeature = sign * 0.68,
                priceActionFeature = sign * 0.72,
                secondaryFeature = sign * 0.60,
                marketRegime = matrix.regime.label
            )
            addDecisionCandidate(
                candidates, decision, vote.name, MIN_SCORE,
                vote.evidenceGroup, matrix.regime.key
            )
        }

        // Broad market analytics remain a composite diagnostic, not a separate
        // independent vote. Conflicting independent families are arbitrated below.
        if ((marketContext.fusedDirection == "UP" || marketContext.fusedDirection == "DOWN") &&
            marketContext.fusedStrength >= 0.68
        ) {
            val sign = if (marketContext.fusedDirection == "UP") 1.0 else -1.0
            val contextScore = (74.0 + marketContext.fusedStrength * 22.0).roundToInt().coerceIn(76, 96)
            val contextDecision = base.copy(
                signal = marketContext.fusedDirection!!,
                strengthScore = contextScore,
                strategyName = "Advanced Market Analytics",
                reason = marketContext.voteSummary,
                directionBias = marketContext.fusedDirection!!,
                trendFeature = sign * marketContext.fusedStrength,
                momentumFeature = sign * marketContext.fusedStrength,
                marketRegime = matrix.regime.label
            )
            addDecisionCandidate(
                candidates, contextDecision, "Advanced Market Analytics", MIN_SCORE,
                "MARKET_STRUCTURE", matrix.regime.key
            )
        }

        // Only a completed M1 candle can confirm a failed breakout. The still-forming
        // candle is deliberately excluded from this reversal veto.
        val falseBreakout = falseBreakoutAssessment
        if (falseBreakout != null &&
            falseBreakout.score >= 78 &&
            falseBreakout.direction != m4.signal
        ) {
            return waitDecision(
                "تم حجب الإشارة: فلتر الاختراق الكاذب على شمعة M1 مغلقة يعارض اتجاه M4: " +
                    falseBreakout.label,
                count,
                m4.marketRegime,
                "M4=" + m4.signal + "؛ اتجاه الاختراق الفاشل=" +
                    falseBreakout.direction + "؛ قوة الدليل=" + falseBreakout.score +
                    "/100؛ لا تُحتسب الشمعة الجارية كتأكيد."
            )
        }
        val regimeCandidates = candidates.filter { it.regime == matrix.regime.key }
            .distinctBy { it.name }
        val alignedRaw = regimeCandidates.filter { it.direction == m4.signal }
        val opposingRaw = regimeCandidates.filter { it.direction != m4.signal }

        // Keep composite engines for ranking/diagnostics, but never let a
        // composite count as an independent confirmation of its own components.
        val aligned = alignedRaw.filterNot { isCompositeEvidence(it.evidenceGroup) }
            .groupBy { canonicalEvidenceFamily(it.evidenceGroup) }
            .map { (_, group) -> group.maxBy { it.score } }
            .sortedByDescending { it.score }
        val opposingGroups = opposingRaw
            .filter { it.score >= MIN_SCORE && !isCompositeEvidence(it.evidenceGroup) }
            .groupBy { canonicalEvidenceFamily(it.evidenceGroup) }
            .mapValues { (_, group) -> group.maxBy { it.score } }
        val opposingMean = opposingGroups.values.map { it.score }.average().let {
            if (it.isFinite()) it else 0.0
        }

        // A strong opposing family in this same regime is enough to block.
        // Correlated variants are collapsed into one family before this decision.
        if (hasIndependentOpposingConflict(opposingRaw)) {
            return waitDecision(
                "تم حجب الصفقة بسبب تعارض حقيقي: عائلة أدلة مستقلة قوية في نظام السوق الحالي تؤيد الاتجاه المعاكس.",
                count,
                matrix.regime.label,
                "M4=" + m4.signal + "؛ مجموعات التأييد=" + aligned.size +
                    "؛ مجموعات المعارضة القوية=" + opposingGroups.size +
                    "؛ متوسط المعارضة=" + opposingMean.roundToInt() + "/100."
            )
        }
        if (aligned.size < MIN_MATCHING_STRATEGIES) {
            return waitDecision(
                "اتجاه M4 هو " + m4.signal + "، لكن عدد استراتيجيات M1 المؤيدة " +
                    aligned.size + "/" + MIN_MATCHING_STRATEGIES +
                    ". ينتظر الموجّه تأكيد استراتيجية ثانية مستقلة.",
                count,
                m4.marketRegime,
                "M4=" + m4.signal + " بدرجة " + m4.strengthScore +
                    "؛ مجموعات الأدلة المستقلة المؤيدة=" + aligned.size +
                    "؛ نظام السوق=" + matrix.regime.label +
                    "؛ استراتيجيات M1 الجديدة=" + M1AdvancedStrategyMatrix.STRATEGY_COUNT
            )
        }

        val ranked = aligned.sortedByDescending { it.score }
        val selected = ranked.first()
        val meanM1 = aligned.map { it.score }.average()
        val extraAgreement = ((aligned.size - MIN_MATCHING_STRATEGIES) * 1.5)
            .coerceIn(0.0, 4.0)
        val conflictPenalty = when {
            opposingGroups.size >= 1 -> (2 + opposingGroups.size * 2).coerceAtMost(7)
            else -> 0
        }
        val consensusScore = (
            meanM1 * 0.66 + m4.strengthScore * 0.25 +
                triggerAssessment.score * 0.09 + extraAgreement - conflictPenalty
        ).roundToInt().coerceIn(0, 100)

        if (consensusScore < MIN_SCORE) {
            return waitDecision(
                "توافق M4/M1 بلغ " + consensusScore + "/100، وهو أقل من حد الدخول " +
                    MIN_SCORE + "/100؛ لن يتم تخفيض العتبة لإجبار إشارة.",
                count,
                m4.marketRegime,
                "الأفضل: " + selected.name + "؛ المؤيدة=" + aligned.size +
                    "؛ متوسط M1=" + meanM1.roundToInt() +
                    "؛ درجة M4=" + m4.strengthScore
            )
        }

        val directionLabel = if (m4.signal == "UP") "صعود UP" else "هبوط DOWN"
        val names = ranked.joinToString(" + ") { it.name + " " + it.score + "/100" }
        return selected.decision.copy(
            signal = m4.signal,
            directionBias = directionLabel + " — سياق الأربع دقائق مؤيد",
            strengthScore = consensusScore,
            instantTrend = directionLabel + " — إشارة M1",
            overallTrend = m4.overallTrend,
            marketRegime = matrix.regime.label + " • " + m4.marketRegime,
            strategyName = "Adaptive · M1 Router · " + selected.name,
            strategyConsensus = "M4=" + m4.signal + " (" + m4.strengthScore +
                "/100؛ " + m4.marketRegime + ") | نظام M1=" + matrix.regime.label +
                " | تأكيد مستقل: " + names + " | مجموعات التأييد=" +
                aligned.size + " | مجموعات المعارضة القوية=" + opposingGroups.size +
                " | Trend Continuation=" + (trendContinuationVote?.score?.toString() ?: "—") +
                " | Candle Sequence=" + (sequenceVote?.score?.toString() ?: "—") +
                " | CHoCH=" + (chochVote?.direction ?: "—") +
                " | False Breakout=" + (falseBreakout?.direction ?: "—") +
                " | شمعة التأكيد=" + triggerAssessment.pattern +
                " (" + triggerAssessment.score + "/100)",
            reason = directionLabel + " — اختيرت «" + selected.name +
                "» لأنها ملائمة لنظام السوق الحالي ومتوافقة مع M4. " +
                "مجموعات الأدلة المستقلة المؤيدة: " + names +
                ". شمعة التأكيد: " + triggerAssessment.pattern +
                " بجودة " + triggerAssessment.score + "/100. عدد الاستراتيجيات الجديدة المفحوصة=" +
                M1AdvancedStrategyMatrix.STRATEGY_COUNT +
                "؛ تعارض أي عائلة مستقلة قوية يوقف الإشارة. " +
                "الدرجة النهائية " + consensusScore +
                "/100 توافق فني وليست احتمال ربح أو ضماناً.",
            falseBreakout = falseBreakout?.label,
            volatilityRatio = selected.decision.volatilityRatio,
            closedCandles = count
        )
    }

    /**
     * The newest completed candle is anchored to the last completed Quotex UTC
     * minute. Earlier visible candles are stepped back by one minute each, then
     * FourMinuteTrendEntryEngine groups them into UTC-aligned four-minute bars.
     */
    internal fun mapClosedBarsToQuotexMinutes(
        candles: List<VisualCandle>,
        quotexNowMillis: Long
    ): List<ScreenM1Candle>? {
        if (candles.isEmpty() || quotexNowMillis <= 0L || candles.any { !valid(it) }) return null
        val ordered = candles.sortedBy { it.x }
        if (ordered.zipWithNext().any { it.first.x >= it.second.x }) return null
        if (!hasConsistentHorizontalCadence(ordered)) return null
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

    /**
     * Screen extraction can miss a candle when an overlay or colour artefact
     * hides it. Reject irregular x-spacing rather than assigning consecutive
     * one-minute timestamps to candles that may actually be two minutes apart.
     */
    internal fun hasConsistentHorizontalCadence(candles: List<VisualCandle>): Boolean {
        if (candles.size < 4) return false
        val gaps = candles.zipWithNext { a, b -> b.x - a.x }
        if (gaps.any { it <= 0 }) return false
        val sorted = gaps.sorted()
        val typical = sorted[sorted.size / 2].toDouble()
        if (!typical.isFinite() || typical <= 0.0) return false
        return gaps.all { gap ->
            gap >= typical * 0.35 && gap <= typical * 1.65
        }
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
        if (!typical.isFinite() || typical <= 0.0 || formingGap <= 0) return false
        return formingGap >= typical * 0.35 && formingGap <= typical * 1.65
    }

    /**
     * Collapse strategy labels which are driven by substantially the same
     * underlying evidence. This prevents several MACD/ROC/band variants from
     * manufacturing a false multi-strategy consensus.
     */
    internal fun canonicalEvidenceFamily(evidenceGroup: String): String =
        when (evidenceGroup.trim().uppercase()) {
            "ADAPTIVE_BLEND", "MARKET_STRUCTURE", "COMPOSITE" -> "COMPOSITE"
            "MOMENTUM", "TREND_MOMENTUM", "MACD", "ROC", "ROC_ACCELERATION" -> "MOMENTUM"
            "BREAKOUT_STRUCTURE", "VOLATILITY_EXPANSION", "RANGE_COMPRESSION",
            "BREAKOUT", "DONCHIAN_BREAKOUT", "KELTNER_EXPANSION", "ATR_EXPANSION", "NR7" -> "BREAKOUT"
            "CANDLE_SEQUENCE", "SEQUENCE_PRICE_ACTION", "CANDLE_REVERSAL", "ENGULFING" -> "CANDLE_ACTION"
            "STRUCTURE_SHIFT", "CHOCH", "CHANGE_OF_CHARACTER" -> "STRUCTURE_SHIFT"
            "FALSE_BREAKOUT", "FAILED_BREAKOUT" -> "LEVEL_REVERSAL"
            "OSCILLATOR_EXTREME", "MEAN_REVERSION", "OSCILLATOR", "RSI",
            "STOCHASTIC", "CCI", "WILLIAMS" -> "MEAN_REVERSION"
            "PRICE_LEVEL_REVERSAL", "LIQUIDITY_STRUCTURE", "SWING_STRUCTURE",
            "FIBONACCI", "SUPPORT_RESISTANCE", "LEVEL_REVERSAL" -> "LEVEL_REVERSAL"
            "TREND_STRUCTURE", "EMA_STRUCTURE", "ALLIGATOR" -> "TREND_STRUCTURE"
            "TREND_STRENGTH", "DMI", "ADX" -> "TREND_STRENGTH"
            "TREND_VOLATILITY", "SUPERTREND", "SAR" -> "TREND_VOLATILITY"
            else -> evidenceGroup.trim().uppercase()
        }

    internal fun isCompositeEvidence(evidenceGroup: String): Boolean =
        canonicalEvidenceFamily(evidenceGroup) == "COMPOSITE"

    internal fun falseBreakoutDirection(label: String?): String? = when {
        label.isNullOrBlank() -> null
        label.contains("اختراق صاعد") -> "DOWN"
        label.contains("اختراق هابط") -> "UP"
        else -> null
    }

    internal fun normalizeContextRegime(label: String): M1AdvancedStrategyMatrix.Regime? =
        when {
            label.contains("تقلب مرتفع") -> M1AdvancedStrategyMatrix.Regime.HIGH_VOLATILITY
            label.contains("انضغاط") || label.contains("تقلب منخفض") ->
                M1AdvancedStrategyMatrix.Regime.COMPRESSION
            label.contains("اتجاه") -> M1AdvancedStrategyMatrix.Regime.TREND
            label.contains("عرضي") -> M1AdvancedStrategyMatrix.Regime.RANGE
            label.contains("انتقالي") -> M1AdvancedStrategyMatrix.Regime.TRANSITION
            else -> null
        }

    internal fun hasMaterialRegimeConflict(
        matrixRegime: M1AdvancedStrategyMatrix.Regime,
        contextRegime: M1AdvancedStrategyMatrix.Regime?,
        contextStrength: Double
    ): Boolean {
        if (contextRegime == null) return false
        if (contextRegime == M1AdvancedStrategyMatrix.Regime.HIGH_VOLATILITY) return true
        if (!contextStrength.isFinite() || contextStrength < 0.72) return false
        if (matrixRegime == contextRegime ||
            matrixRegime == M1AdvancedStrategyMatrix.Regime.TRANSITION ||
            contextRegime == M1AdvancedStrategyMatrix.Regime.TRANSITION
        ) return false
        return matrixRegime in setOf(
            M1AdvancedStrategyMatrix.Regime.TREND,
            M1AdvancedStrategyMatrix.Regime.RANGE,
            M1AdvancedStrategyMatrix.Regime.COMPRESSION
        ) && contextRegime in setOf(
            M1AdvancedStrategyMatrix.Regime.TREND,
            M1AdvancedStrategyMatrix.Regime.RANGE,
            M1AdvancedStrategyMatrix.Regime.COMPRESSION
        )
    }

    internal fun hasStrongDirectionConflict(
        contextDirection: String?,
        requiredDirection: String,
        strength: Double,
        minimumStrength: Double
    ): Boolean =
        contextDirection in setOf("UP", "DOWN") &&
            contextDirection != requiredDirection &&
            strength.isFinite() && strength >= minimumStrength

    internal fun hasIndependentOpposingConflict(candidates: List<Candidate>): Boolean {
        val independent = candidates
            .filter { it.score >= MIN_SCORE && !isCompositeEvidence(it.evidenceGroup) }
            .groupBy { canonicalEvidenceFamily(it.evidenceGroup) }
            .map { (_, group) -> group.maxBy { it.score }.score }
        // Any strong independent opposing evidence family blocks the setup.
        // Correlated variants were collapsed above, so one group cannot be multiplied.
        return independent.isNotEmpty()
    }

    private fun addDecisionCandidate(
        output: MutableList<Candidate>,
        decision: IndicatorDecision,
        name: String,
        minimum: Int,
        evidenceGroup: String = name,
        regime: String = "ALL"
    ) {
        if (decision.signal !in setOf("UP", "DOWN") || decision.strengthScore < minimum) return
        output.add(
            Candidate(
                direction = decision.signal,
                score = decision.strengthScore.coerceIn(0, 100),
                name = name,
                reason = decision.reason,
                decision = decision,
                evidenceGroup = evidenceGroup,
                regime = regime
            )
        )
    }

    private fun specialistApplicable(
        name: String,
        regime: M1AdvancedStrategyMatrix.Regime
    ): Boolean = when (name) {
        "Keltner EMA Pullback", "Parabolic SAR", "Ichimoku Cloud" ->
            regime == M1AdvancedStrategyMatrix.Regime.TREND
        "Fibonacci Retracement" ->
            regime == M1AdvancedStrategyMatrix.Regime.TREND ||
                regime == M1AdvancedStrategyMatrix.Regime.TRANSITION
        "Engulfing at S/R" ->
            regime == M1AdvancedStrategyMatrix.Regime.RANGE ||
                regime == M1AdvancedStrategyMatrix.Regime.TRANSITION
        "Inside-Bar Expansion" ->
            regime == M1AdvancedStrategyMatrix.Regime.COMPRESSION ||
                regime == M1AdvancedStrategyMatrix.Regime.TRANSITION
        else -> false
    }

    private fun specialistEvidenceGroup(name: String): String = when (name) {
        "Keltner EMA Pullback", "Ichimoku Cloud" -> "TREND_STRUCTURE"
        "Parabolic SAR" -> "TREND_VOLATILITY"
        "Fibonacci Retracement" -> "SWING_STRUCTURE"
        "Engulfing at S/R" -> "CANDLE_REVERSAL"
        "Inside-Bar Expansion" -> "RANGE_COMPRESSION"
        else -> "SPECIALIST_" + name
    }

    private fun valid(c: VisualCandle): Boolean =
        c.open.isFinite() && c.high.isFinite() && c.low.isFinite() && c.close.isFinite() &&
            c.high > c.low && c.high >= max(c.open, c.close) && c.low <= min(c.open, c.close)
}

/** Additional M1 setups. They provide candidates, never a stand-alone guarantee. */
private object M1SpecialistStrategyLibrary {
    data class Vote(
        val direction: String,
        val score: Int,
        val name: String,
        val reason: String
    )

    val FAMILY_NAMES = listOf(
        "Keltner EMA Pullback",
        "Fibonacci Retracement",
        "Parabolic SAR",
        "Engulfing at S/R",
        "Inside-Bar Expansion",
        "Ichimoku Cloud"
    )

    fun evaluate(
        closed: List<VisualCandle>,
        forming: VisualCandle?,
        requiredDirection: String
    ): List<Vote> {
        val all = if (forming != null) closed + forming else closed
        if (all.size < 25) return emptyList()
        val history = all.dropLast(1)
        val trigger = all.last()
        val votes = mutableListOf<Vote>()
        keltnerPullback(history, trigger, requiredDirection)?.let(votes::add)
        fibonacciContinuation(history, trigger, requiredDirection)?.let(votes::add)
        parabolicSarContinuation(all, requiredDirection)?.let(votes::add)
        engulfingAtLevel(history, trigger, requiredDirection)?.let(votes::add)
        insideBarExpansion(history, trigger, requiredDirection)?.let(votes::add)
        ichimokuContinuation(history, trigger, requiredDirection)?.let(votes::add)
        return votes
    }

    private fun keltnerPullback(
        history: List<VisualCandle>,
        trigger: VisualCandle,
        direction: String
    ): Vote? {
        if (history.size < 24) return null
        val closes = history.map { it.close }
        val e9 = ema(closes, 9)
        val e20 = ema(closes, 20)
        val atr = atr(history + trigger)
        if (atr <= 0.0) return null
        val slope = e20.last() - e20[(e20.lastIndex - 4).coerceAtLeast(0)]
        val upTrend = e9.last() > e20.last() && slope > atr * 0.025
        val downTrend = e9.last() < e20.last() && slope < -atr * 0.025
        val touchedMid = history.takeLast(5).any {
            it.low <= e20.last() + atr * 0.38 && it.high >= e20.last() - atr * 0.38
        }
        val body = bodyRatio(trigger)
        val closePos = closePosition(trigger)
        val up = direction == "UP" && upTrend && touchedMid &&
            trigger.close > trigger.open && trigger.close > e9.last() &&
            body >= 0.28 && closePos >= 0.64
        val down = direction == "DOWN" && downTrend && touchedMid &&
            trigger.close < trigger.open && trigger.close < e9.last() &&
            body >= 0.28 && closePos <= 0.36
        if (!up && !down) return null
        val quality = if (up) closePos else 1.0 - closePos
        val score = (82 + body * 7.0 + quality * 6.0 +
            (abs(slope) / atr).coerceIn(0.0, 1.0) * 4.0).roundToInt().coerceIn(82, 96)
        return Vote(
            direction, score, "Keltner EMA Pullback",
            "ارتداد إلى مركز قناة Keltner/EMA20 مع استئناف EMA9/20 وميل الاتجاه، وإغلاق M1 قوي."
        )
    }

    private fun fibonacciContinuation(
        history: List<VisualCandle>,
        trigger: VisualCandle,
        direction: String
    ): Vote? {
        val swing = history.takeLast(30)
        if (swing.size < 24) return null
        val highIndex = swing.indices.maxByOrNull { swing[it].high } ?: return null
        val lowIndex = swing.indices.minByOrNull { swing[it].low } ?: return null
        val swingHigh = swing[highIndex].high
        val swingLow = swing[lowIndex].low
        val range = swingHigh - swingLow
        val atr = atr(history + trigger)
        if (range <= atr * 2.0 || atr <= 0.0) return null
        val buffer = atr * 0.12
        val body = bodyRatio(trigger)
        val closePos = closePosition(trigger)

        val upZoneLow = swingHigh - range * 0.618
        val upZoneHigh = swingHigh - range * 0.382
        val downZoneLow = swingLow + range * 0.382
        val downZoneHigh = swingLow + range * 0.618
        val up = direction == "UP" && lowIndex < highIndex &&
            trigger.low <= upZoneHigh + buffer && trigger.low >= upZoneLow - buffer &&
            trigger.close > upZoneLow && trigger.close > trigger.open &&
            body >= 0.25 && closePos >= 0.62
        val down = direction == "DOWN" && highIndex < lowIndex &&
            trigger.high >= downZoneLow - buffer && trigger.high <= downZoneHigh + buffer &&
            trigger.close < downZoneHigh && trigger.close < trigger.open &&
            body >= 0.25 && closePos <= 0.38
        if (!up && !down) return null
        val quality = if (up) closePos else 1.0 - closePos
        val score = (82 + body * 8.0 + quality * 6.0 +
            (range / atr / 12.0).coerceIn(0.0, 1.0) * 3.0).roundToInt().coerceIn(82, 96)
        return Vote(
            direction, score, "Fibonacci Retracement",
            "ارتداد سعري من نطاق تصحيح 38.2–61.8% مع شمعة استئناف متوافقة مع M4."
        )
    }

    private data class SarPoint(val value: Double, val rising: Boolean)

    private fun parabolicSarContinuation(
        bars: List<VisualCandle>,
        direction: String
    ): Vote? {
        if (bars.size < 25) return null
        val series = sarSeries(bars)
        if (series.size < 3) return null
        val last = bars.last()
        val currentSar = series.last()
        val previousSar = series[series.lastIndex - 1]
        val closes = bars.dropLast(1).map { it.close }
        val e9 = ema(closes, 9).last()
        val e21 = ema(closes, 21).last()
        val up = direction == "UP" && currentSar.rising &&
            last.close > currentSar.value && previousSar.rising &&
            bars[bars.lastIndex - 1].close > previousSar.value && e9 > e21
        val down = direction == "DOWN" && !currentSar.rising &&
            last.close < currentSar.value && !previousSar.rising &&
            bars[bars.lastIndex - 1].close < previousSar.value && e9 < e21
        if (!up && !down) return null
        val distance = abs(last.close - currentSar.value) / atr(bars)
        val score = (82 + distance.coerceIn(0.0, 1.0) * 8.0 +
            (abs(e9 - e21) / atr(bars)).coerceIn(0.0, 1.0) * 6.0).roundToInt().coerceIn(82, 96)
        return Vote(
            direction, score, "Parabolic SAR",
            "اتجاه Parabolic SAR مستمر على الجهة الصحيحة من السعر ومتوافق مع EMA9/21 واتجاه M4."
        )
    }

    private fun sarSeries(bars: List<VisualCandle>): List<SarPoint> {
        if (bars.size < 2) return emptyList()
        var rising = bars[1].close >= bars[0].close
        var sar = if (rising) min(bars[0].low, bars[1].low) else max(bars[0].high, bars[1].high)
        var extreme = if (rising) max(bars[0].high, bars[1].high) else min(bars[0].low, bars[1].low)
        var acceleration = 0.02
        val output = mutableListOf(SarPoint(sar, rising), SarPoint(sar, rising))
        for (i in 2 until bars.size) {
            var nextSar = sar + acceleration * (extreme - sar)
            if (rising) {
                nextSar = min(nextSar, min(bars[i - 1].low, bars[i - 2].low))
                if (bars[i].low < nextSar) {
                    rising = false
                    nextSar = extreme
                    extreme = bars[i].low
                    acceleration = 0.02
                } else if (bars[i].high > extreme) {
                    extreme = bars[i].high
                    acceleration = (acceleration + 0.02).coerceAtMost(0.20)
                }
            } else {
                nextSar = max(nextSar, max(bars[i - 1].high, bars[i - 2].high))
                if (bars[i].high > nextSar) {
                    rising = true
                    nextSar = extreme
                    extreme = bars[i].high
                    acceleration = 0.02
                } else if (bars[i].low < extreme) {
                    extreme = bars[i].low
                    acceleration = (acceleration + 0.02).coerceAtMost(0.20)
                }
            }
            sar = nextSar
            output.add(SarPoint(sar, rising))
        }
        return output
    }

    private fun engulfingAtLevel(
        history: List<VisualCandle>,
        trigger: VisualCandle,
        direction: String
    ): Vote? {
        if (history.size < 16) return null
        val previous = history.last()
        val reference = history.dropLast(1).takeLast(14)
        val atr = atr(history + trigger)
        if (atr <= 0.0) return null
        val support = reference.minOf { it.low }
        val resistance = reference.maxOf { it.high }
        val bullishEngulfing = previous.close < previous.open &&
            trigger.close > trigger.open && trigger.open <= previous.close &&
            trigger.close >= previous.open && bodyRatio(trigger) >= 0.30
        val bearishEngulfing = previous.close > previous.open &&
            trigger.close < trigger.open && trigger.open >= previous.close &&
            trigger.close <= previous.open && bodyRatio(trigger) >= 0.30
        val up = direction == "UP" && bullishEngulfing &&
            (previous.low <= support + atr * 0.25 || trigger.low <= support + atr * 0.25) &&
            closePosition(trigger) >= 0.65
        val down = direction == "DOWN" && bearishEngulfing &&
            (previous.high >= resistance - atr * 0.25 || trigger.high >= resistance - atr * 0.25) &&
            closePosition(trigger) <= 0.35
        if (!up && !down) return null
        val quality = if (up) closePosition(trigger) else 1.0 - closePosition(trigger)
        val score = (82 + bodyRatio(trigger) * 8.0 + quality * 7.0).roundToInt().coerceIn(82, 96)
        return Vote(
            direction, score, "Engulfing at S/R",
            "نموذج ابتلاع سعري عند دعم/مقاومة حديثة مع إغلاق قوي في اتجاه الأربع دقائق."
        )
    }

    private fun insideBarExpansion(
        history: List<VisualCandle>,
        trigger: VisualCandle,
        direction: String
    ): Vote? {
        if (history.size < 3) return null
        val mother = history[history.lastIndex - 1]
        val inside = history.last()
        val insideConfirmed = inside.high <= mother.high && inside.low >= mother.low
        if (!insideConfirmed) return null
        val atr = atr(history + trigger)
        if (atr <= 0.0) return null
        val range = trigger.high - trigger.low
        val expansion = range / atr
        val up = direction == "UP" && trigger.close > mother.high &&
            trigger.close > trigger.open && bodyRatio(trigger) >= 0.32 &&
            closePosition(trigger) >= 0.68 && expansion >= 0.85
        val down = direction == "DOWN" && trigger.close < mother.low &&
            trigger.close < trigger.open && bodyRatio(trigger) >= 0.32 &&
            closePosition(trigger) <= 0.32 && expansion >= 0.85
        if (!up && !down) return null
        val location = if (up) closePosition(trigger) else 1.0 - closePosition(trigger)
        val score = (82 + bodyRatio(trigger) * 7.0 + location * 6.0 +
            expansion.coerceIn(0.0, 1.0) * 4.0).roundToInt().coerceIn(82, 96)
        return Vote(
            direction, score, "Inside-Bar Expansion",
            "انضغاط داخل شمعة أم ثم إغلاق اختراقي مع توسع المدى وتأكيد اتجاه M4."
        )
    }

    private fun ichimokuContinuation(
        history: List<VisualCandle>,
        trigger: VisualCandle,
        direction: String
    ): Vote? {
        if (history.size < 52) return null
        val tenkan = midpoint(history.takeLast(9))
        val kijun = midpoint(history.takeLast(26))
        val spanB = midpoint(history.takeLast(52))
        val spanA = (tenkan + kijun) / 2.0
        val cloudTop = max(spanA, spanB)
        val cloudBottom = min(spanA, spanB)
        val up = direction == "UP" && trigger.close > cloudTop &&
            tenkan > kijun && trigger.close > trigger.open
        val down = direction == "DOWN" && trigger.close < cloudBottom &&
            tenkan < kijun && trigger.close < trigger.open
        if (!up && !down) return null
        val atr = atr(history + trigger).coerceAtLeast(1e-8)
        val cloudDistance = if (up) (trigger.close - cloudTop) / atr else (cloudBottom - trigger.close) / atr
        val tkSpread = abs(tenkan - kijun) / atr
        val score = (82 + cloudDistance.coerceIn(0.0, 1.0) * 7.0 +
            tkSpread.coerceIn(0.0, 1.0) * 7.0 +
            bodyRatio(trigger) * 3.0).roundToInt().coerceIn(82, 96)
        return Vote(
            direction, score, "Ichimoku Cloud",
            "السعر خارج سحابة Ichimoku مع توافق Tenkan/Kijun وإغلاق متوافق مع اتجاه M4."
        )
    }

    private fun midpoint(bars: List<VisualCandle>): Double =
        (bars.maxOf { it.high } + bars.minOf { it.low }) / 2.0

    private fun ema(values: List<Double>, period: Int): List<Double> {
        if (values.isEmpty()) return emptyList()
        val alpha = 2.0 / (period + 1.0)
        val output = ArrayList<Double>(values.size)
        var value = values.first()
        output.add(value)
        for (i in 1 until values.size) {
            value = values[i] * alpha + value * (1.0 - alpha)
            output.add(value)
        }
        return output
    }

    private fun atr(bars: List<VisualCandle>): Double {
        if (bars.size < 2) return 0.0
        val ranges = (1 until bars.size).map { i ->
            max(
                bars[i].high - bars[i].low,
                max(
                    abs(bars[i].high - bars[i - 1].close),
                    abs(bars[i].low - bars[i - 1].close)
                )
            )
        }
        return ranges.takeLast(14).average().takeIf { it.isFinite() } ?: 0.0
    }

    private fun bodyRatio(c: VisualCandle): Double =
        (abs(c.close - c.open) / (c.high - c.low).coerceAtLeast(1e-8)).coerceIn(0.0, 1.0)

    private fun closePosition(c: VisualCandle): Double =
        ((c.close - c.low) / (c.high - c.low).coerceAtLeast(1e-8)).coerceIn(0.0, 1.0)
}

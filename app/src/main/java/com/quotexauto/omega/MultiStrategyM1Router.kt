package com.quotexauto.omega

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Multi-strategy M1 router.
 *
 * M4 is the directional context gate. The market classifier selects only the
 * strategies suited to the current regime; one qualified strategy may lead an
 * entry, while genuinely strong opposing evidence can still veto it. OHLC is
 * extracted from the visible chart image.
 */
object MultiStrategyM1Router {
    const val REQUIRED_CANDLES = 50
    const val MIN_SCORE = 72
    const val MIN_FINAL_SCORE = 70
    const val MIN_M4_CONTEXT_SCORE = 58
    const val MIN_MATCHING_STRATEGIES = 1
    const val OPPOSING_VETO_SCORE = 88
    const val ACTIVE_STRATEGY_COUNT = 5
    val ACTIVE_STRATEGY_NAMES = listOf(
        "Alligator Trend Continuation",
        "Trend Continuation + Candle Sequence",
        DonchianContinuation.NAME,
        "False Breakout Filter",
        "CHoCH Structure Shift"
    )
    const val STRATEGY_NAME = "M1 Five-Strategy Router"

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
        strategyConsensus = details +
            "\nالاستراتيجيات الخمس الفعالة: " + ACTIVE_STRATEGY_NAMES.joinToString(" • ")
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

        val analysisBars = closed + formingCandle
        val marketContext = AdvancedMarketAnalytics.evaluate(analysisBars)
        // Pivots, CHoCH and failed-break decisions use completed candles only.
        val closedStructure = MarketStructure.evaluate(closed)
        val falseBreakoutAssessment = M1SequenceStructureAnalyzer.falseBreakoutFilter(closed)
        val matrix = M1AdvancedStrategyMatrix.evaluate(analysisBars)
        val contextRegime = normalizeContextRegime(marketContext.regime)
        val routingRegime = resolveRoutingRegime(
            matrix.regime, contextRegime, marketContext.fusedStrength
        )

        if (routingRegime == M1AdvancedStrategyMatrix.Regime.HIGH_VOLATILITY ||
            routingRegime == M1AdvancedStrategyMatrix.Regime.INSUFFICIENT
        ) {
            return waitDecision(
                "تم تعليق الدخول بسبب تذبذب غير اعتيادي أو بيانات تصنيف غير مكتملة؛ لا تُفعّل الاستراتيجيات الخمس في ظروف غير مستقرة.",
                count,
                routingRegime.label,
                "ATR ratio M1=" + String.format(java.util.Locale.US, "%.2f", matrix.atrRatio) +
                    "؛ ATR ratio التحليل المستقل=" +
                    String.format(java.util.Locale.US, "%.2f", marketContext.volatilityRatio)
            )
        }

        val m4Direction = m4.signal.takeIf { it == "UP" || it == "DOWN" }
        val tradeDirection = resolveTradeDirection(
            m4Direction = m4Direction,
            m4Score = m4.strengthScore,
            marketDirection = marketContext.fusedDirection,
            marketStrength = marketContext.fusedStrength,
            structureDirection = closedStructure.direction,
            structureStrength = abs(closedStructure.score),
            falseBreakoutDirection = falseBreakoutAssessment?.direction,
            falseBreakoutScore = falseBreakoutAssessment?.score ?: 0,
            regime = routingRegime
        ) ?: return waitDecision(
            "لم يتكوّن اتجاه قابل للتداول بعد دمج سياق M4 وتحليل حالة السوق وبنية السعر؛ تستمر الاستراتيجيات الملائمة في الفحص.",
            count,
            routingRegime.label,
            "M4=" + (m4Direction ?: "محايد") + " (" + m4.strengthScore +
                "/100)؛ التحليل المستقل=" + (marketContext.fusedDirection ?: "محايد") +
                " (" + (marketContext.fusedStrength * 100.0).roundToInt() +
                "/100)؛ البنية=" + closedStructure.direction +
                " (" + (abs(closedStructure.score) * 100.0).roundToInt() + "/100)؛ " +
                (falseBreakoutAssessment?.label ?: "لا يوجد اختراق كاذب مؤكد")
        )

        val directionContextScore = listOf(
            if (m4Direction == tradeDirection) m4.strengthScore else 0,
            if (marketContext.fusedDirection == tradeDirection) {
                (marketContext.fusedStrength * 100.0).roundToInt()
            } else 0,
            if (closedStructure.direction == tradeDirection) {
                (abs(closedStructure.score) * 100.0).roundToInt()
            } else 0,
            if (falseBreakoutAssessment?.direction == tradeDirection) {
                falseBreakoutAssessment.score
            } else 0
        ).maxOrNull()?.coerceIn(0, 100) ?: 0

        // Classifier disagreement downgrades the regime to TRANSITION instead of
        // disabling all strategies; only a very strong opposing direction vetoes.
        if (hasStrongDirectionConflict(
                marketContext.fusedDirection, tradeDirection, marketContext.fusedStrength, 0.88
            )
        ) {
            return waitDecision(
                "تم حجب الإشارة: التحليل المستقل يدعم الاتجاه المعاكس بقوة شديدة.",
                count,
                routingRegime.label,
                "الاتجاه المختار=" + tradeDirection + "؛ Advanced Market Analytics=" +
                    marketContext.fusedDirection + "؛ قوة المعارضة=" +
                    (marketContext.fusedStrength * 100.0).roundToInt() + "/100."
            )
        }
        if (hasStrongDirectionConflict(
                closedStructure.direction, tradeDirection, abs(closedStructure.score), 0.90
            )
        ) {
            return waitDecision(
                "تم حجب الإشارة: بنية القمم والقيعان المغلقة تعارض الاتجاه المختار بقوة شديدة.",
                count,
                routingRegime.label,
                "الاتجاه المختار=" + tradeDirection + "؛ اتجاه البنية=" +
                    closedStructure.direction + "؛ قوة البنية=" +
                    (abs(closedStructure.score) * 100.0).roundToInt() + "/100."
            )
        }

        val triggerAssessment = CandleTriggerAnalyzer.evaluate(
            history = closed,
            trigger = formingCandle,
            direction = tradeDirection,
            regime = routingRegime
        )
        val triggerCloseAligned = if (tradeDirection == "UP") {
            formingCandle.close > formingCandle.open &&
                triggerAssessment.closePosition >= 0.52
        } else {
            formingCandle.close < formingCandle.open &&
                triggerAssessment.closePosition <= 0.48
        }
        val dangerousOpposingWick = if (tradeDirection == "UP") {
            triggerAssessment.upperWickRatio >= 0.62 &&
                triggerAssessment.closePosition < 0.52
        } else {
            triggerAssessment.lowerWickRatio >= 0.62 &&
                triggerAssessment.closePosition > 0.48
        }
        val softTriggerAccepted =
            routingRegime != M1AdvancedStrategyMatrix.Regime.RANGE &&
                triggerAssessment.score >= 62 &&
                triggerAssessment.bodyRatio >= 0.12 &&
                triggerAssessment.rangeAtr in 0.12..2.80 &&
                triggerCloseAligned && !dangerousOpposingWick
        if (!triggerAssessment.accepted && !softTriggerAccepted) {
            return waitDecision(
                "لم تجتز شمعة الدخول الحد الأدنى لتأكيد الاتجاه: " + triggerAssessment.reason,
                count,
                routingRegime.label,
                "لا يُشترط نموذج شموع واحد بعينه، لكن لا تُقبل شمعة ضعيفة أو ذات رفض سعري معاكس قوي."
            ).copy(
                rsi = base.rsi,
                macdLine = base.macdLine,
                macdSignal = base.macdSignal,
                macdHistogram = base.macdHistogram,
                volatilityRatio = matrix.atrRatio
            )
        }

        val candidates = mutableListOf<Candidate>()
        val strategyStates = mutableListOf<String>()

        // 1) Alligator: trend-only. Its evidence is correlated with EMA trend
        // continuation, so canonicalEvidenceFamily collapses both to one vote.
        var alligatorState = "غير مناسب لنظام السوق"
        if (routingRegime == M1AdvancedStrategyMatrix.Regime.TREND) {
            val alligator = M1AlligatorStrategy.evaluate(
                visibleClosedCandles = closed,
                diagnosticBase = base,
                learnedWeights = learnedWeights,
                formingCandle = formingCandle
            )
            addDecisionCandidate(
                candidates, alligator, "Alligator Trend Continuation", MIN_SCORE,
                "ALLIGATOR", routingRegime.key
            )
            alligatorState = if (alligator.signal in setOf("UP", "DOWN")) {
                alligator.signal + " " + alligator.strengthScore + "/100"
            } else "لا يوجد إعداد مكتمل"
        }
        strategyStates += "Alligator=" + alligatorState

        // 2) One continuation strategy: in a mature trend, EMA pullback
        // continuation and candle-sequence confirmation must agree. In
        // transition/compression, the sequence setup is the available variant.
        val trendContinuationVote =
            if (routingRegime == M1AdvancedStrategyMatrix.Regime.TREND) {
                M1SequenceStructureAnalyzer.trendContinuation(closed, formingCandle, tradeDirection)
            } else null
        val sequenceVote = if (routingRegime in setOf(
                M1AdvancedStrategyMatrix.Regime.TREND,
                M1AdvancedStrategyMatrix.Regime.TRANSITION,
                M1AdvancedStrategyMatrix.Regime.COMPRESSION
            )
        ) M1SequenceStructureAnalyzer.candleSequence(closed, formingCandle, tradeDirection) else null

        val continuationVote = when {
            trendContinuationVote != null && sequenceVote != null &&
                trendContinuationVote.direction == sequenceVote.direction -> {
                trendContinuationVote.copy(
                    score = ((trendContinuationVote.score + sequenceVote.score) / 2.0)
                        .roundToInt().coerceIn(MIN_SCORE, 96),
                    name = "Trend Continuation + Candle Sequence",
                    reason = trendContinuationVote.reason +
                        " يؤكد تسلسل الشموع الاتجاه نفسه؛ احتُسبا كاستراتيجية واحدة."
                )
            }
            trendContinuationVote != null && sequenceVote == null ->
                trendContinuationVote.copy(name = "Trend Continuation + Candle Sequence")
            trendContinuationVote == null && sequenceVote != null ->
                sequenceVote.copy(
                    name = "Trend Continuation + Candle Sequence",
                    reason = sequenceVote.reason +
                        " استُخدم تحليل التسلسل كدليل الاستمرار المتاح في هذا النظام."
                )
            else -> null
        }
        continuationVote?.let { vote ->
            val sign = if (vote.direction == "UP") 1.0 else -1.0
            val decision = base.copy(
                signal = vote.direction, strengthScore = vote.score,
                strategyName = "Trend Continuation + Candle Sequence", reason = vote.reason,
                directionBias = vote.direction, trendFeature = sign * 0.72,
                momentumFeature = sign * 0.64, priceActionFeature = sign * 0.82,
                secondaryFeature = sign * 0.50, marketRegime = routingRegime.label
            )
            addDecisionCandidate(
                candidates, decision, "Trend Continuation + Candle Sequence", MIN_SCORE,
                "TREND_STRUCTURE", routingRegime.key
            )
        }
        val continuationState = when {
            trendContinuationVote != null && sequenceVote != null &&
                trendContinuationVote.direction == sequenceVote.direction ->
                continuationVote!!.direction + " " + continuationVote.score + "/100"
            trendContinuationVote != null && sequenceVote != null ->
                "تعارض بين الاستمرار وتسلسل الشموع"
            trendContinuationVote != null && sequenceVote == null ->
                "استمرار الاتجاه " + trendContinuationVote.direction + "؛ لا توجد قراءة تسلسل مستقلة"
            sequenceVote != null ->
                sequenceVote.direction + " " + sequenceVote.score + "/100"
            routingRegime in setOf(
                M1AdvancedStrategyMatrix.Regime.TREND,
                M1AdvancedStrategyMatrix.Regime.TRANSITION,
                M1AdvancedStrategyMatrix.Regime.COMPRESSION
            ) -> "لا يوجد إعداد مكتمل"
            else -> "غير مناسب لنظام السوق"
        }
        strategyStates += "Trend+Sequence=" + continuationState

        // 3) Donchian: breakout family, excluded from a mature range.
        var donchianState = "غير مناسب للسوق العرضي"
        if (routingRegime != M1AdvancedStrategyMatrix.Regime.RANGE) {
            val donchian = DonchianContinuation.evaluate(
                closed, formingCandle, base, donchianWeights
            )
            addDecisionCandidate(
                candidates, donchian, DonchianContinuation.NAME, MIN_SCORE,
                "BREAKOUT_STRUCTURE", routingRegime.key
            )
            donchianState = if (donchian.signal in setOf("UP", "DOWN")) {
                donchian.signal + " " + donchian.strengthScore + "/100"
            } else "لا يوجد اختراق مؤكد"
        }
        strategyStates += "Donchian=" + donchianState

        // 4) False breakout: only a range/transition reversal setup.
        val falseBreakout = falseBreakoutAssessment
        val falseBreakoutApplicable = routingRegime in setOf(
            M1AdvancedStrategyMatrix.Regime.RANGE,
            M1AdvancedStrategyMatrix.Regime.TRANSITION
        )
        val falseBreakoutState = when {
            !falseBreakoutApplicable -> "غير مناسب لنظام السوق"
            falseBreakout == null -> "لا يوجد اختراق كاذب مؤكد"
            else -> falseBreakout.direction + " " + falseBreakout.score + "/100"
        }
        if (falseBreakoutApplicable && falseBreakout != null &&
            falseBreakout.score >= MIN_SCORE
        ) {
            val sign = if (falseBreakout.direction == "UP") 1.0 else -1.0
            val decision = base.copy(
                signal = falseBreakout.direction, strengthScore = falseBreakout.score,
                strategyName = "False Breakout Filter", reason = falseBreakout.reason,
                directionBias = falseBreakout.direction, trendFeature = sign * 0.50,
                momentumFeature = sign * 0.55, priceActionFeature = sign * 0.86,
                secondaryFeature = sign * 0.42, marketRegime = routingRegime.label,
                falseBreakout = falseBreakout.label
            )
            addDecisionCandidate(
                candidates, decision, "False Breakout Filter", MIN_SCORE,
                "LEVEL_REVERSAL", routingRegime.key
            )
        }
        strategyStates += "FalseBreakout=" + falseBreakoutState

        // 5) CHoCH: completed-candle structure-shift setup; a strong opposing
        // vote is preserved and blocks the entry during arbitration below.
        val chochVote = if (routingRegime !in setOf(
                M1AdvancedStrategyMatrix.Regime.HIGH_VOLATILITY,
                M1AdvancedStrategyMatrix.Regime.INSUFFICIENT
            )
        ) M1SequenceStructureAnalyzer.changeOfCharacter(closed) else null
        chochVote?.let { vote ->
            val sign = if (vote.direction == "UP") 1.0 else -1.0
            val decision = base.copy(
                signal = vote.direction, strengthScore = vote.score,
                strategyName = "CHoCH Structure Shift", reason = vote.reason,
                directionBias = vote.direction, trendFeature = sign * 0.58,
                momentumFeature = sign * 0.60, priceActionFeature = sign * 0.84,
                secondaryFeature = sign * 0.42, marketRegime = routingRegime.label
            )
            addDecisionCandidate(
                candidates, decision, "CHoCH Structure Shift", MIN_SCORE,
                "STRUCTURE_SHIFT", routingRegime.key
            )
        }
        strategyStates += "CHoCH=" + (
            chochVote?.let { it.direction + " " + it.score + "/100" } ?: "لا يوجد تحول بنيوي مؤكد"
        )
        val fiveStrategyStatus = strategyStates.joinToString(" | ")

        // Only a completed M1 candle can confirm a failed breakout. The still-forming
        // candle is deliberately excluded from this reversal veto.
        if (falseBreakoutApplicable && falseBreakout != null &&
            falseBreakout.score >= OPPOSING_VETO_SCORE &&
            falseBreakout.direction != tradeDirection
        ) {
            return waitDecision(
                "تم حجب الإشارة: فلتر الاختراق الكاذب على شمعة M1 مغلقة يعارض اتجاه M4: " +
                    falseBreakout.label,
                count,
                m4.marketRegime,
                "M4=" + m4.signal + "؛ اتجاه الاختراق الفاشل=" +
                    falseBreakout.direction + "؛ قوة الدليل=" + falseBreakout.score +
                    "/100؛ لا تُحتسب الشمعة الجارية كتأكيد. | " + fiveStrategyStatus
            )
        }
        val regimeCandidates = candidates.filter { it.regime == routingRegime.key }
            .distinctBy { it.name }
        val alignedRaw = regimeCandidates.filter { it.direction == tradeDirection }
        val opposingRaw = regimeCandidates.filter { it.direction != tradeDirection }

        // Keep composite engines for ranking/diagnostics, but never let a
        // composite count as an independent confirmation of its own components.
        val aligned = alignedRaw.filterNot { isCompositeEvidence(it.evidenceGroup) }
            .groupBy { canonicalEvidenceFamily(it.evidenceGroup) }
            .map { (_, group) -> group.maxBy { it.score } }
            .sortedByDescending { it.score }
        val opposingGroups = opposingRaw
            .filter { it.score >= OPPOSING_VETO_SCORE && !isCompositeEvidence(it.evidenceGroup) }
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
                routingRegime.label,
                "M4=" + m4.signal + "؛ الاستراتيجيات المؤيدة=" +
                    aligned.joinToString(" + ") { it.name } +
                    "؛ مجموعات المعارضة القوية=" + opposingGroups.size +
                    "؛ متوسط المعارضة=" + opposingMean.roundToInt() + "/100. | " + fiveStrategyStatus
            )
        }
        if (aligned.size < MIN_MATCHING_STRATEGIES) {
            return waitDecision(
                "الاتجاه " + tradeDirection + " لم يحصل على تأييد M1 كافٍ من استراتيجية ملائمة؛ يستمر الانتقاء التلقائي.",
                count,
                m4.marketRegime,
                "M4=" + m4.signal + " بدرجة " + m4.strengthScore +
                    "؛ مجموعات الأدلة المستقلة المؤيدة=" + aligned.size +
                    "؛ نظام السوق=" + routingRegime.label +
                    "؛ الاستراتيجيات الفعالة=" + ACTIVE_STRATEGY_COUNT +
                    "؛ " + fiveStrategyStatus
            )
        }

        val ranked = aligned.sortedByDescending { it.score }
        val selected = ranked.first()
        val meanM1 = aligned.map { it.score }.average()
        val extraAgreement = ((aligned.size - 1) * 1.5).coerceIn(0.0, 4.0)
        val conflictPenalty = if (opposingGroups.isNotEmpty()) {
            (2 + opposingGroups.size * 2).coerceAtMost(6)
        } else 0
        // The selected strategy is the primary score. M4 and candle quality
        // refine it; they do not dilute a valid single-strategy setup excessively.
        val consensusScore = (
            selected.score * 0.72 + directionContextScore * 0.18 +
                triggerAssessment.score * 0.10 + extraAgreement - conflictPenalty
        ).roundToInt().coerceIn(0, 100)

        if (consensusScore < MIN_FINAL_SCORE) {
            return waitDecision(
                "التوافق الفني النهائي بلغ " + consensusScore + "/100، وهو أقل من حد النشر " +
                    MIN_FINAL_SCORE + "/100؛ يستمر الانتقاء دون فرض إشارة.",
                count,
                m4.marketRegime,
                "الأفضل: " + selected.name + "؛ المؤيدة=" + aligned.size +
                    "؛ متوسط M1=" + meanM1.roundToInt() +
                    "؛ درجة M4=" + m4.strengthScore + "؛ " + fiveStrategyStatus
            )
        }

        val directionLabel = if (tradeDirection == "UP") "صعود UP" else "هبوط DOWN"
        val names = ranked.joinToString(" + ") { it.name + " " + it.score + "/100" }
        return selected.decision.copy(
            signal = tradeDirection,
            directionBias = directionLabel + " — سياق متعدد الأطر مؤيد",
            strengthScore = consensusScore,
            instantTrend = directionLabel + " — إشارة M1",
            overallTrend = if (m4Direction != null) m4.overallTrend
                else "سياق M4 غير اتجاهي؛ دعم الاتجاه من بنية M1/التحليل المستقل",
            marketRegime = routingRegime.label + " • " + m4.marketRegime,
            strategyName = "M1 5-Strategy Router · " + selected.name,
            strategyConsensus = "M4=" + m4.signal + " (" + m4.strengthScore +
                "/100؛ " + m4.marketRegime + ") | نظام M1=" + routingRegime.label +
                " | المؤيدة المستقلة: " + names +
                " | مجموعات التأييد=" + aligned.size +
                " | مجموعات المعارضة القوية=" + opposingGroups.size +
                "\nالاستراتيجيات الخمس: " + fiveStrategyStatus +
                "\nشمعة التأكيد=" + triggerAssessment.pattern +
                " (" + triggerAssessment.score + "/100)",
            reason = directionLabel + " — اختيرت «" + selected.name +
                "» لأنها ملائمة لنظام السوق الحالي ومدعومة بالسياق المتاح. " +
                "مجموعات الأدلة المستقلة المؤيدة: " + names +
                ". شمعة التأكيد: " + triggerAssessment.pattern +
                " بجودة " + triggerAssessment.score + "/100. عدد الاستراتيجيات الفعالة=" +
                ACTIVE_STRATEGY_COUNT +
                "؛ دليل معاكس قوي جدًا يوقف الإشارة. " +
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

    internal fun resolveRoutingRegime(
        matrixRegime: M1AdvancedStrategyMatrix.Regime,
        contextRegime: M1AdvancedStrategyMatrix.Regime?,
        contextStrength: Double
    ): M1AdvancedStrategyMatrix.Regime = when {
        matrixRegime == M1AdvancedStrategyMatrix.Regime.HIGH_VOLATILITY ||
            contextRegime == M1AdvancedStrategyMatrix.Regime.HIGH_VOLATILITY ->
            M1AdvancedStrategyMatrix.Regime.HIGH_VOLATILITY
        matrixRegime == M1AdvancedStrategyMatrix.Regime.INSUFFICIENT ->
            M1AdvancedStrategyMatrix.Regime.INSUFFICIENT
        hasMaterialRegimeConflict(matrixRegime, contextRegime, contextStrength) ->
            M1AdvancedStrategyMatrix.Regime.TRANSITION
        else -> matrixRegime
    }

    internal fun resolveTradeDirection(
        m4Direction: String?,
        m4Score: Int,
        marketDirection: String?,
        marketStrength: Double,
        structureDirection: String?,
        structureStrength: Double,
        falseBreakoutDirection: String?,
        falseBreakoutScore: Int,
        regime: M1AdvancedStrategyMatrix.Regime
    ): String? {
        fun valid(direction: String?) = direction == "UP" || direction == "DOWN"
        val m4Valid = valid(m4Direction)
        val marketValid = valid(marketDirection) &&
            marketStrength.isFinite() && marketStrength in 0.0..1.0
        val structureValid = valid(structureDirection) &&
            structureStrength.isFinite() && structureStrength in 0.0..1.0
        val falseBreakoutValid = valid(falseBreakoutDirection)

        if (m4Valid && m4Score >= MIN_M4_CONTEXT_SCORE) return m4Direction
        if (falseBreakoutValid && falseBreakoutScore >= 82 &&
            regime in setOf(
                M1AdvancedStrategyMatrix.Regime.RANGE,
                M1AdvancedStrategyMatrix.Regime.TRANSITION
            )
        ) return falseBreakoutDirection
        if (marketValid && marketStrength >= 0.66) return marketDirection
        if (structureValid && structureStrength >= 0.62) return structureDirection
        if (m4Valid && m4Score >= 56) return m4Direction
        if (falseBreakoutValid && falseBreakoutScore >= 88) return falseBreakoutDirection
        if (marketValid && marketStrength >= 0.58) return marketDirection
        if (structureValid && structureStrength >= 0.55) return structureDirection
        return null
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
        if (!contextStrength.isFinite() || contextStrength < 0.84) return false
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
            .filter { it.score >= OPPOSING_VETO_SCORE && !isCompositeEvidence(it.evidenceGroup) }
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

package com.quotexauto.omega

import kotlin.math.abs

/**
 * Selective qualification gate for visual M1 analysis.
 *
 * The thresholds deliberately trade signal frequency for better evidence
 * consistency. Scores and model probabilities are filters, not win guarantees.
 */
data class StrongSignalAssessment(
    val accepted: Boolean,
    val direction: String,
    val agreementPercent: Int,
    val reliabilityPercent: Int,
    val alignedCoreGroups: Int,
    val reasons: List<String>
) {
    fun summary(): String = reasons.joinToString("؛ ")
}

object StrongSignalQualification {
    const val MIN_STRENGTH_SCORE = 86
    const val MIN_AGREEMENT_PERCENT = 80
    const val MIN_RELIABILITY_PERCENT = 82
    const val MIN_CLOSED_CANDLES = 50
    const val MIN_DETECTION_QUALITY = 0.80
    const val MIN_GEOMETRY_QUALITY = 0.75
    const val MIN_TRACKING_CONTINUITY = 0.55

    fun evaluate(
        decision: IndicatorDecision,
        diagnostics: FrameDiagnostics,
        closedCandleCount: Int,
        structure: StructureContext,
        twoMinute: TwoMinuteTrendAssessment
    ): StrongSignalAssessment {
        val failures = mutableListOf<String>()
        val direction = decision.signal
        if (direction != "UP" && direction != "DOWN") {
            return rejected(direction, 0, 0, 0, listOf("لا يوجد اتجاه صاعد أو هابط صالح"))
        }

        val sign = if (direction == "UP") 1.0 else -1.0
        if (decision.strengthScore < MIN_STRENGTH_SCORE) {
            failures.add("القوة الفنية ${decision.strengthScore}/100 أقل من ${MIN_STRENGTH_SCORE}")
        }
        if (closedCandleCount < MIN_CLOSED_CANDLES) {
            failures.add("الشموع المغلقة ${closedCandleCount}/${MIN_CLOSED_CANDLES}؛ يلزم سجل أطول")
        }

        if (decision.emaTrend != direction) failures.add("EMA لا يؤكد الاتجاه")
        if (decision.macdTrend != direction) failures.add("MACD لا يؤكد الاتجاه")
        if (!alignedTrend(decision.instantTrend, direction)) failures.add("الاتجاه اللحظي لا يؤيد الاتجاه")
        if (!alignedTrend(decision.overallTrend, direction)) {
            failures.add("الاتجاه العام EMA50 لا يؤيد الاتجاه؛ يلزم 50 شمعة مغلقة لتأكيد الأفق العام")
        }

        val coreGroups = listOf(
            "الاتجاه" to decision.trendFeature,
            "الزخم" to decision.momentumFeature,
            "حركة السعر" to decision.priceActionFeature,
            "الاستراتيجية المساندة" to decision.secondaryFeature
        )
        val alignedCoreGroups = coreGroups.count { (_, value) ->
            value.isFinite() && value * sign >= 0.12
        }
        if (alignedCoreGroups < 3) {
            val weakGroups = coreGroups.filter { (_, value) ->
                !value.isFinite() || value * sign < 0.12
            }.joinToString("، ") { it.first }
            failures.add("اتفاق المجموعات الفنية ${alignedCoreGroups}/4؛ المطلوب 3/4. المجموعات غير المؤيدة: ${weakGroups}")
        }

        val rsi = decision.rsi
        val rsiAligned = rsi != null && rsi.isFinite() && when (direction) {
            "UP" -> rsi in 52.0..76.0
            else -> rsi in 24.0..48.0
        }
        if (!rsiAligned) failures.add("RSI لا يقع ضمن نطاق دخول محافظ للاتجاه")

        val expectedRegime = if (direction == "UP") "اتجاه صاعد" else "اتجاه هابط"
        if (!decision.marketRegime.contains(expectedRegime)) {
            failures.add("حالة السوق ليست ${expectedRegime}؛ الحالية: ${decision.marketRegime}")
        }
        if (!twoMinute.supports(direction)) {
            failures.add("تأكيد آخر دقيقتين لا يدعم الاتجاه: ${twoMinute.summary}")
        }
        if (structure.direction != direction || abs(structure.score) < 0.25) {
            failures.add("بنية السوق المستقلة لا تؤكد الاتجاه أو قوتها أقل من 0.25؛ البنية: ${structure.direction ?: "محايد"}")
        }
        if (structure.falseBreakout != null) {
            failures.add("بنية السوق رصدت اختراقاً كاذباً: ${structure.falseBreakout}")
        }
        if (structure.momentumWeak) {
            failures.add("زخم بنية السوق يضعف؛ لا يتم الدخول أثناء تراجع الدفع")
        }
        if (structure.reversalWarning != null) {
            failures.add("تحذير انعكاس بنيوي: ${structure.reversalWarning}")
        }
        if (!decision.volatilityRatio.isFinite() ||
            decision.volatilityRatio !in 0.62..1.75) {
            failures.add("التذبذب خارج النطاق المقبول؛ نسبة ATR=" +
                String.format(java.util.Locale.US, "%.2f", decision.volatilityRatio))
        }
        if (decision.falseBreakout != null || decision.reason.contains("اختراق كاذب")) {
            failures.add("رُصد اختراق كاذب؛ لا يتم الدخول أثناء إشارة فشل الاختراق")
        }

        val model = decision.modelPrediction
        if (model != null) {
            val modelDirectionProbability = if (direction == "UP") {
                model.probabilityUp
            } else {
                model.probabilityDown
            }
            if (!modelDirectionProbability.isFinite() || modelDirectionProbability < 0.64) {
                failures.add("احتمال النموذج المؤيد للاتجاه أقل من 64%")
            }
            if (model.modelSamples < 240) failures.add("عينات تدريب النموذج أقل من 240")
            if (model.validationAccuracy < 0.54) failures.add("دقة التحقق التاريخية للنموذج أقل من 54%")
            if (model.baselineLogLoss <= 0.0 ||
                model.validationLogLoss >= model.baselineLogLoss) {
                failures.add("النموذج لم يتفوق على خط الأساس في LogLoss")
            }
            if (model.validationBrier > 0.25) failures.add("معايرة النموذج غير كافية وفق مقياس Brier")
            if (model.modelAgreementPercent < 67) failures.add("اتفاق مكونات النموذج أقل من 67%")
        }

        val geometryQuality = diagnostics.geometryQuality
        if (diagnostics.detectionQuality < MIN_DETECTION_QUALITY) {
            failures.add("جودة اكتشاف الشموع أقل من 80%")
        }
        if (!geometryQuality.isFinite() || geometryQuality < MIN_GEOMETRY_QUALITY) {
            failures.add("سلامة هندسة OHLC أقل من 75%")
        }
        if (diagnostics.trackingContinuity < MIN_TRACKING_CONTINUITY) {
            failures.add("استمرارية تتبع الشموع غير كافية")
        }
        if (diagnostics.acceptedCandles < MIN_CLOSED_CANDLES + 1) {
            failures.add("عدد الشموع المقروءة على الشاشة غير كافٍ")
        }
        if (diagnostics.rejectedCandles > 3) failures.add("أُسقطت أكثر من 3 شموع بسبب أخطاء القراءة")
        if (diagnostics.visualFreezeFrames >= 7) failures.add("تدفق الصورة يبدو متجمداً")

        val quality = SignalQualityDiagnostics.evaluate(decision, diagnostics)
        if (quality.agreementPercent < MIN_AGREEMENT_PERCENT) {
            failures.add("اتفاق مصادر التحليل ${quality.agreementPercent}%؛ المطلوب 80%")
        }
        if (quality.reliabilityPercent < MIN_RELIABILITY_PERCENT) {
            failures.add("موثوقية بيانات التحليل ${quality.reliabilityPercent}/100؛ المطلوب 82")
        }

        val accepted = failures.isEmpty()
        val reasons = if (accepted) {
            buildList {
                add("اجتازت الإشارة شروط الاتجاه والزخم والسوق والرؤية وبنية السوق المستقلة")
                add(twoMinute.summary)
                add("قوة فنية ${decision.strengthScore}/100؛ اتفاق ${quality.agreementPercent}%؛ موثوقية ${quality.reliabilityPercent}/100؛ مجموعات مؤيدة ${alignedCoreGroups}/4")
                if (model == null) add("لا يوجد نموذج زوج اجتاز التحقق حالياً؛ استند القبول إلى المؤشرات وبنية السوق المستقلة")
            }
        } else {
            failures.distinct()
        }
        return StrongSignalAssessment(
            accepted = accepted,
            direction = direction,
            agreementPercent = quality.agreementPercent,
            reliabilityPercent = quality.reliabilityPercent,
            alignedCoreGroups = alignedCoreGroups,
            reasons = reasons
        )
    }

    private fun alignedTrend(value: String, direction: String): Boolean =
        if (direction == "UP") value.contains("صاعد") else value.contains("هابط")

    private fun rejected(
        direction: String,
        agreement: Int,
        reliability: Int,
        coreGroups: Int,
        reasons: List<String>
    ) = StrongSignalAssessment(false, direction, agreement, reliability, coreGroups, reasons)
}

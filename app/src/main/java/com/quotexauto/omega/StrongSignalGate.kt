package com.quotexauto.omega

import kotlin.math.abs

data class StrongSignalQualification(
    val accepted: Boolean,
    val direction: String?,
    val qualityScore: Int,
    val rejectionReasons: List<String>,
    val confirmationReasons: List<String>
)

/**
 * Conservative entry qualification. It prefers missing an opportunity to
 * publishing a weak direction. Scores are technical quality measures, not win probabilities.
 */
object StrongSignalGate {
    const val MIN_DIRECTION_SCORE = 85
    const val MIN_CLOSED_CANDLES = 50
    const val MIN_VISION_QUALITY = 85
    const val MIN_AGREEMENT = 80
    const val MIN_RELIABILITY = 82

    fun evaluate(
        candidate: IndicatorDecision,
        lastClosedDecision: IndicatorDecision,
        diagnostics: FrameDiagnostics
    ): StrongSignalQualification {
        val rejected = mutableListOf<String>()
        val confirmed = mutableListOf<String>()
        val direction = candidate.signal.takeIf { it == "UP" || it == "DOWN" }
        val sign = if (direction == "UP") 1.0 else -1.0

        if (direction == null) rejected.add("لا يوجد اتجاه صالح")
        if (candidate.strengthScore < MIN_DIRECTION_SCORE) {
            rejected.add("القوة الفنية أقل من الحد الصارم " + MIN_DIRECTION_SCORE + "/100")
        } else confirmed.add("القوة الفنية " + candidate.strengthScore + "/100")

        val closedCount = minOf(candidate.closedCandles, lastClosedDecision.closedCandles)
        if (closedCount < MIN_CLOSED_CANDLES) {
            rejected.add("يلزم 50 شمعة مغلقة لاكتمال EMA50؛ المتاح " + closedCount)
        } else confirmed.add("تاريخ سعري كافٍ: " + closedCount + " شمعة مغلقة")

        if (lastClosedDecision.signal != direction) {
            rejected.add("اتجاه الشموع المغلقة يعارض الشمعة الجارية")
        } else if (lastClosedDecision.strengthScore < 78) {
            rejected.add("قوة الاتجاه على الشموع المغلقة أقل من 78/100")
        } else confirmed.add("الشموع المغلقة والقراءة الحالية تؤيدان الاتجاه نفسه")

        val geometryQuality = diagnostics.geometryQuality
        val trackingQuality = diagnostics.trackingContinuity
        val visionQuality = (
            diagnostics.detectionQuality * 0.65 +
                geometryQuality * 0.25 +
                trackingQuality * 0.10
            ).let { (it * 100.0).toInt().coerceIn(0, 100) }

        if (visionQuality < MIN_VISION_QUALITY) {
            rejected.add("جودة الرؤية أقل من " + MIN_VISION_QUALITY + "%")
        } else confirmed.add("جودة الرؤية " + visionQuality + "%")
        if (geometryQuality < 0.75) rejected.add("سلامة هندسة OHLC منخفضة")
        if (trackingQuality < 0.70) rejected.add("تتبع هوية الشموع غير مستقر")
        if (diagnostics.visualFreezeFrames >= 7) rejected.add("الرسم متجمّد")
        if (diagnostics.acceptedCandles < MIN_CLOSED_CANDLES + 1) {
            rejected.add("عدد الشموع المكتشفة على الشاشة غير كافٍ")
        }
        val totalDetections = diagnostics.acceptedCandles + diagnostics.rejectedCandles
        val rejectionRatio = if (totalDetections == 0) 1.0
            else diagnostics.rejectedCandles.toDouble() / totalDetections
        if (rejectionRatio > 0.18) rejected.add("نسبة الشموع المرفوضة بصرياً مرتفعة")

        val quality = SignalQualityDiagnostics.evaluate(candidate, diagnostics)
        if (quality.agreementPercent < MIN_AGREEMENT) {
            rejected.add("اتفاق مصادر التحليل أقل من " + MIN_AGREEMENT + "%")
        } else confirmed.add("اتفاق مصادر التحليل " + quality.agreementPercent + "%")
        if (quality.reliabilityPercent < MIN_RELIABILITY) {
            rejected.add("موثوقية بيانات التحليل أقل من " + MIN_RELIABILITY + "/100")
        } else confirmed.add("موثوقية البيانات " + quality.reliabilityPercent + "/100")

        if (direction != null) {
            if (candidate.emaTrend != direction) rejected.add("EMA لا يؤيد الاتجاه")
            if (candidate.macdTrend != direction) rejected.add("MACD لا يؤيد الاتجاه")
            val instantAligned = if (direction == "UP") candidate.instantTrend == "صاعد"
                else candidate.instantTrend == "هابط"
            val overallAligned = if (direction == "UP") candidate.overallTrend == "صاعد"
                else candidate.overallTrend == "هابط"
            if (!instantAligned) rejected.add("الاتجاه اللحظي لا يؤيد الإشارة")
            if (!overallAligned) rejected.add("الاتجاه العام لا يؤيد الإشارة")

            if (candidate.trendFeature * sign < 0.12) rejected.add("قوة الاتجاه العام غير كافية")
            if (candidate.momentumFeature * sign < 0.10) rejected.add("الزخم لا يؤكد الاتجاه")
            if (candidate.priceActionFeature * sign < 0.08) rejected.add("أجسام الشموع وحركة السعر لا تؤكد الاتجاه")
            if (abs(candidate.secondaryFeature) >= 0.25 &&
                candidate.secondaryFeature * sign < 0.0) {
                rejected.add("الاستراتيجية المساندة تعارض الاتجاه")
            } else if (candidate.trendFeature * sign >= 0.12 &&
                candidate.momentumFeature * sign >= 0.10 &&
                candidate.priceActionFeature * sign >= 0.08) {
                confirmed.add("الاتجاه والزخم وحركة السعر متوافقة")
            }

            val regime = candidate.marketRegime
            val trendRegime = if (direction == "UP") regime.contains("اتجاه صاعد")
                else regime.contains("اتجاه هابط")
            if (!trendRegime) rejected.add("السوق ليس في اتجاه واضح متوافق؛ الحالة: " + regime)
            if (candidate.falseBreakout != null) {
                rejected.add("احتمال اختراق كاذب: " + candidate.falseBreakout)
            }

            val rsi = candidate.rsi
            if (rsi == null || !rsi.isFinite()) {
                rejected.add("RSI غير متاح")
            } else if (direction == "UP" && rsi !in 50.0..78.0) {
                rejected.add("RSI خارج النطاق المتوازن للصعود (50–78)")
            } else if (direction == "DOWN" && rsi !in 22.0..50.0) {
                rejected.add("RSI خارج النطاق المتوازن للهبوط (22–50)")
            } else confirmed.add("RSI متوافق وغير متطرف")

            candidate.modelPrediction?.let { model ->
                val alignedProbability = if (direction == "UP") model.probabilityUp else model.probabilityDown
                if (model.modelSamples < 240) rejected.add("بيانات نموذج الزوج أقل من 240 عينة")
                if (alignedProbability < 0.64) rejected.add("النموذج المحلي لا يؤيد الاتجاه بما يكفي")
                if (model.modelAgreementPercent < 67) rejected.add("اتفاق مكونات النموذج أقل من 67%")
                if (model.baselineLogLoss > 0.0 && model.validationLogLoss >= model.baselineLogLoss) {
                    rejected.add("النموذج لم يتفوق على خط الأساس في الاختبار الزمني")
                }
                if (alignedProbability >= 0.64 && model.modelAgreementPercent >= 67) {
                    confirmed.add("نموذج الزوج يؤيد الاتجاه باحتمال معاير " +
                        (alignedProbability * 100.0).toInt() + "%")
                }
            }
        }

        val qualityScore = (
            candidate.strengthScore * 0.25 +
                quality.agreementPercent * 0.20 +
                quality.reliabilityPercent * 0.20 +
                visionQuality * 0.20 +
                (minOf(closedCount, 60) * 100.0 / 60.0) * 0.15
            ).toInt().coerceIn(0, 100)

        return StrongSignalQualification(
            accepted = rejected.isEmpty(),
            direction = direction,
            qualityScore = qualityScore,
            rejectionReasons = rejected.distinct(),
            confirmationReasons = confirmed.distinct()
        )
    }
}

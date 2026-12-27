package com.quotexauto.omega

import kotlin.math.max
import kotlin.math.min

/**
 * Separates directional strength from evidence reliability.
 * Reliability is a diagnostic quality score, not a calibrated win probability.
 */
data class SignalQualityReport(
    val agreementPercent: Int,
    val reliabilityPercent: Int,
    val directionVotes: Int,
    val availableVotes: Int,
    val visionRiskPercent: Int,
    val reasons: List<String>
)

object SignalQualityDiagnostics {
    fun evaluate(decision: IndicatorDecision, diagnostics: FrameDiagnostics): SignalQualityReport {
        val direction = decision.signal
        val votes = listOf(
            "EMA" to decision.emaTrend,
            "MACD" to decision.macdTrend,
            "الاتجاه اللحظي" to decision.instantTrend,
            "الاتجاه العام" to decision.overallTrend,
            "النموذج المحلي" to (decision.modelPrediction?.let {
                if (it.probabilityUp >= 0.5) "UP" else "DOWN"
            } ?: "غير متاح")
        )
        val usable = votes.filter { (_, value) ->
            value == "UP" || value == "DOWN" || value == "صاعد" || value == "هابط"
        }
        val aligned = usable.count { (_, value) ->
            direction != "WAIT" && direction != "SCAN" &&
                ((direction == "UP" && (value == "UP" || value == "صاعد")) ||
                 (direction == "DOWN" && (value == "DOWN" || value == "هابط")))
        }
        val agreement = if (usable.isEmpty()) 0 else (aligned * 100.0 / usable.size).toInt()
        val geometryQuality = if (diagnostics.geometryQuality > 0.0) diagnostics.geometryQuality
            else diagnostics.detectionQuality
        val trackingQuality = if (diagnostics.trackingContinuity > 0.0) diagnostics.trackingContinuity
            else 0.5
        val visionQuality = (
            diagnostics.detectionQuality * 0.65 +
                geometryQuality * 0.25 + trackingQuality * 0.10
            ).let { (it * 100.0).toInt().coerceIn(0, 100) }
        val candleCoverage = (diagnostics.acceptedCandles * 100.0 / 35.0).toInt().coerceIn(0, 100)
        val model = decision.modelPrediction
        val modelValidation = model?.validationAccuracy?.let { (it * 100.0).toInt().coerceIn(0, 100) }
        val modelMaturity = model?.modelSamples?.let { (it * 100.0 / 600.0).toInt().coerceIn(0, 100) }
        val reliability = if (modelValidation != null && modelMaturity != null) {
            (visionQuality * 0.40 + candleCoverage * 0.15 + agreement * 0.25 +
                modelValidation * 0.12 + modelMaturity * 0.08).toInt()
        } else {
            (visionQuality * 0.45 + candleCoverage * 0.15 + agreement * 0.40).toInt()
        }.coerceIn(0, 100)
        val reasons = mutableListOf<String>()
        if (direction == "UP" || direction == "DOWN") {
            reasons.add("الاتجاه المرشح: " + if (direction == "UP") "صعود" else "هبوط")
        } else {
            reasons.add("لا يوجد اتجاه صالح مثبت حالياً")
        }
        usable.forEach { (name, value) ->
            val alignedWithDirection = (direction == "UP" && (value == "UP" || value == "صاعد")) ||
                (direction == "DOWN" && (value == "DOWN" || value == "هابط"))
            reasons.add(name + ": " + value + if (alignedWithDirection) " يؤيد الإشارة" else " لا يؤيد الإشارة")
        }
        if (model == null) reasons.add("لم يجتز نموذج الزوج التحقق المستقل؛ لم يُحتسب تصويته")
        else {
            reasons.add("تحقق النموذج على " + model.modelSamples + " عينة؛ دقة التحقق التاريخية " +
                (model.validationAccuracy * 100.0).toInt() + "%، وليست توقعاً لنجاح الصفقة")
            reasons.add("اتفاق مكونات النموذج " + model.modelAgreementPercent + "%؛ أوزان GBDT/التسلسل/TCN " +
                model.ensembleWeights.map { (it * 100.0).toInt() }.joinToString("/") + "%")
            reasons.add("LogLoss للنموذج " + String.format(java.util.Locale.US, "%.4f", model.validationLogLoss) +
                " مقابل خط أساس " + String.format(java.util.Locale.US, "%.4f", model.baselineLogLoss) +
                "؛ Brier " + String.format(java.util.Locale.US, "%.4f", model.validationBrier))
        }
        reasons.add("جودة اكتشاف الصورة " + visionQuality + "%؛ هندسة OHLC " +
            (geometryQuality * 100.0).toInt() + "%؛ استمرارية التتبع " +
            (trackingQuality * 100.0).toInt() + "%؛ شموع مرفوضة " + diagnostics.rejectedCandles)
        if (diagnostics.visualFreezeFrames >= 6) reasons.add("تحذير: تكرار بصري متتالٍ قد يدل على تجمّد الرسم")
        return SignalQualityReport(
            agreementPercent = agreement.coerceIn(0, 100),
            reliabilityPercent = reliability,
            directionVotes = aligned,
            availableVotes = usable.size,
            visionRiskPercent = (100 - visionQuality).coerceIn(0, 100),
            reasons = reasons
        )
    }
}

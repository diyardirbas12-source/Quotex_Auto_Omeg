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
    val estimatedVisionErrorPercent: Int,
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
        val visionQuality = (diagnostics.detectionQuality * 100.0).toInt().coerceIn(0, 100)
        val candleCoverage = (diagnostics.acceptedCandles * 100.0 / 35.0).toInt().coerceIn(0, 100)
        val model = decision.modelPrediction
        val modelValidation = model?.validationAccuracy?.let { (it * 100.0).toInt().coerceIn(0, 100) }
        val modelMaturity = model?.modelSamples?.let { (it * 100.0 / 600.0).toInt().coerceIn(0, 100) }
        val reliability = if (modelValidation != null && modelMaturity != null) {
            (visionQuality * 0.35 + candleCoverage * 0.15 + agreement * 0.25 +
                modelValidation * 0.15 + modelMaturity * 0.10).toInt()
        } else {
            (visionQuality * 0.45 + candleCoverage * 0.20 + agreement * 0.35).toInt()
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
        else reasons.add("تحقق النموذج على " + model.modelSamples + " عينة؛ دقة التحقق التاريخية " +
            (model.validationAccuracy * 100.0).toInt() + "%، وليست توقعاً لنجاح الصفقة")
        reasons.add("جودة الرؤية " + visionQuality + "%؛ تغطية عدد الشموع " + candleCoverage + "%")
        return SignalQualityReport(
            agreementPercent = agreement.coerceIn(0, 100),
            reliabilityPercent = reliability,
            directionVotes = aligned,
            availableVotes = usable.size,
            estimatedVisionErrorPercent = (100 - visionQuality).coerceIn(0, 100),
            reasons = reasons
        )
    }
}

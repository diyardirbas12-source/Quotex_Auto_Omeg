package com.quotexauto.omega

/**
 * Strict filter for high-quality entries. It separates directional strength from
 * source reliability, requires independent confirmation and rejects unstable charts.
 * A passed assessment means "eligible for paper signal", not guaranteed win.
 */
data class StrongSignalAssessment(
    val eligible: Boolean,
    val technicalAgreementPercent: Int,
    val reliabilityPercent: Int,
    val rejectionReasons: List<String>
)

object StrongSignalPolicy {
    const val MIN_SCORE = 85
    const val MIN_CLOSED_CANDLES = 35
    const val MIN_TECHNICAL_AGREEMENT = 75
    const val MIN_RELIABILITY = 78
    const val MIN_DETECTION_QUALITY = 0.76
    const val MIN_GEOMETRY_QUALITY = 0.70
    const val MIN_TRACKING_CONTINUITY = 0.60
    const val MIN_MODEL_DIRECTION_PROBABILITY = 0.58
    const val MIN_MODEL_AGREEMENT = 67

    fun assess(
        decision: IndicatorDecision,
        diagnostics: FrameDiagnostics
    ): StrongSignalAssessment {
        val failures = mutableListOf<String>()
        val direction = decision.signal
        val sign = when (direction) {
            "UP" -> 1.0
            "DOWN" -> -1.0
            else -> 0.0
        }

        if (sign == 0.0) failures.add("لا يوجد اتجاه صالح")
        if (decision.strengthScore < MIN_SCORE) {
            failures.add("القوة الفنية " + decision.strengthScore + "/100 أقل من " + MIN_SCORE)
        }
        if (decision.closedCandles < MIN_CLOSED_CANDLES) {
            failures.add("يلزم " + MIN_CLOSED_CANDLES + " شمعة مغلقة؛ المتوفر " + decision.closedCandles)
        }

        fun normalizedVote(value: String): String = when (value.trim().uppercase(java.util.Locale.ROOT)) {
            "UP", "صاعد" -> "UP"
            "DOWN", "هابط" -> "DOWN"
            else -> "NEUTRAL"
        }

        val votes = listOf(
            "EMA" to normalizedVote(decision.emaTrend),
            "MACD" to normalizedVote(decision.macdTrend),
            "الزخم اللحظي" to normalizedVote(decision.instantTrend),
            "الاتجاه العام" to normalizedVote(decision.overallTrend)
        )
        val usable = votes.filter { it.second != "NEUTRAL" }
        val aligned = if (sign == 0.0) 0 else usable.count { it.second == direction }
        val agreement = if (usable.isEmpty()) 0 else (aligned * 100.0 / usable.size).toInt()

        if (normalizedVote(decision.emaTrend) != direction) failures.add("EMA لا يؤيد الاتجاه")
        if (normalizedVote(decision.macdTrend) != direction) failures.add("MACD لا يؤيد الاتجاه")
        if (usable.size < 3 || agreement < MIN_TECHNICAL_AGREEMENT) {
            failures.add("اتفاق المؤشرات " + agreement + "%؛ المطلوب " + MIN_TECHNICAL_AGREEMENT + "%")
        }
        if (sign != 0.0 && decision.trendFeature * sign < 0.12) {
            failures.add("الاتجاه العام غير قوي أو يعارض الإشارة")
        }
        if (sign != 0.0 && decision.momentumFeature * sign < 0.10) {
            failures.add("الزخم لا يؤكد الاتجاه بما يكفي")
        }
        if (sign != 0.0 && decision.priceActionFeature * sign < 0.06) {
            failures.add("بنية الشموع وحركة السعر غير حاسمة")
        }
        if (!decision.falseBreakout.isNullOrBlank()) {
            failures.add("تحذير اختراق كاذب: " + decision.falseBreakout)
        }
        val regime = decision.marketRegime.lowercase(java.util.Locale.ROOT)
        if (listOf("range", "ranging", "compression", "عرضي", "انضغاط").any { regime.contains(it) }) {
            failures.add("السوق عرضي أو منضغط؛ تم رفض الإعداد")
        }

        if (diagnostics.acceptedCandles < MIN_CLOSED_CANDLES) {
            failures.add("عدد الشموع المرئية المقبولة غير كافٍ")
        }
        if (diagnostics.detectionQuality < MIN_DETECTION_QUALITY) {
            failures.add("جودة اكتشاف الشموع منخفضة")
        }
        if (diagnostics.geometryQuality < MIN_GEOMETRY_QUALITY) {
            failures.add("فحص هندسة OHLC لم يجتز الحد")
        }
        if (diagnostics.trackingContinuity < MIN_TRACKING_CONTINUITY) {
            failures.add("استمرارية تتبع الشموع غير مستقرة")
        }
        if (diagnostics.visualFreezeFrames >= 3) {
            failures.add("الرسم متجمّد أو لا يتغير بصرياً")
        }
        val total = diagnostics.acceptedCandles + diagnostics.rejectedCandles
        val rejectedRatio = if (total <= 0) 1.0 else diagnostics.rejectedCandles.toDouble() / total
        if (rejectedRatio > 0.08) failures.add("نسبة الشموع المرفوضة مرتفعة")

        decision.modelPrediction?.let { model ->
            val probability = if (direction == "UP") model.probabilityUp else model.probabilityDown
            if (probability < MIN_MODEL_DIRECTION_PROBABILITY) {
                failures.add("نموذج الزوج لا يؤكد الاتجاه المتنبأ به")
            }
            if (model.modelAgreementPercent < MIN_MODEL_AGREEMENT) {
                failures.add("اتفاق مكونات النموذج أقل من الحد")
            }
            if (model.validationAccuracy < 0.52 || model.modelSamples < 240) {
                failures.add("سجل التحقق أو حجم عينة نموذج الزوج غير كافٍ")
            }
        }

        val quality = SignalQualityDiagnostics.evaluate(decision, diagnostics)
        if (quality.reliabilityPercent < MIN_RELIABILITY) {
            failures.add("موثوقية التحليل " + quality.reliabilityPercent + "/100 أقل من " + MIN_RELIABILITY)
        }

        return StrongSignalAssessment(
            eligible = failures.isEmpty(),
            technicalAgreementPercent = agreement,
            reliabilityPercent = quality.reliabilityPercent,
            rejectionReasons = failures.distinct()
        )
    }
}

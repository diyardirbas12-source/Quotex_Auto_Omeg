package com.quotexauto.omega

/**
 * Frame-level admission control. Strategy rules remain independent; this gate
 * only decides whether the pixels are reliable enough to trust any strategy.
 */
data class SignalFrameQualityAssessment(
    val accepted: Boolean,
    val qualityPercent: Int,
    val rejectedRatioPercent: Int,
    val reason: String
)

object SignalFrameQualityGate {
    // Conservative thresholds intentionally align with the app's strict visual
    // qualification policy. A weak screenshot must not become a paper outcome
    // and then train the per-pair strategy learner with a possibly wrong candle.
    const val MIN_DETECTION_QUALITY = 0.80
    const val MIN_GEOMETRY_QUALITY = 0.75
    const val MIN_TRACKING_CONTINUITY = 0.55
    const val MAX_REJECTED_RATIO = 0.25
    const val MAX_FREEZE_FRAMES = 4

    fun evaluate(
        diagnostics: FrameDiagnostics,
        closedCandleCount: Int,
        requiredClosedCandles: Int
    ): SignalFrameQualityAssessment {
        if (closedCandleCount < requiredClosedCandles) {
            return reject("تاريخ الشموع المغلقة غير كافٍ: ${closedCandleCount}/${requiredClosedCandles}.")
        }
        if (diagnostics.acceptedCandles < 0 ||
            diagnostics.rejectedCandles < 0 ||
            diagnostics.visualFreezeFrames < 0
        ) {
            return reject("عدادات اكتشاف الشموع أو الإطارات غير صالحة؛ أُوقف قبول الإشارة.")
        }
        if (diagnostics.acceptedCandles < requiredClosedCandles + 1) {
            return reject(
                "لم تُكتشف الشمعة الجارية مع سجل الشموع؛ المكتشف ${diagnostics.acceptedCandles}، والمطلوب ${requiredClosedCandles + 1}."
            )
        }
        if (diagnostics.visualFreezeFrames > MAX_FREEZE_FRAMES) {
            return reject("إطارات الرسم متجمدة أو قديمة؛ أُوقف قبول أي إشارة.")
        }

        val metrics = listOf(
            diagnostics.detectionQuality,
            diagnostics.geometryQuality,
            diagnostics.trackingContinuity
        )
        if (metrics.any { !it.isFinite() || it !in 0.0..1.0 }) {
            return reject("قيم جودة الصورة أو هندسة OHLC أو استمرارية التتبع غير صالحة.")
        }
        if (diagnostics.detectionQuality < MIN_DETECTION_QUALITY) {
            return reject(
                "جودة اكتشاف الشموع منخفضة: ${(diagnostics.detectionQuality * 100.0).toInt()}%؛ الحد ${(MIN_DETECTION_QUALITY * 100.0).toInt()}%."
            )
        }
        if (diagnostics.geometryQuality < MIN_GEOMETRY_QUALITY) {
            return reject(
                "هندسة OHLC غير موثوقة: ${(diagnostics.geometryQuality * 100.0).toInt()}%؛ الحد ${(MIN_GEOMETRY_QUALITY * 100.0).toInt()}%."
            )
        }
        if (diagnostics.trackingContinuity < MIN_TRACKING_CONTINUITY) {
            return reject(
                "استمرارية تتبع الشموع ضعيفة: ${(diagnostics.trackingContinuity * 100.0).toInt()}%؛ انتظر ثبات معرفات الشموع."
            )
        }

        val detectedTotal = diagnostics.acceptedCandles + diagnostics.rejectedCandles
        val rejectedRatio = if (detectedTotal <= 0) 1.0
            else diagnostics.rejectedCandles.toDouble() / detectedTotal
        if (!rejectedRatio.isFinite() || rejectedRatio > MAX_REJECTED_RATIO) {
            return reject(
                "نسبة مكونات الشموع المرفوضة مرتفعة: ${(rejectedRatio * 100.0).toInt()}%؛ قد توجد عناصر واجهة أو تداخلات داخل الرسم.",
                rejectedRatio
            )
        }

        val quality = (
            diagnostics.detectionQuality * 0.40 +
                diagnostics.geometryQuality * 0.35 +
                diagnostics.trackingContinuity * 0.25
            )
        return SignalFrameQualityAssessment(
            accepted = true,
            qualityPercent = (quality * 100.0).toInt().coerceIn(0, 100),
            rejectedRatioPercent = (rejectedRatio * 100.0).toInt().coerceIn(0, 100),
            reason = "جودة الصورة مقبولة: اكتشاف ${(diagnostics.detectionQuality * 100.0).toInt()}%، هندسة ${(diagnostics.geometryQuality * 100.0).toInt()}%، وتتبع ${(diagnostics.trackingContinuity * 100.0).toInt()}%."
        )
    }

    private fun reject(
        reason: String,
        rejectedRatio: Double = 0.0
    ) = SignalFrameQualityAssessment(
        accepted = false,
        qualityPercent = 0,
        rejectedRatioPercent = (rejectedRatio * 100.0).toInt().coerceIn(0, 100),
        reason = reason
    )
}

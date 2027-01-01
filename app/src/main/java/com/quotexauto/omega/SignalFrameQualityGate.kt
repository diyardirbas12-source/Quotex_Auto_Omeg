package com.quotexauto.omega

/**
 * Frame-level admission control. Strategy rules remain independent; this gate
 * only decides whether the pixels are reliable enough to trust any strategy.
 *
 * The visual thresholds tolerate ordinary capture noise without allowing
 * malformed OHLC, missing history, stale frames or excessive rejected components.
 */
data class SignalFrameQualityAssessment(
    val accepted: Boolean,
    val qualityPercent: Int,
    val rejectedRatioPercent: Int,
    val reason: String
)

object SignalFrameQualityGate {
    // Evidence-quality floors, not estimates of trade success probability.
    const val MIN_DETECTION_QUALITY = 0.70
    const val MIN_GEOMETRY_QUALITY = 0.65
    const val MIN_TRACKING_CONTINUITY = 0.50
    const val MAX_REJECTED_RATIO = 0.35
    const val MAX_FREEZE_FRAMES = 5

    fun evaluate(
        diagnostics: FrameDiagnostics,
        closedCandleCount: Int,
        requiredClosedCandles: Int
    ): SignalFrameQualityAssessment {
        if (requiredClosedCandles <= 0) {
            return reject("إعداد عدد الشموع المطلوبة غير صالح؛ أُوقف قبول الإشارة.")
        }
        if (closedCandleCount < requiredClosedCandles) {
            return reject("تاريخ الشموع المغلقة غير كافٍ: ${closedCandleCount}/${requiredClosedCandles}.")
        }
        if (diagnostics.acceptedCandles < 0 ||
            diagnostics.rejectedCandles < 0 ||
            diagnostics.visualFreezeFrames < 0
        ) {
            return reject("عدادات اكتشاف الشموع أو الإطارات غير صالحة؛ أُوقف قبول الإشارة.")
        }
        // Keep the forming-candle requirement: N closed candles plus one live candle.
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
                "استمرارية تتبع الشموع ضعيفة: ${(diagnostics.trackingContinuity * 100.0).toInt()}%؛ الحد ${(MIN_TRACKING_CONTINUITY * 100.0).toInt()}%."
            )
        }

        // Long prevents malformed counters from overflowing during addition.
        val detectedTotal = diagnostics.acceptedCandles.toLong() + diagnostics.rejectedCandles.toLong()
        val rejectedRatio = if (detectedTotal <= 0L) 1.0
            else diagnostics.rejectedCandles.toDouble() / detectedTotal.toDouble()
        if (!rejectedRatio.isFinite() || rejectedRatio > MAX_REJECTED_RATIO) {
            return reject(
                "نسبة مكونات الشموع المرفوضة مرتفعة: ${(rejectedRatio * 100.0).toInt()}%؛ الحد ${(MAX_REJECTED_RATIO * 100.0).toInt()}%.",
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

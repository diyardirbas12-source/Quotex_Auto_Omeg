package com.quotexauto.omega

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Two-minute directional confirmation built from the last two CLOSED M1 candles.
 * These are chart-relative OHLC values; this is a filter, not a probability or
 * a claim that two minutes of data can predict the next candle with certainty.
 */
data class TwoMinuteTrendAssessment(
    val direction: String?,
    val impulseConfirmed: Boolean,
    val displacementRatio: Double,
    val bodyPressure: Double,
    val latestOppositionRatio: Double,
    val summary: String
) {
    fun supports(expectedDirection: String): Boolean =
        impulseConfirmed && direction == expectedDirection
}

object TwoMinuteTrendConfirmation {
    private const val REQUIRED_CANDLES = 2
    private const val MIN_DISPLACEMENT_RATIO = 0.04
    private const val MIN_BODY_PRESSURE = 0.05
    private const val MAX_LATEST_OPPOSITION_RATIO = 0.55

    fun evaluate(closedM1Candles: List<VisualCandle>): TwoMinuteTrendAssessment {
        val recent = closedM1Candles.takeLast(REQUIRED_CANDLES)
        if (recent.size < REQUIRED_CANDLES) {
            return unavailable("يلزم شمعتان مغلقتان من إطار M1 لتحليل آخر دقيقتين.")
        }
        if (recent.any { !valid(it) }) {
            return unavailable("بيانات OHLC لآخر دقيقتين غير صالحة؛ تم رفض التأكيد.")
        }

        val totalRange = recent.sumOf { it.high - it.low }
        if (!totalRange.isFinite() || totalRange <= 1e-9) {
            return unavailable("مدى الشموع في آخر دقيقتين غير كافٍ.")
        }

        val netDisplacement = recent.last().close - recent.first().open
        val signedBodyTotal = recent.sumOf { it.close - it.open }
        val displacementRatio = netDisplacement / totalRange
        val bodyPressure = signedBodyTotal / totalRange

        val direction = when {
            displacementRatio >= MIN_DISPLACEMENT_RATIO &&
                bodyPressure >= MIN_BODY_PRESSURE -> "UP"
            displacementRatio <= -MIN_DISPLACEMENT_RATIO &&
                bodyPressure <= -MIN_BODY_PRESSURE -> "DOWN"
            else -> null
        }

        if (direction == null) {
            return TwoMinuteTrendAssessment(
                direction = null,
                impulseConfirmed = false,
                displacementRatio = displacementRatio,
                bodyPressure = bodyPressure,
                latestOppositionRatio = 0.0,
                summary = "آخر دقيقتين متذبذبتان أو بلا إزاحة واضحة؛ لا يوجد تأكيد صاعد أو هابط."
            )
        }

        val latest = recent.last()
        val latestRange = (latest.high - latest.low).coerceAtLeast(1e-9)
        val latestBody = latest.close - latest.open
        val opposingBody = if (direction == "UP") max(0.0, -latestBody) else max(0.0, latestBody)
        val oppositionRatio = opposingBody / latestRange
        val confirmed = oppositionRatio < MAX_LATEST_OPPOSITION_RATIO
        val directionLabel = if (direction == "UP") "صاعد" else "هابط"
        val oppositionLabel = String.format(Locale.US, "%.0f%%", oppositionRatio * 100.0)
        val summary = if (confirmed) {
            "آخر دقيقتين $directionLabel؛ الإزاحة " +
                String.format(Locale.US, "%.0f%%", abs(displacementRatio) * 100.0) +
                " وضغط الأجسام " +
                String.format(Locale.US, "%.0f%%", abs(bodyPressure) * 100.0) + "."
        } else {
            "آخر دقيقتين $directionLabel لكن الشمعة الأخيرة تعاكس الاتجاه بقوة ($oppositionLabel)؛ التأكيد مرفوض."
        }

        return TwoMinuteTrendAssessment(
            direction = direction,
            impulseConfirmed = confirmed,
            displacementRatio = displacementRatio,
            bodyPressure = bodyPressure,
            latestOppositionRatio = oppositionRatio,
            summary = summary
        )
    }

    private fun unavailable(message: String) = TwoMinuteTrendAssessment(
        direction = null,
        impulseConfirmed = false,
        displacementRatio = 0.0,
        bodyPressure = 0.0,
        latestOppositionRatio = 0.0,
        summary = message
    )

    private fun valid(candle: VisualCandle): Boolean {
        val values = listOf(candle.open, candle.high, candle.low, candle.close)
        return values.all { it.isFinite() } &&
            candle.high > candle.low &&
            candle.high >= max(candle.open, candle.close) &&
            candle.low <= min(candle.open, candle.close)
    }
}

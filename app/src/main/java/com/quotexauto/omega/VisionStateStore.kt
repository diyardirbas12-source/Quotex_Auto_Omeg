package com.quotexauto.omega

import android.content.Context
import java.util.Locale

data class VisionSnapshot(
    val active: Boolean,
    val status: String,
    val detectedCandles: Int,
    val closedCandles: Int,
    val signal: String,
    val rsi: String,
    val ema: String,
    val macd: String,
    val reason: String,
    val updatedAt: Long,
    val lastFrameAt: Long,
    val frameWidth: Int,
    val frameHeight: Int,
    val roi: String,
    val colorPixels: Int,
    val candidateColumns: Int,
    val candidateGroups: Int,
    val frameNumber: Long,
    val analyzedFrameNumber: Long,
    val macdLine: String,
    val macdSignal: String,
    val macdHistogram: String,
    val directionBias: String,
    val strengthScore: Int,
    val instantTrend: String,
    val overallTrend: String,
    val strategyName: String
)

object VisionStateStore {
    private const val PREFS = "quotex_vision_state"

    private fun number(value: Double?): String =
        value?.let { String.format(Locale.US, "%.4f", it) } ?: "—"

    fun write(
        context: Context,
        active: Boolean,
        status: String,
        detectedCandles: Int,
        decision: IndicatorDecision,
        diagnostics: FrameDiagnostics? = null
    ) {
        val editor = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("active", active)
            .putString("status", status)
            .putInt("detected", detectedCandles)
            .putInt("closed", decision.closedCandles)
            .putString("signal", decision.signal)
            .putString("rsi", decision.rsi?.let { String.format(Locale.US, "%.1f", it) } ?: "—")
            .putString("ema", "EMA9/21: " + decision.emaTrend)
            .putString("macd", "MACD: " + decision.macdTrend)
            .putString("reason", decision.reason)
            .putString("macdLine", number(decision.macdLine))
            .putString("macdSignal", number(decision.macdSignal))
            .putString("macdHistogram", number(decision.macdHistogram))
            .putString("directionBias", decision.directionBias)
            .putInt("strengthScore", decision.strengthScore)
            .putString("instantTrend", decision.instantTrend)
            .putString("overallTrend", decision.overallTrend)
            .putString("strategyName", decision.strategyName)
            .putLong("updated", System.currentTimeMillis())

        if (diagnostics != null) {
            editor.putLong("lastFrameAt", diagnostics.lastFrameAt)
                .putInt("frameWidth", diagnostics.frameWidth)
                .putInt("frameHeight", diagnostics.frameHeight)
                .putString("roi", diagnostics.regionLabel())
                .putInt("colorPixels", diagnostics.colorPixels)
                .putInt("candidateColumns", diagnostics.candidateColumns)
                .putInt("candidateGroups", diagnostics.candidateGroups)
                .putLong("frameNumber", diagnostics.frameNumber)
                .putLong("analyzedFrameNumber", diagnostics.analyzedFrameNumber)
        }
        editor.apply()
    }

    fun setStatus(context: Context, active: Boolean, status: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("active", active)
            .putString("status", status)
            .putLong("updated", System.currentTimeMillis())
            .apply()
    }

    fun read(context: Context): VisionSnapshot {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return VisionSnapshot(
            active = prefs.getBoolean("active", false),
            status = prefs.getString("status", "لم يبدأ تحليل الشاشة") ?: "لم يبدأ تحليل الشاشة",
            detectedCandles = prefs.getInt("detected", 0),
            closedCandles = prefs.getInt("closed", 0),
            signal = prefs.getString("signal", "WAIT") ?: "WAIT",
            rsi = prefs.getString("rsi", "—") ?: "—",
            ema = prefs.getString("ema", "EMA9/21: —") ?: "EMA9/21: —",
            macd = prefs.getString("macd", "MACD: —") ?: "MACD: —",
            reason = prefs.getString("reason", "ابدأ التقاط الشاشة لتحليل الشموع") ?: "ابدأ التقاط الشاشة لتحليل الشموع",
            updatedAt = prefs.getLong("updated", 0L),
            lastFrameAt = prefs.getLong("lastFrameAt", 0L),
            frameWidth = prefs.getInt("frameWidth", 0),
            frameHeight = prefs.getInt("frameHeight", 0),
            roi = prefs.getString("roi", "غير متاح") ?: "غير متاح",
            colorPixels = prefs.getInt("colorPixels", 0),
            candidateColumns = prefs.getInt("candidateColumns", 0),
            candidateGroups = prefs.getInt("candidateGroups", 0),
            frameNumber = prefs.getLong("frameNumber", 0L),
            analyzedFrameNumber = prefs.getLong("analyzedFrameNumber", 0L),
            macdLine = prefs.getString("macdLine", "—") ?: "—",
            macdSignal = prefs.getString("macdSignal", "—") ?: "—",
            macdHistogram = prefs.getString("macdHistogram", "—") ?: "—",
            directionBias = prefs.getString("directionBias", "محايد") ?: "محايد",
            strengthScore = prefs.getInt("strengthScore", 0),
            instantTrend = prefs.getString("instantTrend", "غير متاح") ?: "غير متاح",
            overallTrend = prefs.getString("overallTrend", "غير متاح") ?: "غير متاح",
            strategyName = prefs.getString("strategyName", "لا توجد استراتيجية نشطة") ?: "لا توجد استراتيجية نشطة"
        )
    }

    fun reset(context: Context, status: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        write(
            context,
            false,
            status,
            0,
            IndicatorEngine.waitDecision("ابدأ مشاركة شاشة Quotex", 0)
        )
    }
}

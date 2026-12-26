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
    val updatedAt: Long
)

object VisionStateStore {
    private const val PREFS = "quotex_vision_state"

    fun write(
        context: Context,
        active: Boolean,
        status: String,
        detectedCandles: Int,
        decision: IndicatorDecision
    ) {
        val emaText = "EMA9/21: " + decision.emaTrend
        val macdText = "MACD: " + decision.macdTrend
        val rsiText = decision.rsi?.let {
            String.format(Locale.US, "%.1f", it)
        } ?: "—"

        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("active", active)
            .putString("status", status)
            .putInt("detected", detectedCandles)
            .putInt("closed", decision.closedCandles)
            .putString("signal", decision.signal)
            .putString("rsi", rsiText)
            .putString("ema", emaText)
            .putString("macd", macdText)
            .putString("reason", decision.reason)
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
            updatedAt = prefs.getLong("updated", 0L)
        )
    }

    fun reset(context: Context, status: String) {
        write(
            context,
            false,
            status,
            0,
            IndicatorEngine.waitDecision("ابدأ مشاركة شاشة Quotex", 0)
        )
    }
}

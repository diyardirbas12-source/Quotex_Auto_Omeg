package com.quotexauto.omega

import android.content.Context

data class LiveUiState(
    val running: Boolean = false,
    val signal: String = "WAIT",
    val score: Int = 0,
    val engineName: String = "—",
    val regime: String = "—",
    val reason: String = "ابدأ مشاركة الشاشة لتحليل الشموع.",
    val candleCount: Int = 0,
    val quality: Float = 0f,
    val remainingSeconds: Int = 0,
    val locked: Boolean = false,
    val lastFrameMillis: Long = 0L,
    val roi: String = "—"
)

object LiveStateStore {
    private const val PREFS = "q_engine_live_state"

    fun read(context: Context): LiveUiState {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return LiveUiState(
            running = p.getBoolean("running", false),
            signal = p.getString("signal", "WAIT") ?: "WAIT",
            score = p.getInt("score", 0),
            engineName = p.getString("engineName", "—") ?: "—",
            regime = p.getString("regime", "—") ?: "—",
            reason = p.getString("reason", "ابدأ مشاركة الشاشة لتحليل الشموع.") ?: "",
            candleCount = p.getInt("candleCount", 0),
            quality = p.getFloat("quality", 0f),
            remainingSeconds = p.getInt("remainingSeconds", 0),
            locked = p.getBoolean("locked", false),
            lastFrameMillis = p.getLong("lastFrameMillis", 0L),
            roi = p.getString("roi", "—") ?: "—"
        )
    }

    fun write(context: Context, state: LiveUiState) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("running", state.running)
            .putString("signal", state.signal)
            .putInt("score", state.score)
            .putString("engineName", state.engineName)
            .putString("regime", state.regime)
            .putString("reason", state.reason.take(260))
            .putInt("candleCount", state.candleCount)
            .putFloat("quality", state.quality)
            .putInt("remainingSeconds", state.remainingSeconds)
            .putBoolean("locked", state.locked)
            .putLong("lastFrameMillis", state.lastFrameMillis)
            .putString("roi", state.roi)
            .apply()
    }

    fun setRunning(context: Context, running: Boolean, message: String? = null) {
        val current = read(context)
        write(context, current.copy(
            running = running,
            signal = if (running) current.signal else "WAIT",
            locked = if (running) current.locked else false,
            reason = message ?: current.reason
        ))
    }

    fun getRoiRight(context: Context, defaultValue: Float): Float =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getFloat("roiRight", defaultValue).coerceIn(0.60f, 0.99f)

    fun setRoiRight(context: Context, value: Float) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putFloat("roiRight", value.coerceIn(0.60f, 0.99f)).apply()
    }
}

package com.quotexauto.omega

import android.content.Context

data class AlligatorUiState(
    val active: Boolean = false,
    val direction: AlligatorDirection = AlligatorDirection.WAIT,
    val score: Int = 0,
    val pattern: String = "",
    val mouthState: String = "في انتظار البيانات",
    val reason: String = "ابدأ مشاركة شاشة Quotex على مخطط M1.",
    val candleCount: Int = 0,
    val mode: AlligatorMode = AlligatorMode.FREQUENT,
    val updatedAt: Long = 0L,
    val lastSignalAt: Long = 0L
)

object AlligatorStateStore {
    private const val PREFS = "five_strategy_state"

    fun write(context: Context, state: AlligatorUiState) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("active", state.active)
            .putString("direction", state.direction.name)
            .putInt("score", state.score)
            .putString("pattern", state.pattern)
            .putString("mouth", state.mouthState)
            .putString("reason", state.reason)
            .putInt("candles", state.candleCount)
            .putString("mode", state.mode.name)
            .putLong("updated", state.updatedAt)
            .putLong("signal_at", state.lastSignalAt)
            .apply()
    }

    fun read(context: Context): AlligatorUiState {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val direction = runCatching {
            AlligatorDirection.valueOf(p.getString("direction", "WAIT") ?: "WAIT")
        }.getOrDefault(AlligatorDirection.WAIT)
        val mode = runCatching {
            AlligatorMode.valueOf(p.getString("mode", "FREQUENT") ?: "FREQUENT")
        }.getOrDefault(AlligatorMode.FREQUENT)
        return AlligatorUiState(
            active = p.getBoolean("active", false),
            direction = direction,
            score = p.getInt("score", 0),
            pattern = p.getString("pattern", "") ?: "",
            mouthState = p.getString("mouth", "في انتظار البيانات") ?: "في انتظار البيانات",
            reason = p.getString("reason", "ابدأ مشاركة شاشة Quotex على مخطط M1.")
                ?: "ابدأ مشاركة شاشة Quotex على مخطط M1.",
            candleCount = p.getInt("candles", 0),
            mode = mode,
            updatedAt = p.getLong("updated", 0L),
            lastSignalAt = p.getLong("signal_at", 0L)
        )
    }

    fun reset(context: Context, reason: String) {
        write(context, AlligatorUiState(reason = reason, updatedAt = System.currentTimeMillis()))
    }

    fun setMode(context: Context, mode: AlligatorMode) {
        val current = read(context)
        write(context, current.copy(mode = mode, direction = AlligatorDirection.WAIT,
            score = 0, pattern = "", reason = "تغير نمط الحساسية؛ انتظر إغلاق الشمعة التالية.",
            updatedAt = System.currentTimeMillis()))
    }
}

object ChartRegionStore {
    private const val PREFS = "five_strategy_chart_region"

    fun read(context: Context): ChartRegion {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return ChartRegion(
            leftPercent = p.getFloat("left", 0.04f),
            topPercent = p.getFloat("top", 0.16f),
            rightPercent = p.getFloat("right", 0.92f),
            bottomPercent = p.getFloat("bottom", 0.78f)
        ).normalized()
    }

    fun saveVertical(context: Context, top: Float, bottom: Float) {
        val safeTop = top.coerceIn(0.05f, 0.65f)
        val safeBottom = bottom.coerceIn(safeTop + 0.20f, 0.98f)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putFloat("top", safeTop)
            .putFloat("bottom", safeBottom)
            .apply()
    }
}

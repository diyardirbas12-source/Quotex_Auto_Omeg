package com.quotexauto.omega

import android.content.Context

data class SignalUiState(
    val active: Boolean = false,
    val direction: SignalDirection = SignalDirection.WAIT,
    val score: Int = 0,
    val pattern: String = "",
    val mouthState: String = "في انتظار البيانات",
    val reason: String = "ابدأ مشاركة شاشة Quotex على مخطط M1.",
    val candleCount: Int = 0,
    val detectedCandleCount: Int = 0,
    val platformClockText: String = "غير مقروءة",
    val clockSyncStatus: String = "لم تتم المزامنة بعد",
    val mode: SignalMode = SignalMode.ACTIVE,
    val updatedAt: Long = 0L,
    val lastSignalAt: Long = 0L,
    val guardStatus: String = "بانتظار تقييم الفرصة",
    val overlapAuditSummary: String = "لم ينفذ التدقيق التاريخي بعد",
    val entryTimingTitle: String = "ساعة UTC غير متزامنة",
    val entryTimingDetail: String = "انتظر مزامنة ساعة Quotex قبل بدء تحليل الاستراتيجيات."
)

object SignalStateStore {
    private const val PREFS = "five_strategy_state"
    private const val CLOCK_PREFS = "quotex_clock_preferences"
    private const val KEY_UTC_CONFIRMED = "quotex_profile_utc_confirmed"

    fun isQuotexUtcConfirmed(context: Context): Boolean =
        context.getSharedPreferences(CLOCK_PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_UTC_CONFIRMED, false)

    fun setQuotexUtcConfirmed(context: Context, confirmed: Boolean) {
        context.getSharedPreferences(CLOCK_PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_UTC_CONFIRMED, confirmed)
            .apply()
    }

    fun write(context: Context, state: SignalUiState) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("active", state.active)
            .putString("direction", state.direction.name)
            .putInt("score", state.score)
            .putString("pattern", state.pattern)
            .putString("mouth", state.mouthState)
            .putString("reason", state.reason)
            .putInt("candles", state.candleCount)
            .putInt("detected_candles", state.detectedCandleCount)
            .putString("platform_clock", state.platformClockText)
            .putString("clock_sync_status", state.clockSyncStatus)
            .putString("mode", state.mode.name)
            .putLong("updated", state.updatedAt)
            .putLong("signal_at", state.lastSignalAt)
            .putString("guard_status", state.guardStatus)
            .putString("overlap_audit", state.overlapAuditSummary)
            .putString("entry_timing_title", state.entryTimingTitle)
            .putString("entry_timing_detail", state.entryTimingDetail)
            .apply()
    }

    fun read(context: Context): SignalUiState {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val direction = runCatching {
            SignalDirection.valueOf(p.getString("direction", "WAIT") ?: "WAIT")
        }.getOrDefault(SignalDirection.WAIT)
        val mode = runCatching {
            SignalMode.valueOf(p.getString("mode", "ACTIVE") ?: "ACTIVE")
        }.getOrDefault(SignalMode.ACTIVE)
        return SignalUiState(
            active = p.getBoolean("active", false),
            direction = direction,
            score = p.getInt("score", 0),
            pattern = p.getString("pattern", "") ?: "",
            mouthState = p.getString("mouth", "في انتظار البيانات") ?: "في انتظار البيانات",
            reason = p.getString("reason", "ابدأ مشاركة شاشة Quotex على مخطط M1.")
                ?: "ابدأ مشاركة شاشة Quotex على مخطط M1.",
            candleCount = p.getInt("candles", 0),
            detectedCandleCount = p.getInt("detected_candles", p.getInt("candles", 0)),
            platformClockText = p.getString("platform_clock", "غير مقروءة") ?: "غير مقروءة",
            clockSyncStatus = p.getString("clock_sync_status", "لم تتم المزامنة بعد") ?: "لم تتم المزامنة بعد",
            mode = mode,
            updatedAt = p.getLong("updated", 0L),
            lastSignalAt = p.getLong("signal_at", 0L),
            guardStatus = p.getString("guard_status", "بانتظار تقييم الفرصة")
                ?: "بانتظار تقييم الفرصة",
            overlapAuditSummary = p.getString("overlap_audit", "لم ينفذ التدقيق التاريخي بعد")
                ?: "لم ينفذ التدقيق التاريخي بعد",
            entryTimingTitle = p.getString("entry_timing_title", "ساعة UTC غير متزامنة")
                ?: "ساعة UTC غير متزامنة",
            entryTimingDetail = p.getString("entry_timing_detail", "انتظر مزامنة ساعة Quotex قبل بدء تحليل الاستراتيجيات.")
                ?: "انتظر مزامنة ساعة Quotex قبل بدء تحليل الاستراتيجيات."
        )
    }

    fun reset(context: Context, reason: String) {
        write(context, SignalUiState(reason = reason, updatedAt = System.currentTimeMillis()))
    }

    fun setMode(context: Context, mode: SignalMode) {
        val current = read(context)
        write(context, current.copy(mode = mode, direction = SignalDirection.WAIT,
            score = 0, pattern = "", reason = "تغير نمط الحساسية؛ انتظر إغلاق الشمعة التالية.",
            guardStatus = "أعيد ضبط تحليل الحساسية؛ حارس التكرار محفوظ.",
            entryTimingTitle = "وقت الدخول: لا توجد إشارة",
            entryTimingDetail = "تغير نمط الحساسية؛ انتظر إشارة جديدة.",
            updatedAt = System.currentTimeMillis()))
    }
}

object ChartRegionStore {
    private const val PREFS = "five_strategy_chart_region"

    fun read(context: Context): ChartRegion {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (p.getInt("crop_version", 0) < 2) {
            val edit = p.edit()
            if (!p.contains("left")) edit.putFloat("left", 0.12f)
            if (!p.contains("right")) edit.putFloat("right", 0.60f)
            val oldTop = p.getFloat("top", 0.16f)
            val oldBottom = p.getFloat("bottom", 0.78f)
            if (kotlin.math.abs(oldTop - 0.16f) < 0.001f) edit.putFloat("top", 0.28f)
            if (kotlin.math.abs(oldBottom - 0.78f) < 0.001f) edit.putFloat("bottom", 0.89f)
            edit.putInt("crop_version", 2).apply()
        }
        return ChartRegion(
            leftPercent = p.getFloat("left", 0.12f),
            topPercent = p.getFloat("top", 0.28f),
            rightPercent = p.getFloat("right", 0.60f),
            bottomPercent = p.getFloat("bottom", 0.89f)
        ).normalized()
    }

    fun saveHorizontal(context: Context, left: Float, right: Float) {
        val safeLeft = left.coerceIn(0f, 0.30f)
        val safeRight = right.coerceIn(safeLeft + 0.40f, 1f)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putFloat("left", safeLeft)
            .putFloat("right", safeRight)
            .apply()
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

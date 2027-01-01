package com.quotexauto.omega

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class SignalReplaySummary(
    val total: Int,
    val wins: Int,
    val losses: Int,
    val pending: Int,
    val latest: String
) {
    fun display(): String = if (total == 0) {
        "لا توجد إعادات مسجلة لهذا الزوج."
    } else {
        "إعادات " + total + " · فوز " + wins + " · خسارة " + losses + " · معلقة " + pending +
            " · آخر سجل: " + latest
    }
}

/** Stores pre-entry OHLC windows and binds outcomes only to the next M1 close. */
object SignalReplayJournal {
    private const val PREFS = "q_signal_replay_v1"
    private const val KEY_ROWS = "rows"
    private const val MAX_ROWS = 80
    private const val MAX_CANDLES = 28

    @Synchronized
    fun recordPending(
        context: Context,
        pair: String,
        targetIntervalId: Long,
        decision: IndicatorDecision,
        history: List<VisualCandle>,
        forming: VisualCandle?
    ) {
        if (pair.isBlank() || pair == "غير محدد" || targetIntervalId <= 0L ||
            decision.signal !in setOf("UP", "DOWN") || decision.strategyName.isBlank()
        ) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val rows = readJson(prefs.getString(KEY_ROWS, null))
        val id = pair.trim().uppercase(Locale.ROOT) + "|" + targetIntervalId + "|" + decision.strategyName
        if ((0 until rows.length()).any { rows.optJSONObject(it)?.optString("id") == id }) return
        val candles = JSONArray()
        (history.takeLast(MAX_CANDLES - 1) + listOfNotNull(forming)).takeLast(MAX_CANDLES).forEach { candle ->
            candles.put(JSONArray().put(candle.x).put(candle.open).put(candle.high)
                .put(candle.low).put(candle.close).put(candle.trackId))
        }
        rows.put(JSONObject()
            .put("id", id)
            .put("pair", pair.trim().uppercase(Locale.ROOT))
            .put("target", targetIntervalId)
            .put("direction", decision.signal)
            .put("strategy", decision.strategyName)
            .put("regime", decision.marketRegime)
            .put("strength", decision.strengthScore)
            .put("reason", decision.reason.take(220))
            .put("candles", candles)
            // The source track is the pre-entry forming candle. The target track
            // is bound later, only after the chart enters the exact target minute.
            .put("sourceTrackId", forming?.trackId ?: 0L)
            .put("targetTrackId", 0L)
            .put("status", "PENDING")
            .put("outcome", "")
            .put("created", System.currentTimeMillis()))
        val bounded = JSONArray()
        val start = (rows.length() - MAX_ROWS).coerceAtLeast(0)
        for (i in start until rows.length()) bounded.put(rows.getJSONObject(i))
        prefs.edit().putString(KEY_ROWS, bounded.toString()).apply()
    }

    /**
     * Bind the target candle's visual identity only inside its own M1 interval.
     * A same-minute candle that still carries the source track ID is rejected.
     * If tracking changes identity again before close, the replay row is invalidated.
     */
    @Synchronized
    fun bindTargetTrack(
        context: Context,
        pair: String,
        observedIntervalId: Long,
        formingTrackId: Long
    ) {
        if (pair.isBlank() || pair.equals("غير محدد", ignoreCase = true) ||
            observedIntervalId <= 0L || formingTrackId <= 0L
        ) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val rows = readJson(prefs.getString(KEY_ROWS, null))
        val cleanPair = pair.trim().uppercase(Locale.ROOT)
        var changed = false
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            if (row.optString("pair") != cleanPair ||
                row.optString("status") != "PENDING" ||
                row.optLong("target") != observedIntervalId
            ) continue
            val targetTrack = PaperOutcomeEvaluator.targetTrackForInterval(
                row.optLong("target"),
                observedIntervalId,
                row.optLong("sourceTrackId"),
                formingTrackId
            ) ?: continue
            val existingTrack = row.optLong("targetTrackId")
            when {
                existingTrack <= 0L -> {
                    row.put("targetTrackId", targetTrack)
                    changed = true
                }
                existingTrack != targetTrack -> {
                    row.put("status", "STALE").put("outcome", "TARGET_TRACK_CHANGED")
                    changed = true
                }
            }
        }
        if (changed) prefs.edit().putString(KEY_ROWS, rows.toString()).apply()
    }

    @Synchronized
    fun resolveMatured(
        context: Context,
        pair: String,
        observedIntervalId: Long,
        latestClosedCandle: VisualCandle?
    ) {
        if (latestClosedCandle == null || pair.isBlank() || observedIntervalId <= 0L) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val rows = readJson(prefs.getString(KEY_ROWS, null))
        var changed = false
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            if (row.optString("pair") != pair.trim().uppercase(Locale.ROOT) ||
                row.optString("status") != "PENDING" ||
                observedIntervalId <= row.optLong("target")
            ) continue
            if (observedIntervalId != row.optLong("target") + 1L) {
                row.put("status", "STALE").put("outcome", "TARGET_BAR_MISSED")
                changed = true
                continue
            }
            val expectedTargetTrackId = row.optLong("targetTrackId")
            // If the target track was never observed or this is a different bar,
            // keep the row pending until the next interval marks it stale. Never
            // score a neighbouring candle as the outcome of this signal.
            if (expectedTargetTrackId <= 0L ||
                !PaperOutcomeEvaluator.isTargetCandleObserved(
                    expectedTargetTrackId, latestClosedCandle.trackId
                )
            ) continue
            val outcome = PaperOutcomeEvaluator.evaluateTargetCandle(
                row.optString("direction"), latestClosedCandle
            )
            if (outcome in setOf("WIN", "LOSS", "DRAW")) {
                row.put("status", "RESOLVED").put("outcome", outcome)
                row.put("resolved", System.currentTimeMillis())
                changed = true
            } else {
                row.put("status", "STALE").put("outcome", "INVALID_TARGET_BAR")
                changed = true
            }
        }
        if (changed) prefs.edit().putString(KEY_ROWS, rows.toString()).apply()
    }

    fun summary(context: Context, pair: String): SignalReplaySummary {
        val cleanPair = pair.trim().uppercase(Locale.ROOT)
        val rows = readJson(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ROWS, null))
        var total = 0
        var wins = 0
        var losses = 0
        var pending = 0
        var latest = "—"
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            if (row.optString("pair") != cleanPair) continue
            total++
            when (row.optString("outcome")) {
                "WIN" -> wins++
                "LOSS" -> losses++
            }
            if (row.optString("status") == "PENDING") pending++
            latest = row.optString("strategy", latest) + " / " + row.optString("outcome", "PENDING")
        }
        return SignalReplaySummary(total, wins, losses, pending, latest)
    }

    /** Includes the archived pre-entry close sequence and the saved decision reason for manual replay. */
    fun recentReplayText(context: Context, pair: String, limit: Int = 5): String {
        val cleanPair = pair.trim().uppercase(Locale.ROOT)
        val rows = readJson(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ROWS, null))
        val latest = mutableListOf<String>()
        for (i in rows.length() - 1 downTo 0) {
            val row = rows.optJSONObject(i) ?: continue
            if (row.optString("pair") != cleanPair) continue
            val candles = row.optJSONArray("candles") ?: JSONArray()
            val closeValues = (candles.length() - 5).coerceAtLeast(0).let { start ->
                (start until candles.length()).mapNotNull { index ->
                    candles.optJSONArray(index)?.optDouble(4)?.takeIf { it.isFinite() }
                }
            }
            val closesText = closeValues.joinToString(",") {
                String.format(Locale.US, "%.2f", it)
            }
            latest += row.optString("strategy") + " " + row.optString("direction") +
                " → " + row.optString("outcome", "PENDING") +
                "؛ إغلاقات ما قبل الدخول [" + closesText + "]؛ سبب: " +
                row.optString("reason", "").take(70)
            if (latest.size >= limit.coerceIn(1, 10)) break
        }
        return latest.joinToString(" | ").ifBlank { "لا توجد سجلات إعادة عرض." }
    }

    internal fun evaluateReplayOutcome(direction: String, target: VisualCandle): String =
        PaperOutcomeEvaluator.evaluateTargetCandle(direction, target)

    private fun readJson(raw: String?): JSONArray = try {
        JSONArray(raw ?: "[]")
    } catch (_: Exception) {
        JSONArray()
    }
}

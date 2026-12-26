package com.quotexauto.omega

import android.content.Context

object SignalStore {
    private const val PREFS = "quotex_auto_prefs"
    private const val SEEN_IDS = "seen_signal_ids"

    fun saveIfNew(context: Context, signal: Signal): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val seen = prefs.getStringSet(SEEN_IDS, emptySet())?.toMutableSet() ?: mutableSetOf()
        if (signal.id in seen) {
            prefs.edit()
                .putInt("duplicateCount", prefs.getInt("duplicateCount", 0) + 1)
                .putString("lastStatus", "Ignored duplicate signal: ${signal.pair} · ${signal.entryTime}")
                .apply()
            return false
        }
        seen.add(signal.id)
        while (seen.size > 120) seen.remove(seen.first())
        prefs.edit()
            .putStringSet(SEEN_IDS, seen)
            .putString("pair", signal.pair)
            .putString("timeframe", signal.timeframe)
            .putString("entryTime", signal.entryTime)
            .putString("direction", signal.direction)
            .putString("raw", signal.rawText)
            .putString("source", signal.source)
            .putString("payout", signal.payout)
            .putLong("entryEpoch", signal.entryEpochMillis)
            .putLong("receivedAt", signal.receivedAtMillis)
            .putString("signalId", signal.id)
            .putInt("acceptedCount", prefs.getInt("acceptedCount", 0) + 1)
            .putString("lastStatus", "Signal accepted from ${signal.source}")
            .apply()
        return true
    }

    fun load(context: Context): Signal? {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val pair = p.getString("pair", null) ?: return null
        return Signal(
            pair = pair,
            timeframe = p.getString("timeframe", "M1") ?: "M1",
            entryTime = p.getString("entryTime", "--:--") ?: "--:--",
            direction = p.getString("direction", "—") ?: "—",
            rawText = p.getString("raw", "") ?: "",
            entryEpochMillis = p.getLong("entryEpoch", 0L),
            receivedAtMillis = p.getLong("receivedAt", 0L),
            source = p.getString("source", "@EyadTraderBot") ?: "@EyadTraderBot",
            payout = p.getString("payout", null)
        )
    }

    fun recordRejected(context: Context, reason: String) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        p.edit()
            .putInt("rejectedCount", p.getInt("rejectedCount", 0) + 1)
            .putString("lastStatus", reason)
            .apply()
    }

    fun setStatus(context: Context, status: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString("lastStatus", status).apply()
    }

    fun acceptedCount(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("acceptedCount", 0)
    fun rejectedCount(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("rejectedCount", 0)
    fun duplicateCount(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("duplicateCount", 0)
    fun lastStatus(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("lastStatus", "Waiting for a signal") ?: "Waiting for a signal"

    fun setOverlayEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("overlayEnabled", enabled).apply()
    }

    fun isOverlayEnabled(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("overlayEnabled", false)
}

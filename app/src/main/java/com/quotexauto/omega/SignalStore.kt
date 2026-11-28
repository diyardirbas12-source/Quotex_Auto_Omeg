package com.quotexauto.omega
import android.content.Context
object SignalStore {
    private const val PREFS = "quotex_auto_prefs"
    fun save(context: Context, s: Signal) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("pair", s.pair).putString("timeframe", s.timeframe)
            .putString("entryTime", s.entryTime).putString("direction", s.direction)
            .putString("raw", s.rawText).apply()
    }
    fun load(context: Context): Signal? {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val pair = p.getString("pair", null) ?: return null
        return Signal(pair, p.getString("timeframe", "M1") ?: "M1",
            p.getString("entryTime", "--:--") ?: "--:--",
            p.getString("direction", "—") ?: "—", p.getString("raw", "") ?: "")
    }
}

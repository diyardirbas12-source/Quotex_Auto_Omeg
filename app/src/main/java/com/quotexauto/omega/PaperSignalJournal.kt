package com.quotexauto.omega

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.Locale
import kotlin.math.roundToInt

data class PaperJournalSummary(
    val total: Int = 0,
    val resolved: Int = 0,
    val wins: Int = 0,
    val losses: Int = 0,
    val draws: Int = 0,
    val pending: Int = 0,
    val winRatePercent: Double? = null,
    val recentRows: List<String> = emptyList(),
    val strategyRows: List<String> = emptyList()
)

object PaperOutcomeEvaluator {
    fun evaluate(direction: String, entryValue: Double, exitValue: Double): String {
        if (kotlin.math.abs(exitValue - entryValue) < 0.0001) return "DRAW"
        val won = when (direction) {
            "UP" -> exitValue > entryValue
            "DOWN" -> exitValue < entryValue
            else -> false
        }
        return if (won) "WIN" else "LOSS"
    }
}

/**
 * Local paper journal only. It never submits orders to Quotex.
 * An open record is resolved when a different closed-candle signature is detected.
 * The exit is the next detected closed candle's relative chart coordinate (0..100),
 * not an exact broker quote. It is an indicative visual replay, not an account ledger.
 */
object PaperSignalJournal {
    private const val DB_NAME = "q_lens_paper_journal.db"
    private const val DB_VERSION = 2
    private const val TABLE = "paper_signals"

    @Synchronized
    fun onAnalysis(
        context: Context,
        decision: IndicatorDecision,
        closedCloses: List<Double>,
        now: Long = System.currentTimeMillis(),
        recordNewSignal: Boolean = true
    ) {
        if (closedCloses.size < 2) return
        val latestValue = closedCloses.last()
        val key = candleKey(closedCloses)
        val helper = JournalDb(context.applicationContext)
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val pending = db.rawQuery(
                "SELECT id, direction, entry_value, source_key FROM $TABLE WHERE status='PENDING'",
                null
            )
            val updates = mutableListOf<Triple<Long, String, Double>>()
            pending.use {
                while (it.moveToNext()) {
                    val id = it.getLong(0)
                    val direction = it.getString(1)
                    val entry = it.getDouble(2)
                    val sourceKey = it.getString(3)
                    if (sourceKey != key) updates.add(Triple(id, direction, entry))
                }
            }

            updates.forEach { (id, direction, entry) ->
                val values = ContentValues().apply {
                    put("status", "RESOLVED")
                    put("outcome", PaperOutcomeEvaluator.evaluate(direction, entry, latestValue))
                    put("exit_value", latestValue)
                    put("resolved_at", now)
                }
                db.update(TABLE, values, "id=?", arrayOf(id.toString()))
            }

            if (recordNewSignal && (decision.signal == "UP" || decision.signal == "DOWN")) {
                val values = ContentValues().apply {
                    put("source_key", key)
                    put("created_at", now)
                    put("direction", decision.signal)
                    put("strength", decision.strengthScore)
                    put("strategy_name", decision.strategyName)
                    put("entry_value", latestValue)
                    put("status", "PENDING")
                }
                db.insertWithOnConflict(TABLE, null, values, SQLiteDatabase.CONFLICT_IGNORE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
            helper.close()
        }
    }

    @Synchronized
    fun readSummary(context: Context): PaperJournalSummary {
        val helper = JournalDb(context.applicationContext)
        val db = helper.readableDatabase
        try {
            var total = 0
            var resolved = 0
            var wins = 0
            var losses = 0
            var draws = 0
            var pending = 0
            db.rawQuery(
                "SELECT COUNT(*), " +
                    "SUM(CASE WHEN status='RESOLVED' THEN 1 ELSE 0 END), " +
                    "SUM(CASE WHEN outcome='WIN' THEN 1 ELSE 0 END), " +
                    "SUM(CASE WHEN outcome='LOSS' THEN 1 ELSE 0 END), " +
                    "SUM(CASE WHEN outcome='DRAW' THEN 1 ELSE 0 END), " +
                    "SUM(CASE WHEN status='PENDING' THEN 1 ELSE 0 END) FROM $TABLE",
                null
            ).use {
                if (it.moveToFirst()) {
                    total = it.getInt(0)
                    resolved = it.getInt(1)
                    wins = it.getInt(2)
                    losses = it.getInt(3)
                    draws = it.getInt(4)
                    pending = it.getInt(5)
                }
            }

            val recent = mutableListOf<String>()
            db.rawQuery(
                "SELECT direction, strength, status, outcome, created_at, strategy_name FROM $TABLE WHERE strategy_name IN (?,?) ORDER BY id DESC LIMIT 8",
                arrayOf(StrategyEngine.SIMPLE_MOMENTUM, StrategyEngine.LEGACY_SIMPLE_MOMENTUM)
            ).use {
                while (it.moveToNext()) {
                    val direction = it.getString(0)
                    val strength = it.getInt(1)
                    val status = it.getString(2)
                    val outcome = it.getString(3) ?: "قيد الانتظار"
                    val time = java.text.SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                        .format(java.util.Date(it.getLong(4)))
                    val strategy = it.getString(5) ?: "غير محددة"
                    val label = when {
                        status == "PENDING" -> "معلّقة"
                        outcome == "WIN" -> "نجاح"
                        outcome == "LOSS" -> "خسارة"
                        else -> "تعادل"
                    }
                    recent.add("$time · $direction · $strategy · قوة $strength/100 · $label")
                }
            }
            val strategyRows = mutableListOf<String>()
            db.rawQuery(
                "SELECT strategy_name, COUNT(*), " +
                    "SUM(CASE WHEN outcome='WIN' THEN 1 ELSE 0 END), " +
                    "SUM(CASE WHEN outcome='LOSS' THEN 1 ELSE 0 END), " +
                    "SUM(CASE WHEN outcome='DRAW' THEN 1 ELSE 0 END) " +
                    "FROM $TABLE WHERE status='RESOLVED' AND strategy_name IN (?,?) GROUP BY strategy_name ORDER BY strategy_name",
                arrayOf(StrategyEngine.SIMPLE_MOMENTUM, StrategyEngine.LEGACY_SIMPLE_MOMENTUM)
            ).use {
                while (it.moveToNext()) {
                    val name = it.getString(0) ?: "غير محددة"
                    val count = it.getInt(1)
                    val strategyWins = it.getInt(2)
                    val strategyLosses = it.getInt(3)
                    val strategyDraws = it.getInt(4)
                    val decided = strategyWins + strategyLosses
                    val rate = if (decided > 0) String.format(Locale.US, "%.1f%%", strategyWins * 100.0 / decided) else "—"
                    strategyRows.add("$name: $count محكومة · نجاح $strategyWins · خسارة $strategyLosses · تعادل $strategyDraws · $rate")
                }
            }

            val decisive = wins + losses
            return PaperJournalSummary(
                total = total,
                resolved = resolved,
                wins = wins,
                losses = losses,
                draws = draws,
                pending = pending,
                winRatePercent = if (decisive > 0) wins * 100.0 / decisive else null,
                recentRows = recent,
                strategyRows = strategyRows
            )
        } finally {
            helper.close()
        }
    }

    private fun candleKey(closes: List<Double>): String {
        val suffix = closes.takeLast(4).joinToString(",") {
            String.format(Locale.US, "%.1f", it)
        }
        return closes.size.toString() + ":" + suffix
    }

    private class JournalDb(context: Context) :
        SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE $TABLE (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                    "source_key TEXT NOT NULL UNIQUE," +
                    "created_at INTEGER NOT NULL," +
                    "direction TEXT NOT NULL," +
                    "strength INTEGER NOT NULL," +
                    "strategy_name TEXT NOT NULL DEFAULT 'غير محددة'," +
                    "entry_value REAL NOT NULL," +
                    "status TEXT NOT NULL," +
                    "outcome TEXT," +
                    "exit_value REAL," +
                    "resolved_at INTEGER)"
            )
            db.execSQL("CREATE INDEX idx_paper_status ON $TABLE(status)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) {
                db.execSQL("ALTER TABLE $TABLE ADD COLUMN strategy_name TEXT NOT NULL DEFAULT 'غير محددة'")
            }
        }
    }
}

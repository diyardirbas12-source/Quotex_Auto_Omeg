package com.quotexauto.omega

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.Locale
import kotlin.math.abs

data class PaperJournalSummary(
    val total: Int = 0,
    val resolved: Int = 0,
    val wins: Int = 0,
    val losses: Int = 0,
    val draws: Int = 0,
    val pending: Int = 0,
    val stale: Int = 0,
    val winRatePercent: Double? = null,
    val recentRows: List<String> = emptyList(),
    val strategyRows: List<String> = emptyList(),
    val pairRows: List<String> = emptyList(),
    val performancePoints: List<Float> = emptyList(),
    val activePair: String = "غير محدد",
    val trainedExamples: Int = 0,
    val adaptiveWeightsActive: Boolean = false
)

data class PaperStrategyPerformance(
    val strategyName: String,
    val marketRegime: String,
    val wins: Int,
    val losses: Int
) {
    val decisiveSamples: Int get() = wins + losses
    val winRate: Double get() = if (decisiveSamples == 0) 0.0 else wins.toDouble() / decisiveSamples
}
data class PaperPairStrategyPerformance(
    val pair: String,
    val strategyName: String,
    val wins: Int,
    val losses: Int,
    val draws: Int
) {
    val decisiveSamples: Int get() = wins + losses
    val observedSamples: Int get() = decisiveSamples + draws
    val winRatePercent: Double?
        get() = if (decisiveSamples == 0) null else wins * 100.0 / decisiveSamples
    val sampleLabel: String
        get() = when {
            decisiveSamples < 30 -> "عينة صغيرة"
            decisiveSamples < 100 -> "عينة متوسطة"
            else -> "عينة أوسع"
        }
}

object PaperOutcomeEvaluator {
    fun evaluate(direction: String, entryValue: Double, exitValue: Double): String {
        if (direction !in setOf("UP", "DOWN") ||
            !entryValue.isFinite() || !exitValue.isFinite()
        ) return "INVALID"
        if (abs(exitValue - entryValue) < 0.0001) return "DRAW"
        val won = if (direction == "UP") exitValue > entryValue else exitValue < entryValue
        return if (won) "WIN" else "LOSS"
    }

    fun evaluateTargetCandle(direction: String, candle: VisualCandle): String {
        if (direction !in setOf("UP", "DOWN")) return "INVALID"
        // OHLC is read from one screenshot, so opening and closing values share
        // the same chart scale even when the platform auto-rescales between frames.
        val actualDirection = CandleOutcomeMath.direction(
            candle.open, candle.high, candle.low, candle.close
        ) ?: return "INVALID"
        if (actualDirection == 0) return "DRAW"
        val won = (direction == "UP" && actualDirection > 0) ||
            (direction == "DOWN" && actualDirection < 0)
        return if (won) "WIN" else "LOSS"
    }

    fun isMature(nowMillis: Long, expiryMillis: Long): Boolean =
        expiryMillis > 0L && nowMillis >= expiryMillis

    /** A changed screenshot signature is insufficient; resolve only the exact target candle. */
    fun isTargetCandleObserved(expectedTrackId: Long, latestClosedTrackId: Long): Boolean =
        expectedTrackId > 0L && latestClosedTrackId == expectedTrackId

    /**
     * Positive marker: the entry was confirmed after the target candle opened,
     * so its track is already known. Negative marker: preparation was recorded
     * before the target interval and the target track must be bound after rollover.
     */
    fun targetTrackMarkerForSignal(
        targetIntervalId: Long,
        observedIntervalId: Long,
        observedTrackId: Long
    ): Long? {
        if (targetIntervalId <= 0L || observedTrackId <= 0L) return null
        return if (observedIntervalId > 0L && targetIntervalId == observedIntervalId) {
            observedTrackId
        } else {
            -observedTrackId
        }
    }

    /** Bind only the forming candle observed during the exact target minute. */
    fun targetTrackForInterval(
        expectedIntervalId: Long,
        observedIntervalId: Long,
        sourceTrackId: Long,
        formingTrackId: Long
    ): Long? = formingTrackId.takeIf {
        expectedIntervalId > 0L && observedIntervalId == expectedIntervalId &&
            sourceTrackId > 0L && formingTrackId > 0L && formingTrackId != sourceTrackId
    }
}

/**
 * Local paper journal only; no broker balance or order execution is accessed.
 * Each signal is associated with its intended M1 interval and is not resolved
 * until that interval has elapsed and a changed closed-candle signature exists.
 * Entry/exit values are screen-relative chart coordinates, not broker OHLC quotes.
 */
object PaperSignalJournal {
    private const val DB_NAME = "q_lens_paper_journal.db"
    private const val DB_VERSION = 9
    private const val TABLE = "paper_signals"
    private const val SETTINGS = "q_lens_journal_settings"
    private val TRACKED_STRATEGY_NAMES: List<String> by lazy {
        (
            listOf(
                M1AlligatorStrategy.STRATEGY_NAME,
                TrioStrategyEngine.ALLIGATOR.title,
                MacdHistogramIndependentStrategy.NAME,
                SupertrendIndependentStrategy.NAME,
                BollingerBandsOnlyStrategy.NAME,
                MovingAverageOnlyStrategy.NAME
            ) + IndependentStrategyCatalogue.names()
        ).distinct()
    }
    private val TRACKED_STRATEGY_FILTER: String by lazy {
        "strategy_name IN (" + TRACKED_STRATEGY_NAMES.joinToString(",") { "?" } + ")"
    }

    private fun trackedStrategyArgs() = TRACKED_STRATEGY_NAMES.toTypedArray()

    internal fun isTrackedStrategy(strategyName: String): Boolean =
        strategyName in TRACKED_STRATEGY_NAMES

    fun activePair(context: Context): String = context.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE)
        .getString("active_pair", "غير محدد") ?: "غير محدد"

    fun setActivePair(context: Context, value: String): String {
        val clean = value.trim().uppercase(Locale.ROOT).replace(Regex("\\s+"), " ")
        require(clean.length in 3..24 && clean.matches(Regex("[A-Z0-9 ./_()\\-]+"))) {
            "اكتب اسم الزوج بحروف وأرقام فقط، مثل EUR/USD أو EUR/USD OTC"
        }
        val app = context.applicationContext
        val previous = activePair(app)
        if (previous != clean && previous != "غير محدد") {
            invalidatePendingForPair(app, previous)
        }
        app.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE).edit()
            .putString("active_pair", clean).apply()
        return clean
    }

    /** Old pending signals cannot be scored against a different chart after pair switching. */
    @Synchronized
    fun invalidatePendingForPair(context: Context, pair: String) {
        val helper = JournalDb(context.applicationContext)
        try {
            val values = ContentValues().apply { put("status", "STALE") }
            helper.writableDatabase.update(
                TABLE, values, "pair=? AND status='PENDING'", arrayOf(pair)
            )
        } finally {
            helper.close()
        }
    }

    /** Pending rows are session-bound; a new screen-capture session cannot safely resolve them. */
    @Synchronized
    fun invalidateAllPending(context: Context) {
        val helper = JournalDb(context.applicationContext)
        try {
            val values = ContentValues().apply { put("status", "STALE") }
            helper.writableDatabase.update(TABLE, values, "status='PENDING'", null)
        } finally {
            helper.close()
        }
    }

    private data class PendingRecord(
        val id: Long,
        val direction: String,
        val entry: Double,
        val entryKey: String,
        val targetTrackId: Long,
        val targetInterval: Long,
        val expiresAt: Long,
        val trend: Double,
        val momentum: Double,
        val priceAction: Double,
        val secondary: Double,
        val pair: String,
        val mlFeatures: String,
        val mlProbabilityUp: Double,
        val strategy: String,
        val marketRegime: String
    )

    private data class LearnedOutcome(
        val strategy: String,
        val pair: String,
        val marketRegime: String,
        val outcome: String
    )

    @Synchronized
    fun onAnalysis(
        context: Context,
        decision: IndicatorDecision,
        closedCloses: List<Double>,
        now: Long = System.currentTimeMillis(),
        recordNewSignal: Boolean = true,
        targetIntervalId: Long = Long.MIN_VALUE,
        entryValue: Double? = null,
        expiresAt: Long = now + 60_000L,
        displayNow: Long = System.currentTimeMillis(),
        closedCandles: List<VisualCandle> = emptyList(),
        targetTrackId: Long = 0L,
        observedIntervalId: Long = Long.MIN_VALUE
    ) {
        if (closedCloses.size < 2 || closedCloses.any { !it.isFinite() }) return
        val selectedPair = activePair(context.applicationContext)
        val mlFeatureJson = ""
        val learnedOutcomes = mutableListOf<LearnedOutcome>()
        val latestValue = closedCloses.last()
        val key = candleKey(closedCloses, closedCandles)
        val safeEntryValue = (entryValue ?: latestValue).takeIf { it.isFinite() }
        val helper = JournalDb(context.applicationContext)
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val pending = db.rawQuery(
                "SELECT id, direction, entry_value, entry_key, target_track_id, target_interval, expires_at, " +
                    "trend_feature, momentum_feature, price_feature, secondary_feature, " +
                    "pair, ml_features, ml_probability_up, strategy_name, market_regime FROM $TABLE " +
                    "WHERE status='PENDING' AND pair=? AND $TRACKED_STRATEGY_FILTER",
                arrayOf(selectedPair, *trackedStrategyArgs())
            )
            val records = mutableListOf<PendingRecord>()
            pending.use {
                while (it.moveToNext()) {
                    records.add(
                        PendingRecord(
                            id = it.getLong(0),
                            direction = it.getString(1),
                            entry = it.getDouble(2),
                            entryKey = it.getString(3) ?: "",
                            targetTrackId = it.getLong(4),
                            targetInterval = it.getLong(5),
                            expiresAt = it.getLong(6),
                            trend = it.getDouble(7),
                            momentum = it.getDouble(8),
                            priceAction = it.getDouble(9),
                            secondary = it.getDouble(10),
                            pair = it.getString(11) ?: selectedPair,
                            mlFeatures = it.getString(12) ?: "",
                            mlProbabilityUp = it.getDouble(13),
                            strategy = it.getString(14) ?: MovingAverageOnlyStrategy.NAME,
                            marketRegime = it.getString(15) ?: "UNCLASSIFIED"
                        )
                    )
                }
            }

            records.forEach { record ->
                // A signal is published before its target minute starts. Bind the
                // target's track identity only after that exact minute is visible;
                // never reuse the pre-entry forming candle's identity.
                // Negative IDs encode the pre-entry/source candle. The target
                // can be bound only to a different track observed during its own
                // minute, never to the stale chart frame around the boundary.
                val sourceTrackId = (-record.targetTrackId).takeIf { record.targetTrackId < 0L } ?: 0L
                val observedTargetTrack = PaperOutcomeEvaluator.targetTrackForInterval(
                    record.targetInterval, observedIntervalId, sourceTrackId, targetTrackId
                )
                if (record.targetTrackId < 0L && observedTargetTrack != null) {
                    db.update(
                        TABLE,
                        ContentValues().apply { put("target_track_id", observedTargetTrack) },
                        "id=? AND status='PENDING' AND target_track_id<0",
                        arrayOf(record.id.toString())
                    )
                }

                // Allow up to one minute after expiry for the exact target bar to
                // appear as a completed candle in the screen capture.
                if (PaperOutcomeEvaluator.isMature(now, record.expiresAt)) {
                    val withinTargetCandleGrace = now - record.expiresAt < 60_000L
                    val expectedTargetTrackId = record.targetTrackId.takeIf { it > 0L }
                        ?: observedTargetTrack ?: 0L
                    val latestClosedTrackId = closedCandles.lastOrNull()?.trackId ?: 0L
                    val exactTargetCandleObserved = PaperOutcomeEvaluator.isTargetCandleObserved(
                        expectedTargetTrackId, latestClosedTrackId
                    )
                    val targetCandle = if (withinTargetCandleGrace && exactTargetCandleObserved) {
                        closedCandles.lastOrNull { it.trackId == expectedTargetTrackId }
                    } else null
                    if (withinTargetCandleGrace && targetCandle != null) {
                        val outcome = PaperOutcomeEvaluator.evaluateTargetCandle(
                            record.direction, targetCandle
                        )
                        val values = ContentValues().apply {
                            put("status", if (outcome == "INVALID") "STALE" else "RESOLVED")
                            if (outcome == "INVALID") putNull("outcome")
                            else put("outcome", outcome)
                            if (outcome != "INVALID") {
                                put("exit_value", targetCandle.close)
                                put("resolved_at", displayNow)
                            }
                        }
                        val changed = db.update(TABLE, values, "id=?", arrayOf(record.id.toString()))
                        if (changed > 0 && (outcome == "WIN" || outcome == "LOSS")) {
                            learnedOutcomes += LearnedOutcome(
                                record.strategy, record.pair, record.marketRegime, outcome
                            )
                        }
                    } else if (!withinTargetCandleGrace) {
                        // Do not leave an unobservable/missing target candle pending forever.
                        val values = ContentValues().apply {
                            put("status", "STALE")
                            putNull("outcome")
                        }
                        db.update(TABLE, values, "id=?", arrayOf(record.id.toString()))
                    }
                }
            }

            if (recordNewSignal && safeEntryValue != null && targetTrackId > 0L &&
                isTrackedStrategy(decision.strategyName) &&
                (decision.signal == "UP" || decision.signal == "DOWN")) {
                val target = if (targetIntervalId == Long.MIN_VALUE) now / 60_000L else targetIntervalId
                val targetTrackMarker = PaperOutcomeEvaluator.targetTrackMarkerForSignal(
                    target, observedIntervalId, targetTrackId
                ) ?: -targetTrackId
                val signalKey = "$key:$target"
                val values = ContentValues().apply {
                    put("source_key", signalKey)
                    put("pair", selectedPair)
                    put("entry_key", key)
                    // Positive means the target track is already known at the confirmed entry;
                    // negative means a pre-open source track that must be rebound after rollover.
                    put("target_track_id", targetTrackMarker)
                    put("target_interval", target)
                    put("expires_at", expiresAt)
                    put("created_at", displayNow)
                    put("direction", decision.signal)
                    put("strength", decision.strengthScore)
                    put("strategy_name", decision.strategyName)
                    put("market_regime", decision.marketRegime)
                    put("entry_value", safeEntryValue)
                    put("trend_feature", decision.trendFeature)
                    put("momentum_feature", decision.momentumFeature)
                    put("price_feature", decision.priceActionFeature)
                    put("secondary_feature", decision.secondaryFeature)
                    put("ml_features", mlFeatureJson)
                    put("ml_probability_up", decision.modelPrediction?.probabilityUp ?: -1.0)
                    put("status", "PENDING")
                }
                db.insertWithOnConflict(TABLE, null, values, SQLiteDatabase.CONFLICT_IGNORE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
            helper.close()
        }
        learnedOutcomes.forEach { learned ->
            val option = AtlasStrategyCatalogue.byName(learned.strategy)
            if (option != null) {
                IndependentStrategyAdaptiveLearner.recordOutcome(
                    context, option.id, learned.pair, learned.marketRegime, learned.outcome
                )
            }
            val setupKey = when (learned.strategy) {
                MovingAverageOnlyStrategy.NAME -> MovingAverageOnlyStrategy.SETUP_KEY
                BollingerBandsOnlyStrategy.NAME -> BollingerBandsOnlyStrategy.SETUP_KEY
                M1AlligatorStrategy.STRATEGY_NAME -> M1AlligatorStrategy.SETUP_KEY
                else -> null
            }
            if (setupKey != null) {
                BollingerMaAdaptiveLearner.recordOutcome(
                    context, setupKey, learned.pair, learned.outcome
                )
            }
        }
    }

    /**
     * Chronological, pair/strategy/regime-specific observations for calibration and drift checks.
     * Only mature decisive paper outcomes are returned; each strategy/regime is capped independently.
     */
    @Synchronized
    fun readStrategyObservations(
        context: Context,
        pair: String,
        perStrategyRegimeLimit: Int = 100
    ): List<StrategyOutcomeObservation> {
        val cleanPair = pair.trim().uppercase(Locale.ROOT)
        if (cleanPair.isBlank() || cleanPair == "غير محدد") return emptyList()
        val limit = perStrategyRegimeLimit.coerceIn(1, 300)
        val helper = JournalDb(context.applicationContext)
        try {
            val grouped = linkedMapOf<Pair<String, String>, MutableList<StrategyOutcomeObservation>>()
            helper.readableDatabase.rawQuery(
                "SELECT strategy_name, market_regime, strength, outcome, created_at FROM $TABLE " +
                    "WHERE status='RESOLVED' AND pair=? AND outcome IN ('WIN','LOSS') " +
                    "AND $TRACKED_STRATEGY_FILTER ORDER BY id DESC LIMIT 10000",
                arrayOf(cleanPair, *trackedStrategyArgs())
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val strategy = cursor.getString(0)?.takeIf { it.isNotBlank() } ?: continue
                    val regime = cursor.getString(1)?.takeIf { it.isNotBlank() } ?: "UNCLASSIFIED"
                    val outcome = cursor.getString(3)?.takeIf { it == "WIN" || it == "LOSS" } ?: continue
                    val key = strategy to regime
                    val rows = grouped.getOrPut(key) { mutableListOf() }
                    if (rows.size < limit) {
                        rows += StrategyOutcomeObservation(
                            strategyName = strategy,
                            marketRegime = regime,
                            setupScore = cursor.getInt(2).coerceIn(0, 100),
                            outcome = outcome,
                            timestampMillis = cursor.getLong(4)
                        )
                    }
                }
            }
            // Query order is newest-first; return each isolated history oldest-first.
            return grouped.values.flatMap { rows -> rows.asReversed() }
        } finally {
            helper.close()
        }
    }

    @Synchronized
    fun readStrategyPerformance(
        context: Context,
        pair: String
    ): List<PaperStrategyPerformance> {
        val app = context.applicationContext
        val helper = JournalDb(app)
        try {
            // Keep the latest 100 decisive outcomes for each engine/regime.
            // This rolling window allows a strategy to recover after manual re-testing.
            val grouped = linkedMapOf<Pair<String, String>, MutableList<String>>()
            helper.readableDatabase.rawQuery(
                "SELECT strategy_name, market_regime, outcome FROM $TABLE " +
                    "WHERE status='RESOLVED' AND pair=? AND outcome IN ('WIN','LOSS') " +
                    "AND $TRACKED_STRATEGY_FILTER ORDER BY id DESC LIMIT 10000",
                arrayOf(pair, *trackedStrategyArgs())
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val name = cursor.getString(0) ?: continue
                    val regime = cursor.getString(1) ?: "UNCLASSIFIED"
                    val outcome = cursor.getString(2) ?: continue
                    val key = name to regime
                    val values = grouped.getOrPut(key) { mutableListOf() }
                    if (values.size < 100) values.add(outcome)
                }
            }
            return grouped.map { (key, outcomes) ->
                PaperStrategyPerformance(
                    strategyName = key.first,
                    marketRegime = key.second,
                    wins = outcomes.count { it == "WIN" },
                    losses = outcomes.count { it == "LOSS" }
                )
            }
        } finally {
            helper.close()
        }
    }

    @Synchronized
    fun readSummary(context: Context): PaperJournalSummary {
        val app = context.applicationContext
        val helper = JournalDb(app)
        val db = helper.readableDatabase
        try {
            var total = 0
            var resolved = 0
            var wins = 0
            var losses = 0
            var draws = 0
            var pending = 0
            var stale = 0

            db.rawQuery(
                "SELECT COUNT(*), " +
                    "SUM(CASE WHEN status='RESOLVED' THEN 1 ELSE 0 END), " +
                    "SUM(CASE WHEN outcome='WIN' THEN 1 ELSE 0 END), " +
                    "SUM(CASE WHEN outcome='LOSS' THEN 1 ELSE 0 END), " +
                    "SUM(CASE WHEN outcome='DRAW' THEN 1 ELSE 0 END), " +
                    "SUM(CASE WHEN status='PENDING' THEN 1 ELSE 0 END), " +
                    "SUM(CASE WHEN status='STALE' THEN 1 ELSE 0 END) " +
                    "FROM $TABLE WHERE $TRACKED_STRATEGY_FILTER",
                trackedStrategyArgs()
            ).use { cursor ->
                if (cursor.moveToFirst()) {
                    total = cursor.getInt(0)
                    resolved = cursor.getInt(1)
                    wins = cursor.getInt(2)
                    losses = cursor.getInt(3)
                    draws = cursor.getInt(4)
                    pending = cursor.getInt(5)
                    stale = cursor.getInt(6)
                }
            }

            val recent = mutableListOf<String>()
            db.rawQuery(
                "SELECT pair, direction, strength, status, outcome, created_at, strategy_name " +
                    "FROM $TABLE WHERE $TRACKED_STRATEGY_FILTER ORDER BY id DESC LIMIT 8",
                trackedStrategyArgs()
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val pair = cursor.getString(0) ?: "غير محدد"
                    val direction = cursor.getString(1) ?: "SCAN"
                    val strength = cursor.getInt(2)
                    val status = cursor.getString(3) ?: ""
                    val outcome = cursor.getString(4) ?: "قيد الانتظار"
                    val time = java.text.SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                        .format(java.util.Date(cursor.getLong(5)))
                    val strategy = cursor.getString(6) ?: "Standalone Market Strategy"
                    val label = when {
                        status == "PENDING" -> "معلّقة"
                        status == "STALE" -> "مستبعدة"
                        outcome == "WIN" -> "نجاح"
                        outcome == "LOSS" -> "خسارة"
                        outcome == "DRAW" -> "تعادل"
                        else -> "غير محسومة"
                    }
                    recent.add("$time · $pair · $direction · $strategy · قوة $strength/100 · $label")
                }
            }

            val strategyRows = mutableListOf<String>()
            db.rawQuery(
                "SELECT strategy_name, COUNT(*), " +
                    "SUM(CASE WHEN outcome='WIN' THEN 1 ELSE 0 END), " +
                    "SUM(CASE WHEN outcome='LOSS' THEN 1 ELSE 0 END), " +
                    "SUM(CASE WHEN outcome='DRAW' THEN 1 ELSE 0 END) " +
                    "FROM $TABLE WHERE status='RESOLVED' AND $TRACKED_STRATEGY_FILTER " +
                    "GROUP BY strategy_name ORDER BY strategy_name",
                trackedStrategyArgs()
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val name = cursor.getString(0) ?: "Standalone Market Strategy"
                    val count = cursor.getInt(1)
                    val strategyWins = cursor.getInt(2)
                    val strategyLosses = cursor.getInt(3)
                    val strategyDraws = cursor.getInt(4)
                    val decisive = strategyWins + strategyLosses
                    val rate = if (decisive > 0) {
                        String.format(Locale.US, "%.1f%%", strategyWins * 100.0 / decisive)
                    } else "—"
                    strategyRows.add(
                        "$name: $count محكومة · نجاح $strategyWins · خسارة $strategyLosses · تعادل $strategyDraws · $rate"
                    )
                }
            }

            val pairRows = mutableListOf<String>()
            db.rawQuery(
                "SELECT pair, COUNT(*), " +
                    "SUM(CASE WHEN outcome='WIN' THEN 1 ELSE 0 END), " +
                    "SUM(CASE WHEN outcome='LOSS' THEN 1 ELSE 0 END), " +
                    "SUM(CASE WHEN outcome='DRAW' THEN 1 ELSE 0 END) " +
                    "FROM $TABLE WHERE status='RESOLVED' AND $TRACKED_STRATEGY_FILTER " +
                    "GROUP BY pair ORDER BY pair",
                trackedStrategyArgs()
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val pair = cursor.getString(0) ?: "غير محدد"
                    val count = cursor.getInt(1)
                    val pairWins = cursor.getInt(2)
                    val pairLosses = cursor.getInt(3)
                    val pairDraws = cursor.getInt(4)
                    val decisive = pairWins + pairLosses
                    val rate = if (decisive > 0) {
                        String.format(Locale.US, "%.1f%%", pairWins * 100.0 / decisive)
                    } else "—"
                    pairRows.add(
                        "$pair: $count محكومة · نجاح $pairWins · إشارات خاطئة $pairLosses · تعادل $pairDraws · $rate"
                    )
                }
            }

            val performancePoints = mutableListOf<Float>()
            db.rawQuery(
                "SELECT outcome FROM (SELECT id, outcome FROM $TABLE " +
                    "WHERE status='RESOLVED' AND outcome IN ('WIN','LOSS') AND $TRACKED_STRATEGY_FILTER " +
                    "ORDER BY id DESC LIMIT 40) ORDER BY id ASC",
                trackedStrategyArgs()
            ).use { cursor ->
                var cumulative = 0f
                while (cursor.moveToNext()) {
                    cumulative += if (cursor.getString(0) == "WIN") 1f else -1f
                    performancePoints.add(cumulative)
                }
            }

            val decisive = wins + losses
            val trainingPair = activePair(app)
            return PaperJournalSummary(
                total = total,
                resolved = resolved,
                wins = wins,
                losses = losses,
                draws = draws,
                pending = pending,
                stale = stale,
                winRatePercent = if (decisive > 0) wins * 100.0 / decisive else null,
                recentRows = recent,
                strategyRows = strategyRows,
                pairRows = pairRows,
                performancePoints = performancePoints,
                activePair = trainingPair,
                trainedExamples = BollingerMaAdaptiveLearner.sampleCount(app, trainingPair),
                adaptiveWeightsActive = BollingerMaAdaptiveLearner.isAdaptationActive(app, trainingPair)
            )
        } finally {
            helper.close()
        }
    }

    /** Store the net payout ratio actually observed on Quotex for this pair (e.g. 0.80). */
    fun setPairNetPayoutRatio(context: Context, pair: String, ratio: Double) {
        val clean = pair.trim().uppercase(Locale.ROOT).replace(Regex("\\s+"), " ")
        require(clean.length in 3..24 && clean.matches(Regex("[A-Z0-9 ./_()\\-]+"))) {
            "A valid pair must be selected before saving the payout ratio."
        }
        require(ratio.isFinite() && ratio in 0.0..5.0) {
            "Net payout ratio must be a finite value between 0 and 5."
        }
        context.applicationContext.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE)
            .edit().putString("net_payout_ratio_$clean", ratio.toString()).apply()
    }

    fun pairNetPayoutRatio(context: Context, pair: String): Double? {
        if (pair.isBlank() || pair == "غير محدد") return null
        val clean = pair.trim().uppercase(Locale.ROOT).replace(Regex("\\s+"), " ")
        val value = context.applicationContext.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE)
            .getString("net_payout_ratio_$clean", null)
            ?.toDoubleOrNull()
        return value?.takeIf { it.isFinite() && it in 0.0..5.0 }
    }

    /** Pair + selected-engine statistics; draws are not wins or losses. */
    @Synchronized
    fun readStrategyOutcomeMetrics(
        context: Context,
        pair: String,
        strategyName: String
    ): PaperStrategyOutcomeMetrics {
        if (pair.isBlank() || pair == "غير محدد" || strategyName.isBlank()) {
            return PaperPerformanceCalculator.calculate(emptyList(), null)
        }
        val app = context.applicationContext
        val outcomes = mutableListOf<String>()
        val helper = JournalDb(app)
        try {
            helper.readableDatabase.rawQuery(
                "SELECT outcome FROM (SELECT id, outcome FROM $TABLE " +
                    "WHERE status='RESOLVED' AND pair=? AND strategy_name=? " +
                    "AND outcome IN ('WIN','LOSS','DRAW') ORDER BY id DESC LIMIT 5000) " +
                    "ORDER BY id ASC",
                arrayOf(pair, strategyName)
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    cursor.getString(0)?.let(outcomes::add)
                }
            }
        } finally {
            helper.close()
        }
        return PaperPerformanceCalculator.calculate(
            outcomes,
            pairNetPayoutRatio(app, pair)
        )
    }

    /** Per-pair × per-engine outcomes, newest combinations first. */
    @Synchronized
    fun readPairStrategyMatrix(context: Context, limit: Int = 80): List<PaperPairStrategyPerformance> {
        val boundedLimit = limit.coerceIn(1, 300)
        val helper = JournalDb(context.applicationContext)
        try {
            val rows = mutableListOf<PaperPairStrategyPerformance>()
            helper.readableDatabase.rawQuery(
                "SELECT pair, strategy_name, " +
                    "SUM(CASE WHEN outcome='WIN' THEN 1 ELSE 0 END), " +
                    "SUM(CASE WHEN outcome='LOSS' THEN 1 ELSE 0 END), " +
                    "SUM(CASE WHEN outcome='DRAW' THEN 1 ELSE 0 END) " +
                    "FROM $TABLE WHERE status='RESOLVED' " +
                    "AND outcome IN ('WIN','LOSS','DRAW') AND $TRACKED_STRATEGY_FILTER " +
                    "GROUP BY pair, strategy_name ORDER BY MAX(id) DESC LIMIT ?",
                arrayOf(*trackedStrategyArgs(), boundedLimit.toString())
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    rows += PaperPairStrategyPerformance(
                        pair = cursor.getString(0) ?: "غير محدد",
                        strategyName = cursor.getString(1) ?: "محرك غير مسمى",
                        wins = cursor.getInt(2),
                        losses = cursor.getInt(3),
                        draws = cursor.getInt(4)
                    )
                }
            }
            return rows
        } finally {
            helper.close()
        }
    }

    internal fun candleKey(
        closes: List<Double>,
        closedCandles: List<VisualCandle> = emptyList()
    ): String {
        val recentTracks = closedCandles.takeLast(4)
        val suffix = if (recentTracks.size == 4 && recentTracks.all { it.trackId > 0L }) {
            "tracks:" + recentTracks.joinToString(",") { it.trackId.toString() }
        } else {
            // Six decimals avoid conflating small but genuine chart movements
            // that were previously rounded away at two decimals.
            "closes:" + closes.takeLast(4).joinToString(",") {
                String.format(Locale.US, "%.6f", it)
            }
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
                    "pair TEXT NOT NULL DEFAULT 'غير محدد'," +
                    "entry_key TEXT NOT NULL," +
                    "target_track_id INTEGER NOT NULL DEFAULT 0," +
                    "target_interval INTEGER NOT NULL," +
                    "expires_at INTEGER NOT NULL," +
                    "created_at INTEGER NOT NULL," +
                    "direction TEXT NOT NULL," +
                    "strength INTEGER NOT NULL," +
                    "strategy_name TEXT NOT NULL DEFAULT 'غير محددة'," +
                    "market_regime TEXT NOT NULL DEFAULT 'UNCLASSIFIED'," +
                    "entry_value REAL NOT NULL," +
                    "trend_feature REAL NOT NULL DEFAULT 0," +
                    "momentum_feature REAL NOT NULL DEFAULT 0," +
                    "price_feature REAL NOT NULL DEFAULT 0," +
                    "secondary_feature REAL NOT NULL DEFAULT 0," +
                    "ml_features TEXT NOT NULL DEFAULT ''," +
                    "ml_probability_up REAL NOT NULL DEFAULT -1," +
                    "status TEXT NOT NULL," +
                    "outcome TEXT," +
                    "exit_value REAL," +
                    "resolved_at INTEGER)"
            )
            db.execSQL("CREATE INDEX idx_paper_status ON $TABLE(status)")
            db.execSQL("CREATE INDEX idx_paper_interval ON $TABLE(target_interval)")
            db.execSQL("CREATE INDEX idx_paper_pair_status ON $TABLE(pair,status)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) {
                db.execSQL("ALTER TABLE $TABLE ADD COLUMN strategy_name TEXT NOT NULL DEFAULT 'غير محددة'")
            }
            if (oldVersion < 3) {
                db.execSQL("ALTER TABLE $TABLE ADD COLUMN entry_key TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE $TABLE ADD COLUMN target_interval INTEGER NOT NULL DEFAULT -1")
                db.execSQL("ALTER TABLE $TABLE ADD COLUMN expires_at INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE $TABLE ADD COLUMN trend_feature REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE $TABLE ADD COLUMN momentum_feature REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE $TABLE ADD COLUMN price_feature REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE $TABLE ADD COLUMN secondary_feature REAL NOT NULL DEFAULT 0")
                db.execSQL("UPDATE $TABLE SET entry_key=source_key WHERE entry_key=''")
                // Old 2.x timestamps used wall-clock epoch milliseconds, while
                // 3.x expiry is based on a monotonic session clock. They cannot be
                // compared safely, so old pending rows are excluded from metrics/training.
                db.execSQL("UPDATE $TABLE SET status='STALE' WHERE status='PENDING' AND expires_at=0")
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_paper_interval ON $TABLE(target_interval)")
            }
            if (oldVersion < 4) {
                db.execSQL("ALTER TABLE $TABLE ADD COLUMN pair TEXT NOT NULL DEFAULT 'غير محدد'")
            }
            if (oldVersion < 5) {
                db.execSQL("ALTER TABLE $TABLE ADD COLUMN ml_features TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE $TABLE ADD COLUMN ml_probability_up REAL NOT NULL DEFAULT -1")
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_paper_pair_status ON $TABLE(pair,status)")
            }
            if (oldVersion < 6) {
                db.execSQL("ALTER TABLE $TABLE ADD COLUMN target_track_id INTEGER NOT NULL DEFAULT 0")
                // Earlier pending rows were keyed only by a changing screenshot signature.
                // They cannot prove which M1 candle is the target, so exclude them safely.
                db.execSQL("UPDATE $TABLE SET status='STALE', outcome=NULL WHERE status='PENDING'")
            }
            if (oldVersion < 7) {
                // Version 6 stored the pre-entry forming candle as the target ID.
                // That identity is not the next-minute candle; invalidate such rows.
                db.execSQL("UPDATE $TABLE SET status='STALE', outcome=NULL WHERE status='PENDING'")
            }
            if (oldVersion < 8) {
                // Older strategy outcomes cannot train the previous core engine.
                db.delete(TABLE, null, null)
            }
            if (oldVersion < 9) {
                db.execSQL("ALTER TABLE $TABLE ADD COLUMN market_regime TEXT NOT NULL DEFAULT 'UNCLASSIFIED'")
            }
        }
    }
}

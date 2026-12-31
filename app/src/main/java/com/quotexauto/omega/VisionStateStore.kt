package com.quotexauto.omega

import android.content.Context
import java.util.Locale

data class CaptureLatencyStats(
    val lastMs: Long = 0L,
    val averageMs: Long = 0L,
    val maxMs: Long = 0L,
    val samples: Int = 0
)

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
    val strategyName: String,
    val historicalCandles: Int,
    val holdoutSamples: Int,
    val holdoutPredictions: Int,
    val holdoutWins: Int,
    val holdoutLosses: Int,
    val holdoutDraws: Int,
    val holdoutMissed: Int,
    val holdoutAccuracy: String,
    val holdoutCoverage: String,
    val trainingExamples: Int,
    val adaptiveWeightsActive: Boolean,
    val clockStatus: String,
    val detectionQuality: String,
    val captureLatencyLastMs: Long,
    val captureLatencyAverageMs: Long,
    val captureLatencyMaxMs: Long,
    val captureLatencySamples: Int,
    val clockOffsetMillis: Long,
    val chartRegion: String,
    val paletteLabel: String,
    val trackedCandles: Int,
    val matchedCandles: Int,
    val formingCandles: Int,
    val duplicateCandles: Int,
    val marketRegime: String,
    val supportLevel: String,
    val resistanceLevel: String,
    val supportZone: String,
    val resistanceZone: String,
    val falseBreakout: String,
    val strategyConsensus: String,
    val volatilityRatio: String,
    val qualificationReason: String,
    val forecastDirection: String = "",
    val forecastStrength: Int = 0,
    val forecastGrade: String = "غير متاح",
    val forecastReason: String = "",
    val forecastTargetIntervalId: Long = 0L,
    val forecastLocked: Boolean = false,
    val forecastPerformance: String = "لا توجد نتائج توقعات محسومة بعد"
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
        diagnostics: FrameDiagnostics? = null,
        backtest: HistoricalBacktestResult? = null,
        trainer: StrategyWeights? = null,
        clockStatus: String = "وقت الجهاز؛ لم يتم تأكيد ساعة خادم Quotex",
        captureLatency: CaptureLatencyStats? = null,
        clockOffsetMillis: Long = 0L,
        qualificationReason: String? = null
    ) {
        val editor = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("active", active)
            .putString("status", status)
            .putInt("detected", detectedCandles)
            .putInt("closed", decision.closedCandles)
            .putString("signal", decision.signal)
            .putString("rsi", decision.rsi?.let { String.format(Locale.US, "%.1f", it) } ?: "—")
            .putString("ema", "Regime: " + decision.emaTrend)
            .putString("macd", "Momentum: " + decision.macdTrend)
            .putString("reason", decision.reason)
            .putString("macdLine", number(decision.macdLine))
            .putString("macdSignal", number(decision.macdSignal))
            .putString("macdHistogram", number(decision.macdHistogram))
            .putString("directionBias", decision.directionBias)
            .putInt("strengthScore", decision.strengthScore)
            .putString("instantTrend", decision.instantTrend)
            .putString("overallTrend", decision.overallTrend)
            .putString("strategyName", decision.strategyName)
            .putInt("historicalCandles", backtest?.historyCandles ?: 0)
            .putInt("holdoutSamples", backtest?.holdoutSamples ?: 0)
            .putInt("holdoutPredictions", backtest?.predictions ?: 0)
            .putInt("holdoutWins", backtest?.wins ?: 0)
            .putInt("holdoutLosses", backtest?.losses ?: 0)
            .putInt("holdoutDraws", backtest?.draws ?: 0)
            .putInt("holdoutMissed", backtest?.missed ?: 0)
            .putString("holdoutAccuracy", backtest?.accuracyPercent?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—")
            .putString("holdoutCoverage", backtest?.coveragePercent?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—")
            .putInt("trainingExamples", trainer?.trainedExamples ?: 0)
            .putBoolean("adaptiveWeightsActive", trainer?.isAdaptive ?: false)
            .putString("clockStatus", clockStatus)
            .putString("detectionQuality", diagnostics?.let { String.format(Locale.US, "%.0f%%", it.detectionQuality * 100.0) } ?: "—")
            .putLong("clockOffsetMillis", clockOffsetMillis)
            .putString("marketRegime", decision.marketRegime)
            .putString("supportLevel", decision.supportLevel?.let { String.format(Locale.US, "%.4f", it) } ?: "—")
            .putString("resistanceLevel", decision.resistanceLevel?.let { String.format(Locale.US, "%.4f", it) } ?: "—")
            .putString(
                "supportZone",
                if (decision.supportZoneLow != null && decision.supportZoneHigh != null)
                    String.format(Locale.US, "%.4f – %.4f", decision.supportZoneLow, decision.supportZoneHigh) else "—"
            )
            .putString(
                "resistanceZone",
                if (decision.resistanceZoneLow != null && decision.resistanceZoneHigh != null)
                    String.format(Locale.US, "%.4f – %.4f", decision.resistanceZoneLow, decision.resistanceZoneHigh) else "—"
            )
            .putString("falseBreakout", decision.falseBreakout ?: "لا يوجد")
            .putString("strategyConsensus", decision.strategyConsensus)
            .putString("volatilityRatio", String.format(Locale.US, "%.2f", decision.volatilityRatio))
            .putString("qualificationReason", qualificationReason ?: decision.reason)
            .putString("forecastDirection", decision.forecastDirection)
            .putInt("forecastStrength", decision.forecastStrength)
            .putString("forecastGrade", decision.forecastGrade)
            .putString("forecastReason", decision.forecastReason)
            .putLong("forecastTargetIntervalId", decision.forecastTargetIntervalId)
            .putBoolean("forecastLocked", decision.forecastLocked)
            .putString("forecastPerformance", decision.forecastPerformance)
            .putLong("updated", System.currentTimeMillis())

        if (captureLatency != null) {
            editor.putLong("captureLatencyLastMs", captureLatency.lastMs)
                .putLong("captureLatencyAverageMs", captureLatency.averageMs)
                .putLong("captureLatencyMaxMs", captureLatency.maxMs)
                .putInt("captureLatencySamples", captureLatency.samples)
        }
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
                .putInt("chartRegionTopPx", diagnostics.chartRegionTopPx)
                .putInt("chartRegionBottomPx", diagnostics.chartRegionBottomPx)
                .putString("paletteLabel", diagnostics.paletteLabel)
                .putInt("trackedCandles", diagnostics.trackedCandles)
                .putInt("matchedCandles", diagnostics.matchedCandles)
                .putInt("formingCandles", diagnostics.formingCandlesCount)
                .putInt("duplicateCandles", diagnostics.duplicateCandles)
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
            signal = prefs.getString("signal", "SCAN") ?: "SCAN",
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
            strategyName = prefs.getString("strategyName", "لا توجد استراتيجية نشطة") ?: "لا توجد استراتيجية نشطة",
            historicalCandles = prefs.getInt("historicalCandles", 0),
            holdoutSamples = prefs.getInt("holdoutSamples", 0),
            holdoutPredictions = prefs.getInt("holdoutPredictions", 0),
            holdoutWins = prefs.getInt("holdoutWins", 0),
            holdoutLosses = prefs.getInt("holdoutLosses", 0),
            holdoutDraws = prefs.getInt("holdoutDraws", 0),
            holdoutMissed = prefs.getInt("holdoutMissed", 0),
            holdoutAccuracy = prefs.getString("holdoutAccuracy", "—") ?: "—",
            holdoutCoverage = prefs.getString("holdoutCoverage", "—") ?: "—",
            trainingExamples = prefs.getInt("trainingExamples", 0),
            adaptiveWeightsActive = prefs.getBoolean("adaptiveWeightsActive", false),
            clockStatus = prefs.getString("clockStatus", "وقت الجهاز؛ لم يتم تأكيد ساعة خادم Quotex") ?: "وقت الجهاز؛ لم يتم تأكيد ساعة خادم Quotex",
            detectionQuality = prefs.getString("detectionQuality", "—") ?: "—",
            captureLatencyLastMs = prefs.getLong("captureLatencyLastMs", 0L),
            captureLatencyAverageMs = prefs.getLong("captureLatencyAverageMs", 0L),
            captureLatencyMaxMs = prefs.getLong("captureLatencyMaxMs", 0L),
            captureLatencySamples = prefs.getInt("captureLatencySamples", 0),
            clockOffsetMillis = prefs.getLong("clockOffsetMillis", 0L),
            chartRegion = prefs.getInt("chartRegionTopPx", 0).toString() + "–" + prefs.getInt("chartRegionBottomPx", 0) + " px",
            paletteLabel = prefs.getString("paletteLabel", "غير معروف") ?: "غير معروف",
            trackedCandles = prefs.getInt("trackedCandles", 0),
            matchedCandles = prefs.getInt("matchedCandles", 0),
            formingCandles = prefs.getInt("formingCandles", 0),
            duplicateCandles = prefs.getInt("duplicateCandles", 0),
            marketRegime = prefs.getString("marketRegime", "غير محدد") ?: "غير محدد",
            supportLevel = prefs.getString("supportLevel", "—") ?: "—",
            resistanceLevel = prefs.getString("resistanceLevel", "—") ?: "—",
            supportZone = prefs.getString("supportZone", "—") ?: "—",
            resistanceZone = prefs.getString("resistanceZone", "—") ?: "—",
            falseBreakout = prefs.getString("falseBreakout", "لا يوجد") ?: "لا يوجد",
            strategyConsensus = prefs.getString("strategyConsensus", "غير متاح") ?: "غير متاح",
            volatilityRatio = prefs.getString("volatilityRatio", "1.00") ?: "1.00",
            qualificationReason = prefs.getString("qualificationReason", "لم يبدأ تأهيل الإشارة") ?: "لم يبدأ تأهيل الإشارة",
            forecastDirection = prefs.getString("forecastDirection", "") ?: "",
            forecastStrength = prefs.getInt("forecastStrength", 0),
            forecastGrade = prefs.getString("forecastGrade", "غير متاح") ?: "غير متاح",
            forecastReason = prefs.getString("forecastReason", "") ?: "",
            forecastTargetIntervalId = prefs.getLong("forecastTargetIntervalId", 0L),
            forecastLocked = prefs.getBoolean("forecastLocked", false),
            forecastPerformance = prefs.getString("forecastPerformance", "لا توجد نتائج توقعات محسومة بعد")
                ?: "لا توجد نتائج توقعات محسومة بعد"
        )
    }

    fun reset(context: Context, status: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        write(
            context,
            false,
            status,
            0,
            TrioStrategyRouter.waitDecision(
                "ابدأ مشاركة شاشة Quotex",
                0,
                TrioStrategySelectionStore.selected(context)
            )
        )
    }
}

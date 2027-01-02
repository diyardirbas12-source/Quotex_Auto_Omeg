package com.quotexauto.omega

import android.content.Context
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class OverlapGuardStatus(val label: String) {
    ACCEPTED("مقبولة؛ لا يوجد تكرار قريب"),
    DUPLICATE_SUPPRESSED("محجوبة: تكرار فرصة قريبة"),
    CONFLICT_SUPPRESSED("محجوبة: تعارض اتجاه في المنطقة نفسها"),
    ROUTE_MISMATCH("محجوبة: المحرك لا يطابق مسار السوق"),
    NO_SIGNAL("لا توجد فرصة مرشحة")
}

data class SignalGuardMemory(
    val timestampMs: Long,
    val direction: SignalDirection,
    val cluster: SignalOverlapCluster,
    val anchorClose: Double,
    val atr: Double,
    val strategyName: String
)

data class SignalGuardAssessment(
    val decision: FiveStrategyDecision,
    val status: OverlapGuardStatus,
    val nextMemory: SignalGuardMemory?
)

/**
 * Live guard. It receives only the single routed decision; it never invokes
 * another strategy. A short same-zone memory suppresses repeated opportunities
 * from the same collision domain and blocks rapid direction flips.
 */
object StrategyOverlapGuard {
    const val DUPLICATE_WINDOW_MS = 75_000L
    const val CONFLICT_WINDOW_MS = 35_000L
    private const val SAME_ZONE_ATR_FRACTION = 0.38
    private const val PREFS = "strategy_overlap_guard"

    fun assess(
        decision: FiveStrategyDecision,
        candles: List<MarketCandle>,
        previous: SignalGuardMemory?,
        nowMs: Long
    ): SignalGuardAssessment {
        if (!decision.hasSignal) {
            return SignalGuardAssessment(decision, OverlapGuardStatus.NO_SIGNAL, previous)
        }

        if (decision.strategyName != decision.regime.strategyName ||
            decision.regime.overlapCluster == SignalOverlapCluster.NONE
        ) {
            return SignalGuardAssessment(
                decision.copy(
                    direction = SignalDirection.WAIT,
                    score = 0,
                    reason = "حارس التداخل رفض القرار: هوية المحرك لا تطابق حالة السوق أو لا تملك مجموعة فرص صالحة."
                ),
                OverlapGuardStatus.ROUTE_MISMATCH,
                previous
            )
        }

        if (candles.size < 2 || candles.any { !it.isValid() }) {
            return SignalGuardAssessment(
                decision.copy(
                    direction = SignalDirection.WAIT,
                    score = 0,
                    reason = "حارس التداخل أوقف الإشارة لأن بيانات OHLC غير صالحة."
                ),
                OverlapGuardStatus.ROUTE_MISMATCH,
                previous
            )
        }

        val atr = PriceMath.atr(candles, 14)
        val close = candles.last().close
        if (!atr.isFinite() || atr <= 1e-9 || !close.isFinite()) {
            return SignalGuardAssessment(
                decision.copy(
                    direction = SignalDirection.WAIT,
                    score = 0,
                    reason = "حارس التداخل أوقف الإشارة لأن مقياس ATR غير صالح لتحديد منطقة الفرصة."
                ),
                OverlapGuardStatus.ROUTE_MISMATCH,
                previous
            )
        }

        if (previous != null) {
            val age = nowMs - previous.timestampMs
            val comparableAtr = min(atr, previous.atr)
            val samePriceZone = comparableAtr.isFinite() && comparableAtr > 1e-9 &&
                abs(close - previous.anchorClose) <= max(
                    comparableAtr * SAME_ZONE_ATR_FRACTION,
                    1e-8
                )
            val sameCollisionDomain = previous.cluster == decision.regime.overlapCluster

            if (age in 0..DUPLICATE_WINDOW_MS && samePriceZone && sameCollisionDomain) {
                if (decision.direction == previous.direction) {
                    return SignalGuardAssessment(
                        decision.copy(
                            direction = SignalDirection.WAIT,
                            score = 0,
                            reason = "حارس التداخل منع تكرار فرصة " + previous.strategyName +
                                " في المنطقة السعرية نفسها خلال " + (age / 1000) + " ثانية."
                        ),
                        OverlapGuardStatus.DUPLICATE_SUPPRESSED,
                        previous
                    )
                }
                if (age in 0..CONFLICT_WINDOW_MS) {
                    return SignalGuardAssessment(
                        decision.copy(
                            direction = SignalDirection.WAIT,
                            score = 0,
                            reason = "حارس التداخل منع انعكاس اتجاه سريع داخل منطقة الفرصة نفسها؛ انتظر تكون إعداد جديد."
                        ),
                        OverlapGuardStatus.CONFLICT_SUPPRESSED,
                        previous
                    )
                }
            }
        }

        val next = SignalGuardMemory(
            timestampMs = nowMs,
            direction = decision.direction,
            cluster = decision.regime.overlapCluster,
            anchorClose = close,
            atr = atr,
            strategyName = decision.strategyName
        )
        return SignalGuardAssessment(decision, OverlapGuardStatus.ACCEPTED, next)
    }

    fun applyAndStore(
        context: Context,
        decision: FiveStrategyDecision,
        candles: List<MarketCandle>,
        nowMs: Long
    ): SignalGuardAssessment {
        val result = assess(decision, candles, read(context), nowMs)
        if (result.status == OverlapGuardStatus.ACCEPTED) {
            result.nextMemory?.let { write(context, it) }
        }
        return result
    }

    fun read(context: Context): SignalGuardMemory? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.contains("timestamp")) return null
        return runCatching {
            val direction = SignalDirection.valueOf(prefs.getString("direction", "WAIT") ?: "WAIT")
            val cluster = SignalOverlapCluster.valueOf(prefs.getString("cluster", "NONE") ?: "NONE")
            val atr = prefs.getFloat("atr", Float.NaN).toDouble()
            val close = prefs.getFloat("close", Float.NaN).toDouble()
            if (direction == SignalDirection.WAIT || cluster == SignalOverlapCluster.NONE ||
                !atr.isFinite() || atr <= 0.0 || !close.isFinite()
            ) null else SignalGuardMemory(
                timestampMs = prefs.getLong("timestamp", 0L),
                direction = direction,
                cluster = cluster,
                anchorClose = close,
                atr = atr,
                strategyName = prefs.getString("strategy", "") ?: ""
            )
        }.getOrNull()
    }

    private fun write(context: Context, memory: SignalGuardMemory) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong("timestamp", memory.timestampMs)
            .putString("direction", memory.direction.name)
            .putString("cluster", memory.cluster.name)
            .putFloat("close", memory.anchorClose.toFloat())
            .putFloat("atr", memory.atr.toFloat())
            .putString("strategy", memory.strategyName)
            .apply()
    }
}

/* -------------------------------------------------------------------------
 * Historical-only overlap audit.
 *
 * It deliberately evaluates each engine independently on past, closed bars.
 * This is a diagnostic pass, never called by the live one-engine router.
 * Signal co-occurrence is a proxy for setup overlap, not statistical correlation
 * or proof that two strategies have the same future outcome.
 * ---------------------------------------------------------------------- */

data class StrategyPairOverlap(
    val firstEngine: String,
    val secondEngine: String,
    val sharedBars: Int,
    val unionBars: Int,
    val jaccard: Double,
    val sameDirectionBars: Int,
    val oppositeDirectionBars: Int
)

data class StrategyOverlapReport(
    val barsAnalyzed: Int,
    val enginesWithSignals: Int,
    val totalSignals: Int,
    val barsWithMultipleSignals: Int,
    val duplicateSignalCount: Int,
    val barsWithDirectionConflict: Int,
    val pairwise: List<StrategyPairOverlap>
)

private data class HistoricalEngineProbe(
    val name: String,
    val minimumCandles: Int,
    val evaluate: (List<MarketCandle>) -> FiveStrategyDecision
)

object StrategyOverlapAudit {
    private val probes = listOf(
        HistoricalEngineProbe("Trend Following + Pullback", 55) { TrendFollowingEngine.evaluate(it) },
        HistoricalEngineProbe("Support & Resistance Rejection", 30) { SupportResistanceEngine.evaluate(it) },
        HistoricalEngineProbe("False Breakout / Liquidity Sweep", 30) { FalseBreakoutEngine.evaluate(it) },
        HistoricalEngineProbe("Bollinger Bands Squeeze", 42) { BollingerSqueezeEngine.evaluate(it) },
        HistoricalEngineProbe("Multi-Timeframe Analysis", 75) { MultiTimeframeEngine.evaluate(it) },
        HistoricalEngineProbe("Range Mean Reversion", 40) { RangeMeanReversionEngine.evaluate(it) },
        HistoricalEngineProbe("Momentum Breakout", 30) { MomentumBreakoutEngine.evaluate(it) },
        HistoricalEngineProbe("RSI Divergence Reversal", 40) { RsiDivergenceEngine.evaluate(it) },
        HistoricalEngineProbe("Stochastic Oscillator Reversal", 20) { StochasticReversalEngine.evaluate(it) },
        HistoricalEngineProbe("MACD Momentum Shift", 35) { MacdMomentumEngine.evaluate(it) },
        HistoricalEngineProbe("Ichimoku Cloud Structure", 53) { IchimokuCloudEngine.evaluate(it) },
        HistoricalEngineProbe("Parabolic SAR Trend Flip", 12) { ParabolicSarEngine.evaluate(it) },
        HistoricalEngineProbe("Donchian Channel Breakout", 25) { DonchianChannelEngine.evaluate(it) },
        HistoricalEngineProbe("Keltner Channel Breakout", 25) { KeltnerChannelEngine.evaluate(it) },
        HistoricalEngineProbe("Heikin-Ashi Trend Transition", 8) { HeikinAshiEngine.evaluate(it) }
    )

    fun compareSignals(
        firstName: String,
        first: Map<Int, SignalDirection>,
        secondName: String,
        second: Map<Int, SignalDirection>
    ): StrategyPairOverlap {
        val firstBars = first.filterValues { it != SignalDirection.WAIT }.keys
        val secondBars = second.filterValues { it != SignalDirection.WAIT }.keys
        val shared = firstBars.intersect(secondBars)
        val union = firstBars.union(secondBars)
        val sameDirection = shared.count { first[it] == second[it] }
        val oppositeDirection = shared.size - sameDirection
        return StrategyPairOverlap(
            firstEngine = firstName,
            secondEngine = secondName,
            sharedBars = shared.size,
            unionBars = union.size,
            jaccard = if (union.isEmpty()) 0.0 else shared.size.toDouble() / union.size,
            sameDirectionBars = sameDirection,
            oppositeDirectionBars = oppositeDirection
        )
    }

    fun audit(
        candles: List<MarketCandle>,
        maximumBars: Int = 500
    ): StrategyOverlapReport {
        if (candles.size < FiveStrategyCoordinator.MIN_CANDLES || maximumBars <= 0) {
            return StrategyOverlapReport(0, 0, 0, 0, 0, 0, emptyList())
        }

        val start = max(
            FiveStrategyCoordinator.MIN_CANDLES - 1,
            candles.size - maximumBars
        )
        val events = probes.associate { it.name to LinkedHashMap<Int, SignalDirection>() }
        var analyzed = 0

        for (end in start until candles.size) {
            val snapshot = candles.subList(0, end + 1)
            if (snapshot.any { !it.isValid() }) continue
            analyzed++
            for (probe in probes) {
                if (snapshot.size < probe.minimumCandles) continue
                val result = runCatching { probe.evaluate(snapshot) }.getOrNull() ?: continue
                if (result.hasSignal) events.getValue(probe.name)[end] = result.direction
            }
        }

        val perBar = HashMap<Int, MutableList<SignalDirection>>()
        events.values.forEach { engineEvents ->
            engineEvents.forEach { (bar, direction) ->
                perBar.getOrPut(bar) { mutableListOf() }.add(direction)
            }
        }
        val overlappedBars = perBar.filterValues { it.size > 1 }
        val conflictBars = overlappedBars.count { (_, directions) ->
            directions.distinct().size > 1
        }
        val total = events.values.sumOf { it.size }
        val pairwise = ArrayList<StrategyPairOverlap>()
        val names = events.keys.toList()
        for (i in names.indices) {
            for (j in i + 1 until names.size) {
                val pair = compareSignals(
                    names[i], events.getValue(names[i]),
                    names[j], events.getValue(names[j])
                )
                if (pair.sharedBars > 0) pairwise += pair
            }
        }

        return StrategyOverlapReport(
            barsAnalyzed = analyzed,
            enginesWithSignals = events.values.count { it.isNotEmpty() },
            totalSignals = total,
            barsWithMultipleSignals = overlappedBars.size,
            duplicateSignalCount = overlappedBars.values.sumOf { max(0, it.size - 1) },
            barsWithDirectionConflict = conflictBars,
            pairwise = pairwise.sortedWith(
                compareByDescending<StrategyPairOverlap> { it.jaccard }
                    .thenByDescending { it.sharedBars }
            )
        )
    }
}

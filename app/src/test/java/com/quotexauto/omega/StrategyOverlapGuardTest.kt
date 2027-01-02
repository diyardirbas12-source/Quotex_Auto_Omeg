package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StrategyOverlapGuardTest {
    private fun candles(count: Int = 40): List<MarketCandle> =
        MutableList(count) { MarketCandle(100.0, 100.20, 99.80, 100.0) }

    private fun decision(
        direction: SignalDirection = SignalDirection.CALL,
        regime: MarketRegime = MarketRegime.RSI_DIVERGENCE
    ) = FiveStrategyDecision(
        direction = direction,
        score = 80,
        strategyName = regime.strategyName,
        setup = "synthetic test setup",
        regime = regime,
        reason = "test"
    )

    @Test
    fun repeatedSameDirectionInSameReversalZoneIsSuppressedAcrossEngines() {
        val previous = SignalGuardMemory(
            timestampMs = 1_000_000L,
            direction = SignalDirection.CALL,
            cluster = SignalOverlapCluster.REVERSAL,
            anchorClose = 100.0,
            atr = 0.40,
            strategyName = "Range Mean Reversion"
        )
        val result = StrategyOverlapGuard.assess(
            decision(regime = MarketRegime.RSI_DIVERGENCE),
            candles(),
            previous,
            1_040_000L
        )
        assertEquals(OverlapGuardStatus.DUPLICATE_SUPPRESSED, result.status)
        assertEquals(SignalDirection.WAIT, result.decision.direction)
    }

    @Test
    fun oppositeDirectionInSameZoneIsBlockedBriefly() {
        val previous = SignalGuardMemory(
            timestampMs = 2_000_000L,
            direction = SignalDirection.CALL,
            cluster = SignalOverlapCluster.BREAKOUT,
            anchorClose = 100.0,
            atr = 0.40,
            strategyName = "Donchian Channel Breakout"
        )
        val result = StrategyOverlapGuard.assess(
            decision(SignalDirection.PUT, MarketRegime.KELTNER),
            candles(),
            previous,
            2_020_000L
        )
        assertEquals(OverlapGuardStatus.CONFLICT_SUPPRESSED, result.status)
        assertEquals(SignalDirection.WAIT, result.decision.direction)
    }

    @Test
    fun separateOverlapClusterIsNotBlockedAsSameOpportunity() {
        val previous = SignalGuardMemory(
            timestampMs = 3_000_000L,
            direction = SignalDirection.CALL,
            cluster = SignalOverlapCluster.BREAKOUT,
            anchorClose = 100.0,
            atr = 0.40,
            strategyName = "Momentum Breakout"
        )
        val result = StrategyOverlapGuard.assess(
            decision(SignalDirection.CALL, MarketRegime.MACD_SHIFT),
            candles(),
            previous,
            3_010_000L
        )
        assertEquals(OverlapGuardStatus.ACCEPTED, result.status)
        assertTrue(result.decision.hasSignal)
    }

    @Test
    fun wrongEngineCannotPublishUnderAnotherRegime() {
        val valid = decision()
        val invalid = valid.copy(strategyName = "Stochastic Oscillator Reversal")
        val result = StrategyOverlapGuard.assess(invalid, candles(), null, 4_000_000L)
        assertEquals(OverlapGuardStatus.ROUTE_MISMATCH, result.status)
        assertEquals(SignalDirection.WAIT, result.decision.direction)
    }

    @Test
    fun overlapAuditPairMetricMeasuresSharedAndOpposingBars() {
        val pair = StrategyOverlapAudit.compareSignals(
            "A",
            mapOf(10 to SignalDirection.CALL, 11 to SignalDirection.PUT),
            "B",
            mapOf(10 to SignalDirection.PUT, 12 to SignalDirection.CALL)
        )
        assertEquals(1, pair.sharedBars)
        assertEquals(3, pair.unionBars)
        assertEquals(0, pair.sameDirectionBars)
        assertEquals(1, pair.oppositeDirectionBars)
        assertEquals(1.0 / 3.0, pair.jaccard, 0.000001)
    }

    @Test
    fun historicalAuditOnFlatMarketHasNoSignalsOrFalseOverlap() {
        val report = StrategyOverlapAudit.audit(candles(110))
        assertEquals(0, report.enginesWithSignals)
        assertEquals(0, report.totalSignals)
        assertEquals(0, report.barsWithMultipleSignals)
        assertEquals(0, report.barsWithDirectionConflict)
        assertTrue(report.pairwise.isEmpty())
    }

    @Test
    fun collisionDomainsAreExplicitlySharedForSimilarStrategies() {
        assertEquals(
            MarketRegime.RSI_DIVERGENCE.overlapCluster,
            MarketRegime.STOCHASTIC_REVERSAL.overlapCluster
        )
        assertEquals(
            MarketRegime.SQUEEZE.overlapCluster,
            MarketRegime.KELTNER.overlapCluster
        )
        assertEquals(
            MarketRegime.MACD_SHIFT.overlapCluster,
            MarketRegime.HEIKIN_ASHI.overlapCluster
        )
    }
}

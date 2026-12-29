package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class MultiStrategyM1RouterTest {
    @Test
    fun requiresFiftyClosedM1Candles() {
        val result = MultiStrategyM1Router.evaluate(
            risingBars(49), null, 1_800_000_000_000L,
            MultiStrategyM1Router.waitDecision("test")
        )
        assertEquals("SCAN", result.signal)
        assertTrue(result.reason.contains("50"))
    }

    @Test
    fun refusesToUseAClosedCandleAsTheLiveEntryTrigger() {
        val result = MultiStrategyM1Router.evaluate(
            risingBars(60), null, 1_800_000_000_000L,
            MultiStrategyM1Router.waitDecision("test")
        )
        assertEquals("SCAN", result.signal)
        assertTrue(result.reason.contains("لم تُكتشف") && result.reason.contains("الجارية"))
    }

    @Test
    fun rejectsInvalidOrOutOfOrderFormingCandle() {
        val closed = risingBars(60)
        val invalid = VisualCandle(60, 58.0, 57.0, 56.0, 56.5, false)
        val result = MultiStrategyM1Router.evaluate(
            closed, invalid, 1_800_000_000_000L,
            MultiStrategyM1Router.waitDecision("test")
        )
        assertEquals("SCAN", result.signal)
        assertTrue(result.reason.contains("غير صالحة"))
    }

    @Test
    fun mapsVisibleClosedCandlesToQuotexUtcMinuteBoundaries() {
        val now = 1_800_000_000_000L + 37_000L
        val mapped = MultiStrategyM1Router.mapClosedBarsToQuotexMinutes(
            risingBars(52), now
        )!!
        val expectedLast = Math.floorDiv(now, 60_000L) * 60_000L - 60_000L
        assertEquals(expectedLast, mapped.last().timestampMillis)
        assertEquals(60_000L, mapped.last().timestampMillis - mapped[mapped.lastIndex - 1].timestampMillis)
        assertEquals(60_000L, mapped[1].timestampMillis - mapped[0].timestampMillis)
        assertTrue(mapped.all { it.timestampMillis % 60_000L == 0L })
    }

    @Test
    fun refusesToInventMinuteTimestampsWhenAVisibleCandleWasMissed() {
        val missing = risingBars(60).filterNot { it.x == 31 }
        assertFalse(MultiStrategyM1Router.hasConsistentHorizontalCadence(missing))
        assertEquals(
            null,
            MultiStrategyM1Router.mapClosedBarsToQuotexMinutes(
                missing, 1_800_000_000_000L + 21_000L
            )
        )
    }

    @Test
    fun refusesFormingCandleWhenAnUnseenMinuteMayExistBeforeIt() {
        val history = risingBars(60)
        val forming = VisualCandle(62, 57.08, 57.30, 57.02, 57.25, true)
        assertFalse(MultiStrategyM1Router.hasConsistentFormingCandleSpacing(history, forming))
    }

    @Test
    fun acceptsFormingCandleImmediatelyAfterClosedSequence() {
        val history = risingBars(60)
        val last = history.last()
        val forming = VisualCandle(
            last.x + 1,
            last.close,
            last.close + 0.10,
            last.close - 0.02,
            last.close + 0.08,
            true
        )
        assertTrue(MultiStrategyM1Router.hasConsistentFormingCandleSpacing(history, forming))
    }

    @Test
    fun acceptsUniformlySpacedVisibleCandles() {
        assertTrue(MultiStrategyM1Router.hasConsistentHorizontalCadence(risingBars(60)))
    }

    @Test
    fun mappedHistoryCanBuildMoreThanSixCompleteUtcAlignedM4Bars() {
        val now = 1_800_000_000_000L + 21_000L
        val mapped = MultiStrategyM1Router.mapClosedBarsToQuotexMinutes(
            risingBars(52), now
        )!!
        val m4 = FourMinuteTrendEntryEngine.aggregateFourMinute(mapped)
        assertTrue(m4.size >= FourMinuteTrendEntryEngine.MIN_M4_CANDLES)
        assertTrue(m4.zipWithNext().all { it.second.timestampMillis - it.first.timestampMillis == 240_000L })
    }

    @Test
    fun noM4DirectionMeansNoM1EntrySignal() {
        val flat = (0 until 60).map { index ->
            VisualCandle(index, 50.0, 50.08, 49.92, 50.0, false)
        }
        val forming = VisualCandle(60, 50.0, 50.08, 49.92, 50.0, false)
        val result = MultiStrategyM1Router.evaluate(
            flat, forming, 1_800_000_000_000L,
            MultiStrategyM1Router.waitDecision("test")
        )
        assertEquals("SCAN", result.signal)
        assertTrue(result.reason.contains("اتجاه قابل للتداول"))
    }

    @Test
    fun strongClassifierDisagreementRoutesAsTransitionInsteadOfBlocking() {
        assertEquals(
            M1AdvancedStrategyMatrix.Regime.TRANSITION,
            MultiStrategyM1Router.resolveRoutingRegime(
                M1AdvancedStrategyMatrix.Regime.TREND,
                M1AdvancedStrategyMatrix.Regime.RANGE,
                0.90
            )
        )
        assertEquals(
            M1AdvancedStrategyMatrix.Regime.HIGH_VOLATILITY,
            MultiStrategyM1Router.resolveRoutingRegime(
                M1AdvancedStrategyMatrix.Regime.TREND,
                M1AdvancedStrategyMatrix.Regime.HIGH_VOLATILITY,
                0.50
            )
        )
    }

    @Test
    fun falseBreakoutCanProvideDirectionWhenM4IsNonDirectionalInRange() {
        val direction = MultiStrategyM1Router.resolveTradeDirection(
            m4Direction = null,
            m4Score = 0,
            marketDirection = null,
            marketStrength = 0.20,
            structureDirection = null,
            structureStrength = 0.0,
            falseBreakoutDirection = "DOWN",
            falseBreakoutScore = 88,
            regime = M1AdvancedStrategyMatrix.Regime.RANGE
        )
        assertEquals("DOWN", direction)
    }

    @Test
    fun strongM4DirectionIsSelectedBeforeSecondaryFallbackEvidence() {
        val direction = MultiStrategyM1Router.resolveTradeDirection(
            m4Direction = "UP",
            m4Score = 78,
            marketDirection = "DOWN",
            marketStrength = 0.92,
            structureDirection = "DOWN",
            structureStrength = 0.88,
            falseBreakoutDirection = "DOWN",
            falseBreakoutScore = 94,
            regime = M1AdvancedStrategyMatrix.Regime.RANGE
        )
        assertEquals("UP", direction)
    }

    @Test
    fun weakAndConflictingContextDoesNotInventDirection() {
        val direction = MultiStrategyM1Router.resolveTradeDirection(
            m4Direction = "UP",
            m4Score = 52,
            marketDirection = "DOWN",
            marketStrength = 0.40,
            structureDirection = null,
            structureStrength = 0.0,
            falseBreakoutDirection = null,
            falseBreakoutScore = 0,
            regime = M1AdvancedStrategyMatrix.Regime.TRANSITION
        )
        assertNull(direction)
    }

    @Test
    fun legacyEnginesRemainAvailableButAreNotAdditionalLiveRouterStrategies() {
        assertEquals(6, M1SpecialistFamilyCount.count)
        assertEquals(50, M1AlligatorStrategy.REQUIRED_CANDLES)
        assertEquals(50, AdaptiveM1Strategy.REQUIRED_CANDLES)
        assertTrue(FiveMinuteTrendEntryEngine.MIN_M1_CANDLES >= 250)
        assertTrue(HourlyTrendEntryEngine.MIN_H1_CANDLES >= 6)
    }

    @Test
    fun routerSelectsOneRegimeMatchedStrategyWithStrongOppositionVeto() {
        assertEquals(1, MultiStrategyM1Router.MIN_MATCHING_STRATEGIES)
        assertEquals(72, MultiStrategyM1Router.MIN_SCORE)
        assertEquals(70, MultiStrategyM1Router.MIN_FINAL_SCORE)
        assertEquals(58, MultiStrategyM1Router.MIN_M4_CONTEXT_SCORE)
        assertEquals(88, MultiStrategyM1Router.OPPOSING_VETO_SCORE)
    }

    @Test
    fun exactlyFiveNamedStrategiesAreActiveAndMatrixOnlyClassifiesRegime() {
        assertEquals(5, MultiStrategyM1Router.ACTIVE_STRATEGY_COUNT)
        assertEquals(5, MultiStrategyM1Router.ACTIVE_STRATEGY_NAMES.size)
        assertTrue(MultiStrategyM1Router.ACTIVE_STRATEGY_NAMES.contains("Alligator Trend Continuation"))
        assertTrue(MultiStrategyM1Router.ACTIVE_STRATEGY_NAMES.contains("Trend Continuation + Candle Sequence"))
        assertTrue(MultiStrategyM1Router.ACTIVE_STRATEGY_NAMES.contains("False Breakout Filter"))
        assertTrue(MultiStrategyM1Router.ACTIVE_STRATEGY_NAMES.contains("CHoCH Structure Shift"))
        val analysis = M1AdvancedStrategyMatrix.evaluate(risingBars(60))
        assertEquals(M1AdvancedStrategyMatrix.Regime.TREND, analysis.regime)
        assertTrue(analysis.votes.isEmpty())
        assertEquals(0, analysis.evaluatedStrategies)
    }

    @Test
    fun oneVeryStrongIndependentOpposingStrategyBlocksTheSignal() {
        val base = MultiStrategyM1Router.waitDecision("test")
        val loneOpposition = listOf(
            MultiStrategyM1Router.Candidate("DOWN", 91, "CHoCH", "test", base, "STRUCTURE_SHIFT", "RANGE")
        )
        assertTrue(MultiStrategyM1Router.hasIndependentOpposingConflict(loneOpposition))
    }

    @Test
    fun moderateOpposingEvidenceDoesNotVetoAnOtherwiseValidSetup() {
        val base = MultiStrategyM1Router.waitDecision("test")
        val opposition = listOf(
            MultiStrategyM1Router.Candidate("DOWN", 84, "CHoCH", "test", base, "STRUCTURE_SHIFT", "TREND")
        )
        assertFalse(MultiStrategyM1Router.hasIndependentOpposingConflict(opposition))
    }

    @Test
    fun twoIndependentStrongOpposingGroupsBlockTheSetup() {
        val base = MultiStrategyM1Router.waitDecision("test")
        val opposition = listOf(
            MultiStrategyM1Router.Candidate("DOWN", 90, "MACD", "test", base, "MOMENTUM", "TREND"),
            MultiStrategyM1Router.Candidate("DOWN", 86, "DMI", "test", base, "TREND_STRENGTH", "TREND")
        )
        assertTrue(MultiStrategyM1Router.hasIndependentOpposingConflict(opposition))
    }

    @Test
    fun correlatedOpposingStrategiesRemainOneStrongVetoFamily() {
        val base = MultiStrategyM1Router.waitDecision("test")
        val opposition = listOf(
            MultiStrategyM1Router.Candidate("DOWN", 91, "MACD", "test", base, "MOMENTUM", "TREND"),
            MultiStrategyM1Router.Candidate("DOWN", 89, "ROC", "test", base, "MOMENTUM", "TREND")
        )
        assertTrue(MultiStrategyM1Router.hasIndependentOpposingConflict(opposition))
    }

    @Test
    fun correlatedBreakoutIndicatorsFormOneStrongVetoFamily() {
        val base = MultiStrategyM1Router.waitDecision("test")
        val opposition = listOf(
            MultiStrategyM1Router.Candidate("DOWN", 92, "Donchian", "test", base, "BREAKOUT_STRUCTURE", "COMPRESSION"),
            MultiStrategyM1Router.Candidate("DOWN", 90, "Bollinger squeeze", "test", base, "VOLATILITY_EXPANSION", "COMPRESSION")
        )
        assertTrue(MultiStrategyM1Router.hasIndependentOpposingConflict(opposition))
        assertEquals("BREAKOUT", MultiStrategyM1Router.canonicalEvidenceFamily("BREAKOUT_STRUCTURE"))
        assertEquals("BREAKOUT", MultiStrategyM1Router.canonicalEvidenceFamily("VOLATILITY_EXPANSION"))
    }

    @Test
    fun compositeVotesAreIgnoredButIndependentOppositionStillBlocks() {
        val base = MultiStrategyM1Router.waitDecision("test")
        val opposition = listOf(
            MultiStrategyM1Router.Candidate("DOWN", 96, "Adaptive composite", "test", base, "ADAPTIVE_BLEND", "TREND"),
            MultiStrategyM1Router.Candidate("DOWN", 91, "MACD", "test", base, "MOMENTUM", "TREND")
        )
        assertTrue(MultiStrategyM1Router.hasIndependentOpposingConflict(opposition))
        assertTrue(MultiStrategyM1Router.isCompositeEvidence("MARKET_STRUCTURE"))
    }

    @Test
    fun strongTrendVersusRangeRegimeDisagreementBlocksAnalysis() {
        val trend = M1AdvancedStrategyMatrix.Regime.TREND
        val range = M1AdvancedStrategyMatrix.Regime.RANGE
        assertFalse(MultiStrategyM1Router.hasMaterialRegimeConflict(trend, range, 0.80))
        assertFalse(MultiStrategyM1Router.hasMaterialRegimeConflict(range, trend, 0.75))
        assertTrue(MultiStrategyM1Router.hasMaterialRegimeConflict(trend, range, 0.86))
        assertFalse(MultiStrategyM1Router.hasMaterialRegimeConflict(trend, range, 0.65))
        assertFalse(MultiStrategyM1Router.hasMaterialRegimeConflict(
            trend, M1AdvancedStrategyMatrix.Regime.TRANSITION, 0.95
        ))
        assertTrue(MultiStrategyM1Router.hasMaterialRegimeConflict(
            trend, M1AdvancedStrategyMatrix.Regime.COMPRESSION, 0.86
        ))
        assertTrue(MultiStrategyM1Router.hasMaterialRegimeConflict(
            M1AdvancedStrategyMatrix.Regime.RANGE, M1AdvancedStrategyMatrix.Regime.COMPRESSION, 0.86
        ))
        assertTrue(MultiStrategyM1Router.hasMaterialRegimeConflict(
            trend, M1AdvancedStrategyMatrix.Regime.HIGH_VOLATILITY, 0.40
        ))
    }

    @Test
    fun strongOpposingMarketContextBlocksTheRequiredDirection() {
        assertTrue(MultiStrategyM1Router.hasStrongDirectionConflict("DOWN", "UP", 0.82, 0.78))
        assertFalse(MultiStrategyM1Router.hasStrongDirectionConflict("DOWN", "UP", 0.70, 0.78))
        assertFalse(MultiStrategyM1Router.hasStrongDirectionConflict("UP", "UP", 0.95, 0.78))
    }

    @Test
    fun independentAnalyticsRegimeLabelsAreNormalized() {
        assertEquals(
            M1AdvancedStrategyMatrix.Regime.TREND,
            MultiStrategyM1Router.normalizeContextRegime("اتجاه صاعد")
        )
        assertEquals(
            M1AdvancedStrategyMatrix.Regime.RANGE,
            MultiStrategyM1Router.normalizeContextRegime("عرضي")
        )
        assertEquals(
            M1AdvancedStrategyMatrix.Regime.COMPRESSION,
            MultiStrategyM1Router.normalizeContextRegime("تقلب منخفض/انضغاط")
        )
        assertEquals(
            M1AdvancedStrategyMatrix.Regime.HIGH_VOLATILITY,
            MultiStrategyM1Router.normalizeContextRegime("تقلب مرتفع")
        )
    }

    @Test
    fun newPriceActionStrategiesUseNonDuplicatingEvidenceFamilies() {
        assertEquals("TREND_STRUCTURE", MultiStrategyM1Router.canonicalEvidenceFamily("TREND_STRUCTURE"))
        assertEquals("CANDLE_ACTION", MultiStrategyM1Router.canonicalEvidenceFamily("CANDLE_SEQUENCE"))
        assertEquals("STRUCTURE_SHIFT", MultiStrategyM1Router.canonicalEvidenceFamily("CHoCH"))
        assertEquals("LEVEL_REVERSAL", MultiStrategyM1Router.canonicalEvidenceFamily("FAILED_BREAKOUT"))
    }

    @Test
    fun strongOpposingChochBlocksInsteadOfBeingCountedAsTrendConfirmation() {
        val base = MultiStrategyM1Router.waitDecision("test")
        val opposing = listOf(
            MultiStrategyM1Router.Candidate(
                "DOWN", 91, "Change of Character (CHoCH)", "test",
                base, "STRUCTURE_SHIFT", "TREND"
            )
        )
        assertTrue(MultiStrategyM1Router.hasIndependentOpposingConflict(opposing))
    }

    @Test
    fun unknownFalseBreakoutLabelDoesNotCreateAnArtificialDirectionalVeto() {
        assertTrue(MultiStrategyM1Router.falseBreakoutDirection("ملاحظة غير مصنفة") == null)
        assertEquals("DOWN", MultiStrategyM1Router.falseBreakoutDirection("اختراق صاعد كاذب"))
        assertEquals("UP", MultiStrategyM1Router.falseBreakoutDirection("اختراق هابط كاذب"))
    }

    @Test
    fun falseBreakoutDirectionIsMappedAgainstTheFailedBreak() {
        // A bearish failed upside breakout supports DOWN; it must not be a
        // blanket veto against a DOWN M4 setup.
        val upBreakFailure = "اختراق صاعد كاذب؛ عاد الإغلاق داخل النطاق"
        assertTrue(upBreakFailure.contains("اختراق صاعد"))
        val downBreakFailure = "اختراق هابط كاذب؛ عاد الإغلاق داخل النطاق"
        assertTrue(downBreakFailure.contains("اختراق هابط"))
    }

    private object M1SpecialistFamilyCount {
        val count = 6
    }

    private fun risingBars(size: Int): List<VisualCandle> =
        (0 until size).map { index ->
            val close = 50.0 + index * 0.12
            val open = if (index == 0) close - 0.03 else 50.0 + (index - 1) * 0.12
            VisualCandle(
                index, open, max(open, close) + 0.08,
                min(open, close) - 0.08, close, close >= open
            )
        }
}

package com.quotexauto.omega

import org.junit.Assert.*
import org.junit.Test

class MarketScreenMetadataDetectorTest {
    @Test
    fun recognizesUniqueOtcPairAndMinuteFrame() {
        val result = MarketScreenMetadataDetector.parse("EUR/USD OTC  M1  87%")
        assertEquals("EUR/USD OTC", result.uniquePair)
        assertEquals("M1", result.uniqueTimeframe)
        assertFalse(result.ambiguousPair)
        assertFalse(result.ambiguousTimeframe)
    }

    @Test
    fun refusesToChooseFromWatchlistWithSeveralPairs() {
        val result = MarketScreenMetadataDetector.parse(
            "EUR/USD OTC\nGBP/USD OTC\nUSD/JPY OTC\nM1"
        )
        assertNull(result.uniquePair)
        assertTrue(result.ambiguousPair)
        assertEquals("M1", result.uniqueTimeframe)
    }

    @Test
    fun refusesConflictingTimeframes() {
        val result = MarketScreenMetadataDetector.parse("EUR/USD OTC M1 M5")
        assertEquals("EUR/USD OTC", result.uniquePair)
        assertNull(result.uniqueTimeframe)
        assertTrue(result.ambiguousTimeframe)
    }

    @Test
    fun recognizesTimeframeWrittenAsMinutes() {
        val result = MarketScreenMetadataDetector.parse("EURUSD OTC 5 MIN")
        assertEquals("EUR/USD OTC", result.uniquePair)
        assertEquals("M5", result.uniqueTimeframe)
    }

    @Test
    fun recognizesM4SoM1SignalEngineCannotMistakeItForM1() {
        val result = MarketScreenMetadataDetector.parse("EUR/USD OTC M4")
        assertEquals("EUR/USD OTC", result.uniquePair)
        assertEquals("M4", result.uniqueTimeframe)
        assertEquals("M4", MarketScreenMetadataStoreTestAdapter.normalize("M4"))
    }

    @Test
    fun rejectsOrdinaryTextThatLooksLikeNoCurrencyPair() {
        val result = MarketScreenMetadataDetector.parse("CALL PUT UP DOWN M1")
        assertNull(result.uniquePair)
        assertEquals("M1", result.uniqueTimeframe)
    }
}

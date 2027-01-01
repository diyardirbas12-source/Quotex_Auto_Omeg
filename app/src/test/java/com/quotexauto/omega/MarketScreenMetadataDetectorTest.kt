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
    fun ignoresQlensOverlayMetadataInsteadOfTreatingItAsBrokerSelection() {
        val overlayOnly = """
            Q-LENS
            نظام السوق: بانتظار تحليل M4 • الاستراتيجية: M1 Five-Strategy Router
            M1: 88 شموع • Router
            الأصل: EUR/NZD OTC • لا يوجد دخول بعد
            الاستراتيجيات الخمس وحالتها:
            موجّه M4/M1 يجمع الأدلة من الاستراتيجيات السابقة والجديدة
        """.trimIndent()

        val result = MarketScreenMetadataDetector.parse(overlayOnly)

        assertNull(result.uniquePair)
        assertNull(result.uniqueTimeframe)
        assertFalse(result.ambiguousPair)
        assertFalse(result.ambiguousTimeframe)
        assertTrue(MarketScreenMetadataDetector.containsOwnOverlayMetadata(overlayOnly))
    }

    @Test
    fun readsBrokerMetadataWhenItAppearsAlongsideQlensOverlay() {
        val combined = """
            Q-LENS
            نظام السوق: بانتظار تحليل M4 • الاستراتيجية: M1 Five-Strategy Router
            M1: 88 شموع • Router
            الأصل: EUR/NZD OTC • لا يوجد دخول بعد
            الاستراتيجيات الخمس وحالتها:
            EUR/NZD OTC
            M1
        """.trimIndent()

        val result = MarketScreenMetadataDetector.parse(combined)

        assertEquals("EUR/NZD OTC", result.uniquePair)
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
    fun explicitMetadataAmbiguityInvalidatesPreviouslyConfirmedFieldOnly() {
        val ambiguousPair = MarketScreenMetadataDetector.parse(
            "EUR/USD OTC GBP/USD OTC M1"
        )
        val pairTrust = MarketScreenMetadataDetector.confirmationAfterParse(
            ambiguousPair, pairWasConfirmed = true, timeframeWasConfirmed = true
        )
        assertFalse(pairTrust.first)
        assertTrue(pairTrust.second)

        val ambiguousTimeframe = MarketScreenMetadataDetector.parse(
            "EUR/USD OTC M1 M5"
        )
        val timeframeTrust = MarketScreenMetadataDetector.confirmationAfterParse(
            ambiguousTimeframe, pairWasConfirmed = true, timeframeWasConfirmed = true
        )
        assertTrue(timeframeTrust.first)
        assertFalse(timeframeTrust.second)
    }

    @Test
    fun recognizesTimeframeWrittenAsMinutes() {
        val result = MarketScreenMetadataDetector.parse("EURUSD OTC 5 MIN")
        assertEquals("EUR/USD OTC", result.uniquePair)
        assertEquals("M5", result.uniqueTimeframe)
    }

    @Test
    fun rejectsOrdinaryTextThatLooksLikeNoCurrencyPair() {
        val result = MarketScreenMetadataDetector.parse("CALL PUT UP DOWN M1")
        assertNull(result.uniquePair)
        assertEquals("M1", result.uniqueTimeframe)
    }

    @Test
    fun recognizesGenericCryptoAndMetalPairsWithoutAWhitelist() {
        assertEquals("BTC/USDT OTC", MarketScreenMetadataDetector.parse("BTC/USDT OTC M1").uniquePair)
        assertEquals("XAU/USD", MarketScreenMetadataDetector.parse("XAU/USD M1").uniquePair)
        assertEquals("US100/USD", MarketScreenMetadataDetector.parse("US100/USD M1").uniquePair)
    }

    @Test
    fun ignoresChartControlsAndIndicatorNamesAsAssetPairs() {
        val result = MarketScreenMetadataDetector.parse("CALL/PUT RSI/MACD UP/DOWN M1")
        assertNull(result.uniquePair)
        assertFalse(result.ambiguousPair)
    }

    @Test
    fun recognizesM4SoTheServiceCannotTreatItAsM1() {
        val result = MarketScreenMetadataDetector.parse("EUR/USD OTC M4")
        assertEquals("M4", result.uniqueTimeframe)
        assertFalse(result.ambiguousTimeframe)
    }

    @Test
    fun rejectsNumericPriceAxisValuesAsAssetPairs() {
        val result = MarketScreenMetadataDetector.parse("1.09240/1.09310 M1")
        assertNull(result.uniquePair)
        assertFalse(result.ambiguousPair)
        assertEquals("M1", result.uniqueTimeframe)
    }

    @Test
    fun recognizesH4AndD1WithoutConfusingThemWithM1() {
        assertEquals("H4", MarketScreenMetadataDetector.parse("EUR/USD H4").uniqueTimeframe)
        assertEquals("D1", MarketScreenMetadataDetector.parse("EUR/USD D1").uniqueTimeframe)
    }

    @Test
    fun timeframeLabelsDoNotBecomeFalseAssetPairs() {
        val result = MarketScreenMetadataDetector.parse("M1 M2 M3 M4 M5 M10 M15 M30 H1 H4 D1")
        assertNull(result.uniquePair)
        assertFalse(result.ambiguousPair)
    }

    @Test
    fun recognizesHourlyTimeframeH1() {
        val result = MarketScreenMetadataDetector.parse("EUR/USD OTC H1")
        assertEquals("H1", result.uniqueTimeframe)
        assertFalse(result.ambiguousTimeframe)
    }

    @Test
    fun recognizesHourlyTimeframeWrittenAsOneHour() {
        val result = MarketScreenMetadataDetector.parse("EUR/USD OTC 1H")
        assertEquals("H1", result.uniqueTimeframe)
    }
}

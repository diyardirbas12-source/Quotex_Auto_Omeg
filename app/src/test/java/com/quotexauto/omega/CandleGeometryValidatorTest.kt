package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CandleGeometryValidatorTest {
    @Test fun rejectsImpossibleOhlcAndColorDirectionConflict() {
        val valid = VisualCandle(10, 40.0, 52.0, 38.0, 50.0, true, detectionConfidence = 0.9)
        val impossible = VisualCandle(20, 40.0, 42.0, 39.0, 50.0, true)
        val contradictory = VisualCandle(30, 50.0, 55.0, 45.0, 46.0, true)
        val report = CandleGeometryValidator.validate(listOf(valid, impossible, contradictory))
        assertEquals(1, report.candles.size)
        assertEquals(2, report.rejectedCandles)
        assertTrue(report.geometryQuality in 0.0..1.0)
    }

    @Test fun collapsesNearDuplicateCandleCentersAndReportsTheRemoval() {
        val first = VisualCandle(
            10, 45.0, 50.0, 40.0, 48.0, true, detectionConfidence = 0.70
        )
        val duplicate = first.copy(x = 11, detectionConfidence = 0.96)
        val next = VisualCandle(
            20, 48.0, 54.0, 47.0, 52.0, true, detectionConfidence = 0.90
        )
        val report = CandleGeometryValidator.validate(listOf(first, duplicate, next))
        assertEquals(2, report.candles.size)
        assertEquals(1, report.duplicateCandidates)
        assertEquals(0.96, report.candles.first().detectionConfidence, 0.0001)
    }

    @Test fun sortsCandidatesAndKeepsBestDuplicate() {
        val low = VisualCandle(10, 45.0, 50.0, 40.0, 48.0, true, detectionConfidence = 0.7)
        val high = low.copy(detectionConfidence = 0.95)
        val other = VisualCandle(20, 48.0, 54.0, 47.0, 52.0, true, detectionConfidence = 0.9)
        val report = CandleGeometryValidator.validate(listOf(other, low, high))
        assertEquals(2, report.candles.size)
        assertEquals(0.95, report.candles.first().detectionConfidence, 0.0001)
        assertTrue(report.candles[0].x < report.candles[1].x)
    }
}

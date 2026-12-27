package com.quotexauto.omega

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OhlcCsvImporterTest {
    @Test
    fun parsesAndChronologicallySortsM1OhlcRows() {
        val rows = (59 downTo 0).joinToString("\n") { i ->
            val time = 1_700_000_000L + i * 60L
            val close = 1.1000 + i * 0.0001
            "$time," + (close - 0.00005) + "," + (close + 0.00008) + "," + (close - 0.00009) + "," + close
        }
        val history = OhlcCsvImporter.parse("timestamp,open,high,low,close\n" + rows, "EUR/USD")
        assertEquals(60, history.bars.size)
        assertTrue(history.bars.first().timestampMillis < history.bars.last().timestampMillis)
        assertEquals("EUR/USD", history.asset)
        assertTrue(history.bars.all { it.high >= it.open && it.high >= it.close && it.low <= it.open && it.low <= it.close })
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsDuplicateTimestamps() {
        val rows = (0 until 60).joinToString("\n") {
            "1700000000000,1.0,1.2,0.9,1.1"
        }
        OhlcCsvImporter.parse("timestamp,open,high,low,close\n$rows", "EUR/USD")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInconsistentOhlcGeometry() {
        val rows = (0 until 50).joinToString("\n") { i ->
            val time = 1_700_000_000_000L + i * 60_000L
            "$time,1.0,0.9,0.8,1.1"
        }
        OhlcCsvImporter.parse("timestamp,open,high,low,close\n$rows", "EUR/USD")
    }
}

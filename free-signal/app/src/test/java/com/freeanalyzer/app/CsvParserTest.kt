package com.freeanalyzer.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvParserTest {
    @Test
    fun parsesHeaderAndEpochSeconds() {
        val start = 1_700_000_000L
        val csv = buildString {
            append("time,open,high,low,close\n")
            repeat(60) { i ->
                val price = 1.1 + i * 0.0001
                append((start + i * 60).toString() + "," + (price - 0.00005) + "," +
                    (price + 0.0001) + "," + (price - 0.0001) + "," + price + "\n")
            }
        }
        val bars = CsvParser.parse(csv)
        assertEquals(60, bars.size)
        assertEquals(start, bars.first().time)
        assertTrue(bars.last().close > bars.first().close)
    }

    @Test
    fun parsesIsoDateTimes() {
        val csv = buildString {
            append("timestamp,open,high,low,close\n")
            repeat(60) { i ->
                val minute = i.toString().padStart(2, '0')
                val price = 1.2 + i * 0.00001
                append("2025-01-01T10:" + minute + ":00Z," + (price - 0.00002) + "," +
                    (price + 0.00003) + "," + (price - 0.00003) + "," + price + "\n")
            }
        }
        assertEquals(60, CsvParser.parse(csv).size)
    }
}

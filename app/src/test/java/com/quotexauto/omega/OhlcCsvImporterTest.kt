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

    @Test
    fun walkForwardExcludesTargetsSeparatedByMissingM1Intervals() {
        val rows = (0 until 60).joinToString("\n") { i ->
            val gapAdjustedIndex = i + if (i >= 55) 1 else 0
            val time = 1_700_000_000L + gapAdjustedIndex * 60L
            val close = 1.1000 + i * 0.0001
            "$time," + (close - 0.00005) + "," + (close + 0.00008) + "," + (close - 0.00009) + "," + close
        }
        val history = OhlcCsvImporter.parse("timestamp,open,high,low,close\n" + rows, "EUR/USD", "M1")
        assertEquals(1, history.missingIntervalCount)

        val result = HistoricalBacktester.evaluateImported(history)
        assertEquals(10, result.holdoutSamples + result.excludedDataGaps)
        assertEquals(5, result.holdoutSamples)
        assertEquals(5, result.excludedDataGaps)
        assertTrue(!result.isReady)
    }

    @Test
    fun normalizesUnixEpochSecondsMillisecondsMicrosecondsAndNanoseconds() {
        val expectedMillis = 1_700_000_000_000L
        val samples = listOf(
            "1700000000",
            "1700000000000",
            "1700000000000000",
            "1700000000000000000"
        )
        samples.forEach { epoch ->
            val rows = (0 until 60).joinToString("\n") { index ->
                val numericTime = when (epoch.length) {
                    10 -> 1_700_000_000L + index * 60L
                    13 -> 1_700_000_000_000L + index * 60_000L
                    16 -> 1_700_000_000_000_000L + index * 60_000_000L
                    else -> 1_700_000_000_000_000_000L + index * 60_000_000_000L
                }
                val close = 1.1000 + index * 0.0001
                "$numericTime," + (close - 0.00005) + "," + (close + 0.00008) + "," + (close - 0.00009) + "," + close
            }
            val history = OhlcCsvImporter.parse("timestamp,open,high,low,close\n" + rows, "EUR/USD", "M1")
            assertEquals(expectedMillis, history.bars.first().timestampMillis)
            assertEquals(0, history.missingIntervalCount)
        }
    }

    @Test
    fun parsesCompactCalendarTimestampsAsDatesRatherThanUnixEpochs() {
        val base = java.time.LocalDateTime.of(2023, 11, 14, 22, 13)
        val formatter = java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
        val rows = (0 until 60).joinToString("\n") { index ->
            val time = base.plusMinutes(index.toLong()).format(formatter)
            val close = 1.1000 + index * 0.0001
            "$time," + (close - 0.00005) + "," + (close + 0.00008) + "," + (close - 0.00009) + "," + close
        }
        val history = OhlcCsvImporter.parse(
            "timestamp,open,high,low,close\n" + rows, "EUR/USD", "M1"
        )
        assertEquals(1_699_999_980_000L, history.bars.first().timestampMillis)
        assertEquals(0, history.missingIntervalCount)
    }

    @Test
    fun parsesCompactCalendarMinuteTimestampsWithoutSeconds() {
        val base = java.time.LocalDateTime.of(2023, 11, 14, 22, 13)
        val formatter = java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmm")
        val rows = (0 until 60).joinToString("\n") { index ->
            val time = base.plusMinutes(index.toLong()).format(formatter)
            val close = 1.1000 + index * 0.0001
            "$time," + (close - 0.00005) + "," + (close + 0.00008) + "," + (close - 0.00009) + "," + close
        }
        val history = OhlcCsvImporter.parse(
            "timestamp,open,high,low,close\n" + rows, "EUR/USD", "M1"
        )
        assertEquals(1_699_999_980_000L, history.bars.first().timestampMillis)
        assertEquals(0, history.missingIntervalCount)
    }

    @Test
    fun preservesTheImportedM5TimeframeAndChecksItsOwnInterval() {
        val rows = (0 until 60).joinToString("\n") { i ->
            val time = 1_700_000_000L + i * 300L
            val close = 1.1000 + i * 0.0001
            "$time," + (close - 0.00005) + "," + (close + 0.00008) + "," + (close - 0.00009) + "," + close
        }
        val history = OhlcCsvImporter.parse("timestamp,open,high,low,close\n" + rows, "EUR/USD", "M5")
        assertEquals("M5", history.timeframe)
        assertEquals(300_000L, history.expectedIntervalMillis)
        assertEquals(0, history.missingIntervalCount)
    }

    @Test
    fun usesNarrowTimestampToleranceRatherThanAcceptingHalfOrOneAndHalfIntervals() {
        assertTrue(OhlcCsvImporter.matchesExpectedInterval(61_000L, 60_000L))
        assertTrue(!OhlcCsvImporter.matchesExpectedInterval(30_000L, 60_000L))
        assertTrue(!OhlcCsvImporter.matchesExpectedInterval(90_000L, 60_000L))
        assertTrue(!OhlcCsvImporter.matchesExpectedInterval(120_000L, 60_000L))
        assertTrue(OhlcCsvImporter.matchesExpectedInterval(303_000L, 300_000L))
    }

    @Test
    fun recognizesFourMinuteDataIntervalSeparatelyFromM1() {
        assertEquals(240_000L, OhlcCsvImporter.expectedIntervalMillis("M4"))
        assertEquals(60_000L, OhlcCsvImporter.expectedIntervalMillis("M1"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnsupportedImportedTimeframe() {
        OhlcCsvImporter.parse(
            "timestamp,open,high,low,close\n" + (0 until 60).joinToString("\n") { i ->
                val time = 1_700_000_000L + i * 60L
                "$time,1.0,1.2,0.9,1.1"
            },
            "EUR/USD",
            "M7"
        )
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
        val rows = (0 until 60).joinToString("\n") { i ->
            val time = 1_700_000_000_000L + i * 60_000L
            "$time,1.0,0.9,0.8,1.1"
        }
        OhlcCsvImporter.parse("timestamp,open,high,low,close\n$rows", "EUR/USD")
    }
}

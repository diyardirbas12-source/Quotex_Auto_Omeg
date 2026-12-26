package com.quotexauto.omega

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class Signal(
    val pair: String,
    val timeframe: String,
    val entryTime: String,
    val direction: String,
    val rawText: String,
    val entryEpochMillis: Long = 0L,
    val receivedAtMillis: Long = System.currentTimeMillis(),
    val source: String = "@EyadTraderBot"
) {
    val id: String
        get() = "${pair.uppercase(Locale.ROOT)}|${timeframe.uppercase(Locale.ROOT)}|${entryTime}|${direction.uppercase(Locale.ROOT)}|${entryEpochMillis}"
}

object SignalParser {
    private val pairRegex = Regex("\\b[A-Z]{3}\\s*[/_-]?\\s*[A-Z]{3}(?:[- ]?OTCq?)?\\b", RegexOption.IGNORE_CASE)
    private val timeRegex = Regex("\\b(?:[01]?\\d|2[0-3]):[0-5]\\d(?::[0-5]\\d)?\\b")
    private val timeframeRegex = Regex("\\bM[1-5]\\b|\\b[1-5]\\s*(?:MIN|MINUTE)S?\\b", RegexOption.IGNORE_CASE)

    fun isTargetBot(sourceMetadata: String): Boolean {
        val normalized = sourceMetadata.lowercase(Locale.ROOT)
            .replace("@", "")
            .filter { it.isLetterOrDigit() }
        return normalized.contains("eyadtraderbot")
    }

    fun parse(text: String, source: String = "@EyadTraderBot", nowMillis: Long = System.currentTimeMillis()): Signal? {
        val normalized = text.uppercase(Locale.ROOT).replace('—', '-')
        val direction = when {
            Regex("\\b(?:PUT|DOWN)\\b").containsMatchIn(normalized) -> "PUT"
            Regex("\\b(?:CALL|UP)\\b").containsMatchIn(normalized) -> "CALL"
            else -> return null
        }
        val pairMatch = pairRegex.find(normalized) ?: return null
        val pair = pairMatch.value.replace(Regex("\\s+"), "")
            .replace("OTCQ", "-OTC")
        val time = timeRegex.find(normalized)?.value ?: return null
        val timeframeMatch = timeframeRegex.find(normalized)?.value
        val timeframe = when {
            timeframeMatch == null -> "M1"
            timeframeMatch.startsWith("M", true) -> timeframeMatch.uppercase(Locale.ROOT)
            else -> "M" + timeframeMatch.trim().first()
        }
        val epoch = entryEpochMillis(time, nowMillis) ?: return null
        return Signal(pair, timeframe, time, direction, text, epoch, nowMillis, source)
    }

    fun entryEpochMillis(timeText: String, nowMillis: Long = System.currentTimeMillis()): Long? = try {
        val formatter = if (timeText.length == 8) DateTimeFormatter.ofPattern("HH:mm:ss") else DateTimeFormatter.ofPattern("HH:mm")
        val time = LocalTime.parse(timeText, formatter)
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        var target = today.atTime(time).atZone(zone).toInstant().toEpochMilli()
        val delta = target - nowMillis
        // A time just passed is stale; a time far in the past is treated as tomorrow.
        if (delta < -15 * 60_000L) {
            target = today.plusDays(1).atTime(time).atZone(zone).toInstant().toEpochMilli()
        }
        target
    } catch (_: Exception) {
        null
    }
}

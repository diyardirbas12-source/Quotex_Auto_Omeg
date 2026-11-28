package com.quotexauto.omega

import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class Signal(val pair: String, val timeframe: String, val entryTime: String, val direction: String, val rawText: String)

object SignalParser {
    private val pairRegex = Regex("\\b[A-Z]{3}\\s*/?\\s*[A-Z]{3}(?:-OTC)?\\b", RegexOption.IGNORE_CASE)
    private val timeRegex = Regex("\\b(?:[01]\\d|2[0-3]):[0-5]\\d(?::[0-5]\\d)?\\b")
    private val tfRegex = Regex("\\bM[1-5]\\b", RegexOption.IGNORE_CASE)

    fun parse(text: String): Signal? {
        val normalized = text.uppercase(Locale.ROOT).replace('—', '-')
        val direction = when {
            Regex("\\bPUT\\b").containsMatchIn(normalized) -> "PUT"
            Regex("\\bCALL\\b").containsMatchIn(normalized) -> "CALL"
            else -> return null
        }
        val pair = pairRegex.find(normalized)?.value?.replace(Regex("\\s+"), "") ?: return null
        val time = timeRegex.find(normalized)?.value ?: return null
        val timeframe = tfRegex.find(normalized)?.value ?: "M1"
        return Signal(pair, timeframe, time, direction, text)
    }

    fun reminderEpochMillis(signal: Signal, nowMillis: Long = System.currentTimeMillis()): Long? = try {
        val formatter = if (signal.entryTime.length == 8) DateTimeFormatter.ofPattern("HH:mm:ss") else DateTimeFormatter.ofPattern("HH:mm")
        val entry = LocalTime.parse(signal.entryTime, formatter)
        var target = java.time.LocalDate.now().atTime(entry).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        if (target < nowMillis - 60_000L) target += 86_400_000L
        target - 10_000L
    } catch (_: Exception) { null }
}

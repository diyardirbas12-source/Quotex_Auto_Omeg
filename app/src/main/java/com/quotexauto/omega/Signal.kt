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
    private val pairRegex = Regex("\\b([A-Z]{3})\\s*([/_-]?)\\s*([A-Z]{3})(?:[- ]?OTCq?)?\\b", RegexOption.IGNORE_CASE)
    private val timeRegex = Regex("\\b(?:[01]?\\d|2[0-3]):[0-5]\\d(?::[0-5]\\d)?\\b")
    private val payoutRegex = Regex("\\b(?:PAYOUT|RETURN)\\s*[:=]?\\s*(\\d{1,3}(?:\\.\\d+)?)\\s*%?", RegexOption.IGNORE_CASE)\n    private val timeframeRegex = Regex("\\bM[1-5]\\b|\\b[1-5]\\s*(?:MIN|MINUTE)S?\\b", RegexOption.IGNORE_CASE)
    private val validSymbols = setOf(
        "USD", "EUR", "GBP", "JPY", "CHF", "AUD", "CAD", "NZD", "SGD", "HKD",
        "CNY", "CNH", "TRY", "ZAR", "MXN", "BRL", "RUB", "INR", "KRW", "PLN",
        "SEK", "NOK", "DKK", "THB", "IDR", "PHP", "AED", "SAR", "ILS", "HUF",
        "CZK", "RON", "BGN", "BTC", "ETH", "LTC", "XRP", "BCH", "ADA", "DOG",
        "SOL", "BNB", "DOT", "TRX", "EOS", "XMR", "DAS", "NEO", "ETC", "LIN",
        "XAU", "XAG"
    )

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

        val pairMatch = pairRegex.findAll(normalized).firstOrNull { match ->
            val left = match.groupValues[1]
            val right = match.groupValues[3]
            left in validSymbols && right in validSymbols
        } ?: return null

        val isOtc = pairMatch.value.contains("OTC", ignoreCase = true)
        val pair = pairMatch.groupValues[1] + pairMatch.groupValues[3] + if (isOtc) "-OTC" else ""

        val time = timeRegex.find(normalized)?.value ?: return null
        val timeframeMatch = timeframeRegex.find(normalized)?.value
        val timeframe = when {
            timeframeMatch == null -> "M1"
            timeframeMatch.startsWith("M", true) -> timeframeMatch.uppercase(Locale.ROOT)
            else -> "M" + timeframeMatch.trim().first()
        }
        val epoch = entryEpochMillis(time, nowMillis) ?: return null
        val payout = payoutRegex.find(normalized)?.groupValues?.get(1)?.let { "$it%" }\n        return Signal(pair, timeframe, time, direction, text, epoch, nowMillis, source, payout)
    }

    fun entryEpochMillis(timeText: String, nowMillis: Long = System.currentTimeMillis()): Long? = try {
        val normalizedTime = if (timeText.length == 4 || timeText.length == 7) "0$timeText" else timeText
        val formatter = if (normalizedTime.length == 8) {
            DateTimeFormatter.ofPattern("HH:mm:ss")
        } else {
            DateTimeFormatter.ofPattern("HH:mm")
        }
        val time = LocalTime.parse(normalizedTime, formatter)
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        var target = today.atTime(time).atZone(zone).toInstant().toEpochMilli()
        val delta = target - nowMillis

        // Only roll over when the signal time is more than 12 hours behind local time.
        // Signals that are slightly or moderately late remain stale and are rejected.
        if (delta < -12L * 60L * 60L * 1_000L) {
            target = today.plusDays(1).atTime(time).atZone(zone).toInstant().toEpochMilli()
        }
        target
    } catch (_: Exception) {
        null
    }
}

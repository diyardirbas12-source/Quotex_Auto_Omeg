package com.quotexauto.omega

import android.content.Context
import java.util.Locale

data class DetectedMarketMetadata(
    val uniquePair: String?,
    val uniqueTimeframe: String?,
    val pairCandidates: Set<String>,
    val timeframeCandidates: Set<String>,
    val ambiguousPair: Boolean,
    val ambiguousTimeframe: Boolean
)

/**
 * Conservative text parser for ML Kit OCR output. If the screen contains a
 * watchlist with several pairs or several timeframe labels, it deliberately
 * returns no unique selection rather than guessing which chart is active.
 */
object MarketScreenMetadataDetector {
    private val validSymbols = setOf(
        "USD", "EUR", "GBP", "JPY", "CHF", "AUD", "CAD", "NZD", "SGD", "HKD",
        "CNY", "CNH", "TRY", "ZAR", "MXN", "BRL", "RUB", "INR", "KRW", "PLN",
        "SEK", "NOK", "DKK", "THB", "IDR", "PHP", "AED", "SAR", "ILS", "HUF",
        "CZK", "RON", "BGN", "BTC", "ETH", "LTC", "XRP", "BCH", "ADA", "DOG",
        "SOL", "BNB", "DOT", "TRX", "EOS", "XMR", "DAS", "NEO", "ETC", "LIN",
        "XAU", "XAG"
    )
    private val pairRegex = Regex(
        "\\b([A-Z]{3})\\s*[/_ -]?\\s*([A-Z]{3})(?:\\s*\\(?\\s*(OTC)\\s*\\)?)?\\b",
        RegexOption.IGNORE_CASE
    )
    private val timeframeRegex = Regex(
        "\\bM\\s*(1|2|3|4|5|10|15|30)\\b|\\b(1|2|3|4|5|10|15|30)\\s*(?:MIN|MINUTE)S?\\b",
        RegexOption.IGNORE_CASE
    )

    fun isSupportedPair(pairText: String): Boolean {
        val compact = pairText.uppercase(Locale.ROOT).filter { it.isLetterOrDigit() }
            .removeSuffix("OTC")
        if (compact.length != 6) return false
        return compact.substring(0, 3) in validSymbols &&
            compact.substring(3, 6) in validSymbols
    }

    fun parse(ocrText: String): DetectedMarketMetadata {
        val normalized = ocrText.uppercase(Locale.ROOT)
            .replace("／", "/")
            .replace("–", "-")
        val pairs = pairRegex.findAll(normalized).mapNotNull { match ->
            val base = match.groupValues[1] + match.groupValues[2]
            if (match.groupValues[1] !in validSymbols || match.groupValues[2] !in validSymbols) {
                null
            } else {
                match.groupValues[1] + "/" + match.groupValues[2] +
                    if (match.groupValues[3].isNotBlank()) " OTC" else ""
            }
        }.toSet()
        val timeframes = timeframeRegex.findAll(normalized).mapNotNull { match ->
            val number = match.groupValues[1].ifBlank { match.groupValues[2] }.toIntOrNull()
            number?.let { "M" + it }
        }.toSet()
        val uniquePair = pairs.singleOrNull()
        val uniqueTimeframe = timeframes.singleOrNull()
        return DetectedMarketMetadata(
            uniquePair = uniquePair,
            uniqueTimeframe = uniqueTimeframe,
            pairCandidates = pairs,
            timeframeCandidates = timeframes,
            ambiguousPair = pairs.size > 1,
            ambiguousTimeframe = timeframes.size > 1
        )
    }
}

object MarketScreenMetadataStore {
    private const val PREFS = "q_lens_screen_metadata"

    fun timeframe(context: Context): String =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("timeframe", "M1") ?: "M1"

    fun setTimeframe(context: Context, timeframe: String): String {
        val clean = timeframe.trim().uppercase(Locale.ROOT)
        require(clean in setOf("M1", "M2", "M3", "M4", "M5", "M10", "M15", "M30")) {
            "الإطار الزمني المستخرج غير مدعوم."
        }
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString("timeframe", clean).apply()
        return clean
    }

    fun status(context: Context): String =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("status", "بانتظار قراءة الزوج والإطار من شاشة الرسم") ?: "بانتظار قراءة الزوج والإطار من شاشة الرسم"

    fun setStatus(context: Context, value: String) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString("status", value.take(180)).apply()
    }

    fun clear(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .clear().apply()
    }
}

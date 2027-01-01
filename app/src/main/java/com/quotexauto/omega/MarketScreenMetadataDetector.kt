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
    // Generic tickers make the strategy asset-agnostic: EUR/USD, XAU/USD,
    // BTC/USDT, US100/USD and other separated symbols can be recognized.
    // Common chart controls and indicator names are excluded to avoid false pairs.
    private val excludedTokens = setOf(
        "CALL", "PUT", "BUY", "SELL", "UP", "DOWN", "HIGH", "LOW",
        "OPEN", "CLOSE", "TIME", "DATE", "RSI", "MACD", "EMA", "ATR",
        "AO", "BB", "M1", "M2", "M3", "M4", "M5", "M10", "M15", "M30",
        "H1", "H4", "D1", "MIN", "MINUTE", "HOUR", "OTC"
    )
    private val pairRegex = Regex(
        "\\b([A-Z0-9]{2,8})\\s*[/_-]\\s*([A-Z0-9]{2,8})(?:\\s*\\(?\\s*(OTC)\\s*\\)?)?\\b",
        RegexOption.IGNORE_CASE
    )
    private val compactSymbols = setOf(
        "USD", "EUR", "GBP", "JPY", "CHF", "AUD", "CAD", "NZD", "SGD", "HKD",
        "CNY", "CNH", "TRY", "ZAR", "MXN", "BRL", "RUB", "INR", "KRW", "PLN",
        "SEK", "NOK", "DKK", "THB", "IDR", "PHP", "AED", "SAR", "ILS", "HUF",
        "CZK", "RON", "BGN", "BTC", "ETH", "LTC", "XRP", "BCH", "ADA", "DOG",
        "SOL", "BNB", "DOT", "TRX", "EOS", "XMR", "DAS", "NEO", "ETC", "LIN",
        "XAU", "XAG"
    )
    private val compactPairRegex = Regex(
        "\\b([A-Z]{3})([A-Z]{3})(?:\\s*\\(?\\s*(OTC)\\s*\\)?)?\\b",
        RegexOption.IGNORE_CASE
    )
    private val timeframeRegex = Regex(
        "\\b(?:H\\s*[14]|[14]\\s*H)\\b|\\b(?:D\\s*1|1\\s*D)\\b|\\b60\\s*(?:MIN|MINUTE)S?\\b|\\bM\\s*(1|2|3|4|5|10|15|30)\\b|\\b(1|2|3|4|5|10|15|30)\\s*(?:MIN|MINUTE)S?\\b",
        RegexOption.IGNORE_CASE
    )

    private val overlayPairPattern = Regex("\\bM\\s*4\\s*/\\s*M\\s*1\\b", RegexOption.IGNORE_CASE)
    private val overlayCandleCountPattern = Regex(
        "\\bM\\s*1\\s*[:：]\\s*\\d+\\s*(?:CANDLES?|شموع)\\b",
        RegexOption.IGNORE_CASE
    )

    /**
     * The Android floating panel is included in MediaProjection frames.
     * Its own labels contain "M4/M1", the strategy name and the selected pair,
     * which can be misread as broker metadata and create a false ambiguity.
     * Remove only those known Q-LENS lines before parsing the broker screen.
     */
    internal fun containsOwnOverlayMetadata(ocrText: String): Boolean =
        ocrText.lineSequence().any(::isOwnOverlayLine)

    private fun stripOwnOverlayMetadata(ocrText: String): String =
        ocrText.lineSequence()
            .filterNot(::isOwnOverlayLine)
            .joinToString("\n")
            .trim()

    private fun isOwnOverlayLine(line: String): Boolean {
        val upper = line.uppercase(Locale.ROOT)
        return upper.contains("FIVE-STRATEGY") ||
            upper.contains("FIVE STRATEGY") ||
            overlayPairPattern.containsMatchIn(line) ||
            overlayCandleCountPattern.containsMatchIn(line) ||
            line.contains("الاستراتيجيات الخمس") ||
            line.contains("موجّه M4", ignoreCase = true) ||
            line.contains("موجه M4", ignoreCase = true) ||
            line.contains("نظام السوق:") ||
            line.contains("الأصل:") ||
            line.contains("الاصل:") ||
            line.contains("لا يوجد دخول") ||
            upper.contains("NO ENTRY")
    }

    /**
     * Preserve trust across a transient OCR miss, but revoke a previously confirmed
     * field when the current frame explicitly contains conflicting candidates.
     */
    internal fun confirmationAfterParse(
        metadata: DetectedMarketMetadata,
        pairWasConfirmed: Boolean,
        timeframeWasConfirmed: Boolean
    ): Pair<Boolean, Boolean> =
        (pairWasConfirmed && !metadata.ambiguousPair) to
            (timeframeWasConfirmed && !metadata.ambiguousTimeframe)

    fun parse(ocrText: String): DetectedMarketMetadata {
        val brokerText = stripOwnOverlayMetadata(ocrText)
        val normalized = brokerText.uppercase(Locale.ROOT)
            .replace("／", "/")
            .replace("–", "-")
        val separatedPairs = pairRegex.findAll(normalized).mapNotNull { match ->
            val base = match.groupValues[1]
            val quote = match.groupValues[2]
            if (base in excludedTokens || quote in excludedTokens || base == quote ||
                base.none { it.isLetter() } || quote.none { it.isLetter() }
            ) {
                null
            } else {
                base + "/" + quote + if (match.groupValues[3].isNotBlank()) " OTC" else ""
            }
        }.toSet()
        val compactPairs = compactPairRegex.findAll(normalized).mapNotNull { match ->
            val base = match.groupValues[1]
            val quote = match.groupValues[2]
            if (base !in compactSymbols || quote !in compactSymbols || base == quote) {
                null
            } else {
                base + "/" + quote + if (match.groupValues[3].isNotBlank()) " OTC" else ""
            }
        }.toSet()
        val pairs = separatedPairs + compactPairs
        val timeframes = timeframeRegex.findAll(normalized).mapNotNull { match ->
            val token = match.value.replace(" ", "")
            when {
                token == "H1" || token == "1H" || token.startsWith("60") -> "H1"
                token == "H4" || token == "4H" -> "H4"
                token == "D1" || token == "1D" -> "D1"
                else -> {
                    val number = match.groupValues[1].ifBlank { match.groupValues[2] }.toIntOrNull()
                    number?.let { "M" + it }
                }
            }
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
        require(clean in setOf("M1", "M2", "M3", "M4", "M5", "M10", "M15", "M30", "H1", "H4", "D1")) {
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

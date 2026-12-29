package com.quotexauto.omega

import android.content.Context
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoField
import java.util.Locale
import java.security.MessageDigest
import kotlin.math.abs

data class OhlcBar(
    val timestampMillis: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double
)

data class OhlcHistory(
    val asset: String,
    val timeframe: String,
    val bars: List<OhlcBar>,
    val importedAtMillis: Long = System.currentTimeMillis()
) {
    val expectedIntervalMillis: Long?
        get() = OhlcCsvImporter.expectedIntervalMillis(timeframe)

    /** Number of adjacent rows that are not approximately one timeframe apart. */
    val missingIntervalCount: Int
        get() {
            val expected = expectedIntervalMillis ?: return 0
            return bars.zipWithNext().count { (previous, next) ->
                val delta = next.timestampMillis - previous.timestampMillis
                !OhlcCsvImporter.matchesExpectedInterval(delta, expected)
            }
        }
}

object OhlcCsvImporter {
    const val MAX_BARS = 10_000
    const val MIN_BARS = 60

    /**
     * Candle timestamps must represent one full interval. A wide 0.5x–1.5x
     * range incorrectly accepted 30–90 second spacing as M1.
     */
    fun matchesExpectedInterval(actualMillis: Long, expectedMillis: Long): Boolean {
        if (actualMillis <= 0L || expectedMillis <= 0L) return false
        val tolerance = maxOf(2_000L, (expectedMillis * 0.01).toLong())
        return abs(actualMillis - expectedMillis) <= tolerance
    }

    fun expectedIntervalMillis(timeframe: String): Long? =
        when (timeframe.trim().uppercase(Locale.ROOT)) {
            "M1" -> 60_000L
            "M2" -> 120_000L
            "M3" -> 180_000L
            "M4" -> 240_000L
            "M5" -> 300_000L
            "M10" -> 600_000L
            "M15" -> 900_000L
            "M30" -> 1_800_000L
            "H1" -> 3_600_000L
            "H4" -> 14_400_000L
            "D1" -> 86_400_000L
            else -> null
        }

    fun parse(
        rawCsv: String,
        asset: String,
        timeframe: String = "M1"
    ): OhlcHistory {
        require(rawCsv.isNotBlank()) { "ملف CSV فارغ." }
        val cleanAsset = asset.trim().uppercase(Locale.ROOT)
            .replace(Regex("\\s+"), " ")
        require(cleanAsset.length in 3..24) { "اسم الزوج غير صالح." }
        require(expectedIntervalMillis(timeframe) != null) {
            "الإطار الزمني غير مدعوم: " + timeframe
        }

        val lines = rawCsv.lineSequence()
            .map { it.trim().removePrefix("\uFEFF") }
            .filter { it.isNotBlank() }
            .toList()
        require(lines.size <= MAX_BARS + 2) {
            "الملف يتجاوز حد " + MAX_BARS + " شمعة. قسّمه إلى ملفات أصغر."
        }
        require(lines.size >= MIN_BARS) {
            "يلزم " + MIN_BARS + " شمعة على الأقل لاختبار زمني ذي معنى."
        }

        val separator = if (lines.first().count { it == ';' } > lines.first().count { it == ',' }) ';' else ','
        val firstCells = splitLine(lines.first(), separator)
        val header = firstCells.map { normalizeHeader(it) }
        val hasHeader = header.any { it in setOf("time", "timestamp", "date", "datetime") } &&
            header.contains("open") && header.contains("high") && header.contains("low") && header.contains("close")
        val indices = if (hasHeader) {
            val timeIndex = header.indexOfFirst { it in setOf("time", "timestamp", "date", "datetime") }
            CsvColumns(timeIndex, header.indexOf("open"), header.indexOf("high"), header.indexOf("low"), header.indexOf("close"))
        } else CsvColumns(0, 1, 2, 3, 4)

        val startAt = if (hasHeader) 1 else 0
        val parsed = ArrayList<OhlcBar>(lines.size - startAt)
        var rowNumber = startAt
        for (line in lines.drop(startAt)) {
            rowNumber++
            val cells = splitLine(line, separator)
            require(cells.size > maxOf(indices.time, indices.open, indices.high, indices.low, indices.close)) {
                "عدد أعمدة CSV غير كافٍ في السطر " + rowNumber
            }
            val time = parseTimestamp(cells[indices.time])
                ?: throw IllegalArgumentException("تعذّر قراءة وقت الشمعة في السطر " + rowNumber)
            val open = parseNumber(cells[indices.open], rowNumber)
            val high = parseNumber(cells[indices.high], rowNumber)
            val low = parseNumber(cells[indices.low], rowNumber)
            val close = parseNumber(cells[indices.close], rowNumber)
            require(high >= maxOf(open, close) && low <= minOf(open, close) && high > low) {
                "قيم OHLC غير متسقة في السطر " + rowNumber
            }
            parsed.add(OhlcBar(time, open, high, low, close))
        }

        val sorted = parsed.sortedBy { it.timestampMillis }
        require(sorted.size >= MIN_BARS) { "لا توجد شموع صالحة كافية بعد تحليل CSV." }
        require(sorted.map { it.timestampMillis }.distinct().size == sorted.size) {
            "يحتوي الملف على طوابع زمنية مكررة؛ أزل الصفوف المكررة أولاً."
        }
        return OhlcHistory(cleanAsset, timeframe.uppercase(Locale.ROOT), sorted)
    }

    private data class CsvColumns(
        val time: Int,
        val open: Int,
        val high: Int,
        val low: Int,
        val close: Int
    )

    private fun splitLine(line: String, separator: Char): List<String> =
        line.split(separator).map { it.trim().trim('"') }

    private fun normalizeHeader(value: String): String =
        value.lowercase(Locale.ROOT).replace(Regex("[^a-z]"), "")

    private fun parseNumber(value: String, row: Int): Double {
        val number = value.trim().replace(" ", "").replace(",", ".").toDoubleOrNull()
        require(number != null && number.isFinite()) {
            "قيمة سعر غير رقمية في السطر " + row
        }
        return number
    }

    private fun parseTimestamp(raw: String): Long? {
        val value = raw.trim().trim('"')
        // Some exporters use timezone-less compact calendar stamps
        // (yyyyMMddHHmm or yyyyMMddHHmmss), not Unix epochs. Interpret them as UTC.
        if (value.all { it.isDigit() } && value.length in setOf(12, 14)) {
            val pattern = if (value.length == 12) "uuuuMMddHHmm" else "uuuuMMddHHmmss"
            val formatter = DateTimeFormatterBuilder()
                .appendPattern(pattern)
                .parseDefaulting(ChronoField.SECOND_OF_MINUTE, 0)
                .toFormatter(Locale.ROOT)
            try {
                return LocalDateTime.parse(
                    value, formatter
                ).toInstant(ZoneOffset.UTC).toEpochMilli()
            } catch (_: DateTimeParseException) {
                return null
            }
        }
        value.toLongOrNull()?.let { numeric ->
            // Unix epochs appear in seconds, milliseconds, microseconds and
            // nanoseconds depending on the data exporter. Normalize them all
            // to milliseconds before any interval comparison or backtest.
            return when {
                numeric >= 100_000_000_000_000_000L -> numeric / 1_000_000L
                numeric >= 100_000_000_000_000L -> numeric / 1_000L
                numeric >= 100_000_000_000L -> numeric
                numeric >= 1_000_000_000L -> numeric * 1_000L
                else -> null
            }
        }
        try { return Instant.parse(value).toEpochMilli() } catch (_: DateTimeParseException) { }
        try { return OffsetDateTime.parse(value).toInstant().toEpochMilli() } catch (_: DateTimeParseException) { }
        val patterns = listOf(
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd HH:mm",
            "yyyy/MM/dd HH:mm:ss",
            "yyyy/MM/dd HH:mm"
        )
        for (pattern in patterns) {
            try {
                return LocalDateTime.parse(value, DateTimeFormatter.ofPattern(pattern))
                    .toInstant(ZoneOffset.UTC).toEpochMilli()
            } catch (_: DateTimeParseException) { }
        }
        return null
    }
}

/** App-private copy of the user's imported OHLC file; no network/API dependency. */
data class PairWalkForwardSummary(
    val asset: String,
    val timeframe: String = "M1",
    val historyCandles: Int,
    val holdoutSamples: Int,
    val predictions: Int,
    val wins: Int,
    val losses: Int,
    val draws: Int,
    val missed: Int,
    val excludedDataGaps: Int,
    val folds: Int,
    val testedAtMillis: Long
) {
    val accuracyPercent: Double? get() =
        if (wins + losses > 0) wins * 100.0 / (wins + losses) else null
    val coveragePercent: Double? get() =
        if (holdoutSamples > 0) predictions * 100.0 / holdoutSamples else null
}

/**
 * Stable collision-resistant keys for per-asset files and preferences.
 * The readable part is diagnostic only; the SHA-256 suffix preserves the
 * exact canonical asset identity after punctuation is normalized.
 */
internal object AssetDataKey {
    private fun canonical(value: String): String =
        value.trim().uppercase(Locale.ROOT).replace(Regex("\\s+"), " ")

    fun legacyReadable(value: String): String =
        canonical(value).replace(Regex("[^A-Z0-9]+"), "_").trim('_')

    fun of(value: String): String {
        val normalized = canonical(value)
        val readable = legacyReadable(normalized).take(32).ifBlank { "ASSET" }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(normalized.toByteArray(Charsets.UTF_8))
        val suffix = digest.take(8).joinToString("") { byte ->
            "%02x".format(Locale.ROOT, byte.toInt() and 0xFF)
        }
        return readable + "_" + suffix
    }
}

/** App-private OHLC copies are kept independently for each asset AND timeframe. */
object OhlcHistoryStore {
    private const val PREFS = "q_lens_imported_history"
    private const val ASSETS = "asset_names"
    private const val LATEST = "latest_asset"
    private const val LATEST_TIMEFRAME = "latest_timeframe"

    private fun safeKey(asset: String): String = AssetDataKey.of(asset)

    private fun canonicalTimeframe(timeframe: String): String {
        val clean = timeframe.trim().uppercase(Locale.ROOT)
        require(OhlcCsvImporter.expectedIntervalMillis(clean) != null) {
            "الإطار الزمني غير مدعوم: " + timeframe
        }
        return clean
    }

    private fun assetTimeframesKey(asset: String): String = "timeframes_" + safeKey(asset)
    private fun latestTimeframeKey(asset: String): String = "latest_timeframe_" + safeKey(asset)

    private fun fileName(asset: String, timeframe: String): String =
        "q_lens_ohlc_" + safeKey(asset) + "_" + canonicalTimeframe(timeframe) + ".csv"

    private fun legacyFileName(asset: String): String =
        "q_lens_ohlc_" + AssetDataKey.legacyReadable(asset) + ".csv"

    fun save(context: Context, rawCsv: String, history: OhlcHistory) {
        val timeframe = canonicalTimeframe(history.timeframe)
        val verified = OhlcCsvImporter.parse(rawCsv, history.asset, timeframe)
        require(verified.asset == history.asset.trim().uppercase(Locale.ROOT) &&
            verified.timeframe == timeframe && verified.bars == history.bars
        ) { "الملف الخام لا يطابق بيانات OHLC التي جرى التحقق منها بالكامل." }

        context.openFileOutput(fileName(history.asset, timeframe), Context.MODE_PRIVATE)
            .bufferedWriter(Charsets.UTF_8).use { it.write(rawCsv) }

        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val assets = prefs.getStringSet(ASSETS, emptySet())?.toMutableSet() ?: mutableSetOf()
        val timeframes = prefs.getStringSet(assetTimeframesKey(history.asset), emptySet())
            ?.toMutableSet() ?: mutableSetOf()
        assets.add(history.asset)
        timeframes.add(timeframe)
        prefs.edit()
            .putStringSet(ASSETS, assets)
            .putStringSet(assetTimeframesKey(history.asset), timeframes)
            .putString(LATEST, history.asset)
            .putString(LATEST_TIMEFRAME, timeframe)
            .putString(latestTimeframeKey(history.asset), timeframe)
            .putInt("count_" + safeKey(history.asset) + "_" + timeframe, history.bars.size)
            .putLong("imported_at_" + safeKey(history.asset) + "_" + timeframe, System.currentTimeMillis())
            .apply()
    }

    fun load(context: Context): OhlcHistory? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val latest = prefs.getString(LATEST, null) ?: return null
        val timeframe = prefs.getString(LATEST_TIMEFRAME, null)
            ?: prefs.getString(latestTimeframeKey(latest), "M1") ?: "M1"
        return load(context, latest, timeframe)
    }

    fun load(context: Context, asset: String): OhlcHistory? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val timeframe = prefs.getString(latestTimeframeKey(asset), "M1") ?: "M1"
        return load(context, asset, timeframe)
    }

    fun load(context: Context, asset: String, timeframe: String): OhlcHistory? {
        val cleanTimeframe = try {
            canonicalTimeframe(timeframe)
        } catch (_: IllegalArgumentException) {
            return null
        }
        val raw = try {
            context.openFileInput(fileName(asset, cleanTimeframe)).bufferedReader(Charsets.UTF_8).use {
                it.readText()
            }
        } catch (_: Exception) {
            // Old per-asset files did not store timeframe metadata. Their interval
            // cannot be proven from the stored record, so require a fresh import.
            return null
        }
        return try {
            OhlcCsvImporter.parse(raw, asset, cleanTimeframe)
        } catch (_: Exception) {
            null
        }
    }

    fun timeframes(context: Context, asset: String): List<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(assetTimeframesKey(asset), emptySet())
            ?.mapNotNull { runCatching { canonicalTimeframe(it) }.getOrNull() }
            ?.sortedBy { OhlcCsvImporter.expectedIntervalMillis(it) }
            ?: emptyList()

    fun assets(context: Context): List<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(ASSETS, emptySet())?.toList()?.sorted() ?: emptyList()

    fun clear(context: Context) {
        assets(context).forEach { asset ->
            (timeframes(context, asset) + "M1").distinct().forEach { timeframe ->
                context.deleteFile(fileName(asset, timeframe))
            }
            context.deleteFile(legacyFileName(asset))
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }
}

/** Persists out-of-sample statistics separately for every asset AND timeframe. */
object PairBacktestStore {
    private const val PREFS = "q_lens_pair_walkforward"
    private const val PREFIX = "result_"

    private fun key(asset: String, timeframe: String): String =
        PREFIX + AssetDataKey.of(asset) + "_" + timeframe.uppercase(Locale.ROOT)

    fun save(context: Context, result: HistoricalBacktestResult) {
        if (result.asset == "غير محدد") return
        val timeframe = result.timeframe.uppercase(Locale.ROOT)
        val encoded = listOf(
            result.asset.replace("|", ""),
            timeframe,
            result.historyCandles.toString(),
            result.holdoutSamples.toString(),
            result.predictions.toString(),
            result.wins.toString(),
            result.losses.toString(),
            result.draws.toString(),
            result.missed.toString(),
            result.excludedDataGaps.toString(),
            result.folds.toString(),
            System.currentTimeMillis().toString()
        ).joinToString("|")
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(key(result.asset, timeframe), encoded)
            .apply()
    }

    fun readAll(context: Context): List<PairWalkForwardSummary> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.all.mapNotNull { (storedKey, raw) ->
            if (!storedKey.startsWith(PREFIX) || raw !is String) return@mapNotNull null
            val values = raw.split("|")
            val isCurrentFormat = values.size == 12
            val isLegacyFormat = values.size == 11
            if (!isCurrentFormat && !isLegacyFormat) return@mapNotNull null
            val timeframe = if (isCurrentFormat) values[1] else "غير محدد"
            val numericValues = if (isCurrentFormat) values.drop(2) else values.drop(1)
            val numbers = numericValues.mapNotNull { it.toLongOrNull() }
            if (numbers.size != 10) return@mapNotNull null
            PairWalkForwardSummary(
                asset = values[0],
                timeframe = timeframe,
                historyCandles = numbers[0].toInt(),
                holdoutSamples = numbers[1].toInt(),
                predictions = numbers[2].toInt(),
                wins = numbers[3].toInt(),
                losses = numbers[4].toInt(),
                draws = numbers[5].toInt(),
                missed = numbers[6].toInt(),
                excludedDataGaps = numbers[7].toInt(),
                folds = numbers[8].toInt(),
                testedAtMillis = numbers[9]
            )
        }.sortedWith(compareBy<PairWalkForwardSummary> { it.asset }.thenBy { it.timeframe })
    }
}

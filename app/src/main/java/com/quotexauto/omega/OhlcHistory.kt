package com.quotexauto.omega

import android.content.Context
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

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
)

object OhlcCsvImporter {
    const val MAX_BARS = 10_000
    const val MIN_BARS = 50

    fun parse(
        rawCsv: String,
        asset: String,
        timeframe: String = "M1"
    ): OhlcHistory {
        require(rawCsv.isNotBlank()) { "ملف CSV فارغ." }
        val cleanAsset = asset.trim().uppercase(Locale.ROOT)
            .replace(Regex("\\s+"), " ")
        require(cleanAsset.length in 3..24) { "اسم الزوج غير صالح." }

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
        value.toLongOrNull()?.let { numeric ->
            return when {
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
object OhlcHistoryStore {
    private const val FILE_NAME = "q_lens_imported_ohlc.csv"
    private const val PREFS = "q_lens_imported_history"

    fun save(context: Context, rawCsv: String, history: OhlcHistory) {
        context.openFileOutput(FILE_NAME, Context.MODE_PRIVATE).bufferedWriter(Charsets.UTF_8).use {
            it.write(rawCsv)
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("asset", history.asset)
            .putString("timeframe", history.timeframe)
            .putInt("count", history.bars.size)
            .putLong("imported_at", System.currentTimeMillis())
            .apply()
    }

    fun load(context: Context): OhlcHistory? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val asset = prefs.getString("asset", null) ?: return null
        val raw = try {
            context.openFileInput(FILE_NAME).bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Exception) {
            return null
        }
        return try {
            OhlcCsvImporter.parse(raw, asset, prefs.getString("timeframe", "M1") ?: "M1")
        } catch (_: Exception) {
            null
        }
    }

    fun importedCount(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("count", 0)

    fun importedAsset(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("asset", "—") ?: "—"

    fun clear(context: Context) {
        context.deleteFile(FILE_NAME)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }
}

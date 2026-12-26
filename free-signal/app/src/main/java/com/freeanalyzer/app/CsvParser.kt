package com.freeanalyzer.app

import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

object CsvParser {
    fun parse(csv: String): List<Candle> {
        val lines = csv.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.toList()
        require(lines.size >= 2) { "ملف CSV فارغ أو لا يحتوي صفوف بيانات." }
        val delimiter = if (lines.first().count { it == ';' } > lines.first().count { it == ',' }) ';' else ','
        val header = splitLine(lines.first(), delimiter).map { normalize(it) }
        val hasHeader = header.any { it in setOf("open", "o") } &&
            header.any { it in setOf("high", "h") } &&
            header.any { it in setOf("low", "l") } &&
            header.any { it in setOf("close", "c") }

        val timeIndex: Int
        val openIndex: Int
        val highIndex: Int
        val lowIndex: Int
        val closeIndex: Int
        val startAt: Int
        if (hasHeader) {
            fun index(names: Set<String>) = header.indexOfFirst { it in names }
            timeIndex = index(setOf("time", "timestamp", "date", "datetime", "date time"))
            openIndex = index(setOf("open", "o"))
            highIndex = index(setOf("high", "h"))
            lowIndex = index(setOf("low", "l"))
            closeIndex = index(setOf("close", "c"))
            require(timeIndex >= 0 && openIndex >= 0 && highIndex >= 0 && lowIndex >= 0 && closeIndex >= 0) {
                "يجب أن يحتوي رأس CSV على time, open, high, low, close."
            }
            startAt = 1
        } else {
            timeIndex = 0
            openIndex = 1
            highIndex = 2
            lowIndex = 3
            closeIndex = 4
            startAt = 0
        }

        val result = ArrayList<Candle>()
        for (lineNo in startAt until lines.size) {
            val fields = splitLine(lines[lineNo], delimiter)
            val requiredIndex = maxOf(timeIndex, openIndex, highIndex, lowIndex, closeIndex)
            if (fields.size <= requiredIndex) continue
            try {
                result.add(
                    Candle(
                        parseTime(fields[timeIndex]),
                        parseNumber(fields[openIndex]),
                        parseNumber(fields[highIndex]),
                        parseNumber(fields[lowIndex]),
                        parseNumber(fields[closeIndex])
                    )
                )
            } catch (e: Exception) {
                throw IllegalArgumentException("تعذر قراءة الصف " + (lineNo + 1) + ": " + (e.message ?: "تنسيق غير صالح"))
            }
        }
        require(result.size >= 60) { "تم العثور على " + result.size + " شمعة فقط؛ يلزم 60 شمعة على الأقل." }
        return result.sortedBy { it.time }
    }

    private fun normalize(value: String): String =
        value.trim().trim('"').lowercase(Locale.US).replace("_", " ").replace(Regex("\\s+"), " ")

    private fun parseNumber(value: String): Double {
        val cleaned = value.trim().replace("\"", "").replace(" ", "")
        val normalized = if (cleaned.count { it == ',' } == 1 && !cleaned.contains('.')) {
            cleaned.replace(',', '.')
        } else cleaned.replace(",", "")
        return normalized.toDouble().also { require(it.isFinite()) { "قيمة رقمية غير صالحة." } }
    }

    private fun parseTime(value: String): Long {
        val raw = value.trim().trim('"')
        val numeric = raw.toDoubleOrNull()
        if (numeric != null) {
            val valueLong = numeric.toLong()
            return if (valueLong >= 100_000_000_000L) valueLong / 1000L else valueLong
        }
        runCatching { return Instant.parse(raw).epochSecond }
        runCatching { return OffsetDateTime.parse(raw).toEpochSecond() }
        val patterns = listOf(
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
            DateTimeFormatter.ofPattern("yyyy.MM.dd HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy.MM.dd HH:mm")
        )
        for (pattern in patterns) {
            runCatching { return LocalDateTime.parse(raw, pattern).toEpochSecond(ZoneOffset.UTC) }
        }
        throw IllegalArgumentException("صيغة الوقت غير مدعومة: " + raw)
    }

    private fun splitLine(line: String, delimiter: Char): List<String> {
        val fields = ArrayList<String>()
        val current = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' && quoted && i + 1 < line.length && line[i + 1] == '"' -> {
                    current.append('"')
                    i++
                }
                ch == '"' -> quoted = !quoted
                ch == delimiter && !quoted -> {
                    fields.add(current.toString())
                    current.setLength(0)
                }
                else -> current.append(ch)
            }
            i++
        }
        fields.add(current.toString())
        return fields
    }
}

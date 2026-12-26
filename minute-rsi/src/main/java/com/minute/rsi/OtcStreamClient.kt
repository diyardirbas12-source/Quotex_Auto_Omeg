package com.minute.rsi

import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder

data class LiveTick(val symbol: String, val time: Long, val price: Double)

/** OTCharts live feed uses HTTPS Server-Sent Events (SSE), not WebSocket. */
class OtcStreamClient(
    private val apiKey: String,
    private val symbol: String,
    private val onEvent: (String, JSONObject?) -> Unit,
    private val onTick: (LiveTick) -> Unit,
    private val onFailure: (String) -> Unit
) {
    @Volatile private var active = true
    @Volatile private var connection: HttpURLConnection? = null

    fun listen() {
        var reader: BufferedReader? = null
        try {
            val encoded = URLEncoder.encode(symbol, "UTF-8")
            val url = URL("https://otcharts.com/v1/stream?venue=quotex&symbol=" + encoded)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12000
                readTimeout = 45000
                setRequestProperty("Authorization", "Bearer " + apiKey)
                setRequestProperty("Accept", "text/event-stream")
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("User-Agent", "MinuteRSI-Android/1.2")
            }
            connection = conn
            val code = conn.responseCode
            if (code != 200) {
                val stream = conn.errorStream ?: conn.inputStream
                val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
                val detail = try { JSONObject(body).optString("error", body) } catch (_: Exception) { body }
                val message = when (code) {
                    401 -> "مفتاح OTCharts غير صالح."
                    403 -> "خطتك لا تسمح بالبث الحي. المفتاح المجاني لا يتضمن Streaming؛ يلزم اشتراك يدعم البث."
                    429 -> "تم رفض فتح البث بسبب حد الطلبات أو عدد الاتصالات. راجع الحصة وحالة الاتصال."
                    else -> "تعذر فتح البث (HTTP " + code + "): " + detail
                }
                throw IOException(message)
            }

            reader = conn.inputStream.bufferedReader()
            var eventName = "message"
            val data = StringBuilder()
            while (active) {
                val line = try {
                    reader.readLine()
                } catch (e: SocketTimeoutException) {
                    throw IOException("انقطع تدفق البيانات بسبب انتهاء مهلة الاتصال.", e)
                } ?: break

                when {
                    line.isEmpty() -> {
                        if (data.isNotEmpty()) {
                            val raw = data.toString().trim()
                            val json = try { JSONObject(raw) } catch (_: Exception) { null }
                            if (eventName == "tick" && json != null) {
                                val tick = LiveTick(
                                    json.optString("symbol", symbol),
                                    json.optLong("time", 0L),
                                    json.optDouble("price", Double.NaN)
                                )
                                if (tick.time > 0L && tick.price.isFinite() && tick.price > 0.0) onTick(tick)
                                else onEvent("invalid_tick", json)
                            } else onEvent(eventName, json)
                        }
                        eventName = "message"
                        data.setLength(0)
                    }
                    line.startsWith(":") -> Unit
                    line.startsWith("event:") -> eventName = line.substringAfter("event:").trim()
                    line.startsWith("data:") -> {
                        if (data.isNotEmpty()) data.append('\n')
                        data.append(line.substringAfter("data:").trimStart())
                    }
                }
            }
            if (active) onFailure("أغلق مزود البيانات اتصال البث.")
        } catch (e: Exception) {
            if (active) onFailure(e.message ?: "فشل اتصال البث.")
        } finally {
            try { reader?.close() } catch (_: Exception) { }
            connection?.disconnect()
            connection = null
        }
    }

    fun stop() {
        active = false
        connection?.disconnect()
    }
}

package com.quotexauto.omega

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URLEncoder
import java.net.URL
import java.security.KeyStore
import javax.crypto.KeyGenerator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.math.abs
import kotlin.math.max

data class MarketFeedResult(
    val history: OhlcHistory,
    val freshness: String,
    val ageSeconds: Long,
    val requestLatencyMillis: Long,
    val serverClockOffsetMillis: Long?,
    val dailyRequestsRemaining: Int?,
    val missingIntervals: Int,
    val source: String = "OTCFeed • broker=quotex"
)

data class MarketFeedComparison(
    val matchedCandles: Int,
    val meanDifferencePercent: Double?,
    val maxDifferencePercent: Double?,
    val assessment: String
)

object FeedApiKeyVault {
    private const val PREFS = "q_lens_feed_credentials"
    private const val VALUE = "otcfeed_api_key"
    private const val KEY_ALIAS = "q_lens_otcfeed_aes_gcm"

    @Synchronized
    fun save(context: Context, apiKey: String) {
        val clean = apiKey.trim()
        require(clean.startsWith("otcf_") && clean.length >= 12) { "مفتاح OTCFeed غير صالح." }
        val secret = getOrCreateKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secret)
        val encrypted = cipher.doFinal(clean.toByteArray(Charsets.UTF_8))
        val encoded = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(encrypted, Base64.NO_WRAP)
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(VALUE, encoded).apply()
    }

    @Synchronized
    fun read(context: Context): String? {
        val encoded = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(VALUE, null) ?: return null
        return try {
            val parts = encoded.split(":")
            if (parts.size != 2) return null
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val payload = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            cipher.doFinal(payload).toString(Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    fun clear(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(VALUE).apply()
        try {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            store.deleteEntry(KEY_ALIAS)
        } catch (_: Exception) { }
    }

    private fun getOrCreateKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}

/**
 * Read-only independent OTC/Quotex candle feed. The free plan has request and
 * symbol quotas; this client is deliberately manual-triggered, never polled
 * every frame. It never uses Quotex login/session cookies or places orders.
 */
object OtcFeedClient {
    fun fetchCandles(
        context: Context,
        pair: String,
        timeframe: String = "M1",
        limit: Int = 5_000
    ): MarketFeedResult {
        val apiKey = FeedApiKeyVault.read(context) ?: error("احفظ مفتاح OTCFeed أولاً.")
        val symbol = toSymbol(pair)
        val tf = apiTimeframe(timeframe)
        val safeLimit = limit.coerceIn(60, 5_000)
        val query = "symbol=" + encode(symbol) + "&tf=" + encode(tf) +
            "&limit=" + safeLimit + "&broker=quotex
        val connection = (URL("https://otcfeed.com/v1/candles?$query").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "Q-LENS-Android/5.1")
        }
        val started = System.currentTimeMillis()
        try {
            val statusCode = connection.responseCode
            val bodyStream = if (statusCode in 200..299) connection.inputStream else connection.errorStream
            val body = bodyStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val receivedAt = System.currentTimeMillis()
            val latency = receivedAt - started
            val remaining = connection.getHeaderField("X-RateLimit-Remaining-Day")?.toIntOrNull()
            val serverOffset = parseHttpDate(connection.getHeaderField("Date"))?.minus(receivedAt)
            if (statusCode !in 200..299) {
                val errorCode = try { JSONObject(body).optString("code", "http_$statusCode") }
                    catch (_: Exception) { "http_$statusCode" }
                val detail = when (errorCode) {
                    "invalid_api_key", "authentication_required" -> "مفتاح API غير صحيح أو منتهي."
                    "plan_required", "history_not_in_plan" -> "هذه البيانات تتطلب خطة مدفوعة لدى مزود البيانات."
                    "daily_quota_exceeded" -> "انتهى حد الطلبات اليومي للخطة المجانية."
                    "rate_limited" -> "تم تجاوز حد الطلبات المؤقت؛ أعد المحاولة بعد انتهاء مهلة المزود."
                    "invalid_request", "invalid_parameter", "parameter_invalid" -> "رمز الزوج أو الإطار الزمني غير مدعوم."
                    else -> "رفض مزود البيانات الطلب (HTTP $statusCode / $errorCode)."
                }
                error(detail)
            }
            val root = JSONObject(body)
            require(root.optBoolean("ok", false)) { "أعاد مزود البيانات استجابة غير مؤكدة." }
            val candles = root.getJSONArray("candles")
            val bars = ArrayList<OhlcBar>(candles.length())
            for (i in 0 until candles.length()) {
                val candle = candles.getJSONObject(i)
                if (!candle.optBoolean("complete", true)) continue
                val time = candle.optLong("time", 0L)
                val open = candle.optDouble("open", Double.NaN)
                val high = candle.optDouble("high", Double.NaN)
                val low = candle.optDouble("low", Double.NaN)
                val close = candle.optDouble("close", Double.NaN)
                if (time <= 0L || !open.isFinite() || !high.isFinite() || !low.isFinite() ||
                    !close.isFinite() || high <= low || high < max(open, close) || low > min(open, close)) continue
                bars.add(OhlcBar(if (time >= 100_000_000_000L) time else time * 1_000L, open, high, low, close))
            }
            val sorted = bars.sortedBy { it.timestampMillis }
            require(sorted.size >= OhlcCsvImporter.MIN_BARS) {
                "وصلت " + sorted.size + " شمعة مغلقة فقط؛ يلزم 60 على الأقل."
            }
            require(sorted.map { it.timestampMillis }.distinct().size == sorted.size) {
                "توجد طوابع زمنية مكررة من المصدر؛ لم تُقبل البيانات."
            }
            val history = OhlcHistory(pair.trim().uppercase(Locale.ROOT), timeframe.uppercase(Locale.ROOT), sorted)
            val interval = history.expectedIntervalMillis ?: 60_000L
            val effectiveNow = receivedAt + (serverOffset ?: 0L)
            val age = max(0L, (effectiveNow - (sorted.last().timestampMillis + interval)) / 1_000L)
            val freshness = when {
                age <= 90L -> "LIVE"
                age <= 600L -> "DELAYED"
                else -> "STALE"
            }
            return MarketFeedResult(
                history = history,
                freshness = freshness,
                ageSeconds = age,
                requestLatencyMillis = latency,
                serverClockOffsetMillis = serverOffset,
                dailyRequestsRemaining = remaining,
                missingIntervals = history.missingIntervalCount
            )
        } finally {
            connection.disconnect()
        }
    }

    fun toSymbol(pair: String): String {
        val normalized = pair.trim().uppercase(Locale.ROOT)
        val otc = normalized.contains("OTC")
        val letters = normalized.replace(Regex("[^A-Z]"), "").removeSuffix("OTC")
        require(letters.length == 6) { "اكتب الزوج مثل EUR/USD أو EUR/USD OTC." }
        return letters + if (otc) "_otc" else ""
    }

    private fun apiTimeframe(timeframe: String): String = when (timeframe.trim().uppercase(Locale.ROOT)) {
        "M1" -> "1m"
        "M2" -> "2m"
        "M3" -> "3m"
        "M5" -> "5m"
        "M10" -> "10m"
        "M15" -> "15m"
        "M30" -> "30m"
        "H1" -> "1h"
        "H4" -> "4h"
        "D1" -> "1d"
        else -> error("الإطار الزمني غير مدعوم لدى هذا المصدر.")
    }

    private fun encode(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8")

    private fun parseHttpDate(value: String?): Long? {
        if (value.isNullOrBlank()) return null
        return try {
            SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US)
                .apply { timeZone = TimeZone.getTimeZone("GMT") }.parse(value)?.time
        } catch (_: Exception) { null }
    }

    private fun min(a: Double, b: Double): Double = kotlin.math.min(a, b)
}

/** Compares two independent OHLC histories only where timestamps really overlap. */
object MarketFeedQuality {
    fun compare(left: OhlcHistory?, right: OhlcHistory): MarketFeedComparison {
        if (left == null) return MarketFeedComparison(0, null, null, "لا توجد مجموعة بيانات ثانية للمقارنة.")
        if (!left.asset.equals(right.asset, ignoreCase = true) ||
            !left.timeframe.equals(right.timeframe, ignoreCase = true)) {
            return MarketFeedComparison(0, null, null, "الزوج أو الإطار الزمني مختلف؛ المقارنة غير صالحة.")
        }
        val leftByTime = left.bars.associateBy { it.timestampMillis }
        val differences = right.bars.mapNotNull { other ->
            val sameTime = leftByTime[other.timestampMillis] ?: return@mapNotNull null
            val scale = kotlin.math.abs(sameTime.close).coerceAtLeast(1e-10)
            kotlin.math.abs(sameTime.close - other.close) / scale * 100.0
        }
        if (differences.size < 10) {
            return MarketFeedComparison(differences.size, null, null,
                "لا يوجد تداخل زمني كافٍ بين المصدرين؛ لا تُستنتج مطابقة الأسعار.")
        }
        val mean = differences.average()
        val maximum = differences.maxOrNull() ?: 0.0
        val assessment = when {
            mean <= 0.01 && maximum <= 0.05 -> "تقارب مرتفع في الإغلاقات المتطابقة زمنياً."
            mean <= 0.05 && maximum <= 0.20 -> "اختلاف محدود؛ راجع دقة المصدر وتوقيت الشموع."
            else -> "اختلاف ملحوظ بين المصدرين؛ أوقف دمج البيانات ولا تدرب عليهما كأنهما سلسلة واحدة."
        }
        return MarketFeedComparison(differences.size, mean, maximum, assessment)
    }

    fun toCsv(history: OhlcHistory): String = buildString {
        append("timestamp,open,high,low,close\n")
        history.bars.forEach { bar ->
            append(bar.timestampMillis).append(',')
                .append(bar.open).append(',')
                .append(bar.high).append(',')
                .append(bar.low).append(',')
                .append(bar.close).append('\n')
        }
    }
}

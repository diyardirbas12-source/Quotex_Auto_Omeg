package com.quotexauto.omega

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.input.PasswordVisualTransformation
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.lifecycle.lifecycleScope
import java.util.Locale

class AdvancedStatsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var journal by remember { mutableStateOf(PaperSignalJournal.readSummary(this@AdvancedStatsActivity)) }
            var vision by remember { mutableStateOf(VisionStateStore.read(this@AdvancedStatsActivity)) }
            var pairInput by remember { mutableStateOf(PaperSignalJournal.activePair(this@AdvancedStatsActivity).takeUnless { it == "غير محدد" } ?: "") }
            var message by remember { mutableStateOf("كل إشارة جديدة ستُسجل تحت الزوج المختار هنا.") }
            var importedHistory by remember { mutableStateOf<OhlcHistory?>(null) }
            var importedBacktest by remember { mutableStateOf<HistoricalBacktestResult?>(null) }
            var pairWalkForward by remember { mutableStateOf(PairBacktestStore.readAll(this@AdvancedStatsActivity)) }
            var historyMessage by remember { mutableStateOf("استورد CSV يحتوي على Time,Open,High,Low,Close؛ يلزم 60 شمعة على الأقل ويمكن اختبار حتى 5,000.") }
            var feedApiKey by remember { mutableStateOf("") }
            var feedKeySaved by remember { mutableStateOf(FeedApiKeyVault.read(this@AdvancedStatsActivity) != null) }
            var feedMessage by remember { mutableStateOf("مصدر اختياري مستقل لبيانات الشموع؛ لا يمثل واجهة Quotex الرسمية.") }
            var feedResult by remember { mutableStateOf<MarketFeedResult?>(null) }
            var feedComparison by remember { mutableStateOf<MarketFeedComparison?>(null) }
            var modelReport by remember { mutableStateOf<PairModelTrainingReport?>(null) }
            var feedLoading by remember { mutableStateOf(false) }
            var archivedBars by remember { mutableStateOf(0) }
            var metadataStatus by remember { mutableStateOf(MarketScreenMetadataStore.status(this@AdvancedStatsActivity)) }
            var detectedTimeframe by remember { mutableStateOf(MarketScreenMetadataStore.timeframe(this@AdvancedStatsActivity)) }

            val csvPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) {
                    lifecycleScope.launch {
                        historyMessage = "جارٍ قراءة ملف OHLC والتحقق من الطوابع الزمنية..." 
                        try {
                            val rawCsv = withContext(Dispatchers.IO) {
                                contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                                    ?: throw IllegalArgumentException("تعذّر فتح ملف CSV.")
                            }
                            val selectedAsset = PaperSignalJournal.setActivePair(
                                this@AdvancedStatsActivity,
                                pairInput.ifBlank { PaperSignalJournal.activePair(this@AdvancedStatsActivity) }
                            )
                            pairInput = selectedAsset
                            journal = PaperSignalJournal.readSummary(this@AdvancedStatsActivity)
                            val parsed = withContext(Dispatchers.Default) {
                                OhlcCsvImporter.parse(rawCsv, selectedAsset, "M1")
                            }
                            withContext(Dispatchers.IO) { OhlcHistoryStore.save(this@AdvancedStatsActivity, rawCsv, parsed) }
                            val tested = withContext(Dispatchers.Default) {
                                HistoricalBacktester.evaluateImported(parsed)
                            }
                            val fitted = withContext(Dispatchers.Default) {
                                PairLearningRepository.importHistory(this@AdvancedStatsActivity, parsed)
                            }
                            PairBacktestStore.save(this@AdvancedStatsActivity, tested)
                            importedHistory = parsed
                            importedBacktest = tested
                            modelReport = fitted
                            archivedBars = PairLearningRepository.archiveCount(this@AdvancedStatsActivity, parsed.asset, parsed.timeframe)
                            pairWalkForward = PairBacktestStore.readAll(this@AdvancedStatsActivity)
                            historyMessage = "تم استيراد " + parsed.bars.size + " شمعة للزوج " + parsed.asset +
                                "؛ Walk-Forward: " + (tested.accuracyPercent?.let { String.format(Locale.US, "%.1f%%", it) } ?: "غير كافٍ") +
                                "؛ اعتماد نموذج ML: " + if (fitted.approved) "اجتاز" else "لم يجتز"
                        } catch (error: Exception) {
                            historyMessage = error.message ?: "فشل استيراد ملف OHLC."
                        }
                    }
                }
            }

            LaunchedEffect(Unit) {
                val savedHistory = withContext(Dispatchers.IO) { OhlcHistoryStore.load(this@AdvancedStatsActivity) }
                if (savedHistory != null) {
                    importedHistory = savedHistory
                    importedBacktest = withContext(Dispatchers.Default) {
                        HistoricalBacktester.evaluateImported(savedHistory)
                    }
                    importedBacktest?.let { PairBacktestStore.save(this@AdvancedStatsActivity, it) }
                    pairWalkForward = PairBacktestStore.readAll(this@AdvancedStatsActivity)
                    historyMessage = "تم تحميل مجموعة OHLC المحلية المحفوظة للزوج " + savedHistory.asset + "."
                }
                while (true) {
                    journal = PaperSignalJournal.readSummary(this@AdvancedStatsActivity)
                    vision = VisionStateStore.read(this@AdvancedStatsActivity)
                    metadataStatus = MarketScreenMetadataStore.status(this@AdvancedStatsActivity)
                    detectedTimeframe = MarketScreenMetadataStore.timeframe(this@AdvancedStatsActivity)
                    delay(1_000L)
                }
            }

            val bg = Color(0xFF080D14)
            val panel = Color(0xFF151E2B)
            val accent = Color(0xFF39D5BD)
            val decisive = journal.wins + journal.losses
            val winRate = if (decisive > 0) String.format(Locale.US, "%.1f%%", journal.wins * 100.0 / decisive) else "—"
            val errorRate = if (decisive > 0) String.format(Locale.US, "%.1f%%", journal.losses * 100.0 / decisive) else "—"
            val clockOffset = String.format(Locale.US, "%+d ms", vision.clockOffsetMillis)

            MaterialTheme(colorScheme = darkColorScheme(primary = accent, background = bg, surface = panel)) {
                Surface(Modifier.fillMaxSize(), color = bg) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Q-LENS 5.1 • ML + MARKET ENGINE", color = accent, fontSize = 21.sp)
                        Text("إحصاءات محلية من سجل الإشارات الورقية المحسومة، وليست نتائج تنفيذ حقيقية لدى الوسيط.", color = Color.LightGray, fontSize = 11.sp)

                        StatsCard("TRUSTED OHLC IMPORT • اختبار آلاف الشموع") {
                            Button(
                                onClick = { csvPicker.launch(arrayOf("text/*", "text/csv", "application/vnd.ms-excel")) },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("IMPORT HISTORICAL OHLC CSV") }
                            Text(historyMessage, color = Color.White, fontSize = 12.sp)
                            importedHistory?.let { history ->
                                MetricRow("الأصل", history.asset)
                                MetricRow("الإطار", history.timeframe)
                                MetricRow("عدد الشموع الصالحة", history.bars.size.toString())
                                MetricRow("الشموع المؤرشفة لهذا الزوج/الإطار", archivedBars.toString())
                                MetricRow("فجوات زمنية في الملف", history.missingIntervalCount.toString())
                                importedBacktest?.let { result ->
                                    MetricRow("نمط التحقق", "Expanding Walk-Forward")
                                    MetricRow("عدد الطيات الزمنية", result.folds.toString())
                                    MetricRow("شموع الاختبار المتصلة زمنياً", result.holdoutSamples.toString())
                                    MetricRow("فجوات زمنية مستبعدة", result.excludedDataGaps.toString())
                                    MetricRow("التنبؤات الصادرة", result.predictions.toString())
                                    MetricRow("الدقة الاتجاهية", result.accuracyPercent?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—")
                                    MetricRow("التغطية", result.coveragePercent?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—")
                                    MetricRow("صحيحة / خاطئة / متعادلة / فائتة", result.wins.toString() + " / " + result.losses + " / " + result.draws + " / " + result.missed)
                                }
                            }
                            modelReport?.let { report ->
                                MetricRow("عينات تدريب النموذج", report.trainingSamples.toString())
                                MetricRow("عينات التحقق/الاختبار", report.holdoutSamples.toString())
                                MetricRow("دقة النموذج الاتجاهية", report.accuracyPercent?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—")
                                MetricRow("خطأ LogLoss", report.logLoss?.let { String.format(Locale.US, "%.4f", it) } ?: "—")
                                MetricRow("حالة الاعتماد المستقل", if (report.approved) "APPROVED" else "NOT APPROVED")
                                Text(report.message, color = if (report.approved) accent else Color(0xFFFFC56B), fontSize = 11.sp)
                            }
                            Text("الملف يُقرأ محلياً فقط. تحقق من مصدره، والزوج، والإطار الزمني، والمنطقة الزمنية قبل الاعتماد على نتائجه.", color = Color(0xFFFFC56B), fontSize = 10.sp)
                        }

                        StatsCard("OTCFEED • OPTIONAL QUOTEX CANDLE DATA") {
                            Text(
                                "يحفظ مفتاح API مشفراً باستخدام Android Keystore. لا تشارك المفتاح أو ملف التطبيق على جهاز غير موثوق.",
                                color = Color.LightGray, fontSize = 10.sp
                            )
                            OutlinedTextField(
                                value = feedApiKey,
                                onValueChange = { feedApiKey = it },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("OTCFeed API key") },
                                placeholder = { Text("otcf_...") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = {
                                    try {
                                        FeedApiKeyVault.save(this@AdvancedStatsActivity, feedApiKey)
                                        feedApiKey = ""
                                        feedKeySaved = true
                                        feedMessage = "تم حفظ المفتاح محلياً مشفراً."
                                    } catch (error: Exception) {
                                        feedMessage = error.message ?: "تعذر حفظ المفتاح."
                                    }
                                }, enabled = feedApiKey.isNotBlank()) { Text("حفظ المفتاح") }
                                Button(onClick = {
                                    FeedApiKeyVault.clear(this@AdvancedStatsActivity)
                                    feedApiKey = ""
                                    feedKeySaved = false
                                    feedMessage = "تم حذف المفتاح المحفوظ من هذا الجهاز."
                                }) { Text("حذف المفتاح") }
                            }
                            MetricRow("حالة المفتاح", if (feedKeySaved) "محفوظ" else "غير محفوظ")
                            Button(
                                onClick = {
                                    lifecycleScope.launch {
                                        feedLoading = true
                                        feedMessage = "جارٍ طلب الشموع من المزود الخارجي..."
                                        try {
                                            val selectedPair = PaperSignalJournal.setActivePair(
                                                this@AdvancedStatsActivity,
                                                pairInput.ifBlank { PaperSignalJournal.activePair(this@AdvancedStatsActivity) }
                                            )
                                            pairInput = selectedPair
                                            val result = withContext(Dispatchers.IO) {
                                                OtcFeedClient.fetchCandles(this@AdvancedStatsActivity, selectedPair, "M1", 5_000)
                                            }
                                            val previous = withContext(Dispatchers.IO) {
                                                OhlcHistoryStore.load(this@AdvancedStatsActivity, selectedPair)
                                            }
                                            val comparison = MarketFeedQuality.compare(previous, result.history)
                                            val csv = MarketFeedQuality.toCsv(result.history)
                                            withContext(Dispatchers.IO) {
                                                OhlcHistoryStore.save(this@AdvancedStatsActivity, csv, result.history)
                                            }
                                            val tested = withContext(Dispatchers.Default) {
                                                HistoricalBacktester.evaluateImported(result.history)
                                            }
                                            val fitted = withContext(Dispatchers.Default) {
                                                PairLearningRepository.importHistory(this@AdvancedStatsActivity, result.history)
                                            }
                                            withContext(Dispatchers.IO) {
                                                PairBacktestStore.save(this@AdvancedStatsActivity, tested)
                                            }
                                            feedResult = result
                                            feedComparison = comparison
                                            importedHistory = result.history
                                            importedBacktest = tested
                                            modelReport = fitted
                                            archivedBars = PairLearningRepository.archiveCount(this@AdvancedStatsActivity, result.history.asset, result.history.timeframe)
                                            pairWalkForward = PairBacktestStore.readAll(this@AdvancedStatsActivity)
                                            feedMessage = "وصلت بيانات " + result.history.asset + "؛ حداثة " +
                                                result.freshness + "؛ عمر آخر شمعة " + result.ageSeconds + " ثانية."
                                        } catch (error: Exception) {
                                            feedMessage = error.message ?: "فشل جلب بيانات المصدر."
                                        } finally {
                                            feedLoading = false
                                        }
                                    }
                                },
                                enabled = feedKeySaved && !feedLoading && pairInput.isNotBlank(),
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(if (feedLoading) "FETCHING..." else "FETCH M1 HISTORY • 5000 MAX") }
                            Text(feedMessage, color = Color.White, fontSize = 11.sp)
                            feedResult?.let { result ->
                                MetricRow("مزود البيانات", result.source)
                                MetricRow("حالة آخر شمعة", result.freshness)
                                MetricRow("عمر آخر شمعة مغلقة", result.ageSeconds.toString() + " sec")
                                MetricRow("زمن الطلب", result.requestLatencyMillis.toString() + " ms")
                                MetricRow("انحراف وقت HTTP Date", result.serverClockOffsetMillis?.let { it.toString() + " ms" } ?: "غير متاح")
                                MetricRow("الطلبات اليومية المتبقية", result.dailyRequestsRemaining?.toString() ?: "غير معلن")
                                MetricRow("فجوات M1", result.missingIntervals.toString())
                                MetricRow("الشموع المستلمة", result.history.bars.size.toString())
                            }
                            feedComparison?.let { comparison ->
                                MetricRow("شموع متطابقة زمنياً للمقارنة", comparison.matchedCandles.toString())
                                MetricRow("متوسط اختلاف الإغلاق", comparison.meanDifferencePercent?.let { String.format(Locale.US, "%.4f%%", it) } ?: "—")
                                MetricRow("أقصى اختلاف للإغلاق", comparison.maxDifferencePercent?.let { String.format(Locale.US, "%.4f%%", it) } ?: "—")
                                Text(comparison.assessment, color = Color(0xFFFFC56B), fontSize = 10.sp)
                            }
                            Text(
                                "المصدر طرف ثالث وليس واجهة Quotex الرسمية. الخطة المجانية المعلنة محدودة بـ50 طلباً يومياً، و5 رموز OTC فريدة يومياً، وتاريخ حتى 3 أيام؛ البث المباشر يتطلب خطة مدفوعة. الجلب هنا يدوي، ولا تخلط أسعاره مع سعر المنصة.",
                                color = Color(0xFFFFC56B), fontSize = 10.sp
                            )
                        }

                        StatsCard("PAIR WALK-FORWARD HISTORY • نتائج كل زوج") {
                            if (pairWalkForward.isEmpty()) {
                                Text("لم تُسجل اختبارات OHLC مستقلة حسب الزوج بعد.", color = Color.LightGray, fontSize = 12.sp)
                            } else {
                                pairWalkForward.forEach { row ->
                                    val rate = row.accuracyPercent?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—"
                                    val cover = row.coveragePercent?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—"
                                    Text(
                                        row.asset + " · " + row.historyCandles + " شمعة · " +
                                            row.folds + " طيات · نجاح " + row.wins + " / خطأ " + row.losses +
                                            " · فجوات مستبعدة " + row.excludedDataGaps,
                                        color = Color.White,
                                        fontSize = 11.sp
                                    )
                                    MetricRow("دقة " + row.asset, rate)
                                    MetricRow("تغطية " + row.asset, cover)
                                }
                            }
                            Text("كل صف يمثل ملف OHLC مستورداً لزوج محدد. لا تُخلط نتائج زوج مع زوج آخر، ولا تُحسب النتائج غير المختبرة على أنها نجاح.", color = Color.LightGray, fontSize = 10.sp)
                        }

                        StatsCard("LIVE MARKET CONTEXT • حالة السوق الحالية") {
                            MetricRow("حالة السوق", vision.marketRegime)
                            MetricRow("نسبة التذبذب ATR", vision.volatilityRatio)
                            MetricRow("نطاق الدعم", vision.supportZone)
                            MetricRow("مركز الدعم", vision.supportLevel)
                            MetricRow("نطاق المقاومة", vision.resistanceZone)
                            MetricRow("مركز المقاومة", vision.resistanceLevel)
                            MetricRow("الاختراق الكاذب", vision.falseBreakout)
                            Text("الأصوات المستقلة: " + vision.strategyConsensus, color = Color.LightGray, fontSize = 10.sp)
                        }

                        StatsCard("PAIR LABEL • تسمية الزوج الحالي") {
                            Text("الزوج النشط الآن: " + journal.activePair, color = Color.White, fontSize = 15.sp)
                            OutlinedTextField(
                                value = pairInput,
                                onValueChange = { pairInput = it },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("اسم الزوج") },
                                placeholder = { Text("EUR/USD أو EUR/USD OTC") },
                                singleLine = true
                            )
                            Button(
                                onClick = {
                                    try {
                                        val saved = PaperSignalJournal.setActivePair(this@AdvancedStatsActivity, pairInput)
                                        pairInput = saved
                                        message = "تم حفظ الزوج: $saved. سيُستخدم مع الإشارات الجديدة فقط."
                                        journal = PaperSignalJournal.readSummary(this@AdvancedStatsActivity)
                                    } catch (e: IllegalArgumentException) {
                                        message = e.message ?: "اسم الزوج غير صالح."
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("حفظ الزوج النشط") }
                            Text(message, color = Color(0xFFFFC56B), fontSize = 11.sp)
                            MetricRow("إطار الرسم الذي تعرّف عليه OCR", detectedTimeframe)
                            Text(metadataStatus, color = Color.LightGray, fontSize = 10.sp)
                            Text("يستخدم OCR قراءة محلية كل عدة ثوانٍ، ويغير الزوج أو الإطار فقط بعد قراءتين متطابقتين ووجود اختيار وحيد. عند وجود عدة أزواج في قائمة جانبية لن يخمّن الزوج؛ راجع العنوان وحدد الزوج يدوياً.", color = Color.LightGray, fontSize = 10.sp)
                        }

                        StatsCard("LIVE CAPTURE • قياس وصول الإطار") {
                            MetricRow("آخر تأخر مقاس", if (vision.captureLatencySamples > 0) "${vision.captureLatencyLastMs} ms" else "—")
                            MetricRow("متوسط آخر 60 قراءة", if (vision.captureLatencySamples > 0) "${vision.captureLatencyAverageMs} ms" else "—")
                            MetricRow("أعلى تأخر في الجلسة", if (vision.captureLatencySamples > 0) "${vision.captureLatencyMaxMs} ms" else "—")
                            MetricRow("عينات التأخر", vision.captureLatencySamples.toString())
                            Text("القياس هو فرق توقيت Image.timestamp عن لحظة استلام الإطار؛ لا يساوي زمن استجابة Quotex ولا يثبت زمن التنفيذ.", color = Color.LightGray, fontSize = 10.sp)
                        }

                        StatsCard("CLOCK INTEGRITY • انحراف التوقيت") {
                            MetricRow("الانحراف عن مرجع بدء الجلسة", clockOffset)
                            Text(vision.clockStatus, color = Color.White, fontSize = 12.sp)
                            Text("هذه مقارنة بين ساعة Android والساعة الرتيبة منذ بدء الالتقاط. لا يوجد اتصال بساعة خادم Quotex، لذلك لا يمكن لهذا التطبيق إثبات فرق توقيت الوسيط.", color = Color(0xFFFFC56B), fontSize = 10.sp)
                        }

                        StatsCard("REAL PAPER JOURNAL • الأداء المحسوم") {
                            MetricRow("الإشارات المسجلة", journal.total.toString())
                            MetricRow("المعلّقة", journal.pending.toString())
                            MetricRow("المحسومة", journal.resolved.toString())
                            MetricRow("النتائج الصحيحة", journal.wins.toString())
                            MetricRow("الإشارات الخاطئة", journal.losses.toString())
                            MetricRow("التعادلات", journal.draws.toString())
                            MetricRow("نسبة النجاح الفعلية داخل السجل الورقي", winRate)
                            MetricRow("نسبة الخطأ داخل السجل الورقي", errorRate)
                            Text("النسب أعلاه محسوبة من WIN وLOSS المسجلتين فقط، وتستثني التعادل والمعلّق. لا تُعرض نسبة قبل وجود نتائج حاسمة.", color = Color.LightGray, fontSize = 10.sp)
                        }

                        StatsCard("PAIR PERFORMANCE • الأداء لكل زوج") {
                            if (journal.pairRows.isEmpty()) {
                                Text("لا توجد نتائج محسومة مرتبطة بزوج بعد. اختر الزوج أولاً ثم اترك الإشارات الجديدة تُحسم.", color = Color.LightGray, fontSize = 12.sp)
                            } else {
                                journal.pairRows.forEach { Text(it, color = Color.White, fontSize = 12.sp) }
                            }
                        }

                        StatsCard("STRATEGY COMPARISON • مقارنة الاستراتيجيات") {
                            if (journal.strategyRows.isEmpty()) {
                                Text("لم تُسجل نتائج كافية للمقارنة بعد.", color = Color.LightGray, fontSize = 12.sp)
                            } else {
                                journal.strategyRows.forEach { Text(it, color = Color.White, fontSize = 12.sp) }
                            }
                            Text("تُقارن الاستراتيجيات التي ظهرت فعلياً في السجل. إذا كان المحرك يصدر اسماً واحداً فقط، فلن يخترع التطبيق نتائج لاستراتيجيات غير منفذة.", color = Color.LightGray, fontSize = 10.sp)
                        }

                        StatsCard("CUMULATIVE PERFORMANCE • منحنى الأداء") {
                            Text("آخر ${journal.performancePoints.size} نتيجة حاسمة • تراكم WIN (+1) وLOSS (−1)", color = Color.LightGray, fontSize = 11.sp)
                            Canvas(Modifier.fillMaxWidth().height(150.dp)) {
                                val points = journal.performancePoints
                                val left = 10.dp.toPx()
                                val right = size.width - 10.dp.toPx()
                                val top = 12.dp.toPx()
                                val bottom = size.height - 12.dp.toPx()
                                if (points.isEmpty()) {
                                    drawLine(Color(0xFF35465A), Offset(left, (top + bottom) / 2f), Offset(right, (top + bottom) / 2f), strokeWidth = 1.dp.toPx())
                                } else {
                                    val minValue = minOf(0f, points.minOrNull() ?: 0f)
                                    val maxValue = maxOf(0f, points.maxOrNull() ?: 0f)
                                    val range = (maxValue - minValue).coerceAtLeast(1f)
                                    fun yFor(value: Float): Float = bottom - ((value - minValue) / range) * (bottom - top)
                                    val zeroY = yFor(0f)
                                    drawLine(Color(0xFF35465A), Offset(left, zeroY), Offset(right, zeroY), strokeWidth = 1.dp.toPx())
                                    if (points.size == 1) {
                                        drawCircle(accent, radius = 4.dp.toPx(), center = Offset((left + right) / 2f, yFor(points[0])))
                                    } else {
                                        val path = Path()
                                        points.forEachIndexed { index, value ->
                                            val x = left + (right - left) * index / (points.size - 1).toFloat()
                                            val y = yFor(value)
                                            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                                        }
                                        drawPath(path, accent, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
                                    }
                                }
                            }
                            MetricRow("صافي التراكم الحالي", journal.performancePoints.lastOrNull()?.let { String.format(Locale.US, "%+.0f", it) } ?: "—")
                            Text("هذا منحنى عدد النتائج الصحيحة مطروحاً منه الخاطئة. لا يمثل ربحاً مالياً أو عائداً بعد احتساب payout.", color = Color.LightGray, fontSize = 10.sp)
                        }

                        StatsCard("LATEST SIGNALS • آخر الإشارات") {
                            if (journal.recentRows.isEmpty()) {
                                Text("لا توجد إشارات محفوظة.", color = Color.LightGray, fontSize = 12.sp)
                            } else {
                                journal.recentRows.forEach { Text(it, color = Color.White, fontSize = 11.sp) }
                            }
                        }

                        Spacer(Modifier.height(4.dp))
                        Text("تُحسم النتائج من تغيرات الشموع المرئية على الشاشة وبقيم نسبية، وليست من بيانات OHLC أو تسوية رسمية من Quotex. اختبر على حساب تجريبي.", color = Color(0xFFFFC56B), fontSize = 10.sp)
                    }
                }
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun StatsCard(title: String, content: @androidx.compose.runtime.Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF151E2B))) {
        Column(
            Modifier.fillMaxWidth().padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = {
                Text(title, color = Color(0xFF39D5BD), fontSize = 11.sp)
                content()
            }
        )
    }
}

@androidx.compose.runtime.Composable
private fun MetricRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Color.LightGray, fontSize = 11.sp)
        Text(value, color = Color.White, fontSize = 12.sp)
    }
}

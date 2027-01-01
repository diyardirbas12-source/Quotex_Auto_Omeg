package com.quotexauto.omega

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val captureLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK && result.data != null) {
                val serviceIntent = Intent(this, ScreenAnalyzerService::class.java).apply {
                    action = ScreenAnalyzerService.ACTION_START
                    putExtra(ScreenAnalyzerService.EXTRA_RESULT_CODE, result.resultCode)
                    putExtra(ScreenAnalyzerService.EXTRA_DATA, result.data)
                }
                ContextCompat.startForegroundService(this, serviceIntent)
            } else {
                VisionStateStore.reset(this, "لم توافق على مشاركة الشاشة؛ لم يبدأ الالتقاط")
            }
        }

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            var snapshot by remember { mutableStateOf(VisionStateStore.read(this@MainActivity)) }
            var selectedEngine by remember {
                mutableStateOf(AtlasStrategySelectionStore.selectedId(this@MainActivity))
            }
            var paper by remember { mutableStateOf(PaperSignalJournal.readSummary(this@MainActivity)) }
            var strategyMetrics by remember { mutableStateOf(PaperStrategyOutcomeMetrics()) }
            var pairStrategyMatrix by remember { mutableStateOf(emptyList<PaperPairStrategyPerformance>()) }
            var matrixExpanded by remember { mutableStateOf(false) }
            var strategyQuery by remember { mutableStateOf("") }
            var historyAsset by remember { mutableStateOf("EURUSD") }
            var payoutInput by remember { mutableStateOf("0.80") }
            var labStatus by remember { mutableStateOf("استورد CSV يحتوي على time, open, high, low, close لبدء الاختبار.") }
            var backtestReport by remember { mutableStateOf<IndependentStrategyBacktestReport?>(null) }
            var overlayAllowed by remember { mutableStateOf(Settings.canDrawOverlays(this@MainActivity)) }
            val coroutineScope = rememberCoroutineScope()
            val historyPicker = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) {
                    labStatus = "جارٍ استيراد سجل OHLC واختبار الاستراتيجيات..."
                    coroutineScope.launch {
                        try {
                            val rawCsv = withContext(Dispatchers.IO) {
                                contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                                    it.readText()
                                } ?: error("تعذّر فتح ملف CSV.")
                            }
                            val history = OhlcCsvImporter.parse(
                                rawCsv, historyAsset.trim(), "M1"
                            )
                            withContext(Dispatchers.IO) {
                                OhlcHistoryStore.save(this@MainActivity, rawCsv, history)
                            }
                            val parsedPayout = payoutInput.trim().toDoubleOrNull()
                                ?: error("أدخل معامل عائد صحيحاً مثل 0.80.")
                            require(parsedPayout >= 0.0 && parsedPayout.isFinite()) {
                                "معامل العائد يجب أن يكون رقماً غير سالب."
                            }
                            val report = withContext(Dispatchers.Default) {
                                IndependentStrategyBacktestingEngine.evaluate(history, parsedPayout)
                            }
                            backtestReport = report
                            labStatus = "اكتمل الاختبار: ${report.enginesTested} محركاً، " +
                                "${report.testedTargetCandles} شمعة هدف، " +
                                "${report.excludedGapWindows} نافذة مستبعدة بسبب فجوات زمنية."
                        } catch (error: Exception) {
                            backtestReport = null
                            labStatus = "تعذّر تشغيل المختبر: " + (error.message ?: "بيانات CSV غير صالحة.")
                        }
                    }
                }
            }

            LaunchedEffect(Unit) {
                var lastMatrixRefreshAt = 0L
                while (true) {
                    snapshot = VisionStateStore.read(this@MainActivity)
                    selectedEngine = AtlasStrategySelectionStore.selectedId(this@MainActivity)
                    paper = PaperSignalJournal.readSummary(this@MainActivity)
                    strategyMetrics = PaperSignalJournal.readStrategyOutcomeMetrics(
                        this@MainActivity, paper.activePair, snapshot.strategyName
                    )
                    val elapsed = SystemClock.elapsedRealtime()
                    if (elapsed - lastMatrixRefreshAt >= 5_000L) {
                        pairStrategyMatrix = withContext(Dispatchers.IO) {
                            PaperSignalJournal.readPairStrategyMatrix(this@MainActivity, 100)
                        }
                        lastMatrixRefreshAt = elapsed
                    }
                    overlayAllowed = Settings.canDrawOverlays(this@MainActivity)
                    delay(800L)
                }
            }

            val background = Color(0xFF080D14)
            val panel = Color(0xFF151E2B)
            val accent = Color(0xFF39D5BD)
            val signal = when {
                !snapshot.active || snapshot.lastFrameAt <= 0L ||
                    System.currentTimeMillis() - snapshot.lastFrameAt > 3_000L ||
                    snapshot.closedCandles < AtlasStrategyRouter.REQUIRED_CANDLES -> "WAIT"
                snapshot.signal == "UP" -> "CALL"
                snapshot.signal == "DOWN" -> "PUT"
                else -> "WAIT"
            }
            val signalColor = when (signal) {
                "CALL" -> Color(0xFF42D69A)
                "PUT" -> Color(0xFFFF727A)
                else -> Color(0xFFFFC56B)
            }
            val frameTime = if (snapshot.lastFrameAt > 0L) {
                SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(snapshot.lastFrameAt))
            } else "لم يصل إطار بعد"
            val winRate = paper.winRatePercent?.let {
                String.format(Locale.getDefault(), "%.1f%%", it)
            } ?: "—"
            val expectedValueText = strategyMetrics.expectedValuePerStake?.let {
                String.format(Locale.US, "%+.3f وحدة/وحدة ( %+.1f%% )", it, it * 100.0)
            } ?: if (strategyMetrics.decisiveSamples == 0) {
                "— لا توجد نتائج محسومة"
            } else {
                "غير محسوب؛ احفظ معامل العائد الصافي الفعلي للزوج"
            }

            MaterialTheme(colorScheme = darkColorScheme(primary = accent, background = background, surface = panel)) {
                Surface(Modifier.fillMaxSize(), color = background) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Q-ENGINE PRO MAX 1.0.0", color = accent, fontSize = 23.sp)
                        Text("105 INDEPENDENT ENGINES · M1 · LOCAL VISION", color = Color.LightGray, fontSize = 11.sp)
                        Text(
                            "الوضع AUTO ADAPTIVE يختار محركاً واحداً فقط. يوسّع القبول بعد نتائج ورقية قوية، ويرفع العتبة عند ضعف الأداء أو تتابع الخسائر؛ ولا يدمج الاستراتيجيات.",
                            color = Color.White,
                            fontSize = 12.sp
                        )

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(
                                Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("STRATEGY LIBRARY · 105 ENGINES", color = accent, fontSize = 12.sp)
                                Text(
                                    "النمط الحالي: " + if (selectedEngine == AtlasStrategyCatalogue.AUTO_ID) "تلقائي" else "يدوي",
                                    color = Color.White,
                                    fontSize = 13.sp
                                )
                                OutlinedButton(
                                    onClick = {
                                        AtlasStrategySelectionStore.select(this@MainActivity, AtlasStrategyCatalogue.AUTO_ID)
                                        selectedEngine = AtlasStrategyCatalogue.AUTO_ID
                                        VisionStateStore.setStatus(
                                            this@MainActivity, snapshot.active,
                                            "تم تفعيل AUTO ADAPTIVE؛ سيُختار محرك مستقل واحد وفق حالة السوق وسجل الأداء."
                                        )
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        if (selectedEngine == AtlasStrategyCatalogue.AUTO_ID)
                                            "● AUTO ADAPTIVE ACTIVE"
                                        else "AUTO ADAPTIVE · اختيار تلقائي متكيّف"
                                    )
                                }
                                OutlinedTextField(
                                    value = strategyQuery,
                                    onValueChange = { strategyQuery = it },
                                    label = { Text("ابحث عن استراتيجية بالاسم أو الفئة") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    "عدد المحركات المستقلة: " + AtlasStrategyCatalogue.count() +
                                        " | الفئات: اتجاه، عرضي، اختراق، انعكاس، زخم",
                                    color = Color.LightGray,
                                    fontSize = 10.sp
                                )
                                AtlasStrategyCatalogue.all()
                                    .filter {
                                        strategyQuery.isBlank() ||
                                            it.name.contains(strategyQuery, ignoreCase = true) ||
                                            it.category.contains(strategyQuery, ignoreCase = true) ||
                                            it.id.contains(strategyQuery, ignoreCase = true)
                                    }
                                    .forEach { option ->
                                        OutlinedButton(
                                            onClick = {
                                                AtlasStrategySelectionStore.select(this@MainActivity, option.id)
                                                selectedEngine = option.id
                                                VisionStateStore.setStatus(
                                                    this@MainActivity, snapshot.active,
                                                    "تم اختيار " + option.name + " وحدها؛ لا تعمل أي استراتيجية أخرى معها."
                                                )
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                (if (selectedEngine == option.id) "● " else "") +
                                                    option.category + " · " + option.name
                                            )
                                        }
                                    }
                                Text(
                                    "تغيير الاختيار يلغي أي إشارة مقفلة للمحرك السابق ويبدأ المحرك الجديد من بيانات الشاشة الحالية.",
                                    color = Color(0xFFFFC56B),
                                    fontSize = 10.sp
                                )
                            }
                        }

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(
                                Modifier.fillMaxWidth().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("LIVE M1 DECISION", color = accent, fontSize = 12.sp)
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(signal, color = signalColor, fontSize = 36.sp)
                                    Text(snapshot.strengthScore.toString() + "/100", color = Color.White, fontSize = 24.sp)
                                }
                                Text("المحرك المحدد: " + AtlasStrategyCatalogue.title(selectedEngine), color = accent, fontSize = 14.sp)
                                Text("المحرك الذي حلل آخر إطار: " + snapshot.strategyName, color = Color.White, fontSize = 12.sp)
                                Text("اتجاه التحليل: " + snapshot.directionBias, color = Color.White, fontSize = 12.sp)
                                Text("حالة السوق: " + snapshot.marketRegime, color = Color.White, fontSize = 12.sp)
                                val forecastText = when (snapshot.forecastDirection) {
                                    "UP" -> "CALL ↑"
                                    "DOWN" -> "PUT ↓"
                                    else -> "غير متاح"
                                }
                                Text(
                                    "توقع الشمعة القادمة: " + forecastText +
                                        " • قوة اتجاه " + snapshot.forecastStrength + "/100 • " +
                                        (if (snapshot.forecastLocked) "مثبّت" else "مبدئي") +
                                        " • " + snapshot.forecastGrade,
                                    color = if (snapshot.forecastDirection == "UP") Color(0xFF41DC91)
                                    else if (snapshot.forecastDirection == "DOWN") Color(0xFFFF646E)
                                    else Color(0xFFFFC56B),
                                    fontSize = 13.sp
                                )
                                Text("سجل التوقعات على هذا الزوج: " + snapshot.forecastPerformance,
                                    color = Color(0xFFB8C6D8), fontSize = 11.sp)
                                Text("التوقع لكل شمعة منفصل عن قرار الدخول؛ WAIT يعني عدم وجود صفقة مؤهلة.",
                                    color = Color(0xFFFFC56B), fontSize = 10.sp)
                                if (selectedEngine == "MACD_HISTOGRAM") {
                                    Text("MACD line: " + snapshot.macdLine, color = Color.LightGray, fontSize = 11.sp)
                                    Text("Signal line: " + snapshot.macdSignal, color = Color.LightGray, fontSize = 11.sp)
                                    Text("Histogram: " + snapshot.macdHistogram, color = accent, fontSize = 13.sp)
                                }
                                if (selectedEngine == "SUPERTREND") {
                                    Text("مستوى Supertrend الداعم: " + snapshot.supportLevel, color = Color.LightGray, fontSize = 11.sp)
                                    Text("مستوى Supertrend المقاوم: " + snapshot.resistanceLevel, color = Color.LightGray, fontSize = 11.sp)
                                }
                                Text(snapshot.reason, color = Color.White, fontSize = 12.sp)
                                Text("سبب اختيار AUTO / السجل: " + snapshot.strategyConsensus, color = Color(0xFFB8C6D8), fontSize = 10.sp)
                                Text("سبب قبول / رفض الإشارة: " + snapshot.qualificationReason, color = Color(0xFFFFC56B), fontSize = 11.sp)
                                Text("حالة المحرك: " + snapshot.status, color = Color(0xFFB8C6D8), fontSize = 11.sp)
                                Text(
                                    "الدرجة 0–100 مقياس جودة فنية وليست احتمال نجاح أو ضمان ربح.",
                                    color = Color(0xFFFFC56B),
                                    fontSize = 10.sp
                                )
                            }
                        }

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(
                                Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text("PAPER RESULTS · OBSERVED M1", color = accent, fontSize = 12.sp)
                                Text("الإشارات: ${paper.total} | معلّقة: ${paper.pending}", color = Color.White, fontSize = 12.sp)
                                Text("محسومة: ${paper.resolved} | فوز: ${paper.wins} | خسارة: ${paper.losses} | تعادل: ${paper.draws}", color = Color.White, fontSize = 11.sp)
                                Text("النجاح المسجل إجمالاً في السجل الورقي: $winRate", color = Color.White, fontSize = 12.sp)
                                Text(
                                    "أداء المحرك الحالي على ${paper.activePair}: فوز ${strategyMetrics.wins} · خسارة ${strategyMetrics.losses} · تعادل ${strategyMetrics.draws} · عينة حاسمة ${strategyMetrics.decisiveSamples}",
                                    color = Color.White, fontSize = 11.sp
                                )
                                Text(
                                    "أقصى سلسلة خسائر متتالية لهذا المحرك/الزوج: ${strategyMetrics.maximumLosingStreak}",
                                    color = Color.White, fontSize = 11.sp
                                )
                                Text(
                                    "العائد المتوقع الصافي لكل وحدة مخاطرة: $expectedValueText",
                                    color = Color.White, fontSize = 11.sp
                                )
                                Text(
                                    "الهدف 60%+ معيار اختبار وليس نتيجة مضمونة؛ قوة 0–100 ليست نسبة نجاح.",
                                    color = Color(0xFFFFC56B), fontSize = 10.sp
                                )
                                if (paper.strategyRows.isEmpty()) {
                                    Text("لا توجد نتائج محسومة لكل استراتيجية بعد.", color = Color.LightGray, fontSize = 10.sp)
                                } else {
                                    Text("نتائج مستقلة حسب المحرك:", color = accent, fontSize = 11.sp)
                                    paper.strategyRows.forEach { row ->
                                        Text(row, color = Color.White, fontSize = 10.sp)
                                    }
                                }
                                Text("PAIR × STRATEGY MATRIX · آخر 100 زوج/محرك", color = accent, fontSize = 11.sp)
                                OutlinedButton(
                                    onClick = { matrixExpanded = !matrixExpanded },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(if (matrixExpanded) "إخفاء التفاصيل الموسعة" else "عرض مصفوفة الأزواج والاستراتيجيات")
                                }
                                if (pairStrategyMatrix.isEmpty()) {
                                    Text("لا توجد نتائج محسومة لبناء المصفوفة بعد.", color = Color.LightGray, fontSize = 10.sp)
                                } else {
                                    pairStrategyMatrix.take(if (matrixExpanded) 100 else 18).forEach { row ->
                                        val rate = row.winRatePercent?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—"
                                        Text(
                                            "${row.pair} · ${row.strategyName} | فوز ${row.wins} · خسارة ${row.losses} · تعادل ${row.draws} | نجاح مرصود $rate | حاسمة ${row.decisiveSamples} | ${row.sampleLabel}",
                                            color = Color.White, fontSize = 9.sp
                                        )
                                    }
                                    if (!matrixExpanded && pairStrategyMatrix.size > 18) {
                                        Text("المعروض 18 من ${pairStrategyMatrix.size} مجموعة زوج/محرك.", color = Color.LightGray, fontSize = 9.sp)
                                    }
                                }
                                Text(
                                    "النتائج ورقية من الشموع المرئية فقط؛ لا تمثل سجلاً رسمياً للوسيط ولا تضمن النتائج المستقبلية.",
                                    color = Color(0xFFFFC56B),
                                    fontSize = 10.sp
                                )
                            }
                        }

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(
                                Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("105-ENGINE WALK-FORWARD LAB · 60% TARGET", color = accent, fontSize = 12.sp)
                                OutlinedTextField(
                                    value = historyAsset,
                                    onValueChange = { historyAsset = it.uppercase(Locale.ROOT) },
                                    label = { Text("اسم الزوج / الأصل في ملف CSV") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = payoutInput,
                                    onValueChange = { payoutInput = it },
                                    label = { Text("العائد الصافي الفعلي لكل فوز (مثال 0.80)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedButton(
                                    onClick = {
                                        val ratio = payoutInput.trim().toDoubleOrNull()
                                        val activePair = PaperSignalJournal.activePair(this@MainActivity)
                                        if (ratio == null || !ratio.isFinite() || ratio !in 0.0..5.0) {
                                            labStatus = "أدخل العائد الصافي كرقم بين 0 و5، مثل 0.80."
                                        } else if (activePair == "غير محدد") {
                                            labStatus = "ابدأ التقاط الشاشة وتأكد من اسم الزوج قبل حفظ معامل العائد."
                                        } else {
                                            try {
                                                PaperSignalJournal.setPairNetPayoutRatio(
                                                    this@MainActivity, activePair, ratio
                                                )
                                                strategyMetrics = PaperSignalJournal.readStrategyOutcomeMetrics(
                                                    this@MainActivity, activePair, snapshot.strategyName
                                                )
                                                labStatus = "تم حفظ العائد الصافي $ratio للزوج $activePair؛ سيستخدم في EV وحد التعادل الإحصائي لـ AUTO."
                                            } catch (error: Exception) {
                                                labStatus = error.message ?: "تعذر حفظ معامل العائد."
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("SAVE NET PAYOUT FOR ACTIVE PAIR")
                                }
                                Button(
                                    onClick = {
                                        historyPicker.launch(
                                            arrayOf("text/csv", "text/plain", "application/vnd.ms-excel", "text/comma-separated-values")
                                        )
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("IMPORT CSV · RUN 105 ENGINE TEST")
                                }
                                Text(labStatus, color = Color.White, fontSize = 11.sp)
                                backtestReport?.let { report ->
                                    Text(
                                        "الأصل: ${report.asset} · ${report.timeframe} · الشموع: ${report.sourceCandles}",
                                        color = accent, fontSize = 11.sp
                                    )
                                    Text(
                                        "المحركات: ${report.enginesTested}/105 · الأهداف المختبرة: ${report.testedTargetCandles} · الفجوات المستبعدة: ${report.excludedGapWindows} · الشموع غير الصالحة: ${report.invalidTargetCandles}",
                                        color = Color.White, fontSize = 10.sp
                                    )
                                    Text(report.limitation, color = Color(0xFFFFC56B), fontSize = 10.sp)
                                    report.rows.sortedWith(
                                        compareByDescending<IndependentStrategyBacktestRow> {
                                            it.outOfSampleReport?.rollingOutOfSampleMetrics?.expectedValuePerStake
                                                ?: Double.NEGATIVE_INFINITY
                                        }.thenByDescending { it.setupSamples }
                                    ).forEach { row ->
                                        val oos = row.outOfSampleReport?.rollingOutOfSampleMetrics
                                        val train = row.outOfSampleReport?.trainingMetrics
                                        val calibration = row.outOfSampleReport?.calibrationMetrics
                                        Text(
                                            "${row.strategyId} · ${row.strategyName} · ${row.family}",
                                            color = accent, fontSize = 10.sp
                                        )
                                        Text(
                                            "إشارات: ${row.setupSamples} · فرص مؤهلة: ${row.eligibleTargets} · إعدادات مرفوضة: ${row.missedSetups}",
                                            color = Color.White, fontSize = 10.sp
                                        )
                                        if (oos == null) {
                                            Text(
                                                "لا توجد عينة Walk-Forward كافية بعد؛ يلزم 3 نوافذ اختبار منفصلة و50 إشارة خارج العينة على الأقل.",
                                                color = Color.LightGray, fontSize = 9.sp
                                            )
                                        } else {
                                            Text(
                                                String.format(
                                                    Locale.US,
                                                    "Terminal Train %.1f%% · Terminal Calibration %.1f%% · Rolling OOS %.1f%% · Rolling EV %.3f · Loss streak %d · Folds %d",
                                                    train?.winRatePercent ?: 0.0,
                                                    calibration?.winRatePercent ?: 0.0,
                                                    oos.winRatePercent ?: 0.0,
                                                    oos.expectedValuePerStake ?: 0.0,
                                                    oos.maximumLosingStreak,
                                                    row.outOfSampleReport?.rollingFolds?.size ?: 0
                                                ),
                                                color = Color.White, fontSize = 9.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(
                                Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text("SCREEN / M1 DIAGNOSTICS", color = accent, fontSize = 12.sp)
                                Text("آخر إطار: $frameTime", color = Color.White, fontSize = 12.sp)
                                Text(
                                    "الشموع المكتشفة: ${snapshot.detectedCandles} | المغلقة: ${snapshot.closedCandles} | الجارية: ${snapshot.formingCandles}",
                                    color = Color.White, fontSize = 11.sp
                                )
                                Text(
                                    "الشموع المكررة المستبعدة: ${snapshot.duplicateCandles} | المتتبعة: ${snapshot.trackedCandles} | المطابقة مع الإطار السابق: ${snapshot.matchedCandles}",
                                    color = Color.LightGray, fontSize = 10.sp
                                )
                                Text("الإطارات المستلمة: ${snapshot.frameNumber} | المحللة: ${snapshot.analyzedFrameNumber}", color = Color.LightGray, fontSize = 11.sp)
                                Text("الدقة: ${snapshot.frameWidth}×${snapshot.frameHeight} | دقة كشف الشموع: ${snapshot.detectionQuality}", color = Color.LightGray, fontSize = 11.sp)
                                Text("مزامنة الساعة: ${snapshot.clockStatus}", color = Color.LightGray, fontSize = 10.sp)
                                Text("المنطقة المقروءة: ${snapshot.roi} | تتبع الشموع: ${snapshot.matchedCandles}/${snapshot.trackedCandles}", color = Color.LightGray, fontSize = 10.sp)
                            }
                        }

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(
                                Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Text("PERMISSIONS", color = accent, fontSize = 12.sp)
                                Text(
                                    "النافذة العائمة: " + if (overlayAllowed) "مفعّلة" else "غير مفعّلة",
                                    color = if (overlayAllowed) accent else Color(0xFFFFC56B),
                                    fontSize = 12.sp
                                )
                                Text(
                                    "يحلل التطبيق الرسم الذي تعرضه على Quotex عن طريق مشاركة الشاشة، ولا يتصل بخادم الوسيط ولا ينفذ صفقات تلقائياً.",
                                    color = Color.LightGray,
                                    fontSize = 10.sp
                                )
                            }
                        }

                        Button(
                            onClick = {
                                if (!Settings.canDrawOverlays(this@MainActivity)) {
                                    val settingsIntent = Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:" + packageName)
                                    )
                                    startActivity(settingsIntent)
                                } else {
                                    val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                                    captureLauncher.launch(manager.createScreenCaptureIntent())
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (overlayAllowed) "START LIVE QUOTEX ANALYSIS" else "ENABLE FLOATING WINDOW")
                        }

                        OutlinedButton(
                            onClick = {
                                val stopIntent = Intent(this@MainActivity, ScreenAnalyzerService::class.java).apply {
                                    action = ScreenAnalyzerService.ACTION_STOP
                                }
                                startService(stopIntent)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("STOP ANALYSIS")
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                }
            }
        }
    }
}

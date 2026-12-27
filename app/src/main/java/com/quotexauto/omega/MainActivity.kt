package com.quotexauto.omega

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.security.KeyStore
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
        // Remove credentials and the Android Keystore key left by the former OTCFeed experiment.
        getSharedPreferences("q_lens_feed_credentials", MODE_PRIVATE).edit().clear().apply()
        runCatching {
            KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                .deleteEntry("q_lens_otcfeed_aes_gcm")
        }
        if (Build.VERSION.SDK_INT >= 33) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            var snapshot by remember { mutableStateOf(VisionStateStore.read(this@MainActivity)) }
            var paper by remember { mutableStateOf(PaperSignalJournal.readSummary(this@MainActivity)) }
            var overlayAllowed by remember { mutableStateOf(Settings.canDrawOverlays(this@MainActivity)) }

            LaunchedEffect(Unit) {
                while (true) {
                    snapshot = VisionStateStore.read(this@MainActivity)
                    paper = PaperSignalJournal.readSummary(this@MainActivity)
                    overlayAllowed = Settings.canDrawOverlays(this@MainActivity)
                    delay(900L)
                }
            }

            val background = Color(0xFF080D14)
            val panel = Color(0xFF151E2B)
            val accent = Color(0xFF39D5BD)
            val signalColor = when (snapshot.signal) {
                "UP" -> Color(0xFF42D69A)
                "DOWN" -> Color(0xFFFF727A)
                else -> Color(0xFFFFC56B)
            }
            val frameTime = if (snapshot.lastFrameAt > 0L) {
                SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(snapshot.lastFrameAt))
            } else "لم يصل إطار بعد"
            val winRate = paper.winRatePercent?.let { String.format(Locale.getDefault(), "%.1f%%", it) } ?: "—"

            MaterialTheme(colorScheme = darkColorScheme(primary = accent, background = background, surface = panel)) {
                Surface(Modifier.fillMaxSize(), color = background) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(13.dp)
                    ) {
                        Text("Q-LENS 10.0  |  4M TREND + 1M ENTRY", color = accent, fontSize = 23.sp)
                        Text("M4 TREND • SIMPLE M1 CONFIRMATION • 10-SECOND LOCK", color = Color.LightGray, fontSize = 10.sp)

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(
                                Modifier.fillMaxWidth().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("CURRENT ANALYSIS", color = accent, fontSize = 11.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text(snapshot.signal, color = signalColor, fontSize = 34.sp)
                                    Text(snapshot.strengthScore.toString() + "/100", color = Color.White, fontSize = 26.sp)
                                }
                                Text("الميل المرجح: " + snapshot.directionBias, color = Color.White, fontSize = 15.sp)
                                Text("استراتيجيتان مدمجتان — الإشارة مقفلة: " + snapshot.strategyName, color = accent, fontSize = 13.sp)
                                Text("الرقم يقيس توافق الشروط فقط، وليس احتمال ربح.", color = Color(0xFFFFC56B), fontSize = 10.sp)
                                Text(
                                    "الشموع: " + snapshot.detectedCandles +
                                        " | المغلقة: " + snapshot.closedCandles,
                                    color = Color.LightGray,
                                    fontSize = 12.sp
                                )
                                Text("حالة السوق: " + snapshot.marketRegime + " | ATR ratio: " + snapshot.volatilityRatio, color = Color.White, fontSize = 12.sp)
                                Text("نطاق الدعم: " + snapshot.supportZone + " | نطاق المقاومة: " + snapshot.resistanceZone, color = Color.White, fontSize = 11.sp)
                                Text("كشف الاختراق الكاذب: " + snapshot.falseBreakout, color = Color(0xFFFFC56B), fontSize = 11.sp)
                                Text("تصويت الاستراتيجيات: " + snapshot.strategyConsensus, color = Color.LightGray, fontSize = 10.sp)
                                Text(snapshot.reason, color = Color.White, fontSize = 12.sp)
                                Text(snapshot.status, color = Color(0xFFB8C6D8), fontSize = 11.sp)
                            }
                        }

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(
                                Modifier.fillMaxWidth().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Text("TREND ANALYSIS", color = accent, fontSize = 11.sp)
                                Text("الاتجاه اللحظي (آخر 5 شموع): " + snapshot.instantTrend, color = Color.White, fontSize = 14.sp)
                                Text("الاتجاه العام (EMA21 مقابل EMA50): " + snapshot.overallTrend, color = Color.White, fontSize = 14.sp)
                                Text(snapshot.ema, color = Color.LightGray, fontSize = 12.sp)
                                Text("RSI(14): " + snapshot.rsi, color = Color.White, fontSize = 14.sp)
                            }
                        }

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(
                                Modifier.fillMaxWidth().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Text("MACD — NUMERICAL VALUES", color = accent, fontSize = 11.sp)
                                Text("MACD line: " + snapshot.macdLine, color = Color.White, fontSize = 14.sp)
                                Text("Signal line: " + snapshot.macdSignal, color = Color.White, fontSize = 14.sp)
                                Text("Histogram (MACD − Signal): " + snapshot.macdHistogram, color = Color.White, fontSize = 14.sp)
                                Text(snapshot.macd, color = Color.LightGray, fontSize = 12.sp)
                                Text("الوحدات نسبية إلى ارتفاع الرسم (0–100)، وليست أسعار Quotex الأصلية.", color = Color(0xFFFFC56B), fontSize = 10.sp)
                            }
                        }

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(
                                Modifier.fillMaxWidth().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Text("LIVE CAPTURE DIAGNOSTICS", color = accent, fontSize = 11.sp)
                                Text("آخر إطار مستلم: " + frameTime, color = Color.White, fontSize = 14.sp)
                                Text(
                                    "الإطارات المستلمة: " + snapshot.frameNumber +
                                        " | المحللة: " + snapshot.analyzedFrameNumber,
                                    color = Color.LightGray,
                                    fontSize = 12.sp
                                )
                                Text("دقة الالتقاط: " + snapshot.frameWidth + "×" + snapshot.frameHeight, color = Color.LightGray, fontSize = 12.sp)
                                Text("منطقة التحليل الديناميكية: " + snapshot.roi + " | حدود الرسم: " + snapshot.chartRegion, color = Color.LightGray, fontSize = 12.sp)
                                Text("ملف ألوان الشموع: " + snapshot.paletteLabel, color = Color.White, fontSize = 11.sp)
                                Text("تتبع الشموع بين الإطارات: " + snapshot.matchedCandles + " مطابقة / " + snapshot.trackedCandles + " نشطة", color = Color.White, fontSize = 11.sp)
                                Text(
                                    "بكسلات الألوان: " + snapshot.colorPixels +
                                        " | أعمدة: " + snapshot.candidateColumns +
                                        " | مجموعات: " + snapshot.candidateGroups,
                                    color = Color.LightGray,
                                    fontSize = 12.sp
                                )
                                Text(
                                    "شموع اجتازت فحص الشكل: " + snapshot.detectedCandles +
                                        " | جودة الاستخراج البصري: " + snapshot.detectionQuality,
                                    color = Color.White,
                                    fontSize = 12.sp
                                )
                                Text(
                                    "تأخر وصول إطار الشاشة: " + (if (snapshot.captureLatencySamples > 0) snapshot.captureLatencyLastMs.toString() + " ms" else "غير متاح") +
                                        " | المتوسط: " + (if (snapshot.captureLatencySamples > 0) snapshot.captureLatencyAverageMs.toString() + " ms" else "غير متاح") +
                                        " | أعلى تأخر: " + (if (snapshot.captureLatencySamples > 0) snapshot.captureLatencyMaxMs.toString() + " ms" else "غير متاح"),
                                    color = Color.White,
                                    fontSize = 12.sp
                                )
                                Text("عدد عينات قياس التأخر: " + snapshot.captureLatencySamples, color = Color.LightGray, fontSize = 11.sp)
                            }
                        }

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(
                                Modifier.fillMaxWidth().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Text("HISTORICAL WALK-FORWARD — CHRONOLOGICAL HOLDOUT", color = accent, fontSize = 11.sp)
                                Text("شموع الرسم المستخدمة: " + snapshot.historicalCandles, color = Color.White, fontSize = 13.sp)
                                Text(
                                    "عينة الاختبار الأخيرة: " + snapshot.holdoutSamples +
                                        " | تنبؤات صادرة: " + snapshot.holdoutPredictions,
                                    color = Color.LightGray,
                                    fontSize = 12.sp
                                )
                                Text(
                                    "صحيحة: " + snapshot.holdoutWins +
                                        " | خاطئة: " + snapshot.holdoutLosses +
                                        " | تعادل: " + snapshot.holdoutDraws +
                                        " | بلا إشارة: " + snapshot.holdoutMissed,
                                    color = Color.White,
                                    fontSize = 12.sp
                                )
                                Text(
                                    "الدقة داخل التنبؤات الحاسمة: " + snapshot.holdoutAccuracy +
                                        " | تغطية العينة: " + snapshot.holdoutCoverage,
                                    color = Color.White,
                                    fontSize = 13.sp
                                )
                                Text(
                                    if (snapshot.holdoutSamples >= HistoricalBacktestResult.MIN_HOLDOUT_SAMPLES)
                                        "توجد عينة اختبار زمنية منفصلة من آخر 30% من الشموع المرئية."
                                    else
                                        "العينة المرئية قصيرة؛ يلزم مزيد من الشموع قبل عرض نتيجة اختبار مستقلة.",
                                    color = Color(0xFFFFC56B),
                                    fontSize = 11.sp
                                )
                                Text(
                                    "الاختبار يستخدم بيانات مرئية نسبية ويعيد بناء القرار من الشموع السابقة فقط. لا يمثل بيانات OHLC رسمية ولا يضمن أداءً مستقبليًا.",
                                    color = Color.LightGray,
                                    fontSize = 10.sp
                                )
                            }
                        }

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(
                                Modifier.fillMaxWidth().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Text("AUTOMATIC ONLINE CALIBRATION", color = accent, fontSize = 11.sp)
                                Text(
                                    "نتائج ورقية ناضجة استخدمت للتدريب: " + snapshot.trainingExamples,
                                    color = Color.White,
                                    fontSize = 13.sp
                                )
                                Text(
                                    if (snapshot.adaptiveWeightsActive)
                                        "المعايرة التكيفية نشطة؛ الأوزان تتغير تدريجيًا من نتائج محسومة."
                                    else
                                        "الأوزان الأساسية ثابتة حتى جمع " + OnlineStrategyTrainer.MIN_ACTIVE_EXAMPLES + " نتيجة محسومة؛ الجاري: " + snapshot.trainingExamples,
                                    color = if (snapshot.adaptiveWeightsActive) accent else Color(0xFFFFC56B),
                                    fontSize = 11.sp
                                )
                                Text(
                                    "لا تُستخدم نتائج غير مكتملة أو تعادلات في التدريب. لا يتعلم النظام من الشمعة المستهدفة قبل انتهائها.",
                                    color = Color.LightGray,
                                    fontSize = 10.sp
                                )
                            }
                        }

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(
                                Modifier.fillMaxWidth().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Text("M1 CLOCK DISCIPLINE", color = accent, fontSize = 11.sp)
                                Text(snapshot.clockStatus, color = Color.White, fontSize = 11.sp)
                                Text("انحراف ساعة Android عن مرجع بداية الجلسة: " + snapshot.clockOffsetMillis + " ms", color = Color.White, fontSize = 12.sp)
                                Text(
                                    "التوقيت يعتمد ساعة Android المثبتة رتيبًا عند بدء الجلسة؛ لا يوجد اتصال بساعة خادم Quotex.",
                                    color = Color(0xFFFFC56B),
                                    fontSize = 10.sp
                                )
                            }
                        }

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(
                                Modifier.fillMaxWidth().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Text("PAPER SIGNAL JOURNAL — SIMULATED", color = accent, fontSize = 11.sp)
                                Text("الإشارات المسجلة: " + paper.total + " | المعلّقة: " + paper.pending, color = Color.White, fontSize = 14.sp)
                                Text("المحسومة: " + paper.resolved + " | نجاح: " + paper.wins + " | خسارة: " + paper.losses + " | تعادل: " + paper.draws, color = Color.LightGray, fontSize = 12.sp)
                                Text("نسبة النجاح بين الصفقات المحسومة غير المتعادلة: " + winRate, color = Color.White, fontSize = 13.sp)
                                Text("أداء الاستراتيجية النشطة:", color = accent, fontSize = 11.sp)
                                if (paper.strategyRows.isEmpty()) {
                                    Text("لا توجد نتائج محسومة كافية للاستراتيجية المدمجة بعد.", color = Color.LightGray, fontSize = 11.sp)
                                } else {
                                    paper.strategyRows.forEach { row ->
                                        Text(row, color = Color.White, fontSize = 11.sp)
                                    }
                                }
                                Text("آخر السجلات:", color = accent, fontSize = 11.sp)
                                if (paper.recentRows.isEmpty()) {
                                    Text("لا توجد إشارات UP/DOWN مسجلة بعد. يبدأ التسجيل عند ظهور إشارة مطابقة للقواعد.", color = Color.LightGray, fontSize = 11.sp)
                                } else {
                                    paper.recentRows.forEach { row ->
                                        Text(row, color = Color.LightGray, fontSize = 11.sp)
                                    }
                                }
                                Text(
                                    "اختبار ورقي محلي: لا تُحسم الإشارة إلا بعد انتهاء الدقيقة المستهدفة ورصد شمعة مغلقة جديدة. الأسعار نسبية من الشاشة؛ لا ينفذ التطبيق صفقات ولا يحتسب العائد أو تأخر التنفيذ.",
                                    color = Color(0xFFFFC56B),
                                    fontSize = 10.sp
                                )
                            }
                        }

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(
                                Modifier.fillMaxWidth().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Text("PERMISSIONS", color = accent, fontSize = 11.sp)
                                Text(
                                    "Floating window: " + if (overlayAllowed) "ENABLED" else "NOT ENABLED",
                                    color = if (overlayAllowed) accent else Color(0xFFFFC56B)
                                )
                                Text("مشاركة الشاشة مطلوبة في كل جلسة. اختر نافذة Quotex من نافذة Android إن ظهر الاختيار، وأبقِ النافذة العائمة مطوية حتى لا تحجب الرسم.", color = Color.LightGray, fontSize = 11.sp)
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
                            Text(if (overlayAllowed) "START LIVE QUOTEX ANALYSIS" else "GRANT FLOATING WINDOW PERMISSION")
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

                        OutlinedButton(
                            onClick = {
                                snapshot = VisionStateStore.read(this@MainActivity)
                                paper = PaperSignalJournal.readSummary(this@MainActivity)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("REFRESH STATUS")
                        }

                        Button(
                            onClick = { startActivity(Intent(this@MainActivity, AdvancedStatsActivity::class.java)) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("OPEN ADVANCED PERFORMANCE DASHBOARD")
                        }

                        Spacer(Modifier.height(3.dp))
                        Text(
                            "مهم: استخراج القيم مرئي ومقاس نسبي على الشاشة؛ لا توجد قراءة مباشرة من OHLC أو API لدى الوسيط. لا تستخدم نتيجة الاختبار الورقي كإثبات لربحية الاستراتيجية.",
                            color = Color.LightGray,
                            fontSize = 10.sp
                        )
                    }
                }
            }
        }
    }
}

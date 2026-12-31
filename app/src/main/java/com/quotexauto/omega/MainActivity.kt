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
import androidx.compose.ui.Alignment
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
import androidx.compose.material3.Checkbox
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
            var paper by remember { mutableStateOf(PaperSignalJournal.readSummary(this@MainActivity)) }
            var overlayAllowed by remember { mutableStateOf(Settings.canDrawOverlays(this@MainActivity)) }
            var enabledStrategyIds by remember { mutableStateOf(StrategyEnablementStore.enabledIds(this@MainActivity)) }
            var showStrategyCatalog by remember { mutableStateOf(false) }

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
                        Text("Q-ENGINE PRO 25.0.0  |  100 INDEPENDENT ENGINES", color = accent, fontSize = 20.sp)
                        Text("M1 ENTRY • PRICE ACTION • PRE-CLOSE", color = Color.LightGray, fontSize = 10.sp)
                        Text("مصنّف حالة السوق يختار استراتيجية واحدة مؤهلة من 100 محرك مستقل. لا يجمع أصوات الاستراتيجيات، ويعرض سبب الانتظار عند غياب إعداد صالح.", color = Color.LightGray, fontSize = 10.sp)
                        Text("يتبع الأصل المفتوح حالياً على مخطط Quotex؛ غيّر الأصل من المنصة لتطبيق الاستراتيجية نفسها عليه.", color = Color.LightGray, fontSize = 10.sp)

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(
                                Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("100-ENGINE STRATEGY CATALOG", color = accent, fontSize = 11.sp)
                                    Text("${enabledStrategyIds.size}/100 ON", color = Color.White, fontSize = 11.sp)
                                }
                                Text("كل استراتيجية قابلة للتفعيل أو التعطيل بصورة مستقلة. تعطيل استراتيجية لا يغيّر قواعد الاستراتيجيات الأخرى.", color = Color.LightGray, fontSize = 10.sp)
                                OutlinedButton(onClick = { showStrategyCatalog = !showStrategyCatalog }, modifier = Modifier.fillMaxWidth()) {
                                    Text(if (showStrategyCatalog) "إخفاء الاستراتيجيات" else "عرض وإدارة الاستراتيجيات المئة")
                                }
                                if (showStrategyCatalog) {
                                    IndependentStrategyFamily.values().forEach { family ->
                                        Text(family.name, color = accent, fontSize = 12.sp)
                                        IndependentStrategyCatalogue.all().filter { it.family == family }.forEach { engine ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Column {
                                                    Text(engine.id + " · " + engine.name, color = Color.White, fontSize = 11.sp)
                                                    Text("يتطلب ${engine.requiredCandles} شمعة مغلقة على الأقل", color = Color.LightGray, fontSize = 9.sp)
                                                }
                                                Checkbox(
                                                    checked = engine.id in enabledStrategyIds,
                                                    onCheckedChange = { enabled ->
                                                        StrategyEnablementStore.setEnabled(this@MainActivity, engine.id, enabled)
                                                        enabledStrategyIds = StrategyEnablementStore.enabledIds(this@MainActivity)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(
                                Modifier.fillMaxWidth().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("INTELLIGENT STRATEGY COORDINATOR", color = accent, fontSize = 11.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text(snapshot.signal, color = signalColor, fontSize = 34.sp)
                                    Text(snapshot.strengthScore.toString() + "/100", color = Color.White, fontSize = 26.sp)
                                }
                                Text("الميل المرجح: " + snapshot.directionBias, color = Color.White, fontSize = 15.sp)
                                Text("المحرك المستقل المختار: " + snapshot.strategyName, color = accent, fontSize = 13.sp)
                                Text("درجة التوافق الفنية لا تمثل احتمال الربح ولا تضمن النتيجة.", color = Color(0xFFFFC56B), fontSize = 10.sp)
                                Text(
                                    "الشموع: " + snapshot.detectedCandles +
                                        " | المغلقة: " + snapshot.closedCandles,
                                    color = Color.LightGray,
                                    fontSize = 12.sp
                                )
                                Text("حالة السوق: " + snapshot.marketRegime + " | عرض BB/ATR: " + snapshot.volatilityRatio, color = Color.White, fontSize = 12.sp)
                                Text("التوجيه: اتجاه صاعد/هابط قوي أو ضعيف → Alligator عند اكتمال إعداده وإلا Moving Average؛ سوق عرضي أو منخفض التذبذب → Bollinger؛ اختراق أو انعكاس → Price Action؛ انتقال أو تذبذب شديد → WAIT.", color = Color.White, fontSize = 11.sp)
                                Text("محرك القرار: " + snapshot.strategyConsensus, color = Color.LightGray, fontSize = 10.sp)
                                Text(snapshot.reason, color = Color.White, fontSize = 12.sp)
                                Text(snapshot.status, color = Color(0xFFB8C6D8), fontSize = 11.sp)
                            }
                        }

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(
                                Modifier.fillMaxWidth().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Text("M1 MARKET STATE + AUTOMATIC STRATEGY SELECTION", color = accent, fontSize = 11.sp)
                                Text("تأكيد حركة M1: " + snapshot.instantTrend, color = Color.White, fontSize = 14.sp)
                                Text("نظام السوق المختار: " + snapshot.overallTrend, color = Color.White, fontSize = 14.sp)
                                Text(snapshot.ema, color = Color.LightGray, fontSize = 12.sp)
                            }
                        }

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(
                                Modifier.fillMaxWidth().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Text("100 STRATEGY ENGINES + LEGACY FALLBACKS", color = accent, fontSize = 11.sp)
                                Text("100 محركاً مستقلاً موزعة على الاتجاه والزخم والسوق العرضي والاختراق والانعكاس. يُشغّل المنسق العائلة المناسبة، ثم يختار محركاً واحداً فقط.", color = Color.White, fontSize = 11.sp)
                                Text("تظل محركات Bollinger Bands وMoving Average وAlligator وPrice Action القديمة متاحة كمسارات احتياطية عندما لا يوجد إعداد مؤهل في الفهرس داخل النظام المناسب.", color = Color.LightGray, fontSize = 10.sp)
                                Text("لا توجد آلية تصويت أو متوسط اتجاهات. درجة الجودة 0–100 هي تقييم أدلة وليست احتمال ربح. WAIT صحيح عندما لا توجد فرصة أو عندما تكون البيانات غير صالحة.", color = Color(0xFFFFC56B), fontSize = 10.sp)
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
                                Text("M1 CLOCK DISCIPLINE", color = accent, fontSize = 11.sp)
                                Text(snapshot.clockStatus, color = Color.White, fontSize = 11.sp)
                                Text("انحراف ساعة Android عن مرجع بداية الجلسة: " + snapshot.clockOffsetMillis + " ms", color = Color.White, fontSize = 12.sp)
                                Text(
                                    "تُحاذى نافذة الإشارة مع ساعة رقمية واضحة من الشاشة، ثم يُتحقق بصرياً من انتقال شمعة M1 كل دقيقة؛ لا يوجد اتصال مباشر بخادم الوسيط.",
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
                                Text(
                                    "معايرة محلية تلقائية: تتعلم من نتائج الشموع المستهدفة المرصودة، ولا تعدّل حدود الدخول قبل 20 نتيجة ورقية محسومة.",
                                    color = accent, fontSize = 12.sp
                                )
                                Text("عينات التكيّف لهذا الأصل: " + paper.trainedExamples + " | الحالة: " + (if (paper.adaptiveWeightsActive) "تكيّف محدود نشط" else "جمع نتائج فقط"), color = accent, fontSize = 11.sp)
                                if (paper.strategyRows.isEmpty()) {
                                    Text("لا توجد نتائج ورقية محسومة كافية للاستراتيجية الحالية بعد.", color = Color.LightGray, fontSize = 11.sp)
                                } else {
                                    paper.strategyRows.forEach { row ->
                                        Text(row, color = Color.White, fontSize = 11.sp)
                                    }
                                }
                                Text("آخر السجلات:", color = accent, fontSize = 11.sp)
                                if (paper.recentRows.isEmpty()) {
                                    Text("لا توجد إشارات مسجلة لهذه الاستراتيجية بعد.", color = Color.LightGray, fontSize = 11.sp)
                                } else {
                                    paper.recentRows.forEach { row ->
                                        Text(row, color = Color.LightGray, fontSize = 11.sp)
                                    }
                                }
                                Text(
                                    "معايرة ورقية محلية فقط: تعتمد على الشمعة المستهدفة المرئية ولا تمثل سجلاً رسمياً للوسيط. لا ينفذ التطبيق صفقات ولا يضمن النتائج.",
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

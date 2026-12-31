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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
            var selectedEngine by remember {
                mutableStateOf(TrioStrategySelectionStore.selected(this@MainActivity))
            }
            var paper by remember { mutableStateOf(PaperSignalJournal.readSummary(this@MainActivity)) }
            var overlayAllowed by remember { mutableStateOf(Settings.canDrawOverlays(this@MainActivity)) }

            LaunchedEffect(Unit) {
                while (true) {
                    snapshot = VisionStateStore.read(this@MainActivity)
                    selectedEngine = TrioStrategySelectionStore.selected(this@MainActivity)
                    paper = PaperSignalJournal.readSummary(this@MainActivity)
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
                    snapshot.closedCandles < TrioStrategyRouter.REQUIRED_CANDLES -> "WAIT"
                snapshot.signal == "UP" -> "UP"
                snapshot.signal == "DOWN" -> "DOWN"
                else -> "WAIT"
            }
            val signalColor = when (signal) {
                "UP" -> Color(0xFF42D69A)
                "DOWN" -> Color(0xFFFF727A)
                else -> Color(0xFFFFC56B)
            }
            val frameTime = if (snapshot.lastFrameAt > 0L) {
                SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(snapshot.lastFrameAt))
            } else "لم يصل إطار بعد"
            val winRate = paper.winRatePercent?.let {
                String.format(Locale.getDefault(), "%.1f%%", it)
            } ?: "—"

            MaterialTheme(colorScheme = darkColorScheme(primary = accent, background = background, surface = panel)) {
                Surface(Modifier.fillMaxSize(), color = background) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("TRIAD PRO 1.0.0", color = accent, fontSize = 23.sp)
                        Text("THREE INDEPENDENT M1 STRATEGIES", color = Color.LightGray, fontSize = 11.sp)
                        Text(
                            "اختر استراتيجية واحدة فقط. كل محرك يحسب مؤشراته وقواعده بصورة مستقلة؛ لا توجد أصوات مشتركة ولا دمج ولا تأكيد متبادل.",
                            color = Color.White,
                            fontSize = 12.sp
                        )

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(
                                Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("SELECT ONE ENGINE", color = accent, fontSize = 12.sp)
                                TrioStrategyEngine.values().forEach { engine ->
                                    if (selectedEngine == engine) {
                                        Text(
                                            "●  " + engine.title + "  —  ACTIVE",
                                            color = accent,
                                            fontSize = 14.sp,
                                            modifier = Modifier.fillMaxWidth().padding(10.dp)
                                        )
                                    } else {
                                        OutlinedButton(
                                            onClick = {
                                                TrioStrategySelectionStore.select(this@MainActivity, engine)
                                                selectedEngine = engine
                                                VisionStateStore.setStatus(
                                                    this@MainActivity,
                                                    snapshot.active,
                                                    "تم اختيار " + engine.title + " وحده. انتظر تحليل الإطار التالي."
                                                )
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(engine.title)
                                        }
                                    }
                                    Text(engine.description, color = Color.LightGray, fontSize = 10.sp)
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
                                Text("المحرك المحدد: " + selectedEngine.title, color = accent, fontSize = 14.sp)
                                Text("المحرك الذي حلل آخر إطار: " + snapshot.strategyName, color = Color.White, fontSize = 12.sp)
                                Text("اتجاه التحليل: " + snapshot.directionBias, color = Color.White, fontSize = 12.sp)
                                Text("حالة السوق: " + snapshot.marketRegime, color = Color.White, fontSize = 12.sp)
                                if (selectedEngine == TrioStrategyEngine.MACD_HISTOGRAM) {
                                    Text("MACD line: " + snapshot.macdLine, color = Color.LightGray, fontSize = 11.sp)
                                    Text("Signal line: " + snapshot.macdSignal, color = Color.LightGray, fontSize = 11.sp)
                                    Text("Histogram: " + snapshot.macdHistogram, color = accent, fontSize = 13.sp)
                                }
                                if (selectedEngine == TrioStrategyEngine.SUPERTREND) {
                                    Text("مستوى Supertrend الداعم: " + snapshot.supportLevel, color = Color.LightGray, fontSize = 11.sp)
                                    Text("مستوى Supertrend المقاوم: " + snapshot.resistanceLevel, color = Color.LightGray, fontSize = 11.sp)
                                }
                                Text(snapshot.reason, color = Color.White, fontSize = 12.sp)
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
                                Text("النجاح المسجل إجمالاً: $winRate", color = Color.White, fontSize = 12.sp)
                                if (paper.strategyRows.isEmpty()) {
                                    Text("لا توجد نتائج محسومة لكل استراتيجية بعد.", color = Color.LightGray, fontSize = 10.sp)
                                } else {
                                    Text("نتائج مستقلة حسب المحرك:", color = accent, fontSize = 11.sp)
                                    paper.strategyRows.forEach { row ->
                                        Text(row, color = Color.White, fontSize = 10.sp)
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
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text("SCREEN / M1 DIAGNOSTICS", color = accent, fontSize = 12.sp)
                                Text("آخر إطار: $frameTime", color = Color.White, fontSize = 12.sp)
                                Text("الشموع المرئية: ${snapshot.detectedCandles} | المغلقة: ${snapshot.closedCandles}/${TrioStrategyRouter.REQUIRED_CANDLES}", color = Color.White, fontSize = 11.sp)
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

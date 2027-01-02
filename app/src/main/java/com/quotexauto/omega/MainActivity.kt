package com.quotexauto.omega

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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
                val serviceIntent = Intent(this, ChartCaptureService::class.java).apply {
                    action = ChartCaptureService.ACTION_START
                    putExtra(ChartCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                    putExtra(ChartCaptureService.EXTRA_DATA, result.data)
                }
                ContextCompat.startForegroundService(this, serviceIntent)
                Toast.makeText(this, "بدأ تحليل شاشة Quotex", Toast.LENGTH_SHORT).show()
            } else {
                SignalStateStore.reset(this, "لم توافق على مشاركة الشاشة؛ لم يبدأ التحليل.")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            val context = LocalContext.current
            var state by remember { mutableStateOf(SignalStateStore.read(context)) }
            var mode by remember { mutableStateOf(state.mode) }
            var utcConfirmed by remember { mutableStateOf(SignalStateStore.isQuotexUtcConfirmed(context)) }
            var chartLeft by remember { mutableFloatStateOf(ChartRegionStore.read(context).leftPercent * 100f) }
            var chartRight by remember { mutableFloatStateOf(ChartRegionStore.read(context).rightPercent * 100f) }
            var chartTop by remember { mutableFloatStateOf(ChartRegionStore.read(context).topPercent * 100f) }
            var chartBottom by remember { mutableFloatStateOf(ChartRegionStore.read(context).bottomPercent * 100f) }

            LaunchedEffect(Unit) {
                while (true) {
                    state = SignalStateStore.read(context)
                    mode = state.mode
                    utcConfirmed = SignalStateStore.isQuotexUtcConfirmed(context)
                    delay(600L)
                }
            }

            val bg = Color(0xFF080D14)
            val panel = Color(0xFF141F2C)
            val accent = Color(0xFF39D5BD)
            val signalColor = when (state.direction) {
                SignalDirection.CALL -> Color(0xFF32D69A)
                SignalDirection.PUT -> Color(0xFFFF6978)
                SignalDirection.WAIT -> Color(0xFFFFC56B)
            }
            val signalText = when (state.direction) {
                SignalDirection.CALL -> "CALL  ↑"
                SignalDirection.PUT -> "PUT  ↓"
                SignalDirection.WAIT -> "WAIT"
            }
            val fresh = state.updatedAt > 0L &&
                System.currentTimeMillis() - state.updatedAt < 5_000L
            val updateText = if (state.updatedAt > 0L) {
                SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(state.updatedAt))
            } else "لم يصل إطار بعد"

            MaterialTheme(colorScheme = darkColorScheme(
                primary = accent,
                background = bg,
                surface = panel,
                onSurface = Color.White
            )) {
                Surface(Modifier.fillMaxSize(), color = bg) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            "15 INDEPENDENT ENGINES • OVERLAP GUARD",
                            color = accent,
                            fontSize = 25.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "15 INDEPENDENT ENGINES  •  REGIME-FIRST ROUTER  •  M1",
                            color = Color.LightGray,
                            fontSize = 10.sp
                        )
                        Text(
                            "خمسة عشر محركاً مستقلاً؛ يصنّف النظام حالة السوق أولاً ثم يفعّل محركاً واحداً فقط دون تصويت أو دمج.",
                            color = Color.White,
                            fontSize = 12.sp
                        )

                        Card(
                            colors = CardDefaults.cardColors(containerColor = panel),
                            shape = RoundedCornerShape(18.dp)
                        ) {
                            Column(
                                Modifier.fillMaxWidth().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(9.dp)
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("LIVE M1 SETUP", color = accent, fontSize = 12.sp)
                                    Text(
                                        if (state.active && fresh) "● LIVE" else "○ OFFLINE",
                                        color = if (state.active && fresh) Color(0xFF32D69A) else Color(0xFFFFC56B),
                                        fontSize = 11.sp
                                    )
                                }
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        signalText,
                                        color = signalColor,
                                        fontSize = 36.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(state.score.toString() + "/100", color = Color.White, fontSize = 25.sp)
                                        Text("درجة جودة الإعداد وليست احتمال ربح", color = Color.LightGray, fontSize = 9.sp)
                                    }
                                }
                                Text(
                                    state.pattern.ifBlank { "لا يوجد إعداد مكتمل" },
                                    color = accent,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    state.entryTimingTitle,
                                    color = if (state.entryTimingTitle.startsWith("تحليل M1 يعمل")) Color(0xFF32D69A) else Color(0xFFFFC56B),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    state.entryTimingDetail,
                                    color = Color.LightGray,
                                    fontSize = 10.sp
                                )
                                Text("حالة السوق: " + state.mouthState, color = Color.White, fontSize = 13.sp)
                                Text("حارس منع التكرار والتعارض: " + state.guardStatus, color = accent, fontSize = 11.sp)
                                Text("التدقيق التاريخي: " + state.overlapAuditSummary, color = Color.LightGray, fontSize = 10.sp)
                                Text("الشموع المكتشفة: " + state.detectedCandleCount + " • المكتملة: " + state.candleCount, color = Color.LightGray, fontSize = 11.sp)
                                Text("ساعة Quotex: " + state.platformClockText, color = Color.White, fontSize = 12.sp)
                                Text("مزامنة الساعة: " + state.clockSyncStatus, color = accent, fontSize = 11.sp)
                                Text("آخر تحديث: " + updateText, color = Color.LightGray, fontSize = 10.sp)
                                Surface(
                                    color = Color(0xFF0D1520),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text(
                                        state.reason,
                                        Modifier.fillMaxWidth().padding(11.dp),
                                        color = Color(0xFFD9E2EC),
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(
                                Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Text("المحركات الخمسة عشر مع منع التداخل", color = accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                Text("1. Trend Following + Pullback", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Text("EMA20/EMA50 Pullback • Break-Retest • Pause Continuation", color = Color.LightGray, fontSize = 9.sp)
                                Text("2. Support & Resistance Rejection", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Text("Swing/Eq Levels • Role Reversal • Range Edge Rejection", color = Color.LightGray, fontSize = 9.sp)
                                Text("3. False Breakout / Liquidity Sweep", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Text("Swing Failure • Equal High/Low Sweep • Two-Bar Confirmation", color = Color.LightGray, fontSize = 9.sp)
                                Text("4. Bollinger Bands Squeeze", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Text("Squeeze Release • Retest • Bandwidth Expansion", color = Color.LightGray, fontSize = 9.sp)
                                Text("5. Multi-Timeframe Analysis", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Text("M1 Entry • Derived M5/M15 Alignment • Pullback/Retest", color = Color.LightGray, fontSize = 9.sp)
                                Text("6. Range Mean Reversion", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Text("Lower/Upper Edge • Failed Range Break • Midline Reversion", color = Color.LightGray, fontSize = 9.sp)
                                Text("7. Momentum Breakout", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Text("Range Expansion • Break-Retest • 3-Bar Impulse • Pause Continuation", color = Color.LightGray, fontSize = 9.sp)
                                Text("8. RSI Divergence Reversal", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Text("Regular Bull/Bear • Hidden Bull/Bear Divergence", color = Color.LightGray, fontSize = 9.sp)
                                Text("9. Stochastic Oscillator Reversal", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Text("%K/%D Cross • Oversold Recovery • Overbought Roll-Down", color = Color.LightGray, fontSize = 9.sp)
                                Text("10. MACD Momentum Shift", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Text("Signal Cross • Zero Cross • Histogram Turn/Continuation", color = Color.LightGray, fontSize = 9.sp)
                                Text("11. Ichimoku Cloud Structure", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Text("Kumo Breakout/Retest • Tenkan-Kijun Cross • Kijun Reclaim", color = Color.LightGray, fontSize = 9.sp)
                                Text("12. Parabolic SAR Trend Flip", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Text("Bull/Bear Flip • SAR Retest", color = Color.LightGray, fontSize = 9.sp)
                                Text("13. Donchian Channel Breakout", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Text("Upper/Lower Channel Break • Retest; moderate impulse only", color = Color.LightGray, fontSize = 9.sp)
                                Text("14. Keltner Channel Breakout", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Text("ATR Channel Expansion • Upper/Lower Channel Retest", color = Color.LightGray, fontSize = 9.sp)
                                Text("15. Heikin-Ashi Trend Transition", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Text("Color Flip • Doji Break • Three-Bar Alignment", color = Color.LightGray, fontSize = 9.sp)
                                Text("التوجيه حصري: محرك واحد فقط يملك الفرصة على الشمعة المغلقة. المجموعات: انعكاس / اختراق / اتجاه. لا تصويت ولا دمج ولا انتقال احتياطي عند WAIT.", color = Color.LightGray, fontSize = 10.sp)
                                Text("حارس التداخل: " + state.guardStatus, color = accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Text("التدقيق التاريخي لتداخل المحركات منفصل عن التحليل اللحظي، ولا يشغّل كل المحركات على شمعة السوق الحالية.", color = Color.LightGray, fontSize = 9.sp)
                            }
                        }

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(
                                Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("وضع الانتقاء", color = accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    "يُصنّف السوق أولاً ثم يُشغّل محرك واحد فقط. إذا أعاد المحرك WAIT فلا تتم تجربة محرك بديل. الأوضاع تغيّر الحد الأدنى للجودة فقط.",
                                    color = Color.LightGray,
                                    fontSize = 11.sp
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf(SignalMode.ACTIVE, SignalMode.BALANCED, SignalMode.SELECTIVE).forEach { option ->
                                        val selected = mode == option
                                        OutlinedButton(
                                            onClick = {
                                                mode = option
                                                SignalStateStore.setMode(context, option)
                                            },
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(10.dp),
                                            colors = ButtonDefaults.outlinedButtonColors(
                                                contentColor = if (selected) accent else Color.White
                                            )
                                        ) {
                                            Text(
                                                option.label + "\n" + option.minimumScore,
                                                fontSize = 10.sp,
                                                lineHeight = 13.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(
                                Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("مزامنة ساعة Quotex مع UTC", color = accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text("أؤكد أن منطقة زمن Quotex مضبوطة على UTC", color = Color.White, fontSize = 12.sp)
                                        Text("غيّرها من Profile > Time zone داخل Quotex أولاً.", color = Color.LightGray, fontSize = 10.sp)
                                    }
                                    Switch(
                                        checked = utcConfirmed,
                                        onCheckedChange = {
                                            utcConfirmed = it
                                            SignalStateStore.setQuotexUtcConfirmed(context, it)
                                        }
                                    )
                                }
                                Text(
                                    "التطبيق يقرأ HH:mm:ss وعداد شمعة M1 من الشاشة، ويتحقق من توافقهما في قراءتين متتاليتين. إذا غابت القراءة أو تعارضت، يمنع عرض توقيت دخول.",
                                    color = Color.LightGray,
                                    fontSize = 10.sp
                                )
                            }
                        }

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(
                                Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Text("معايرة منطقة مخطط Quotex", color = accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                Text("الإعداد الافتراضي مضبوط على مخطط Quotex الأفقي. اجعل الإطار يشمل الشموع وذيولها فقط، واستبعد القوائم وأزرار التداول.", color = Color.LightGray, fontSize = 11.sp)
                                Text("الحد الأفقي الأيسر: " + chartLeft.toInt() + "%", color = Color.White, fontSize = 11.sp)
                                Slider(
                                    value = chartLeft,
                                    onValueChange = {
                                        chartLeft = it.coerceAtMost(chartRight - 40f)
                                        ChartRegionStore.saveHorizontal(context, chartLeft / 100f, chartRight / 100f)
                                    },
                                    valueRange = 0f..30f
                                )
                                Text("الحد الأفقي الأيمن: " + chartRight.toInt() + "%", color = Color.White, fontSize = 11.sp)
                                Slider(
                                    value = chartRight,
                                    onValueChange = {
                                        chartRight = it.coerceAtLeast(chartLeft + 40f)
                                        ChartRegionStore.saveHorizontal(context, chartLeft / 100f, chartRight / 100f)
                                    },
                                    valueRange = 40f..100f
                                )
                                Text("الحد الرأسي العلوي: " + chartTop.toInt() + "%", color = Color.White, fontSize = 11.sp)
                                Slider(
                                    value = chartTop,
                                    onValueChange = {
                                        chartTop = it.coerceAtMost(chartBottom - 20f)
                                        ChartRegionStore.saveVertical(context, chartTop / 100f, chartBottom / 100f)
                                    },
                                    valueRange = 5f..65f
                                )
                                Text("الحد الرأسي السفلي: " + chartBottom.toInt() + "%", color = Color.White, fontSize = 11.sp)
                                Slider(
                                    value = chartBottom,
                                    onValueChange = {
                                        chartBottom = it.coerceAtLeast(chartTop + 20f)
                                        ChartRegionStore.saveVertical(context, chartTop / 100f, chartBottom / 100f)
                                    },
                                    valueRange = 40f..98f
                                )
                            }
                        }

                        Button(
                            onClick = { requestCapture() },
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = accent),
                            shape = RoundedCornerShape(13.dp)
                        ) {
                            Text("بدء تحليل شاشة Quotex", color = Color(0xFF07131B), fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = {
                                startService(Intent(this@MainActivity, ChartCaptureService::class.java).apply {
                                    action = ChartCaptureService.ACTION_STOP
                                })
                            },
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Text("إيقاف التحليل")
                        }

                        Spacer(Modifier.height(4.dp))
                        Text(
                            "طريقة الاستخدام: افتح Quotex على مخطط شموع M1، أظهر 31 شمعة مرئية على الأقل (30 مغلقة + الحالية)؛ يلزم 75 شمعة M1 مغلقة لتفعيل محرك MTF، اضبط منطقة الرسم، ثم ابدأ مشاركة الشاشة واسمح بالنافذة العائمة.",
                            color = Color.LightGray,
                            fontSize = 11.sp
                        )
                        Text(
                            "تنبيه تقني: التطبيق يقدّر OHLC من ألوان وبكسلات الشاشة ولا يتصل ببيانات Quotex الداخلية. أي خطأ في لون الشموع أو منطقة الرسم قد يغيّر الحساب. لا توجد إشارة مضمونة.",
                            color = Color(0xFFFFC56B),
                            fontSize = 10.sp
                        )
                    }
                }
            }
        }
    }

    private fun requestCapture() {
        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + packageName)
            )
            startActivity(intent)
            Toast.makeText(this, "اسمح بالظهور فوق التطبيقات ثم اضغط بدء التحليل مرة أخرى.", Toast.LENGTH_LONG).show()
            return
        }
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        captureLauncher.launch(manager.createScreenCaptureIntent())
    }
}

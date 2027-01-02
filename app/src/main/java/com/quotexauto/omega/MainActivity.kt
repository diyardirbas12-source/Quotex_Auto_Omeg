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
                val serviceIntent = Intent(this, AlligatorCaptureService::class.java).apply {
                    action = AlligatorCaptureService.ACTION_START
                    putExtra(AlligatorCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                    putExtra(AlligatorCaptureService.EXTRA_DATA, result.data)
                }
                ContextCompat.startForegroundService(this, serviceIntent)
                Toast.makeText(this, "بدأ تحليل شاشة Quotex", Toast.LENGTH_SHORT).show()
            } else {
                AlligatorStateStore.reset(this, "لم توافق على مشاركة الشاشة؛ لم يبدأ التحليل.")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            val context = LocalContext.current
            var state by remember { mutableStateOf(AlligatorStateStore.read(context)) }
            var mode by remember { mutableStateOf(state.mode) }
            var chartTop by remember { mutableFloatStateOf(ChartRegionStore.read(context).topPercent * 100f) }
            var chartBottom by remember { mutableFloatStateOf(ChartRegionStore.read(context).bottomPercent * 100f) }

            LaunchedEffect(Unit) {
                while (true) {
                    state = AlligatorStateStore.read(context)
                    mode = state.mode
                    delay(600L)
                }
            }

            val bg = Color(0xFF080D14)
            val panel = Color(0xFF141F2C)
            val accent = Color(0xFF39D5BD)
            val signalColor = when (state.direction) {
                AlligatorDirection.CALL -> Color(0xFF32D69A)
                AlligatorDirection.PUT -> Color(0xFFFF6978)
                AlligatorDirection.WAIT -> Color(0xFFFFC56B)
            }
            val signalText = when (state.direction) {
                AlligatorDirection.CALL -> "CALL  ↑"
                AlligatorDirection.PUT -> "PUT  ↓"
                AlligatorDirection.WAIT -> "WAIT"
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
                            "ALLIGATOR QUOTEX",
                            color = accent,
                            fontSize = 25.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "WILLIAMS ALLIGATOR ONLY  •  M1  •  LOCAL SCREEN ANALYSIS",
                            color = Color.LightGray,
                            fontSize = 10.sp
                        )
                        Text(
                            "تطبيق مستقل عن Q-ENGINE السابق. لا توجد داخله استراتيجيات أخرى أو تصويت بين مؤشرات.",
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
                                Text("حالة التمساح: " + state.mouthState, color = Color.White, fontSize = 13.sp)
                                Text("الشموع المرئية: " + state.candleCount, color = Color.LightGray, fontSize = 11.sp)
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
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("قوة الانتقاء", color = accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    "النمط النشط يوازن عدد الفرص وجودتها. تغيير الحساسية لا يلغي شروط ترتيب خطوط التمساح أو تأكيد الشمعة.",
                                    color = Color.LightGray,
                                    fontSize = 11.sp
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf(AlligatorMode.FREQUENT, AlligatorMode.BALANCED, AlligatorMode.STRICT).forEach { option ->
                                        val selected = mode == option
                                        OutlinedButton(
                                            onClick = {
                                                mode = option
                                                AlligatorStateStore.setMode(context, option)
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
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Text("معايرة منطقة مخطط Quotex", color = accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                Text("عدّل الحدين الرأسيين حتى تشمل المنطقة الشموع فقط، دون شريط الأدوات أو أزرار التداول.", color = Color.LightGray, fontSize = 11.sp)
                                Text("بداية المنطقة: " + chartTop.toInt() + "%", color = Color.White, fontSize = 11.sp)
                                Slider(
                                    value = chartTop,
                                    onValueChange = {
                                        chartTop = it.coerceAtMost(chartBottom - 20f)
                                        ChartRegionStore.saveVertical(context, chartTop / 100f, chartBottom / 100f)
                                    },
                                    valueRange = 5f..60f
                                )
                                Text("نهاية المنطقة: " + chartBottom.toInt() + "%", color = Color.White, fontSize = 11.sp)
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
                                startService(Intent(this@MainActivity, AlligatorCaptureService::class.java).apply {
                                    action = AlligatorCaptureService.ACTION_STOP
                                })
                            },
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Text("إيقاف التحليل")
                        }

                        Spacer(Modifier.height(4.dp))
                        Text(
                            "طريقة الاستخدام: افتح Quotex، اختر مخطط الشموع M1، أظهر 37 شمعة أو أكثر، ثم ابدأ مشاركة الشاشة. امنح صلاحية النافذة العائمة ليظهر CALL/PUT فوق Quotex.",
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

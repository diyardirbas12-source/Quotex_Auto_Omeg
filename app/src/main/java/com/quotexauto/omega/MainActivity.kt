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
            var overlayAllowed by remember { mutableStateOf(Settings.canDrawOverlays(this@MainActivity)) }

            LaunchedEffect(Unit) {
                while (true) {
                    snapshot = VisionStateStore.read(this@MainActivity)
                    overlayAllowed = Settings.canDrawOverlays(this@MainActivity)
                    delay(700L)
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

            MaterialTheme(colorScheme = darkColorScheme(primary = accent, background = background, surface = panel)) {
                Surface(Modifier.fillMaxSize(), color = background) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(13.dp)
                    ) {
                        Text("Q-LENS  |  QUOTEX VISION", color = accent, fontSize = 23.sp)
                        Text("LIVE SCREEN ANALYZER • RSI / EMA / MACD", color = Color.LightGray, fontSize = 10.sp)

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(
                                Modifier.fillMaxWidth().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("CURRENT ANALYSIS", color = accent, fontSize = 11.sp)
                                Text(snapshot.signal, color = signalColor, fontSize = 36.sp)
                                Text(snapshot.reason, color = Color.White, fontSize = 13.sp)
                                Text(
                                    "الشموع المكتشفة: " + snapshot.detectedCandles +
                                        " | المغلقة المستخدمة: " + snapshot.closedCandles,
                                    color = Color.LightGray,
                                    fontSize = 12.sp
                                )
                                Text(snapshot.status, color = Color(0xFFB8C6D8), fontSize = 11.sp)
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
                                        " | الدقة: " + snapshot.frameWidth + "×" + snapshot.frameHeight,
                                    color = Color.LightGray,
                                    fontSize = 12.sp
                                )
                                Text(
                                    "المنطقة المكتشفة: " + snapshot.roi,
                                    color = Color.LightGray,
                                    fontSize = 12.sp
                                )
                                Text(
                                    "بكسلات الأحمر/الأخضر: " + snapshot.colorPixels +
                                        " | أعمدة نشطة: " + snapshot.candidateColumns +
                                        " | مجموعات مرشحة: " + snapshot.candidateGroups,
                                    color = Color.LightGray,
                                    fontSize = 12.sp
                                )
                            }
                        }

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(
                                Modifier.fillMaxWidth().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Text("INDICATORS — AUTOMATIC", color = accent, fontSize = 11.sp)
                                Text("RSI(14): " + snapshot.rsi, color = Color.White, fontSize = 15.sp)
                                Text(snapshot.ema, color = Color.White, fontSize = 15.sp)
                                Text(snapshot.macd, color = Color.White, fontSize = 15.sp)
                                Text("لا تظهر UP أو DOWN إلا عند توفر 40 شمعة مغلقة وتوافق الشروط الثلاثة.", color = Color.LightGray, fontSize = 10.sp)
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
                                Text("يجب السماح بمشاركة الشاشة في كل جلسة جديدة.", color = Color.LightGray, fontSize = 11.sp)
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
                            onClick = { snapshot = VisionStateStore.read(this@MainActivity) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("REFRESH STATUS")
                        }

                        Spacer(Modifier.height(3.dp))
                        Text(
                            "الإعداد: افتح Quotex على مخطط الدقيقة، ثم ابدأ الالتقاط. عند ظهور اختيار Android، اختر نافذة Quotex فقط إن كان هذا الخيار متاحاً. سيحاول المحلل تحديد مساحة الرسم تلقائياً واستبعاد شريط التداول.",
                            color = Color(0xFFFFC56B),
                            fontSize = 11.sp
                        )
                        Text(
                            "المعالجة محلية. لا يحتاج التطبيق إلى تسجيل دخول أو API، ولا ينفذ صفقات. المؤشرات تقديرية لأنها تُحسب من مواضع البكسلات وليس من بيانات OHLC الأصلية.",
                            color = Color.LightGray,
                            fontSize = 10.sp
                        )
                    }
                }
            }
        }
    }
}

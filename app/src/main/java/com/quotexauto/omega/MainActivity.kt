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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val capturePermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            val serviceIntent = Intent(this, LiveAnalyzerService::class.java).apply {
                action = LiveAnalyzerService.ACTION_START
                putExtra(LiveAnalyzerService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(LiveAnalyzerService.EXTRA_RESULT_DATA, data)
            }
            ContextCompat.startForegroundService(this, serviceIntent)
        } else {
            LiveStateStore.setRunning(this, false, "لم توافق على مشاركة الشاشة؛ لم يبدأ التحليل.")
        }
    }

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        val metrics = resources.displayMetrics
        val defaultRoi = if (metrics.widthPixels > metrics.heightPixels) 0.76f else 0.96f

        setContent {
            var state by remember { mutableStateOf(LiveStateStore.read(this@MainActivity)) }
            var roiRight by remember {
                mutableFloatStateOf(LiveStateStore.getRoiRight(this@MainActivity, defaultRoi))
            }

            LaunchedEffect(Unit) {
                while (true) {
                    state = LiveStateStore.read(this@MainActivity)
                    delay(800L)
                }
            }

            val background = Color(0xFF090E16)
            val panel = Color(0xFF151F2D)
            val accent = Color(0xFF35D0BA)
            val signalColor = when (state.signal) {
                "CALL" -> Color(0xFF48D69A)
                "PUT" -> Color(0xFFFF6B64)
                else -> Color(0xFFFFC56B)
            }

            MaterialTheme(colorScheme = darkColorScheme(primary = accent, background = background, surface = panel)) {
                Surface(Modifier.fillMaxSize(), color = background) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(13.dp)
                    ) {
                        Text("Q-ENGINE LIVE", color = accent, fontSize = 26.sp)
                        Text("CONTINUOUS SCREEN ANALYZER  ·  QUOTEX", color = Color.LightGray, fontSize = 11.sp)
                        Text("SINGLE LIVE ENGINE  ·  THRESHOLD 62/100", color = accent, fontSize = 12.sp)

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(
                                Modifier.fillMaxWidth().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(if (state.running) "LIVE ANALYSIS" else "ANALYZER OFF", color = accent, fontSize = 12.sp)
                                    Text(if (state.locked) "LOCKED" else "SCANNING", color = if (state.locked) accent else Color.LightGray, fontSize = 11.sp)
                                }
                                Text(state.signal, color = signalColor, fontSize = 34.sp)
                                Text("ENGINE STRENGTH: " + state.score + "/100  ·  REQUIRED: 62", color = Color.White, fontSize = 13.sp)
                                Text("ENGINE: " + state.engineName, color = Color.White, fontSize = 15.sp)
                                Text("MARKET STATE: " + state.regime, color = Color.LightGray, fontSize = 12.sp)
                                Text(
                                    "Candles: " + state.candleCount +
                                        "   ·   Visual quality: " + (state.quality * 100).toInt() + "%",
                                    color = Color.LightGray,
                                    fontSize = 11.sp
                                )
                                if (state.locked) {
                                    Text(
                                        "الوقت المتبقي في الدقيقة الحالية: 00:" +
                                            state.remainingSeconds.coerceIn(0, 59).toString().padStart(2, '0'),
                                        color = Color(0xFFFFC56B),
                                        fontSize = 14.sp
                                    )
                                }
                                Text(state.reason, color = Color(0xFFCAD4E1), fontSize = 12.sp)
                            }
                        }

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(
                                Modifier.fillMaxWidth().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Text("CHART REGION", color = accent, fontSize = 12.sp)
                                Text(
                                    "نهاية منطقة الشارت أفقياً: " + (roiRight * 100).toInt() + "%",
                                    color = Color.White,
                                    fontSize = 13.sp
                                )
                                Slider(
                                    value = roiRight,
                                    onValueChange = {
                                        roiRight = it
                                        LiveStateStore.setRoiRight(this@MainActivity, it)
                                    },
                                    valueRange = 0.60f..0.99f
                                )
                                Text(
                                    "اضبط المنطقة لتشمل الشموع فقط وتستبعد أزرار التداول والقوائم.",
                                    color = Color.LightGray,
                                    fontSize = 11.sp
                                )
                            }
                        }

                        Button(
                            onClick = { requestAndStartCapture() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (state.running) "Restart screen analysis" else "Start live screen analysis")
                        }

                        OutlinedButton(
                            onClick = { stopLiveAnalysis() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Stop analysis and floating window")
                        }

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(
                                Modifier.fillMaxWidth().padding(15.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text("ONE CONTINUOUS ANALYZER", color = accent, fontSize = 12.sp)
                                Text(
                                    "يحلل اتجاه السعر والزخم وبنية القمم والقيعان والتذبذب ورفض المستويات ضمن محرك واحد متصل.",
                                    color = Color.White,
                                    fontSize = 12.sp
                                )
                                Text(
                                    "تُعرض الإشارة بعد تجاوز عتبة 62/100 وثباتها في قراءتين متتاليتين. بعد تثبيتها لا تتبدل خلال الدقيقة الحالية.",
                                    color = Color.LightGray,
                                    fontSize = 11.sp
                                )
                                Text(
                                    "62/100 درجة تقييم فني وليست نسبة ربح أو ضماناً للنتيجة.",
                                    color = Color(0xFFFFC56B),
                                    fontSize = 11.sp
                                )
                            }
                        }

                        Spacer(Modifier.height(2.dp))
                        Text(
                            "Android requires your approval for every screen-capture session. The app analyzes screen pixels and displays alerts; it does not log in to Quotex or place trades.",
                            color = Color.LightGray,
                            fontSize = 11.sp
                        )
                        Text("ROI: " + state.roi, color = Color.Gray, fontSize = 10.sp)
                    }
                }
            }
        }
    }

    private fun requestAndStartCapture() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
            LiveStateStore.setRunning(this, false, "امنح إذن الظهور فوق التطبيقات ثم اضغط بدء التحليل مرة أخرى.")
            return
        }
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        capturePermission.launch(manager.createScreenCaptureIntent())
    }

    private fun stopLiveAnalysis() {
        stopService(Intent(this, LiveAnalyzerService::class.java))
        LiveStateStore.setRunning(this, false, "تم إيقاف التحليل بطلب المستخدم.")
    }
}

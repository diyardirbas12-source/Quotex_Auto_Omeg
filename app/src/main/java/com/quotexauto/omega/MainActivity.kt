package com.quotexauto.omega
import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        setContent {
            var signal by remember { mutableStateOf(SignalStore.load(this)) }
            val bg = Color(0xFF090D14); val panel = Color(0xFF151D2B); val accent = Color(0xFF35D0BA)
            MaterialTheme(colorScheme = darkColorScheme(primary = accent, background = bg, surface = panel)) {
                Surface(Modifier.fillMaxSize(), color = bg) {
                    Column(Modifier.fillMaxSize().padding(22.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        Text("QUOTEX AUTO Ω", fontSize = 25.sp, color = accent)
                        Text("TELEGRAM SIGNAL MONITOR", color = Color.LightGray, fontSize = 11.sp)
                        Card(colors = CardDefaults.cardColors(containerColor = panel), shape = RoundedCornerShape(18.dp)) {
                            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("LATEST SIGNAL", color = accent, fontSize = 12.sp)
                                Text(signal?.pair ?: "Waiting for a signal", fontSize = 23.sp, color = Color.White)
                                Text("TIMEFRAME: ${signal?.timeframe ?: "—"}     ${signal?.direction ?: "—"}", color = Color.LightGray)
                                Text("ENTRY: ${signal?.entryTime ?: "—"}", color = Color.White)
                                Text("Reminder: 10 seconds before entry", color = Color.LightGray, fontSize = 12.sp)
                            }
                        }
                        Card(colors = CardDefaults.cardColors(containerColor = panel), shape = RoundedCornerShape(18.dp)) {
                            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("DEFAULT STAKE", color = accent, fontSize = 12.sp)
                                Text("\$1.00 USD", fontSize = 26.sp, color = Color.White)
                                Text("Display setting only — no trade is placed.", color = Color.LightGray, fontSize = 12.sp)
                            }
                        }
                        Button(onClick = { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }, modifier = Modifier.fillMaxWidth()) {
                            Text("Enable Telegram access")
                        }
                        OutlinedButton(onClick = { signal = SignalStore.load(this@MainActivity) }, modifier = Modifier.fillMaxWidth()) {
                            Text("Refresh latest signal")
                        }
                        Spacer(Modifier.weight(1f))
                        Text("Signal alerts only. No Quotex login or automatic trading.", color = Color(0xFFFFC56B), fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

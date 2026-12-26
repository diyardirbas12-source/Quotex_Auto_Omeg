package com.quotexauto.omega

import android.Manifest
import android.app.AlarmManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.time.ZoneId

class MainActivity : ComponentActivity() {
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            var signal by remember { mutableStateOf(SignalStore.load(this@MainActivity)) }
            var accepted by remember { mutableIntStateOf(SignalStore.acceptedCount(this@MainActivity)) }
            var rejected by remember { mutableIntStateOf(SignalStore.rejectedCount(this@MainActivity)) }
            var duplicates by remember { mutableIntStateOf(SignalStore.duplicateCount(this@MainActivity)) }
            var status by remember { mutableStateOf(SignalStore.lastStatus(this@MainActivity)) }
            var hasTelegramAccess by remember { mutableStateOf(hasNotificationListenerAccess()) }
            var hasOverlayAccess by remember { mutableStateOf(Settings.canDrawOverlays(this@MainActivity)) }
            var overlayEnabled by remember { mutableStateOf(SignalStore.isOverlayEnabled(this@MainActivity)) }
            var exactAlarms by remember { mutableStateOf(canScheduleExactAlarms()) }
            var now by remember { mutableLongStateOf(System.currentTimeMillis()) }

            LaunchedEffect(Unit) {
                while (true) {
                    signal = SignalStore.load(this@MainActivity)
                    accepted = SignalStore.acceptedCount(this@MainActivity)
                    rejected = SignalStore.rejectedCount(this@MainActivity)
                    duplicates = SignalStore.duplicateCount(this@MainActivity)
                    status = SignalStore.lastStatus(this@MainActivity)
                    hasTelegramAccess = hasNotificationListenerAccess()
                    hasOverlayAccess = Settings.canDrawOverlays(this@MainActivity)
                    overlayEnabled = SignalStore.isOverlayEnabled(this@MainActivity)
                    exactAlarms = canScheduleExactAlarms()
                    now = System.currentTimeMillis()
                    delay(1_000L)
                }
            }

            val background = Color(0xFF090D14)
            val panel = Color(0xFF151D2B)
            val accent = Color(0xFF35D0BA)
            val current = signal
            val remaining = (current?.entryEpochMillis ?: 0L) - now
            val countdown = when {
                current == null -> "—"
                remaining > 0L -> {
                    val seconds = (remaining + 999L) / 1_000L
                    "%02d:%02d".format(seconds / 60L, seconds % 60L)
                }
                else -> "Entry time reached"
            }

            MaterialTheme(colorScheme = darkColorScheme(primary = accent, background = background, surface = panel)) {
                Surface(Modifier.fillMaxSize(), color = background) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text("QUOTEX AUTO Ω", fontSize = 25.sp, color = accent)
                        Text("TELEGRAM BOT SIGNAL MONITOR", color = Color.LightGray, fontSize = 11.sp)
                        Text("Source locked to @EyadTraderBot", color = accent, fontSize = 13.sp)

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                Text("LATEST SIGNAL", color = accent, fontSize = 12.sp)
                                Text(current?.pair ?: "Waiting for a bot signal", fontSize = 24.sp, color = Color.White)
                                Text(
                                    text = "${current?.timeframe ?: "—"}     ·     ${current?.direction ?: "—"}",
                                    color = if (current?.direction == "CALL") Color(0xFF49D59A) else if (current?.direction == "PUT") Color(0xFFFF7777) else Color.LightGray,
                                    fontSize = 17.sp
                                )
                                Text("ENTRY: ${current?.entryTime ?: "—"}", color = Color.White, fontSize = 15.sp)\n                                if (current?.payout != null) Text("PAYOUT: ${current.payout}", color = Color.LightGray, fontSize = 13.sp)
                                Text("COUNTDOWN: $countdown", color = Color(0xFFFFC56B), fontSize = 17.sp)
                                Text("SOURCE: ${current?.source ?: "@EyadTraderBot"}", color = Color.LightGray, fontSize = 11.sp)
                                if (current != null && current.rawText.isNotBlank()) {
                                    Text("BOT MESSAGE", color = accent, fontSize = 10.sp)
                                    Text(current.rawText, color = Color.LightGray, fontSize = 12.sp)
                                }
                            }
                        }

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("RECEIVER DIAGNOSTICS", color = accent, fontSize = 12.sp)
                                Text("Accepted: $accepted     Ignored: $rejected     Duplicates: $duplicates", color = Color.White, fontSize = 13.sp)
                                Text(status, color = Color.LightGray, fontSize = 12.sp)
                                Text("Device time zone: ${ZoneId.systemDefault().id}", color = Color.LightGray, fontSize = 11.sp)
                            }
                        }

                        Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("REQUIRED ACCESS", color = accent, fontSize = 12.sp)
                                Text("Telegram notification access: ${if (hasTelegramAccess) "ON" else "OFF"}", color = if (hasTelegramAccess) accent else Color(0xFFFFC56B))
                                Text("Floating window permission: ${if (hasOverlayAccess) "ON" else "OFF"}", color = if (hasOverlayAccess) accent else Color(0xFFFFC56B))
                                Text("Exact alarms: ${if (exactAlarms) "ON" else "OFF / fallback"}", color = if (exactAlarms) accent else Color(0xFFFFC56B))
                            }
                        }

                        Button(
                            onClick = { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (hasTelegramAccess) "Manage Telegram notification access" else "Enable Telegram notification access")
                        }

                        Button(
                            onClick = {
                                if (!Settings.canDrawOverlays(this@MainActivity)) {
                                    val intent = Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:$packageName")
                                    )
                                    startActivity(intent)
                                } else {
                                    val action = if (SignalStore.isOverlayEnabled(this@MainActivity)) {
                                        FloatingSignalService.ACTION_HIDE
                                    } else {
                                        FloatingSignalService.ACTION_SHOW
                                    }
                                    ContextCompat.startForegroundService(this@MainActivity, Intent(this@MainActivity, FloatingSignalService::class.java).setAction(action))
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (!hasOverlayAccess) "Grant floating window permission" else if (overlayEnabled) "Hide floating signal panel" else "Show floating panel over Quotex")
                        }

                        OutlinedButton(
                            onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    startActivity(
                                        Intent(
                                            Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                            Uri.parse("package:$packageName")
                                        )
                                    )
                                } else {
                                    SignalStore.setStatus(this@MainActivity, "Exact alarms are available on this Android version")
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Exact alarm settings")
                        }

                        OutlinedButton(
                            onClick = {
                                signal = SignalStore.load(this@MainActivity)
                                status = SignalStore.lastStatus(this@MainActivity)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Refresh signal data")
                        }

                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Alerts only. No Quotex login, no automatic orders, and no claim that a signal will be profitable.",
                            color = Color(0xFFFFC56B),
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
    }

    private fun hasNotificationListenerAccess(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, "enabled_notification_listeners").orEmpty()
        return enabled.split(":").any {
            ComponentName.unflattenFromString(it)?.packageName == packageName
        }
    }

    private fun canScheduleExactAlarms(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val alarm = getSystemService(ALARM_SERVICE) as AlarmManager
        return alarm.canScheduleExactAlarms()
    }
}

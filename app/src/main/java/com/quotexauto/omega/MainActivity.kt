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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import java.time.ZoneId

private val Ink = Color(0xFF09111D)
private val Panel = Color(0xFF142235)
private val PanelRaised = Color(0xFF1A2B40)
private val Mint = Color(0xFF39D6B0)
private val Blue = Color(0xFF73A8FF)
private val Gold = Color(0xFFFFC66D)
private val Muted = Color(0xFF9AACC1)
private val Border = Color(0xFF263B52)
private val Red = Color(0xFFFF7E87)

class MainActivity : ComponentActivity() {
    private val askNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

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

            val current = signal
            val remaining = (current?.entryEpochMillis ?: 0L) - now
            val countdown = when {
                current == null -> "—"
                remaining > 0L -> {
                    val seconds = (remaining + 999L) / 1_000L
                    "%02d:%02d".format(seconds / 60L, seconds % 60L)
                }
                else -> "00:00"
            }
            val directionColor = when (current?.direction) {
                "CALL" -> Mint
                "PUT" -> Red
                else -> Muted
            }

            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Mint,
                    secondary = Blue,
                    background = Ink,
                    surface = Panel,
                    onBackground = Color.White,
                    onSurface = Color.White,
                    surfaceVariant = PanelRaised,
                    onSurfaceVariant = Muted
                )
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Surface(modifier = Modifier.fillMaxSize(), color = Ink) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color(0xFF0B1726), Ink, Color(0xFF080E17))
                                    )
                                )
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 18.dp, vertical = 20.dp),
                            verticalArrangement = Arrangement.spacedBy(17.dp)
                        ) {
                            Header()

                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                SectionHeading(
                                    title = "الإشارة الأخيرة",
                                    subtitle = "تحديث تلقائي من إشعارات البوت"
                                )
                                SignalCard(
                                    pair = current?.pair ?: "بانتظار الإشارة",
                                    timeframe = current?.timeframe ?: "—",
                                    direction = current?.direction ?: "—",
                                    entryTime = current?.entryTime ?: "—",
                                    payout = current?.payout,
                                    source = current?.source ?: "@EyadTraderBot",
                                    rawText = current?.rawText.orEmpty(),
                                    countdown = countdown,
                                    directionColor = directionColor,
                                    hasSignal = current != null
                                )
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                SectionHeading(
                                    title = "إحصاءات الاستقبال",
                                    subtitle = "عدادات محلية محفوظة على الجهاز"
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                                ) {
                                    MetricCard("مقبولة", accepted.toString(), Mint, Modifier.weight(1f))
                                    MetricCard("مستبعدة", rejected.toString(), Gold, Modifier.weight(1f))
                                    MetricCard("مكررة", duplicates.toString(), Blue, Modifier.weight(1f))
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                SectionHeading(
                                    title = "حالة التطبيق",
                                    subtitle = "الأذونات اللازمة لعمل التنبيهات"
                                )
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(22.dp),
                                    colors = CardDefaults.cardColors(containerColor = Panel),
                                    border = BorderStroke(1.dp, Border)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(15.dp)
                                    ) {
                                        AccessRow(
                                            title = "قراءة إشعارات تيليجرام",
                                            detail = "استقبال الرسائل من @EyadTraderBot",
                                            enabled = hasTelegramAccess
                                        )
                                        AccessRow(
                                            title = "النافذة العائمة",
                                            detail = if (overlayEnabled) "لوحة الإشارة مفعّلة" else "عرض الإشارة فوق Quotex",
                                            enabled = hasOverlayAccess
                                        )
                                        AccessRow(
                                            title = "التنبيه في الموعد المحدد",
                                            detail = "قد يتأخر التنبيه عند تعطيل المنبهات الدقيقة",
                                            enabled = exactAlarms
                                        )
                                        Spacer(Modifier.height(1.dp))
                                        Text(
                                            "آخر حالة: $status",
                                            color = Muted,
                                            fontSize = 12.sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            "المنطقة الزمنية: ${ZoneId.systemDefault().id}",
                                            color = Muted,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                SectionHeading(
                                    title = "التحكم السريع",
                                    subtitle = "كل المعالجة تتم محلياً على الهاتف"
                                )
                                Button(
                                    onClick = {
                                        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                                    },
                                    modifier = Modifier.fillMaxWidth().height(54.dp),
                                    shape = RoundedCornerShape(17.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Mint,
                                        contentColor = Ink
                                    )
                                ) {
                                    Icon(Icons.Outlined.Notifications, contentDescription = null)
                                    Spacer(Modifier.size(9.dp))
                                    Text(
                                        if (hasTelegramAccess) "إدارة صلاحية إشعارات تيليجرام"
                                        else "تفعيل قراءة إشعارات تيليجرام",
                                        fontWeight = FontWeight.Bold
                                    )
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
                                            ContextCompat.startForegroundService(
                                                this@MainActivity,
                                                Intent(this@MainActivity, FloatingSignalService::class.java)
                                                    .setAction(action)
                                            )
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth().height(54.dp),
                                    shape = RoundedCornerShape(17.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = PanelRaised,
                                        contentColor = Color.White
                                    )
                                ) {
                                    Icon(Icons.Outlined.Visibility, contentDescription = null)
                                    Spacer(Modifier.size(9.dp))
                                    Text(
                                        when {
                                            !hasOverlayAccess -> "منح صلاحية النافذة العائمة"
                                            overlayEnabled -> "إخفاء لوحة الإشارة العائمة"
                                            else -> "إظهار اللوحة فوق Quotex"
                                        },
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                                ) {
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
                                                SignalStore.setStatus(
                                                    this@MainActivity,
                                                    "Exact alarms are available on this Android version"
                                                )
                                            }
                                        },
                                        modifier = Modifier.weight(1f).height(50.dp),
                                        shape = RoundedCornerShape(15.dp),
                                        border = BorderStroke(1.dp, Border)
                                    ) {
                                        Icon(Icons.Outlined.AccessTime, contentDescription = null)
                                        Spacer(Modifier.size(6.dp))
                                        Text("إعدادات التنبيه", fontSize = 12.sp)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            signal = SignalStore.load(this@MainActivity)
                                            status = SignalStore.lastStatus(this@MainActivity)
                                        },
                                        modifier = Modifier.weight(1f).height(50.dp),
                                        shape = RoundedCornerShape(15.dp),
                                        border = BorderStroke(1.dp, Border)
                                    ) {
                                        Icon(Icons.Outlined.Refresh, contentDescription = null)
                                        Spacer(Modifier.size(6.dp))
                                        Text("تحديث البيانات", fontSize = 12.sp)
                                    }
                                }
                            }

                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(18.dp),
                                colors = CardDefaults.cardColors(containerColor = Color(0xFF241F1A)),
                                border = BorderStroke(1.dp, Color(0xFF5B4930))
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(Icons.Outlined.Warning, contentDescription = null, tint = Gold)
                                    Text(
                                        "هذا التطبيق يستقبل إشارات البوت ويعرضها فقط. لا يسجّل الدخول إلى Quotex ولا ينفّذ الصفقات، ولا يضمن ربح الإشارة.",
                                        color = Color(0xFFE7D4B6),
                                        fontSize = 12.sp,
                                        lineHeight = 19.sp
                                    )
                                }
                            }

                            Text(
                                "QUOTEX AUTO Ω  •  مجاني بالكامل  •  معالجة محلية",
                                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                                color = Muted,
                                fontSize = 10.sp,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
    }

    private fun hasNotificationListenerAccess(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver,
            "enabled_notification_listeners"
        ).orEmpty()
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

@Composable
private fun Header() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(49.dp)
                    .background(
                        Brush.linearGradient(listOf(Mint, Blue)),
                        RoundedCornerShape(16.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Outlined.ShowChart,
                    contentDescription = null,
                    tint = Ink,
                    modifier = Modifier.size(28.dp)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "QUOTEX AUTO Ω",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Text("مساعد استقبال الإشارات", color = Muted, fontSize = 12.sp)
            }
        }
        Surface(
            color = Color(0xFF14372F),
            shape = CircleShape,
            border = BorderStroke(1.dp, Color(0xFF276B5A))
        ) {
            Text(
                "مجاني",
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                color = Mint,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun SectionHeading(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(subtitle, color = Muted, fontSize = 11.sp)
    }
}

@Composable
private fun SignalCard(
    pair: String,
    timeframe: String,
    direction: String,
    entryTime: String,
    payout: String?,
    source: String,
    rawText: String,
    countdown: String,
    directionColor: Color,
    hasSignal: Boolean
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(25.dp),
        colors = CardDefaults.cardColors(containerColor = Panel),
        border = BorderStroke(1.dp, Border)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFF1A3445), Panel, Color(0xFF142235))
                    )
                )
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(15.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("زوج التداول", color = Muted, fontSize = 11.sp)
                    Text(
                        pair,
                        color = Color.White,
                        fontSize = if (hasSignal) 25.sp else 18.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
                Surface(
                    color = directionColor.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(13.dp),
                    border = BorderStroke(1.dp, directionColor.copy(alpha = 0.45f))
                ) {
                    Text(
                        when (direction) {
                            "CALL" -> "صعود  •  CALL"
                            "PUT" -> "هبوط  •  PUT"
                            else -> "بانتظار"
                        },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        color = directionColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                SignalInfoTile("الإطار", timeframe, Modifier.weight(1f))
                SignalInfoTile("وقت الدخول", entryTime, Modifier.weight(1f))
                if (payout != null) SignalInfoTile("العائد", payout, Modifier.weight(1f))
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = Color(0xFF0C1927),
                shape = RoundedCornerShape(18.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 15.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("العد التنازلي", color = Muted, fontSize = 11.sp)
                        Text(
                            countdown,
                            color = Gold,
                            fontSize = 27.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Icon(
                        Icons.Outlined.AccessTime,
                        contentDescription = null,
                        tint = Gold,
                        modifier = Modifier.size(29.dp)
                    )
                }
            }

            Text("المصدر: $source", color = Muted, fontSize = 11.sp)
            if (hasSignal && rawText.isNotBlank()) {
                Text("نص الرسالة", color = Blue, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(
                    rawText,
                    color = Color(0xFFD0DCE9),
                    fontSize = 11.sp,
                    lineHeight = 17.sp,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Text(
                    "افتح محادثة البوت في تيليجرام وفعّل معاينة الرسائل لاستقبال الإشارات هنا.",
                    color = Muted,
                    fontSize = 11.sp,
                    lineHeight = 17.sp
                )
            }
        }
    }
}

@Composable
private fun SignalInfoTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = PanelRaised,
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(label, color = Muted, fontSize = 10.sp)
            Text(
                value,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MetricCard(
    label: String,
    value: String,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(17.dp),
        colors = CardDefaults.cardColors(containerColor = Panel),
        border = BorderStroke(1.dp, Border)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .background(tint, CircleShape)
            )
            Text(
                value,
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Text(label, color = Muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun AccessRow(title: String, detail: String, enabled: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        Icon(
            if (enabled) Icons.Outlined.CheckCircle else Icons.Outlined.Warning,
            contentDescription = null,
            tint = if (enabled) Mint else Gold,
            modifier = Modifier.size(23.dp)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(detail, color = Muted, fontSize = 10.sp)
        }
        Text(
            if (enabled) "مفعّل" else "مطلوب",
            color = if (enabled) Mint else Gold,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

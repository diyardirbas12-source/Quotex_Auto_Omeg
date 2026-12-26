package com.quotexauto.omega

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Locale

class AdvancedStatsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var journal by remember { mutableStateOf(PaperSignalJournal.readSummary(this@AdvancedStatsActivity)) }
            var vision by remember { mutableStateOf(VisionStateStore.read(this@AdvancedStatsActivity)) }
            var pairInput by remember { mutableStateOf(PaperSignalJournal.activePair(this@AdvancedStatsActivity).takeUnless { it == "غير محدد" } ?: "") }
            var message by remember { mutableStateOf("كل إشارة جديدة ستُسجل تحت الزوج المختار هنا.") }

            LaunchedEffect(Unit) {
                while (true) {
                    journal = PaperSignalJournal.readSummary(this@AdvancedStatsActivity)
                    vision = VisionStateStore.read(this@AdvancedStatsActivity)
                    delay(1_000L)
                }
            }

            val bg = Color(0xFF080D14)
            val panel = Color(0xFF151E2B)
            val accent = Color(0xFF39D5BD)
            val decisive = journal.wins + journal.losses
            val winRate = if (decisive > 0) String.format(Locale.US, "%.1f%%", journal.wins * 100.0 / decisive) else "—"
            val errorRate = if (decisive > 0) String.format(Locale.US, "%.1f%%", journal.losses * 100.0 / decisive) else "—"
            val clockOffset = String.format(Locale.US, "%+d ms", vision.clockOffsetMillis)

            MaterialTheme(colorScheme = darkColorScheme(primary = accent, background = bg, surface = panel)) {
                Surface(Modifier.fillMaxSize(), color = bg) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Q-LENS 4.0 • PERFORMANCE CENTER", color = accent, fontSize = 21.sp)
                        Text("إحصاءات محلية من سجل الإشارات الورقية المحسومة، وليست نتائج تنفيذ حقيقية لدى الوسيط.", color = Color.LightGray, fontSize = 11.sp)

                        StatsCard("PAIR LABEL • تسمية الزوج الحالي") {
                            Text("الزوج النشط الآن: " + journal.activePair, color = Color.White, fontSize = 15.sp)
                            OutlinedTextField(
                                value = pairInput,
                                onValueChange = { pairInput = it },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("اسم الزوج") },
                                placeholder = { Text("EUR/USD أو EUR/USD OTC") },
                                singleLine = true
                            )
                            Button(
                                onClick = {
                                    try {
                                        val saved = PaperSignalJournal.setActivePair(this@AdvancedStatsActivity, pairInput)
                                        pairInput = saved
                                        message = "تم حفظ الزوج: $saved. سيُستخدم مع الإشارات الجديدة فقط."
                                        journal = PaperSignalJournal.readSummary(this@AdvancedStatsActivity)
                                    } catch (e: IllegalArgumentException) {
                                        message = e.message ?: "اسم الزوج غير صالح."
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("حفظ الزوج النشط") }
                            Text(message, color = Color(0xFFFFC56B), fontSize = 11.sp)
                            Text("التطبيق لا يستطيع معرفة رمز الزوج من رسم الشاشة بصورة موثوقة؛ أدخل الرمز الظاهر في Quotex قبل بدء تسجيله.", color = Color.LightGray, fontSize = 10.sp)
                        }

                        StatsCard("LIVE CAPTURE • قياس وصول الإطار") {
                            MetricRow("آخر تأخر مقاس", if (vision.captureLatencySamples > 0) "${vision.captureLatencyLastMs} ms" else "—")
                            MetricRow("متوسط آخر 60 قراءة", if (vision.captureLatencySamples > 0) "${vision.captureLatencyAverageMs} ms" else "—")
                            MetricRow("أعلى تأخر في الجلسة", if (vision.captureLatencySamples > 0) "${vision.captureLatencyMaxMs} ms" else "—")
                            MetricRow("عينات التأخر", vision.captureLatencySamples.toString())
                            Text("القياس هو فرق توقيت Image.timestamp عن لحظة استلام الإطار؛ لا يساوي زمن استجابة Quotex ولا يثبت زمن التنفيذ.", color = Color.LightGray, fontSize = 10.sp)
                        }

                        StatsCard("CLOCK INTEGRITY • انحراف التوقيت") {
                            MetricRow("الانحراف عن مرجع بدء الجلسة", clockOffset)
                            Text(vision.clockStatus, color = Color.White, fontSize = 12.sp)
                            Text("هذه مقارنة بين ساعة Android والساعة الرتيبة منذ بدء الالتقاط. لا يوجد اتصال بساعة خادم Quotex، لذلك لا يمكن لهذا التطبيق إثبات فرق توقيت الوسيط.", color = Color(0xFFFFC56B), fontSize = 10.sp)
                        }

                        StatsCard("REAL PAPER JOURNAL • الأداء المحسوم") {
                            MetricRow("الإشارات المسجلة", journal.total.toString())
                            MetricRow("المعلّقة", journal.pending.toString())
                            MetricRow("المحسومة", journal.resolved.toString())
                            MetricRow("النتائج الصحيحة", journal.wins.toString())
                            MetricRow("الإشارات الخاطئة", journal.losses.toString())
                            MetricRow("التعادلات", journal.draws.toString())
                            MetricRow("نسبة النجاح الفعلية داخل السجل الورقي", winRate)
                            MetricRow("نسبة الخطأ داخل السجل الورقي", errorRate)
                            Text("النسب أعلاه محسوبة من WIN وLOSS المسجلتين فقط، وتستثني التعادل والمعلّق. لا تُعرض نسبة قبل وجود نتائج حاسمة.", color = Color.LightGray, fontSize = 10.sp)
                        }

                        StatsCard("PAIR PERFORMANCE • الأداء لكل زوج") {
                            if (journal.pairRows.isEmpty()) {
                                Text("لا توجد نتائج محسومة مرتبطة بزوج بعد. اختر الزوج أولاً ثم اترك الإشارات الجديدة تُحسم.", color = Color.LightGray, fontSize = 12.sp)
                            } else {
                                journal.pairRows.forEach { Text(it, color = Color.White, fontSize = 12.sp) }
                            }
                        }

                        StatsCard("STRATEGY COMPARISON • مقارنة الاستراتيجيات") {
                            if (journal.strategyRows.isEmpty()) {
                                Text("لم تُسجل نتائج كافية للمقارنة بعد.", color = Color.LightGray, fontSize = 12.sp)
                            } else {
                                journal.strategyRows.forEach { Text(it, color = Color.White, fontSize = 12.sp) }
                            }
                            Text("تُقارن الاستراتيجيات التي ظهرت فعلياً في السجل. إذا كان المحرك يصدر اسماً واحداً فقط، فلن يخترع التطبيق نتائج لاستراتيجيات غير منفذة.", color = Color.LightGray, fontSize = 10.sp)
                        }

                        StatsCard("CUMULATIVE PERFORMANCE • منحنى الأداء") {
                            Text("آخر ${journal.performancePoints.size} نتيجة حاسمة • تراكم WIN (+1) وLOSS (−1)", color = Color.LightGray, fontSize = 11.sp)
                            Canvas(Modifier.fillMaxWidth().height(150.dp)) {
                                val points = journal.performancePoints
                                val left = 10.dp.toPx()
                                val right = size.width - 10.dp.toPx()
                                val top = 12.dp.toPx()
                                val bottom = size.height - 12.dp.toPx()
                                if (points.isEmpty()) {
                                    drawLine(Color(0xFF35465A), Offset(left, (top + bottom) / 2f), Offset(right, (top + bottom) / 2f), strokeWidth = 1.dp.toPx())
                                } else {
                                    val minValue = minOf(0f, points.minOrNull() ?: 0f)
                                    val maxValue = maxOf(0f, points.maxOrNull() ?: 0f)
                                    val range = (maxValue - minValue).coerceAtLeast(1f)
                                    fun yFor(value: Float): Float = bottom - ((value - minValue) / range) * (bottom - top)
                                    val zeroY = yFor(0f)
                                    drawLine(Color(0xFF35465A), Offset(left, zeroY), Offset(right, zeroY), strokeWidth = 1.dp.toPx())
                                    if (points.size == 1) {
                                        drawCircle(accent, radius = 4.dp.toPx(), center = Offset((left + right) / 2f, yFor(points[0])))
                                    } else {
                                        val path = Path()
                                        points.forEachIndexed { index, value ->
                                            val x = left + (right - left) * index / (points.size - 1).toFloat()
                                            val y = yFor(value)
                                            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                                        }
                                        drawPath(path, accent, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
                                    }
                                }
                            }
                            MetricRow("صافي التراكم الحالي", journal.performancePoints.lastOrNull()?.let { String.format(Locale.US, "%+.0f", it) } ?: "—")
                            Text("هذا منحنى عدد النتائج الصحيحة مطروحاً منه الخاطئة. لا يمثل ربحاً مالياً أو عائداً بعد احتساب payout.", color = Color.LightGray, fontSize = 10.sp)
                        }

                        StatsCard("LATEST SIGNALS • آخر الإشارات") {
                            if (journal.recentRows.isEmpty()) {
                                Text("لا توجد إشارات محفوظة.", color = Color.LightGray, fontSize = 12.sp)
                            } else {
                                journal.recentRows.forEach { Text(it, color = Color.White, fontSize = 11.sp) }
                            }
                        }

                        Spacer(Modifier.height(4.dp))
                        Text("تُحسم النتائج من تغيرات الشموع المرئية على الشاشة وبقيم نسبية، وليست من بيانات OHLC أو تسوية رسمية من Quotex. اختبر على حساب تجريبي.", color = Color(0xFFFFC56B), fontSize = 10.sp)
                    }
                }
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun StatsCard(title: String, content: @androidx.compose.runtime.Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF151E2B))) {
        Column(
            Modifier.fillMaxWidth().padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = {
                Text(title, color = Color(0xFF39D5BD), fontSize = 11.sp)
                content()
            }
        )
    }
}

@androidx.compose.runtime.Composable
private fun MetricRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Color.LightGray, fontSize = 11.sp)
        Text(value, color = Color.White, fontSize = 12.sp)
    }
}

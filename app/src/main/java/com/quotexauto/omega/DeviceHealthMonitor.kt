package com.quotexauto.omega

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager

data class DeviceHealthSnapshot(
    val heapUsedMb: Int,
    val heapMaxMb: Int,
    val heapUsePercent: Int,
    val availableSystemRamMb: Int,
    val thermalStatus: Int,
    val shouldThrottle: Boolean,
    val recommendedFrameIntervalMs: Long,
    val displayText: String
)

/** Lightweight periodic health sampling with adaptive frame cadence for mid-range Android devices. */
object DeviceHealthMonitor {
    fun assess(
        heapUsedBytes: Long,
        heapMaxBytes: Long,
        availableSystemRamBytes: Long,
        thermalStatus: Int
    ): DeviceHealthSnapshot {
        val safeMax = heapMaxBytes.coerceAtLeast(1L)
        val usage = (heapUsedBytes.coerceAtLeast(0L) * 100.0 / safeMax)
            .toInt().coerceIn(0, 100)
        val lowRam = availableSystemRamBytes in 0L until 700L * 1024L * 1024L
        val hot = thermalStatus >= 3
        val throttle = usage >= 82 || lowRam || hot
        val interval = if (throttle) 700L else 300L
        val thermalLabel = when (thermalStatus) {
            0 -> "طبيعي"
            1 -> "خفيف"
            2 -> "متوسط"
            3 -> "مرتفع"
            4 -> "شديد"
            5 -> "حرج"
            6 -> "إيقاف"
            else -> "غير متاح"
        }
        val text = "Heap " + mb(heapUsedBytes) + "/" + mb(heapMaxBytes) + " MB (" +
            usage + "%)؛ RAM متاحة " + mb(availableSystemRamBytes) +
            " MB؛ حرارة " + thermalLabel + if (throttle) "؛ تقليل معدل الإطارات" else "؛ الأداء طبيعي"
        return DeviceHealthSnapshot(
            mb(heapUsedBytes), mb(heapMaxBytes), usage, mb(availableSystemRamBytes),
            thermalStatus, throttle, interval, text
        )
    }

    fun sample(context: Context): DeviceHealthSnapshot {
        val runtime = Runtime.getRuntime()
        val used = runtime.totalMemory() - runtime.freeMemory()
        val manager = context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(memory)
        val thermal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val power = context.applicationContext.getSystemService(Context.POWER_SERVICE) as PowerManager
            power.currentThermalStatus
        } else -1
        return assess(used, runtime.maxMemory(), memory.availMem, thermal)
    }

    private fun mb(bytes: Long): Int =
        (bytes.coerceAtLeast(0L) / (1024L * 1024L)).toInt()
}

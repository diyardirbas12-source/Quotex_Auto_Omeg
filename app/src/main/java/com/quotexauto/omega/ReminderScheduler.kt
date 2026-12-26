package com.quotexauto.omega

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

object ReminderScheduler {
    private const val LEAD_TIME_MILLIS = 5_000L

    fun schedule(context: Context, signal: Signal) {
        val reminderAt = signal.entryEpochMillis - LEAD_TIME_MILLIS
        if (reminderAt <= System.currentTimeMillis()) {
            SignalStore.setStatus(context, "Signal saved, but it arrived too late for the 5-second reminder")
            return
        }

        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra("pair", signal.pair)
            putExtra("time", signal.entryTime)
            putExtra("timeframe", signal.timeframe)
            putExtra("direction", signal.direction)
            putExtra("entryEpoch", signal.entryEpochMillis)
        }
        val pending = PendingIntent.getBroadcast(
            context,
            signal.id.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarm.canScheduleExactAlarms()) {
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminderAt, pending)
            SignalStore.setStatus(context, "Signal accepted. Exact alarm access is off; Android will use an inexact reminder.")
        } else {
            alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminderAt, pending)
            SignalStore.setStatus(context, "Signal accepted. 5-second reminder scheduled.")
        }
    }
}

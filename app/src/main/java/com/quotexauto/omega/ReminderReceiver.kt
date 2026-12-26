package com.quotexauto.omega

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            SignalStore.setStatus(context, "Reminder time reached, but notification permission is disabled")
            return
        }

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "signal_reminders_v2"
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                channelId,
                "Telegram signal entry reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Sound and vibration five seconds before the bot's entry time"
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 250, 150, 450)
                setSound(
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
            }
            manager.createNotificationChannel(channel)
        }

        val pair = intent.getStringExtra("pair") ?: "Unknown pair"
        val time = intent.getStringExtra("time") ?: "--:--"
        val timeframe = intent.getStringExtra("timeframe") ?: "M1"
        val direction = intent.getStringExtra("direction") ?: "—"

        val openApp = PendingIntent.getActivity(
            context,
            5001,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("ENTRY IN 5 SECONDS")
            .setContentText("$pair · $timeframe · $direction · $time")
            .setStyle(NotificationCompat.BigTextStyle().bigText("$pair\n$timeframe · $direction\nEntry: $time"))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE)
            .setAutoCancel(true)
            .setContentIntent(openApp)
            .build()

        manager.notify((pair + time + direction).hashCode(), notification)
        SignalStore.setStatus(context, "Reminder delivered for $pair · $direction")
        context.sendBroadcast(Intent(FloatingSignalService.ACTION_SIGNAL_UPDATED).setPackage(context.packageName))
    }
}

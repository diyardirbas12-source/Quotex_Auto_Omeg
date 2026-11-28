package com.quotexauto.omega
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = "signal_reminders"
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(channel, "Signal reminders", NotificationManager.IMPORTANCE_HIGH))
        val pair = intent.getStringExtra("pair") ?: "Unknown pair"
        val time = intent.getStringExtra("time") ?: "--:--"
        val direction = intent.getStringExtra("direction") ?: "—"
        val n = NotificationCompat.Builder(context, channel)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Signal reminder — 10 seconds")
            .setContentText("$pair · $direction · entry $time")
            .setPriority(NotificationCompat.PRIORITY_HIGH).setAutoCancel(true).build()
        manager.notify((pair + time + direction).hashCode(), n)
    }
}

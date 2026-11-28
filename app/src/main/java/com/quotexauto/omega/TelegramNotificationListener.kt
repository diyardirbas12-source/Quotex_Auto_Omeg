package com.quotexauto.omega
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
class TelegramNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!sbn.packageName.lowercase().contains("telegram")) return
        val e = sbn.notification.extras
        val title = e.getCharSequence("android.title")?.toString().orEmpty()
        val text = e.getCharSequence("android.text")?.toString().orEmpty()
        val big = e.getCharSequence("android.bigText")?.toString().orEmpty()
        val lines = e.getCharSequenceArray("android.textLines")?.joinToString("\n").orEmpty()
        val combined = listOf(title, text, big, lines).filter { it.isNotBlank() }.distinct().joinToString("\n")
        val signal = SignalParser.parse(combined) ?: return
        SignalStore.save(this, signal)
        ReminderScheduler.schedule(this, signal)
    }
}

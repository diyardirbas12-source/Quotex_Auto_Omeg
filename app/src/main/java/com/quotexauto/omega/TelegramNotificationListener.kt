package com.quotexauto.omega

import android.app.Notification
import android.content.Intent
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class TelegramNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val sourcePackage = sbn.packageName.lowercase()
        if (!sourcePackage.contains("telegram")) return

        val extras = sbn.notification.extras
        val sourceFields = listOf(
            extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            extras.getCharSequence("android.title.big")?.toString(),
            extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString(),
            extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString(),
            extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString()
        ).filterNotNull().filter { it.isNotBlank() }.distinct()
        val sourceMetadata = sourceFields.joinToString(" | ")

        val bodyFields = listOf(
            extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString("\n")
        ).filterNotNull().filter { it.isNotBlank() }.distinct()
        val messageText = bodyFields.joinToString("\n")
        if (messageText.isBlank()) return

        if (!SignalParser.isTargetBot(sourceMetadata)) {
            if (Regex("\\b(CALL|PUT|UP|DOWN)\\b", RegexOption.IGNORE_CASE).containsMatchIn(messageText)) {
                SignalStore.recordRejected(this, "Ignored Telegram source: $sourceMetadata (expected @EyadTraderBot)")
            }
            return
        }

        val signal = SignalParser.parse(messageText, "@EyadTraderBot") 
        if (signal == null) {
            SignalStore.recordRejected(this, "Bot message received, but pair, direction, or entry time could not be parsed")
            return
        }

        if (signal.entryEpochMillis <= System.currentTimeMillis() + 5_000L) {
            SignalStore.recordRejected(this, "Late signal ignored: less than 5 seconds remain before entry")
            return
        }

        if (!SignalStore.saveIfNew(this, signal)) return
        ReminderScheduler.schedule(this, signal)
        sendBroadcast(Intent(FloatingSignalService.ACTION_SIGNAL_UPDATED).setPackage(this.packageName))
    }
}

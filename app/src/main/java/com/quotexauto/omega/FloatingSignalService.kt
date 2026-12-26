package com.quotexauto.omega

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

class FloatingSignalService : Service() {
    companion object {
        const val ACTION_SHOW = "com.quotexauto.omega.SHOW_FLOATING_SIGNAL"
        const val ACTION_HIDE = "com.quotexauto.omega.HIDE_FLOATING_SIGNAL"
        const val ACTION_SIGNAL_UPDATED = "com.quotexauto.omega.SIGNAL_UPDATED"
    }

    private val handler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var panel: LinearLayout? = null
    private var detailText: TextView? = null
    private var countdownText: TextView? = null
    private var params: WindowManager.LayoutParams? = null
    private var entryEpochMillis: Long = 0L

    private val ticker = object : Runnable {
        override fun run() {
            updateCountdown()
            handler.postDelayed(this, 1_000L)
        }
    }

    private val signalReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            showLatestSignal()
        }
    }

    override fun onCreate() {
        super.onCreate()
        ContextCompat.registerReceiver(
            this,
            signalReceiver,
            android.content.IntentFilter(ACTION_SIGNAL_UPDATED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForegroundService()
        if (intent?.action == ACTION_HIDE) {
            removePanel()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        showLatestSignal()
        return START_STICKY
    }

    private fun startAsForegroundService() {
        val channelId = "floating_overlay_status"
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    channelId,
                    "Floating signal panel",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Keeps the user-enabled Quotex signal panel available over other apps"
                    setShowBadge(false)
                }
            )
        }
        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("QUOTEX AUTO Ω is active")
            .setContentText("Floating bot signal countdown is running. No trades are placed.")
            .setCategory(Notification.CATEGORY_SERVICE)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        startForeground(901, notification)
    }

    private fun showLatestSignal() {
        if (!Settings.canDrawOverlays(this)) {
            SignalStore.setOverlayEnabled(this, false)
            stopSelf()
            return
        }
        val signal = SignalStore.load(this)
        if (signal == null) {
            SignalStore.setStatus(this, "Floating panel is on; waiting for a signal from @EyadTraderBot")
            return
        }
        entryEpochMillis = signal.entryEpochMillis
        if (panel == null) createPanel()

        detailText?.text = "${signal.pair}   ·   ${signal.timeframe}\n${signal.direction}   ·   ENTRY ${signal.entryTime}" + (signal.payout?.let { "\nPAYOUT $it" } ?: "")
        updateCountdown()
        if (panel?.parent == null) {
            try {
                val overlayView = panel ?: return
                val overlayParams = params ?: return
                windowManager?.addView(overlayView, overlayParams)
                SignalStore.setOverlayEnabled(this, true)
            } catch (_: Exception) {
                SignalStore.setOverlayEnabled(this, false)
                SignalStore.setStatus(this, "Could not display floating panel. Check overlay permission.")
                stopSelf()
                return
            }
        }
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    private fun createPanel() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 12, 16, 12)
            background = GradientDrawable().apply {
                setColor(Color.rgb(13, 22, 35))
                cornerRadius = 22f
                setStroke(2, Color.rgb(53, 208, 186))
            }
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = "QUOTEX SIGNAL"
            setTextColor(Color.rgb(53, 208, 186))
            textSize = 11f
        }
        val close = Button(this).apply {
            text = "×"
            textSize = 16f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener {
                removePanel()
                stopSelf()
            }
        }
        header.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(close, LinearLayout.LayoutParams(42, 42))
        root.addView(header)

        detailText = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 15f
            setPadding(0, 4, 0, 8)
        }
        root.addView(detailText)

        countdownText = TextView(this).apply {
            setTextColor(Color.rgb(255, 197, 107))
            textSize = 18f
            setPadding(0, 2, 0, 0)
        }
        root.addView(countdownText)
        panel = root

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = 14
            y = 110
        }
    }

    private fun updateCountdown() {
        val remaining = entryEpochMillis - System.currentTimeMillis()
        countdownText?.text = when {
            entryEpochMillis <= 0L -> "Waiting for entry time"
            remaining > 0L -> {
                val totalSeconds = (remaining + 999L) / 1_000L
                val minutes = totalSeconds / 60L
                val seconds = totalSeconds % 60L
                "ENTRY IN %02d:%02d".format(minutes, seconds)
            }
            else -> "ENTRY TIME REACHED"
        }
    }

    private fun removePanel() {
        handler.removeCallbacks(ticker)
        try {
            if (panel?.parent != null) windowManager?.removeView(panel)
        } catch (_: Exception) { }
        panel = null
        SignalStore.setOverlayEnabled(this, false)
    }

    override fun onDestroy() {
        removePanel()
        try {
            unregisterReceiver(signalReceiver)
        } catch (_: Exception) { }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

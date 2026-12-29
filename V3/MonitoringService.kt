package com.kamandar.app.monitor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.Log
import com.kamandar.app.MainActivity
import com.kamandar.app.R
import com.kamandar.app.data.SessionStore

class MonitoringService : Service() {
    companion object {
        const val ACTION_START = "com.kamandar.app.action.START_MONITOR"
        const val ACTION_STOP = "com.kamandar.app.action.STOP_MONITOR"
        const val ACTION_SNAPSHOT = "com.kamandar.app.action.METRICS_SNAPSHOT"
        const val ACTION_SESSION_ENDED = "com.kamandar.app.action.SESSION_ENDED"
        const val EXTRA_SESSION_ID = "session_id"
        const val EXTRA_END_STATUS = "end_status"
        const val EXTRA_SAMPLE_INTERVAL = "sample_interval"
        const val EXTRA_CPU = "cpu_pct"
        const val EXTRA_RAM = "ram_mb"
        const val EXTRA_TEMP = "battery_temp"
        const val EXTRA_THERMAL = "thermal_status"
        const val EXTRA_HEADROOM = "thermal_headroom"
        const val EXTRA_REFRESH = "refresh_hz"
        const val EXTRA_NETWORK = "network_type"
        private const val CHANNEL_ID = "kamandar_v3_session_monitor"
        private const val NOTIFICATION_ID = 3303
        private const val DEFAULT_SAMPLE_INTERVAL_MS = 3500L
    }

    private var sampleIntervalMs = DEFAULT_SAMPLE_INTERVAL_MS
    private var workerThread: HandlerThread? = null
    private var worker: Handler? = null
    private var sessionId: Long = -1L
    private var stopping = false
    private lateinit var store: SessionStore
    private lateinit var reader: DeviceMetricsReader

    private val sampleTask = object : Runnable {
        override fun run() {
            if (sessionId <= 0L || stopping) return
            try {
                val sample = reader.capture()
                store.recordSample(sessionId, sample)
                val update = Intent(ACTION_SNAPSHOT).setPackage(packageName).apply {
                    putExtra(EXTRA_SESSION_ID, sessionId)
                    putExtra(EXTRA_CPU, sample.cpuPercent ?: Double.NaN)
                    putExtra(EXTRA_RAM, sample.ramAvailableMb ?: Double.NaN)
                    putExtra(EXTRA_TEMP, sample.batteryTempC ?: Double.NaN)
                    putExtra(EXTRA_THERMAL, sample.thermalStatus)
                    putExtra(EXTRA_HEADROOM, sample.thermalHeadroom ?: Double.NaN)
                    putExtra(EXTRA_REFRESH, sample.displayRefreshHz ?: Double.NaN)
                    putExtra(EXTRA_NETWORK, sample.networkType)
                }
                sendBroadcast(update)
            } catch (error: Exception) {
                Log.w("KamandarMonitor", "Metric sample failed", error)
                try { store.addEvent(sessionId, "SAMPLE_ERROR", error.javaClass.simpleName) } catch (_: Exception) {}
            }
            worker?.postDelayed(this, sampleIntervalMs)
        }
    }

    override fun onCreate() {
        super.onCreate()
        store = SessionStore(this)
        reader = DeviceMetricsReader(this)
        createNotificationChannel()
        workerThread = HandlerThread("KamandarV3Monitor").apply { start() }
        worker = Handler(workerThread!!.looper)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopMonitoring("COMPLETED")
                return START_NOT_STICKY
            }
            ACTION_START -> {
                sessionId = intent.getLongExtra(EXTRA_SESSION_ID, -1L)
                sampleIntervalMs = intent.getLongExtra(EXTRA_SAMPLE_INTERVAL, DEFAULT_SAMPLE_INTERVAL_MS)
                    .coerceIn(2000L, 10000L)
                if (sessionId <= 0L) {
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                stopping = false
                try {
                    promoteToForeground()
                    worker?.removeCallbacks(sampleTask)
                    worker?.post(sampleTask)
                    store.addEvent(sessionId, "MONITOR_STARTED", "Foreground notification service started")
                } catch (error: Exception) {
                    Log.e("KamandarMonitor", "Unable to start foreground monitor", error)
                    store.finishSession(sessionId, "START_FAILED")
                    stopSelf(startId)
                }
            }
        }
        // An explicitly user-started session is not resurrected invisibly after process death.
        return START_NOT_STICKY
    }

    private fun promoteToForeground() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "KAMANDAR session monitoring",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Visible status and stop control for a user-started game session monitor."
                setShowBadge(false)
            }
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val stopIntent = Intent(this, MonitoringService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(
            this, 3304, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this, 3305, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("KAMANDAR V3 · پایش فعال")
            .setContentText("جلسه در حال ثبت است؛ برای توقف از همین اعلان استفاده کن.")
            .setContentIntent(openPending)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, "توقف پایش", stopPending).build())
            .build()
    }

    private fun stopMonitoring(status: String) {
        if (stopping) return
        stopping = true
        worker?.removeCallbacks(sampleTask)
        if (sessionId > 0L) {
            try {
                store.addEvent(sessionId, "MONITOR_STOPPED", status)
                store.finishSession(sessionId, status)
                sendBroadcast(
                    Intent(ACTION_SESSION_ENDED).setPackage(packageName).apply {
                        putExtra(EXTRA_SESSION_ID, sessionId)
                        putExtra(EXTRA_END_STATUS, status)
                    }
                )
            } catch (error: Exception) {
                Log.w("KamandarMonitor", "Could not finish session", error)
            }
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        worker?.removeCallbacksAndMessages(null)
        workerThread?.quitSafely()
        if (!stopping && sessionId > 0L) {
            try {
                store.addEvent(sessionId, "MONITOR_INTERRUPTED", "Service ended unexpectedly")
                store.finishSession(sessionId, "INTERRUPTED")
            } catch (_: Exception) {}
        }
        try { store.close() } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

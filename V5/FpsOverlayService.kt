package com.kamandar.app.monitor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import com.kamandar.app.V5MainActivity
import com.kamandar.app.R
import java.io.File
import java.util.concurrent.TimeUnit

class FpsOverlayService : Service() {
    companion object {
        const val ACTION_START = "com.kamandar.app.v5.action.START_FPS_OVERLAY"
        const val ACTION_STOP = "com.kamandar.app.v5.action.STOP_FPS_OVERLAY"
        const val EXTRA_GAME_PACKAGE = "game_package"
        private const val CHANNEL_ID = "kamandar_v5_fps_overlay"
        private const val NOTIFICATION_ID = 5505
    }

    private var targetPackage = ""
    private var workerThread: HandlerThread? = null
    private var worker: Handler? = null
    private val main = Handler(android.os.Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var overlayText: TextView? = null
    private val reader = SurfaceFlingerFpsReader()
    private var enabledStats = false

    private val sampleTask = object : Runnable {
        override fun run() {
            if (targetPackage.isBlank()) return
            val packageName = targetPackage
            worker?.post {
                val output = runRootCommand("dumpsys SurfaceFlinger --timestats -dump")
                val reading = if (!output.first) {
                    FpsReading(null, output.second.ifBlank { "دسترسی روت در دسترس نیست" })
                } else {
                    reader.sample(output.second, packageName, android.os.SystemClock.elapsedRealtime())
                }
                main.post {
                    val message = if (reading.fps != null) {
                        "FPS  " + reading.fps + "\nKAMANDAR • زنده"
                    } else {
                        "FPS  --\n" + reading.status
                    }
                    overlayText?.text = message
                }
                worker?.postDelayed(this, 2500L)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        workerThread = HandlerThread("KamandarFpsReader").apply { start() }
        worker = Handler(workerThread!!.looper)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopOverlay()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                targetPackage = intent.getStringExtra(EXTRA_GAME_PACKAGE).orEmpty()
                if (targetPackage.isBlank() || !Settings.canDrawOverlays(this)) {
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                try {
                    promoteToForeground()
                    showOverlay()
                    worker?.removeCallbacks(sampleTask)
                    worker?.post {
                        val start = runRootCommand("dumpsys SurfaceFlinger --timestats -clear -enable")
                        enabledStats = start.first
                        reader.reset()
                        main.post {
                            overlayText?.text = if (enabledStats) "FPS  --\nدر حال اندازه‌گیری…" else "FPS  --\n" + start.second
                        }
                        if (enabledStats) main.postDelayed(sampleTask, 2500L)
                    }
                } catch (error: Exception) {
                    main.post { overlayText?.text = "FPS  --\nخطا در شروع پایش" }
                    stopSelf(startId)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun showOverlay() {
        if (overlayText != null) return
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        overlayText = TextView(this).apply {
            text = "FPS  --\nدر انتظار داده…"
            textSize = 12f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            gravity = Gravity.CENTER
            textDirection = TextView.TEXT_DIRECTION_RTL
            setPadding(dp(13), dp(9), dp(13), dp(9))
            background = GradientDrawable().apply {
                setColor(0xE8171921.toInt())
                cornerRadius = dp(15).toFloat()
                setStroke(dp(1), 0xFFEF354B.toInt())
            }
            elevation = dp(8).toFloat()
        }
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(12)
            y = dp(110)
        }
        windowManager?.addView(overlayText, params)
    }

    private fun promoteToForeground() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "نمایشگر شناور FPS", NotificationManager.IMPORTANCE_LOW)
            channel.description = "پایش فریم واقعی بازی با فرمان‌های تشخیصی SurfaceFlinger"
            channel.setShowBadge(false)
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val stopIntent = Intent(this, FpsOverlayService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(this, 5506, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val openIntent = Intent(this, V5MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(this, 5507, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID)
            else @Suppress("DEPRECATION") Notification.Builder(this)
        return builder.setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("KAMANDAR • نمایش FPS")
            .setContentText("پایش فریم بازی فعال است؛ برای توقف از همین اعلان استفاده کن.")
            .setContentIntent(openPending)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, "توقف نمایش FPS", stopPending).build())
            .build()
    }

    private fun stopOverlay() {
        worker?.removeCallbacks(sampleTask)
        if (enabledStats) worker?.post { runRootCommand("dumpsys SurfaceFlinger --timestats -disable") }
        enabledStats = false
        main.post {
            try { overlayText?.let { windowManager?.removeView(it) } } catch (_: Exception) {}
            overlayText = null
            windowManager = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun runRootCommand(command: String): Pair<Boolean, String> {
        val output = File(cacheDir, "v5_surfaceflinger_output.txt")
        return try {
            if (output.exists()) output.delete()
            val process = ProcessBuilder("su", "-c", command)
                .redirectErrorStream(true)
                .redirectOutput(output)
                .start()
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                false to "فرمان SurfaceFlinger پاسخ نداد"
            } else {
                val text = if (output.exists()) output.readText().take(400_000).trim() else ""
                (process.exitValue() == 0) to text.ifBlank { if (process.exitValue() == 0) "انجام شد" else "دسترسی روت یا آمار فریم در دسترس نیست" }
            }
        } catch (error: Exception) {
            false to ("روت در دسترس نیست: " + error.javaClass.simpleName)
        } finally {
            try { output.delete() } catch (_: Exception) {}
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        worker?.removeCallbacksAndMessages(null)
        if (enabledStats) {
            try { worker?.post { runRootCommand("dumpsys SurfaceFlinger --timestats -disable") } } catch (_: Exception) {}
        }
        try { overlayText?.let { windowManager?.removeView(it) } } catch (_: Exception) {}
        overlayText = null
        workerThread?.quitSafely()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

package com.kamandar.app

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.kamandar.app.data.ChartSample
import com.kamandar.app.data.MetricSample
import com.kamandar.app.data.SessionComparison
import com.kamandar.app.data.SessionStore
import com.kamandar.app.analytics.SessionStatistics
import com.kamandar.app.monitor.DeviceMetricsReader
import com.kamandar.app.monitor.MonitoringService
import com.kamandar.app.ui.CombatHudView
import com.kamandar.app.ui.SessionChartView
import java.net.InetSocketAddress
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class MainActivity : Activity() {
    private val bg = Color.rgb(8, 8, 10)
    private val panel = Color.rgb(19, 19, 23)
    private val panelAlt = Color.rgb(29, 29, 34)
    private val red = Color.rgb(239, 42, 59)
    private val redDeep = Color.rgb(111, 21, 33)
    private val white = Color.rgb(246, 246, 248)
    private val muted = Color.rgb(157, 157, 170)
    private val amber = Color.rgb(244, 185, 66)
    private val green = Color.rgb(56, 205, 122)

    private val handler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val monitorExecutor = Executors.newSingleThreadExecutor()
    private var activityResumed = false
    private var inAppSampleInFlight = false
    private lateinit var store: SessionStore
    private lateinit var metricsReader: DeviceMetricsReader
    private val prefs by lazy { getSharedPreferences("kamandar_v3", MODE_PRIVATE) }

    private var activeTab = 0
    private var selectedMode = "FOREGROUND"
    private var activeMode = ""
    private var activeSessionId: Long? = null
    private var pendingForegroundStart = false
    private var profile = "BALANCED"
    private var motion = CombatHudView.Motion.COMBAT
    private var gamePackage: String? = null
    private var gameLabel = "بازی انتخاب نشده"
    private var currentMetrics: MetricSample? = null
    private var lastNetworkType = "UNKNOWN"
    private var networkRunning = false

    private lateinit var page: LinearLayout
    private lateinit var navViews: List<TextView>
    private var hud: CombatHudView? = null
    private var sessionStatusText: TextView? = null
    private var startStopButton: Button? = null
    private var cpuValue: TextView? = null
    private var ramValue: TextView? = null
    private var tempValue: TextView? = null
    private var thermalValue: TextView? = null
    private var headroomValue: TextView? = null
    private var refreshValue: TextView? = null
    private var networkValue: TextView? = null
    private var selectedGameValue: TextView? = null

    private val inAppSampler = object : Runnable {
        override fun run() {
            if (!activityResumed || isFinishing || inAppSampleInFlight) return
            inAppSampleInFlight = true
            val id = activeSessionId
            val shouldRecord = id != null && activeMode == "APP"
            monitorExecutor.execute {
                val sample = try { metricsReader.capture() } catch (_: Exception) { null }
                if (sample != null && shouldRecord && id != null) {
                    try {
                        store.recordSample(id, sample)
                        checkNetworkChange(id, sample.networkType)
                    } catch (_: Exception) {}
                }
                runOnUiThread {
                    inAppSampleInFlight = false
                    if (!activityResumed || isFinishing) return@runOnUiThread
                    if (sample != null) {
                        currentMetrics = sample
                        renderMetricValues()
                    }
                    handler.postDelayed(this, intervalFor(profile))
                }
            }
        }
    }

    private val serviceReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == MonitoringService.ACTION_SESSION_ENDED) {
                val endedId = intent.getLongExtra(MonitoringService.EXTRA_SESSION_ID, -1L)
                if (endedId > 0L && activeSessionId == endedId) {
                    clearActiveSessionState()
                    runOnUiThread {
                        refreshSessionControls()
                        if (activeTab == 0) renderTab(0)
                    }
                }
                return
            }
            if (intent?.action != MonitoringService.ACTION_SNAPSHOT) return
            val sample = MetricSample(
                capturedAt = System.currentTimeMillis(),
                cpuPercent = intent.getDoubleExtra(MonitoringService.EXTRA_CPU, Double.NaN).takeIf { it.isFinite() },
                ramAvailableMb = intent.getDoubleExtra(MonitoringService.EXTRA_RAM, Double.NaN).takeIf { it.isFinite() },
                batteryTempC = intent.getDoubleExtra(MonitoringService.EXTRA_TEMP, Double.NaN).takeIf { it.isFinite() },
                thermalStatus = intent.getStringExtra(MonitoringService.EXTRA_THERMAL) ?: "UNKNOWN",
                thermalHeadroom = intent.getDoubleExtra(MonitoringService.EXTRA_HEADROOM, Double.NaN).takeIf { it.isFinite() },
                displayRefreshHz = intent.getDoubleExtra(MonitoringService.EXTRA_REFRESH, Double.NaN).takeIf { it.isFinite() },
                networkType = intent.getStringExtra(MonitoringService.EXTRA_NETWORK) ?: "UNKNOWN"
            )
            currentMetrics = sample
            renderMetricValues()
            activeSessionId?.let { checkNetworkChange(it, sample.networkType) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        window.decorView.systemUiVisibility = 0
        store = SessionStore(this)
        metricsReader = DeviceMetricsReader(this)

        selectedMode = prefs.getString("selected_mode", "FOREGROUND") ?: "FOREGROUND"
        profile = prefs.getString("profile", "BALANCED") ?: "BALANCED"
        gamePackage = prefs.getString("game_package", null)
        gameLabel = prefs.getString("game_label", "بازی انتخاب نشده") ?: "بازی انتخاب نشده"
        motion = when (prefs.getString("motion", "COMBAT")) {
            "STANDARD" -> CombatHudView.Motion.STANDARD
            "REDUCED" -> CombatHudView.Motion.REDUCED
            else -> CombatHudView.Motion.COMBAT
        }

        restoreSessionState(savedInstanceState != null)
        registerMetricReceiver()
        buildShell()
        renderTab(0)
    }

    private fun restoreSessionState(isRecreation: Boolean) {
        val storedId = prefs.getLong("active_session_id", -1L)
        val storedMode = prefs.getString("active_session_mode", "") ?: ""
        if (storedId <= 0L) {
            store.recoverInterruptedSessions()
            return
        }
        val savedStatus = store.getSessionStatus(storedId)
        if (savedStatus != "ACTIVE") {
            clearActiveSessionState()
            store.recoverInterruptedSessions()
            return
        }
        val foregroundRunning = isMonitoringServiceRunning()
        when {
            storedMode == "FOREGROUND" && foregroundRunning -> {
                activeSessionId = storedId
                activeMode = storedMode
            }
            storedMode == "APP" && isRecreation -> {
                activeSessionId = storedId
                activeMode = storedMode
            }
            else -> {
                store.finishSession(storedId, "INTERRUPTED")
                clearActiveSessionState()
                store.recoverInterruptedSessions()
            }
        }
    }

    private fun registerMetricReceiver() {
        val filter = IntentFilter().apply {
            addAction(MonitoringService.ACTION_SNAPSHOT)
            addAction(MonitoringService.ACTION_SESSION_ENDED)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(serviceReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(serviceReceiver, filter)
        }
    }

    override fun onResume() {
        super.onResume()
        activityResumed = true
        handler.removeCallbacks(inAppSampler)
        if (activeMode != "FOREGROUND") {
            handler.post(inAppSampler)
            activeSessionId?.let { if (activeMode == "APP") store.addEvent(it, "APP_RESUMED", "KAMANDAR returned to foreground") }
        }
        refreshSessionControls()
    }

    override fun onPause() {
        activityResumed = false
        if (activeMode == "APP") {
            handler.removeCallbacks(inAppSampler)
            activeSessionId?.let { store.addEvent(it, "APP_PAUSED", "Sampling paused while KAMANDAR was not visible") }
        }
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        try { unregisterReceiver(serviceReceiver) } catch (_: Exception) {}
        io.shutdownNow()
        monitorExecutor.shutdownNow()
        try { store.close() } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 3307 && pendingForegroundStart) {
            pendingForegroundStart = false
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                createAndStartSession("FOREGROUND")
            } else {
                Toast.makeText(this, "برای پایش حین بازی، اعلان دائمی و قابل مشاهده لازم است. حالت داخل برنامه همچنان قابل استفاده است.", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()
    private fun dpF(value: Float): Float = value * resources.displayMetrics.density

    private fun shape(color: Int, stroke: Int? = null, radius: Int = 16) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            if (stroke != null) setStroke(dp(1), stroke)
        }

    private fun text(value: String, size: Float, color: Int = white, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            includeFontPadding = false
            if (bold) typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        }

    private fun card(accent: Boolean = false) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(13), dp(14), dp(13))
        background = shape(panel, if (accent) redDeep else Color.rgb(48, 48, 55), 16)
    }

    private fun addAnimated(view: View, params: LinearLayout.LayoutParams? = null) {
        page.addView(view, params ?: LinearLayout.LayoutParams(-1, -2))
        if (motion != CombatHudView.Motion.REDUCED) {
            view.alpha = 0f
            view.translationY = dpF(12f)
            view.scaleX = 0.985f
            view.scaleY = 0.985f
            view.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                .setDuration(if (motion == CombatHudView.Motion.COMBAT) 280L else 180L)
                .withEndAction { view.setLayerType(View.LAYER_TYPE_NONE, null) }
                .start()
        }
    }

    private fun gap(parent: LinearLayout, px: Int = 10) {
        parent.addView(View(this), LinearLayout.LayoutParams(1, dp(px)))
    }

    private fun button(title: String, primary: Boolean = false, action: () -> Unit) =
        Button(this).apply {
            text = title
            isAllCaps = false
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = shape(if (primary) red else panelAlt, if (primary) null else redDeep, 13)
            minHeight = dp(45)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            stateListAnimator = null
            setOnClickListener {
                if (motion != CombatHudView.Motion.REDUCED) {
                    animate().scaleX(0.96f).scaleY(0.96f).setDuration(65L).withEndAction {
                        animate().scaleX(1f).scaleY(1f).setDuration(95L).start()
                    }.start()
                }
                action()
            }
        }

    private fun buildShell() {
        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(bg)
        }
        page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(10), dp(15), dp(18))
            setBackgroundColor(bg)
        }
        scroll.addView(page)
        scroll.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                view.setPadding(0, insets.getInsets(WindowInsets.Type.systemBars()).top, 0, 0)
            } else {
                @Suppress("DEPRECATION")
                view.setPadding(0, insets.systemWindowInsetTop, 0, 0)
            }
            insets
        }
        shell.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(3), dp(5), dp(3), dp(5))
            background = shape(Color.rgb(13, 13, 16), Color.rgb(49, 49, 56), 0)
        }
        val names = listOf("⌂\nخانه", "▣\nدستگاه", "◎\nشبکه", "▤\nجلسات", "⚙\nتنظیمات")
        navViews = names.mapIndexed { index, name ->
            text(name, 10f, muted, true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(2), dp(4), dp(2), dp(4))
                setOnClickListener { renderTab(index) }
                bottom.addView(this, LinearLayout.LayoutParams(0, dp(54), 1f))
            }
        }
        shell.addView(bottom, LinearLayout.LayoutParams(-1, dp(62)))
        setContentView(shell)
    }

    private fun renderTab(tab: Int) {
        activeTab = tab
        page.removeAllViews()
        navViews.forEachIndexed { index, item ->
            item.setTextColor(if (index == tab) red else muted)
            item.background = if (index == tab) shape(Color.rgb(42, 14, 21), redDeep, 10) else null
        }
        when (tab) {
            1 -> buildDevicePage()
            2 -> buildNetworkPage()
            3 -> buildSessionsPage()
            4 -> buildSettingsPage()
            else -> buildHomePage()
        }
    }

    private fun addHud() {
        val view = CombatHudView(this).apply { setMotion(motion) }
        hud = view
        addAnimated(view, LinearLayout.LayoutParams(-1, dp(126)))
    }

    private fun section(name: String) {
        addAnimated(text("///  $name", 11f, red, true).apply {
            setPadding(dp(2), dp(6), dp(2), dp(8))
        })
    }

    private fun buildHomePage() {
        addHud()
        gap(page, 10)

        val game = card(true)
        game.addView(text("GAME / TARGET", 10f, red, true))
        gap(game, 5)
        selectedGameValue = text(gameLabel, 17f, white, true)
        game.addView(selectedGameValue)
        gap(game, 8)
        val gameButtons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        gameButtons.addView(button("انتخاب بازی") { chooseGame() }, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(4) })
        gameButtons.addView(button("اجرای بازی", true) { launchGame() }, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginStart = dp(4) })
        game.addView(gameButtons)
        addAnimated(game)

        gap(page, 12)
        section("LIVE DEVICE TELEMETRY")
        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        cpuValue = metricCard(row1, "CPU LOAD", "—", "سیستم")
        ramValue = metricCard(row1, "RAM AVAILABLE", "—", "حافظه آزاد")
        tempValue = metricCard(row2, "BATTERY TEMP", "—", "دمای باتری")
        thermalValue = metricCard(row2, "THERMAL STATE", "—", "وضعیت حرارتی")
        addAnimated(row1)
        gap(page, 7)
        addAnimated(row2)
        gap(page, 7)
        val thermal = card()
        thermal.addView(text("THERMAL HEADROOM / FORECAST", 10f, red, true))
        gap(thermal, 5)
        headroomValue = text("N/A", 17f, white, true)
        thermal.addView(headroomValue)
        gap(thermal, 3)
        thermal.addView(text("شاخص تخمینی حرارتی اندروید است، نه دمای CPU یا GPU.", 9f, muted))
        addAnimated(thermal)
        gap(page, 7)
        val display = card()
        display.addView(text("DISPLAY REFRESH", 10f, red, true))
        gap(display, 4)
        refreshValue = text("N/A", 18f, white, true)
        display.addView(refreshValue)
        display.addView(text("نرخ نوسازی نمایشگر، نه FPS درون بازی.", 9f, muted))
        addAnimated(display)

        gap(page, 13)
        section("SESSION COMMAND")
        buildModeCard()
        gap(page, 8)
        val session = card(true)
        sessionStatusText = text(sessionStatusDescription(), 11f, white, true)
        session.addView(sessionStatusText)
        gap(session, 10)
        startStopButton = button(if (activeSessionId == null) "START SESSION  ▶" else "STOP SESSION  ■", true) { toggleSession() }
        session.addView(startStopButton)
        gap(session, 7)
        session.addView(button("بازکردن Session Analytics") { renderTab(3) })
        addAnimated(session)

        gap(page, 12)
        val note = card()
        note.addView(text("V3 / DATA INTEGRITY", 10f, red, true))
        gap(note, 4)
        note.addView(text("مقادیر ناموجود با N/A ثبت می‌شوند. FPS واقعی بازی یا فرکانس GPU بدون منبع معتبر نمایش داده نمی‌شود.", 9f, muted))
        addAnimated(note)
        renderMetricValues()
    }

    private fun buildModeCard() {
        val c = card()
        c.addView(text("MONITORING MODE", 10f, red, true))
        gap(c, 6)
        c.addView(text("روش ثبت جلسه را قبل از شروع انتخاب کن.", 10f, muted))
        gap(c, 8)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(button("فقط داخل برنامه", selectedMode == "APP") { setSelectedMode("APP") },
            LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(4) })
        row.addView(button("حین بازی + اعلان", selectedMode == "FOREGROUND") { setSelectedMode("FOREGROUND") },
            LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginStart = dp(4) })
        c.addView(row)
        gap(c, 6)
        val detail = if (selectedMode == "APP") {
            "در این حالت فقط وقتی KAMANDAR روی صفحه است نمونه ثبت می‌شود. هنگام خروج از برنامه، فاصله داده ثبت می‌شود."
        } else {
            "در این حالت سرویس قابل مشاهده با اعلان دائمی و دکمه توقف، ثبت را هنگام اجرای بازی ادامه می‌دهد."
        }
        c.addView(text(detail, 9f, muted))
        addAnimated(c)
    }

    private fun setSelectedMode(mode: String) {
        if (activeSessionId != null) {
            Toast.makeText(this, "برای تغییر حالت ابتدا جلسه فعال را متوقف کن.", Toast.LENGTH_SHORT).show()
            return
        }
        selectedMode = mode
        prefs.edit().putString("selected_mode", mode).apply()
        renderTab(activeTab)
    }

    private fun metricCard(parent: LinearLayout, title: String, initial: String, subtitle: String): TextView {
        val c = card()
        c.addView(text(title, 9f, red, true))
        gap(c, 5)
        val value = text(initial, 20f, white, true)
        c.addView(value)
        gap(c, 3)
        c.addView(text(subtitle, 8f, muted))
        parent.addView(c, LinearLayout.LayoutParams(0, dp(91), 1f).apply {
            if (parent.childCount == 0) marginEnd = dp(4) else marginStart = dp(4)
        })
        return value
    }

    private fun renderMetricValues() {
        val sample = currentMetrics ?: return
        cpuValue?.text = sample.cpuPercent?.let { String.format(Locale.US, "%.0f%%", it) } ?: "N/A"
        ramValue?.text = sample.ramAvailableMb?.let { String.format(Locale.US, "%.0f MB", it) } ?: "N/A"
        tempValue?.text = sample.batteryTempC?.let { String.format(Locale.US, "%.1f°C", it) } ?: "N/A"
        thermalValue?.text = sample.thermalStatus
        headroomValue?.text = sample.thermalHeadroom?.let { String.format(Locale.US, "%.2f index", it) } ?: "N/A"
        refreshValue?.text = sample.displayRefreshHz?.let { String.format(Locale.US, "%.0f Hz", it) } ?: "N/A"
    }

    private fun buildDevicePage() {
        addHud()
        section("DEVICE LAB / TELEMETRY")
        val sample = currentMetrics
        val rows = listOf(
            "CPU system load" to (sample?.cpuPercent?.let { String.format(Locale.US, "%.1f%%", it) } ?: "N/A"),
            "Available system RAM" to (sample?.ramAvailableMb?.let { String.format(Locale.US, "%.0f MB", it) } ?: "N/A"),
            "Battery temperature" to (sample?.batteryTempC?.let { String.format(Locale.US, "%.1f°C", it) } ?: "N/A"),
            "Thermal status" to (sample?.thermalStatus ?: "N/A"),
            "Thermal forecast index" to (sample?.thermalHeadroom?.let { String.format(Locale.US, "%.2f", it) } ?: "N/A"),
            "Display refresh rate" to (sample?.displayRefreshHz?.let { String.format(Locale.US, "%.0f Hz", it) } ?: "N/A"),
            "Network transport" to (sample?.networkType ?: "N/A")
        )
        rows.forEach { (name, value) ->
            val c = card()
            c.addView(text(name, 10f, red, true))
            gap(c, 4)
            c.addView(text(value, 18f, white, true))
            addAnimated(c)
            gap(page, 6)
        }
        val note = card()
        note.addView(text("DATA SOURCE LIMITS", 10f, amber, true))
        gap(note, 5)
        note.addView(text("CPU load از /proc/stat در صورت دسترسی سیستم، RAM آزاد از ActivityManager، دمای باتری از sticky battery broadcast و Thermal Status/Headroom از API رسمی Android خوانده می‌شود. داده اختصاصی GPU و FPS بازی در این نسخه موجود نیست.", 9f, muted))
        addAnimated(note)
    }

    private fun buildNetworkPage() {
        addHud()
        section("NETWORK LAB / DIAGNOSTICS")
        val c = card(true)
        c.addView(text("TCP CONNECT LATENCY · 7 PROBES", 10f, red, true))
        gap(c, 7)
        networkValue = text("برای شروع، آزمایش دستی را اجرا کن.", 14f, white, true)
        c.addView(networkValue)
        gap(c, 7)
        c.addView(text("این تست زمان اتصال TCP به 1.1.1.1:443 را می‌سنجد؛ Ping سرور Free Fire نیست. نتیجه شامل min، median، p95، max، jitter و شکست‌هاست.", 9f, muted))
        gap(c, 10)
        c.addView(button("شروع آزمایش شبکه", true) { runNetworkTest() })
        addAnimated(c)
        gap(page, 8)
        val status = card()
        status.addView(text("CURRENT NETWORK", 10f, red, true))
        gap(status, 5)
        status.addView(text(networkType(), 13f, white, true))
        addAnimated(status)
    }

    private fun runNetworkTest() {
        if (networkRunning) return
        networkRunning = true
        networkValue?.text = "در حال آزمایش ۷ اتصال…"
        io.execute {
            val values = mutableListOf<Long>()
            var failures = 0
            repeat(7) { index ->
                val started = System.nanoTime()
                try {
                    Socket().use { socket ->
                        socket.connect(InetSocketAddress("1.1.1.1", 443), 2200)
                    }
                    values.add(((System.nanoTime() - started) / 1_000_000.0).roundToInt().toLong())
                } catch (_: Exception) {
                    failures++
                }
                if (index < 6) try { Thread.sleep(200) } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
            }
            val sorted = values.sorted()
            val result = if (sorted.isEmpty()) {
                "هیچ اتصال موفقی ثبت نشد · شکست $failures/7"
            } else {
                val median = SessionStatistics.median(sorted)
                val p95 = SessionStatistics.percentile(sorted, 0.95)
                val jitter = SessionStatistics.meanAbsoluteJitter(values)
                String.format(
                    Locale.US,
                    "min %d ms · median %.0f ms · p95 %d ms · max %d ms\njitter %s · failures %d/7",
                    sorted.first(), median ?: 0.0, p95 ?: sorted.last(), sorted.last(),
                    jitter?.let { String.format(Locale.US, "%.1f ms", it) } ?: "N/A",
                    failures
                )
            }
            val id = activeSessionId
            if (id != null) store.addEvent(id, "NETWORK_TEST", result.replace("\n", " | "))
            runOnUiThread {
                networkRunning = false
                networkValue?.text = result
            }
        }
    }

    private fun buildSessionsPage() {
        addHud()
        section("SESSION INTELLIGENCE / HISTORY")
        val sessions = store.getRecentSessions(30)
        if (sessions.isEmpty()) {
            val empty = card()
            empty.addView(text("هنوز جلسه‌ای ذخیره نشده است.", 14f, white, true))
            gap(empty, 5)
            empty.addView(text("از صفحه خانه یک جلسه شروع کن تا نمودار و مقایسه فعال شود.", 10f, muted))
            addAnimated(empty)
            return
        }
        val latest = sessions.first()
        val latestCard = card(true)
        latestCard.addView(text("LATEST SESSION  #${latest.id}", 10f, red, true))
        gap(latestCard, 6)
        latestCard.addView(text(latest.gameName, 15f, white, true))
        latestCard.addView(text("شروع: ${formatDate(latest.startedAt)} · وضعیت: ${latest.status} · نمونه‌ها: ${latest.sampleCount}", 9f, muted))
        gap(latestCard, 6)
        latestCard.addView(text("میانگین CPU: ${formatMetric(latest.averageCpu, "%")} · بیشینه دمای باتری: ${formatMetric(latest.peakBatteryTemp, "°C")}", 10f, white, true))
        gap(latestCard, 7)
        latestCard.addView(button("اشتراک‌گذاری CSV این جلسه") { shareSessionCsv(latest.id) })
        addAnimated(latestCard)

        gap(page, 9)
        section("PERFORMANCE TIMELINE")
        addChartCard("CPU / SYSTEM LOAD", store.getSamples(latest.id), SessionChartView.Metric.CPU, "درصد بار کلی سیستم")
        gap(page, 7)
        addChartCard("BATTERY TEMPERATURE", store.getSamples(latest.id), SessionChartView.Metric.BATTERY_TEMPERATURE, "درجه سانتی‌گراد")
        gap(page, 7)
        addChartCard("THERMAL FORECAST INDEX", store.getSamples(latest.id), SessionChartView.Metric.THERMAL_HEADROOM, "شاخص تخمینی API، نه دما")

        val comparison = store.latestComparison()
        if (comparison != null) {
            gap(page, 13)
            section("COMPARE LAST TWO SESSIONS")
            buildComparison(comparison)
        }
        gap(page, 13)
        section("SESSION ARCHIVE")
        sessions.forEach { item ->
            val c = card()
            c.addView(text("#${item.id} · ${item.gameName}", 11f, white, true))
            gap(c, 4)
            c.addView(text("${formatDate(item.startedAt)} · ${item.status} · ${item.sampleCount} samples", 9f, muted))
            c.addView(text("CPU avg ${formatMetric(item.averageCpu, "%")} · Battery peak ${formatMetric(item.peakBatteryTemp, "°C")}", 9f, muted))
            addAnimated(c)
            gap(page, 6)
        }
    }

    private fun addChartCard(
        title: String,
        samples: List<ChartSample>,
        metric: SessionChartView.Metric,
        subtitle: String
    ) {
        val c = card()
        c.addView(text(title, 10f, red, true))
        gap(c, 3)
        c.addView(text(subtitle, 9f, muted))
        val chart = SessionChartView(this, samples, metric)
        c.addView(chart, LinearLayout.LayoutParams(-1, dp(164)))
        addAnimated(c)
    }

    private fun buildComparison(value: SessionComparison) {
        val older = value.older
        val newer = value.newer
        val c = card(true)
        c.addView(text("جلسه جدید در برابر جلسه قبلی", 12f, white, true))
        gap(c, 7)
        c.addView(text("CPU average", 9f, red, true))
        c.addView(text(
            "${formatMetric(older.averageCpu, "%")}  →  ${formatMetric(newer.averageCpu, "%")}",
            14f, white, true
        ))
        gap(c, 7)
        c.addView(text("Battery peak", 9f, red, true))
        c.addView(text(
            "${formatMetric(older.peakBatteryTemp, "°C")}  →  ${formatMetric(newer.peakBatteryTemp, "°C")}",
            14f, white, true
        ))
        gap(c, 7)
        c.addView(text("Samples captured", 9f, red, true))
        c.addView(text("${older.sampleCount}  →  ${newer.sampleCount}", 14f, white, true))
        gap(c, 5)
        c.addView(text("مقایسه فقط شاخص‌های ثبت‌شده را کنار هم قرار می‌دهد؛ علت تفاوت را بدون شواهد بیشتر قطعی اعلام نمی‌کند.", 9f, muted))
        addAnimated(c)
    }

    private fun shareSessionCsv(sessionId: Long) {
        val csv = store.exportCsv(sessionId)
        if (csv.isBlank()) {
            Toast.makeText(this, "داده‌ای برای خروجی وجود ندارد.", Toast.LENGTH_SHORT).show()
            return
        }
        val share = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_SUBJECT, "KAMANDAR V3 session $sessionId")
            putExtra(Intent.EXTRA_TEXT, csv)
        }
        startActivity(Intent.createChooser(share, "اشتراک‌گذاری گزارش جلسه"))
    }

    private fun buildSettingsPage() {
        addHud()
        section("CONTROL CENTER / SETTINGS")
        val profileCard = card()
        profileCard.addView(text("MONITOR PROFILE", 10f, red, true))
        gap(profileCard, 7)
        val profileRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("LOW LOAD", "BALANCED", "LIVE").forEach { name ->
            profileRow.addView(button(name, profile == name) { setProfile(name) },
                LinearLayout.LayoutParams(0, dp(42), 1f).apply {
                    if (name != "LOW LOAD") marginStart = dp(3)
                    if (name != "LIVE") marginEnd = dp(3)
                })
        }
        profileCard.addView(profileRow)
        gap(profileCard, 6)
        profileCard.addView(text("سرعت نمونه‌برداری برای کاهش فشار خود KAMANDAR تنظیم می‌شود.", 9f, muted))
        addAnimated(profileCard)

        gap(page, 8)
        val motionCard = card(true)
        motionCard.addView(text("COMBAT MOTION INTENSITY", 10f, red, true))
        gap(motionCard, 7)
        val motionRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("COMBAT", "STANDARD", "REDUCED").forEach { value ->
            val selected = when (motion) {
                CombatHudView.Motion.COMBAT -> "COMBAT"
                CombatHudView.Motion.STANDARD -> "STANDARD"
                CombatHudView.Motion.REDUCED -> "REDUCED"
            } == value
            motionRow.addView(button(value, selected) { setMotion(value) },
                LinearLayout.LayoutParams(0, dp(42), 1f).apply {
                    if (value != "COMBAT") marginStart = dp(3)
                    if (value != "REDUCED") marginEnd = dp(3)
                })
        }
        motionCard.addView(motionRow)
        gap(motionCard, 6)
        motionCard.addView(text("COMBAT: اسکن و HUD پرتحرک · STANDARD: حرکت آرام‌تر · REDUCED: حذف حرکت‌های پیوسته.", 9f, muted))
        addAnimated(motionCard)

        gap(page, 8)
        val privacy = card()
        privacy.addView(text("PRIVACY / LOCAL STORAGE", 10f, red, true))
        gap(privacy, 6)
        privacy.addView(text("جلسات، نمونه‌ها و رخدادها در SQLite محلی ذخیره می‌شوند. داده‌ای به سرور KAMANDAR ارسال نمی‌شود. سرویس حین بازی اعلان قابل مشاهده و دکمه توقف دارد.", 9f, muted))
        gap(privacy, 7)
        privacy.addView(button("پاک‌کردن همه جلسات", false) { confirmClearSessions() })
        addAnimated(privacy)

        gap(page, 8)
        val limitations = card()
        limitations.addView(text("PLATFORM NOTES", 10f, amber, true))
        gap(limitations, 5)
        limitations.addView(text("حالت حین بازی از Foreground Service نوع specialUse استفاده می‌کند. برای انتشار عمومی در Google Play، کاربرد و ضرورت این سرویس باید در فرایند بررسی فروشگاه توضیح داده و تأیید شود. روی برخی دستگاه‌ها دسترسی به CPU یا Thermal Headroom ممکن است محدود باشد.", 9f, muted))
        addAnimated(limitations)
    }

    private fun setProfile(value: String) {
        profile = value
        prefs.edit().putString("profile", value).apply()
        handler.removeCallbacks(inAppSampler)
        if (activeMode != "FOREGROUND" && !isFinishing) handler.post(inAppSampler)
        renderTab(activeTab)
    }

    private fun intervalFor(value: String) = when (value) {
        "LOW LOAD" -> 5000L
        "LIVE" -> 2500L
        else -> 3500L
    }

    private fun setMotion(value: String) {
        motion = when (value) {
            "STANDARD" -> CombatHudView.Motion.STANDARD
            "REDUCED" -> CombatHudView.Motion.REDUCED
            else -> CombatHudView.Motion.COMBAT
        }
        prefs.edit().putString("motion", value).apply()
        renderTab(activeTab)
    }

    private fun toggleSession() {
        if (activeSessionId != null) stopSession()
        else if (selectedMode == "FOREGROUND" && Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            pendingForegroundStart = true
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 3307)
        } else {
            createAndStartSession(selectedMode)
        }
    }

    private fun createAndStartSession(mode: String) {
        val id = try {
            store.createSession(gameLabel, mode, profile)
        } catch (error: Exception) {
            Toast.makeText(this, "ساخت جلسه انجام نشد: ${error.message}", Toast.LENGTH_LONG).show()
            return
        }
        activeSessionId = id
        activeMode = mode
        prefs.edit()
            .putLong("active_session_id", id)
            .putString("active_session_mode", mode)
            .apply()
        store.addEvent(id, "SESSION_STARTED", "mode=$mode; profile=$profile")
        if (mode == "FOREGROUND") {
            try {
                val serviceIntent = Intent(this, MonitoringService::class.java).apply {
                    action = MonitoringService.ACTION_START
                    putExtra(MonitoringService.EXTRA_SESSION_ID, id)
                    putExtra(MonitoringService.EXTRA_SAMPLE_INTERVAL, intervalFor(profile))
                }
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(serviceIntent) else startService(serviceIntent)
            } catch (error: Exception) {
                store.finishSession(id, "START_FAILED")
                clearActiveSessionState()
                Toast.makeText(this, "شروع سرویس پایش ممکن نشد: ${error.javaClass.simpleName}", Toast.LENGTH_LONG).show()
            }
        } else {
            handler.removeCallbacks(inAppSampler)
            handler.post(inAppSampler)
        }
        renderTab(0)
        refreshSessionControls()
    }

    private fun stopSession() {
        val id = activeSessionId ?: return
        if (activeMode == "FOREGROUND") {
            try {
                startService(Intent(this, MonitoringService::class.java).setAction(MonitoringService.ACTION_STOP))
            } catch (_: Exception) {
                store.finishSession(id, "STOP_REQUESTED")
            }
        } else {
            store.addEvent(id, "SESSION_STOPPED", "Stopped by user from KAMANDAR")
            store.finishSession(id, "COMPLETED")
        }
        handler.removeCallbacks(inAppSampler)
        clearActiveSessionState()
        renderTab(0)
        Toast.makeText(this, "جلسه متوقف شد و گزارش ذخیره شد.", Toast.LENGTH_SHORT).show()
    }

    private fun clearActiveSessionState() {
        activeSessionId = null
        activeMode = ""
        prefs.edit().remove("active_session_id").remove("active_session_mode").apply()
    }

    private fun refreshSessionControls() {
        sessionStatusText?.text = sessionStatusDescription()
        startStopButton?.text = if (activeSessionId == null) "START SESSION  ▶" else "STOP SESSION  ■"
    }

    private fun sessionStatusDescription(): String = when {
        activeSessionId == null -> "READY · جلسه‌ای فعال نیست."
        activeMode == "FOREGROUND" -> "MONITOR ACTIVE · سرویس قابل مشاهده، اعلان دائمی روشن است."
        else -> "APP-ONLY MONITOR · هنگام خروج از KAMANDAR نمونه‌برداری متوقف می‌شود."
    }

    private fun checkNetworkChange(sessionId: Long, type: String) {
        if (lastNetworkType != "UNKNOWN" && type != lastNetworkType) {
            store.addEvent(sessionId, "NETWORK_CHANGE", "$lastNetworkType -> $type")
        }
        lastNetworkType = type
    }

    private fun networkType(): String {
        return try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork ?: return "Offline"
            val caps = cm.getNetworkCapabilities(network) ?: return "Unknown"
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile data"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                else -> "Other"
            }
        } catch (_: Exception) {
            "Unknown"
        }
    }

    private fun chooseGame() {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val options = try {
            packageManager.queryIntentActivities(launcher, 0).mapNotNull { item ->
                val pkg = item.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == packageName) return@mapNotNull null
                val label = item.loadLabel(packageManager)?.toString() ?: pkg
                val p = pkg.lowercase(Locale.ROOT)
                val l = label.lowercase(Locale.ROOT)
                val normal = (l.contains("free fire") || l.contains("garena free") || p.contains("freefire")) &&
                    !l.contains("max") && !p.contains("freefiremax")
                if (normal) pkg to label else null
            }.distinctBy { it.first }.sortedBy { it.second.lowercase(Locale.ROOT) }
        } catch (_: Exception) { emptyList() }

        if (options.isEmpty()) {
            AlertDialog.Builder(this).setTitle("Free Fire معمولی پیدا نشد")
                .setMessage("برنامه باید نصب باشد و آیکون اجرای آن در فهرست لانچر دیده شود. نسخه MAX در این انتخاب خودکار وارد نمی‌شود.")
                .setPositiveButton("باشه", null).show()
            return
        }
        AlertDialog.Builder(this).setTitle("انتخاب بازی")
            .setItems(options.map { it.second }.toTypedArray()) { _, index ->
                gamePackage = options[index].first
                gameLabel = options[index].second
                prefs.edit().putString("game_package", gamePackage).putString("game_label", gameLabel).apply()
                selectedGameValue?.text = gameLabel
            }.setNegativeButton("لغو", null).show()
    }

    private fun launchGame() {
        val pkg = gamePackage
        if (pkg.isNullOrBlank()) {
            chooseGame()
            return
        }
        val intent = packageManager.getLaunchIntentForPackage(pkg)
        if (intent == null) {
            Toast.makeText(this, "برنامه انتخاب‌شده نصب نیست یا قابل اجرا نیست.", Toast.LENGTH_LONG).show()
            return
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(this, "اجرای برنامه ممکن نشد.", Toast.LENGTH_LONG).show()
        }
    }

    @Suppress("DEPRECATION")
    private fun isMonitoringServiceRunning(): Boolean {
        return try {
            val manager = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            manager.getRunningServices(Int.MAX_VALUE).any {
                it.service.className == MonitoringService::class.java.name
            }
        } catch (_: Exception) { false }
    }

    private fun confirmClearSessions() {
        AlertDialog.Builder(this)
            .setTitle("پاک‌کردن تاریخچه")
            .setMessage("همه جلسات، نمونه‌ها و رخدادهای ذخیره‌شده روی این دستگاه حذف می‌شوند. این کار قابل بازگشت نیست.")
            .setNegativeButton("انصراف", null)
            .setPositiveButton("پاک کن") { _, _ ->
                if (activeSessionId != null) {
                    Toast.makeText(this, "ابتدا جلسه فعال را متوقف کن.", Toast.LENGTH_SHORT).show()
                } else {
                    store.clearAllSessions()
                    renderTab(3)
                }
            }.show()
    }

    private fun formatDate(epoch: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(epoch))

    private fun formatMetric(value: Double?, suffix: String): String =
        value?.takeIf { it.isFinite() }?.let { String.format(Locale.US, "%.1f%s", it, suffix) } ?: "N/A"
}

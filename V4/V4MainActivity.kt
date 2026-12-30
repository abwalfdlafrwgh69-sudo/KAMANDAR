package com.kamandar.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.Intent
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
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.kamandar.app.data.SessionStore
import com.kamandar.app.monitor.DeviceMetricsReader
import com.kamandar.app.monitor.MonitoringService
import com.kamandar.app.system.RootDensityController
import com.kamandar.app.ui.CombatHudView
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt

class V4MainActivity : Activity() {
    private val bg = Color.rgb(7, 8, 11)
    private val panel = Color.rgb(18, 20, 26)
    private val panel2 = Color.rgb(29, 31, 39)
    private val red = Color.rgb(255, 48, 63)
    private val white = Color.rgb(245, 246, 250)
    private val muted = Color.rgb(154, 160, 174)
    private val green = Color.rgb(65, 210, 135)
    private val amber = Color.rgb(255, 190, 72)

    private val ui = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private lateinit var store: SessionStore
    private lateinit var metricsReader: DeviceMetricsReader
    private lateinit var densityController: RootDensityController
    private lateinit var page: LinearLayout
    private lateinit var densityInput: EditText
    private lateinit var densityState: TextView
    private lateinit var rootState: TextView
    private lateinit var metricsState: TextView
    private lateinit var networkState: TextView
    private lateinit var sessionState: TextView
    private lateinit var fpsState: TextView
    private lateinit var historyState: TextView
    private var profile = "BALANCED"
    private var focusMode = false
    private var activeSessionId: Long? = null
    private var pendingGame: Pair<String, String>? = null
    private var resumed = false

    private val sessionEndedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != MonitoringService.ACTION_SESSION_ENDED) return
            val endedId = intent.getLongExtra(MonitoringService.EXTRA_SESSION_ID, -1L)
            if (activeSessionId == null || activeSessionId == endedId) {
                activeSessionId = null
                getSharedPreferences("kamandar_v4", MODE_PRIVATE).edit().remove("active_session_id").apply()
                if (::sessionState.isInitialized) sessionState.text = "SESSION   COMPLETED"
                refreshHistory()
            }
        }
    }

    private val metricsTask = object : Runnable {
        override fun run() {
            if (!resumed) return
            io.execute {
                val sample = try { metricsReader.capture() } catch (_: Exception) { null }
                runOnUiThread {
                    if (sample != null && resumed) {
                        val cpu = sample.cpuPercent?.let { String.format(Locale.US, "%.0f%%", it) } ?: "N/A"
                        val ram = sample.ramAvailableMb?.let { String.format(Locale.US, "%.0f MB", it) } ?: "N/A"
                        val temp = sample.batteryTempC?.let { String.format(Locale.US, "%.1f°C", it) } ?: "N/A"
                        val hz = sample.displayRefreshHz?.let { String.format(Locale.US, "%.0f Hz", it) } ?: "N/A"
                        metricsState.text = "CPU LOAD   $cpu      FREE RAM   $ram\nBATTERY TEMP   $temp      THERMAL   ${sample.thermalStatus}\nDISPLAY REFRESH   $hz      NETWORK   ${sample.networkType}"
                        fpsState.text = "GAME FPS   NOT AVAILABLE\nDISPLAY REFRESH   $hz\nAndroid does not expose a reliable per-game FPS value to this app on this device."
                    }
                    if (resumed) ui.postDelayed(this, if (focusMode) 10000L else when (profile) {
                        "PERFORMANCE" -> 2500L
                        "BATTERY SAVER" -> 6500L
                        else -> 4000L
                    })
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        window.statusBarColor = bg
        window.navigationBarColor = bg
        window.decorView.systemUiVisibility = 0
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        store = SessionStore(this)
        metricsReader = DeviceMetricsReader(this)
        densityController = RootDensityController(this)
        profile = getSharedPreferences("kamandar_v4", MODE_PRIVATE).getString("profile", "BALANCED") ?: "BALANCED"
        focusMode = getSharedPreferences("kamandar_v4", MODE_PRIVATE).getBoolean("focus_mode", false)
        activeSessionId = getSharedPreferences("kamandar_v4", MODE_PRIVATE)
            .getLong("active_session_id", -1L).takeIf { it > 0L }
        if (activeSessionId?.let { store.getSessionStatus(it) != "ACTIVE" } == true) {
            activeSessionId = null
            getSharedPreferences("kamandar_v4", MODE_PRIVATE).edit().remove("active_session_id").apply()
        }
        store.recoverInterruptedSessions(activeSessionId)
        buildUi()
        val sessionFilter = IntentFilter(MonitoringService.ACTION_SESSION_ENDED)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(sessionEndedReceiver, sessionFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(sessionEndedReceiver, sessionFilter)
        }
        refreshHistory()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        ui.removeCallbacks(metricsTask)
        ui.post(metricsTask)
    }

    override fun onPause() {
        resumed = false
        ui.removeCallbacks(metricsTask)
        super.onPause()
    }

    override fun onDestroy() {
        resumed = false
        ui.removeCallbacksAndMessages(null)
        io.shutdownNow()
        try { unregisterReceiver(sessionEndedReceiver) } catch (_: Exception) {}
        try { store.close() } catch (_: Exception) {}
        super.onDestroy()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    private fun panelShape(stroke: Int = Color.rgb(45, 48, 58)) = GradientDrawable().apply {
        setColor(panel)
        cornerRadius = dp(18).toFloat()
        setStroke(dp(1), stroke)
    }

    private fun label(value: String, size: Float, color: Int = white, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            includeFontPadding = false
            if (bold) typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            textDirection = View.TEXT_DIRECTION_LTR
        }

    private fun makeButton(value: String, primary: Boolean = false, action: () -> Unit) =
        Button(this).apply {
            text = value
            isAllCaps = false
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            minHeight = dp(46)
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = GradientDrawable().apply {
                setColor(if (primary) red else panel2)
                cornerRadius = dp(13).toFloat()
                if (!primary) setStroke(dp(1), Color.rgb(90, 43, 53))
            }
            stateListAnimator = null
            setOnClickListener {
                animate().scaleX(0.97f).scaleY(0.97f).setDuration(65L).withEndAction {
                    animate().scaleX(1f).scaleY(1f).setDuration(100L).start()
                }.start()
                action()
            }
        }

    private fun buildUi() {
        if (::page.isInitialized) page.removeAllViews()
        val scroll = ScrollView(this).apply {
            setBackgroundColor(bg)
            isFillViewport = true
        }
        page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setPadding(dp(16), dp(14), dp(16), dp(30))
            setBackgroundColor(bg)
        }
        scroll.addView(page)
        setContentView(scroll)

        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(35, 12, 19), Color.rgb(12, 13, 18), Color.rgb(26, 15, 21))
            ).apply { cornerRadius = dp(22).toFloat(); setStroke(dp(1), Color.rgb(110, 33, 46)) }
            setPadding(dp(15), dp(15), dp(15), dp(14))
        }
        hero.addView(label("KAMANDAR", 30f, white, true))
        hero.addView(label("V4  /  ULTIMATE GAMING CONTROL CENTER", 10f, red, true).apply {
            letterSpacing = 0.12f
            setPadding(0, dp(4), 0, dp(7))
        })
        val hud = CombatHudView(this).apply {
            setMotion(CombatHudView.Motion.STANDARD)
        }
        hero.addView(hud, LinearLayout.LayoutParams(-1, dp(86)))
        hero.addView(label("SAFE SYSTEM CONTROL  •  REAL DEVICE TELEMETRY", 9f, muted, true).apply {
            setPadding(0, dp(8), 0, 0)
        })
        addAnimated(hero)

        addSectionTitle("LIVE SYSTEM MONITOR", "Real readings only. Unsupported values stay unavailable.")
        val metrics = block()
        metricsState = label("CPU LOAD   —      FREE RAM   —\nBATTERY TEMP   —      THERMAL   —\nDISPLAY REFRESH   —      NETWORK   —", 12f, white, true)
        metrics.addView(metricsState)
        metrics.addView(label("Thermal protection remains controlled by Android and Samsung firmware.", 10f, muted).apply { setPadding(0, dp(10), 0, 0) })
        addAnimated(metrics)

        addSectionTitle("01  /  DISPLAY DENSITY", "Change Android UI scale only. This does not increase touch sampling or game aim.")
        val dpi = block()
        densityState = label("ROOT STATUS   NOT CHECKED\nCURRENT DISPLAY DENSITY   —", 12f, amber, true)
        dpi.addView(densityState)
        val dpiRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        densityInput = EditText(this).apply {
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            textSize = 16f
            setTextColor(white)
            setPadding(dp(12), 0, dp(12), 0)
            background = GradientDrawable().apply { setColor(panel2); cornerRadius = dp(11).toFloat(); setStroke(dp(1), red) }
            hint = "300 - 1000"
            setHintTextColor(muted)
        }
        dpiRow.addView(densityInput, LinearLayout.LayoutParams(0, dp(48), 1f))
        dpiRow.addView(makeButton("CHECK ROOT", false) { checkRootAndDensity() }, LinearLayout.LayoutParams(dp(126), dp(48)).apply { marginStart = dp(8) })
        dpi.addView(dpiRow, LinearLayout.LayoutParams(-1, dp(50)).apply { topMargin = dp(10) })
        val dpiButtons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        dpiButtons.addView(makeButton("APPLY DPI", true) { applyDensity() }, LinearLayout.LayoutParams(0, dp(45), 1f).apply { marginEnd = dp(5) })
        dpiButtons.addView(makeButton("RESTORE SAVED", false) { restoreDensity() }, LinearLayout.LayoutParams(0, dp(45), 1f).apply { marginStart = dp(5) })
        dpi.addView(dpiButtons, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(8) })
        addAnimated(dpi)

        addSectionTitle("02  /  ULTIMATE GAMING MODE", "Launch Free Fire with a visible monitoring session. No game files or anti-cheat changes.")
        val ultimate = block()
        sessionState = label(
            if (activeSessionId != null) "SESSION   ACTIVE  •  MONITOR MAY BE RUNNING" else "SESSION   READY  •  NO ACTIVE SESSION",
            12f, green, true
        )
        ultimate.addView(sessionState)
        ultimate.addView(makeButton("START SESSION + LAUNCH FREE FIRE", true) { chooseAndLaunchGame() }, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(10) })
        ultimate.addView(makeButton("STOP SESSION", false) { stopSession() }, LinearLayout.LayoutParams(-1, dp(45)).apply { topMargin = dp(7) })
        ultimate.addView(label("This profile does not overclock CPU/GPU, disable thermal safeguards, or force-stop other apps. Those actions can destabilize the phone.", 10f, muted).apply { setPadding(0, dp(10), 0, 0) })
        addAnimated(ultimate)

        addSectionTitle("03  /  PERFORMANCE PROFILES", "Profiles tune KAMANDAR monitoring load and visual effects; they do not bypass device limits.")
        val profiles = block()
        val profileRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("PERFORMANCE", "BALANCED", "BATTERY SAVER").forEach { item ->
            profileRow.addView(makeButton(item, profile == item) { setProfile(item) },
                LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(4) })
        }
        profiles.addView(profileRow)
        profiles.addView(label("ACTIVE PROFILE   $profile", 10f, muted, true).apply { setPadding(0, dp(8), 0, 0) })
        addAnimated(profiles)

        addSectionTitle("04  /  GAME FOCUS MODE", "Reduce KAMANDAR's own background work while your game is open.")
        val focus = block()
        focus.addView(makeButton(if (focusMode) "FOCUS MODE  •  ON" else "ENABLE FOCUS MODE", focusMode) {
            focusMode = !focusMode
            getSharedPreferences("kamandar_v4", MODE_PRIVATE).edit().putBoolean("focus_mode", focusMode).apply()
            Toast.makeText(this, if (focusMode) "Focus mode enabled." else "Focus mode disabled.", Toast.LENGTH_SHORT).show()
            buildUi()
        })
        focus.addView(label("KAMANDAR never force-stops system apps, messaging, phone services, or other apps. Android decides background scheduling.", 10f, muted).apply { setPadding(0, dp(9), 0, 0) })
        addAnimated(focus)

        addSectionTitle("05  /  FPS & DISPLAY HUD", "Do not confuse screen refresh rate with the game's rendered frame rate.")
        val fps = block()
        fpsState = label("GAME FPS   NOT AVAILABLE\nDISPLAY REFRESH   —", 14f, amber, true)
        fps.addView(fpsState)
        fps.addView(label("A floating game-FPS overlay is not enabled because a reliable game-level frame source is not available through the public Android APIs used here. No estimated FPS is shown as fact.", 10f, muted).apply { setPadding(0, dp(8), 0, 0) })
        addAnimated(fps)

        addSectionTitle("06  /  NETWORK DIAGNOSTICS", "Measure this device's route to a public test endpoint, not the Free Fire game server.")
        val network = block()
        networkState = label("NETWORK TEST   READY", 12f, white, true)
        network.addView(networkState)
        network.addView(makeButton("RUN 7 CONNECTION TESTS", true) { runNetworkDiagnostics() }, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(9) })
        network.addView(label("Results include median, maximum and jitter. Endpoint: Cloudflare 1.1.1.1:443. Results are not game-server ping.", 10f, muted).apply { setPadding(0, dp(8), 0, 0) })
        addAnimated(network)

        addSectionTitle("07  /  THERMAL GUARD", "Monitor Android thermal status without changing or disabling protection.")
        val thermal = block()
        thermal.addView(label("Thermal status and battery temperature are included in the live system monitor above. If Android reports severe heat, pause gaming and let the device cool naturally.", 11f, white))
        addAnimated(thermal)

        addSectionTitle("08  /  BENCHMARK & SESSION HISTORY", "Compare recorded sessions using actual samples.")
        val history = block()
        historyState = label("NO SESSION DATA YET", 11f, muted)
        history.addView(historyState)
        history.addView(makeButton("REFRESH SESSION HISTORY", false) { refreshHistory() }, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(8) })
        addAnimated(history)

        addSectionTitle("09  /  ROOT & RESTORE CENTER", "Root is requested only for the display-density command.")
        val restore = block()
        rootState = label("ROOT ACCESS   NOT CHECKED", 12f, amber, true)
        restore.addView(rootState)
        restore.addView(makeButton("RESTORE SAVED DISPLAY DENSITY", false) { restoreDensity() }, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(8) })
        restore.addView(label("Original density is saved before the first change. Restore returns to the captured override or resets to the device default. CPU/GPU governor, thermal, network-routing and game-process settings are not modified.", 10f, muted).apply { setPadding(0, dp(8), 0, 0) })
        addAnimated(restore)

        addSectionTitle("10  /  SYSTEM STATUS & LIMITATIONS", "Transparent reporting is part of the design.")
        val limits = block()
        limits.addView(label("• CPU / RAM / battery temperature / Android thermal state: sampled when available.\n• GPU frequency and true in-game FPS: not claimed without a reliable source.\n• Network test: public endpoint only, not game-server latency.\n• Background apps: not force-stopped.\n• No macros, input automation, game-file edits, overlays over game controls, or anti-cheat bypass.", 10f, muted))
        addAnimated(limits)

        page.addView(label("KAMANDAR V4  •  LOCAL-FIRST  •  NO ACCOUNT CONNECTION", 9f, muted, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(22), 0, dp(10))
        })
    }

    private fun block(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        setPadding(dp(14), dp(14), dp(14), dp(14))
        background = panelShape()
    }

    private fun addSectionTitle(title: String, subtitle: String) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2), dp(15), dp(2), dp(8))
        }
        box.addView(label(title, 15f, white, true))
        box.addView(label(subtitle, 10f, muted).apply { setPadding(0, dp(4), 0, 0) })
        page.addView(box)
    }

    private fun addAnimated(view: View) {
        page.addView(view, LinearLayout.LayoutParams(-1, -2))
        view.alpha = 0f
        view.translationY = dp(8).toFloat()
        view.animate().alpha(1f).translationY(0f).setDuration(230L).start()
    }

    private fun checkRootAndDensity() {
        rootState.text = "CHECKING ROOT ACCESS…"
        densityState.text = "READING DISPLAY DENSITY…"
        io.execute {
            val (state, result) = densityController.readState()
            runOnUiThread {
                rootState.text = if (result.success) "ROOT ACCESS   AVAILABLE" else "ROOT ACCESS   UNAVAILABLE  •  ${result.output}"
                densityState.text = if (state != null) {
                    "ROOT STATUS   AVAILABLE\nPHYSICAL DPI   ${state.physicalDpi ?: "N/A"}   •   OVERRIDE DPI   ${state.overrideDpi ?: "NONE"}   •   EFFECTIVE   ${state.effectiveDpi ?: "N/A"}"
                } else "ROOT STATUS   ERROR\n${result.output}"
                if (state?.effectiveDpi != null) densityInput.setText(state.effectiveDpi.toString())
            }
        }
    }

    private fun applyDensity() {
        val dpi = densityInput.text.toString().toIntOrNull()
        if (dpi == null || dpi !in 300..1000) {
            densityState.text = "INVALID VALUE  •  ENTER A NUMBER FROM 300 TO 1000"
            return
        }
        densityState.text = "REQUESTING ROOT AND APPLYING DISPLAY DENSITY…"
        io.execute {
            val result = densityController.apply(dpi)
            val (state, _) = densityController.readState()
            runOnUiThread {
                densityState.text = if (result.success) {
                    "DPI APPLIED   $dpi\nCURRENT EFFECTIVE DPI   ${state?.effectiveDpi ?: "CHECK AGAIN"}"
                } else "DPI NOT APPLIED\n${result.output}"
                rootState.text = if (result.success) "ROOT ACCESS   AVAILABLE" else "ROOT ACCESS   CHECK REQUIRED"
                Toast.makeText(this, if (result.success) "Display density changed." else "Display density change failed.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun restoreDensity() {
        densityState.text = "RESTORING SAVED DISPLAY DENSITY…"
        io.execute {
            val result = densityController.restore()
            val (state, _) = densityController.readState()
            runOnUiThread {
                densityState.text = if (result.success) {
                    "DISPLAY DENSITY RESTORED\nCURRENT EFFECTIVE DPI   ${state?.effectiveDpi ?: "N/A"}"
                } else "RESTORE NOT COMPLETED\n${result.output}"
                Toast.makeText(this, if (result.success) "Saved display density restored." else result.output, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun setProfile(next: String) {
        profile = next
        getSharedPreferences("kamandar_v4", MODE_PRIVATE).edit().putString("profile", profile).apply()
        Toast.makeText(this, "$profile profile selected.", Toast.LENGTH_SHORT).show()
        buildUi()
    }

    private fun chooseAndLaunchGame() {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(intent, 0)
            .mapNotNull { info ->
                val label = info.loadLabel(packageManager)?.toString() ?: return@mapNotNull null
                val pkg = info.activityInfo.packageName
                if (label.contains("Free Fire", true) || pkg.contains("freefire", true)) pkg to label else null
            }
            .distinctBy { it.first }
        if (apps.isEmpty()) {
            Toast.makeText(this, "No Free Fire launcher was found. Install the game or launch it manually.", Toast.LENGTH_LONG).show()
            return
        }
        if (apps.size == 1) {
            beginSessionAndLaunch(apps[0].first, apps[0].second)
        } else {
            AlertDialog.Builder(this)
                .setTitle("Select Free Fire")
                .setItems(apps.map { it.second }.toTypedArray()) { _, index ->
                    beginSessionAndLaunch(apps[index].first, apps[index].second)
                }
                .setNegativeButton("CANCEL", null)
                .show()
        }
    }

    private fun beginSessionAndLaunch(pkg: String, name: String) {
        if (activeSessionId != null) {
            Toast.makeText(this, "A session is already active.", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val id = store.createSession(name, "FOREGROUND", profile)
            activeSessionId = id
            getSharedPreferences("kamandar_v4", MODE_PRIVATE).edit().putLong("active_session_id", id).apply()
            val serviceIntent = Intent(this, MonitoringService::class.java).apply {
                action = MonitoringService.ACTION_START
                putExtra(MonitoringService.EXTRA_SESSION_ID, id)
                putExtra(MonitoringService.EXTRA_SAMPLE_INTERVAL, if (focusMode) 10000L else when (profile) {
                    "PERFORMANCE" -> 2500L
                    "BATTERY SAVER" -> 6500L
                    else -> 4000L
                })
            }
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(serviceIntent) else startService(serviceIntent)
            val launch = packageManager.getLaunchIntentForPackage(pkg)
            if (launch == null) {
                stopSession()
                Toast.makeText(this, "The selected game does not expose a launch activity.", Toast.LENGTH_LONG).show()
                return
            }
            sessionState.text = "SESSION   ACTIVE  •  $name  •  $profile"
            startActivity(launch)
        } catch (error: Exception) {
            activeSessionId = null
            getSharedPreferences("kamandar_v4", MODE_PRIVATE).edit().remove("active_session_id").apply()
            sessionState.text = "SESSION   START FAILED"
            Toast.makeText(this, "Unable to start session: ${error.javaClass.simpleName}", Toast.LENGTH_LONG).show()
        }
    }

    private fun stopSession() {
        if (activeSessionId == null) {
            Toast.makeText(this, "No active session.", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            startService(Intent(this, MonitoringService::class.java).setAction(MonitoringService.ACTION_STOP))
            activeSessionId = null
            getSharedPreferences("kamandar_v4", MODE_PRIVATE).edit().remove("active_session_id").apply()
            sessionState.text = "SESSION   STOP REQUESTED"
            refreshHistory()
        } catch (error: Exception) {
            Toast.makeText(this, "Could not stop session: ${error.javaClass.simpleName}", Toast.LENGTH_LONG).show()
        }
    }

    private fun runNetworkDiagnostics() {
        networkState.text = "RUNNING 7 TCP CONNECTION TESTS…"
        io.execute {
            val times = mutableListOf<Long>()
            var failed = 0
            repeat(7) {
                val socket = Socket()
                val started = System.nanoTime()
                try {
                    socket.connect(InetSocketAddress("1.1.1.1", 443), 2500)
                    times.add((System.nanoTime() - started) / 1_000_000L)
                } catch (_: Exception) {
                    failed++
                } finally {
                    try { socket.close() } catch (_: Exception) {}
                }
            }
            val sorted = times.sorted()
            val median = if (sorted.isEmpty()) null else sorted[sorted.size / 2]
            val max = sorted.maxOrNull()
            val jitter = if (times.size < 2) null else times.zipWithNext().map { abs(it.second - it.first) }.average().roundToInt()
            runOnUiThread {
                networkState.text = if (median == null) {
                    "TEST FAILED  •  $failed / 7 CONNECTIONS FAILED"
                } else {
                    "CLOUDFLARE TCP MEDIAN   ${median} ms\nMAX   ${max ?: "N/A"} ms   •   JITTER ESTIMATE   ${jitter ?: "N/A"} ms\nFAILED   $failed / 7"
                }
            }
        }
    }

    private fun refreshHistory() {
        try {
            val sessions = store.getRecentSessions(10)
            historyState.text = if (sessions.isEmpty()) {
                "NO SESSION DATA YET"
            } else {
                val latest = sessions.first()
                val previous = sessions.getOrNull(1)
                val compare = if (previous != null) {
                    "\nPREVIOUS SESSION   ${previous.sampleCount} SAMPLES  •  AVG CPU ${previous.averageCpu?.let { String.format(Locale.US, "%.1f%%", it) } ?: "N/A"}"
                } else ""
                "LATEST   ${latest.gameName}  •  ${latest.status}\nSAMPLES   ${latest.sampleCount}  •  AVG CPU ${latest.averageCpu?.let { String.format(Locale.US, "%.1f%%", it) } ?: "N/A"}\nPEAK BATTERY TEMP   ${latest.peakBatteryTemp?.let { String.format(Locale.US, "%.1f°C", it) } ?: "N/A"}$compare"
            }
        } catch (error: Exception) {
            historyState.text = "HISTORY UNAVAILABLE  •  ${error.javaClass.simpleName}"
        }
    }
}

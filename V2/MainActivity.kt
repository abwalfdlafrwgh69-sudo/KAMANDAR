package com.kamandar.app

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class MainActivity : Activity() {
    private val bg = Color.rgb(8, 8, 10)
    private val panel = Color.rgb(20, 20, 23)
    private val panelAlt = Color.rgb(29, 29, 33)
    private val red = Color.rgb(239, 42, 59)
    private val redDeep = Color.rgb(112, 22, 32)
    private val white = Color.rgb(246, 246, 248)
    private val muted = Color.rgb(163, 163, 174)
    private val amber = Color.rgb(244, 185, 66)
    private val handler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val prefs by lazy { getSharedPreferences("kamandar_v2", MODE_PRIVATE) }

    private var activeTab = 0
    private var profile = "BALANCED"
    private var interval = 2500L
    private var previousCpu: Pair<Long, Long>? = null
    private var gamePackage: String? = null
    private var gameLabel = "بازی انتخاب نشده"
    private var cpu: Int? = null
    private var ramGb: Double? = null
    private var batteryTemp: Double? = null
    private var thermal = "N/A"
    private var refreshHz: Float? = null
    private var networkReport = "هنوز آزمایشی انجام نشده"
    private var networkRunning = false

    private var sessionActive = false
    private var sessionStart = 0L
    private var sessionCpuSum = 0L
    private var sessionCpuCount = 0
    private var sessionPeakTemp = Double.NaN
    private var sessionSamples = 0
    private var sessionReport = "هنوز گزارشی ثبت نشده"

    private lateinit var page: LinearLayout
    private lateinit var navViews: List<TextView>
    private lateinit var gameStatus: TextView
    private lateinit var cpuText: TextView
    private lateinit var ramText: TextView
    private lateinit var tempText: TextView
    private lateinit var thermalText: TextView
    private lateinit var refreshText: TextView
    private lateinit var networkText: TextView
    private lateinit var profileText: TextView
    private lateinit var sessionText: TextView
    private lateinit var sessionAction: Button

    private val sampler = object : Runnable {
        override fun run() {
            updateMetrics()
            if (sessionActive) recordSessionSample()
            handler.postDelayed(this, interval)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        window.decorView.systemUiVisibility = 0
        gamePackage = prefs.getString("game_package", null)
        gameLabel = prefs.getString("game_label", "بازی انتخاب نشده") ?: "بازی انتخاب نشده"
        profile = prefs.getString("profile", "BALANCED") ?: "BALANCED"
        interval = intervalFor(profile)
        networkReport = prefs.getString("network_report", networkReport) ?: networkReport
        sessionReport = prefs.getString("session_report", sessionReport) ?: sessionReport
        recoverInterruptedSession()
        buildShell()
        renderTab(0)
        detectGame()
    }

    override fun onResume() {
        super.onResume()
        handler.removeCallbacks(sampler)
        handler.post(sampler)
        detectGame()
    }

    override fun onPause() {
        handler.removeCallbacks(sampler)
        super.onPause()
    }

    override fun onDestroy() {
        io.shutdownNow()
        super.onDestroy()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()

    private fun shape(color: Int, stroke: Int? = null, radius: Int = 18) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            if (stroke != null) setStroke(dp(1), stroke)
        }

    private fun label(value: String, size: Float, color: Int = white, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.create("sans-serif", Typeface.BOLD)
            includeFontPadding = false
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        }

    private fun card(accent: Boolean = false) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(15), dp(14), dp(15), dp(14))
        background = shape(panel, if (accent) redDeep else Color.rgb(48, 48, 54))
    }

    private fun gap(parent: LinearLayout, height: Int = 10) {
        parent.addView(View(this), LinearLayout.LayoutParams(1, dp(height)))
    }

    private fun button(title: String, primary: Boolean = false, action: () -> Unit) =
        Button(this).apply {
            text = title
            isAllCaps = false
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = shape(if (primary) red else panelAlt, if (primary) null else redDeep, 14)
            minHeight = dp(48)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            stateListAnimator = null
            setOnClickListener { action() }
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
            setPadding(dp(16), dp(10), dp(16), dp(18))
            setBackgroundColor(bg)
        }
        scroll.addView(page)
        scroll.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                v.setPadding(0, insets.getInsets(WindowInsets.Type.systemBars()).top, 0, 0)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(0, insets.systemWindowInsetTop, 0, 0)
            }
            insets
        }
        shell.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(5), dp(4), dp(5))
            background = shape(Color.rgb(15, 15, 18), Color.rgb(48, 48, 54), 0)
        }
        val labels = listOf("⌂\nخانه", "▣\nدستگاه", "◎\nشبکه", "⚒\nابزارها", "⚙\nتنظیمات")
        navViews = labels.mapIndexed { index, title ->
            label(title, 10f, muted, true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(2), dp(4), dp(2), dp(4))
                setOnClickListener { renderTab(index) }
                bottom.addView(this, LinearLayout.LayoutParams(0, dp(54), 1f))
            }
        }
        shell.addView(bottom, LinearLayout.LayoutParams(-1, dp(64)))
        setContentView(shell)
    }

    private fun renderTab(tab: Int) {
        activeTab = tab
        page.removeAllViews()
        navViews.forEachIndexed { index, view ->
            view.setTextColor(if (index == tab) red else muted)
            view.background = if (index == tab) shape(Color.rgb(42, 16, 21), redDeep, 10) else null
        }
        when (tab) {
            1 -> buildDevicePage()
            2 -> buildNetworkPage()
            3 -> buildToolsPage()
            4 -> buildSettingsPage()
            else -> buildHomePage()
        }
    }

    private fun brand() {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(3), dp(2), dp(13))
        }
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.kamandar_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "KAMANDAR"
        }
        row.addView(logo, LinearLayout.LayoutParams(dp(64), dp(64)))
        val names = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        names.addView(label("KAMANDAR", 23f, white, true))
        names.addView(label("V2.0  •  PERFORMANCE COMPANION", 9f, red, true))
        names.addView(label("همراه پایش و ابزارهای بازی", 10f, muted))
        row.addView(names, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(label("●", 13f, Color.rgb(49, 205, 112), true))
        page.addView(row)
    }

    private fun section(value: String) {
        page.addView(label(value, 12f, red, true).apply { setPadding(0, dp(5), 0, dp(9)) })
    }

    private fun addMetrics() {
        val r1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val r2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        cpuText = metric(r1, "CPU", "—", "بار کلی دستگاه")
        ramText = metric(r1, "RAM آزاد", "—", "حافظه در دسترس")
        tempText = metric(r2, "دمای باتری", "—", "حسگر باتری")
        thermalText = metric(r2, "وضعیت حرارتی", "—", "API اندروید")
        page.addView(r1)
        gap(page, 8)
        page.addView(r2)
        gap(page, 8)
        val display = card()
        display.addView(label("نرخ نوسازی نمایشگر", 11f, red, true))
        gap(display, 5)
        refreshText = label("—", 22f, white, true)
        display.addView(refreshText)
        gap(display, 4)
        display.addView(label("این مقدار FPS واقعی بازی نیست.", 10f, muted))
        page.addView(display)
    }

    private fun metric(parent: LinearLayout, title: String, initial: String, sub: String): TextView {
        val c = card()
        c.addView(label(title, 10f, red, true))
        gap(c, 6)
        val value = label(initial, 21f, white, true)
        c.addView(value)
        gap(c, 4)
        c.addView(label(sub, 9f, muted))
        parent.addView(c, LinearLayout.LayoutParams(0, dp(100), 1f).apply {
            if (parent.childCount == 0) marginEnd = dp(4) else marginStart = dp(4)
        })
        return value
    }

    private fun buildHomePage() {
        brand()
        val game = card(true)
        game.addView(label("وضعیت بازی", 12f, red, true))
        gap(game, 5)
        game.addView(label("آماده بررسی و اجرا", 20f, white, true))
        gap(game, 4)
        gameStatus = label(gameLabel, 11f, muted, true)
        game.addView(gameStatus)
        gap(game, 10)
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(button("انتخاب بازی") { chooseGame() }, LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginEnd = dp(4) })
        actions.addView(button("اجرای بازی", true) { launchGame() }, LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginStart = dp(4) })
        game.addView(actions)
        page.addView(game)

        gap(page, 16)
        section("پایش زنده دستگاه")
        addMetrics()

        gap(page, 16)
        section("پروفایل مانیتورینگ")
        addProfileCard()

        gap(page, 16)
        section("شبکه و گزارش جلسه")
        val net = card()
        net.addView(label("آخرین آزمایش اتصال", 12f, white, true))
        gap(net, 5)
        networkText = label(networkReport, 10f, muted)
        net.addView(networkText)
        gap(net, 8)
        net.addView(button("رفتن به آزمایش شبکه") { renderTab(2) })
        page.addView(net)

        gap(page, 8)
        val session = card()
        sessionText = label(sessionStatus(), 11f, white, true)
        session.addView(sessionText)
        gap(session, 8)
        sessionAction = button(if (sessionActive) "پایان جلسه" else "شروع جلسه", true) { toggleSession() }
        session.addView(sessionAction)
        gap(session, 6)
        session.addView(button("مشاهده آخرین گزارش") { showSessionReport() })
        page.addView(session)
        gap(page, 12)
        page.addView(label("KAMANDAR V2.0  •  پایش فقط‌خواندنی  •  بدون تغییر بازی", 9f, muted).apply { gravity = Gravity.CENTER })
    }

    private fun buildDevicePage() {
        brand()
        section("وضعیت سخت‌افزار")
        val items = listOf(
            "CPU" to { cpuText = addDeviceValue() },
            "RAM آزاد" to { ramText = addDeviceValue() },
            "دمای باتری" to { tempText = addDeviceValue() },
            "وضعیت حرارتی" to { thermalText = addDeviceValue() },
            "نرخ نوسازی نمایشگر" to { refreshText = addDeviceValue() }
        )
        items.forEach { (name, assign) ->
            val c = card()
            c.addView(label(name, 11f, red, true))
            gap(c, 5)
            val value = label("—", 21f, white, true)
            c.addView(value)
            assign(value)
            page.addView(c)
            gap(page, 8)
        }
        val note = card()
        note.addView(label("داده‌های غیرقابل‌دسترسی", 12f, amber, true))
        gap(note, 5)
        note.addView(label("FPS اختصاصی بازی و فرکانس GPU در صورت نبود API عمومی قابل‌اتکا نمایش داده نمی‌شوند. هیچ مقدار تخمینی یا ساختگی نشان داده نمی‌شود.", 10f, muted))
        page.addView(note)
        updateMetrics()
    }

    private fun addDeviceValue(): TextView = label("—", 21f, white, true)

    private fun buildNetworkPage() {
        brand()
        section("آزمایش کیفیت اتصال")
        val c = card(true)
        c.addView(label("TCP CONNECT LATENCY", 11f, red, true))
        gap(c, 6)
        networkText = label(networkReport, 16f, white, true)
        c.addView(networkText)
        gap(c, 8)
        c.addView(label("۵ تلاش به مقصد 1.1.1.1:443؛ گزارش شامل کمینه، میانه، بیشینه و تعداد شکست‌هاست. این پینگ سرور Free Fire نیست.", 10f, muted))
        gap(c, 12)
        c.addView(button("شروع آزمایش ۵ مرحله‌ای", true) { runNetworkTest() })
        page.addView(c)
        gap(page, 10)
        val status = card()
        status.addView(label("وضعیت اتصال دستگاه", 12f, red, true))
        gap(status, 5)
        status.addView(label(networkType(), 12f, white))
        page.addView(status)
    }

    private fun buildToolsPage() {
        brand()
        section("ابزارهای بازی")
        val touch = card()
        touch.addView(label("Touch Lab", 15f, white, true))
        gap(touch, 5)
        touch.addView(label("تست لمس چندانگشتی، تعداد ضربه‌ها و بیشترین لمس هم‌زمان؛ بدون تغییر حساسیت بازی.", 10f, muted))
        gap(touch, 9)
        touch.addView(button("باز کردن Touch Lab", true) { startActivity(Intent(this, TouchLabActivity::class.java)) })
        page.addView(touch)
        gap(page, 9)
        val game = card()
        game.addView(label("بررسی اجرای بازی", 14f, white, true))
        gap(game, 5)
        game.addView(label("بررسی نصب بودن برنامه انتخاب‌شده و باز کردن Launch Intent.", 10f, muted))
        gap(game, 9)
        game.addView(button("انتخاب / بررسی Free Fire") { chooseGame() })
        page.addView(game)
        gap(page, 9)
        val report = card()
        report.addView(label("گزارش جلسه", 14f, white, true))
        gap(report, 5)
        report.addView(label("گزارش CPU و دمای باتری به‌صورت محلی روی دستگاه.", 10f, muted))
        gap(report, 9)
        report.addView(button("مشاهده گزارش") { showSessionReport() })
        page.addView(report)
    }

    private fun buildSettingsPage() {
        brand()
        section("تنظیمات")
        addProfileCard()
        gap(page, 9)
        val privacy = card()
        privacy.addView(label("حریم خصوصی", 14f, white, true))
        gap(privacy, 6)
        privacy.addView(label("گزارش جلسه و انتخاب بازی فقط روی همین دستگاه ذخیره می‌شوند. داده‌ای به سرور KAMANDAR ارسال نمی‌شود.", 10f, muted))
        gap(privacy, 9)
        privacy.addView(button("پاک کردن گزارش جلسه") { clearSessionReport() })
        page.addView(privacy)
        gap(page, 9)
        val about = card()
        about.addView(label("KAMANDAR V2.0.0", 14f, white, true))
        gap(about, 5)
        about.addView(label("Android 8.0 به بالا · طراحی مشکی/قرمز · پشتیبانی پایه بدون Root", 10f, muted))
        page.addView(about)
    }

    private fun addProfileCard() {
        val c = card()
        profileText = label(profileDescription(), 11f, white, true)
        c.addView(profileText)
        gap(c, 9)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("LOW LOAD", "BALANCED", "LIVE").forEach { name ->
            row.addView(button(name, name == profile) { setProfile(name) }, LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                if (name != "LOW LOAD") marginStart = dp(3)
                if (name != "LIVE") marginEnd = dp(3)
            })
        }
        c.addView(row)
        gap(c, 6)
        c.addView(label("پروفایل فقط سرعت نمونه‌برداری خود برنامه را عوض می‌کند؛ تنظیمات CPU/GPU یا بازی تغییر نمی‌کند.", 9f, muted))
        page.addView(c)
    }

    private fun setProfile(name: String) {
        profile = name
        interval = intervalFor(name)
        prefs.edit().putString("profile", name).apply()
        handler.removeCallbacks(sampler)
        handler.post(sampler)
        renderTab(activeTab)
    }

    private fun profileDescription() = when (profile) {
        "LOW LOAD" -> "LOW LOAD · نمونه‌برداری هر ۵ ثانیه"
        "LIVE" -> "LIVE · نمونه‌برداری هر ۱٫۵ ثانیه"
        else -> "BALANCED · نمونه‌برداری هر ۲٫۵ ثانیه"
    }

    private fun intervalFor(name: String) = when (name) {
        "LOW LOAD" -> 5000L
        "LIVE" -> 1500L
        else -> 2500L
    }

    private fun updateMetrics() {
        cpu = readCpuUsage()
        val memory = ActivityManager.MemoryInfo()
        (getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memory)
        ramGb = memory.availMem / (1024.0 * 1024.0 * 1024.0)
        val battery = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val rawTemp = battery?.getIntExtra("temperature", -1) ?: -1
        batteryTemp = if (rawTemp > 0) rawTemp / 10.0 else null
        thermal = if (Build.VERSION.SDK_INT >= 29) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            when (pm.currentThermalStatus) {
                PowerManager.THERMAL_STATUS_NONE -> "NORMAL"
                PowerManager.THERMAL_STATUS_LIGHT -> "LIGHT"
                PowerManager.THERMAL_STATUS_MODERATE -> "MODERATE"
                PowerManager.THERMAL_STATUS_SEVERE -> "SEVERE"
                PowerManager.THERMAL_STATUS_CRITICAL -> "CRITICAL"
                PowerManager.THERMAL_STATUS_EMERGENCY -> "EMERGENCY"
                PowerManager.THERMAL_STATUS_SHUTDOWN -> "SHUTDOWN"
                else -> "UNKNOWN"
            }
        } else "N/A"
        @Suppress("DEPRECATION")
        refreshHz = windowManager.defaultDisplay.refreshRate

        if (::cpuText.isInitialized) cpuText.text = cpu?.let { "$it%" } ?: "N/A"
        if (::ramText.isInitialized) ramText.text = ramGb?.let { String.format(Locale.US, "%.1f GB", it) } ?: "N/A"
        if (::tempText.isInitialized) tempText.text = batteryTemp?.let { String.format(Locale.US, "%.1f°C", it) } ?: "N/A"
        if (::thermalText.isInitialized) thermalText.text = thermal
        if (::refreshText.isInitialized) refreshText.text = refreshHz?.let { String.format(Locale.US, "%.0f Hz", it) } ?: "N/A"
    }

    private fun readCpuUsage(): Int? {
        return try {
            val line = File("/proc/stat").bufferedReader().use { it.readLine() } ?: return null
            val v = line.trim().split(Regex("\\s+")).drop(1).map { it.toLong() }
            if (v.size < 4) return null
            val total = v.sum()
            val idle = v[3] + (v.getOrNull(4) ?: 0L)
            val old = previousCpu
            previousCpu = total to idle
            if (old == null) null else {
                val totalDelta = total - old.first
                val idleDelta = idle - old.second
                if (totalDelta <= 0) null else (((totalDelta - idleDelta).toDouble() / totalDelta) * 100).roundToInt().coerceIn(0, 100)
            }
        } catch (_: Exception) { null }
    }

    private fun appsWithLauncher(): List<Pair<String, String>> = try {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        packageManager.queryIntentActivities(intent, 0)
            .mapNotNull { item ->
                val pkg = item.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == packageName) return@mapNotNull null
                pkg to (item.loadLabel(packageManager)?.toString() ?: pkg)
            }.distinctBy { it.first }.sortedBy { it.second.lowercase(Locale.ROOT) }
    } catch (_: Exception) { emptyList() }

    private fun normalFreeFire(item: Pair<String, String>): Boolean {
        val pkg = item.first.lowercase(Locale.ROOT)
        val title = item.second.lowercase(Locale.ROOT)
        val matches = title.contains("free fire") || title.contains("garena free") || pkg.contains("freefire")
        return matches && !title.contains("max") && !pkg.contains("freefiremax")
    }

    private fun detectGame() {
        val saved = gamePackage
        if (!saved.isNullOrBlank() && packageManager.getLaunchIntentForPackage(saved) != null) {
            if (::gameStatus.isInitialized) gameStatus.text = gameLabel
            return
        }
        val options = appsWithLauncher().filter { normalFreeFire(it) }
        if (options.size == 1) saveGame(options[0].first, options[0].second)
        else if (options.size > 1) showGameOptions(options)
        else if (::gameStatus.isInitialized) gameStatus.text = "Free Fire معمولی پیدا نشد؛ انتخاب دستی را بزن."
    }

    private fun chooseGame() {
        val options = appsWithLauncher().filter { normalFreeFire(it) }
        if (options.isEmpty()) {
            AlertDialog.Builder(this).setTitle("Free Fire پیدا نشد")
                .setMessage("نسخه معمولی Free Fire باید نصب باشد و آیکون اجرای آن در فهرست برنامه‌ها دیده شود. KAMANDAR فایل بازی را تغییر نمی‌دهد.")
                .setPositiveButton("باشه", null).show()
        } else showGameOptions(options)
    }

    private fun showGameOptions(options: List<Pair<String, String>>) {
        AlertDialog.Builder(this).setTitle("انتخاب Free Fire")
            .setItems(options.map { it.second }.toTypedArray()) { _, index ->
                saveGame(options[index].first, options[index].second)
            }.setNegativeButton("لغو", null).show()
    }

    private fun saveGame(pkg: String, name: String) {
        gamePackage = pkg
        gameLabel = name
        prefs.edit().putString("game_package", pkg).putString("game_label", name).apply()
        if (::gameStatus.isInitialized) gameStatus.text = name
    }

    private fun launchGame() {
        val pkg = gamePackage
        if (pkg.isNullOrBlank()) { chooseGame(); return }
        val launch = packageManager.getLaunchIntentForPackage(pkg)
        if (launch == null) {
            gamePackage = null
            if (::gameStatus.isInitialized) gameStatus.text = "بازی در دسترس نیست؛ دوباره انتخاب کن."
            return
        }
        try { startActivity(launch) } catch (_: Exception) {
            AlertDialog.Builder(this).setMessage("اجرای بازی ممکن نشد؛ نصب برنامه را بررسی کن.")
                .setPositiveButton("باشه", null).show()
        }
    }

    private fun runNetworkTest() {
        if (networkRunning) return
        networkRunning = true
        if (::networkText.isInitialized) networkText.text = "در حال اجرای ۵ آزمایش…"
        io.execute {
            val values = mutableListOf<Long>()
            var failures = 0
            repeat(5) { index ->
                val start = System.nanoTime()
                try {
                    Socket().use { it.connect(InetSocketAddress("1.1.1.1", 443), 2200) }
                    values.add(((System.nanoTime() - start) / 1_000_000.0).roundToInt().toLong())
                } catch (_: Exception) { failures++ }
                if (index < 4) {
                    try { Thread.sleep(250) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
                }
            }
            val sorted = values.sorted()
            val result = if (sorted.isEmpty()) "ناموفق · ۵ از ۵ تلاش شکست خورد" else {
                val median = if (sorted.size % 2 == 1) sorted[sorted.size / 2].toDouble()
                    else (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
                String.format(Locale.US, "کمینه %d ms · میانه %.0f ms · بیشینه %d ms · شکست %d/5",
                    sorted.first(), median, sorted.last(), failures)
            }
            runOnUiThread {
                networkRunning = false
                networkReport = result
                prefs.edit().putString("network_report", result).apply()
                if (!isFinishing && ::networkText.isInitialized) networkText.text = result
            }
        }
    }

    private fun networkType(): String {
        return try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork ?: return "اتصال فعالی شناسایی نشد"
            val caps = cm.getNetworkCapabilities(network) ?: return "اطلاعات شبکه در دسترس نیست"
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi‑Fi فعال است"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "دیتای موبایل فعال است"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet فعال است"
                else -> "اتصال شبکه فعال است"
            }
        } catch (_: Exception) { "اطلاعات شبکه در دسترس نیست" }
    }

    private fun toggleSession() {
        if (sessionActive) stopSession() else startSession()
        renderTab(activeTab)
    }

    private fun startSession() {
        sessionActive = true
        sessionStart = SystemClock.elapsedRealtime()
        sessionCpuSum = 0
        sessionCpuCount = 0
        sessionPeakTemp = Double.NaN
        sessionSamples = 0
        prefs.edit().putBoolean("session_active", true)
            .putLong("session_cpu_sum", 0).putInt("session_cpu_count", 0)
            .putInt("session_samples", 0).putLong("session_peak_temp_x10", -1).apply()
        recordSessionSample()
    }

    private fun recordSessionSample() {
        sessionSamples++
        cpu?.let { sessionCpuSum += it; sessionCpuCount++ }
        batteryTemp?.let { t -> sessionPeakTemp = if (sessionPeakTemp.isNaN()) t else maxOf(sessionPeakTemp, t) }
        prefs.edit().putLong("session_cpu_sum", sessionCpuSum)
            .putInt("session_cpu_count", sessionCpuCount)
            .putInt("session_samples", sessionSamples)
            .putLong("session_peak_temp_x10", if (sessionPeakTemp.isNaN()) -1 else (sessionPeakTemp * 10).roundToInt().toLong())
            .apply()
    }

    private fun stopSession() {
        val seconds = ((SystemClock.elapsedRealtime() - sessionStart) / 1000).coerceAtLeast(0)
        val avg = if (sessionCpuCount > 0) String.format(Locale.US, "%.1f%%", sessionCpuSum.toDouble() / sessionCpuCount) else "N/A"
        val peak = if (sessionPeakTemp.isNaN()) "N/A" else String.format(Locale.US, "%.1f°C", sessionPeakTemp)
        sessionReport = "مدت " + formatDuration(seconds) + " · میانگین CPU " + avg + " · بیشینه دمای باتری " + peak + " · نمونه‌ها " + sessionSamples
        sessionActive = false
        prefs.edit().putBoolean("session_active", false).putString("session_report", sessionReport)
            .remove("session_cpu_sum").remove("session_cpu_count").remove("session_samples").remove("session_peak_temp_x10").apply()
    }

    private fun recoverInterruptedSession() {
        if (!prefs.getBoolean("session_active", false)) return
        val sum = prefs.getLong("session_cpu_sum", 0)
        val count = prefs.getInt("session_cpu_count", 0)
        val samples = prefs.getInt("session_samples", 0)
        val temp = prefs.getLong("session_peak_temp_x10", -1)
        val avg = if (count > 0) String.format(Locale.US, "%.1f%%", sum.toDouble() / count) else "N/A"
        val peak = if (temp >= 0) String.format(Locale.US, "%.1f°C", temp / 10.0) else "N/A"
        sessionReport = "جلسه ناتمام (برنامه بسته شد) · میانگین CPU " + avg + " · بیشینه دمای باتری " + peak + " · نمونه‌ها " + samples
        prefs.edit().putBoolean("session_active", false).putString("session_report", sessionReport).apply()
    }

    private fun sessionStatus() = if (sessionActive) "جلسه در حال ثبت است؛ نمونه‌برداری فقط وقتی KAMANDAR باز است." else "گزارش جلسه فقط روی همین دستگاه ذخیره می‌شود."

    private fun showSessionReport() {
        AlertDialog.Builder(this).setTitle("آخرین گزارش جلسه").setMessage(sessionReport)
            .setPositiveButton("بستن", null).setNeutralButton("پاک کردن") { _, _ -> clearSessionReport() }.show()
    }

    private fun clearSessionReport() {
        sessionReport = "هنوز گزارشی ثبت نشده"
        prefs.edit().remove("session_report").apply()
        AlertDialog.Builder(this).setMessage("گزارش محلی پاک شد.").setPositiveButton("باشه", null).show()
    }

    private fun formatDuration(seconds: Long): String {
        val hours = seconds / 3600
        val minutes = (seconds % 3600) / 60
        val sec = seconds % 60
        return if (hours > 0) String.format(Locale.US, "%d:%02d:%02d", hours, minutes, sec)
            else String.format(Locale.US, "%02d:%02d", minutes, sec)
    }
}

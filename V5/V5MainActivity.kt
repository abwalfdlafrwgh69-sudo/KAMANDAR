package com.kamandar.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.*
import com.kamandar.app.data.SessionStore
import com.kamandar.app.monitor.DeviceMetricsReader
import com.kamandar.app.monitor.FpsOverlayService
import com.kamandar.app.monitor.MonitoringService
import com.kamandar.app.system.V5RootController
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class V5MainActivity : Activity() {
    private val bg = Color.rgb(7, 9, 14)
    private val panel = Color.rgb(18, 22, 31)
    private val panel2 = Color.rgb(27, 33, 45)
    private val red = Color.rgb(245, 55, 75)
    private val white = Color.rgb(244, 247, 252)
    private val muted = Color.rgb(157, 168, 185)
    private val green = Color.rgb(66, 216, 153)
    private val amber = Color.rgb(255, 193, 77)
    private val io = Executors.newSingleThreadExecutor()
    private lateinit var rooter: V5RootController
    private lateinit var store: SessionStore
    private lateinit var metrics: DeviceMetricsReader
    private lateinit var root: LinearLayout
    private lateinit var host: FrameLayout
    private var tab = 0
    private var profile = "متعادل"
    private var focus = false
    private var alerts = true
    private var activeId: Long? = null
    private var pendingGame: Pair<String, String>? = null
    private var dpiInput: EditText? = null
    private var dpiInfo: TextView? = null
    private var rootInfo: TextView? = null
    private var metricsInfo: TextView? = null
    private var thermalInfo: TextView? = null
    private var networkInfo: TextView? = null
    private var historyInfo: TextView? = null
    private var lastThermalWarning = -1
    private var resumed = false
    private val overlayRequest = 5501

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        window.statusBarColor = bg
        window.navigationBarColor = bg
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        rooter = V5RootController(this)
        store = SessionStore(this)
        metrics = DeviceMetricsReader(this)
        val p = getSharedPreferences("kamandar_v5", MODE_PRIVATE)
        profile = p.getString("profile", "متعادل") ?: "متعادل"
        focus = p.getBoolean("focus_mode", false)
        alerts = p.getBoolean("thermal_alerts", true)
        activeId = p.getLong("active_session_id", -1L).takeIf { it > 0L }
        if (activeId?.let { store.getSessionStatus(it) != "ACTIVE" } == true) {
            activeId = null
            p.edit().remove("active_session_id").apply()
        }
        store.recoverInterruptedSessions(activeId)
        buildShell()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        pendingGame?.let {
            if (Settings.canDrawOverlays(this)) {
                pendingGame = null
                startGame(it.first, it.second)
            }
        }
        refreshReadings()
    }

    override fun onPause() { resumed = false; super.onPause() }
    override fun onDestroy() {
        io.shutdownNow()
        try { store.close() } catch (_: Exception) {}
        super.onDestroy()
    }

    private fun buildShell() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(bg)
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(18), dp(12), dp(18), dp(12))
        }
        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(txt("KAMANDAR", 22f, white, true))
            addView(txt("نسخه ۵ • همراه هوشمند بازی", 10f, muted))
        }
        top.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(txt("V5", 13f, white, true).apply {
            gravity = Gravity.CENTER
            background = shape(red, 12, null)
            setPadding(dp(12), dp(7), dp(12), dp(7))
        })
        root.addView(top)
        host = FrameLayout(this)
        root.addView(host, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(LinearLayout(this).apply {
            tag = "bottom_nav"
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(7), dp(6), dp(7), dp(7))
            setBackgroundColor(Color.rgb(12, 15, 22))
        })
        setContentView(root)
        showTab(0)
    }

    private fun showTab(next: Int) {
        tab = next.coerceIn(0, 3)
        host.removeAllViews()
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(15), dp(8), dp(15), dp(18))
        }
        when (tab) {
            0 -> home(body)
            1 -> game(body)
            2 -> display(body)
            else -> tools(body)
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(bg)
            addView(body)
        }
        host.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        val nav = root.findViewWithTag<LinearLayout>("bottom_nav")
        nav.removeAllViews()
        listOf("خانه", "بازی", "نمایشگر", "ابزارها").forEachIndexed { index, title ->
            nav.addView(btn(title, index == tab, true) { showTab(index) },
                LinearLayout.LayoutParams(0, dp(47), 1f).apply { marginStart = dp(3); marginEnd = dp(3) })
        }
        scroll.alpha = 0f
        scroll.translationY = dp(7).toFloat()
        scroll.animate().alpha(1f).translationY(0f).setDuration(210L).start()
    }

    private fun home(body: LinearLayout) {
        body.addView(card().apply {
            addView(txt("مرکز کنترل گیمینگ", 21f, white, true))
            addView(txt("پایش گوشی، مقیاس نمایشگر و گزارش عملکرد", 11f, muted).apply { setPadding(0, dp(5), 0, dp(12)) })
            addView(txt("عملکرد پایدار • بدون تغییر فایل‌های بازی", 10f, red, true).apply { setPadding(0, 0, 0, dp(12)) })
            addView(btn("اجرای Free Fire همراه FPS شناور", true) { chooseGame() }, full())
        })
        body.addView(section("وضعیت زنده دستگاه", "خوانش از اطلاعاتی که سیستم در اختیار برنامه می‌گذارد"))
        body.addView(card().apply {
            metricsInfo = txt("در حال خواندن اطلاعات…", 12f, white, true)
            thermalInfo = txt("وضعیت حرارتی: در حال بررسی…", 12f, green, true)
            addView(metricsInfo)
            addView(thermalInfo.apply { setPadding(0, dp(10), 0, 0) })
            addView(txt("محافظت حرارتی خود سیستم همیشه فعال می‌ماند.", 10f, muted).apply { setPadding(0, dp(8), 0, 0) })
        })
        body.addView(section("دسترسی سریع", "از منوی ثابت پایین صفحه استفاده کن"))
        body.addView(card().apply {
            addView(btn("تنظیم DPI از ۱۰۰ تا ۱۰۰۰", false) { showTab(2) }, full())
            addView(btn("پروفایل بازی و FPS", false) { showTab(1) }, full().apply { topMargin = dp(7) })
            addView(btn("هشدار دما و گزارش‌ها", false) { showTab(3) }, full().apply { topMargin = dp(7) })
        })
    }

    private fun game(body: LinearLayout) {
        body.addView(section("پروفایل بازی", "پروفایل‌ها فقط نرخ پایش KAMANDAR را تنظیم می‌کنند."))
        body.addView(card().apply {
            val row = LinearLayout(this@V5MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
            }
            listOf("عملکرد بالا", "متعادل", "کم‌مصرف").forEach { value ->
                row.addView(btn(value, profile == value, true) {
                    profile = value
                    getSharedPreferences("kamandar_v5", MODE_PRIVATE).edit().putString("profile", value).apply()
                    showTab(1)
                }, LinearLayout.LayoutParams(0, dp(45), 1f).apply { marginStart = dp(3); marginEnd = dp(3) })
            }
            addView(row)
            addView(btn(if (focus) "حالت تمرکز: روشن" else "فعال‌کردن حالت تمرکز", focus) {
                focus = !focus
                getSharedPreferences("kamandar_v5", MODE_PRIVATE).edit().putBoolean("focus_mode", focus).apply()
                showTab(1)
            }, full().apply { topMargin = dp(8) })
            addView(txt("حالت تمرکز فقط فعالیت پس‌زمینهٔ خود KAMANDAR را کاهش می‌دهد.", 10f, muted).apply { setPadding(0, dp(7), 0, 0) })
        })
        body.addView(section("نمایشگر شناور FPS", "مجوز پنجره شناور و روت برای خواندن شمارنده‌های فریم لازم است."))
        body.addView(card().apply {
            addView(txt(if (Settings.canDrawOverlays(this@V5MainActivity)) "مجوز شناور: فعال" else "مجوز شناور: هنوز فعال نشده", 12f, if (Settings.canDrawOverlays(this@V5MainActivity)) green else amber, true))
            addView(btn("بازکردن صفحهٔ مجوز شناور", false) { requestOverlay() }, full().apply { topMargin = dp(8) })
            addView(btn("انتخاب Free Fire و شروع FPS", true) { chooseGame() }, full().apply { topMargin = dp(7) })
            addView(btn("توقف نمایشگر FPS", false) { stopFps() }, full().apply { topMargin = dp(7) })
            addView(txt("FPS از آمار فریم SurfaceFlinger خوانده می‌شود. اگر گوشی داده ندهد، عدد ساختگی نمایش داده نخواهد شد.", 10f, muted).apply { setPadding(0, dp(8), 0, 0) })
        })
        body.addView(section("جلسهٔ پایش", "با اعلان دائمی و امکان توقف"))
        body.addView(card().apply {
            addView(txt(if (activeId != null) "جلسه فعال است" else "جلسه‌ای فعال نیست", 12f, if (activeId != null) green else muted, true))
            addView(btn("توقف جلسهٔ پایش", false) { stopSession() }, full().apply { topMargin = dp(8) })
        })
    }

    private fun display(body: LinearLayout) {
        body.addView(section("مقیاس نمایشگر", "اعمال DPI با روت؛ مقدار قبلی پیش از تغییر ذخیره می‌شود."))
        body.addView(card().apply {
            rootInfo = txt("وضعیت روت: بررسی نشده", 12f, amber, true)
            dpiInfo = txt("تراکم فعلی: خوانده نشده", 11f, muted).apply { setPadding(0, dp(7), 0, dp(10)) }
            addView(rootInfo); addView(dpiInfo)
            dpiInput = EditText(this@V5MainActivity).apply {
                setSingleLine(true)
                inputType = InputType.TYPE_CLASS_NUMBER
                hint = "عدد دلخواه از ۱۰۰ تا ۱۰۰۰"
                textSize = 16f
                gravity = Gravity.CENTER
                textDirection = View.TEXT_DIRECTION_LTR
                setTextColor(white); setHintTextColor(muted)
                setPadding(dp(10), dp(4), dp(10), dp(4))
                background = shape(panel2, 12, red)
            }
            addView(dpiInput, LinearLayout.LayoutParams(-1, dp(50)))
            val row = LinearLayout(this@V5MainActivity).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
            row.addView(btn("بررسی روت و DPI", false) { readDpi() }, LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginEnd = dp(4) })
            row.addView(btn("اعمال DPI", true) { applyDpi() }, LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginStart = dp(4) })
            addView(row, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(8) })
            addView(btn("بازگردانی DPI قبلی", false) { restoreDpi() }, full().apply { topMargin = dp(7) })
        })
        body.addView(section("انیمیشن‌های اندروید", "سه مقیاس انیمیشن روی صفر قرار می‌گیرند"))
        body.addView(card().apply {
            addView(txt("• انیمیشن پنجره\\n• انیمیشن جابه‌جایی\\n• مدت انیمیشن‌ساز", 12f, muted).apply { setPadding(0, 0, 0, dp(10)) })
            addView(btn("اعمال هر سه گزینه روی ۰x", true) { animationsZero() }, full())
            addView(btn("بازگردانی مقادیر قبلی", false) { animationsRestore() }, full().apply { topMargin = dp(7) })
            addView(txt("مقادیر فعلی قبل از تغییر ذخیره می‌شوند.", 10f, muted).apply { setPadding(0, dp(8), 0, 0) })
        })
    }

    private fun tools(body: LinearLayout) {
        body.addView(section("محافظت حرارتی", "این محافظ در اختیار اندروید و سامسونگ است."))
        body.addView(card().apply {
            addView(txt("محافظت حرارتی سیستم: همیشه روشن", 14f, green, true))
            addView(txt("خاموش‌کردن محافظ سخت‌افزاری ممکن است به گوشی آسیب بزند؛ این برنامه فقط وضعیت و هشدار را مدیریت می‌کند.", 10f, muted).apply { setPadding(0, dp(7), 0, dp(10)) })
            val sw = Switch(this@V5MainActivity).apply {
                text = "هشدار هنگام دمای بالا"
                textSize = 12f
                setTextColor(white)
                isChecked = alerts
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                setOnCheckedChangeListener { _, checked ->
                    alerts = checked
                    getSharedPreferences("kamandar_v5", MODE_PRIVATE).edit().putBoolean("thermal_alerts", checked).apply()
                    Toast.makeText(this@V5MainActivity, if (checked) "هشدار دما فعال شد." else "فقط هشدار برنامه خاموش شد؛ محافظت سیستم روشن است.", Toast.LENGTH_LONG).show()
                }
            }
            addView(sw)
            thermalInfo = txt("وضعیت فعلی: در حال بررسی…", 11f, green).apply { setPadding(0, dp(8), 0, 0) }
            addView(thermalInfo)
        })
        body.addView(section("آزمایش اتصال شبکه", "این آزمایش پینگ سرور Free Fire نیست."))
        body.addView(card().apply {
            networkInfo = txt("آمادهٔ آزمایش", 12f, white, true)
            addView(networkInfo)
            addView(btn("اجرای ۵ آزمایش اتصال", true) { networkTest() }, full().apply { topMargin = dp(8) })
        })
        body.addView(section("خلاصهٔ جلسات", "گزارش‌های ذخیره‌شده روی همین گوشی"))
        body.addView(card().apply {
            historyInfo = txt("در حال خواندن سابقه…", 11f, muted)
            addView(historyInfo)
            addView(btn("به‌روزرسانی سابقه", false) { history() }, full().apply { topMargin = dp(8) })
        })
        body.addView(section("محدودیت‌ها", "گزارش شفاف امکانات برنامه"))
        body.addView(card().apply {
            addView(txt("• عدم تغییر فایل یا پردازش بازی\\n• عدم اجرای ماکرو یا لمس خودکار\\n• عدم اورکلاک یا خاموش‌کردن محافظ دما\\n• عدم بستن اجباری برنامه‌های دیگر\\n• نمایش FPS فقط در صورت دریافت دادهٔ واقعی", 11f, muted))
        })
        history()
    }

    private fun chooseGame() {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(intent, 0).mapNotNull {
            val label = it.loadLabel(packageManager)?.toString() ?: return@mapNotNull null
            val pkg = it.activityInfo.packageName
            if (label.contains("Free Fire", true) || pkg.contains("freefire", true)) pkg to label else null
        }.distinctBy { it.first }
        if (apps.isEmpty()) {
            Toast.makeText(this, "برنامهٔ Free Fire پیدا نشد.", Toast.LENGTH_LONG).show()
            return
        }
        val choose: (Int) -> Unit = { i ->
            val chosen = apps[i]
            if (!Settings.canDrawOverlays(this)) {
                pendingGame = chosen
                requestOverlay()
            } else startGame(chosen.first, chosen.second)
        }
        if (apps.size == 1) choose(0) else AlertDialog.Builder(this)
            .setTitle("انتخاب بازی").setItems(apps.map { it.second }.toTypedArray()) { _, i -> choose(i) }
            .setNegativeButton("انصراف", null).show()
    }

    private fun requestOverlay() {
        if (Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "مجوز پنجره شناور فعال است.", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")), overlayRequest)
        } catch (_: Exception) {
            Toast.makeText(this, "صفحهٔ مجوز شناور باز نشد.", Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Retained for API compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == overlayRequest) {
            if (Settings.canDrawOverlays(this)) {
                pendingGame?.let { pendingGame = null; startGame(it.first, it.second) }
            } else {
                pendingGame = null
                Toast.makeText(this, "برای نمایش FPS باید مجوز شناور فعال شود.", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun startGame(pkg: String, gameName: String) {
        try {
            val fps = Intent(this, FpsOverlayService::class.java).apply {
                action = FpsOverlayService.ACTION_START
                putExtra(FpsOverlayService.EXTRA_GAME_PACKAGE, pkg)
            }
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(fps) else startService(fps)
            if (activeId == null) {
                val id = store.createSession(gameName, "FOREGROUND", profile)
                activeId = id
                getSharedPreferences("kamandar_v5", MODE_PRIVATE).edit().putLong("active_session_id", id).apply()
                val monitor = Intent(this, MonitoringService::class.java).apply {
                    action = MonitoringService.ACTION_START
                    putExtra(MonitoringService.EXTRA_SESSION_ID, id)
                    putExtra(MonitoringService.EXTRA_SAMPLE_INTERVAL, if (focus) 10000L else when (profile) {
                        "عملکرد بالا" -> 2500L
                        "کم‌مصرف" -> 6500L
                        else -> 4000L
                    })
                }
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(monitor) else startService(monitor)
            }
            val launch = packageManager.getLaunchIntentForPackage(pkg)
            if (launch == null) {
                Toast.makeText(this, "اجرای بازی ممکن نشد.", Toast.LENGTH_LONG).show()
                return
            }
            Toast.makeText(this, "FPS شناور شروع شد؛ اگر SurfaceFlinger داده بدهد، مقدار واقعی دیده می‌شود.", Toast.LENGTH_LONG).show()
            startActivity(launch)
        } catch (e: Exception) {
            Toast.makeText(this, "شروع پایش ناموفق بود: " + e.javaClass.simpleName, Toast.LENGTH_LONG).show()
        }
    }

    private fun stopFps() {
        try {
            startService(Intent(this, FpsOverlayService::class.java).setAction(FpsOverlayService.ACTION_STOP))
            Toast.makeText(this, "درخواست توقف FPS ارسال شد.", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) { Toast.makeText(this, "توقف FPS ممکن نشد.", Toast.LENGTH_SHORT).show() }
    }

    private fun stopSession() {
        if (activeId == null) { Toast.makeText(this, "جلسه‌ای فعال نیست.", Toast.LENGTH_SHORT).show(); return }
        startService(Intent(this, MonitoringService::class.java).setAction(MonitoringService.ACTION_STOP))
        activeId = null
        getSharedPreferences("kamandar_v5", MODE_PRIVATE).edit().remove("active_session_id").apply()
        Toast.makeText(this, "درخواست توقف جلسه ارسال شد.", Toast.LENGTH_SHORT).show()
        showTab(1)
    }

    private fun readDpi() {
        dpiInfo?.text = "در حال خواندن DPI…"
        io.execute {
            val (state, result) = rooter.readDensity()
            runOnUiThread {
                rootInfo?.text = if (result.success) "دسترسی روت: فعال" else "دسترسی روت ناموفق: " + result.output
                dpiInfo?.text = if (state != null) "فیزیکی: " + state.physical + " | اعمال‌شده: " + state.override + " | مؤثر: " + state.effective else result.output
                state?.effective?.let { dpiInput?.setText(it.toString()) }
            }
        }
    }

    private fun applyDpi() {
        val value = dpiInput?.text?.toString()?.toIntOrNull()
        if (value == null || value !in 100..1000) { dpiInfo?.text = "عدد معتبر بین ۱۰۰ تا ۱۰۰۰ وارد کن."; return }
        io.execute {
            val result = rooter.applyDensity(value)
            runOnUiThread {
                dpiInfo?.text = if (result.success) "DPI روی $value اعمال شد." else "اعمال ناموفق بود: " + result.output
                Toast.makeText(this, dpiInfo?.text, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun restoreDpi() {
        io.execute {
            val result = rooter.restoreDensity()
            runOnUiThread {
                dpiInfo?.text = if (result.success) "DPI قبلی بازگردانی شد." else result.output
                Toast.makeText(this, dpiInfo?.text, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun animationsZero() {
        io.execute {
            val r = rooter.applyZeroAnimations()
            runOnUiThread { Toast.makeText(this, if (r.success) "هر سه مقیاس روی ۰x قرار گرفتند." else r.output, Toast.LENGTH_LONG).show() }
        }
    }

    private fun animationsRestore() {
        io.execute {
            val r = rooter.restoreAnimations()
            runOnUiThread { Toast.makeText(this, if (r.success) "مقادیر قبلی انیمیشن بازگردانی شد." else r.output, Toast.LENGTH_LONG).show() }
        }
    }

    private fun refreshReadings() {
        io.execute {
            val sample = try { metrics.capture() } catch (_: Exception) { null }
            val thermal = thermalStatus()
            runOnUiThread {
                if (!resumed) return@runOnUiThread
                val cpu = sample?.cpuPercent?.let { String.format(Locale.US, "%.0f%%", it) } ?: "نامشخص"
                val ram = sample?.ramAvailableMb?.let { String.format(Locale.US, "%.0f MB", it) } ?: "نامشخص"
                val temp = sample?.batteryTempC?.let { String.format(Locale.US, "%.1f°C", it) } ?: "نامشخص"
                val hz = sample?.displayRefreshHz?.let { String.format(Locale.US, "%.0f Hz", it) } ?: "نامشخص"
                metricsInfo?.text = "بار پردازنده: $cpu\\nرم آزاد: $ram\\nدمای باتری: $temp\\nنرخ نوسازی نمایشگر: $hz"
                thermalInfo?.text = "وضعیت حرارتی سیستم: " + thermal.second
                if (alerts && thermal.first >= PowerManager.THERMAL_STATUS_SEVERE && thermal.first != lastThermalWarning) {
                    lastThermalWarning = thermal.first
                    Toast.makeText(this, "هشدار گرما: بازی را متوقف کن و اجازه بده گوشی خنک شود.", Toast.LENGTH_LONG).show()
                }
                if (thermal.first < PowerManager.THERMAL_STATUS_SEVERE) lastThermalWarning = -1
            }
        }
    }

    private fun thermalStatus(): Pair<Int, String> {
        if (Build.VERSION.SDK_INT < 29) return -1 to "پشتیبانی نمی‌شود"
        return try {
            val p = getSystemService(Context.POWER_SERVICE) as PowerManager
            val s = p.currentThermalStatus
            s to when (s) {
                PowerManager.THERMAL_STATUS_NONE -> "عادی"
                PowerManager.THERMAL_STATUS_LIGHT -> "گرمای کم"
                PowerManager.THERMAL_STATUS_MODERATE -> "گرمای متوسط"
                PowerManager.THERMAL_STATUS_SEVERE -> "گرمای زیاد"
                PowerManager.THERMAL_STATUS_CRITICAL -> "بحرانی"
                PowerManager.THERMAL_STATUS_EMERGENCY -> "اضطراری"
                PowerManager.THERMAL_STATUS_SHUTDOWN -> "خاموشی حفاظتی"
                else -> "نامشخص"
            }
        } catch (_: Exception) { -1 to "در دسترس نیست" }
    }

    private fun networkTest() {
        networkInfo?.text = "در حال آزمایش اتصال…"
        io.execute {
            val values = mutableListOf<Long>()
            var failed = 0
            repeat(5) {
                val socket = Socket()
                val start = System.nanoTime()
                try { socket.connect(InetSocketAddress("1.1.1.1", 443), 2500); values.add((System.nanoTime() - start) / 1_000_000L) }
                catch (_: Exception) { failed++ }
                finally { try { socket.close() } catch (_: Exception) {} }
            }
            val sorted = values.sorted()
            runOnUiThread {
                networkInfo?.text = if (sorted.isEmpty()) "آزمایش ناموفق؛ خطا در $failed مورد از ۵." else
                    "میانه: " + sorted[sorted.size / 2] + " ms | بیشترین: " + sorted.last() + " ms\\nخطا: $failed از ۵. این پینگ سرور بازی نیست."
            }
        }
    }

    private fun history() {
        try {
            val items = store.getRecentSessions(5)
            historyInfo?.text = if (items.isEmpty()) "هنوز جلسه‌ای ثبت نشده است." else items.joinToString("\\n\\n") {
                "بازی: " + it.gameName + "\\nوضعیت: " + it.status + "\\nنمونه‌ها: " + it.sampleCount
            }
        } catch (e: Exception) { historyInfo?.text = "خطا در خواندن سابقه: " + e.javaClass.simpleName }
    }

    private fun section(title: String, subtitle: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        addView(txt(title, 15f, white, true))
        addView(txt(subtitle, 10f, muted).apply { setPadding(0, dp(4), 0, dp(9)) })
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
    }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        setPadding(dp(15), dp(14), dp(15), dp(14))
        background = shape(panel, 18, Color.rgb(43, 51, 66))
        elevation = dp(2).toFloat()
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
    }

    private fun txt(value: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        gravity = Gravity.RIGHT
        textDirection = View.TEXT_DIRECTION_RTL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        includeFontPadding = false
        if (bold) typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }

    private fun btn(value: String, active: Boolean, small: Boolean = false, action: () -> Unit) = Button(this).apply {
        text = value
        isAllCaps = false
        textSize = if (small) 10f else 12f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Color.WHITE)
        minHeight = dp(if (small) 41 else 46)
        setPadding(dp(7), dp(4), dp(7), dp(4))
        background = shape(if (active) red else panel2, 13, if (active) Color.rgb(255, 111, 126) else Color.rgb(62, 72, 91))
        stateListAnimator = null
        setOnClickListener {
            animate().scaleX(0.97f).scaleY(0.97f).setDuration(65L).withEndAction {
                animate().scaleX(1f).scaleY(1f).setDuration(100L).start()
            }.start()
            action()
        }
    }

    private fun shape(color: Int, radius: Int, stroke: Int?) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat(); stroke?.let { setStroke(dp(1), it) }
    }
    private fun full() = LinearLayout.LayoutParams(-1, dp(46))
    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
}

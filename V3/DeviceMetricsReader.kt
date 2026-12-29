package com.kamandar.app.monitor

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import android.view.Display
import android.hardware.display.DisplayManager
import com.kamandar.app.data.MetricSample
import java.io.File
import java.util.Locale

class DeviceMetricsReader(private val context: Context) {
    private var previousCpu: Pair<Long, Long>? = null

    fun capture(): MetricSample {
        val cpu = readCpuPercent()
        val memory = readAvailableRamMb()
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val rawTemperature = battery?.getIntExtra("temperature", -1) ?: -1
        val batteryTemperature = if (rawTemperature > 0) rawTemperature / 10.0 else null
        val thermalStatus = readThermalStatus()
        val headroom = readThermalHeadroom()
        val refresh = readDisplayRefresh()
        return MetricSample(
            capturedAt = System.currentTimeMillis(),
            cpuPercent = cpu,
            ramAvailableMb = memory,
            batteryTempC = batteryTemperature,
            thermalStatus = thermalStatus,
            thermalHeadroom = headroom,
            displayRefreshHz = refresh,
            networkType = readNetworkType()
        )
    }

    private fun readCpuPercent(): Double? {
        return try {
            val first = File("/proc/stat").bufferedReader().use { it.readLine() } ?: return null
            val values = first.trim().split(Regex("\\s+")).drop(1).map { it.toLong() }
            if (values.size < 4) return null
            val total = values.sum()
            val idle = values[3] + (values.getOrNull(4) ?: 0L)
            val previous = previousCpu
            previousCpu = total to idle
            if (previous == null) return null
            val totalDelta = total - previous.first
            val idleDelta = idle - previous.second
            if (totalDelta <= 0L) null
            else (((totalDelta - idleDelta).toDouble() / totalDelta) * 100.0).coerceIn(0.0, 100.0)
        } catch (_: Exception) {
            null
        }
    }

    private fun readAvailableRamMb(): Double? {
        return try {
            val info = ActivityManager.MemoryInfo()
            (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(info)
            info.availMem / (1024.0 * 1024.0)
        } catch (_: Exception) {
            null
        }
    }

    private fun readThermalStatus(): String {
        if (Build.VERSION.SDK_INT < 29) return "UNSUPPORTED"
        return try {
            val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            when (power.currentThermalStatus) {
                PowerManager.THERMAL_STATUS_NONE -> "NORMAL"
                PowerManager.THERMAL_STATUS_LIGHT -> "LIGHT"
                PowerManager.THERMAL_STATUS_MODERATE -> "MODERATE"
                PowerManager.THERMAL_STATUS_SEVERE -> "SEVERE"
                PowerManager.THERMAL_STATUS_CRITICAL -> "CRITICAL"
                PowerManager.THERMAL_STATUS_EMERGENCY -> "EMERGENCY"
                PowerManager.THERMAL_STATUS_SHUTDOWN -> "SHUTDOWN"
                else -> "UNKNOWN"
            }
        } catch (_: Exception) {
            "UNAVAILABLE"
        }
    }

    private fun readThermalHeadroom(): Double? {
        if (Build.VERSION.SDK_INT < 30) return null
        return try {
            val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            val value = power.getThermalHeadroom(10)
            if (value.isNaN() || value.isInfinite() || value < 0f) null else value.toDouble()
        } catch (_: Exception) {
            null
        }
    }

    @Suppress("DEPRECATION")
    private fun readDisplayRefresh(): Double? {
        return try {
            val manager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            val display = manager.getDisplay(Display.DEFAULT_DISPLAY) ?: return null
            display.refreshRate.toDouble().takeIf { it > 0.0 }
        } catch (_: Exception) {
            null
        }
    }

    private fun readNetworkType(): String {
        return try {
            val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = manager.activeNetwork ?: return "OFFLINE"
            val caps = manager.getNetworkCapabilities(network) ?: return "UNKNOWN"
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WIFI"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "CELLULAR"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETHERNET"
                else -> "OTHER"
            }
        } catch (_: Exception) {
            "UNKNOWN"
        }
    }
}

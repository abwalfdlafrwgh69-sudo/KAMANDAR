package com.kamandar.app.system

import android.content.Context
import java.util.concurrent.TimeUnit

data class RootResult(val success: Boolean, val output: String)
data class DensityInfo(val physical: Int?, val override: Int?) {
    val effective: Int? get() = override ?: physical
}

class V5RootController(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("kamandar_v5_root_restore", Context.MODE_PRIVATE)

    fun readDensity(): Pair<DensityInfo?, RootResult> {
        val result = runRoot("wm density")
        if (!result.success) return null to result
        val physical = Regex("Physical density:\\s*(\\d+)", RegexOption.IGNORE_CASE).find(result.output)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val override = Regex("Override density:\\s*(\\d+)", RegexOption.IGNORE_CASE).find(result.output)?.groupValues?.getOrNull(1)?.toIntOrNull()
        return DensityInfo(physical, override) to result
    }

    fun applyDensity(dpi: Int): RootResult {
        if (dpi !in 100..1000) return RootResult(false, "مقدار باید بین ۱۰۰ تا ۱۰۰۰ باشد.")
        val (state, status) = readDensity()
        if (!status.success || state == null) return status
        if (!prefs.contains("original_override")) {
            prefs.edit().putBoolean("had_override", state.override != null)
                .putInt("original_override", state.override ?: -1).apply()
        }
        return runRoot("wm density $dpi")
    }

    fun restoreDensity(): RootResult {
        if (!prefs.contains("original_override")) return RootResult(false, "مقدار قبلی ذخیره نشده است.")
        val hadOverride = prefs.getBoolean("had_override", false)
        val original = prefs.getInt("original_override", -1)
        val command = if (hadOverride && original > 0) "wm density $original" else "wm density reset"
        val result = runRoot(command)
        if (result.success) prefs.edit().remove("had_override").remove("original_override").apply()
        return result
    }

    fun applyZeroAnimations(): RootResult {
        val keys = listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale")
        if (!prefs.getBoolean("animations_saved", false)) {
            val saved = keys.associateWith { key ->
                val value = runRoot("settings get global $key")
                if (value.success) value.output.trim().takeIf { it.matches(Regex("[0-9]+(\\.[0-9]+)?")) } ?: "1"
                else "1"
            }
            prefs.edit()
                .putString(keys[0], saved.getValue(keys[0]))
                .putString(keys[1], saved.getValue(keys[1]))
                .putString(keys[2], saved.getValue(keys[2]))
                .putBoolean("animations_saved", true).apply()
        }
        return runRoot("settings put global window_animation_scale 0 && settings put global transition_animation_scale 0 && settings put global animator_duration_scale 0")
    }

    fun restoreAnimations(): RootResult {
        if (!prefs.getBoolean("animations_saved", false)) return RootResult(false, "مقادیر قبلی انیمیشن ذخیره نشده‌اند.")
        val keys = listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale")
        val commands = keys.map { key ->
            val value = prefs.getString(key, "1") ?: "1"
            val safe = if (value.matches(Regex("[0-9]+(\\.[0-9]+)?"))) value else "1"
            "settings put global $key $safe"
        }
        val result = runRoot(commands.joinToString(" && "))
        if (result.success) prefs.edit().remove("animations_saved").remove(keys[0]).remove(keys[1]).remove(keys[2]).apply()
        return result
    }

    private fun runRoot(command: String): RootResult {
        return try {
            val process = ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
            if (!process.waitFor(6, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return RootResult(false, "زمان اجرای دستور روت تمام شد.")
            }
            val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
            RootResult(process.exitValue() == 0, output.ifBlank { if (process.exitValue() == 0) "انجام شد" else "دستور روت ناموفق بود." })
        } catch (error: Exception) {
            RootResult(false, error.javaClass.simpleName + ": " + (error.message ?: "دسترسی روت در دسترس نیست"))
        }
    }
}

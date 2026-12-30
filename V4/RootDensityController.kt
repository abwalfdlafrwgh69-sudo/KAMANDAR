package com.kamandar.app.system

import android.content.Context
import java.util.concurrent.TimeUnit

data class RootCommandResult(val success: Boolean, val output: String)
data class DisplayDensityState(val physicalDpi: Int?, val overrideDpi: Int?) {
    val effectiveDpi: Int? get() = overrideDpi ?: physicalDpi
}

class RootDensityController(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("kamandar_v4_restore", Context.MODE_PRIVATE)

    fun readState(): Pair<DisplayDensityState?, RootCommandResult> {
        val result = runRoot("wm density")
        if (!result.success) return null to result
        val physical = Regex("Physical density:\\s*(\\d+)", RegexOption.IGNORE_CASE)
            .find(result.output)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val override = Regex("Override density:\\s*(\\d+)", RegexOption.IGNORE_CASE)
            .find(result.output)?.groupValues?.getOrNull(1)?.toIntOrNull()
        return DisplayDensityState(physical, override) to result
    }

    fun apply(dpi: Int): RootCommandResult {
        if (dpi !in 300..1000) return RootCommandResult(false, "DPI must be between 300 and 1000.")
        val stateResult = readState()
        val state = stateResult.first
        if (!stateResult.second.success || state == null) return stateResult.second
        if (!prefs.contains("original_override")) {
            prefs.edit()
                .putBoolean("had_override", state.overrideDpi != null)
                .putInt("original_override", state.overrideDpi ?: -1)
                .apply()
        }
        return runRoot("wm density $dpi")
    }

    fun restore(): RootCommandResult {
        if (!prefs.contains("original_override")) {
            return RootCommandResult(false, "No saved display-density snapshot exists.")
        }
        val hadOverride = prefs.getBoolean("had_override", false)
        val original = prefs.getInt("original_override", -1)
        val command = if (hadOverride && original > 0) "wm density $original" else "wm density reset"
        val result = runRoot(command)
        if (result.success) prefs.edit().remove("had_override").remove("original_override").apply()
        return result
    }

    private fun runRoot(command: String): RootCommandResult {
        return try {
            // Commands are fixed or contain only a validated integer. No arbitrary shell input is accepted.
            val process = ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
            val completed = process.waitFor(5, TimeUnit.SECONDS)
            if (!completed) {
                process.destroyForcibly()
                return RootCommandResult(false, "Root command timed out.")
            }
            val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
            RootCommandResult(process.exitValue() == 0, output.ifBlank { if (process.exitValue() == 0) "OK" else "Command failed." })
        } catch (error: Exception) {
            RootCommandResult(false, error.javaClass.simpleName + ": " + (error.message ?: "Root unavailable"))
        }
    }
}

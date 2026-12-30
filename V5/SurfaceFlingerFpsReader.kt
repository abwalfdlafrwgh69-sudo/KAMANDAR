package com.kamandar.app.monitor

data class SurfaceLayerFrames(
    val layerName: String,
    val totalFrames: Long
)

data class FpsReading(
    val fps: Int?,
    val status: String
)

object SurfaceFlingerFpsParser {
    fun parse(output: String, packageName: String): List<SurfaceLayerFrames> {
        if (packageName.isBlank()) return emptyList()
        val markers = Regex("(?m)^\\s*layerName\\s*=\\s*(.+?)\\s*$").findAll(output).toList()
        val result = mutableListOf<SurfaceLayerFrames>()
        markers.forEachIndexed { index, marker ->
            val start = marker.range.last + 1
            val end = if (index + 1 < markers.size) markers[index + 1].range.first else output.length
            val block = output.substring(start, end)
            val layer = marker.groupValues[1].trim()
            if (!layer.contains(packageName, ignoreCase = true)) return@forEachIndexed
            val frames = Regex("(?m)^\\s*totalFrames\\s*=\\s*(\\d+)\\s*$")
                .find(block)?.groupValues?.getOrNull(1)?.toLongOrNull()
            if (frames != null) result.add(SurfaceLayerFrames(layer, frames))
        }
        return result
    }
}

class SurfaceFlingerFpsReader {
    private var previousFrames: Map<String, Long> = emptyMap()
    private var previousAtMs: Long = 0L

    fun reset() {
        previousFrames = emptyMap()
        previousAtMs = 0L
    }

    fun sample(output: String, packageName: String, nowMs: Long): FpsReading {
        val layers = SurfaceFlingerFpsParser.parse(output, packageName)
        if (layers.isEmpty()) return FpsReading(null, "لایهٔ فریم بازی در SurfaceFlinger پیدا نشد")
        val current = layers.associate { it.layerName to it.totalFrames }
        if (previousFrames.isEmpty() || previousAtMs <= 0L) {
            previousFrames = current
            previousAtMs = nowMs
            return FpsReading(null, "در حال اندازه‌گیری فریم‌های بازی…")
        }
        val elapsed = (nowMs - previousAtMs).coerceAtLeast(1L) / 1000.0
        val rates = current.mapNotNull { (name, frames) ->
            val before = previousFrames[name] ?: return@mapNotNull null
            val delta = frames - before
            if (delta < 0L) null else delta / elapsed
        }
        previousFrames = current
        previousAtMs = nowMs
        val best = rates.maxOrNull()
        if (best == null || !best.isFinite() || best <= 0.0) {
            return FpsReading(null, "هنوز فریم تازه‌ای دریافت نشده است")
        }
        return FpsReading(kotlin.math.round(best).toInt().coerceIn(1, 240), "اندازه‌گیری از شمارندهٔ فریم سیستم")
    }
}

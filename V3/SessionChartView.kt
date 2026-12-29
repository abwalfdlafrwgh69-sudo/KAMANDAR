package com.kamandar.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import com.kamandar.app.data.ChartSample
import kotlin.math.max
import kotlin.math.min

class SessionChartView(
    context: Context,
    private var points: List<ChartSample>,
    private val metric: Metric
) : View(context) {
    enum class Metric { CPU, BATTERY_TEMPERATURE, THERMAL_HEADROOM }
    private val red = Color.rgb(239, 42, 59)
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(52, 52, 60); strokeWidth = dp(1f) }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = red; strokeWidth = dp(2.6f); style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(32, 239, 42, 59) }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(163, 163, 174); textSize = dp(10f) }
    private val emptyText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(163, 163, 174); textSize = dp(12f); textAlign = Paint.Align.CENTER
    }

    fun setPoints(next: List<ChartSample>) {
        points = next
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val left = dp(42f)
        val right = width - dp(12f)
        val top = dp(16f)
        val bottom = height - dp(28f)
        if (right <= left || bottom <= top) return
        val values = points.mapNotNull { valueOf(it) }
        if (values.size < 2) {
            for (i in 0..3) {
                val y = top + (bottom - top) * i / 3f
                canvas.drawLine(left, y, right, y, grid)
            }
            canvas.drawText("داده کافی برای رسم نمودار وجود ندارد", width / 2f, height / 2f, emptyText)
            return
        }
        val minValue = min(0.0, values.minOrNull() ?: 0.0)
        val maxValue = max(if (metric == Metric.CPU) 100.0 else 0.01, values.maxOrNull() ?: 1.0)
        val range = (maxValue - minValue).coerceAtLeast(0.01)
        for (i in 0..3) {
            val y = top + (bottom - top) * i / 3f
            canvas.drawLine(left, y, right, y, grid)
            canvas.drawText(String.format("%.1f", maxValue - range * i / 3.0), dp(3f), y + dp(3f), text)
        }
        val path = Path()
        val area = Path()
        values.forEachIndexed { index, value ->
            val x = left + (right - left) * index / (values.size - 1).toFloat()
            val y = bottom - (((value - minValue) / range).toFloat() * (bottom - top))
            if (index == 0) {
                path.moveTo(x, y)
                area.moveTo(x, bottom)
                area.lineTo(x, y)
            } else {
                path.lineTo(x, y)
                area.lineTo(x, y)
            }
        }
        area.lineTo(right, bottom)
        area.close()
        canvas.drawPath(area, fill)
        canvas.drawPath(path, line)
        canvas.drawText("۰", left, height - dp(8f), text)
        canvas.drawText("${points.size} samples", right - dp(68f), height - dp(8f), text)
    }

    private fun valueOf(sample: ChartSample): Double? = when (metric) {
        Metric.CPU -> sample.cpuPercent
        Metric.BATTERY_TEMPERATURE -> sample.batteryTempC
        Metric.THERMAL_HEADROOM -> sample.thermalHeadroom
    }?.takeIf { it.isFinite() }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}

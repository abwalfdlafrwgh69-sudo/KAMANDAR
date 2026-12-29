package com.kamandar.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

/** Abstract animated tactical-console HUD: radar rings, scan sweep and angular accents. */
class CombatHudView(context: Context) : View(context) {
    enum class Motion { COMBAT, STANDARD, REDUCED }

    private val red = Color.rgb(239, 42, 59)
    private val muted = Color.rgb(148, 148, 160)
    private var motion = Motion.COMBAT
    private var startedAt = SystemClock.uptimeMillis()
    private var attached = false

    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(10, 10, 13) }
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(26, 255, 255, 255)
        strokeWidth = dp(0.7f)
    }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(100, 239, 42, 59)
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
    }
    private val sweep = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(80, 239, 42, 59)
        strokeWidth = dp(2f)
    }
    private val accent = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(155, 239, 42, 59)
        strokeWidth = dp(1.4f)
    }
    private val title = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = dp(25f)
        typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)
    }
    private val subtitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = muted
        textSize = dp(9f)
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    private val scanBand = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(28, 239, 42, 59) }

    private val ticker = object : Runnable {
        override fun run() {
            if (!attached || motion == Motion.REDUCED) return
            invalidate()
            postDelayed(this, if (motion == Motion.COMBAT) 34L else 84L)
        }
    }

    fun setMotion(next: Motion) {
        motion = next
        removeCallbacks(ticker)
        if (attached && motion != Motion.REDUCED) post(ticker)
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        attached = true
        if (motion != Motion.REDUCED) post(ticker)
    }

    override fun onDetachedFromWindow() {
        attached = false
        removeCallbacks(ticker)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawRect(0f, 0f, w, h, bg)

        var x = 0f
        while (x <= w) {
            canvas.drawLine(x, 0f, x, h, grid)
            x += dp(28f)
        }
        var y = 0f
        while (y <= h) {
            canvas.drawLine(0f, y, w, y, grid)
            y += dp(28f)
        }

        val elapsed = SystemClock.uptimeMillis() - startedAt
        val sweepY = if (motion == Motion.REDUCED) h * 0.48f
            else (elapsed % 2800L).toFloat() / 2800f * h
        canvas.drawRect(0f, sweepY - dp(9f), w, sweepY + dp(9f), scanBand)
        canvas.drawLine(0f, sweepY, w, sweepY, sweep)

        val cx = w - dp(61f)
        val cy = h * 0.52f
        val radius = minOf(dp(42f), h * 0.34f)
        for (i in 1..3) canvas.drawCircle(cx, cy, radius * i / 3f, ring)
        canvas.drawLine(cx - radius, cy, cx + radius, cy, grid)
        canvas.drawLine(cx, cy - radius, cx, cy + radius, grid)

        val angle = if (motion == Motion.REDUCED) 35.0 else (elapsed % 4200L) * 360.0 / 4200.0
        val radians = Math.toRadians(angle)
        val endX = cx + cos(radians).toFloat() * radius
        val endY = cy + sin(radians).toFloat() * radius
        canvas.drawLine(cx, cy, endX, endY, accent)
        val pulse = if (motion == Motion.REDUCED) 1f else 0.72f + 0.28f * sin(elapsed / 240.0).toFloat()
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb((190 * pulse).toInt(), 255, 48, 60)
        }
        canvas.drawCircle(endX, endY, dp(3f), dot)

        val inset = dp(7f)
        val length = dp(22f)
        canvas.drawLine(inset, inset, inset + length, inset, accent)
        canvas.drawLine(inset, inset, inset, inset + length, accent)
        canvas.drawLine(w - inset, h - inset, w - inset - length, h - inset, accent)
        canvas.drawLine(w - inset, h - inset, w - inset, h - inset - length, accent)

        val energy = Path().apply {
            moveTo(dp(8f), h - dp(19f))
            lineTo(dp(68f), h - dp(22f))
            lineTo(dp(104f), h - dp(15f))
            lineTo(dp(145f), h - dp(19f))
        }
        canvas.drawPath(energy, accent)
        canvas.drawText("KAMANDAR", dp(18f), dp(39f), title)
        canvas.drawText("V3  /  SESSION INTELLIGENCE", dp(19f), dp(57f), subtitle)
        canvas.drawText("LIVE SYSTEM TELEMETRY", dp(19f), h - dp(15f), subtitle)
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}

package com.kamandar.app

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class TouchLabActivity : Activity() {
    private val red = Color.rgb(239, 42, 59)
    private val white = Color.rgb(246, 246, 248)
    private val muted = Color.rgb(163, 163, 174)
    private lateinit var pad: TouchPad

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(8, 8, 10)
        window.navigationBarColor = Color.rgb(8, 8, 10)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(22, 28, 22, 20)
            setBackgroundColor(Color.rgb(8, 8, 10))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        root.addView(TextView(this).apply {
            text = "KAMANDAR V3  /  TOUCH LAB"
            textSize = 19f
            setTextColor(red)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        root.addView(TextView(this).apply {
            text = "تست لمس چندانگشتی، تعداد ضربه‌ها و بیشترین لمس هم‌زمان. داده‌ها فقط در همین صفحه و تا زمان خروج نگهداری می‌شوند."
            textSize = 12f
            setTextColor(muted)
            gravity = Gravity.CENTER
            setPadding(0, 14, 0, 18)
        })
        pad = TouchPad()
        root.addView(pad, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(Button(this).apply {
            text = "RESET COUNTERS"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(red)
                cornerRadius = 28f
            }
            setOnClickListener { pad.reset() }
        }, LinearLayout.LayoutParams(-1, 54).apply { topMargin = 16 })
        root.addView(TextView(this).apply {
            text = "فقط ابزار تشخیصی لمس؛ بدون تغییر تنظیمات یا فایل‌های بازی."
            textSize = 10f
            setTextColor(muted)
            gravity = Gravity.CENTER
            setPadding(0, 13, 0, 0)
        })
        setContentView(root)
    }

    private inner class TouchPad : View(this@TouchLabActivity) {
        private val surface = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(19, 19, 23) }
        private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(48, 48, 56); strokeWidth = 1f }
        private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = red; style = Paint.Style.STROKE; strokeWidth = 3f }
        private val point = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = red }
        private val headline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = white; textSize = 34f; textAlign = Paint.Align.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        private val detail = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = muted; textSize = 22f; textAlign = Paint.Align.CENTER }
        private var taps = 0
        private var active = 0
        private var maxPointers = 0
        private var lastX = -1f
        private var lastY = -1f

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            canvas.drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), 26f, 26f, surface)
            var x = 0f
            while (x < width) { canvas.drawLine(x, 0f, x, height.toFloat(), grid); x += 64f }
            var y = 0f
            while (y < height) { canvas.drawLine(0f, y, width.toFloat(), y, grid); y += 64f }
            canvas.drawRoundRect(RectF(7f, 7f, width - 7f, height - 7f), 22f, 22f, border)
            if (lastX >= 0f && lastY >= 0f) {
                canvas.drawCircle(lastX, lastY, 22f, point)
                val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(75, 239, 42, 59)
                    style = Paint.Style.STROKE
                    strokeWidth = 4f
                }
                canvas.drawCircle(lastX, lastY, 36f, halo)
            }
            canvas.drawText("TOUCH TEST", width / 2f, height / 2f - 68f, headline)
            canvas.drawText("TAPS: $taps    ACTIVE: $active", width / 2f, height / 2f - 8f, detail)
            canvas.drawText("MAX SIMULTANEOUS: $maxPointers", width / 2f, height / 2f + 36f, detail)
            canvas.drawText("Touch anywhere", width / 2f, height / 2f + 95f, detail)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            active = event.pointerCount
            if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) taps++
            maxPointers = maxOf(maxPointers, active)
            if (event.pointerCount > 0) {
                val index = event.actionIndex.coerceIn(0, event.pointerCount - 1)
                lastX = event.getX(index)
                lastY = event.getY(index)
            }
            if (event.actionMasked == MotionEvent.ACTION_POINTER_UP) active = (event.pointerCount - 1).coerceAtLeast(0)
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) active = 0
            invalidate()
            return true
        }

        fun reset() {
            taps = 0
            active = 0
            maxPointers = 0
            lastX = -1f
            lastY = -1f
            invalidate()
        }
    }
}

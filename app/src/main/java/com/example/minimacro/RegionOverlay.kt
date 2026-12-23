package com.example.minimacro

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class RegionOverlay(
    context: Context,
    private val label: String,
    private val onSelected: (Rect?) -> Unit
) : View(context) {

    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val fillPaint = Paint().apply { color = Color.argb(65, 220, 0, 0) }
    private val boxPaint = Paint().apply {
        color = Color.GREEN
        style = Paint.Style.STROKE
        strokeWidth = 6f
    }
    private val textPaint = Paint().apply {
        color = Color.WHITE
        textSize = 44f
        isAntiAlias = true
    }

    private var startX = 0f
    private var startY = 0f
    private var curX = 0f
    private var curY = 0f
    private var dragging = false

    fun show() {
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        wm.addView(this, params)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fillPaint)
        canvas.drawText(label, 40f, 120f, textPaint)
        if (dragging) {
            canvas.drawRect(
                min(startX, curX),
                min(startY, curY),
                max(startX, curX),
                max(startY, curY),
                boxPaint
            )
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.rawX
                startY = event.rawY
                curX = startX
                curY = startY
                dragging = true
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                curX = event.rawX
                curY = event.rawY
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                dragging = false
                wm.removeView(this)
                if (abs(curX - startX) > 15 && abs(curY - startY) > 15) {
                    val rect = Rect(
                        min(startX, curX).toInt(),
                        min(startY, curY).toInt(),
                        max(startX, curX).toInt(),
                        max(startY, curY).toInt()
                    )
                    onSelected(rect)
                } else {
                    onSelected(null)
                }
            }
        }
        return true
    }
}

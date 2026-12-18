package com.jumpjump.ai

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class JumpOverlay(context: Context) {

    interface Listener {
        fun onSwipeRelease(start: Point2D, end: Point2D)
        fun onStopClick()
    }

    var listener: Listener? = null

    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = context.resources.displayMetrics.density
    private val screenW = context.resources.displayMetrics.widthPixels
    private val screenH = context.resources.displayMetrics.heightPixels

    private var attached = false
    private var blocked = false
    private var dragging = false
    private var stopPressed = false
    private var startPt: Point2D? = null
    private var endPt: Point2D? = null
    private var infoText: String = ""

    private val winType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    else
        WindowManager.LayoutParams.TYPE_PHONE

    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        winType,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
    }

    private val view = object : View(context) {
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            drawAll(canvas)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (blocked) return false

            val stopCx = screenW - 42f * density
            val stopCy = 96f * density
            val stopR = 28f * density

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val dx = event.x - stopCx
                    val dy = event.y - stopCy
                    if (dx * dx + dy * dy <= (stopR + 14f * density) * (stopR + 14f * density)) {
                        stopPressed = true
                        invalidate()
                        return true
                    }
                    stopPressed = false
                    dragging = true
                    startPt = Point2D(event.x, event.y)
                    endPt = Point2D(event.x, event.y)
                    invalidate()
                    return true
                }

                MotionEvent.ACTION_MOVE -> {
                    if (stopPressed) return true
                    if (dragging) {
                        endPt = Point2D(event.x, event.y)
                        invalidate()
                    }
                    return true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (stopPressed) {
                        stopPressed = false
                        invalidate()
                        if (event.actionMasked == MotionEvent.ACTION_UP) {
                            listener?.onStopClick()
                        }
                        return true
                    }
                    if (dragging) {
                        dragging = false
                        endPt = Point2D(event.x, event.y)
                        invalidate()
                        val s = startPt
                        val e = endPt
                        if (s != null && e != null && event.actionMasked == MotionEvent.ACTION_UP) {
                            listener?.onSwipeRelease(s, e)
                        }
                    }
                    return true
                }
            }
            return true
        }
    }
    fun attach(): Boolean {
        if (attached) return true
        return try {
            wm.addView(view, params)
            attached = true
            true
        } catch (e: Exception) {
            false
        }
    }

    fun detach() {
        if (!attached) return
        try {
            wm.removeView(view)
        } catch (_: Exception) {
        }
        attached = false
    }

    fun setBlocked(value: Boolean) {
        blocked = value
        if (value) {
            dragging = false
            stopPressed = false
        }
        view.invalidate()
    }

    fun clearSelection() {
        startPt = null
        endPt = null
        dragging = false
        view.invalidate()
    }

    fun setInfoText(text: String) {
        infoText = text
        view.postInvalidate()
    }

    private fun drawAll(canvas: Canvas) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // 滑动轨迹与箭头
        val s = startPt
        val e = endPt
        if (s != null && e != null) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 5f * density
            paint.color = Color.argb(230, 46, 196, 182)
            canvas.drawLine(s.x, s.y, e.x, e.y, paint)

            paint.style = Paint.Style.FILL
            paint.color = Color.argb(210, 255, 107, 53)
            canvas.drawCircle(s.x, s.y, 11f * density, paint)
            paint.color = Color.WHITE
            canvas.drawCircle(s.x, s.y, 4.5f * density, paint)

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 5f * density
            paint.color = Color.argb(230, 46, 196, 182)
            val angle = atan2((e.y - s.y).toDouble(), (e.x - s.x).toDouble())
            val head = 24f * density
            val lx = (e.x - head * cos(angle - PI / 6)).toFloat()
            val ly = (e.y - head * sin(angle - PI / 6)).toFloat()
            val rx = (e.x - head * cos(angle + PI / 6)).toFloat()
            val ry = (e.y - head * sin(angle + PI / 6)).toFloat()
            val path = Path().apply {
                moveTo(e.x, e.y)
                lineTo(lx, ly)
                moveTo(e.x, e.y)
                lineTo(rx, ry)
            }
            canvas.drawPath(path, paint)

            paint.style = Paint.Style.FILL
            paint.color = Color.argb(230, 255, 255, 255)
            canvas.drawCircle(e.x, e.y, 8f * density, paint)

            val dist = hypot(e.x - s.x, e.y - s.y).toInt()
            paint.textSize = 15f * density
            paint.color = Color.WHITE
            canvas.drawText("${dist}px", e.x + 16f * density, e.y - 12f * density, paint)
        }

        // 顶部状态信息
        if (infoText.isNotEmpty()) {
            paint.style = Paint.Style.FILL
            paint.textSize = 14f * density
            paint.color = Color.argb(230, 255, 255, 255)
            canvas.drawText(infoText, 20f * density, 42f * density, paint)
        }

        // 右上角「停」按钮
        val stopCx = screenW - 42f * density
        val stopCy = 96f * density
        val stopR = 28f * density
        paint.style = Paint.Style.FILL
        paint.color = if (stopPressed) Color.argb(245, 190, 40, 40)
        else Color.argb(215, 231, 76, 60)
        canvas.drawCircle(stopCx, stopCy, stopR, paint)

        paint.color = Color.WHITE
        paint.textSize = 16f * density
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText("停", stopCx, stopCy + 6f * density, paint)
        paint.textAlign = Paint.Align.LEFT
    }
}

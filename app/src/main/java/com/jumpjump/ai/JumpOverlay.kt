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
        fun onJump()
    }

    var listener: Listener? = null
    @Volatile
    var target: Point2D? = null
        private set

    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = context.resources.displayMetrics.density
    private val screenW = context.resources.displayMetrics.widthPixels
    private val screenH = context.resources.displayMetrics.heightPixels

    @Volatile
    private var player: Point2D? = null
    private var attached = false

    private val winType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    else
        WindowManager.LayoutParams.TYPE_PHONE

    // 全屏画布：永远不拦截触摸
    private val canvasView = object : View(context) {
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            drawGuide(canvas)
        }
    }

    private val canvasParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        winType,
        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
    }
    // 可拖动准星小窗口（只有它拦截触摸）
private val crossSize = (56f * density).toInt()
private val crossParams = WindowManager.LayoutParams(
    crossSize,
    crossSize,
    winType,
    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
    PixelFormat.TRANSLUCENT
).apply {
    gravity = Gravity.TOP or Gravity.START
    x = (screenW * 0.65f).toInt()
    y = (screenH * 0.40f).toInt()
}

private val crossView = object : View(context) {
    private var lastRawX = 0f
    private var lastRawY = 0f

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f * density
        p.color = Color.argb(230, 46, 196, 182)
        canvas.drawCircle(cx, cy, width * 0.36f, p)
        canvas.drawLine(cx - width * 0.3f, cy, cx + width * 0.3f, cy, p)
        canvas.drawLine(cx, cy - height * 0.3f, cx, cy + height * 0.3f, p)
        p.style = Paint.Style.FILL
        p.color = Color.WHITE
        canvas.drawCircle(cx, cy, 3f * density, p)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastRawX = event.rawX
                lastRawY = event.rawY
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - lastRawX
                val dy = event.rawY - lastRawY
                lastRawX = event.rawX
                lastRawY = event.rawY
                crossParams.x = (crossParams.x + dx).toInt()
                    .coerceIn(0, (screenW - crossSize).coerceAtLeast(0))
                crossParams.y = (crossParams.y + dy).toInt()
                    .coerceIn(0, (screenH - crossSize).coerceAtLeast(0))
                try {
                    wm.updateViewLayout(this, crossParams)
                } catch (_: Exception) {
                }
                updateTargetFromCross()
                return true
            }
        }
        return true
    }
}
// 右下角“跳”按钮小窗口
private val btnSize = (64f * density).toInt()
private val btnParams = WindowManager.LayoutParams(
    btnSize,
    btnSize,
    winType,
    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
    PixelFormat.TRANSLUCENT
).apply {
    gravity = Gravity.TOP or Gravity.START
    x = screenW - btnSize - (16f * density).toInt()
    y = screenH - btnSize - (120f * density).toInt()
}

private val btnView = object : View(context) {
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.style = Paint.Style.FILL
        p.color = Color.argb(230, 255, 107, 53)
        canvas.drawCircle(width / 2f, height / 2f, width / 2f - 2f * density, p)
        p.color = Color.WHITE
        p.textSize = 18f * density
        p.textAlign = Paint.Align.CENTER
        canvas.drawText("跳", width / 2f, height / 2f + 6f * density, p)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            performClick()
            listener?.onJump()
        }
        return true
    }
}

fun attach(): Boolean {
    if (attached) return true
    return try {
        wm.addView(canvasView, canvasParams)
        wm.addView(crossView, crossParams)
        wm.addView(btnView, btnParams)
        attached = true
        updateTargetFromCross()
        true
    } catch (e: Exception) {
        detach()
        false
    }
}

fun detach() {
    if (!attached) return
    try { wm.removeView(canvasView) } catch (_: Exception) {}
    try { wm.removeView(crossView) } catch (_: Exception) {}
    try { wm.removeView(btnView) } catch (_: Exception) {}
    attached = false
}

fun setPlayer(p: Point2D?) {
    player = p
    canvasView.postInvalidate()
}

fun clearTarget() {
    target = null
    canvasView.postInvalidate()
}

fun setPassThrough(pass: Boolean) {
}

private fun updateTargetFromCross() {
    target = Point2D(
        crossParams.x + crossSize / 2f,
        crossParams.y + crossSize / 2f
    )
    canvasView.postInvalidate()
}
private fun drawGuide(canvas: Canvas) {
        val p = player
        val t = target
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        if (p != null) {
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(210, 255, 107, 53)
            canvas.drawCircle(p.x, p.y, 10f * density, paint)
            paint.color = Color.WHITE
            canvas.drawCircle(p.x, p.y, 4f * density, paint)
        }

        if (p != null && t != null) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 5f * density
            paint.color = Color.argb(230, 46, 196, 182)
            canvas.drawLine(p.x, p.y, t.x, t.y, paint)

            val angle = atan2((t.y - p.y).toDouble(), (t.x - p.x).toDouble())
            val head = 24f * density
            val lx = (t.x - head * cos(angle - PI / 6)).toFloat()
            val ly = (t.y - head * sin(angle - PI / 6)).toFloat()
            val rx = (t.x - head * cos(angle + PI / 6)).toFloat()
            val ry = (t.y - head * sin(angle + PI / 6)).toFloat()
            val path = Path().apply {
                moveTo(t.x, t.y); lineTo(lx, ly)
                moveTo(t.x, t.y); lineTo(rx, ry)
            }
            canvas.drawPath(path, paint)

            val dist = hypot(t.x - p.x, t.y - p.y).toInt()
            paint.style = Paint.Style.FILL
            paint.textSize = 15f * density
            paint.color = Color.WHITE
            canvas.drawText("${dist}px", t.x + 18f * density, t.y - 14f * density, paint)
        }
    }
}

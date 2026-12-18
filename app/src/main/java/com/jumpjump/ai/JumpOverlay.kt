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
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class JumpOverlay(context: Context) : View(context) {

    interface Listener {
        fun onJump()
    }

    var listener: Listener? = null
    var target: Point2D? = null
        private set

    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = resources.displayMetrics.density
    private val screenW = resources.displayMetrics.widthPixels
    private val screenH = resources.displayMetrics.heightPixels
    private var player: Point2D? = null
    private var attached = false
    private var buttonDown = false

    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            WindowManager.LayoutParams.TYPE_PHONE,
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
    }

    fun attach(): Boolean {
        if (attached) return true
        return try {
            wm.addView(this, params)
            attached = true
            true
        } catch (e: Exception) {
            false
        }
    }

    fun detach() {
        if (!attached) return
        try {
            wm.removeView(this)
        } catch (_: Exception) {
        }
        attached = false
    }
    fun setPassThrough(pass: Boolean) {
    val flag = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
    val next = if (pass) (params.flags or flag) else (params.flags and flag.inv())
    if (next == params.flags) return
    params.flags = next
    if (attached) {
        try {
            wm.updateViewLayout(this, params)
        } catch (_: Exception) {
        }
    }
    }
    fun setPlayer(p: Point2D?) {
    player = p
    invalidate()
}

fun setTarget(x: Float, y: Float) {
    target = Point2D(x, y)
    invalidate()
}

fun clearTarget() {
    target = null
    invalidate()
}

private fun buttonCenter(): Point2D =
    Point2D(screenW - 76f * density, screenH - 180f * density)

private fun buttonRadius(): Float = 44f * density

override fun onDraw(canvas: Canvas) {
    super.onDraw(canvas)

    val p = player
    val t = target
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

        val angle = kotlin.math.atan2((t.y - p.y).toDouble(), (t.x - p.x).toDouble())
        val headLen = 26f * density
        val leftX = (t.x - headLen * cos(angle - Math.PI / 6)).toFloat()
        val leftY = (t.y - headLen * sin(angle - Math.PI / 6)).toFloat()
        val rightX = (t.x - headLen * cos(angle + Math.PI / 6)).toFloat()
        val rightY = (t.y - headLen * sin(angle + Math.PI / 6)).toFloat()
        val path = Path().apply {
            moveTo(t.x, t.y)
            lineTo(leftX, leftY)
            moveTo(t.x, t.y)
            lineTo(rightX, rightY)
        }
        canvas.drawPath(path, paint)

        paint.style = Paint.Style.FILL
        paint.color = Color.argb(230, 255, 255, 255)
        canvas.drawCircle(t.x, t.y, 8f * density, paint)

        val dist = hypot(t.x - p.x, t.y - p.y).toInt()
        paint.textSize = 15f * density
        paint.color = Color.WHITE
        canvas.drawText("${dist}px", t.x + 16f * density, t.y - 12f * density, paint)
    }
    val bc = buttonCenter()
        val br = buttonRadius()
        paint.style = Paint.Style.FILL
        paint.color = if (buttonDown) Color.argb(240, 232, 90, 42)
        else Color.argb(220, 255, 107, 53)
        canvas.drawCircle(bc.x, bc.y, br, paint)

        paint.color = Color.WHITE
        paint.textSize = 18f * density
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText("跳", bc.x, bc.y + 6f * density, paint)
        paint.textAlign = Paint.Align.LEFT
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val bc = buttonCenter()
        val br = buttonRadius()
        val dx = event.x - bc.x
        val dy = event.y - bc.y
        val inButton = dx * dx + dy * dy <= (br + 16f * density) * (br + 16f * density)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (inButton) {
                    buttonDown = true
                    invalidate()
                    return true
                }
                setTarget(event.x, event.y)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (buttonDown) return true
                setTarget(event.x, event.y)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (buttonDown) {
                    buttonDown = false
                    invalidate()
                    listener?.onJump()
                    return true
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}

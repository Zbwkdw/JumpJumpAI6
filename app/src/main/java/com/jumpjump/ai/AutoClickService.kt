package com.jumpjump.ai

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import kotlin.random.Random

class AutoClickService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: AutoClickService? = null
            private set

        fun isEnabled(): Boolean = instance != null
    }

    private val riskWords = listOf(
        "数据异常", "操作异常", "环境异常", "行为异常",
        "外挂", "违规", "安全提示", "账号异常", "检测到"
    )
    private var lastRiskStop = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val now = SystemClock.uptimeMillis()
        if (now - lastRiskStop < 5000L) return
        val text = buildString {
            append(event.text?.joinToString(" ") ?: "")
            append(" ")
            append(event.contentDescription?.toString() ?: "")
        }
        if (text.isBlank()) return
        if (riskWords.any { text.contains(it) }) {
            lastRiskStop = now
            BotService.stop(applicationContext)
        }
    }
    override fun onInterrupt() {}

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    fun press(x: Float, y: Float, durationMs: Long): Boolean {
        val jx = (Random.nextFloat() - 0.5f) * 2.4f
        val jy = (Random.nextFloat() - 0.5f) * 2.4f
        val path = Path().apply {
            moveTo(x, y)
            lineTo(x + jx * 0.4f, y + jy * 0.4f)
            lineTo(x + jx, y + jy)
        }
        val stroke = GestureDescription.StrokeDescription(
            path,
            0,
            durationMs.coerceIn(50L, 2000L)
        )
        val gesture = GestureDescription.Builder()
            .addStroke(stroke)
            .build()
        return dispatchGesture(gesture, null, null)
    }
}

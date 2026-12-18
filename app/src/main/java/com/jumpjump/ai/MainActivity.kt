package com.jumpjump.ai

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private lateinit var tvStatus: TextView
    private lateinit var tvFactor: TextView
    private lateinit var tvLastJump: TextView
    private lateinit var tvJumpCount: TextView
    private lateinit var tvAccessibilityStatus: TextView
    private lateinit var tvCaptureStatus: TextView
    private lateinit var tvFactorValue: TextView
    private lateinit var btnStart: Button
    private lateinit var btnStop: Button
    private lateinit var btnOverlay: Button
    private lateinit var learning: LearningEngine

    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != BotService.ACTION_STATUS) return
            val status = intent.getStringExtra(BotService.EXTRA_STATUS) ?: return
            val factor = intent.getFloatExtra(BotService.EXTRA_FACTOR, learning.getFactor())
            val count = intent.getIntExtra(BotService.EXTRA_JUMP_COUNT, 0)
            val last = intent.getStringExtra(BotService.EXTRA_LAST_JUMP) ?: "—"
            val running = intent.getBooleanExtra(BotService.EXTRA_RUNNING, false)

            tvStatus.text = "状态：$status"
            tvFactor.text = "按压系数：${"%.2f".format(factor)}"
            tvFactorValue.text = "%.2f".format(factor)
            tvJumpCount.text = "已跳跃：$count 次"
            tvLastJump.text = "上次跳跃：$last"
            btnStart.isEnabled = !running
            btnStop.isEnabled = running
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        learning = LearningEngine(this)

        tvStatus = findViewById(R.id.tvStatus)
        tvFactor = findViewById(R.id.tvFactor)
        tvLastJump = findViewById(R.id.tvLastJump)
        tvJumpCount = findViewById(R.id.tvJumpCount)
        tvAccessibilityStatus = findViewById(R.id.tvAccessibilityStatus)
        tvCaptureStatus = findViewById(R.id.tvCaptureStatus)
        tvFactorValue = findViewById(R.id.tvFactorValue)
        btnStart = findViewById(R.id.btnStart)
        btnStop = findViewById(R.id.btnStop)
        btnOverlay = findViewById(R.id.btnScreenCapture)

        btnOverlay.text = "开启悬浮窗权限（必须）"
        tvFactorValue.text = "%.2f".format(learning.getFactor())
        tvFactor.text = "按压系数：${"%.2f".format(learning.getFactor())}"
        findViewById<Button>(R.id.btnAccessibility).setOnClickListener {
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    btnOverlay.setOnClickListener {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            val i = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(i)
        } else {
            Toast.makeText(this, "悬浮窗权限已开启", Toast.LENGTH_SHORT).show()
        }
    }

    findViewById<Button>(R.id.btnFactorDown).setOnClickListener { adjustFactor(-0.05f) }
    findViewById<Button>(R.id.btnFactorUp).setOnClickListener { adjustFactor(0.05f) }

    btnStart.setOnClickListener { startBot() }
    btnStop.setOnClickListener {
        BotService.stop(this)
        btnStart.isEnabled = true
        btnStop.isEnabled = false
        tvStatus.text = "状态：已停止"
    }

    findViewById<Button>(R.id.btnTestPress).setOnClickListener {
        val svc = AutoClickService.instance
        if (svc == null) {
            Toast.makeText(this, "请先开启无障碍服务", Toast.LENGTH_SHORT).show()
        } else {
            val dm = resources.displayMetrics
            svc.press(dm.widthPixels / 2f, dm.heightPixels * 0.6f, 300L)
            Toast.makeText(this, "已发送测试按压", Toast.LENGTH_SHORT).show()
        }
    }

    val filter = IntentFilter(BotService.ACTION_STATUS)
    if (Build.VERSION.SDK_INT >= 33) {
        registerReceiver(statusReceiver, filter, RECEIVER_NOT_EXPORTED)
    } else {
        registerReceiver(statusReceiver, filter)
    }

    if (Build.VERSION.SDK_INT >= 33 &&
        checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
            != android.content.pm.PackageManager.PERMISSION_GRANTED) {
        requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1002)
    }
    }
    override fun onResume() {
        super.onResume()
        refreshAccessibilityStatus()
        refreshOverlayStatus()
    }

    override fun onDestroy() {
        try { unregisterReceiver(statusReceiver) } catch (_: Exception) {}
        super.onDestroy()
    }

    private fun refreshAccessibilityStatus() {
        val enabled = AutoClickService.isEnabled()
        if (enabled) {
            tvAccessibilityStatus.text = "无障碍：已开启 ✓"
            tvAccessibilityStatus.setTextColor(0xFF27AE60.toInt())
        } else {
            tvAccessibilityStatus.text = "无障碍：未开启（请在设置中找到「系统手势辅助」并打开）"
            tvAccessibilityStatus.setTextColor(0xFFE74C3C.toInt())
        }
    }

    private fun refreshOverlayStatus() {
        val can = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)
        if (can) {
            tvCaptureStatus.text = "悬浮窗权限：已授予 ✓"
            tvCaptureStatus.setTextColor(0xFF27AE60.toInt())
        } else {
            tvCaptureStatus.text = "悬浮窗权限：未授予（需允许显示在其他应用上层）"
            tvCaptureStatus.setTextColor(0xFFE74C3C.toInt())
        }
    }

    private fun adjustFactor(delta: Float) {
        learning.reload()
        val next = (learning.getFactor() + delta).coerceIn(0.5f, 2.8f)
        val rounded = (next * 100).roundToInt() / 100f
        learning.setFactor(rounded)
        tvFactorValue.text = "%.2f".format(rounded)
        tvFactor.text = "按压系数：${"%.2f".format(rounded)}"
    }

    private fun startBot() {
        if (!AutoClickService.isEnabled()) {
            Toast.makeText(this, "请先开启无障碍服务", Toast.LENGTH_LONG).show()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "请先开启悬浮窗权限", Toast.LENGTH_LONG).show()
            return
        }
        BotService.start(this)
        btnStart.isEnabled = false
        btnStop.isEnabled = true
        tvStatus.text = "状态：启动中，请切到游戏…"
    }
}

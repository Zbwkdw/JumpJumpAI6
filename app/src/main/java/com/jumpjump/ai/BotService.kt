package com.jumpjump.ai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import kotlin.math.hypot
import kotlin.random.Random

class BotService : Service() {

    private var overlay: JumpOverlay? = null
    private lateinit var learning: LearningEngine
    private val mainHandler = Handler(Looper.getMainLooper())

    private var running = false
    private var screenWidth = 0
    private var screenHeight = 0
    private var jumpCount = 0
    private var lastJumpMsg = "—"
    private var busy = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        learning = LearningEngine(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val notif = buildNotification("手势辅助已就绪")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startForeground(
                        NOTIFICATION_ID,
                        notif,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notif)
                }
                startBot()
            }
            ACTION_STOP -> stopBot()
            ACTION_UPDATE_FACTOR -> {
                learning.reload()
                broadcastStatus()
            }
        }
        return START_NOT_STICKY
    }
    private fun startBot() {
    if (running) return
    running = true
    busy = false
    jumpCount = 0
    lastJumpMsg = "—"

    val metrics = DisplayMetrics()
    val wm = getSystemService(WINDOW_SERVICE) as WindowManager
    @Suppress("DEPRECATION")
    wm.defaultDisplay.getRealMetrics(metrics)
    screenWidth = metrics.widthPixels
    screenHeight = metrics.heightPixels

    val ov = JumpOverlay(this)
    ov.listener = object : JumpOverlay.Listener {
        override fun onSwipeRelease(start: Point2D, end: Point2D) {
            handleSwipe(start, end)
        }

        override fun onStopClick() {
            stopBot()
        }
    }
    if (!ov.attach()) {
        broadcastStatus("悬浮窗权限未开启，请去系统设置允许「显示在其他应用上层」")
    } else {
        ov.setInfoText("按住起点滑到终点，松手自动跳")
    }
    overlay = ov

    broadcastStatus("运行中：按住起点滑到目标中心，松手即跳")
}

private fun handleSwipe(start: Point2D, end: Point2D) {
    if (busy) return
    learning.reload()

    val distance = hypot(end.x - start.x, end.y - start.y)
    if (distance < 30f) return

    val svc = AutoClickService.instance
    if (svc == null) {
        broadcastStatus("无障碍服务未开启")
        return
    }

    val basePress = learning.calculatePressTime(distance)
    val jitter = Random.nextInt(-14, 15)
    val pressTime = (basePress + jitter).coerceIn(80L, 2000L)

    busy = true
    overlay?.setBlocked(true)

    val px = start.x + Random.nextFloat() * 6f - 3f
    val py = start.y + Random.nextFloat() * 6f - 3f
    val reactionDelay = Random.nextLong(15L, 55L)
    mainHandler.postDelayed({
        val ok = svc.press(px, py, pressTime)
        if (!ok) {
            busy = false
            overlay?.setBlocked(false)
            broadcastStatus("手势派发失败")
            return@postDelayed
        }

        jumpCount++
        val msg = "跳跃 #$jumpCount 距离=${distance.toInt()}px 按压=${pressTime}ms 系数=${"%.2f".format(learning.getFactor())}"
        lastJumpMsg = msg
        Log.i(TAG, msg)
        broadcastStatus(msg)
        updateNotification(msg)

        val unlockDelay = pressTime + 600L + Random.nextLong(200L, 600L)
        mainHandler.postDelayed({
            overlay?.clearSelection()
            overlay?.setBlocked(false)
            busy = false
        }, unlockDelay)
    }, reactionDelay)
}
private fun stopBot() {
    running = false
    busy = false
    mainHandler.removeCallbacksAndMessages(null)
    overlay?.detach()
    overlay = null
    broadcastStatus("已停止")
    stopForeground(STOP_FOREGROUND_REMOVE)
    stopSelf()
}

private fun broadcastStatus(extra: String? = null) {
    val intent = Intent(ACTION_STATUS).apply {
        setPackage(packageName)
        putExtra(EXTRA_STATUS, extra ?: "运行中")
        putExtra(EXTRA_FACTOR, learning.getFactor())
        putExtra(EXTRA_JUMP_COUNT, jumpCount)
        putExtra(EXTRA_LAST_JUMP, lastJumpMsg)
        putExtra(EXTRA_RUNNING, running)
    }
    sendBroadcast(intent)
}

private fun createNotificationChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel),
            NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(channel)
    }
}
private fun buildNotification(text: String): Notification {
        val stopIntent = Intent(this, BotService::class.java).apply { action = ACTION_STOP }
        val stopPi = PendingIntent.getService(
            this, 0, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openIntent = Intent(this, MainActivity::class.java)
        val openPi = PendingIntent.getActivity(
            this, 1, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentIntent(openPi)
            .addAction(0, "停止", stopPi)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification(text))
    }

    override fun onDestroy() {
        stopBot()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "SysGesture"
        const val CHANNEL_ID = "jump_bot"
        const val NOTIFICATION_ID = 1001
        const val ACTION_START = "com.jumpjump.ai.START"
        const val ACTION_STOP = "com.jumpjump.ai.STOP"
        const val ACTION_UPDATE_FACTOR = "com.jumpjump.ai.UPDATE_FACTOR"
        const val ACTION_STATUS = "com.jumpjump.ai.STATUS"
        const val EXTRA_FACTOR = "factor"
        const val EXTRA_STATUS = "status"
        const val EXTRA_JUMP_COUNT = "jump_count"
        const val EXTRA_LAST_JUMP = "last_jump"
        const val EXTRA_RUNNING = "running"

        fun start(context: Context) {
            val i = Intent(context, BotService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(i)
            } else {
                context.startService(i)
            }
        }

        fun stop(context: Context) {
            val i = Intent(context, BotService::class.java).apply { action = ACTION_STOP }
            context.startService(i)
        }
    }
}

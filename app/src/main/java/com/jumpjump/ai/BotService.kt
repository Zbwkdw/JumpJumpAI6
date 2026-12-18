package com.jumpjump.ai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import kotlin.math.hypot

class BotService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var overlay: JumpOverlay? = null

    private lateinit var learning: LearningEngine
    private val detector = ImageDetector()

    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private var running = false
    private var screenWidth = 0
    private var screenHeight = 0
    private var densityDpi = 0

    private var player: Point2D? = null
    private var jumpCount = 0
    private var lastJumpMsg = "—"

    private var pendingStart: Point2D? = null
    private var pendingTarget: Point2D? = null
    private var pendingDistance = 0f
    private var pendingPressTime = 0L
    private var pendingAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        learning = LearningEngine(this)
        createNotificationChannel()
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    when (intent?.action) {
        ACTION_START -> {
            val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
            val data = if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(EXTRA_RESULT_DATA)
            }
            if (data != null) {
                val notif = buildNotification("准备中…")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startForeground(
                        NOTIFICATION_ID,
                        notif,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notif)
                }
                startBot(resultCode, data)
            } else {
                stopSelf()
            }
        }
        ACTION_STOP -> stopBot()
        ACTION_UPDATE_FACTOR -> {
            learning.reload()
            broadcastStatus()
        }
    }
    return START_NOT_STICKY
}

private fun startBot(resultCode: Int, data: Intent) {
    if (running) return
    running = true
    jumpCount = 0
    pendingStart = null
    pendingTarget = null
    pendingDistance = 0f
    pendingPressTime = 0L
    pendingAt = 0L
    player = null

    val metrics = DisplayMetrics()
    val wm = getSystemService(WINDOW_SERVICE) as WindowManager
    @Suppress("DEPRECATION")
    wm.defaultDisplay.getRealMetrics(metrics)
    screenWidth = metrics.widthPixels
    screenHeight = metrics.heightPixels
    densityDpi = metrics.densityDpi

    val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
    mediaProjection = mpm.getMediaProjection(resultCode, data)

    mediaProjection?.registerCallback(object : MediaProjection.Callback() {
        override fun onStop() {
            mainHandler.post { stopBot() }
        }
    }, mainHandler)

    imageReader = ImageReader.newInstance(
        screenWidth, screenHeight, PixelFormat.RGBA_8888, 2
    )

    virtualDisplay = mediaProjection?.createVirtualDisplay(
        "JumpJumpCapture",
        screenWidth, screenHeight, densityDpi,
        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
        imageReader?.surface, null, null
    )

    val ov = JumpOverlay(this)
    ov.listener = object : JumpOverlay.Listener {
        override fun onJump() {
            handleJumpClick()
        }
    }
    if (!ov.attach()) {
        broadcastStatus("悬浮窗权限未开启，请去系统设置允许「显示在其他应用上层」")
    }
    overlay = ov

    workerThread = HandlerThread("JumpBotWorker").also { it.start() }
    workerHandler = Handler(workerThread!!.looper)

    broadcastStatus("运行中：拖箭头点目标平台，点右下「跳」")
    workerHandler?.postDelayed({ loop() }, 1200)
}
private fun loop() {
    if (!running) return
    try {
        val bitmap = captureBitmap()
        if (bitmap != null) {
            processFrame(bitmap)
            bitmap.recycle()
        }
    } catch (e: Exception) {
        Log.e(TAG, "loop error", e)
    }
    workerHandler?.postDelayed({ loop() }, 450L)
}

private fun processFrame(bitmap: Bitmap) {
    learning.reload()
    val now = SystemClock.uptimeMillis()

    // 1. 上一步跳跃动画结束，评估落点远近并学习
    val pStart = pendingStart
    val pTarget = pendingTarget
    if (pStart != null && pTarget != null && pendingAt > 0L && now - pendingAt >= 1600L) {
        val cur = detector.detectPlayer(bitmap)
        if (cur != null) {
            val moved = hypot(cur.x - pStart.x, cur.y - pStart.y)
            val ratio = if (pendingDistance > 10f) moved / pendingDistance else 1f
            val outcome = when {
                ratio > 1.15f -> LearningEngine.Outcome.TOO_FAR
                ratio < 0.85f -> LearningEngine.Outcome.TOO_NEAR
                else -> LearningEngine.Outcome.GOOD
            }
            Log.i(TAG, "评估 moved=${moved.toInt()} expect=${pendingDistance.toInt()} ratio=$ratio -> $outcome")
            learning.update(pendingDistance, pendingPressTime, outcome)
            lastJumpMsg = "落点比=${"%.2f".format(ratio)} 新系数=${"%.2f".format(learning.getFactor())}"
        } else {
            learning.update(pendingDistance, pendingPressTime, LearningEngine.Outcome.UNKNOWN)
            lastJumpMsg = "跳后未识别到小鹿，未调整系数"
        }
        pendingStart = null
        pendingTarget = null
        pendingAt = 0L
        broadcastStatus()
    }

    // 2. 实时识别小鹿脚底，刷新悬浮窗起点
    val p = detector.detectPlayer(bitmap)
    player = p
    overlay?.setPlayer(p)
}
private fun handleJumpClick() {
    val start = player
    val target = overlay?.target
    if (start == null) {
        broadcastStatus("还没识别到小鹿，等画面稳定再点")
        return
    }
    if (target == null) {
        broadcastStatus("请先在画面上点一下目标平台中心")
        return
    }

    val distance = hypot(target.x - start.x, target.y - start.y)
    if (distance < 40f) {
        broadcastStatus("目标太近，重新拖箭头")
        return
    }

    val svc = AutoClickService.instance
    if (svc == null) {
        broadcastStatus("无障碍服务未开启")
        return
    }

    val pressTime = learning.calculatePressTime(distance)
overlay?.setPassThrough(true)
val ok = svc.press(screenWidth / 2f, screenHeight * 0.65f, pressTime)
mainHandler.postDelayed({ overlay?.setPassThrough(false) }, pressTime + 200L)
if (!ok) {
    broadcastStatus("手势派发失败")
    return
}

    jumpCount++
    pendingStart = start
    pendingTarget = target
    pendingDistance = distance
    pendingPressTime = pressTime
    pendingAt = SystemClock.uptimeMillis()

    overlay?.clearTarget()

    val msg = "跳跃 #$jumpCount 距离=${distance.toInt()}px 按压=${pressTime}ms 系数=${"%.2f".format(learning.getFactor())}"
    lastJumpMsg = msg
    Log.i(TAG, msg)
    broadcastStatus(msg)
    updateNotification(msg)
}
private fun captureBitmap(): Bitmap? {
    val reader = imageReader ?: return null
    var image: Image? = null
    try {
        image = reader.acquireLatestImage() ?: return null
        val plane = image.planes[0]
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * screenWidth

        val bitmap = Bitmap.createBitmap(
            screenWidth + rowPadding / pixelStride,
            screenHeight,
            Bitmap.Config.ARGB_8888
        )
        bitmap.copyPixelsFromBuffer(buffer)
        return if (rowPadding == 0) {
            bitmap
        } else {
            val cropped = Bitmap.createBitmap(bitmap, 0, 0, screenWidth, screenHeight)
            bitmap.recycle()
            cropped
        }
    } catch (e: Exception) {
        Log.e(TAG, "capture failed", e)
        return null
    } finally {
        image?.close()
    }
}

private fun stopBot() {
    running = false
    workerHandler?.removeCallbacksAndMessages(null)
    workerThread?.quitSafely()
    workerThread = null
    workerHandler = null

    overlay?.detach()
    overlay = null

    virtualDisplay?.release(); virtualDisplay = null
    imageReader?.close(); imageReader = null
    mediaProjection?.stop(); mediaProjection = null

    broadcastStatus("已停止")
    stopForeground(STOP_FOREGROUND_REMOVE)
    stopSelf()
}

private fun broadcastStatus(extra: String? = null) {
    val intent = Intent(ACTION_STATUS).apply {
        setPackage(packageName)
        putExtra(EXTRA_STATUS, extra ?: "拖箭头点目标平台，点右下「跳」")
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
        private const val TAG = "JumpBot"
        const val CHANNEL_ID = "jump_bot"
        const val NOTIFICATION_ID = 1001

        const val ACTION_START = "com.jumpjump.ai.START"
        const val ACTION_STOP = "com.jumpjump.ai.STOP"
        const val ACTION_UPDATE_FACTOR = "com.jumpjump.ai.UPDATE_FACTOR"
        const val ACTION_STATUS = "com.jumpjump.ai.STATUS"

        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val EXTRA_FACTOR = "factor"
        const val EXTRA_STATUS = "status"
        const val EXTRA_JUMP_COUNT = "jump_count"
        const val EXTRA_LAST_JUMP = "last_jump"
        const val EXTRA_RUNNING = "running"

        fun start(context: Context, resultCode: Int, data: Intent) {
            val i = Intent(context, BotService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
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


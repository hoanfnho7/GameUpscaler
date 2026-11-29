package com.nho.upscaler

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.service.quicksettings.TileService
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.hypot

class FpsOverlayService : Service() {
    companion object {
        @Volatile
        var isServiceRunning = false

        @Volatile
        var liveBatteryTempC = 0f

        private val WS_REGEX = Regex("\\s+")
        private val NUM_REGEX = Regex("([0-9]+)")
        private val FPS_REGEX = Regex("fps:\\s*([0-9.]+)")
        private val HAL_TEMP_REGEX = Regex("mValue=([-0-9.]+),\\s*mType=(\\d+),\\s*mName=([^,}]+)")
        private val HAL_TEMP_FALLBACK_REGEX = Regex("mValue=([-0-9.]+),\\s*mType=(\\d+)")
    }

    private data class HudMetricEntry(
        val vLabel: String,
        val hLabel: String,
        val isSuffixLabel: Boolean = false,
        val fullValue: String,
        val conciseValue: String,
        val valueColor: Int,
        val isProminent: Boolean = false,
        val isWarningPill: Boolean = false
    )

    private var windowManager: WindowManager? = null
    private var overlayView: LinearLayout? = null
    private var overlayParams: WindowManager.LayoutParams? = null
    private var closeTargetView: TextView? = null
    private lateinit var prefsMgr: PrefsManager
    private var batteryManager: BatteryManager? = null

    @Volatile private var isRunning = false
    @Volatile private var isScreenOn = true
    @Volatile private var telemetryThread: Thread? = null
    @Volatile private var thermalThread: Thread? = null
    @Volatile private var directSysfsThermalSupported: Boolean? = null

    private var targetPkg = ""
    private var gameName = "Game"
    private var scaleLabel = ""

    @Volatile private var detectedPkg = ""
    @Volatile private var detectedAppName = ""

    private var sizeLevel = 1
    private var hudScale = 0.70f
    private var bgMode = 1
    private var pollMode = 0
    private var isVertical = false
    private var isOverCloseZone = false

    private val shellLock = Any()
    @Volatile private var shellProcess: Process? = null
    @Volatile private var shellWriter: BufferedWriter? = null
    @Volatile private var shellReader: BufferedReader? = null

    @Volatile private var lastFps = -1f
    private val frameTimeWindow = ArrayDeque<Float>(10)
    @Volatile private var lastFrameTimeMs = -1f
    @Volatile private var cachedBatTemp = 0f
    @Volatile private var cachedBatPct = 100
    @Volatile private var cachedVoltMv = 0
    @Volatile private var isChargingNow = false

    // Idle polling & Thermal Guard states (inspired by Scene)
    private var idleStartTimeMs = 0L
    private var isIdleMode = false
    @Volatile private var thermalAlertState = 0 // 0 = OK, 1 = Overheat, 2 = Low Battery
    private var lastGuardToastMs = 0L
    private var guardAutoResetDone = false

    @Volatile private var lastSocTemp = 0f
    @Volatile private var lastCpuTemp = 0f
    @Volatile private var lastGpuTemp = 0f
    @Volatile private var lastDdrTemp = 0f
    @Volatile private var lastCamTemp = 0f
    @Volatile private var lastSkinTemp = 0f
    @Volatile private var lastWatts = 0f
    @Volatile private var lastGpuLoadPct = -1
    @Volatile private var lastGpuVramMb = -1
    @Volatile private var lastCpuLoadPct = -1
    private var prevCpuTotal = -1L
    private var prevCpuIdle = -1L
    @Volatile private var lastCpuKhz = 0L
    @Volatile private var lastGpuFreqMhz = 0
    @Volatile private var lastRamText = ""
    @Volatile private var lastAppRamKb = 0L

    private var lastRenderedText = ""
    private var lastRenderedColor = 0
    private var lastOverlayLayoutW = 0
    private var lastOverlayLayoutH = 0

    private var prevLayerFrames = HashMap<String, Long>(16)
    private var prevLayerJanks = HashMap<String, Long>(16)
    private var prevGlobalFrames = -1L
    private var prevGlobalJanks = -1L
    private var lastFpsSampleNs = 0L
    private var emptyFpsTicks = 0
    private var hasValidFpsSample = false
    private var initializedStatsForPkg: String? = null
    private var lastDrmFps = -1f
    private var frozenDrmTicks = 0
    private var tickCounter = 0

    private val mainHandler = Handler(Looper.getMainLooper())

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> isScreenOn = false
                Intent.ACTION_SCREEN_ON -> {
                    isScreenOn = true
                    telemetryThread?.interrupt()
                    thermalThread?.interrupt()
                }
                Intent.ACTION_BATTERY_CHANGED -> updateBatteryFromIntent(intent)
            }
        }
    }

    private fun updateBatteryFromIntent(intent: Intent?) {
        if (intent == null) return
        val v = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
        if (v > 0) cachedVoltMv = v
        val t = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
        if (t > -100 && t < 1200 && t != 0) cachedBatTemp = t / 10f
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level >= 0 && scale > 0) cachedBatPct = (level * 100) / scale
        val st = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        isChargingNow = (st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL)
    }

    // Active sticky poll bypasses OriginOS / Android 14+ background BroadcastReceiver throttling
    private fun pollBatterySticky() {
        try {
            val sticky = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            updateBatteryFromIntent(sticky)
        } catch (_: Exception) {}
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefsMgr = PrefsManager(this)
        batteryManager = getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        isScreenOn = pm.isInteractive

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        val stickyBat = registerReceiver(systemReceiver, filter)
        updateBatteryFromIntent(stickyBat)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND) {
            prevLayerFrames.clear()
        }
    }

    private fun syncQuickSettingsTile() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                TileService.requestListeningState(this, ComponentName(this, HudTileService::class.java))
            } catch (_: Exception) {}
        }
    }

    private var lastKnownIsLand: Boolean? = null

    private fun isLandscapeMode(config: Configuration? = null): Boolean {
        if (config != null) {
            if (config.orientation == Configuration.ORIENTATION_LANDSCAPE) return true
            if (config.orientation == Configuration.ORIENTATION_PORTRAIT) return false
        }
        val wm = windowManager ?: getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        if (wm != null) {
            try {
                @Suppress("DEPRECATION")
                val rot = wm.defaultDisplay?.rotation
                if (rot == Surface.ROTATION_90 || rot == Surface.ROTATION_270) return true
                if (rot == Surface.ROTATION_0 || rot == Surface.ROTATION_180) return false
            } catch (_: Exception) {}

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                try {
                    val bounds = wm.currentWindowMetrics.bounds
                    if (bounds.width() > bounds.height()) return true
                    if (bounds.height() > bounds.width()) return false
                } catch (_: Exception) {}
            }

            try {
                val dm = DisplayMetrics()
                @Suppress("DEPRECATION")
                wm.defaultDisplay?.getRealMetrics(dm)
                if (dm.widthPixels > dm.heightPixels) return true
                if (dm.heightPixels > dm.widthPixels) return false
            } catch (_: Exception) {}
        }
        val dm = resources.displayMetrics
        if (dm.widthPixels > dm.heightPixels) return true
        return resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    }

    private fun getScreenDimensions(config: Configuration? = null): Pair<Int, Int> {
        val wm = windowManager ?: getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        val dm = resources.displayMetrics
        var rawW = dm.widthPixels
        var rawH = dm.heightPixels

        if (wm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val bounds = wm.currentWindowMetrics.bounds
                rawW = bounds.width()
                rawH = bounds.height()
            } catch (_: Exception) {}
        }

        val isLand = isLandscapeMode(config)
        val w = if (isLand) maxOf(rawW, rawH) else minOf(rawW, rawH)
        val h = if (isLand) minOf(rawW, rawH) else maxOf(rawW, rawH)
        return Pair(w, h)
    }

    private fun ensureOverlayWithinBounds(config: Configuration? = null) {
        val tv = overlayView ?: return
        val params = overlayParams ?: return
        val (screenW, screenH) = getScreenDimensions(config)
        val safeMargin = 32

        val specW = View.MeasureSpec.makeMeasureSpec((screenW - safeMargin).coerceAtLeast(100), View.MeasureSpec.AT_MOST)
        val specH = View.MeasureSpec.makeMeasureSpec((screenH - 16).coerceAtLeast(100), View.MeasureSpec.AT_MOST)
        tv.measure(specW, specH)
        val measuredW = tv.measuredWidth
        val measuredH = tv.measuredHeight

        var needsUpdate = false

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            if (params.layoutInDisplayCutoutMode != WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES) {
                params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                needsUpdate = true
            }
        }

        // Only adjust params.x if using Gravity.START (custom position)
        if ((params.gravity and Gravity.CENTER_HORIZONTAL) != Gravity.CENTER_HORIZONTAL) {
            if (params.x + measuredW > screenW - 16) {
                val targetX = (screenW - measuredW - 16).coerceAtLeast(4)
                if (params.x != targetX) {
                    params.x = targetX
                    needsUpdate = true
                }
            }
            if (params.y + measuredH > screenH - 8) {
                val targetY = (screenH - measuredH - 8).coerceAtLeast(2)
                if (params.y != targetY) {
                    params.y = targetY
                    needsUpdate = true
                }
            }
        }

        if (params.width != WindowManager.LayoutParams.WRAP_CONTENT ||
            params.height != WindowManager.LayoutParams.WRAP_CONTENT) {
            params.width = WindowManager.LayoutParams.WRAP_CONTENT
            params.height = WindowManager.LayoutParams.WRAP_CONTENT
            needsUpdate = true
        }

        val sizeChanged = (measuredW != lastOverlayLayoutW || measuredH != lastOverlayLayoutH)
        if (sizeChanged) {
            lastOverlayLayoutW = measuredW
            lastOverlayLayoutH = measuredH
        }

        // Always re-request layout & invalidate after manual measure() so ViewRootImpl never skips redraw
        tv.requestLayout()
        tv.invalidate()

        if (needsUpdate || sizeChanged) {
            try {
                windowManager?.updateViewLayout(tv, params)
            } catch (_: Exception) {}
        }
    }

    private fun applyPositionForCurrentOrientation(config: Configuration? = null) {
        val params = overlayParams ?: return
        val isLand = isLandscapeMode(config)
        val (screenW, screenH) = getScreenDimensions(config)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        val hasCustomLand = prefsMgr.hasCustomHudPosition(true)
        val layoutMode = prefsMgr.hudLayoutMode
        if (isLand && !hasCustomLand && layoutMode != 1) {
            // Default auto-center in landscape for Horizontal & Mini Dot:
            params.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            params.x = 0
            params.y = UiTheme.dp(this, 4)
            params.width = WindowManager.LayoutParams.WRAP_CONTENT
            params.height = WindowManager.LayoutParams.WRAP_CONTENT
        } else if (layoutMode == 1 && !prefsMgr.hasCustomHudPosition(isLand)) {
            // Default Left Border Dock for Vertical Column (8dp margin per mockup spec)
            params.gravity = Gravity.TOP or Gravity.START
            params.x = UiTheme.dp(this, 8)
            params.y = UiTheme.dp(this, if (isLand) 24 else 96)
            params.width = WindowManager.LayoutParams.WRAP_CONTENT
            params.height = WindowManager.LayoutParams.WRAP_CONTENT
        } else {
            // Custom dragged or portrait:
            params.gravity = Gravity.TOP or Gravity.START
            val (rawX, rawY) = prefsMgr.getHudPosition(isLand)
            val tv = overlayView
            val specW = View.MeasureSpec.makeMeasureSpec(screenW, View.MeasureSpec.AT_MOST)
            val specH = View.MeasureSpec.makeMeasureSpec(screenH, View.MeasureSpec.AT_MOST)
            tv?.measure(specW, specH)
            val viewW = tv?.measuredWidth?.takeIf { it > 0 } ?: (if (isLand) 400 else 200)
            val viewH = tv?.measuredHeight?.takeIf { it > 0 } ?: 60

            val maxX = (screenW - viewW - 16).coerceAtLeast(4)
            val maxY = (screenH - viewH - 8).coerceAtLeast(2)

            params.width = WindowManager.LayoutParams.WRAP_CONTENT
            params.height = WindowManager.LayoutParams.WRAP_CONTENT
            params.x = rawX.coerceIn(4, maxX)
            params.y = rawY.coerceIn(2, maxY)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (overlayView != null && overlayParams != null) {
            lastRenderedText = ""
            lastOverlayLayoutW = 0
            lastOverlayLayoutH = 0
            applyOverlayStyle(newConfig)
            applyPositionForCurrentOrientation(newConfig)
            renderTelemetryText(newConfig)
            ensureOverlayWithinBounds(newConfig)
            overlayView?.requestLayout()
            try {
                windowManager?.updateViewLayout(overlayView, overlayParams)
            } catch (_: Exception) {}
        }
        telemetryThread?.interrupt()
        thermalThread?.interrupt()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        sizeLevel = prefsMgr.overlaySizeLevel
        hudScale = prefsMgr.hudScaleFloat
        bgMode = prefsMgr.overlayBgMode
        pollMode = prefsMgr.hudPollMode
        isVertical = prefsMgr.overlayVertical

        when (intent?.action) {
            "STOP_OVERLAY" -> {
                stopSelf()
                return START_NOT_STICKY
            }
            "RESET_POS" -> {
                prefsMgr.resetHudPosition()
                if (overlayView != null && overlayParams != null) {
                    applyPositionForCurrentOrientation()
                    try {
                        windowManager?.updateViewLayout(overlayView, overlayParams)
                    } catch (_: Exception) {}
                }
                return START_NOT_STICKY
            }
            "UPDATE_STYLE", "STYLE_CHANGED" -> {
                if (overlayView != null) {
                    sizeLevel = prefsMgr.overlaySizeLevel
                    hudScale = prefsMgr.hudScaleFloat
                    bgMode = prefsMgr.overlayBgMode
                    isVertical = (prefsMgr.hudLayoutMode == 1)
                    lastRenderedText = ""
                    lastRenderedColor = 0
                    lastOverlayLayoutW = 0
                    lastOverlayLayoutH = 0
                    tickCounter = 0
                    startAsForeground()
                    applyOverlayStyle()
                    renderTelemetryText()
                    ensureOverlayWithinBounds()
                    overlayView?.requestLayout()
                    try {
                        overlayParams?.width = WindowManager.LayoutParams.WRAP_CONTENT
                        overlayParams?.height = WindowManager.LayoutParams.WRAP_CONTENT
                        windowManager?.updateViewLayout(overlayView, overlayParams)
                    } catch (_: Exception) {}
                    syncQuickSettingsTile()
                    telemetryThread?.interrupt()
                    thermalThread?.interrupt()
                } else {
                    stopSelf()
                }
                return START_NOT_STICKY
            }
        }

        targetPkg = intent?.getStringExtra("target_pkg") ?: ""
        gameName = intent?.getStringExtra("game_name") ?: "Control Center HUD"
        scaleLabel = intent?.getStringExtra("scale_label") ?: ""

        startAsForeground()

        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, Lang.str(this, R.string.toast_missing_overlay), Toast.LENGTH_LONG).show()
            stopSelf()
            return START_NOT_STICKY
        }

        if (overlayView == null) {
            createOverlayViews()
        } else {
            lastRenderedText = ""
            tickCounter = 0
            applyOverlayStyle()
            applyPositionForCurrentOrientation()
            try {
                windowManager?.updateViewLayout(overlayView, overlayParams)
            } catch (_: Exception) {}
            renderTelemetryText()
        }

        isServiceRunning = true
        ShizukuHelper.ensureAppKeepAlive(packageName)
        syncQuickSettingsTile()

        if (!isRunning) {
            isRunning = true
            startTelemetryLoop()
            startThermalLoop()
        } else {
            telemetryThread?.interrupt()
            thermalThread?.interrupt()
        }
        return START_STICKY
    }

    private fun startAsForeground() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "upscaler_hud_silent_v2"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                Lang.str(this, R.string.notif_channel_hud),
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }

        val isUpscaleActive = scaleLabel.isNotEmpty()
        val pi = if (isUpscaleActive) {
            val resetIntent = Intent(this, MainActivity::class.java).apply {
                putExtra("action_type", "RESET_NOW")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            PendingIntent.getActivity(
                this, 99, resetIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } else {
            val stopHudIntent = Intent(this, FpsOverlayService::class.java).apply {
                action = "STOP_OVERLAY"
            }
            PendingIntent.getService(
                this, 100, stopHudIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val titleText = if (isUpscaleActive) {
            Lang.str(this, R.string.notif_upscale_title, scaleLabel, gameName)
        } else {
            Lang.str(this, R.string.notif_hud_title)
        }

        val contentText = if (isUpscaleActive) {
            Lang.str(this, R.string.notif_upscale_hud_desc)
        } else {
            Lang.str(this, R.string.notif_hud_desc)
        }

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        val notification = builder
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(titleText)
            .setContentText(contentText)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1001, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1001, notification)
        }
    }

    private fun resolveEffectiveSessionInfo(): Triple<String, String, String> {
        val effPkg = targetPkg.ifBlank { detectedPkg }
        val effName = when {
            targetPkg.isNotBlank() -> gameName
            detectedAppName.isNotBlank() -> detectedAppName
            detectedPkg.isNotBlank() -> detectedPkg
            else -> "Screen Session"
        }
        val effScale = if (scaleLabel.isNotBlank()) {
            scaleLabel
        } else {
            val savedSc = if (effPkg.isNotBlank()) prefsMgr.getGameScale(effPkg) else 0
            if (savedSc > 0) "${savedSc / 100}.${savedSc % 100}x" else "Native"
        }
        return Triple(effPkg, effName, effScale)
    }

    private fun createOverlayViews() {
        try {
            windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

            val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }

            val closeTv = TextView(this).apply {
                text = "✕"
                textSize = 22f
                setTypeface(null, Typeface.BOLD)
                setTextColor(UiTheme.TEXT_WHITE)
                gravity = Gravity.CENTER
                visibility = View.GONE
                background = UiTheme.ovalBox(UiTheme.CLOSE_ZONE_IDLE, 3, UiTheme.ACCENT_RED_BRIGHT)
            }
            closeTargetView = closeTv

            val closeParams = WindowManager.LayoutParams(
                136,
                136,
                layoutType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                y = 90
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            windowManager?.addView(closeTv, closeParams)

            val tv = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                clipChildren = false
                clipToPadding = false
            }
            overlayView = tv
            applyOverlayStyle()
            renderTelemetryText()

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                layoutType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            overlayParams = params
            applyPositionForCurrentOrientation()
            ensureOverlayWithinBounds()

            val touchSlop = ViewConfiguration.get(this).scaledTouchSlop.coerceAtLeast(36)
            tv.setOnTouchListener(object : View.OnTouchListener {
                private var initialX = 0
                private var initialY = 0
                private var initialTouchX = 0f
                private var initialTouchY = 0f
                private var downTimeMs = 0L
                private var isDragging = false
                private var wasCentered = false

                override fun onTouch(v: View, event: MotionEvent): Boolean {
                    when (event.action) {
                        MotionEvent.ACTION_DOWN -> {
                            wasCentered = (params.gravity and Gravity.CENTER_HORIZONTAL) == Gravity.CENTER_HORIZONTAL
                            initialX = params.x
                            initialY = params.y
                            initialTouchX = event.rawX
                            initialTouchY = event.rawY
                            downTimeMs = System.currentTimeMillis()
                            isDragging = false
                            isOverCloseZone = false
                            return true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            val dx = (event.rawX - initialTouchX).toInt()
                            val dy = (event.rawY - initialTouchY).toInt()
                            val dist = hypot(dx.toDouble(), dy.toDouble())

                            if (dist > touchSlop) {
                                if (!isDragging) {
                                    isDragging = true
                                    if (wasCentered) {
                                        val loc = IntArray(2)
                                        v.getLocationOnScreen(loc)
                                        params.gravity = Gravity.TOP or Gravity.START
                                        initialX = loc[0]
                                        initialY = loc[1]
                                        wasCentered = false
                                    }
                                    closeTargetView?.visibility = View.VISIBLE
                                }
                                params.x = initialX + dx
                                params.y = initialY + dy
                                windowManager?.updateViewLayout(overlayView, params)

                                val (sw, sh) = getScreenDimensions()
                                val targetCenterX = sw / 2f
                                val targetCenterY = sh - 90f - 68f
                                val distToZone = hypot(event.rawX - targetCenterX, event.rawY - targetCenterY)
                                val insideZone = distToZone < 145f

                                if (insideZone != isOverCloseZone) {
                                    isOverCloseZone = insideZone
                                    updateCloseTargetVisual(insideZone)
                                }
                            }
                            return true
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            closeTargetView?.visibility = View.GONE
                            val totalDist = hypot((event.rawX - initialTouchX).toDouble(), (event.rawY - initialTouchY).toDouble())
                            val duration = System.currentTimeMillis() - downTimeMs
                            val isClick = (!isDragging || totalDist <= touchSlop * 1.5) && duration < 450L

                            if (isClick) {
                                try {
                                    v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                                } catch (_: Exception) {}

                                if (!PerfLogManager.isRecording) {
                                    val (recPkg, recName, recScale) = resolveEffectiveSessionInfo()
                                    PerfLogManager.startSession(recPkg, recName, recScale)
                                    Toast.makeText(
                                        this@FpsOverlayService,
                                        Lang.str(this@FpsOverlayService, R.string.toast_rec_start, recName, recScale),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                } else {
                                    val saved = PerfLogManager.stopAndSave(this@FpsOverlayService)
                                    val msg = if (saved != null) {
                                        Lang.str(this@FpsOverlayService, R.string.toast_rec_saved, saved.gameName, saved.avgFps, saved.avgWatts)
                                    } else {
                                        Lang.str(this@FpsOverlayService, R.string.toast_rec_short)
                                    }
                                    Toast.makeText(this@FpsOverlayService, msg, Toast.LENGTH_LONG).show()
                                }
                                lastRenderedText = ""
                                renderTelemetryText()
                            } else if (isDragging) {
                                if (isOverCloseZone) {
                                    Toast.makeText(this@FpsOverlayService, Lang.str(this@FpsOverlayService, R.string.toast_hud_closed), Toast.LENGTH_SHORT).show()
                                    stopSelf()
                                    return true
                                }
                                val (screenW, screenH) = getScreenDimensions()
                                val viewW = overlayView?.width ?: 0
                                val viewH = overlayView?.height ?: 0
                                val clampedX = params.x.coerceIn(4, (screenW - viewW - 16).coerceAtLeast(4))
                                val clampedY = params.y.coerceIn(2, (screenH - viewH - 8).coerceAtLeast(2))
                                params.gravity = Gravity.TOP or Gravity.START
                                params.x = clampedX
                                params.y = clampedY
                                try {
                                    windowManager?.updateViewLayout(overlayView, params)
                                } catch (_: Exception) {}
                                prefsMgr.saveHudPosition(isLandscapeMode(), params.x, params.y)
                            }
                            isDragging = false
                            isOverCloseZone = false
                            updateCloseTargetVisual(false)
                            return true
                        }
                    }
                    return false
                }
            })

            windowManager?.addView(tv, params)
        } catch (e: Exception) {
            overlayView = null
            Toast.makeText(this, Lang.str(this, R.string.toast_overlay_error, e.message ?: ""), Toast.LENGTH_LONG).show()
            stopSelf()
        }
    }

    private fun updateCloseTargetVisual(active: Boolean) {
        val cView = closeTargetView ?: return
        if (active) {
            cView.scaleX = 1.18f
            cView.scaleY = 1.18f
            cView.background = UiTheme.ovalBox(UiTheme.ACCENT_RED_ALERT, 4, UiTheme.TEXT_WHITE)
        } else {
            cView.scaleX = 1.0f
            cView.scaleY = 1.0f
            cView.background = UiTheme.ovalBox(UiTheme.CLOSE_ZONE_IDLE, 3, UiTheme.ACCENT_RED_BRIGHT)
        }
    }

    private fun resolveAccentColor(): Int {
        return when (prefsMgr.hudColorAccent) {
            0 -> Color.parseColor("#D4F469") // Volt Lime
            1 -> Color.WHITE                 // White
            2 -> Color.parseColor("#38BDF8") // Blue / Cyan
            else -> Color.parseColor("#EEC14A") // Amber / Yellow
        }
    }

    private fun resolveBaseTextSizeSp(isLand: Boolean): Float {
        val s = hudScale.coerceIn(0.30f, 1.50f)
        val baseAt1x = if (isLand) 10.0f else 10.5f
        return (baseAt1x * s).coerceIn(3.5f, 16.0f)
    }

    private fun scaledPx(baseDpAt1x: Float, minPx: Int = 1): Int {
        val s = hudScale.coerceIn(0.30f, 1.50f)
        return UiTheme.dp(this, baseDpAt1x * s).toInt().coerceAtLeast(minPx)
    }

    private fun scaledDpF(baseDpAt1x: Float, minDp: Float = 2f): Float {
        val s = hudScale.coerceIn(0.30f, 1.50f)
        return (baseDpAt1x * s).coerceAtLeast(minDp)
    }

    private fun withAlpha(color: Int, alpha: Int): Int {
        return Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
    }

    private fun makeCircleDot(sizeDp: Float, color: Int): View {
        val px = scaledPx(sizeDp, minPx = 3)
        return View(this).apply {
            layoutParams = LinearLayout.LayoutParams(px, px)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color)
            }
        }
    }

    private fun makeMonoText(
        text: CharSequence,
        textSizeSp: Float,
        color: Int,
        bold: Boolean = true
    ): TextView {
        val bIdx = bgMode.coerceIn(0, 3)
        return TextView(this).apply {
            this.text = text
            this.textSize = textSizeSp
            this.typeface = Typeface.create(Typeface.MONOSPACE, if (bold) Typeface.BOLD else Typeface.NORMAL)
            setTextColor(color)
            includeFontPadding = false
            isSingleLine = true
            if (bIdx >= 2) {
                setShadowLayer(3.0f, 1.0f, 1.0f, UiTheme.TEXT_SHADOW)
            } else {
                setShadowLayer(1.2f, 0.4f, 0.4f, UiTheme.TEXT_SHADOW)
            }
        }
    }

    private fun buildRecPillView(textSizeSp: Float, elapsedSec: Int, compact: Boolean): View {
        val mm = elapsedSec / 60
        val ss = elapsedSec % 60
        val timeStr = String.format(Locale.US, "%02d:%02d", mm, ss)
        val dotAlpha = if (elapsedSec % 2 == 0) 1.0f else 0.35f

        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val pH = UiTheme.dp(this@FpsOverlayService, if (compact) 4 else 6)
            val pV = UiTheme.dp(this@FpsOverlayService, 2)
            setPadding(pH, pV, pH, pV)
            background = UiTheme.roundBoxDp(
                this@FpsOverlayService,
                UiTheme.HUD_REC_BG,
                6f,
                1f,
                UiTheme.HUD_REC_STROKE
            )

            val dot = makeCircleDot(5.5f, UiTheme.TECH_RED).apply { alpha = dotAlpha }
            addView(dot)

            val recTv = makeMonoText(if (compact) "REC" else "REC", textSizeSp * 0.9f, UiTheme.TECH_RED, true).apply {
                val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                lp.marginStart = UiTheme.dp(this@FpsOverlayService, 4)
                layoutParams = lp
            }
            addView(recTv)

            if (!compact) {
                val timeTv = makeMonoText(timeStr, textSizeSp * 0.82f, UiTheme.HUD_SLATE_300, false).apply {
                    val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    lp.marginStart = UiTheme.dp(this@FpsOverlayService, 4)
                    layoutParams = lp
                }
                addView(timeTv)
            }
        }
    }

    private fun buildHorizontalItemView(entry: HudMetricEntry, textSizeSp: Float, isConcise: Boolean): View {
        if (!isConcise && entry.isWarningPill) {
            return LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val pH = UiTheme.dp(this@FpsOverlayService, 5)
                val pV = UiTheme.dp(this@FpsOverlayService, 1)
                setPadding(pH, pV, pH, pV)
                background = UiTheme.roundBoxDp(
                    this@FpsOverlayService,
                    UiTheme.HUD_REC_BG,
                    5f,
                    1f,
                    UiTheme.HUD_REC_STROKE
                )
                val labelText = if (entry.hLabel.isNotEmpty()) "⚠ ${entry.hLabel} ${entry.fullValue}" else "⚠ ${entry.fullValue}"
                addView(makeMonoText(labelText, textSizeSp * 0.96f, UiTheme.TECH_RED, true))
            }
        }

        val ssb = SpannableStringBuilder()
        if (isConcise) {
            ssb.append(entry.conciseValue)
            ssb.setSpan(ForegroundColorSpan(entry.valueColor), 0, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (entry.isProminent) {
                ssb.setSpan(RelativeSizeSpan(1.10f), 0, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        } else if (entry.isSuffixLabel && entry.hLabel.isNotEmpty()) {
            // e.g. "59.8 FPS" -> bold prominent Volt value + muted smaller "FPS"
            val valEnd = entry.fullValue.length
            ssb.append(entry.fullValue)
            ssb.setSpan(ForegroundColorSpan(entry.valueColor), 0, valEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (entry.isProminent) {
                ssb.setSpan(RelativeSizeSpan(1.10f), 0, valEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            ssb.append(" ")
            val lblStart = ssb.length
            ssb.append(entry.hLabel)
            ssb.setSpan(ForegroundColorSpan(UiTheme.HUD_LABEL_MUTED), lblStart, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            ssb.setSpan(RelativeSizeSpan(0.82f), lblStart, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        } else if (entry.hLabel.isNotEmpty()) {
            // e.g. "Pin 36.2°C", "SoC 41.5°C", "GPU 65%", "RAM 4.2G"
            ssb.append(entry.hLabel)
            ssb.setSpan(ForegroundColorSpan(UiTheme.HUD_LABEL_MUTED), 0, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            ssb.setSpan(RelativeSizeSpan(0.84f), 0, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            ssb.append(" ")
            val valStart = ssb.length
            ssb.append(entry.fullValue)
            ssb.setSpan(ForegroundColorSpan(entry.valueColor), valStart, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        } else {
            // e.g. "4.8W", "16.7ms"
            ssb.append(entry.fullValue)
            ssb.setSpan(ForegroundColorSpan(entry.valueColor), 0, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

        return makeMonoText(ssb, textSizeSp, entry.valueColor, true)
    }

    private fun applyOverlayStyle(config: Configuration? = null) {
        val root = overlayView ?: return
        val isLand = isLandscapeMode(config)
        val idx = sizeLevel.coerceIn(0, 4)
        val bIdx = bgMode.coerceIn(0, 3)
        val layoutMode = prefsMgr.hudLayoutMode // 0: Horizontal Pill, 1: Vertical Column, 2: Mini Dot
        val isConcise = prefsMgr.hudHideLabels
        val accent = resolveAccentColor()

        val maxChipTemp = maxOf(lastCpuTemp, lastGpuTemp, lastSocTemp)
        val guardRedLimit = if (prefsMgr.thermalGuardEnabled) prefsMgr.thermalGuardTempLimit.toFloat() else 43.0f
        val isOverheat = (thermalAlertState == 1) || (cachedBatTemp >= guardRedLimit) || (maxChipTemp >= 85.0f)
        val isRec = PerfLogManager.isRecording

        val strokeColor = when {
            bIdx == 3 -> Color.TRANSPARENT
            isOverheat -> Color.parseColor("#E6FF5252")
            isRec -> Color.parseColor("#B3FF5252")
            layoutMode == 1 && !isConcise -> Color.parseColor("#2EFFFFFF")
            else -> withAlpha(accent, if (bIdx == 2) 0x45 else 0x73)
        }

        val padH = scaledPx(if (isLand) 11f else 12f, minPx = 4)
        val padV = scaledPx(if (isLand) 5.5f else 6.5f, minPx = 2)

        when (layoutMode) {
            2 -> { // Mini Dot Capsule
                root.orientation = LinearLayout.HORIZONTAL
                root.gravity = Gravity.CENTER_VERTICAL
                root.setPadding(padH, padV, padH, padV)
                root.background = UiTheme.roundBoxDp(this, UiTheme.HUD_BG_OPACITY[bIdx], 999f, 1f, strokeColor)
            }
            1 -> { // Vertical Monospace Column (scaled corner radius)
                root.orientation = LinearLayout.VERTICAL
                root.gravity = if (isConcise) Gravity.CENTER_HORIZONTAL else Gravity.START
                val vPadH = scaledPx(if (isConcise) 8f else 11f, minPx = 4)
                val vPadV = scaledPx(8f, minPx = 3)
                root.setPadding(vPadH, vPadV, vPadH, vPadV)
                root.background = UiTheme.roundBoxDp(this, UiTheme.HUD_BG_OPACITY[bIdx], scaledDpF(14f, 6f), 1f, strokeColor)
            }
            else -> { // Horizontal HUD Pill (scaled corner radius)
                root.orientation = LinearLayout.VERTICAL
                root.gravity = if (isLand) Gravity.CENTER else Gravity.START
                root.setPadding(padH, padV, padH, padV)
                root.background = UiTheme.roundBoxDp(this, UiTheme.HUD_BG_OPACITY[bIdx], scaledDpF(12f, 5f), 1f, strokeColor)
            }
        }

        root.elevation = if (bIdx < 3) UiTheme.dpF(this, 6f) else 0f
    }

    private fun renderTelemetryText(config: Configuration? = null) {
        val root = overlayView ?: return
        val isLand = isLandscapeMode(config)
        if (lastKnownIsLand != null && lastKnownIsLand != isLand) {
            lastKnownIsLand = isLand
            lastRenderedText = ""
            applyOverlayStyle(config)
            applyPositionForCurrentOrientation(config)
        } else {
            lastKnownIsLand = isLand
        }

        val layoutMode = prefsMgr.hudLayoutMode
        val isConcise = prefsMgr.hudHideLabels
        val accent = resolveAccentColor()
        val textSizeSp = resolveBaseTextSizeSp(isLand)

        val showFps = prefsMgr.getMetric("m_fps", true)
        val showFrameTime = prefsMgr.getMetric("m_frametime", false)
        val showWatt = prefsMgr.getMetric("m_watt", true)
        val showGpu = prefsMgr.getMetric("m_gpu", true)
        val showVram = prefsMgr.getMetric("m_vram", false)
        val showCpuLoad = prefsMgr.getMetric("m_cpu_load", false)
        val showCpuFreq = prefsMgr.getMetric("m_cpu_freq", false)
        val showGpuFreq = prefsMgr.getMetric("m_gpu_freq", false)
        val showBatTemp = prefsMgr.getMetric("m_bat_temp", true)
        val showSocTemp = prefsMgr.getMetric("m_soc_temp", true)
        val showCpuTemp = prefsMgr.getMetric("m_cpu_temp", false)
        val showGpuTemp = prefsMgr.getMetric("m_gpu_temp", false)
        val showDdrTemp = prefsMgr.getMetric("m_ddr_temp", false)
        val showCamTemp = prefsMgr.getMetric("m_cam_temp", false)
        val showSkinTemp = prefsMgr.getMetric("m_skin_temp", false)
        val showRam = prefsMgr.getMetric("m_ram", false)
        val showAppRam = prefsMgr.getMetric("m_app_ram", false)

        val fpsVal = if (lastFps >= 0f) String.format(Locale.US, "%.1f", lastFps) else "--.-"
        val ftVal = if (lastFrameTimeMs > 0f) String.format(Locale.US, "%.1fms", lastFrameTimeMs) else "--ms"
        val prefix = if (isChargingNow) "+" else ""
        val wVal = if (lastWatts > 0f) String.format(Locale.US, "%s%.1fW", prefix, lastWatts) else if (cachedVoltMv > 0) "${(cachedVoltMv / 1000f).toInt()}V" else "--W"
        val hasValidGpu = showGpu && (lastGpuLoadPct in 0..100)
        val gpuVal = if (hasValidGpu) "${lastGpuLoadPct}%" else ""
        val hasValidVram = showVram && (lastGpuVramMb >= 0)
        val vramVal = if (lastGpuVramMb >= 0) "${lastGpuVramMb}MB" else "--MB"
        val vramConciseVal = if (lastGpuVramMb >= 0) "${lastGpuVramMb}M" else "--M"
        val hasValidCpuLoad = showCpuLoad && (lastCpuLoadPct in 0..100)
        val cpuLoadVal = if (hasValidCpuLoad) "${lastCpuLoadPct}%" else ""
        val cpuFreqVal = if (lastCpuKhz > 0) String.format(Locale.US, "%.2fGHz", lastCpuKhz / 1_000_000f) else "--GHz"
        val cpuFreqConciseVal = if (lastCpuKhz > 0) String.format(Locale.US, "%.1fG", lastCpuKhz / 1_000_000f) else "--G"
        val hasValidGpuFreq = showGpuFreq && (lastGpuFreqMhz > 0)
        val gpuFreqVal = if (hasValidGpuFreq) "${lastGpuFreqMhz}MHz" else ""
        val gpuFreqConciseVal = when {
            lastGpuFreqMhz >= 1000 -> String.format(Locale.US, "%.1fG", lastGpuFreqMhz / 1000f)
            lastGpuFreqMhz > 0 -> "${lastGpuFreqMhz}M"
            else -> ""
        }

        val batVal = if (cachedBatTemp > 0f) String.format(Locale.US, "%.1f°C", cachedBatTemp) else "--°C"
        val socVal = if (lastSocTemp > 0f) String.format(Locale.US, "%.1f°C", lastSocTemp) else "--°C"
        val cpuTempVal = if (lastCpuTemp > 0f) String.format(Locale.US, "%.1f°C", lastCpuTemp) else "--°C"
        val gpuTempVal = if (lastGpuTemp > 0f) String.format(Locale.US, "%.1f°C", lastGpuTemp) else "--°C"
        val ddrTempVal = if (lastDdrTemp > 0f) String.format(Locale.US, "%.1f°C", lastDdrTemp) else "--°C"
        val camTempVal = if (lastCamTemp > 0f) String.format(Locale.US, "%.1f°C", lastCamTemp) else "--°C"
        val skinTempVal = if (lastSkinTemp > 0f) String.format(Locale.US, "%.1f°C", lastSkinTemp) else "--°C"

        val batConcise = if (cachedBatTemp > 0f) "${cachedBatTemp.toInt()}°" else "--°"
        val socConcise = if (lastSocTemp > 0f) "${lastSocTemp.toInt()}°" else "--°"
        val cpuTempConcise = if (lastCpuTemp > 0f) "${lastCpuTemp.toInt()}°" else "--°"
        val gpuTempConcise = if (lastGpuTemp > 0f) "${lastGpuTemp.toInt()}°" else "--°"
        val ddrTempConcise = if (lastDdrTemp > 0f) "${lastDdrTemp.toInt()}°" else "--°"
        val camTempConcise = if (lastCamTemp > 0f) "${lastCamTemp.toInt()}°" else "--°"
        val skinTempConcise = if (lastSkinTemp > 0f) "${lastSkinTemp.toInt()}°" else "--°"

        val ramVal = lastRamText.ifEmpty { "--G" }
        val ramConcise = lastRamText.substringBefore("/").ifEmpty { "--" }.let { if (it.endsWith("G") || it == "--") it else "${it}G" }
        val appRamVal = when {
            lastAppRamKb >= 1_048_576L -> String.format(Locale.US, "%.2fG", lastAppRamKb / 1048576.0)
            lastAppRamKb > 0L -> "${lastAppRamKb / 1024L}MB"
            else -> "--MB"
        }
        val appRamConcise = when {
            lastAppRamKb >= 1_048_576L -> String.format(Locale.US, "%.1fG", lastAppRamKb / 1048576.0)
            lastAppRamKb > 0L -> "${lastAppRamKb / 1024L}M"
            else -> "--M"
        }
        val appRamColor = Color.parseColor("#DDD6FE")

        val guardRedLimit = if (prefsMgr.thermalGuardEnabled) prefsMgr.thermalGuardTempLimit.toFloat() else 43.0f
        val batHot = cachedBatTemp >= guardRedLimit
        val batWarm = cachedBatTemp >= (guardRedLimit - 2.0f)
        val batColor = when {
            batHot -> UiTheme.TECH_RED
            batWarm -> UiTheme.TECH_AMBER
            else -> UiTheme.TECH_EMERALD
        }
        fun chipTempColor(t: Float, normalColor: Int): Int = when {
            t >= 85.0f -> UiTheme.TECH_RED
            t >= 75.0f -> UiTheme.TECH_AMBER
            else -> normalColor
        }

        val maxChipTemp = maxOf(lastCpuTemp, lastGpuTemp, lastSocTemp)
        val isOverheat = (thermalAlertState == 1) || batHot || (maxChipTemp >= 85.0f)
        val isRec = PerfLogManager.isRecording
        val recSec = if (isRec) PerfLogManager.getElapsedSec() else 0

        // Build semantic metric list (ordering matches mockup for both full & concise)
        val entries = mutableListOf<HudMetricEntry>()
        if (showFps) {
            entries.add(HudMetricEntry("FPS", "FPS", isSuffixLabel = true, fullValue = fpsVal, conciseValue = fpsVal, valueColor = accent, isProminent = true))
        }
        if (showFrameTime) {
            entries.add(HudMetricEntry("FT", "", fullValue = ftVal, conciseValue = ftVal, valueColor = UiTheme.HUD_SLATE_300))
        }
        if (isConcise && layoutMode == 0) {
            // Mockup 1B concise horizontal order: FPS · W · GPU% · Bat° · SoC° · RAM
            if (showWatt) entries.add(HudMetricEntry("PWR", "", fullValue = wVal, conciseValue = wVal, valueColor = UiTheme.TECH_AMBER))
            if (hasValidCpuLoad) entries.add(HudMetricEntry("CPU%", "CPU", fullValue = cpuLoadVal, conciseValue = cpuLoadVal, valueColor = UiTheme.TECH_BLUE))
            if (hasValidGpu) entries.add(HudMetricEntry("GPU", "GPU", fullValue = gpuVal, conciseValue = gpuVal, valueColor = UiTheme.HUD_CYAN))
            if (hasValidGpuFreq) entries.add(HudMetricEntry("GCLK", "GPU", fullValue = gpuFreqVal, conciseValue = gpuFreqConciseVal, valueColor = UiTheme.HUD_CYAN))
            if (hasValidVram) entries.add(HudMetricEntry("VRM", "VRAM", fullValue = vramVal, conciseValue = vramConciseVal, valueColor = UiTheme.HUD_SLATE_300))
            if (showCpuFreq) entries.add(HudMetricEntry("CLK", "", fullValue = cpuFreqVal, conciseValue = cpuFreqConciseVal, valueColor = UiTheme.TECH_BLUE))
            if (showBatTemp) entries.add(HudMetricEntry("PIN", "Pin", fullValue = batVal, conciseValue = batConcise, valueColor = batColor, isWarningPill = batHot))
            if (showSocTemp) entries.add(HudMetricEntry("SOC", "SoC", fullValue = socVal, conciseValue = socConcise, valueColor = chipTempColor(lastSocTemp, accent)))
            if (showCpuTemp) entries.add(HudMetricEntry("CPU", "CPU", fullValue = cpuTempVal, conciseValue = cpuTempConcise, valueColor = chipTempColor(lastCpuTemp, accent)))
            if (showGpuTemp) entries.add(HudMetricEntry("GPUT", "GPU", fullValue = gpuTempVal, conciseValue = gpuTempConcise, valueColor = chipTempColor(lastGpuTemp, UiTheme.HUD_CYAN)))
            if (showDdrTemp) entries.add(HudMetricEntry("DDR", "DDR", fullValue = ddrTempVal, conciseValue = ddrTempConcise, valueColor = chipTempColor(lastDdrTemp, UiTheme.HUD_SLATE_300)))
            if (showCamTemp) entries.add(HudMetricEntry("CAM", "CAM", fullValue = camTempVal, conciseValue = camTempConcise, valueColor = chipTempColor(lastCamTemp, UiTheme.HUD_SLATE_300)))
            if (showSkinTemp) entries.add(HudMetricEntry("SKN", "SKN", fullValue = skinTempVal, conciseValue = skinTempConcise, valueColor = chipTempColor(lastSkinTemp, UiTheme.TECH_EMERALD)))
            if (showAppRam) entries.add(HudMetricEntry("APP", "App", fullValue = appRamVal, conciseValue = appRamConcise, valueColor = appRamColor))
            if (showRam) entries.add(HudMetricEntry("RAM", "RAM", fullValue = ramVal, conciseValue = ramConcise, valueColor = Color.WHITE))
        } else {
            // Mockup 1A / 2A / 2B order: FPS, Pin, SoC, ..., PWR, GPU, GCLK, VRAM, CLK, APP, RAM
            if (showBatTemp) entries.add(HudMetricEntry("PIN", "Pin", fullValue = batVal, conciseValue = batConcise, valueColor = batColor, isWarningPill = batHot))
            if (showSocTemp) entries.add(HudMetricEntry("SOC", "SoC", fullValue = socVal, conciseValue = socConcise, valueColor = chipTempColor(lastSocTemp, accent)))
            if (showCpuTemp) entries.add(HudMetricEntry("CPU", "CPU", fullValue = cpuTempVal, conciseValue = cpuTempConcise, valueColor = chipTempColor(lastCpuTemp, accent)))
            if (showGpuTemp) entries.add(HudMetricEntry("GPUT", "GPU", fullValue = gpuTempVal, conciseValue = gpuTempConcise, valueColor = chipTempColor(lastGpuTemp, UiTheme.HUD_CYAN)))
            if (showDdrTemp) entries.add(HudMetricEntry("DDR", "DDR", fullValue = ddrTempVal, conciseValue = ddrTempConcise, valueColor = chipTempColor(lastDdrTemp, UiTheme.HUD_SLATE_300)))
            if (showCamTemp) entries.add(HudMetricEntry("CAM", "CAM", fullValue = camTempVal, conciseValue = camTempConcise, valueColor = chipTempColor(lastCamTemp, UiTheme.HUD_SLATE_300)))
            if (showSkinTemp) entries.add(HudMetricEntry("SKN", "SKN", fullValue = skinTempVal, conciseValue = skinTempConcise, valueColor = chipTempColor(lastSkinTemp, UiTheme.TECH_EMERALD)))
            if (showWatt) entries.add(HudMetricEntry("PWR", "", fullValue = wVal, conciseValue = wVal, valueColor = UiTheme.TECH_AMBER))
            if (hasValidCpuLoad) entries.add(HudMetricEntry("CPU%", "CPU", fullValue = cpuLoadVal, conciseValue = cpuLoadVal, valueColor = UiTheme.TECH_BLUE))
            if (hasValidGpu) entries.add(HudMetricEntry("GPU", "GPU", fullValue = gpuVal, conciseValue = gpuVal, valueColor = UiTheme.HUD_CYAN))
            if (hasValidGpuFreq) entries.add(HudMetricEntry("GCLK", "GPU", fullValue = gpuFreqVal, conciseValue = gpuFreqConciseVal, valueColor = UiTheme.HUD_CYAN))
            if (hasValidVram) entries.add(HudMetricEntry("VRM", "VRAM", fullValue = vramVal, conciseValue = vramConciseVal, valueColor = UiTheme.HUD_SLATE_300))
            if (showCpuFreq) entries.add(HudMetricEntry("CLK", "", fullValue = cpuFreqVal, conciseValue = cpuFreqConciseVal, valueColor = UiTheme.TECH_BLUE))
            if (showAppRam) entries.add(HudMetricEntry("APP", "App", fullValue = appRamVal, conciseValue = appRamConcise, valueColor = appRamColor))
            if (showRam) entries.add(HudMetricEntry("RAM", "RAM", fullValue = ramVal, conciseValue = ramConcise, valueColor = Color.WHITE))
        }
        if (entries.isEmpty()) {
            entries.add(HudMetricEntry("FPS", "FPS", isSuffixLabel = true, fullValue = fpsVal, conciseValue = fpsVal, valueColor = accent, isProminent = true))
        }

        val scaleInt = (hudScale * 100f).toInt()
        // Compute compact signature to avoid unnecessary view rebuilds
        val sig = buildString(128) {
            append(layoutMode).append('|').append(isConcise).append('|').append(isLand).append('|')
            append(scaleInt).append('|').append(bgMode).append('|').append(accent).append('|')
            append(isRec).append(':').append(recSec).append('|').append(isOverheat).append('|').append(thermalAlertState).append('|')
            for (e in entries) {
                append(e.vLabel).append('=').append(if (isConcise) e.conciseValue else e.fullValue).append(':').append(e.valueColor).append(';')
            }
        }
        if (sig == lastRenderedText) return
        lastRenderedText = sig

        // Update border/alert tint if state or scale changed
        val stateCode = (if (isOverheat) 2 else if (isRec) 1 else 0) + (layoutMode * 10) + (if (isConcise) 100 else 0) + (scaleInt * 1000)
        if (stateCode != lastRenderedColor) {
            lastRenderedColor = stateCode
            applyOverlayStyle(config)
        }

        root.removeAllViews()

        when (layoutMode) {
            2 -> { // Mini Dot Capsule
                val dotColor = when {
                    isOverheat || isRec -> UiTheme.TECH_RED
                    thermalAlertState == 2 -> UiTheme.TECH_AMBER
                    else -> accent
                }
                root.addView(makeCircleDot(6f, dotColor))
                val label = when {
                    isOverheat -> "HOT $fpsVal"
                    thermalAlertState == 2 -> "LOW $fpsVal"
                    else -> fpsVal
                }
                val tv = makeMonoText(label, textSizeSp * 1.08f, if (isOverheat) UiTheme.TECH_RED else accent, true).apply {
                    val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    lp.marginStart = UiTheme.dp(this@FpsOverlayService, 6)
                    layoutParams = lp
                }
                root.addView(tv)
            }

            1 -> { // Vertical Monospace Column (Variant 2A Labeled / Variant 2B Ultra-Compact)
                val rowGapPx = scaledPx(3f, minPx = 1)
                if (isConcise) {
                    // Variant 2B: Narrow centered column with top dot + prominent FPS + divider + values
                    val dotColor = if (isOverheat || isRec) UiTheme.TECH_RED else accent
                    val topDot = makeCircleDot(5.5f, dotColor).apply {
                        val lp = layoutParams as LinearLayout.LayoutParams
                        lp.bottomMargin = scaledPx(3.5f, minPx = 1)
                        if (isRec) alpha = if (recSec % 2 == 0) 1.0f else 0.35f
                    }
                    root.addView(topDot)

                    if (isRec) {
                        val recTv = makeMonoText("REC", textSizeSp * 0.78f, UiTheme.TECH_RED, true).apply {
                            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                            lp.bottomMargin = scaledPx(2f, minPx = 1)
                            layoutParams = lp
                        }
                        root.addView(recTv)
                    }

                    entries.forEachIndexed { idxEntry, entry ->
                        val itemSize = if (idxEntry == 0 && entry.isProminent) textSizeSp * 1.14f else textSizeSp * 0.96f
                        val tv = makeMonoText(entry.conciseValue, itemSize, entry.valueColor, true).apply {
                            gravity = Gravity.CENTER
                            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                            if (idxEntry > 0) lp.topMargin = rowGapPx
                            layoutParams = lp
                        }
                        root.addView(tv)

                        // Subtle divider right under FPS
                        if (idxEntry == 0 && entries.size > 1) {
                            val conciseDivW = scaledPx(38f, minPx = 14)
                            val div = View(this).apply {
                                val lp = LinearLayout.LayoutParams(conciseDivW, 1)
                                lp.topMargin = scaledPx(3f, minPx = 1)
                                lp.bottomMargin = scaledPx(1f, minPx = 1)
                                layoutParams = lp
                                setBackgroundColor(UiTheme.HUD_DIVIDER_LIGHT)
                            }
                            root.addView(div)
                        }
                    }
                } else {
                    // Variant 2A: Labeled Vertical Card — Fixed-width label column + tight gap + crisp aligned values
                    val labelColWidthPx = scaledPx(32f, minPx = 12)
                    val colGapPx = scaledPx(9f, minPx = 3)
                    val divWidthPx = scaledPx(86f, minPx = 30)

                    val headerRow = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    }
                    val dotColor = if (isOverheat || isRec) UiTheme.TECH_RED else accent
                    headerRow.addView(makeCircleDot(5f, dotColor).apply {
                        if (isRec) alpha = if (recSec % 2 == 0) 1.0f else 0.35f
                    })
                    val headerLabel = when {
                        isRec -> {
                            val mm = recSec / 60
                            val ss = recSec % 60
                            String.format(Locale.US, "REC %02d:%02d", mm, ss)
                        }
                        isOverheat -> "HOT ALERT"
                        scaleLabel.isNotBlank() -> "HUD ${scaleLabel.uppercase(Locale.US)}"
                        else -> "HUD"
                    }
                    val headerTv = makeMonoText(
                        headerLabel,
                        textSizeSp * 0.78f,
                        if (isRec || isOverheat) UiTheme.TECH_RED else UiTheme.HUD_LABEL_MUTED,
                        true
                    ).apply {
                        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        lp.marginStart = scaledPx(4.5f, minPx = 2)
                        lp.marginEnd = scaledPx(7f, minPx = 3)
                        layoutParams = lp
                    }
                    headerRow.addView(headerTv)
                    headerRow.addView(makeMonoText("••", textSizeSp * 0.75f, UiTheme.HUD_DOT_SEPARATOR, true))
                    root.addView(headerRow)

                    // Hairline divider
                    val divider = View(this).apply {
                        val lp = LinearLayout.LayoutParams(divWidthPx, 1)
                        lp.topMargin = scaledPx(3.5f, minPx = 1)
                        lp.bottomMargin = scaledPx(3.5f, minPx = 1)
                        layoutParams = lp
                        setBackgroundColor(UiTheme.HUD_DIVIDER_LIGHT)
                    }
                    root.addView(divider)

                    entries.forEachIndexed { idxEntry, entry ->
                        val row = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            val lp = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            )
                            if (idxEntry > 0) lp.topMargin = rowGapPx
                            layoutParams = lp
                        }
                        val lblTv = makeMonoText(entry.vLabel, textSizeSp * 0.90f, UiTheme.HUD_LABEL_MUTED, true).apply {
                            gravity = Gravity.START
                            val lp = LinearLayout.LayoutParams(labelColWidthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
                            lp.marginEnd = colGapPx
                            layoutParams = lp
                        }
                        val valText = if (entry.isWarningPill) "⚠ ${entry.fullValue}" else entry.fullValue
                        val valSize = if (entry.isProminent) textSizeSp * 1.10f else textSizeSp * 0.96f
                        val valTv = makeMonoText(valText, valSize, entry.valueColor, true).apply {
                            gravity = Gravity.START
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            )
                        }
                        row.addView(lblTv)
                        row.addView(valTv)
                        root.addView(row)
                    }
                }
            }

            else -> { // Horizontal HUD Pill (Variant 1A Full / 1B Concise / 1C REC / 1D Thermal Alert)
                val sepChar = if (isConcise) "·" else "|"
                val sepColor = if (isConcise) UiTheme.HUD_DOT_SEPARATOR else UiTheme.HUD_SEPARATOR
                val sepMarginPx = scaledPx(if (isConcise) 4.5f else 6.5f, minPx = 2)

                val itemViews = mutableListOf<View>()
                if (isRec) {
                    itemViews.add(buildRecPillView(textSizeSp, recSec, compact = isConcise))
                }
                if (thermalAlertState == 2) {
                    itemViews.add(makeMonoText("🪫 LOW", textSizeSp * 0.92f, UiTheme.TECH_AMBER, true))
                }
                for (entry in entries) {
                    itemViews.add(buildHorizontalItemView(entry, textSizeSp, isConcise))
                }

                val rows: List<List<View>> = if (isLand) {
                    listOf(itemViews)
                } else {
                    val perRow = if (isConcise) 4 else 3
                    itemViews.chunked(perRow)
                }

                rows.forEachIndexed { rowIdx, rowItems ->
                    val rowLayout = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        val lp = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                        if (rowIdx > 0) lp.topMargin = UiTheme.dp(this@FpsOverlayService, 3)
                        layoutParams = lp
                    }
                    rowItems.forEachIndexed { colIdx, child ->
                        if (colIdx > 0) {
                            val sepTv = makeMonoText(sepChar, textSizeSp * 0.92f, sepColor, true).apply {
                                val lp = LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.WRAP_CONTENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT
                                )
                                lp.marginStart = sepMarginPx
                                lp.marginEnd = sepMarginPx
                                layoutParams = lp
                            }
                            rowLayout.addView(sepTv)
                        }
                        rowLayout.addView(child)
                    }
                    root.addView(rowLayout)
                }
            }
        }

        ensureOverlayWithinBounds(config)
    }

    private fun readInstantWattage() {
        try {
            val bm = batteryManager ?: return
            val rawCurr = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            val voltMv = cachedVoltMv
            if (rawCurr != Int.MIN_VALUE && rawCurr != 0 && voltMv > 0) {
                val absCurr = abs(rawCurr.toDouble())
                val amps = if (absCurr > 15_000.0) absCurr / 1_000_000.0 else absCurr / 1_000.0
                val volts = voltMv / 1_000.0
                val cellMultiplier = if (prefsMgr.dualCellBattery) 2.0 else 1.0
                val instWatts = (amps * volts * cellMultiplier).toFloat()
                if (instWatts in 0.1f..240f) {
                    lastWatts = instWatts
                }
            }
        } catch (_: Exception) {}
    }

    private fun isProcessAlive(proc: Process?): Boolean {
        if (proc == null) return false
        return try {
            proc.exitValue()
            false
        } catch (_: IllegalThreadStateException) {
            true
        }
    }

    private fun ensureShellSession(): Boolean {
        try {
            if (isProcessAlive(shellProcess) && shellWriter != null && shellReader != null) {
                return true
            }
            closeShellSession()
            if (!ShizukuHelper.isBinderAlive()) return false

            val proc = ShizukuHelper.newShellProcess(arrayOf("sh"))
            // Drain stderr on a daemon thread so the 64KB kernel pipe can NEVER fill up & stall after ~5 minutes
            thread(isDaemon = true, name = "HudShStderrDrain") {
                try {
                    val buf = ByteArray(1024)
                    val err = proc.errorStream
                    while (err.read(buf) != -1) { /* discard */ }
                } catch (_: Exception) {}
            }
            val writer = BufferedWriter(OutputStreamWriter(proc.outputStream, Charsets.UTF_8), 2048)
            val reader = BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8), 4096)

            val initMarker = "___HUD_INIT_${System.nanoTime()}___"
            val initCmd = "exec 2>/dev/null; " +
                    "DRM_NODE=\"\"; for f in /sys/class/drm/sde-crtc-0/measured_fps /sys/class/drm/card0/sde-crtc-0/measured_fps; do if [ -r \"\$f\" ]; then DRM_NODE=\"\$f\"; break; fi; done; " +
                    "printf \"$initMarker\\n\"\n"
            writer.write(initCmd)
            writer.flush()

            while (true) {
                val line = reader.readLine() ?: break
                if (line == initMarker) break
            }

            shellProcess = proc
            shellWriter = writer
            shellReader = reader
            return true
        } catch (_: Exception) {
            closeShellSession()
            return false
        }
    }

    private fun closeShellSession() {
        val proc = shellProcess
        val w = shellWriter
        val r = shellReader
        shellProcess = null
        shellWriter = null
        shellReader = null
        try { proc?.destroy() } catch (_: Exception) {}
        try { w?.close() } catch (_: Exception) {}
        try { r?.close() } catch (_: Exception) {}
    }

    private fun execPersistentShizuku(cmd: String): String {
        synchronized(shellLock) {
            if (!ensureShellSession()) return ""
            return try {
                val writer = shellWriter ?: return ""
                val reader = shellReader ?: return ""
                val marker = "___HUD_EOF_${System.nanoTime()}___"

                writer.write("$cmd\nprintf \"$marker\\n\"\n")
                writer.flush()

                val out = StringBuilder(512)
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line == marker) break
                    out.append(line).append('\n')
                }
                out.toString()
            } catch (_: Exception) {
                closeShellSession()
                ""
            }
        }
    }

    private fun computeNextIntervalMs(): Long {
        return when (pollMode) {
            1 -> 150L
            2 -> 300L
            3 -> 1000L
            else -> when {
                isIdleMode -> 1200L
                targetPkg.isNotEmpty() || detectedPkg.isNotEmpty() || isLandscapeMode() || lastFps > 1f -> 250L
                else -> 500L
            }
        }
    }

    private fun isSystemOrLauncherPkg(pkg: String): Boolean {
        return pkg.isBlank() ||
                pkg == packageName ||
                pkg == "com.android.systemui" ||
                pkg.contains("launcher") ||
                pkg.contains("permissioncontroller") ||
                pkg.contains("gamecube") ||
                pkg.contains("inputmethod") ||
                pkg == "com.android.settings"
    }

    private fun resolveAppName(pkg: String): String {
        return try {
            val ai = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(ai).toString().ifBlank { pkg }
        } catch (_: Exception) {
            pkg
        }
    }

    private fun startTelemetryLoop() {
        telemetryThread = thread(name = "HudTelemetryLoop") {
            val sb = StringBuilder(256)

            while (isRunning) {
                if (!isScreenOn) {
                    try { Thread.sleep(1500) } catch (_: InterruptedException) {}
                    continue
                }

                try {
                    tickCounter++
                    val nowMs = SystemClock.uptimeMillis()
                    val activePkg = ShizukuHelper.sanitizePackageName(targetPkg.ifBlank { detectedPkg })
                    val showFps = prefsMgr.getMetric("m_fps", true)
                    val showFrameTime = prefsMgr.getMetric("m_frametime", false)
                    val needFrameStats = showFps || showFrameTime
                    val showWatt = prefsMgr.getMetric("m_watt", true)
                    val showGpu = prefsMgr.getMetric("m_gpu", true)

                    // Chu kỳ nhanh (150ms-300ms, mỗi tick): Đo công suất điện tiêu thụ tức thời
                    if (showWatt) {
                        readInstantWattage()
                    }

                    sb.setLength(0)

                    // Chu kỳ nhanh: Đọc trực tiếp mức tải GPU (%) từ đa node sysfs (Adreno + Kernel GPU + MediaTek + Mali — mở khóa đầy đủ khi có Root)
                    if (showGpu) {
                        sb.append("gload=-1; if [ -r /sys/class/kgsl/kgsl-3d0/gpu_busy_percentage ]; then read -r gload < /sys/class/kgsl/kgsl-3d0/gpu_busy_percentage 2>/dev/null; elif [ -r /sys/kernel/gpu/gpu_busy ]; then read -r gload < /sys/kernel/gpu/gpu_busy 2>/dev/null; elif [ -r /sys/module/ged/parameters/gpu_loading ]; then read -r gload < /sys/module/ged/parameters/gpu_loading 2>/dev/null; elif [ -r /sys/class/misc/mali0/device/utilization ]; then read -r gload < /sys/class/misc/mali0/device/utilization 2>/dev/null; fi; printf \"GPU_LOAD=%s\\n\" \"\$gload\"; ")
                    }

                    // Chu kỳ nhanh: SurfaceFlinger Timestats và DRM FPS node
                    if (needFrameStats) {
                        if (initializedStatsForPkg != activePkg) {
                            sb.append("dumpsys SurfaceFlinger --timestats -clear -enable >/dev/null 2>&1; ")
                            initializedStatsForPkg = activePkg
                        }
                        sb.append("if [ -n \"\$DRM_NODE\" ] && [ ").append(frozenDrmTicks).append(" -lt 4 ]; then read -r dv < \"\$DRM_NODE\" 2>/dev/null && printf \"DRM_FPS=%s\\n\" \"\$dv\"; fi; ")
                        sb.append("printf \"===TIMESTATS===\\n\"; ")
                        sb.append("dumpsys SurfaceFlinger --timestats -dump; ")
                    }

                    if (sb.isNotEmpty()) {
                        val rawOut = execPersistentShizuku(sb.toString())
                        val splitIdx = rawOut.indexOf("===TIMESTATS===")
                        val batchSection = if (splitIdx >= 0) rawOut.substring(0, splitIdx) else rawOut
                        val timeStatsSection = if (splitIdx >= 0) rawOut.substring(splitIdx + 15) else ""

                        val drmFpsFallback = parseFastBatchOutput(batchSection)

                        if (needFrameStats) {
                            val currentMeasurePkg = targetPkg.ifBlank { detectedPkg }
                            lastFps = parseRealFps(currentMeasurePkg, timeStatsSection, drmFpsFallback)
                            // Rolling 8-sample frame-time window (Scene recent_frames = 6~12)
                            if (lastFps > 1f) {
                                val instFt = (1000f / lastFps).coerceIn(4f, 500f)
                                if (frameTimeWindow.size >= 8) frameTimeWindow.removeFirst()
                                frameTimeWindow.addLast(instFt)
                                lastFrameTimeMs = frameTimeWindow.average().toFloat()
                            } else if (lastFps <= 0f) {
                                frameTimeWindow.clear()
                                lastFrameTimeMs = -1f
                            }
                        }
                    }

                    // Idle Detection (Scene idle_delay = 5s): slow polling when screen is static & not gaming
                    val staticIdleCandidate = (pollMode == 0 && targetPkg.isEmpty() && !PerfLogManager.isRecording && !isLandscapeMode() && lastFps <= 2f)
                    if (staticIdleCandidate) {
                        if (idleStartTimeMs == 0L) {
                            idleStartTimeMs = nowMs
                        } else if (nowMs - idleStartTimeMs >= 5000L) {
                            isIdleMode = true
                        }
                    } else {
                        idleStartTimeMs = 0L
                        isIdleMode = false
                    }

                    mainHandler.post { renderTelemetryText() }
                } catch (_: Exception) {}

                try {
                    Thread.sleep(computeNextIntervalMs())
                } catch (_: InterruptedException) {}
            }
        }
    }

    // Dedicated 1s hardware & system telemetry thread completely decoupled from the persistent FPS shell.
    // Handles ALL thermals + CPU% + CPU CLK + GPU CLK + VRAM + RAM + FG App via fresh reads so nothing ever freezes.
    private fun startThermalLoop() {
        thermalThread = thread(name = "HudStatsLoop") {
            var statsTick = 0
            var graceTicks = 0
            while (isRunning) {
                if (!isScreenOn) {
                    try { Thread.sleep(1500) } catch (_: InterruptedException) {}
                    continue
                }

                try {
                    val nowMs = SystemClock.uptimeMillis()
                    val is2sTick = (statsTick % 2 == 0)
                    val targetStillAlive = pollAllSystemAndThermalStats(is2sTick)
                    statsTick++

                    if (targetPkg.isNotEmpty()) {
                        if (!targetStillAlive) {
                            graceTicks++
                            if (graceTicks > 5) {
                                mainHandler.post { stopSelf() }
                                break
                            }
                        } else {
                            graceTicks = 0
                        }
                    }

                    evaluateThermalGuard(nowMs)
                    if (PerfLogManager.isRecording) {
                        PerfLogManager.addSample(lastFps, lastWatts, cachedBatTemp, lastSocTemp, lastGpuVramMb, lastCpuKhz)
                    }
                    mainHandler.post { renderTelemetryText() }
                } catch (_: Exception) {}

                try {
                    Thread.sleep(1000L)
                } catch (_: InterruptedException) {}
            }
        }
    }

    private fun normalizeTempC(raw: Float, isBatteryNode: Boolean = false): Float {
        return when {
            raw > 1000f -> raw / 1000f
            isBatteryNode && raw > 80f -> raw / 10f
            raw > 150f -> raw / 10f
            else -> raw
        }
    }

    private fun readDirectBatteryTempC(): Float {
        val paths = arrayOf("/sys/class/power_supply/battery/temp", "/sys/class/power_supply/bms/temp")
        for (p in paths) {
            try {
                val f = File(p)
                if (f.canRead()) {
                    val raw = f.readText().trim().toFloatOrNull() ?: continue
                    val deg = normalizeTempC(raw, isBatteryNode = true)
                    if (deg in 0.5f..80f) return deg
                }
            } catch (_: Exception) {}
        }
        return 0f
    }

    private fun readDirectSysfsThermals(): List<Triple<String, Float, Int>> {
        if (directSysfsThermalSupported == false) return emptyList()
        val out = ArrayList<Triple<String, Float, Int>>(24)
        for (i in 0..120) {
            try {
                val typeFile = File("/sys/class/thermal/thermal_zone$i/type")
                val tempFile = File("/sys/class/thermal/thermal_zone$i/temp")
                if (typeFile.canRead() && tempFile.canRead()) {
                    val name = typeFile.readText().trim()
                    val raw = tempFile.readText().trim().toFloatOrNull() ?: continue
                    if (name.isNotEmpty()) {
                        val isBat = name.equals("battery", ignoreCase = true) || name.equals("bms", ignoreCase = true)
                        val deg = normalizeTempC(raw, isBatteryNode = isBat)
                        if (deg in 0.5f..120f) {
                            out.add(Triple(name, deg, -1))
                        }
                    }
                }
            } catch (_: Exception) {}
        }
        directSysfsThermalSupported = out.isNotEmpty()
        return out
    }

    private fun parseThermalServiceDump(lines: List<String>): List<Triple<String, Float, Int>> {
        val currentHal = ArrayList<Triple<String, Float, Int>>(16)
        val cachedHal = ArrayList<Triple<String, Float, Int>>(16)
        // section: 0 = other, 1 = Cached temperatures, 2 = Current temperatures from HAL
        var section = 0

        for (rawLine in lines) {
            val l = rawLine.trim()
            if (l.isEmpty()) continue
            when {
                l.startsWith("Current temperatures from HAL") -> {
                    section = 2
                    continue
                }
                l.startsWith("Cached temperatures") -> {
                    section = 1
                    continue
                }
                l.startsWith("Current cooling devices") ||
                        l.startsWith("Temperature static thresholds") ||
                        l.startsWith("ThermalEventListeners") ||
                        l.startsWith("ThermalStatusListeners") -> {
                    section = 0
                    continue
                }
            }
            if (section == 0 || !l.contains("Temperature{")) continue

            var tv = 0f
            var tp = -1
            var name = ""
            val mFull = HAL_TEMP_REGEX.find(l)
            if (mFull != null) {
                tv = mFull.groupValues[1].toFloatOrNull() ?: 0f
                tp = mFull.groupValues[2].toIntOrNull() ?: -1
                name = mFull.groupValues[3].trim()
            } else {
                val mFallback = HAL_TEMP_FALLBACK_REGEX.find(l) ?: continue
                tv = mFallback.groupValues[1].toFloatOrNull() ?: 0f
                tp = mFallback.groupValues[2].toIntOrNull() ?: -1
            }

            if (tv in 0.5f..120f) {
                val item = Triple(name, tv, tp)
                if (section == 2) currentHal.add(item) else cachedHal.add(item)
            }
        }
        return if (currentHal.isNotEmpty()) currentHal else cachedHal
    }

    private fun readDirectCpuFreqKhz(): Long {
        var maxKhz = 0L
        for (i in 0..11) {
            try {
                val f = File("/sys/devices/system/cpu/cpufreq/policy$i/scaling_cur_freq")
                if (f.canRead()) {
                    val v = f.readText().trim().toLongOrNull() ?: 0L
                    if (v > maxKhz) maxKhz = v
                }
            } catch (_: Exception) {}
        }
        if (maxKhz > 0L) return maxKhz
        for (i in 0..11) {
            try {
                val f = File("/sys/devices/system/cpu/cpu$i/cpufreq/scaling_cur_freq")
                if (f.canRead()) {
                    val v = f.readText().trim().toLongOrNull() ?: 0L
                    if (v > maxKhz) maxKhz = v
                }
            } catch (_: Exception) {}
        }
        return maxKhz
    }

    private fun normalizeGpuFreqMhz(rawVal: Long): Int {
        if (rawVal <= 0L) return 0
        val mhz = when {
            rawVal >= 1_000_000L -> (rawVal / 1_000_000L).toInt()
            rawVal >= 10_000L -> (rawVal / 1_000L).toInt()
            else -> rawVal.toInt()
        }
        return if (mhz in 50..3500) mhz else 0
    }

    private fun readDirectGpuFreqMhz(): Int {
        val paths = arrayOf(
            "/sys/class/kgsl/kgsl-3d0/clock_mhz",
            "/sys/class/kgsl/kgsl-3d0/devfreq/cur_freq",
            "/sys/class/kgsl/kgsl-3d0/gpuclk",
            "/sys/kernel/gpu/gpu_clock",
            "/sys/class/misc/mali0/device/devfreq/cur_freq"
        )
        for (p in paths) {
            try {
                val f = File(p)
                if (f.canRead()) {
                    val raw = f.readText().trim().toLongOrNull() ?: continue
                    val mhz = normalizeGpuFreqMhz(raw)
                    if (mhz > 0) return mhz
                }
            } catch (_: Exception) {}
        }
        return 0
    }

    private fun readDirectSystemRamText(): String {
        return try {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return ""
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            if (mi.totalMem > 0L) {
                val totalGb = mi.totalMem / 1_073_741_824.0
                val usedGb = (mi.totalMem - mi.availMem).coerceAtLeast(0L) / 1_073_741_824.0
                String.format(Locale.US, "%.1f/%.0fG", usedGb, totalGb)
            } else ""
        } catch (_: Exception) {
            ""
        }
    }

    // Returns true if targetPkg is still alive (or no targetPkg set)
    private fun pollAllSystemAndThermalStats(is2sTick: Boolean): Boolean {
        // 1. Zero-overhead direct Java reads (Battery sticky + sysfs, CPU CLK, GPU CLK, System RAM)
        pollBatterySticky()
        var batFromSysfs = readDirectBatteryTempC()
        if (batFromSysfs > 0f) {
            cachedBatTemp = batFromSysfs
        }

        val showCpuLoad = prefsMgr.getMetric("m_cpu_load", false)
        val showCpuFreq = prefsMgr.getMetric("m_cpu_freq", false) || PerfLogManager.isRecording
        val showGpuFreq = prefsMgr.getMetric("m_gpu_freq", false)
        val showVram = prefsMgr.getMetric("m_vram", false) || PerfLogManager.isRecording
        val showRam = prefsMgr.getMetric("m_ram", false)
        val showAppRam = prefsMgr.getMetric("m_app_ram", false)

        val wantChipThermal = prefsMgr.getMetric("m_soc_temp", true) ||
                prefsMgr.getMetric("m_cpu_temp", false) ||
                prefsMgr.getMetric("m_gpu_temp", false) ||
                prefsMgr.getMetric("m_ddr_temp", false) ||
                prefsMgr.getMetric("m_cam_temp", false) ||
                prefsMgr.getMetric("m_skin_temp", false) ||
                PerfLogManager.isRecording
        val wantBatThermal = prefsMgr.getMetric("m_bat_temp", true) || prefsMgr.thermalGuardEnabled || PerfLogManager.isRecording

        var directCpuKhz = 0L
        if (showCpuFreq) {
            directCpuKhz = readDirectCpuFreqKhz()
            if (directCpuKhz > 0L) lastCpuKhz = directCpuKhz
        }

        var directGpuMhz = 0
        if (showGpuFreq) {
            directGpuMhz = readDirectGpuFreqMhz()
            if (directGpuMhz > 0) lastGpuFreqMhz = directGpuMhz
        }

        val sysRamFallback = if (showRam) readDirectSystemRamText() else ""
        if (showRam && sysRamFallback.isNotEmpty()) {
            lastRamText = sysRamFallback
        }

        val sensors = ArrayList<Triple<String, Float, Int>>(32)
        if (wantChipThermal) {
            sensors.addAll(readDirectSysfsThermals())
        }

        val activePkg = ShizukuHelper.sanitizePackageName(targetPkg.ifBlank { detectedPkg })
        val needFgAct = targetPkg.isEmpty() && (is2sTick || detectedPkg.isEmpty())
        val needPid = activePkg.isNotEmpty() && (is2sTick || targetPkg.isNotEmpty())
        val needVramNow = showVram && (is2sTick || lastGpuVramMb < 0)
        val needSysRamShizuku = showRam && (is2sTick || lastRamText.isEmpty()) && sysRamFallback.isEmpty()
        val needAppRamShizuku = showAppRam && activePkg.isNotEmpty() && (is2sTick || lastAppRamKb <= 0L)
        val needCpuFreqShizuku = showCpuFreq && directCpuKhz <= 0L
        val needGpuFreqShizuku = showGpuFreq && directGpuMhz <= 0
        val needBatShizuku = wantBatThermal && batFromSysfs <= 0f
        val needChipShizuku = wantChipThermal && sensors.isEmpty()

        val needAnyShizuku = needChipShizuku || needBatShizuku || showCpuLoad || needCpuFreqShizuku ||
                needGpuFreqShizuku || needFgAct || needPid || needVramNow || needSysRamShizuku || needAppRamShizuku

        var targetAlive = true
        var sawPidCheck = false
        var pidSet = emptySet<String>()
        var globalGpuBytes = -1L
        val procGpuMap = HashMap<String, Long>(8)
        var appPssKb = 0L
        var memTotalKb = 0L
        var memAvailKb = 0L
        var maxShizukuCpuKhz = 0L
        var shizukuGpuMhz = 0

        // 2. Single fresh Shizuku shell command per second (completely isolated from FPS persistent pipe)
        if (needAnyShizuku && ShizukuHelper.isBinderAlive()) {
            val cmdSb = StringBuilder(512)
            if (needBatShizuku) {
                cmdSb.append("for bf in /sys/class/power_supply/battery/temp /sys/class/power_supply/bms/temp; do [ -r \"\$bf\" ] && echo \"BAT_SYSFS:\$(cat \"\$bf\" 2>/dev/null)\" && break; done; ")
            }
            if (showCpuLoad) {
                cmdSb.append("cs=\$(head -n 1 /proc/stat 2>/dev/null); [ -n \"\$cs\" ] && echo \"CPU_STAT=\$cs\"; ")
            }
            if (needGpuFreqShizuku) {
                cmdSb.append("gv=\"\"; for gf in /sys/class/kgsl/kgsl-3d0/clock_mhz /sys/class/kgsl/kgsl-3d0/devfreq/cur_freq /sys/class/kgsl/kgsl-3d0/gpuclk /sys/kernel/gpu/gpu_clock /sys/devices/platform/soc/*.qcom,kgsl-3d0/kgsl/kgsl-3d0/clock_mhz /sys/devices/platform/soc/*.qcom,kgsl-3d0/devfreq/*.qcom,kgsl-3d0/cur_freq /sys/class/devfreq/*kgsl*/cur_freq /sys/class/devfreq/*gpu*/cur_freq /sys/class/devfreq/*mali*/cur_freq; do if [ -r \"\$gf\" ]; then gv=\$(cat \"\$gf\" 2>/dev/null); [ -n \"\$gv\" ] && echo \"GPU_CLK:\$gv\" && break; fi; done; ")
                cmdSb.append("if [ -z \"\$gv\" ] && [ -r /proc/gpufreqv2/gpufreq_status ]; then mf=\$(grep -m 1 -E 'cur_freq|freq:' /proc/gpufreqv2/gpufreq_status 2>/dev/null); [ -n \"\$mf\" ] && echo \"GPU_CLK_MTK:\$mf\"; fi; ")
            }
            if (needChipShizuku || needCpuFreqShizuku) {
                cmdSb.append("grep -H . ")
                if (needChipShizuku) {
                    cmdSb.append("/sys/class/thermal/thermal_zone*/type /sys/class/thermal/thermal_zone*/temp ")
                }
                if (needCpuFreqShizuku) {
                    cmdSb.append("/sys/devices/system/cpu/cpufreq/policy*/scaling_cur_freq /sys/devices/system/cpu/cpu*/cpufreq/scaling_cur_freq ")
                }
                cmdSb.append("2>/dev/null; ")
            }
            if (needFgAct) {
                cmdSb.append("echo \"FG_ACT=\$(dumpsys activity activities 2>/dev/null | grep -m 1 -E 'topResumedActivity|mResumedActivity')\"; ")
            }
            if (needPid) {
                val tagKey = if (targetPkg.isNotEmpty()) "PID" else "DPID"
                cmdSb.append("echo \"$tagKey=\$(pidof ").append(activePkg).append(" 2>/dev/null)\"; ")
            }
            if (needVramNow) {
                cmdSb.append("dumpsys gpu 2>/dev/null | grep -E 'Global total|Proc '; ")
            }
            if (needAppRamShizuku) {
                cmdSb.append("p1=\$(pidof ").append(activePkg).append(" 2>/dev/null | awk '{print \$1}'); if [ -n \"\$p1\" ] && [ -r \"/proc/\$p1/status\" ]; then grep -m 1 '^VmRSS:' \"/proc/\$p1/status\" 2>/dev/null; fi; ")
            }
            if (needSysRamShizuku) {
                cmdSb.append("head -n 3 /proc/meminfo 2>/dev/null; ")
            }

            val outLines = ShizukuHelper.runCommand(cmdSb.toString())
            val zoneTypes = HashMap<String, String>(64)
            val zoneTemps = HashMap<String, Float>(64)

            for (rawLine in outLines) {
                val line = rawLine.trim()
                if (line.isEmpty()) continue
                when {
                    line.startsWith("BAT_SYSFS:") -> {
                        val raw = line.substring(10).trim().toFloatOrNull()
                        if (raw != null) {
                            val deg = normalizeTempC(raw, isBatteryNode = true)
                            if (deg in 0.5f..80f) batFromSysfs = deg
                        }
                    }
                    line.startsWith("CPU_STAT=") -> {
                        val parts = line.substring(9).trim().split(WS_REGEX)
                        if (parts.size >= 8 && parts[0] == "cpu") {
                            var total = 0L
                            for (i in 1..7) total += parts[i].toLongOrNull() ?: 0L
                            val idle = (parts[4].toLongOrNull() ?: 0L) + (parts[5].toLongOrNull() ?: 0L)
                            if (prevCpuTotal >= 0L && total > prevCpuTotal) {
                                val dTotal = total - prevCpuTotal
                                val dIdle = (idle - prevCpuIdle).coerceAtLeast(0L)
                                lastCpuLoadPct = (((dTotal - dIdle) * 100L) / dTotal).toInt().coerceIn(0, 100)
                            }
                            prevCpuTotal = total
                            prevCpuIdle = idle
                        }
                    }
                    line.startsWith("GPU_CLK:") -> {
                        val raw = line.substring(8).trim().toLongOrNull() ?: 0L
                        val mhz = normalizeGpuFreqMhz(raw)
                        if (mhz > 0) shizukuGpuMhz = mhz
                    }
                    line.startsWith("GPU_CLK_MTK:") -> {
                        val raw = NUM_REGEX.find(line.substring(12))?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                        val mhz = normalizeGpuFreqMhz(raw)
                        if (mhz > 0) shizukuGpuMhz = mhz
                    }
                    line.startsWith("FG_ACT=") -> {
                        val slashIdx = line.indexOf('/')
                        if (slashIdx > 7) {
                            val beforeSlash = line.substring(7, slashIdx)
                            val pkgCandidate = beforeSlash.substringAfterLast(' ').trim()
                            if (pkgCandidate.contains('.')) {
                                if (pkgCandidate.contains("launcher")) {
                                    detectedPkg = ""
                                    detectedAppName = ""
                                    lastAppRamKb = 0L
                                } else if (!isSystemOrLauncherPkg(pkgCandidate)) {
                                    if (pkgCandidate != detectedPkg) {
                                        detectedPkg = pkgCandidate
                                        detectedAppName = resolveAppName(pkgCandidate)
                                        lastAppRamKb = 0L
                                    }
                                }
                            }
                        }
                    }
                    line.startsWith("PID=") -> {
                        sawPidCheck = true
                        val rawPids = line.substring(4).trim()
                        if (rawPids.isNotEmpty()) pidSet = rawPids.split(WS_REGEX).toSet()
                    }
                    line.startsWith("DPID=") -> {
                        val rawPids = line.substring(5).trim()
                        if (rawPids.isNotEmpty()) pidSet = rawPids.split(WS_REGEX).toSet()
                    }
                    line.startsWith("Global total:") -> {
                        globalGpuBytes = line.substring(13).trim().toLongOrNull() ?: -1L
                    }
                    line.startsWith("Proc ") && line.contains(" total:") -> {
                        val pidKey = line.substringAfter("Proc ").substringBefore(" total:").trim()
                        val bytesVal = line.substringAfter("total:").trim().toLongOrNull() ?: 0L
                        procGpuMap[pidKey] = bytesVal
                    }
                    line.startsWith("VmRSS:") -> {
                        appPssKb = NUM_REGEX.find(line)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                    }
                    line.startsWith("MemTotal:") -> {
                        memTotalKb = NUM_REGEX.find(line)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                    }
                    line.startsWith("MemAvailable:") -> {
                        memAvailKb = NUM_REGEX.find(line)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                    }
                    else -> {
                        val sep = line.indexOf(':')
                        if (sep > 0 && sep < line.length - 1) {
                            val key = line.substring(0, sep).trim()
                            val value = line.substring(sep + 1).trim()
                            when {
                                key.endsWith("/type") -> zoneTypes[key.removeSuffix("/type")] = value
                                key.endsWith("/temp") -> {
                                    val raw = value.toFloatOrNull()
                                    if (raw != null) zoneTemps[key.removeSuffix("/temp")] = raw
                                }
                                key.endsWith("/scaling_cur_freq") -> {
                                    val khz = value.toLongOrNull() ?: 0L
                                    if (khz > maxShizukuCpuKhz) maxShizukuCpuKhz = khz
                                }
                            }
                        }
                    }
                }
            }

            if (needChipShizuku && zoneTypes.isNotEmpty()) {
                for ((zonePath, name) in zoneTypes) {
                    val raw = zoneTemps[zonePath] ?: continue
                    if (name.isEmpty()) continue
                    val isBat = name.equals("battery", ignoreCase = true) || name.equals("bms", ignoreCase = true)
                    val deg = normalizeTempC(raw, isBatteryNode = isBat)
                    if (deg in 0.5f..120f) {
                        sensors.add(Triple(name, deg, -1))
                    }
                }
            }

            // Fallback A: Exact "SOI CẢM BIẾN" cat loop if grep -H returned nothing for thermal zones
            if (wantChipThermal && sensors.isEmpty()) {
                val catCmd = "for z in /sys/class/thermal/thermal_zone*; do " +
                        "[ -r \"\$z/temp\" ] && [ -r \"\$z/type\" ] && " +
                        "echo \"\$(cat \"\$z/type\" 2>/dev/null): \$(cat \"\$z/temp\" 2>/dev/null)\"; done"
                val catLines = ShizukuHelper.runCommand(catCmd)
                for (line in catLines) {
                    val sep = line.indexOf(':')
                    if (sep <= 0 || sep >= line.length - 1) continue
                    val name = line.substring(0, sep).trim()
                    val raw = line.substring(sep + 1).trim().toFloatOrNull() ?: continue
                    if (name.isEmpty()) continue
                    val isBat = name.equals("battery", ignoreCase = true) || name.equals("bms", ignoreCase = true)
                    val deg = normalizeTempC(raw, isBatteryNode = isBat)
                    if (deg in 0.5f..120f) {
                        sensors.add(Triple(name, deg, -1))
                    }
                }
            }
        }

        if (maxShizukuCpuKhz > 0L) lastCpuKhz = maxShizukuCpuKhz
        if (shizukuGpuMhz > 0) lastGpuFreqMhz = shizukuGpuMhz

        if (needVramNow) {
            if (pidSet.isNotEmpty()) {
                var gameGpuBytes = 0L
                for (p in pidSet) gameGpuBytes += procGpuMap[p] ?: 0L
                if (gameGpuBytes > 0L) {
                    lastGpuVramMb = (gameGpuBytes / 1_048_576L).toInt()
                } else if (globalGpuBytes > 0L) {
                    lastGpuVramMb = (globalGpuBytes / 1_048_576L).toInt()
                }
            } else if (globalGpuBytes > 0L) {
                lastGpuVramMb = (globalGpuBytes / 1_048_576L).toInt()
            }
        }

        if (showRam) {
            if (memTotalKb > 0L && memAvailKb > 0L) {
                val usedGb = (memTotalKb - memAvailKb) / 1048576.0
                val totalGb = memTotalKb / 1048576.0
                lastRamText = String.format(Locale.US, "%.1f/%.0fG", usedGb, totalGb)
            } else if (sysRamFallback.isNotEmpty()) {
                lastRamText = sysRamFallback
            }
        }

        if (showAppRam) {
            if (appPssKb > 0L) {
                lastAppRamKb = appPssKb
            } else if (activePkg.isEmpty()) {
                lastAppRamKb = 0L
            }
        }

        if (batFromSysfs > 0f) {
            cachedBatTemp = batFromSysfs
        }
        var gotChipTemp = false
        if (sensors.isNotEmpty()) {
            gotChipTemp = applyThermalReadings(sensors, hasDirectBatSysfs = batFromSysfs > 0f)
        }
        // Fallback B: Android Thermal HAL (Current temperatures from HAL ONLY, ignoring stale Cached section)
        if (wantChipThermal && !gotChipTemp && ShizukuHelper.isBinderAlive()) {
            val dumpLines = ShizukuHelper.runCommand("dumpsys thermalservice 2>/dev/null")
            val halSensors = parseThermalServiceDump(dumpLines)
            if (halSensors.isNotEmpty()) {
                applyThermalReadings(halSensors, hasDirectBatSysfs = (batFromSysfs > 0f || cachedBatTemp > 0f))
            }
        }
        if (cachedBatTemp > 0f) {
            liveBatteryTempC = cachedBatTemp
        }

        if (targetPkg.isNotEmpty() && sawPidCheck) {
            targetAlive = pidSet.isNotEmpty()
        }
        return targetAlive
    }

    private fun isExcludedThermalZone(lowerName: String): Boolean {
        return lowerName.contains("step") ||
                lowerName.contains("bcl") ||
                lowerName.contains("trip") ||
                lowerName.contains("limit") ||
                lowerName.contains("socd") ||
                lowerName.contains("virtual") ||
                lowerName.contains("thresh") ||
                lowerName.contains("adc") ||
                lowerName.contains("cap") ||
                lowerName.contains("modem") ||
                lowerName.contains("wlan") ||
                lowerName.contains("wifi") ||
                lowerName.contains("usb") ||
                lowerName.contains("flash") ||
                lowerName.contains("chg") ||
                lowerName.contains("charger") ||
                lowerName.contains("pa-therm") ||
                lowerName.contains("pa_therm") ||
                lowerName.contains("qfe") ||
                lowerName.contains("wcd") ||
                lowerName.contains("haptic") ||
                lowerName.contains("-max") ||
                lowerName.contains("_max")
    }

    private fun applyThermalReadings(readings: List<Triple<String, Float, Int>>, hasDirectBatSysfs: Boolean): Boolean {
        var cpuMax = 0f
        var gpuMax = 0f
        var ddrMax = 0f
        var camMax = 0f
        var skinMax = 0f
        var batSysfsZone = 0f
        var batHalZone = 0f

        for ((rawName, deg, halType) in readings) {
            if (deg !in 0.5f..120f) continue
            val n = rawName.lowercase(Locale.US)

            val isBattery = (halType == 2) ||
                    n == "battery" || n == "bms" || n == "batt" ||
                    n.contains("batt_therm") || n.contains("battery_therm") ||
                    n.contains("bat_therm") || n.contains("battery-therm")
            if (isBattery) {
                if (deg in 0.5f..80f) {
                    if (halType == -1 && batSysfsZone <= 0f) batSysfsZone = deg
                    else if (halType == 2 && batHalZone <= 0f) batHalZone = deg
                }
                continue
            }

            if (n.isNotEmpty() && isExcludedThermalZone(n)) continue

            when {
                halType == 1 || n.contains("gpu") || n.contains("kgsl") || n.contains("mali") || n.contains("adreno") -> {
                    if (deg > gpuMax) gpuMax = deg
                }
                n.contains("ddr") || n.contains("llcc") || n.contains("dram") || n.contains("lpddr") || n.contains("mem-therm") || n.contains("mem_therm") -> {
                    if (deg > ddrMax) ddrMax = deg
                }
                n.contains("cam") || n.contains("ois") || n.contains("actuator") || n.contains("tof") || n.contains("isp") -> {
                    if (deg > camMax) camMax = deg
                }
                halType == 3 || n.contains("skin") || n.contains("quiet") || n.contains("xo-therm") || n.contains("xo_therm") ||
                        n.contains("sys-therm") || n.contains("sys_therm") || n.contains("board") ||
                        n.contains("msm-therm") || n.contains("msm_therm") || n.contains("shell") ||
                        n.contains("sub-therm") || n.contains("main-therm") || n.contains("vivo") ||
                        n.contains("back-therm") || n.contains("front-therm") || n.contains("frame") -> {
                    if (deg > skinMax) skinMax = deg
                }
                halType == 0 || n.contains("cpu") || n.contains("soc") || n.contains("apc") || n.contains("tsens") ||
                        n.contains("core") || n.contains("cluster") || n.contains("silver") || n.contains("gold") ||
                        n.contains("prime") || n.contains("titanium") || n.contains("kryo") || n.contains("oryon") -> {
                    if (deg > cpuMax) cpuMax = deg
                }
            }
        }

        if (!hasDirectBatSysfs) {
            if (batSysfsZone > 0f) {
                cachedBatTemp = batSysfsZone
            } else if (cachedBatTemp <= 0f && batHalZone > 0f) {
                cachedBatTemp = batHalZone
            }
        }
        if (cpuMax > 0f) lastCpuTemp = cpuMax
        if (gpuMax > 0f) lastGpuTemp = gpuMax
        if (ddrMax > 0f) lastDdrTemp = ddrMax
        if (camMax > 0f) lastCamTemp = camMax
        if (skinMax > 0f) lastSkinTemp = skinMax

        val socMax = maxOf(
            if (cpuMax > 0f) cpuMax else lastCpuTemp,
            if (gpuMax > 0f) gpuMax else lastGpuTemp
        )
        if (socMax > 0f) lastSocTemp = socMax
        return (cpuMax > 0f || gpuMax > 0f)
    }

    private fun evaluateThermalGuard(nowMs: Long) {
        if (!prefsMgr.thermalGuardEnabled) {
            thermalAlertState = 0
            return
        }
        val tempLimit = prefsMgr.thermalGuardTempLimit.toFloat()
        val batMin = prefsMgr.thermalGuardBatMin
        val isOverheat = cachedBatTemp >= tempLimit
        val isLowBat = cachedBatPct in 1..batMin && !isChargingNow

        thermalAlertState = when {
            isOverheat -> 1
            isLowBat -> 2
            else -> 0
        }

        if (thermalAlertState != 0) {
            val shouldAutoReset = prefsMgr.thermalGuardAutoReset && !guardAutoResetDone && (targetPkg.isNotEmpty() || scaleLabel != "Native")
            if (shouldAutoReset) {
                guardAutoResetDone = true
                ShizukuHelper.resetDisplay()
                scaleLabel = "Native"
            }

            if (nowMs - lastGuardToastMs >= 60_000L || shouldAutoReset) {
                lastGuardToastMs = nowMs
                val isEn = prefsMgr.appLang == 2
                val msg = when {
                    isOverheat && shouldAutoReset -> if (isEn) {
                        String.format(Locale.US, "🔥 Thermal Guard: Battery %.1f°C! Auto-reset SSAA to Native.", cachedBatTemp)
                    } else {
                        String.format(Locale.US, "🔥 Thermal Guard: Pin %.1f°C quá nóng! Đã tự hạ SSAA về gốc.", cachedBatTemp)
                    }
                    isOverheat -> if (isEn) {
                        String.format(Locale.US, "🔥 Thermal Guard: Battery %.1f°C exceeded %d°C limit!", cachedBatTemp, prefsMgr.thermalGuardTempLimit)
                    } else {
                        String.format(Locale.US, "🔥 Thermal Guard: Pin %.1f°C vượt ngưỡng %d°C!", cachedBatTemp, prefsMgr.thermalGuardTempLimit)
                    }
                    isLowBat && shouldAutoReset -> if (isEn) {
                        "🪫 Thermal Guard: Low battery $cachedBatPct%! Auto-reset SSAA to Native."
                    } else {
                        "🪫 Thermal Guard: Pin yếu $cachedBatPct%! Đã tự hạ SSAA về gốc."
                    }
                    else -> if (isEn) {
                        "🪫 Thermal Guard: Battery low ($cachedBatPct% <= $batMin%)!"
                    } else {
                        "🪫 Thermal Guard: Pin yếu ($cachedBatPct% <= $batMin%)!"
                    }
                }
                mainHandler.post {
                    Toast.makeText(this@FpsOverlayService, msg, Toast.LENGTH_LONG).show()
                }
            }
        } else if (cachedBatTemp <= tempLimit - 2.0f && (cachedBatPct > batMin + 3 || isChargingNow)) {
            guardAutoResetDone = false
        }
    }

    private fun parseFastBatchOutput(raw: String): Float {
        var drmFps = 0f
        var start = 0
        val len = raw.length
        while (start < len) {
            val end = raw.indexOf('\n', start).let { if (it < 0) len else it }
            val l = raw.substring(start, end).trim()
            start = end + 1
            if (l.isEmpty()) continue

            when {
                l.startsWith("GPU_LOAD=") -> {
                    val rawVal = l.substring(9).replace("%", "").trim()
                    val pct = rawVal.toIntOrNull() ?: -1
                    lastGpuLoadPct = if (pct in 0..100) pct else -1
                }
                l.startsWith("DRM_FPS=") && l.contains("fps:") -> {
                    val fpsVal = FPS_REGEX.find(l)?.groupValues?.getOrNull(1)?.toFloatOrNull()
                    if (fpsVal != null && fpsVal > 0f) drmFps = fpsVal
                }
            }
        }
        return drmFps
    }

    private fun isIgnoredLayer(layer: String): Boolean {
        return layer.contains("com.nho.upscaler") ||
                layer.contains("gamecube") ||
                layer.contains("Wallpaper") ||
                layer.contains("StatusBar") ||
                layer.contains("NavigationBar") ||
                layer.contains("NotificationShade") ||
                layer.contains("ScreenDecor") ||
                layer.contains("Splash") ||
                layer.contains("Taskbar")
    }

    private fun parseRealFps(pkg: String, dump: String, drmFpsFallback: Float): Float {
        val nowNs = System.nanoTime()
        if (dump.isNotEmpty()) {
            var statsEnabled = true
            var globalFrames = -1L
            var globalJanks = -1L
            var currentLayer = ""
            val currentLayerMap = HashMap<String, Long>(12)
            val currentJankMap = HashMap<String, Long>(12)

            var start = 0
            val len = dump.length
            while (start < len) {
                val end = dump.indexOf('\n', start).let { if (it < 0) len else it }
                val line = dump.substring(start, end).trim()
                start = end + 1

                if (line.startsWith("statsEnabled = 0")) {
                    statsEnabled = false
                } else if (line.startsWith("layerName =")) {
                    currentLayer = line.substring(11).trim()
                } else if (line.startsWith("totalFrames =")) {
                    val frames = line.substring(13).trim().toLongOrNull() ?: -1L
                    if (frames >= 0L) {
                        if (currentLayer.isEmpty()) {
                            if (globalFrames < 0L) globalFrames = frames
                        } else if (!isIgnoredLayer(currentLayer)) {
                            if (pkg.isEmpty() || currentLayer.contains(pkg)) {
                                val existing = currentLayerMap[currentLayer] ?: -1L
                                if (frames > existing) currentLayerMap[currentLayer] = frames
                            }
                        }
                    }
                } else if (line.startsWith("jankyFrames =")) {
                    val janks = line.substring(13).trim().toLongOrNull() ?: -1L
                    if (janks >= 0L) {
                        if (currentLayer.isEmpty()) {
                            if (globalJanks < 0L) globalJanks = janks
                        } else if (!isIgnoredLayer(currentLayer)) {
                            if (pkg.isEmpty() || currentLayer.contains(pkg)) {
                                val existing = currentJankMap[currentLayer] ?: -1L
                                if (janks > existing) currentJankMap[currentLayer] = janks
                            }
                        }
                    }
                }
            }

            if (!statsEnabled) initializedStatsForPkg = null

            if (lastFpsSampleNs > 0L) {
                val dtSec = (nowNs - lastFpsSampleNs) / 1_000_000_000.0
                if (dtSec >= 0.12) {
                    var maxLayerDelta = 0L
                    var maxLayerName = ""
                    for ((layer, frames) in currentLayerMap) {
                        val prev = prevLayerFrames[layer]
                        if (prev != null && frames >= prev) {
                            val delta = frames - prev
                            if (delta > maxLayerDelta) {
                                maxLayerDelta = delta
                                maxLayerName = layer
                            }
                        }
                    }

                    val layerJankDelta = if (maxLayerName.isNotEmpty()) {
                        val curJ = currentJankMap[maxLayerName] ?: -1L
                        val prevJ = prevLayerJanks[maxLayerName] ?: -1L
                        if (curJ >= 0L && prevJ >= 0L && curJ > prevJ) (curJ - prevJ) else 0L
                    } else 0L

                    val globalJankDelta = if (prevGlobalJanks >= 0L && globalJanks > prevGlobalJanks) {
                        globalJanks - prevGlobalJanks
                    } else 0L

                    val globalDelta = if (prevGlobalFrames >= 0L && globalFrames >= prevGlobalFrames) {
                        globalFrames - prevGlobalFrames
                    } else 0L

                    prevLayerFrames = currentLayerMap
                    prevLayerJanks = currentJankMap
                    prevGlobalFrames = globalFrames
                    prevGlobalJanks = globalJanks
                    lastFpsSampleNs = nowNs

                    val bestJankDelta = if (maxLayerName.isNotEmpty() && layerJankDelta > 0L) layerJankDelta else globalJankDelta
                    if (bestJankDelta > 0L) {
                        PerfLogManager.addJankDelta(bestJankDelta.toInt())
                    }

                    val bestDelta = if (pkg.isNotEmpty() && maxLayerDelta > 0L) maxLayerDelta else maxOf(maxLayerDelta, globalDelta)

                    if (bestDelta > 0L) {
                        emptyFpsTicks = 0
                        frozenDrmTicks = 0
                        hasValidFpsSample = true
                        val computed = (bestDelta / dtSec).toFloat()
                        return computed.coerceIn(1f, 240f)
                    } else {
                        emptyFpsTicks++
                        if (emptyFpsTicks >= 6) initializedStatsForPkg = null

                        if (drmFpsFallback > 1f) {
                            if (abs(drmFpsFallback - lastDrmFps) < 0.01f) {
                                frozenDrmTicks++
                            } else {
                                frozenDrmTicks = 0
                            }
                            lastDrmFps = drmFpsFallback
                            if (frozenDrmTicks < 4) {
                                hasValidFpsSample = true
                                return drmFpsFallback.coerceIn(1f, 240f)
                            }
                        }

                        if (hasValidFpsSample) {
                            return if (emptyFpsTicks <= 2 && lastFps > 0f) lastFps else 0f
                        }
                    }
                } else if (lastFps >= 0f) {
                    return lastFps
                }
            } else {
                prevLayerFrames = currentLayerMap
                prevLayerJanks = currentJankMap
                prevGlobalFrames = globalFrames
                prevGlobalJanks = globalJanks
                lastFpsSampleNs = nowNs
            }
        }

        return if (hasValidFpsSample && lastFps >= 0f) lastFps else -1f
    }

    override fun onDestroy() {
        if (PerfLogManager.isRecording) {
            val saved = PerfLogManager.stopAndSave(this)
            if (saved != null) {
                Toast.makeText(
                    this,
                    Lang.str(this, R.string.toast_rec_saved, saved.gameName, saved.avgFps, saved.avgWatts),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
        isRunning = false
        isServiceRunning = false
        liveBatteryTempC = 0f
        syncQuickSettingsTile()
        telemetryThread?.interrupt()
        telemetryThread = null
        thermalThread?.interrupt()
        thermalThread = null
        closeShellSession()
        prevLayerFrames.clear()
        try { unregisterReceiver(systemReceiver) } catch (_: Exception) {}
        try {
            if (overlayView != null) {
                windowManager?.removeView(overlayView)
                overlayView = null
            }
        } catch (_: Exception) {}
        try {
            if (closeTargetView != null) {
                windowManager?.removeView(closeTargetView)
                closeTargetView = null
            }
        } catch (_: Exception) {}
        super.onDestroy()
    }
}
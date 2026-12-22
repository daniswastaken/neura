package com.neura.aura

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager

class AuraOverlayService : Service(), SharedPreferences.OnSharedPreferenceChangeListener {

    private lateinit var prefs: NeuraPrefs
    private lateinit var tracker: ScreenTimeTracker
    private lateinit var windowManager: WindowManager
    private lateinit var notificationManager: NotificationManager
    private lateinit var powerManager: PowerManager

    private val handler = Handler(Looper.getMainLooper())
    private var overlayView: AuraOverlayView? = null
    private var isReceiverRegistered = false
    private var isUserPaused = false
    private var lastNotifMinute = -1L
    private var lastNotifTargetMin = -1
    private var lastNotifPaused = false

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (powerManager.isInteractive) {
                if (!isUserPaused) {
                    overlayView?.setPaused(false)
                    overlayView?.ensureAnimating()
                }
                refreshUsageAndOverlay()
                handler.postDelayed(this, TICK_INTERVAL_MS)
            }
        }
    }

    private val resumeKickRunnable = Runnable {
        if (powerManager.isInteractive && !isUserPaused) {
            ensureOverlayAttached()
            overlayView?.setPaused(false)
            overlayView?.ensureAnimating()
        }
    }

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    handler.removeCallbacks(tickRunnable)
                    handler.removeCallbacks(resumeKickRunnable)
                    overlayView?.setPaused(true)
                    tracker.onScreenNonInteractive()
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    tracker.onScreenInteractive()
                    ensureOverlayAttached()
                    overlayView?.setPaused(isUserPaused)
                    if (!isUserPaused) {
                        overlayView?.ensureAnimating()
                    }
                    tracker.syncWithUsageStatsIfPermitted {
                        refreshUsageAndOverlay()
                    }
                    handler.removeCallbacks(resumeKickRunnable)
                    handler.postDelayed(resumeKickRunnable, 500L)
                    handler.removeCallbacks(tickRunnable)
                    handler.postDelayed(tickRunnable, TICK_INTERVAL_MS)
                }
                PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> {
                    overlayView?.setPowerSaveMode(powerManager.isPowerSaveMode)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = NeuraPrefs(this)
        tracker = ScreenTimeTracker(this, prefs)
        windowManager = getSystemService(WindowManager::class.java)
        notificationManager = getSystemService(NotificationManager::class.java)
        powerManager = getSystemService(PowerManager::class.java)

        createNotificationChannel()
        prefs.registerListener(this)
        registerSystemReceiver()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                prefs.enabled = false
                AuraWatchdogJobService.cancel(this)
                AuraTileService.requestRefresh(this)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_PAUSE -> {
                isUserPaused = !isUserPaused
                overlayView?.setPaused(isUserPaused || !powerManager.isInteractive)
                updateNotification(force = true)
                return START_STICKY
            }
        }

        if (!Settings.canDrawOverlays(this)) {
            prefs.enabled = false
            AuraTileService.requestRefresh(this)
            stopSelf()
            return START_NOT_STICKY
        }

        prefs.enabled = true
        isRunning = true
        activeInstance = this
        AuraWatchdogJobService.schedule(this)
        val initialNotif = buildNotification(tracker.getCurrentUsageMs(), prefs.targetMinutes)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                initialNotif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, initialNotif)
        }
        ensureOverlayAttached()
        refreshUsageAndOverlay()
        tracker.syncWithUsageStatsIfPermitted {
            refreshUsageAndOverlay()
        }

        handler.removeCallbacks(tickRunnable)
        if (powerManager.isInteractive) {
            handler.postDelayed(tickRunnable, TICK_INTERVAL_MS)
        }
        AuraTileService.requestRefresh(this)
        return START_STICKY
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        when (key) {
            NeuraPrefs.KEY_INTENSITY,
            NeuraPrefs.KEY_THICKNESS_SCALE,
            NeuraPrefs.KEY_MOTION_MODE -> {
                overlayView?.updateConfig(
                    intensity = prefs.intensity,
                    thicknessScale = prefs.thicknessScale,
                    motionMode = prefs.motionMode
                )
            }
            NeuraPrefs.KEY_TARGET_MINUTES -> {
                refreshUsageAndOverlay()
            }
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (prefs.enabled && Settings.canDrawOverlays(this)) {
            AuraWatchdogJobService.scheduleImmediateRestart(this)
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val view = overlayView ?: return
        val params = view.layoutParams as? WindowManager.LayoutParams ?: return
        val bounds = windowManager.maximumWindowMetrics.bounds
        params.width = bounds.width()
        params.height = bounds.height()
        params.x = 0
        params.y = 0
        try {
            windowManager.updateViewLayout(view, params)
        } catch (_: Throwable) {
            // View detached concurrently.
        }
        view.requestLayout()
        view.invalidate()
    }

    override fun onDestroy() {
        isRunning = false
        if (activeInstance === this) activeInstance = null
        previewProgressOverride = null
        handler.removeCallbacks(tickRunnable)
        handler.removeCallbacks(resumeKickRunnable)
        prefs.unregisterListener(this)
        unregisterSystemReceiver()
        removeOverlay()
        tracker.shutdown()
        if (prefs.enabled && Settings.canDrawOverlays(this)) {
            AuraWatchdogJobService.scheduleImmediateRestart(this)
        }
        AuraTileService.requestRefresh(this)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureOverlayAttached() {
        val existing = overlayView
        if (existing != null) {
            if (existing.isAttachedToWindow) return
            removeOverlay()
        }

        val view = AuraOverlayView(this, isPreview = false).apply {
            updateConfig(
                intensity = prefs.intensity,
                thicknessScale = prefs.thicknessScale,
                motionMode = prefs.motionMode
            )
            setPowerSaveMode(powerManager.isPowerSaveMode)
            setPaused(isUserPaused || !powerManager.isInteractive)
        }

        val bounds = windowManager.maximumWindowMetrics.bounds
        val params = WindowManager.LayoutParams(
            bounds.width(),
            bounds.height(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            x = 0
            y = 0
            gravity = Gravity.TOP or Gravity.START
            // Draw strictly behind/under system bars (including navigation bar) across full display bounds.
            fitInsetsTypes = 0
            fitInsetsSides = 0
            isFitInsetsIgnoringVisibility = true
            // Explicitly match Android 12+ touch-passthrough cap so WindowManager logs zero warnings.
            alpha = 0.80f
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            title = "NeuraAuraOverlay"
        }

        try {
            windowManager.addView(view, params)
            overlayView = view
        } catch (_: Throwable) {
            overlayView = null
            stopSelf()
        }
    }

    private fun removeOverlay() {
        val view = overlayView ?: return
        overlayView = null
        try {
            windowManager.removeViewImmediate(view)
        } catch (_: Throwable) {
            // View was already detached by the window manager.
        }
    }

    private fun refreshUsageAndOverlay() {
        if (Settings.canDrawOverlays(this)) {
            ensureOverlayAttached()
        }
        val usedMs = tracker.getCurrentUsageMs()
        val targetMs = prefs.targetMinutes * 60_000L
        val realProgress = if (targetMs > 0L) usedMs.toFloat() / targetMs.toFloat() else 0f
        val progress = previewProgressOverride ?: realProgress
        overlayView?.setProgress(progress)
        updateNotification(force = false, usedMs = usedMs, targetMinutes = prefs.targetMinutes)
    }

    private fun updateNotification(
        force: Boolean,
        usedMs: Long = tracker.getCurrentUsageMs(),
        targetMinutes: Int = prefs.targetMinutes
    ) {
        val minute = usedMs / 60_000L
        if (!force &&
            minute == lastNotifMinute &&
            targetMinutes == lastNotifTargetMin &&
            isUserPaused == lastNotifPaused
        ) {
            return
        }
        lastNotifMinute = minute
        lastNotifTargetMin = targetMinutes
        lastNotifPaused = isUserPaused
        notificationManager.notify(NOTIFICATION_ID, buildNotification(usedMs, targetMinutes))
    }

    private fun buildNotification(usedMs: Long, targetMinutes: Int): Notification {
        val targetMs = targetMinutes * 60_000L
        val stateLabel = if (isUserPaused) "Paused" else AuraPalette.evaluate(
            usedMs.toFloat() / targetMs.coerceAtLeast(1L).toFloat()
        ).label

        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val pauseIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, AuraOverlayService::class.java).setAction(ACTION_TOGGLE_PAUSE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, AuraOverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val title = "${Formatters.formatDuration(usedMs)} of ${Formatters.formatDuration(targetMs)}"
        val subtitle = "$stateLabel • ${Formatters.formatRemaining(usedMs, targetMs)}"

        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_neura_tile)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(
                Notification.Action.Builder(
                    null,
                    if (isUserPaused) "Resume" else "Pause",
                    pauseIntent
                ).build()
            )
            .addAction(
                Notification.Action.Builder(null, "Stop", stopIntent).build()
            )
            .build()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            description = getString(R.string.notif_channel_desc)
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
            setSound(null, null)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun registerSystemReceiver() {
        if (isReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        }
        registerReceiver(systemReceiver, filter, Context.RECEIVER_EXPORTED)
        isReceiverRegistered = true
    }

    private fun unregisterSystemReceiver() {
        if (!isReceiverRegistered) return
        isReceiverRegistered = false
        try {
            unregisterReceiver(systemReceiver)
        } catch (_: IllegalArgumentException) {
            // Already unregistered.
        }
    }

    companion object {
        const val ACTION_START = "com.neura.aura.action.START"
        const val ACTION_STOP = "com.neura.aura.action.STOP"
        const val ACTION_TOGGLE_PAUSE = "com.neura.aura.action.TOGGLE_PAUSE"

        private const val CHANNEL_ID = "neura_ambient_status"
        private const val NOTIFICATION_ID = 1001
        private const val TICK_INTERVAL_MS = 30_000L

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        private var activeInstance: AuraOverlayService? = null

        @Volatile
        private var previewProgressOverride: Float? = null

        fun setPreviewProgress(progress: Float?) {
            val clamped = progress?.coerceIn(0f, 1.5f)
            previewProgressOverride = clamped
            val svc = activeInstance ?: return
            svc.handler.post {
                val view = svc.overlayView ?: return@post
                if (clamped != null) {
                    view.setProgress(clamped)
                } else {
                    svc.refreshUsageAndOverlay()
                }
            }
        }

        fun kickIfRunning() {
            val svc = activeInstance ?: return
            svc.handler.post {
                if (svc.powerManager.isInteractive && !svc.isUserPaused) {
                    svc.ensureOverlayAttached()
                    svc.overlayView?.setPaused(false)
                    svc.overlayView?.ensureAnimating()
                    svc.handler.removeCallbacks(svc.tickRunnable)
                    svc.handler.postDelayed(svc.tickRunnable, TICK_INTERVAL_MS)
                }
            }
        }

        fun start(context: Context) {
            val intent = Intent(context, AuraOverlayService::class.java).setAction(ACTION_START)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, AuraOverlayService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }
    }
}

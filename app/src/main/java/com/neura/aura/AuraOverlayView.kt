package com.neura.aura

import android.content.Context
import android.graphics.Canvas
import android.os.PowerManager
import android.util.AttributeSet
import android.view.Choreographer
import android.view.RoundedCorner
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager

class AuraOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    private val isPreview: Boolean = false
) : View(context, attrs), Choreographer.FrameCallback {

    private val renderer = AuraRenderer()
    private val powerManager = context.getSystemService(PowerManager::class.java)
    private val choreographer = Choreographer.getInstance()

    private var progress: Float = 0f
    private var intensity: Float = NeuraPrefs.DEFAULT_INTENSITY
    private var thicknessScale: Float = NeuraPrefs.DEFAULT_THICKNESS_SCALE
    private var motionMode: MotionMode = MotionMode.ADAPTIVE
    private var isPaused: Boolean = false
    private var isPowerSave: Boolean = powerManager?.isPowerSaveMode ?: false
    // Fullscreen overlay defaults to 0px so flat/square displays never get fake rounded-corner cutoffs.
    private var cornerRadiusPx: Float = 0f

    private var phaseSec: Float = 0f
    private var lastFrameNanos: Long = 0L
    private var lastDrawNanos: Long = 0L
    private var isScheduled: Boolean = false

    private var visualState: AuraVisualState = AuraPalette.evaluate(0f)

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setWillNotDraw(false)
        if (isPreview) {
            cornerRadiusPx = 28f * resources.displayMetrics.density
        }
    }

    fun setProgress(newProgress: Float) {
        val clamped = newProgress.coerceIn(0f, 1.5f)
        if (clamped == progress) return
        progress = clamped
        visualState = AuraPalette.evaluate(progress)
        invalidate()
    }

    fun updateConfig(intensity: Float, thicknessScale: Float, motionMode: MotionMode) {
        this.intensity = intensity.coerceIn(0.20f, 1.0f)
        this.thicknessScale = thicknessScale.coerceIn(0.6f, 1.5f)
        this.motionMode = motionMode
        syncAnimationLoop()
        invalidate()
    }

    fun setPaused(paused: Boolean) {
        if (isPaused == paused) return
        isPaused = paused
        syncAnimationLoop()
        if (!paused) invalidate()
    }

    fun setPowerSaveMode(enabled: Boolean) {
        if (isPowerSave == enabled) return
        isPowerSave = enabled
        syncAnimationLoop()
        invalidate()
    }

    fun setCustomCornerRadiusPx(radiusPx: Float) {
        cornerRadiusPx = radiusPx.coerceAtLeast(0f)
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        refreshPhysicalCornerRadius()
        syncAnimationLoop()
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        if (!isPreview) {
            updateCornerRadiusFromInsets(insets)
        }
        return super.onApplyWindowInsets(insets)
    }

    override fun onDetachedFromWindow() {
        stopLoop()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == View.VISIBLE) {
            ensureAnimating()
        }
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) {
            ensureAnimating()
        }
    }

    /**
     * Self-heals the Choreographer loop after deep sleep, Doze, lockscreen transitions,
     * or OEM process freezing where a previously posted callback never fired.
     */
    fun ensureAnimating() {
        if (!shouldAnimate()) return
        val nowNanos = System.nanoTime()
        val stalled = !isScheduled || lastDrawNanos == 0L || (nowNanos - lastDrawNanos) > 1_500_000_000L
        if (stalled) {
            if (isScheduled) {
                choreographer.removeFrameCallback(this)
                isScheduled = false
            }
            lastFrameNanos = 0L
            lastDrawNanos = 0L
            scheduleNextFrame()
            invalidate()
        }
    }

    override fun doFrame(frameTimeNanos: Long) {
        isScheduled = false
        if (!shouldAnimate()) return

        // Respect user's explicit motion mode (30 fps Adaptive vs 12 fps Eco) even in Power Saver.
        // Subtract a small vsync tolerance so 33ms locks cleanly to every 2nd 60 Hz frame without 30/20 judder.
        val intervalNanos = (motionMode.frameIntervalMs - 4L).coerceAtLeast(0L) * 1_000_000L
        if (lastDrawNanos == 0L || (frameTimeNanos - lastDrawNanos) >= intervalNanos) {
            val dtSec = if (lastFrameNanos == 0L) {
                0f
            } else {
                ((frameTimeNanos - lastFrameNanos) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.2f)
            }
            lastFrameNanos = frameTimeNanos
            lastDrawNanos = frameTimeNanos
            phaseSec += dtSec * visualState.pulseSpeed
            // Wrap phase to preserve float precision over multi-day uptime.
            if (phaseSec > 10_000f) phaseSec -= 10_000f
            invalidate()
        }

        scheduleNextFrame()
    }

    override fun onDraw(canvas: Canvas) {
        if (isPaused && !isPreview) return
        renderer.draw(
            canvas = canvas,
            width = width.toFloat(),
            height = height.toFloat(),
            density = resources.displayMetrics.density,
            cornerRadiusPx = cornerRadiusPx,
            timeSec = phaseSec,
            visual = visualState,
            intensity = intensity,
            thicknessScale = thicknessScale,
            isPreview = isPreview
        )
    }

    private fun refreshPhysicalCornerRadius() {
        if (isPreview) return
        val wm = context.getSystemService(WindowManager::class.java)
        val insets = wm?.maximumWindowMetrics?.windowInsets ?: rootWindowInsets ?: return
        updateCornerRadiusFromInsets(insets)
    }

    private fun updateCornerRadiusFromInsets(insets: WindowInsets) {
        val tl = insets.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius ?: 0
        val tr = insets.getRoundedCorner(RoundedCorner.POSITION_TOP_RIGHT)?.radius ?: 0
        val bl = insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius ?: 0
        val br = insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT)?.radius ?: 0
        cornerRadiusPx = maxOf(tl, tr, bl, br).toFloat()
    }

    private fun shouldAnimate(): Boolean =
        isAttachedToWindow &&
            !isPaused &&
            motionMode != MotionMode.STATIC &&
            motionMode.frameIntervalMs > 0L

    private fun syncAnimationLoop() {
        if (shouldAnimate()) {
            if (!isScheduled) {
                lastFrameNanos = 0L
                scheduleNextFrame()
            }
        } else {
            stopLoop()
        }
    }

    private fun scheduleNextFrame() {
        if (!isScheduled) {
            isScheduled = true
            choreographer.postFrameCallback(this)
        }
    }

    private fun stopLoop() {
        if (isScheduled) {
            choreographer.removeFrameCallback(this)
            isScheduled = false
        }
        lastFrameNanos = 0L
        lastDrawNanos = 0L
    }
}

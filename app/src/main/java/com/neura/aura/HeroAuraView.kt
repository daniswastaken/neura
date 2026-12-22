package com.neura.aura

import android.content.Context
import android.graphics.Canvas
import android.view.Choreographer
import android.view.View

class HeroAuraView(context: Context) : View(context), Choreographer.FrameCallback {
    private val renderer = HeroAuraRenderer()
    private val choreographer = Choreographer.getInstance()

    private var progress: Float = 0f
    private var intensity: Float = NeuraPrefs.DEFAULT_INTENSITY
    private var motionMode: MotionMode = MotionMode.ADAPTIVE
    private var isPaused: Boolean = false
    private var visualState: AuraVisualState = AuraPalette.evaluate(0f)

    private var phaseSec: Float = 0f
    private var lastFrameNanos: Long = 0L
    private var lastDrawNanos: Long = 0L
    private var isScheduled: Boolean = false

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setWillNotDraw(false)
    }

    fun setState(newProgress: Float, newIntensity: Float, newMode: MotionMode) {
        progress = newProgress.coerceIn(0f, 1.5f)
        intensity = newIntensity.coerceIn(0.20f, 1.0f)
        motionMode = newMode
        visualState = AuraPalette.evaluate(progress)
        syncLoop()
        invalidate()
    }

    fun setPaused(paused: Boolean) {
        if (isPaused == paused) return
        isPaused = paused
        syncLoop()
        if (!paused) invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        syncLoop()
    }

    override fun onDetachedFromWindow() {
        stopLoop()
        super.onDetachedFromWindow()
    }

    override fun doFrame(frameTimeNanos: Long) {
        isScheduled = false
        if (!shouldAnimate()) return
        // Respect user's explicit motion mode even in Power Saver; apply vsync tolerance to avoid 30/20 judder.
        val intervalNanos = (motionMode.frameIntervalMs - 4L).coerceAtLeast(0L) * 1_000_000L
        if (lastDrawNanos == 0L || (frameTimeNanos - lastDrawNanos) >= intervalNanos) {
            val dtSec = if (lastFrameNanos == 0L) 0f
            else ((frameTimeNanos - lastFrameNanos) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.2f)
            lastFrameNanos = frameTimeNanos
            lastDrawNanos = frameTimeNanos
            phaseSec += dtSec * visualState.pulseSpeed
            if (phaseSec > 10_000f) phaseSec -= 10_000f
            invalidate()
        }
        scheduleNext()
    }

    override fun onDraw(canvas: Canvas) {
        renderer.draw(
            canvas = canvas,
            width = width.toFloat(),
            height = height.toFloat(),
            timeSec = phaseSec,
            visual = visualState,
            intensity = intensity
        )
    }

    private fun shouldAnimate(): Boolean =
        isAttachedToWindow &&
            !isPaused &&
            motionMode != MotionMode.STATIC &&
            motionMode.frameIntervalMs > 0L

    private fun syncLoop() {
        if (shouldAnimate()) {
            if (!isScheduled) {
                lastFrameNanos = 0L
                scheduleNext()
            }
        } else {
            stopLoop()
        }
    }

    private fun scheduleNext() {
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

package com.neura.aura

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.Executors

class ScreenTimeTracker(
    context: Context,
    private val prefs: NeuraPrefs
) {
    private val appContext = context.applicationContext
    private val powerManager = appContext.getSystemService(PowerManager::class.java)
    private val usageStatsManager = appContext.getSystemService(UsageStatsManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val lock = Any()

    // Dedicated single-thread executor for infrequent UsageStats IPC queries.
    private val ioExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "neura-usage-sync").apply { isDaemon = true }
    }

    init {
        ensureTodayAndRestore()
    }

    fun onScreenInteractive() {
        synchronized(lock) {
            val today = currentDayKey()
            rolloverIfNeededLocked(today)
            val nowElapsed = SystemClock.elapsedRealtime()
            if (prefs.sessionStartElapsedMs == NeuraPrefs.NO_SESSION ||
                prefs.sessionStartElapsedMs > nowElapsed
            ) {
                prefs.saveTrackingState(today, prefs.trackedTodayMs, nowElapsed)
            }
        }
    }

    fun onScreenNonInteractive() {
        synchronized(lock) {
            val today = currentDayKey()
            rolloverIfNeededLocked(today)
            val nowElapsed = SystemClock.elapsedRealtime()
            val start = prefs.sessionStartElapsedMs
            var base = prefs.trackedTodayMs
            if (start != NeuraPrefs.NO_SESSION && nowElapsed >= start) {
                base += (nowElapsed - start)
            }
            prefs.saveTrackingState(today, base, NeuraPrefs.NO_SESSION)
        }
    }

    fun flushActiveSession() {
        synchronized(lock) {
            val today = currentDayKey()
            rolloverIfNeededLocked(today)
            val start = prefs.sessionStartElapsedMs
            val nowElapsed = SystemClock.elapsedRealtime()
            if (start != NeuraPrefs.NO_SESSION) {
                if (nowElapsed >= start) {
                    val updated = prefs.trackedTodayMs + (nowElapsed - start)
                    val nextStart = if (isScreenInteractive()) nowElapsed else NeuraPrefs.NO_SESSION
                    prefs.saveTrackingState(today, updated, nextStart)
                } else {
                    // Device rebooted since last session start.
                    val nextStart = if (isScreenInteractive()) nowElapsed else NeuraPrefs.NO_SESSION
                    prefs.saveTrackingState(today, prefs.trackedTodayMs, nextStart)
                }
            }
        }
    }

    fun getCurrentUsageMs(): Long {
        synchronized(lock) {
            val today = currentDayKey()
            rolloverIfNeededLocked(today)
            val base = prefs.trackedTodayMs
            val start = prefs.sessionStartElapsedMs
            val nowElapsed = SystemClock.elapsedRealtime()
            val activeDelta = if (start != NeuraPrefs.NO_SESSION && nowElapsed >= start) {
                nowElapsed - start
            } else {
                0L
            }
            return (base + activeDelta).coerceAtLeast(0L)
        }
    }

    fun syncWithUsageStatsIfPermitted(onResult: ((Long) -> Unit)? = null) {
        if (!hasUsageStatsPermission(appContext)) {
            onResult?.invoke(getCurrentUsageMs())
            return
        }

        ioExecutor.execute {
            val systemMs = querySystemInteractiveMsToday()
            val effectiveMs = if (systemMs > 0L) {
                synchronized(lock) {
                    val today = currentDayKey()
                    rolloverIfNeededLocked(today)
                    val nowElapsed = SystemClock.elapsedRealtime()
                    val currentStart = prefs.sessionStartElapsedMs
                    val localTotal = getCurrentUsageMs()
                    if (systemMs > localTotal) {
                        val activeDelta = if (currentStart != NeuraPrefs.NO_SESSION && nowElapsed >= currentStart) {
                            nowElapsed - currentStart
                        } else {
                            0L
                        }
                        val adjustedBase = (systemMs - activeDelta).coerceAtLeast(0L)
                        prefs.saveTrackingState(today, adjustedBase, currentStart)
                        systemMs
                    } else {
                        localTotal
                    }
                }
            } else {
                getCurrentUsageMs()
            }

            if (onResult != null) {
                mainHandler.post { onResult(effectiveMs) }
            }
        }
    }

    fun shutdown() {
        flushActiveSession()
        ioExecutor.shutdownNow()
    }

    private fun ensureTodayAndRestore() {
        synchronized(lock) {
            val today = currentDayKey()
            rolloverIfNeededLocked(today)
            val nowElapsed = SystemClock.elapsedRealtime()
            val start = prefs.sessionStartElapsedMs
            val interactive = isScreenInteractive()
            if (interactive && (start == NeuraPrefs.NO_SESSION || start > nowElapsed)) {
                prefs.saveTrackingState(today, prefs.trackedTodayMs, nowElapsed)
            } else if (!interactive && start != NeuraPrefs.NO_SESSION) {
                val extra = if (nowElapsed >= start) nowElapsed - start else 0L
                prefs.saveTrackingState(today, prefs.trackedTodayMs + extra, NeuraPrefs.NO_SESSION)
            }
        }
    }

    private fun rolloverIfNeededLocked(today: String) {
        if (prefs.trackedDayKey != today) {
            val start = if (isScreenInteractive()) SystemClock.elapsedRealtime() else NeuraPrefs.NO_SESSION
            prefs.saveTrackingState(today, 0L, start)
        }
    }

    private fun querySystemInteractiveMsToday(): Long {
        return try {
            val zone = ZoneId.systemDefault()
            val startOfTodayMs = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
            val nowMs = System.currentTimeMillis()
            val usageEvents = usageStatsManager?.queryEvents(startOfTodayMs, nowMs) ?: return 0L

            val event = UsageEvents.Event()
            val parsed = ArrayList<InteractiveEvent>(64)
            while (usageEvents.hasNextEvent()) {
                usageEvents.getNextEvent(event)
                when (event.eventType) {
                    UsageEvents.Event.SCREEN_INTERACTIVE -> {
                        parsed.add(InteractiveEvent(event.timeStamp, true))
                    }
                    UsageEvents.Event.SCREEN_NON_INTERACTIVE -> {
                        parsed.add(InteractiveEvent(event.timeStamp, false))
                    }
                }
            }
            ScreenTimeCalculator.computeInteractiveDurationMs(
                events = parsed,
                windowStartMs = startOfTodayMs,
                nowMs = nowMs,
                currentlyInteractive = isScreenInteractive()
            )
        } catch (_: SecurityException) {
            0L
        } catch (_: Throwable) {
            0L
        }
    }

    private fun isScreenInteractive(): Boolean = powerManager?.isInteractive ?: true

    private fun currentDayKey(): String = LocalDate.now().toString()

    companion object {
        fun hasUsageStatsPermission(context: Context): Boolean {
            val appOps = context.getSystemService(AppOpsManager::class.java) ?: return false
            val mode = appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
            return mode == AppOpsManager.MODE_ALLOWED
        }
    }
}

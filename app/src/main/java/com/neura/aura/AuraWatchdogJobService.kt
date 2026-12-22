package com.neura.aura

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.provider.Settings

/**
 * Ultra-lightweight JobScheduler watchdog ensuring Neura's 24/7 ambient aura service
 * recovers automatically after OS process reclamation, swipe-away, or reboot.
 */
class AuraWatchdogJobService : JobService() {

    override fun onStartJob(params: JobParameters?): Boolean {
        val prefs = NeuraPrefs(this)
        if (prefs.enabled && Settings.canDrawOverlays(this) && !AuraOverlayService.isRunning) {
            try {
                AuraOverlayService.start(this)
            } catch (_: Throwable) {
                // System may transiently disallow FGS start under extreme restriction; next window retries.
            }
        }
        jobFinished(params, false)
        return false
    }

    override fun onStopJob(params: JobParameters?): Boolean = false

    companion object {
        const val JOB_ID_PERIODIC = 1002
        const val JOB_ID_RESTART = 1003
        private const val WATCHDOG_INTERVAL_MS = 15 * 60_000L

        fun schedule(context: Context) {
            val js = context.getSystemService(JobScheduler::class.java) ?: return
            if (js.getPendingJob(JOB_ID_PERIODIC) != null) return

            val component = ComponentName(context, AuraWatchdogJobService::class.java)
            val info = JobInfo.Builder(JOB_ID_PERIODIC, component)
                .setPeriodic(WATCHDOG_INTERVAL_MS)
                .setPersisted(true)
                .setRequiresBatteryNotLow(false)
                .setRequiresCharging(false)
                .build()
            js.schedule(info)
        }

        fun scheduleImmediateRestart(context: Context) {
            val js = context.getSystemService(JobScheduler::class.java) ?: return
            val component = ComponentName(context, AuraWatchdogJobService::class.java)
            val info = JobInfo.Builder(JOB_ID_RESTART, component)
                .setMinimumLatency(1_500L)
                .setOverrideDeadline(4_000L)
                .setRequiresBatteryNotLow(false)
                .setRequiresCharging(false)
                .build()
            js.schedule(info)
        }

        fun cancel(context: Context) {
            val js = context.getSystemService(JobScheduler::class.java) ?: return
            js.cancel(JOB_ID_PERIODIC)
            js.cancel(JOB_ID_RESTART)
        }

        fun isScheduled(context: Context): Boolean {
            val js = context.getSystemService(JobScheduler::class.java) ?: return false
            return js.getPendingJob(JOB_ID_PERIODIC) != null
        }
    }
}

package com.neura.aura

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import java.time.LocalDate

class AuraTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pending = PendingIntent.getActivity(
                    this,
                    0,
                    intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                startActivityAndCollapse(pending)
            } else {
                @Suppress("DEPRECATION")
                @SuppressLint("StartActivityAndCollapseDeprecated")
                startActivityAndCollapse(intent)
            }
            return
        }

        if (AuraOverlayService.isRunning) {
            AuraOverlayService.stop(this)
        } else {
            AuraOverlayService.start(this)
        }
        refreshTile()
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val prefs = NeuraPrefs(this)
        val today = LocalDate.now().toString()
        val usedMs = if (prefs.trackedDayKey == today) {
            val start = prefs.sessionStartElapsedMs
            val nowElapsed = SystemClock.elapsedRealtime()
            val delta = if (start != NeuraPrefs.NO_SESSION && nowElapsed >= start) {
                nowElapsed - start
            } else {
                0L
            }
            prefs.trackedTodayMs + delta
        } else {
            0L
        }
        val active = AuraOverlayService.isRunning || prefs.enabled

        tile.state = if (active && Settings.canDrawOverlays(this)) {
            Tile.STATE_ACTIVE
        } else {
            Tile.STATE_INACTIVE
        }
        tile.label = getString(R.string.tile_label)
        tile.subtitle = "${Formatters.formatDuration(usedMs)} / ${
            Formatters.formatDuration(prefs.targetMinutes * 60_000L)
        }"
        tile.updateTile()
    }

    companion object {
        fun requestRefresh(context: Context) {
            requestListeningState(
                context,
                ComponentName(context, AuraTileService::class.java)
            )
        }
    }
}

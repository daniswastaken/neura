package com.neura.aura

import kotlin.math.abs

object Formatters {
    fun formatDuration(ms: Long): String {
        val totalMinutes = (ms.coerceAtLeast(0L) / 60_000L)
        val hours = totalMinutes / 60L
        val minutes = totalMinutes % 60L
        return if (hours > 0L) {
            "${hours}h ${minutes.toString().padStart(2, '0')}m"
        } else {
            "${minutes}m"
        }
    }

    fun formatRemaining(usedMs: Long, targetMs: Long): String {
        val diff = targetMs - usedMs
        return if (diff >= 0L) {
            "${formatDuration(diff)} left"
        } else {
            "${formatDuration(abs(diff))} over"
        }
    }
}

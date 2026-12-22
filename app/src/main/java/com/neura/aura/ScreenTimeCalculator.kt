package com.neura.aura

data class InteractiveEvent(
    val timestampMs: Long,
    val isInteractive: Boolean
)

object ScreenTimeCalculator {
    /**
     * Computes total screen-interactive duration in [windowStartMs, nowMs].
     *
     * Rules:
     * - Events are clamped to [windowStartMs, nowMs] and sorted by timestamp.
     * - If the first event is non-interactive, assumes the screen was already interactive since windowStartMs
     *   (handles active sessions spanning midnight).
     * - If the list is empty, returns 0L so the local tracker remains the source of truth.
     */
    fun computeInteractiveDurationMs(
        events: List<InteractiveEvent>,
        windowStartMs: Long,
        nowMs: Long,
        currentlyInteractive: Boolean
    ): Long {
        if (nowMs <= windowStartMs || events.isEmpty()) return 0L

        val ordered = events
            .asSequence()
            .filter { it.timestampMs in windowStartMs..nowMs }
            .sortedBy { it.timestampMs }
            .toList()

        if (ordered.isEmpty()) return 0L

        var totalMs = 0L
        var activeStartMs: Long? = if (!ordered.first().isInteractive) windowStartMs else null

        for (event in ordered) {
            if (event.isInteractive) {
                if (activeStartMs == null) {
                    activeStartMs = event.timestampMs
                }
            } else {
                if (activeStartMs != null) {
                    totalMs += (event.timestampMs - activeStartMs).coerceAtLeast(0L)
                    activeStartMs = null
                }
            }
        }

        if (activeStartMs != null && currentlyInteractive) {
            totalMs += (nowMs - activeStartMs).coerceAtLeast(0L)
        } else if (activeStartMs != null) {
            // Last recorded event was interactive, but screen is currently off (no trailing off event yet).
            totalMs += (nowMs - activeStartMs).coerceAtLeast(0L)
        }

        return totalMs.coerceIn(0L, nowMs - windowStartMs)
    }
}

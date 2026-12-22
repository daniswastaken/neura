package com.neura.aura

import org.junit.Assert.assertEquals
import org.junit.Test

class FormattersTest {

    @Test
    fun formatDuration_handlesMinutesAndHours() {
        assertEquals("0m", Formatters.formatDuration(0L))
        assertEquals("0m", Formatters.formatDuration(-5_000L))
        assertEquals("24m", Formatters.formatDuration(24 * 60_000L))
        assertEquals("1h 00m", Formatters.formatDuration(60 * 60_000L))
        assertEquals("1h 18m", Formatters.formatDuration(78 * 60_000L))
    }

    @Test
    fun formatRemaining_handlesLeftAndOver() {
        assertEquals("36m left", Formatters.formatRemaining(24 * 60_000L, 60 * 60_000L))
        assertEquals("0m left", Formatters.formatRemaining(60 * 60_000L, 60 * 60_000L))
        assertEquals("12m over", Formatters.formatRemaining(72 * 60_000L, 60 * 60_000L))
    }
}

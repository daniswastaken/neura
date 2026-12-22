package com.neura.aura

import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenTimeCalculatorTest {

    @Test
    fun emptyEvents_returnsZero() {
        val total = ScreenTimeCalculator.computeInteractiveDurationMs(
            events = emptyList(),
            windowStartMs = 0L,
            nowMs = 60_000L,
            currentlyInteractive = true
        )
        assertEquals(0L, total)
    }

    @Test
    fun normalOnOffPairs_sumsCorrectly() {
        val events = listOf(
            InteractiveEvent(10_000L, true),
            InteractiveEvent(25_000L, false),
            InteractiveEvent(40_000L, true),
            InteractiveEvent(50_000L, false)
        )
        val total = ScreenTimeCalculator.computeInteractiveDurationMs(
            events = events,
            windowStartMs = 0L,
            nowMs = 100_000L,
            currentlyInteractive = false
        )
        assertEquals(25_000L, total)
    }

    @Test
    fun openSessionAtEnd_includesTailUntilNow() {
        val events = listOf(
            InteractiveEvent(10_000L, true),
            InteractiveEvent(20_000L, false),
            InteractiveEvent(30_000L, true)
        )
        val total = ScreenTimeCalculator.computeInteractiveDurationMs(
            events = events,
            windowStartMs = 0L,
            nowMs = 50_000L,
            currentlyInteractive = true
        )
        assertEquals(30_000L, total)
    }

    @Test
    fun sessionSpanningMidnight_countsFromWindowStart() {
        val events = listOf(
            InteractiveEvent(15_000L, false),
            InteractiveEvent(40_000L, true),
            InteractiveEvent(55_000L, false)
        )
        val total = ScreenTimeCalculator.computeInteractiveDurationMs(
            events = events,
            windowStartMs = 0L,
            nowMs = 100_000L,
            currentlyInteractive = false
        )
        assertEquals(30_000L, total)
    }

    @Test
    fun outOfWindowEvents_areIgnored() {
        val events = listOf(
            InteractiveEvent(-5_000L, true),
            InteractiveEvent(10_000L, true),
            InteractiveEvent(20_000L, false),
            InteractiveEvent(150_000L, true)
        )
        val total = ScreenTimeCalculator.computeInteractiveDurationMs(
            events = events,
            windowStartMs = 0L,
            nowMs = 100_000L,
            currentlyInteractive = false
        )
        assertEquals(10_000L, total)
    }
}

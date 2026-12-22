package com.neura.aura

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AuraPaletteTest {

    @Test
    fun evaluate_clampsAndStaysInBounds() {
        val samples = listOf(-0.2f, 0f, 0.25f, 0.55f, 0.85f, 1.0f, 1.25f, 2.0f)
        for (p in samples) {
            val state = AuraPalette.evaluate(p)
            assertTrue("alpha out of range for $p: ${state.alpha}", state.alpha in 0f..1f)
            assertTrue("sideDepth out of range for $p", state.sideDepthFactor in 0f..1.2f)
            assertTrue("bottomDepth out of range for $p", state.bottomDepthFactor in 0f..1.2f)
            assertTrue("pulseSpeed must be positive for $p", state.pulseSpeed > 0f)
            listOf(state.primaryRgb, state.secondaryRgb, state.accentRgb).forEach { rgb ->
                assertEquals(3, rgb.size)
                rgb.forEach { c -> assertTrue("channel out of range for $p: $c", c in 0f..1f) }
            }
        }
    }

    @Test
    fun evaluate_monotonicallyIncreasesIntensityAndDepth() {
        val s0 = AuraPalette.evaluate(0.0f)
        val s1 = AuraPalette.evaluate(0.55f)
        val s2 = AuraPalette.evaluate(0.85f)
        val s3 = AuraPalette.evaluate(1.0f)
        val s4 = AuraPalette.evaluate(1.4f)

        assertTrue(s0.alpha < s1.alpha)
        assertTrue(s1.alpha < s2.alpha)
        assertTrue(s2.alpha < s3.alpha)
        assertTrue(s3.alpha < s4.alpha)

        assertTrue(s0.sideDepthFactor < s1.sideDepthFactor)
        assertTrue(s1.sideDepthFactor < s2.sideDepthFactor)
        assertTrue(s2.sideDepthFactor < s3.sideDepthFactor)

        assertTrue(s0.bottomDepthFactor < s1.bottomDepthFactor)
        assertTrue(s1.bottomDepthFactor < s2.bottomDepthFactor)
        assertTrue(s2.bottomDepthFactor < s3.bottomDepthFactor)
    }

    @Test
    fun evaluate_labelsMatchThresholds() {
        assertEquals("Calm", AuraPalette.evaluate(0.10f).label)
        assertEquals("Mindful", AuraPalette.evaluate(0.60f).label)
        assertEquals("Near limit", AuraPalette.evaluate(0.90f).label)
        assertEquals("Over limit", AuraPalette.evaluate(1.05f).label)
    }
}

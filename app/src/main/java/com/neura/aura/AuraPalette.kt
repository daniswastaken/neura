package com.neura.aura

data class AuraVisualState(
    val primaryRgb: FloatArray,
    val secondaryRgb: FloatArray,
    val accentRgb: FloatArray,
    val alpha: Float,
    val sideDepthFactor: Float,
    val bottomDepthFactor: Float,
    val pulseSpeed: Float,
    val label: String
)

object AuraPalette {
    private data class Keyframe(
        val progress: Float,
        val primary: FloatArray,
        val secondary: FloatArray,
        val accent: FloatArray,
        val alpha: Float,
        val sideDepth: Float,
        val bottomDepth: Float,
        val speed: Float
    )

    private val keyframes = listOf(
        // Calm — electric cobalt, luminous sky cyan, soft lavender-violet
        Keyframe(
            progress = 0.00f,
            primary = rgb(0x296BFF),
            secondary = rgb(0x47D1FF),
            accent = rgb(0x9E7BFF),
            alpha = 0.62f,
            sideDepth = 0.55f,
            bottomDepth = 0.78f,
            speed = 0.90f
        ),
        // Mindful — deeper electric indigo, bright cyan, vivid violet
        Keyframe(
            progress = 0.55f,
            primary = rgb(0x4768FF),
            secondary = rgb(0x59C3FF),
            accent = rgb(0xB873FF),
            alpha = 0.74f,
            sideDepth = 0.72f,
            bottomDepth = 0.88f,
            speed = 1.08f
        ),
        // Near limit — radiant sunset gold, vivid coral-peach, luminous violet
        Keyframe(
            progress = 0.85f,
            primary = rgb(0xFFA62B),
            secondary = rgb(0xFF6B4A),
            accent = rgb(0xC46BFF),
            alpha = 0.86f,
            sideDepth = 0.90f,
            bottomDepth = 0.98f,
            speed = 1.28f
        ),
        // Over limit — expressive coral-crimson, fiery tangerine, neon magenta
        Keyframe(
            progress = 1.00f,
            primary = rgb(0xFF2E5B),
            secondary = rgb(0xFF7A38),
            accent = rgb(0xE445FF),
            alpha = 0.94f,
            sideDepth = 1.00f,
            bottomDepth = 1.06f,
            speed = 1.50f
        )
    )

    fun evaluate(rawProgress: Float): AuraVisualState {
        val p = rawProgress.coerceIn(0f, 1.5f)
        val label = when {
            p < 0.50f -> "Calm"
            p < 0.80f -> "Mindful"
            p < 1.00f -> "Near limit"
            else -> "Over limit"
        }

        val last = keyframes.last()
        if (p >= last.progress) {
            val extra = ((p - 1.0f) / 0.5f).coerceIn(0f, 1f)
            return AuraVisualState(
                primaryRgb = last.primary.copyOf(),
                secondaryRgb = last.secondary.copyOf(),
                accentRgb = last.accent.copyOf(),
                alpha = (last.alpha + extra * 0.05f).coerceAtMost(0.99f),
                sideDepthFactor = (last.sideDepth + extra * 0.12f).coerceAtMost(1.12f),
                bottomDepthFactor = (last.bottomDepth + extra * 0.10f).coerceAtMost(1.16f),
                pulseSpeed = last.speed + extra * 0.30f,
                label = label
            )
        }

        val upperIdx = keyframes.indexOfFirst { it.progress >= p }.coerceAtLeast(1)
        val a = keyframes[upperIdx - 1]
        val b = keyframes[upperIdx]
        val span = (b.progress - a.progress).coerceAtLeast(0.0001f)
        val t = smoothstep(((p - a.progress) / span).coerceIn(0f, 1f))

        return AuraVisualState(
            primaryRgb = lerpRgb(a.primary, b.primary, t),
            secondaryRgb = lerpRgb(a.secondary, b.secondary, t),
            accentRgb = lerpRgb(a.accent, b.accent, t),
            alpha = lerp(a.alpha, b.alpha, t),
            sideDepthFactor = lerp(a.sideDepth, b.sideDepth, t),
            bottomDepthFactor = lerp(a.bottomDepth, b.bottomDepth, t),
            pulseSpeed = lerp(a.speed, b.speed, t),
            label = label
        )
    }

    private fun rgb(hex: Int): FloatArray = floatArrayOf(
        ((hex shr 16) and 0xFF) / 255f,
        ((hex shr 8) and 0xFF) / 255f,
        (hex and 0xFF) / 255f
    )

    private fun lerpRgb(a: FloatArray, b: FloatArray, t: Float): FloatArray = floatArrayOf(
        lerp(a[0], b[0], t),
        lerp(a[1], b[1], t),
        lerp(a[2], b[2], t)
    )

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun smoothstep(x: Float): Float = x * x * (3f - 2f * x)
}

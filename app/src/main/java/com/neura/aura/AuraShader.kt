package com.neura.aura

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import kotlin.math.ceil

object AuraShader {
    /**
     * Reactive neural edge aura:
     * - 4 independently gliding volumetric Gaussian bottom plumes rising from the lower edge
     * - Bright white-tinted lower horizon shimmer
     * - Seamless 4-edge rounded-corner perimeter halo using pure Cartesian phases (ZERO atan branch-cut seam)
     * - Pre-multiplied alpha output bounded strictly inside the 4 drawn non-overlapping rects
     */
    const val AURA_AGSL = """
uniform float2 uResolution;
uniform float uTime;
uniform float uCornerRadius;
uniform float uSideThickness;
uniform float uTopThickness;
uniform float uBottomThickness;
uniform float uOpacity;
uniform float3 uColorA;
uniform float3 uColorB;
uniform float3 uColorC;

float sdRoundedBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

float plumeContribution(float x, float bottomDist, float center, float width, float height) {
    float dx = (x - center) / width;
    float gx = exp(-dx * dx * 1.65);
    float gy = smoothstep(height, 0.0, bottomDist);
    float core = gy * gy;
    float mist = gy * sqrt(gy) * 0.56;
    return gx * clamp(core + mist, 0.0, 1.0);
}

half4 main(float2 fragCoord) {
    float2 res = max(uResolution, float2(1.0));
    float2 halfRes = res * 0.5;
    float2 p = fragCoord - halfRes;
    float2 uv = fragCoord / res;
    float x = uv.x;
    float bottomDist = max(res.y - fragCoord.y, 0.0);

    // Distance inward from physical display edge (0 at edge, positive inward).
    // Never clip outer corner pixels: physical glass bezels mask curved displays naturally,
    // while square displays fill 100% into every corner with zero cut-off.
    float maxR = min(halfRes.x, halfRes.y) * 0.5;
    float r = clamp(uCornerRadius, 0.0, maxR);
    float sd = sdRoundedBox(p, halfRes, r);
    float distIn = max(-sd, 0.0);

    float nx = uv.x * 2.0 - 1.0;
    float ny = uv.y * 2.0 - 1.0;

    // 1. Sleek 4-edge perimeter halo with subtle, minimal gliding micro-waves
    //    on left, right, and top edges to break stillness (pure Cartesian -> zero atan seam).
    float topWeight = smoothstep(0.0, -1.0, ny);
    float bottomCornerLift = smoothstep(-0.35, 1.0, ny);

    // Subtle traveling crests along LEFT edge (y-axis)
    float lWave1 = exp(-pow((uv.y - (0.28 + 0.18 * sin(uTime * 0.92 + 0.4))) / 0.16, 2.0));
    float lWave2 = exp(-pow((uv.y - (0.68 + 0.16 * cos(uTime * 0.78 + 1.9))) / 0.15, 2.0));
    float leftSideMask = smoothstep(0.25, 0.0, uv.x);

    // Subtle traveling crests along RIGHT edge (y-axis, counter-phased)
    float rWave1 = exp(-pow((uv.y - (0.32 + 0.19 * cos(uTime * 0.86 + 0.9))) / 0.16, 2.0));
    float rWave2 = exp(-pow((uv.y - (0.72 + 0.15 * sin(uTime * 1.04 + 2.5))) / 0.15, 2.0));
    float rightSideMask = smoothstep(0.75, 1.0, uv.x);

    // Subtle traveling ripples along TOP edge (x-axis)
    float tWave1 = exp(-pow((uv.x - (0.28 + 0.18 * sin(uTime * 0.88 + 1.1))) / 0.20, 2.0));
    float tWave2 = exp(-pow((uv.x - (0.72 + 0.18 * cos(uTime * 0.96 + 3.0))) / 0.20, 2.0));
    float topEdgeMask = smoothstep(0.20, 0.0, uv.y);

    float microCrest =
        leftSideMask * max(lWave1, lWave2) * 0.58 +
        rightSideMask * max(rWave1, rWave2) * 0.58 +
        topEdgeMask * max(tWave1, tWave2) * 0.52;

    float rimWave = 1.0
        + 0.16 * sin(ny * 4.2 - uTime * 1.45 + nx * 1.2)
        + 0.10 * cos(nx * 4.8 + uTime * 1.15 - ny * 1.6)
        + microCrest;
    float sideReach = mix(uSideThickness, uTopThickness, topWeight * 0.85)
        * clamp(rimWave, 0.72, 1.62);
    float tRim = clamp(1.0 - (distIn / max(sideReach, 1.0)), 0.0, 1.0);
    float tRim2 = tRim * tRim;
    float rimBloom = tRim2 * (0.68 + 0.34 * bottomCornerLift + microCrest * 0.22);
    float rimCore = tRim2 * tRim2 * tRim * (0.50 + microCrest * 0.18);
    float edgeMask = clamp(rimBloom + rimCore, 0.0, 1.0);

    // Continuous perimeter color flow (strictly Cartesian — smooth across all 4 edges & left midpoint).
    float waveA = 0.5 + 0.5 * sin(nx * 1.9 + ny * 1.4 + uTime * 0.95);
    float waveB = 0.5 + 0.5 * cos(nx * 1.5 - ny * 2.1 - uTime * 0.78);
    float3 edgeColor = mix(uColorA, uColorB, smoothstep(0.12, 0.88, waveA));
    edgeColor = mix(edgeColor, uColorC, smoothstep(0.18, 0.90, waveB) * 0.78);

    // 2. Active rising Gaussian bottom plumes anchored along the lower horizon.
    float maxPlumeH = uBottomThickness * 1.28;
    float plumeMask = 0.0;
    float3 plumeColor = float3(0.0);
    float horizonSheen = 0.0;

    if (bottomDist < maxPlumeH) {
        // 4 independently gliding & breathing lobes anchored along bottom horizon.
        float c1 = 0.18 + 0.14 * sin(uTime * 0.95 + 0.3);
        float c2 = 0.44 + 0.16 * cos(uTime * 0.82 + 1.2);
        float c3 = 0.66 + 0.15 * sin(uTime * 1.18 + 2.8);
        float c4 = 0.86 + 0.10 * cos(uTime * 0.88 + 4.1);

        float h1 = uBottomThickness * (0.82 + 0.30 * sin(uTime * 1.35 + 0.4));
        float h2 = uBottomThickness * (0.94 + 0.30 * sin(uTime * 1.15 + 2.1));
        float h3 = uBottomThickness * (0.78 + 0.34 * cos(uTime * 1.48 + 0.6));
        float h4 = uBottomThickness * (0.84 + 0.30 * sin(uTime * 1.22 + 1.7));

        float p1 = plumeContribution(x, bottomDist, c1, 0.25, h1);
        float p2 = plumeContribution(x, bottomDist, c2, 0.29, h2);
        float p3 = plumeContribution(x, bottomDist, c3, 0.23, h3);
        float p4 = plumeContribution(x, bottomDist, c4, 0.24, h4);

        // Anchored luminous bottom horizon bed: stays continuously bright & saturated at bottomDist = 0
        // even when rising plumes surge upward, so the lower edge never dims or leaves dark pockets.
        float bedH = uBottomThickness * (0.56 + 0.08 * sin(x * 5.2 + uTime * 1.45));
        float bedT = smoothstep(bedH, 0.0, bottomDist);
        float baseBar = bedT * (0.76 + 0.24 * bedT);
        float edgeLock = smoothstep(uBottomThickness * 0.30, 0.0, bottomDist);
        edgeLock = edgeLock * (0.62 + 0.38 * edgeLock);

        float wSum = p1 + p2 + p3 + p4 + baseBar + 0.0001;
        float3 colSum =
            uColorB * (p1 * 1.15 + p3 * 0.85 + baseBar * 0.35) +
            uColorA * (p2 * 1.20 + baseBar * 0.80) +
            uColorC * (p4 * 1.25 + p3 * 0.28 + baseBar * 0.30);
        plumeColor = colSum / wSum;

        // Soft screen-like union keeps overlapping lobes rich while horizon bed anchors the lower edge.
        float combined = 1.0
            - (1.0 - p1 * 0.82)
            * (1.0 - p2 * 0.88)
            * (1.0 - p3 * 0.78)
            * (1.0 - p4 * 0.82)
            * (1.0 - baseBar * 0.88)
            * (1.0 - edgeLock * 0.72);
        // Subtle luminous white-tinted horizon sheen at the very bottom glass edge.
        float horizonWave = 0.78 + 0.22 * sin(x * 6.2 - uTime * 2.1);
        horizonSheen = smoothstep(uBottomThickness * 0.34, 0.0, bottomDist) * (0.44 + 0.34 * combined) * horizonWave;
        plumeMask = clamp(combined, 0.0, 1.0);
    }

    // Blend edge halo and rising bottom plumes smoothly.
    float totalMask = clamp(1.0 - (1.0 - edgeMask) * (1.0 - plumeMask), 0.0, 1.0);
    if (totalMask <= 0.001) {
        return half4(0.0);
    }

    float colorMix = clamp(plumeMask / max(edgeMask + plumeMask, 0.001), 0.0, 1.0);
    float3 finalColor = mix(edgeColor, plumeColor, colorMix);

    // Bright optical white-blue highlight along bottom plume core and sharpest rim.
    float shimmer = clamp(horizonSheen * 0.68 + rimCore * 0.58, 0.0, 0.62);
    finalColor = mix(finalColor, float3(0.94, 0.97, 1.0), shimmer);

    float finalAlpha = clamp(totalMask * uOpacity, 0.0, 0.98);
    // AGSL requires pre-multiplied alpha output.
    return half4(finalColor * finalAlpha, finalAlpha);
}
"""

    /**
     * Curved optical glass-horizon refraction shader:
     * - Crisp pitch-black (#000000) outer void in the upper-right above the convex arc
     * - Razor-sharp incandescent white caustic edge along the curved sphere horizon
     * - Warm champagne/amber/rose chromatic dispersion band tucking directly inside the rim
     * - Deep velvety midnight-cobalt body fading smoothly back into #000000 for razor text contrast
     */
    const val HERO_AURA_AGSL = """
uniform float2 uResolution;
uniform float uTime;
uniform float3 uColorA;
uniform float3 uColorB;
uniform float3 uColorC;
uniform float uIntensity;

half4 main(float2 fragCoord) {
    float2 res = max(uResolution, float2(1.0));
    float2 uv = fragCoord / res;
    float aspect = res.y / res.x;

    // Aspect-corrected coordinates; large convex glass sphere sweeping from top-left to bottom-right.
    float2 p = float2(uv.x, uv.y * aspect);
    float wobble = 0.010 * sin(uTime * 0.65) + 0.006 * cos(uv.y * 3.2 - uTime * 0.85);
    float2 center = float2(-0.55 + wobble * 0.5, 1.65);
    float radius = 1.81 + wobble;

    // Signed distance to sphere horizon: > 0 outside (pure #000000 void), < 0 inside glass body.
    float d = length(p - center) - radius;
    float inside = smoothstep(0.006, -0.002, d);
    if (inside <= 0.001) {
        return half4(0.0);
    }

    float depth = max(-d, 0.0);

    // Gentle organic fade along the bottom edge into pure OLED #000000 body.
    float bottomFade = smoothstep(1.0, 0.84, uv.y);

    // 1. Razor-sharp incandescent white caustic rim hugging the optical terminator.
    float whiteRim = exp(-depth * depth * 4600.0);
    float innerHalo = exp(-depth * depth * 680.0) * 0.72;

    // 2. Thin chromatic dispersion prism bands right inside the rim (champagne gold -> amber -> rose).
    float warmShift = 0.5 + 0.5 * sin(uv.y * 4.5 - uTime * 0.75);
    float bandWarm = exp(-pow((depth - 0.026) / 0.024, 2.0)) * (0.55 + 0.35 * smoothstep(0.15, 0.85, uv.y));
    float bandMid  = exp(-pow((depth - 0.058) / 0.044, 2.0)) * 0.42;

    // 3. Subtle velvety cobalt/cyan internal lens body fading strictly to black behind hero metric.
    float body = exp(-pow((depth - 0.095) / 0.145, 2.0)) * 0.34;
    float upperLeftCool = smoothstep(0.42, 0.0, uv.y) * smoothstep(0.50, 0.0, uv.x) * 0.25;

    // Slight dark-mask pocket over upper-left metric text area keeps "38m" razor crisp.
    float metricSafe = 1.0 - 0.42 * exp(-pow((uv.x - 0.22) / 0.24, 2.0) - pow((uv.y - 0.48) / 0.22, 2.0));

    float3 warmChampagne = float3(1.0, 0.80, 0.60);
    float3 warmAmberRose = mix(float3(0.95, 0.52, 0.36), float3(0.68, 0.36, 0.62), warmShift);
    float3 coolGlass = mix(uColorA, uColorB, 0.42) * 0.78;

    float3 col = float3(0.0);
    col += coolGlass * (body + upperLeftCool);
    col += mix(coolGlass, warmAmberRose, 0.72) * bandMid;
    col += warmChampagne * bandWarm * 0.88;
    col += mix(float3(0.92, 0.94, 1.0), warmChampagne, 0.22) * innerHalo * 0.62;
    col += float3(1.0, 0.98, 0.96) * whiteRim * 1.15;

    // Subtle specular glint fading out near top edge and dissolving neatly at bottom.
    float edgeTaper = smoothstep(0.0, 0.08, uv.y) * 0.22 + 0.78;
    float fade = inside * bottomFade * edgeTaper * metricSafe * uIntensity;
    float totalMask = clamp((whiteRim + innerHalo * 0.85 + bandWarm * 0.72 + bandMid * 0.55 + body * 0.48) * fade, 0.0, 1.0);
    if (totalMask <= 0.002) {
        return half4(0.0);
    }

    float3 finalCol = clamp(col * fade, 0.0, totalMask);
    return half4(finalCol, totalMask);
}
"""
}

class AuraRenderer {
    private val shader = RuntimeShader(AuraShader.AURA_AGSL)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isFilterBitmap = false
    }

    /**
     * Renders ONLY the 4 non-overlapping edge bands where the shader is visible.
     * Even with generous rising bottom plumes, ~74-82% of the screen stays untouched.
     */
    fun draw(
        canvas: Canvas,
        width: Float,
        height: Float,
        density: Float,
        cornerRadiusPx: Float,
        timeSec: Float,
        visual: AuraVisualState,
        intensity: Float,
        thicknessScale: Float,
        isPreview: Boolean
    ) {
        if (width <= 1f || height <= 1f) return

        val scaleFactor = if (isPreview) 0.76f else 1.0f
        val sideBaseDp = 24f * thicknessScale * visual.sideDepthFactor * scaleFactor
        val topBaseDp = 18f * thicknessScale * visual.sideDepthFactor * scaleFactor
        val bottomBaseDp = 138f * thicknessScale * visual.bottomDepthFactor * scaleFactor

        val sidePx = (sideBaseDp * density).coerceAtLeast(10f)
        val topPx = (topBaseDp * density).coerceAtLeast(8f)
        val bottomPx = (bottomBaseDp * density).coerceAtLeast(36f)

        // Safety margins strictly exceed shader maxPlumeH (1.28x) and rimWave max (1.62x).
        val sideBand = ceil(sidePx * 1.65f).coerceAtMost(width * 0.45f)
        val topBand = ceil(topPx * 1.65f).coerceAtMost(height * 0.42f)
        val bottomBand = ceil(bottomPx * 1.32f).coerceAtMost(height * 0.58f)

        val opacity = (visual.alpha * intensity).coerceIn(0f, 0.98f)

        shader.setFloatUniform("uResolution", width, height)
        shader.setFloatUniform("uTime", timeSec)
        shader.setFloatUniform("uCornerRadius", cornerRadiusPx)
        shader.setFloatUniform("uSideThickness", sidePx)
        shader.setFloatUniform("uTopThickness", topPx)
        shader.setFloatUniform("uBottomThickness", bottomPx)
        shader.setFloatUniform("uOpacity", opacity)
        shader.setFloatUniform("uColorA", visual.primaryRgb[0], visual.primaryRgb[1], visual.primaryRgb[2])
        shader.setFloatUniform("uColorB", visual.secondaryRgb[0], visual.secondaryRgb[1], visual.secondaryRgb[2])
        shader.setFloatUniform("uColorC", visual.accentRgb[0], visual.accentRgb[1], visual.accentRgb[2])
        paint.shader = shader

        val middleTop = topBand
        val middleBottom = (height - bottomBand).coerceAtLeast(middleTop)

        canvas.drawRect(0f, 0f, width, topBand, paint)
        if (middleBottom < height) {
            canvas.drawRect(0f, middleBottom, width, height, paint)
        }
        if (middleBottom > middleTop) {
            canvas.drawRect(0f, middleTop, sideBand, middleBottom, paint)
            canvas.drawRect((width - sideBand).coerceAtLeast(sideBand), middleTop, width, middleBottom, paint)
        }
    }
}

class HeroAuraRenderer {
    private val shader = RuntimeShader(AuraShader.HERO_AURA_AGSL)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isFilterBitmap = false
    }

    fun draw(
        canvas: Canvas,
        width: Float,
        height: Float,
        timeSec: Float,
        visual: AuraVisualState,
        intensity: Float
    ) {
        if (width <= 1f || height <= 1f) return
        shader.setFloatUniform("uResolution", width, height)
        shader.setFloatUniform("uTime", timeSec)
        shader.setFloatUniform("uColorA", visual.primaryRgb[0], visual.primaryRgb[1], visual.primaryRgb[2])
        shader.setFloatUniform("uColorB", visual.secondaryRgb[0], visual.secondaryRgb[1], visual.secondaryRgb[2])
        shader.setFloatUniform("uColorC", visual.accentRgb[0], visual.accentRgb[1], visual.accentRgb[2])
        shader.setFloatUniform("uIntensity", (intensity * 0.95f).coerceIn(0.25f, 1.0f))
        paint.shader = shader
        canvas.drawRect(0f, 0f, width, height, paint)
    }
}

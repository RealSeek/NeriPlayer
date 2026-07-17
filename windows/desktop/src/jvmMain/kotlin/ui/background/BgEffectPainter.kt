package moe.ouom.neriplayer.desktop.ui.background

/*
 * NeriPlayer - A unified Android player for streaming music and videos from multiple online platforms.
 * Copyright (C) 2025-2025 NeriPlayer developers
 * https://github.com/cwuom/NeriPlayer
 *
 * This software is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 3 of the License, or
 * (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this software.
 * If not, see <https://www.gnu.org/licenses/>.
 *
 * File: moe.ouom.neriplayer.desktop.ui.background/BgEffectPainter
 * Android 版 BgEffectPainter（AGSL RuntimeShader）的 Skia RuntimeEffect 移植。
 * 着色器源与 app/src/main/assets/hyper_background_effect.glsl 一致，
 * 仅去除 RenderEffect 输入纹理（uTex）——桌面版直接把流体色场绘制为背景。
 *
 * ! Reference: https://github.com/ReChronoRain/HyperCeiler !
 */

import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder
import org.jetbrains.skia.Shader
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

private const val HYPER_BACKGROUND_SKSL = """
uniform float2 uResolution;

uniform float uAnimTime;
uniform float4 uBound;
uniform float uTranslateY;
uniform float3 uPoints[5];
uniform float4 uColors[5];
uniform float uAlphaMulti;
uniform float uSaturateOffset;
uniform float uLightOffset;
uniform float uLevelEase;
uniform float uBeatEase;
uniform float uMotionEase;
uniform float uZoom;
uniform float uColorPulse;
uniform float2 uGlobalMotion;

vec3 rgb2hsv(vec3 c)
{
    vec4 K = vec4(0.0, -1.0 / 3.0, 2.0 / 3.0, -1.0);
    vec4 p = mix(vec4(c.bg, K.wz), vec4(c.gb, K.xy), step(c.b, c.g));
    vec4 q = mix(vec4(p.xyw, c.r), vec4(c.r, p.yzx), step(p.x, c.r));

    float d = q.x - min(q.w, q.y);
    float e = 1.0e-10;
    return vec3(abs(q.z + (q.w - q.y) / (6.0 * d + e)), d / (q.x + e), q.x);
}

vec3 hsv2rgb(vec3 c)
{
    vec4 K = vec4(1.0, 2.0 / 3.0, 1.0 / 3.0, 3.0);
    vec3 p = abs(fract(c.xxx + K.xyz) * 6.0 - K.www);
    return c.z * mix(K.xxx, clamp(p - K.xxx, 0.0, 1.0), c.y);
}

float gradientNoise(in vec2 uv)
{
    return fract(52.9829189 * fract(dot(uv, vec2(0.06711056, 0.00583715))));
}

vec4 main(vec2 fragCoord){
    vec2 vUv = fragCoord/uResolution;
    vUv.y = 1.0-vUv.y;
    vec2 uv = vUv;
    uv -= vec2(0., uTranslateY);

    float levelEase = uLevelEase;
    float beatEase = uBeatEase;
    float motionEase = uMotionEase;
    float zoom = uZoom;
    vec2  center = vec2(0.5);
    uv = (uv - center) / zoom + center;

    float beatWave = sin((vUv.y + uAnimTime * 0.12) * 6.2832) *
        cos((vUv.x - uAnimTime * 0.10) * 6.2832);
    float radialPulse = sin((distance(vUv, center) * 5.5 - uAnimTime * 0.18) * 6.2832);
    float ribbonWave = sin(((vUv.x * 1.7 + vUv.y * 2.3) - uAnimTime * 0.12) * 6.2832);
    uv += beatEase * 0.0110 * vec2(beatWave, -beatWave);
    uv += beatEase * 0.0085 * normalize(vUv - center + vec2(1e-4)) * radialPulse;
    uv += motionEase * 0.0062 * vec2(ribbonWave, -ribbonWave * 0.75);
    uv += uGlobalMotion;

    uv.xy -= uBound.xy;
    uv.xy /= uBound.zw;

    vec3 hsv;
    vec4 color = vec4(0.0);

    vec4 colorAccum = vec4(0.0);
    float weightSum = 0.0;

    // blend soft color fields
    for (int i = 0; i < 5; i++){
        vec4 pointColor = uColors[i];
        pointColor.rgb *= pointColor.a;
        vec2 point = uPoints[i].xy;
        float rad = uPoints[i].z;

        vec2 delta = uv - point;
        float radiusSq = max(rad * rad, 1e-4);
        float weight = 1.0 / (1.0 + dot(delta, delta) / radiusSq * 9.3);
        weight *= weight;

        colorAccum += pointColor * weight;
        weightSum += weight;
    }

    color = colorAccum / max(weightSum, 1e-5);
    color.rgb /= max(color.a, 1e-5);
    hsv = rgb2hsv(color.rgb);

    float colorPulse = uColorPulse;
    float boostedSaturation = hsv.y * (1.16 + 0.06 * colorPulse) + 0.030 * colorPulse * uSaturateOffset;
    float darkSaturationLimit = mix(0.66, 0.82, smoothstep(0.34, 0.74, hsv.z));
    hsv.y = clamp(min(boostedSaturation, darkSaturationLimit), 0.0, 1.0);
    hsv.z = clamp((hsv.z - 0.5) * (1.26 + 0.06 * colorPulse) + 0.5 + 0.018 * colorPulse, 0.0, 1.0);
    color.rgb = hsv2rgb(hsv);
    color.rgb += 0.010 * colorPulse * uLightOffset;
    color.rgb *= mix(0.68, 1.10, smoothstep(0.10, 0.92, vUv.y));
    color.rgb = clamp(color.rgb, 0.0, 1.0);

    color.a = clamp(color.a, 0., 1.);
    color.a *= uAlphaMulti;

    // 颗粒
    float dither = (gradientNoise(fragCoord.xy) - 0.5) * (5.0 / 255.0);
    color.rgb = clamp(color.rgb + dither, 0.0, 1.0);

    return vec4(color.rgb*color.a, color.a);
}
"""

private const val POINT_COUNT = 5
private const val POINT_STRIDE = 3

/** Android 版 BgEffectPainter 的桌面移植：管理 uniform 状态并输出 Skia Shader */
class DesktopBgEffectPainter {
    private val runtimeEffect = RuntimeEffect.makeForShader(HYPER_BACKGROUND_SKSL.trimIndent())
    private val builder = RuntimeShaderBuilder(runtimeEffect)

    private val uResolution = floatArrayOf(1f, 1f)
    private var uAnimTime = 0f
    private var uBgBound = floatArrayOf(0.0f, 0.4489f, 1.0f, 0.5511f)
    private var uPoints = floatArrayOf(
        0.52f, 0.46f, 0.92f,
        0.14f, 0.32f, 0.74f,
        0.92f, 0.30f, 0.76f,
        0.26f, 0.88f, 0.80f,
        0.84f, 0.86f, 0.84f
    )
    private var uColors = floatArrayOf(
        0.68f, 0.82f, 0.98f, 1.0f,
        0.96f, 0.85f, 0.74f, 1.0f,
        0.94f, 0.76f, 0.88f, 1.0f,
        0.74f, 0.72f, 0.94f, 1.0f,
        0.80f, 0.88f, 0.92f, 1.0f
    )
    private var uSaturateOffset = 0.2f
    private var uLightOffset = 0.1f
    private var uMusicLevel = 0f
    private var uBeat = 0f
    private var uPointOffset = 0.1f
    private var uPointRadiusMulti = 1.0f
    private var uLevelEase = 0f
    private var uBeatEase = 0f
    private var uMotionEase = 0f
    private var uZoom = 1f
    private var uColorPulse = 0f
    private val uGlobalMotion = floatArrayOf(0f, 0f)
    private val uAnimatedPoints = FloatArray(POINT_COUNT * POINT_STRIDE)
    private var reactiveUniformsDirty = true

    init {
        builder.uniform("uTranslateY", 0.0f)
        builder.uniform("uColors", uColors)
        builder.uniform("uSaturateOffset", uSaturateOffset)
        builder.uniform("uBound", uBgBound)
        builder.uniform("uAlphaMulti", 1.0f)
        builder.uniform("uLightOffset", uLightOffset)
        builder.uniform("uResolution", uResolution)
        updateReactiveUniforms()
        updateGlobalMotionUniform()
        updateAnimatedPoints()
    }

    fun setReactive(level: Float, beat: Float) {
        val boundedLevel = level.coerceIn(0f, 1f)
        val boundedBeat = beat.coerceIn(0f, 1f)
        if (uMusicLevel == boundedLevel && uBeat == boundedBeat) return
        uMusicLevel = boundedLevel
        uBeat = boundedBeat
        reactiveUniformsDirty = true
    }

    fun updateMaterials() {
        builder.uniform("uAnimTime", uAnimTime)
        if (reactiveUniformsDirty) updateReactiveUniforms()
        updateGlobalMotionUniform()
        updateAnimatedPoints()
    }

    fun makeShader(): Shader = builder.makeShader()

    fun setAnimTime(seconds: Float) {
        uAnimTime = seconds
    }

    fun setColors(colors: FloatArray) {
        uColors = colors
        builder.uniform("uColors", colors)
    }

    fun setBound(bound: FloatArray) {
        uBgBound = bound
        builder.uniform("uBound", bound)
    }

    fun setLightOffset(value: Float) {
        uLightOffset = value
        builder.uniform("uLightOffset", value)
    }

    fun setSaturateOffset(value: Float) {
        uSaturateOffset = value
        builder.uniform("uSaturateOffset", value)
    }

    fun setPoints(points: FloatArray) {
        uPoints = points
        updateAnimatedPoints()
    }

    fun setPhoneLight() {
        setLightOffset(0.1f)
        setSaturateOffset(0.2f)
        setPoints(
            floatArrayOf(
                0.52f, 0.46f, 0.92f,
                0.14f, 0.32f, 0.74f,
                0.92f, 0.30f, 0.76f,
                0.26f, 0.88f, 0.80f,
                0.84f, 0.86f, 0.84f
            )
        )
        setColors(
            floatArrayOf(
                0.68f, 0.82f, 0.98f, 1.0f,
                0.96f, 0.85f, 0.74f, 1.0f,
                0.94f, 0.76f, 0.88f, 1.0f,
                0.74f, 0.72f, 0.94f, 1.0f,
                0.80f, 0.88f, 0.92f, 1.0f
            )
        )
    }

    fun setPhoneDark() {
        setLightOffset(-0.1f)
        setSaturateOffset(0.2f)
        setPoints(
            floatArrayOf(
                0.52f, 0.48f, 0.90f,
                0.14f, 0.32f, 0.72f,
                0.92f, 0.28f, 0.76f,
                0.24f, 0.88f, 0.78f,
                0.86f, 0.86f, 0.82f
            )
        )
        setColors(
            floatArrayOf(
                0.07f, 0.27f, 0.42f, 1.0f,
                0.35f, 0.24f, 0.20f, 1.0f,
                0.34f, 0.12f, 0.26f, 1.0f,
                0.17f, 0.14f, 0.34f, 1.0f,
                0.18f, 0.34f, 0.36f, 1.0f
            )
        )
    }

    fun setResolution(width: Float, height: Float) {
        if (uResolution[0] == width && uResolution[1] == height) return
        uResolution[0] = width
        uResolution[1] = height
        builder.uniform("uResolution", uResolution)
    }

    private fun updateReactiveUniforms() {
        uLevelEase = smoothStep(0.04f, 0.82f, uMusicLevel)
        uBeatEase = smoothStep(0.03f, 0.62f, uBeat)
        uMotionEase = clamp01(0.42f * uLevelEase + 0.82f * uBeatEase)
        uZoom = 1.0f + 0.024f * uLevelEase + 0.105f * uBeatEase
        uColorPulse = clamp01(0.68f * uLevelEase + 0.32f * uBeatEase)
        builder.uniform("uLevelEase", uLevelEase)
        builder.uniform("uBeatEase", uBeatEase)
        builder.uniform("uMotionEase", uMotionEase)
        builder.uniform("uZoom", uZoom)
        builder.uniform("uColorPulse", uColorPulse)
        reactiveUniformsDirty = false
    }

    private fun updateGlobalMotionUniform() {
        if (uMotionEase == 0f && uGlobalMotion[0] == 0f && uGlobalMotion[1] == 0f) {
            builder.uniform("uGlobalMotion", uGlobalMotion)
            return
        }
        uGlobalMotion[0] = uMotionEase * 0.0060f * sin(uAnimTime * 1.9f)
        uGlobalMotion[1] = uMotionEase * 0.0060f * cos(uAnimTime * 1.6f)
        builder.uniform("uGlobalMotion", uGlobalMotion)
    }

    private fun updateAnimatedPoints() {
        val pointOffset = uPointOffset + 0.022f * uLevelEase + 0.108f * uBeatEase
        val radiusMulti = uPointRadiusMulti * (1.0f + 0.045f * uLevelEase + 0.220f * uBeatEase)
        for (i in 0 until POINT_COUNT) {
            val offset = i * POINT_STRIDE
            var x = uPoints[offset]
            var y = uPoints[offset + 1]
            val radius = uPoints[offset + 2] * radiusMulti

            x += sin(uAnimTime + y) * pointOffset
            y += cos(uAnimTime + x) * pointOffset

            val pushX = x - 0.5f + 1.0e-4f
            val pushY = y - 0.5f + 1.0e-4f
            val pushLength = sqrt(pushX * pushX + pushY * pushY)
            val pushScale = if (pushLength > 0f) uBeatEase * 0.118f / pushLength else 0f

            uAnimatedPoints[offset] = x + pushX * pushScale
            uAnimatedPoints[offset + 1] = y + pushY * pushScale
            uAnimatedPoints[offset + 2] = radius
        }
        builder.uniform("uPoints", uAnimatedPoints)
    }

    private fun smoothStep(edge0: Float, edge1: Float, value: Float): Float {
        val t = clamp01((value - edge0) / (edge1 - edge0))
        return t * t * (3f - 2f * t)
    }

    private fun clamp01(value: Float): Float = max(0f, min(1f, value))
}

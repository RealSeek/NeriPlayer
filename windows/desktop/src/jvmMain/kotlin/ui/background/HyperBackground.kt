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
 * File: moe.ouom.neriplayer.desktop.ui.background/HyperBackground
 * Android 版 moe.ouom.neriplayer.ui.view.HyperBackground 的桌面移植：
 * 封面取色 → 五点流体色场 → Skia RuntimeEffect 逐帧渲染。
 */

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ShaderBrush
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.desktop.ui.theme.CoverArtColorCache
import moe.ouom.neriplayer.desktop.ui.theme.CoverPalette
import moe.ouom.neriplayer.desktop.ui.theme.DesktopColorUtils
import kotlin.math.abs

private const val DynamicBackgroundFallbackColor = 0xFF808080.toInt()
private const val StrongHueConflictDegrees = 105f
private const val DynamicBackgroundPaletteTransitionDurationMs = 520L
private const val DynamicBackgroundSteadyFrameIntervalNs = 1_000_000_000L / 45L
private const val DynamicBackgroundBoostFrameIntervalNs = 1_000_000_000L / 60L
private const val DynamicBackgroundBoostDurationNs = 900_000_000L

private enum class DynamicBackgroundColorRole {
    Base,
    Accent,
    Light,
    Dark,
    Bridge
}

private data class DynamicBackgroundShaderPalette(
    val colors: FloatArray,
    val lightOffset: Float,
    val saturateOffset: Float
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as DynamicBackgroundShaderPalette
        if (lightOffset != other.lightOffset) return false
        if (saturateOffset != other.saturateOffset) return false
        if (!colors.contentEquals(other.colors)) return false
        return true
    }

    override fun hashCode(): Int {
        var result = lightOffset.hashCode()
        result = 31 * result + saturateOffset.hashCode()
        result = 31 * result + colors.contentHashCode()
        return result
    }
}

/**
 * 渲染 Hyper 流体背景：与 Android 版一致的呼吸动画、封面取色与调色板过渡。
 */
@Composable
fun HyperBackground(
    modifier: Modifier = Modifier,
    isDark: Boolean,
    coverUrl: String?,
    refreshKey: Int = 0
) {
    val currentIsDark by rememberUpdatedState(isDark)
    val painter = remember(currentIsDark) {
        DesktopBgEffectPainter().apply {
            if (currentIsDark) setPhoneDark() else setPhoneLight()
        }
    }

    var targetShaderPalette by remember { mutableStateOf<DynamicBackgroundShaderPalette?>(null) }
    var activeShaderPalette by remember(painter) { mutableStateOf<DynamicBackgroundShaderPalette?>(null) }
    var boostedAnimationUntilNs by remember { mutableLongStateOf(0L) }
    var frameTick by remember { mutableLongStateOf(0L) }
    val latestBoostedAnimationUntilNs by rememberUpdatedState(boostedAnimationUntilNs)

    LaunchedEffect(coverUrl, refreshKey, currentIsDark) {
        boostedAnimationUntilNs = System.nanoTime() + DynamicBackgroundBoostDurationNs
        if (coverUrl.isNullOrBlank()) return@LaunchedEffect
        try {
            val sample = CoverArtColorCache.getOrLoad(coverUrl) ?: return@LaunchedEffect
            targetShaderPalette = withContext(Dispatchers.Default) {
                buildDynamicBackgroundShaderPalette(
                    palette = sample.palette,
                    isDark = currentIsDark
                )
            }
        } catch (_: Throwable) {
            // 提色失败时保留上一组颜色，避免切歌瞬间退回默认背景
        }
    }

    LaunchedEffect(painter, targetShaderPalette) {
        val target = targetShaderPalette ?: return@LaunchedEffect
        val applied = animateDynamicBackgroundPalette(
            painter = painter,
            from = activeShaderPalette,
            to = target
        )
        activeShaderPalette = applied
    }

    LaunchedEffect(painter) {
        var startNs = 0L
        var nextRenderNs = Long.MIN_VALUE
        while (true) {
            withFrameNanos { t ->
                val frameIntervalNs = if (t < latestBoostedAnimationUntilNs) {
                    DynamicBackgroundBoostFrameIntervalNs
                } else {
                    DynamicBackgroundSteadyFrameIntervalNs
                }
                if (nextRenderNs != Long.MIN_VALUE && t < nextRenderNs) {
                    return@withFrameNanos
                }
                nextRenderNs = nextDynamicBackgroundRenderNs(
                    frameNs = t,
                    currentNextNs = nextRenderNs,
                    intervalNs = frameIntervalNs
                )
                if (startNs == 0L) startNs = t
                val seconds = ((t - startNs) / 1_000_000_000.0).toFloat()
                painter.setAnimTime(seconds % 62.831852f)
                painter.updateMaterials()
                frameTick = t
            }
        }
    }

    Canvas(modifier = modifier) {
        @Suppress("UNUSED_EXPRESSION")
        frameTick
        painter.setResolution(size.width, size.height)
        drawRect(brush = ShaderBrush(painter.makeShader()))
    }
}

internal fun nextDynamicBackgroundRenderNs(
    frameNs: Long,
    currentNextNs: Long,
    intervalNs: Long
): Long {
    if (currentNextNs == Long.MIN_VALUE || frameNs - currentNextNs > intervalNs * 2L) {
        return frameNs + intervalNs
    }
    var nextNs = currentNextNs
    while (nextNs <= frameNs) {
        nextNs += intervalNs
    }
    return nextNs
}

private suspend fun animateDynamicBackgroundPalette(
    painter: DesktopBgEffectPainter,
    from: DynamicBackgroundShaderPalette?,
    to: DynamicBackgroundShaderPalette
): DynamicBackgroundShaderPalette {
    if (from == null || from.colors.size != to.colors.size) {
        painter.setColors(to.colors)
        painter.setLightOffset(to.lightOffset)
        painter.setSaturateOffset(to.saturateOffset)
        return to
    }

    val startColors = from.colors.copyOf()
    val interpolatedColors = FloatArray(startColors.size)
    var startNanos = 0L
    var lastUpdateNanos = Long.MIN_VALUE
    var finished = false
    while (!finished) {
        withFrameNanos { frameNanos ->
            if (startNanos == 0L) startNanos = frameNanos
            val rawFraction = ((frameNanos - startNanos).toDouble() /
                (DynamicBackgroundPaletteTransitionDurationMs * 1_000_000.0)).toFloat()
            if (
                rawFraction < 1f &&
                lastUpdateNanos != Long.MIN_VALUE &&
                frameNanos - lastUpdateNanos < DynamicBackgroundBoostFrameIntervalNs
            ) {
                return@withFrameNanos
            }
            lastUpdateNanos = frameNanos
            val fraction = smoothStep01(rawFraction.coerceIn(0f, 1f))
            lerpFloatArrayInto(startColors, to.colors, fraction, interpolatedColors)
            painter.setColors(interpolatedColors)
            painter.setLightOffset(lerpFloat(from.lightOffset, to.lightOffset, fraction))
            painter.setSaturateOffset(lerpFloat(from.saturateOffset, to.saturateOffset, fraction))
            finished = rawFraction >= 1f
        }
    }
    painter.setColors(to.colors)
    painter.setLightOffset(to.lightOffset)
    painter.setSaturateOffset(to.saturateOffset)
    return to
}

private fun buildDynamicBackgroundShaderPalette(
    palette: CoverPalette,
    isDark: Boolean
): DynamicBackgroundShaderPalette {
    val dynamicPalette = buildDynamicBackgroundPalette(palette = palette, isDark = isDark)
    val lumaValue = colorLuma(dynamicPalette.second)
    val lightOffset = when {
        isDark -> -0.06f + (0.12f * (lumaValue - 0.5f))
        else -> 0.08f + (0.10f * (0.5f - lumaValue))
    }.coerceIn(-0.12f, 0.12f)
    val saturateOffset = if (isDark) 0.24f else 0.16f
    return DynamicBackgroundShaderPalette(
        colors = dynamicPalette.first,
        lightOffset = lightOffset,
        saturateOffset = saturateOffset
    )
}

/** 返回 (shader vec4 颜色数组, 主色) */
private fun buildDynamicBackgroundPalette(
    palette: CoverPalette,
    isDark: Boolean
): Pair<FloatArray, Int> {
    val baseColor = pickPaletteColor(
        palette.mutedSwatch?.rgb,
        palette.dominantSwatch?.rgb,
        palette.darkMutedSwatch?.rgb,
        palette.vibrantSwatch?.rgb
    )
    val accentColor = pickAccentPaletteColor(
        fallback = baseColor,
        palette.vibrantSwatch?.rgb,
        palette.lightVibrantSwatch?.rgb,
        palette.darkVibrantSwatch?.rgb,
        palette.dominantSwatch?.rgb,
        palette.mutedSwatch?.rgb
    )
    val lightColor = pickPaletteColor(
        palette.lightVibrantSwatch?.rgb,
        palette.lightMutedSwatch?.rgb,
        accentColor,
        baseColor
    )
    val darkColor = pickPaletteColor(
        palette.darkVibrantSwatch?.rgb,
        palette.darkMutedSwatch?.rgb,
        darkenColor(accentColor, if (isDark) 0.44f else 0.34f),
        palette.mutedSwatch?.rgb,
        baseColor
    )
    val bridgeColor = DesktopColorUtils.blendARGB(
        DesktopColorUtils.blendARGB(accentColor, lightColor, 0.50f),
        baseColor,
        0.24f
    )
    val softenedColors = intArrayOf(
        softenPaletteColor(baseColor, baseColor, isDark, DynamicBackgroundColorRole.Base),
        softenPaletteColor(accentColor, baseColor, isDark, DynamicBackgroundColorRole.Accent),
        softenPaletteColor(lightColor, baseColor, isDark, DynamicBackgroundColorRole.Light),
        softenPaletteColor(darkColor, baseColor, isDark, DynamicBackgroundColorRole.Dark),
        softenPaletteColor(bridgeColor, baseColor, isDark, DynamicBackgroundColorRole.Bridge)
    )
    return colorsToShaderVec4Array(softenedColors) to softenedColors.first()
}

private fun pickPaletteColor(vararg candidates: Int?): Int {
    return candidates.firstOrNull { it != null && it != 0 } ?: DynamicBackgroundFallbackColor
}

private fun pickAccentPaletteColor(
    fallback: Int,
    vararg candidates: Int?
): Int {
    val accent = candidates
        .filterNotNull()
        .filter { it != 0 }
        .maxByOrNull { colorfulnessScore(it) }
    val selected = accent?.takeIf { colorfulnessScore(it) >= 0.10f } ?: fallback
    return ensureAccentColor(selected, fallback)
}

private fun softenPaletteColor(
    rawColor: Int,
    anchorColor: Int,
    isDark: Boolean,
    role: DynamicBackgroundColorRole
): Int {
    val rawHsl = FloatArray(3)
    val anchorHsl = FloatArray(3)
    DesktopColorUtils.colorToHSL(rawColor, rawHsl)
    DesktopColorUtils.colorToHSL(anchorColor, anchorHsl)

    val hueConflict = hueDistanceDegrees(rawHsl[0], anchorHsl[0]) > StrongHueConflictDegrees &&
        rawHsl[1] > 0.28f &&
        anchorHsl[1] > 0.20f
    val anchorBlend = when (role) {
        DynamicBackgroundColorRole.Base -> 0.08f
        DynamicBackgroundColorRole.Accent -> if (hueConflict) 0.18f else 0.04f
        DynamicBackgroundColorRole.Light -> if (hueConflict) 0.24f else 0.08f
        DynamicBackgroundColorRole.Dark -> if (hueConflict) 0.42f else 0.22f
        DynamicBackgroundColorRole.Bridge -> 0.20f
    }
    val blendedColor = DesktopColorUtils.blendARGB(rawColor, anchorColor, anchorBlend)
    val hsl = FloatArray(3)
    DesktopColorUtils.colorToHSL(blendedColor, hsl)

    val saturationScale = when (role) {
        DynamicBackgroundColorRole.Base -> 0.94f
        DynamicBackgroundColorRole.Accent -> 1.14f
        DynamicBackgroundColorRole.Light -> 1.02f
        DynamicBackgroundColorRole.Dark -> 0.76f
        DynamicBackgroundColorRole.Bridge -> 0.96f
    }
    val saturationMax = if (role == DynamicBackgroundColorRole.Accent) {
        if (isDark) 0.70f else 0.64f
    } else if (isDark) 0.64f else 0.56f
    val saturationFloor = if (hsl[1] < 0.05f) {
        if (role == DynamicBackgroundColorRole.Accent) 0.30f else 0f
    } else if (role == DynamicBackgroundColorRole.Dark) {
        0.10f
    } else if (role == DynamicBackgroundColorRole.Accent) {
        0.30f
    } else {
        0.14f
    }
    hsl[1] = (hsl[1] * saturationScale).coerceIn(saturationFloor, saturationMax)

    val targetLightness = when (role) {
        DynamicBackgroundColorRole.Base -> if (isDark) 0.34f else 0.58f
        DynamicBackgroundColorRole.Accent -> if (isDark) 0.48f else 0.66f
        DynamicBackgroundColorRole.Light -> if (isDark) 0.62f else 0.82f
        DynamicBackgroundColorRole.Dark -> if (isDark) 0.18f else 0.34f
        DynamicBackgroundColorRole.Bridge -> if (isDark) 0.46f else 0.66f
    }
    val lightnessBlend = when (role) {
        DynamicBackgroundColorRole.Base -> 0.18f
        DynamicBackgroundColorRole.Accent -> 0.18f
        DynamicBackgroundColorRole.Light -> 0.24f
        DynamicBackgroundColorRole.Dark -> 0.34f
        DynamicBackgroundColorRole.Bridge -> 0.20f
    }
    val minLightness = if (isDark) 0.12f else 0.28f
    val maxLightness = if (isDark) 0.66f else 0.86f
    hsl[2] = lerpFloat(hsl[2], targetLightness, lightnessBlend)
        .coerceIn(minLightness, maxLightness)

    return DesktopColorUtils.hslToColor(hsl)
}

private fun colorfulnessScore(color: Int): Float {
    val hsl = FloatArray(3)
    DesktopColorUtils.colorToHSL(color, hsl)
    return hsl[1] * (0.45f + abs(hsl[2] - 0.5f).coerceAtMost(0.5f))
}

private fun ensureAccentColor(color: Int, fallback: Int): Int {
    val hsl = FloatArray(3)
    DesktopColorUtils.colorToHSL(color, hsl)
    if (hsl[1] >= 0.24f) {
        return color
    }

    val fallbackHsl = FloatArray(3)
    DesktopColorUtils.colorToHSL(fallback, fallbackHsl)
    val resolvedHue = if (hsl[1] > 0.04f) {
        hsl[0]
    } else if (fallbackHsl[1] > 0.04f) {
        fallbackHsl[0]
    } else {
        320f
    }
    hsl[0] = resolvedHue
    hsl[1] = 0.48f
    hsl[2] = hsl[2].coerceIn(0.40f, 0.68f)
    return DesktopColorUtils.hslToColor(hsl)
}

private fun darkenColor(color: Int, targetLightness: Float): Int {
    val hsl = FloatArray(3)
    DesktopColorUtils.colorToHSL(color, hsl)
    hsl[2] = minOf(hsl[2], targetLightness)
    return DesktopColorUtils.hslToColor(hsl)
}

private fun colorsToShaderVec4Array(colors: IntArray): FloatArray {
    val shaderColors = FloatArray(colors.size * 4)
    colors.forEachIndexed { index, color ->
        val offset = index * 4
        shaderColors[offset] = colorChannelTo01(color ushr 16)
        shaderColors[offset + 1] = colorChannelTo01(color ushr 8)
        shaderColors[offset + 2] = colorChannelTo01(color)
        shaderColors[offset + 3] = 1f
    }
    return shaderColors
}

private fun colorChannelTo01(value: Int): Float = (value and 0xFF) / 255f

private fun colorLuma(color: Int): Float {
    val r = colorChannelTo01(color ushr 16)
    val g = colorChannelTo01(color ushr 8)
    val b = colorChannelTo01(color)
    return 0.2126f * r + 0.7152f * g + 0.0722f * b
}

private fun hueDistanceDegrees(first: Float, second: Float): Float {
    val diff = abs(first - second) % 360f
    return minOf(diff, 360f - diff)
}

private fun lerpFloat(start: Float, stop: Float, fraction: Float): Float {
    return start + (stop - start) * fraction.coerceIn(0f, 1f)
}

private fun lerpFloatArrayInto(
    start: FloatArray,
    stop: FloatArray,
    fraction: Float,
    result: FloatArray
) {
    require(start.size == stop.size && start.size == result.size)
    for (index in start.indices) {
        result[index] = lerpFloat(start[index], stop[index], fraction)
    }
}

private fun smoothStep01(value: Float): Float {
    val t = value.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

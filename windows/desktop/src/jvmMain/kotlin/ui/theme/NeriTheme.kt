package moe.ouom.neriplayer.desktop.ui.theme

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
 * File: moe.ouom.neriplayer.desktop.ui.theme/NeriTheme
 * 桌面版 NeriTheme：与 Android 版 moe.ouom.neriplayer.ui.theme.NeriTheme 保持一致的
 * materialkolor 动态取色 + 420ms 主题色过渡动画。
 */

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import com.materialkolor.PaletteStyle
import com.materialkolor.rememberDynamicColorScheme

private val NeriTypography = Typography()
private const val ThemeColorTransitionDurationMs = 420

fun parseSeedColor(seedColorHex: String): Color {
    val normalized = seedColorHex.removePrefix("#")
    val argb = normalized.toLongOrNull(16)?.let { 0xFF000000L or it } ?: 0xFF0061A4L
    return Color(argb.toInt())
}

fun paletteStyleFromName(name: String?): PaletteStyle = when (name?.lowercase()) {
    "neutral" -> PaletteStyle.Neutral
    "vibrant" -> PaletteStyle.Vibrant
    "expressive" -> PaletteStyle.Expressive
    "rainbow" -> PaletteStyle.Rainbow
    "fruitsalad" -> PaletteStyle.FruitSalad
    "monochrome" -> PaletteStyle.Monochrome
    "fidelity" -> PaletteStyle.Fidelity
    "content" -> PaletteStyle.Content
    else -> PaletteStyle.TonalSpot
}

@Composable
fun NeriTheme(
    followSystemDark: Boolean,
    forceDark: Boolean,
    seedColorHex: String,
    paletteStyle: PaletteStyle = PaletteStyle.TonalSpot,
    systemDark: Boolean? = null,
    content: @Composable () -> Unit
) {
    val actualSystemDark = systemDark ?: rememberWindowsSystemDarkTheme()

    val isDark = when {
        forceDark -> true
        followSystemDark -> actualSystemDark
        else -> false
    }

    val targetColorScheme: ColorScheme = rememberDynamicColorScheme(
        seedColor = parseSeedColor(seedColorHex),
        isDark = isDark,
        isAmoled = false,
        style = paletteStyle
    )
    val colorScheme = animateColorScheme(targetColorScheme)

    MaterialTheme(
        colorScheme = colorScheme,
        typography = NeriTypography,
        content = content
    )
}

@Composable
private fun animateColorScheme(target: ColorScheme): ColorScheme {
    return target.copy(
        primary = animateThemeColor(target.primary, "theme-primary"),
        onPrimary = animateThemeColor(target.onPrimary, "theme-on-primary"),
        primaryContainer = animateThemeColor(target.primaryContainer, "theme-primary-container"),
        onPrimaryContainer = animateThemeColor(target.onPrimaryContainer, "theme-on-primary-container"),
        inversePrimary = animateThemeColor(target.inversePrimary, "theme-inverse-primary"),
        secondary = animateThemeColor(target.secondary, "theme-secondary"),
        onSecondary = animateThemeColor(target.onSecondary, "theme-on-secondary"),
        secondaryContainer = animateThemeColor(target.secondaryContainer, "theme-secondary-container"),
        onSecondaryContainer = animateThemeColor(target.onSecondaryContainer, "theme-on-secondary-container"),
        tertiary = animateThemeColor(target.tertiary, "theme-tertiary"),
        onTertiary = animateThemeColor(target.onTertiary, "theme-on-tertiary"),
        tertiaryContainer = animateThemeColor(target.tertiaryContainer, "theme-tertiary-container"),
        onTertiaryContainer = animateThemeColor(target.onTertiaryContainer, "theme-on-tertiary-container"),
        background = animateThemeColor(target.background, "theme-background"),
        onBackground = animateThemeColor(target.onBackground, "theme-on-background"),
        surface = animateThemeColor(target.surface, "theme-surface"),
        onSurface = animateThemeColor(target.onSurface, "theme-on-surface"),
        surfaceVariant = animateThemeColor(target.surfaceVariant, "theme-surface-variant"),
        onSurfaceVariant = animateThemeColor(target.onSurfaceVariant, "theme-on-surface-variant"),
        surfaceTint = animateThemeColor(target.surfaceTint, "theme-surface-tint"),
        inverseSurface = animateThemeColor(target.inverseSurface, "theme-inverse-surface"),
        inverseOnSurface = animateThemeColor(target.inverseOnSurface, "theme-inverse-on-surface"),
        error = animateThemeColor(target.error, "theme-error"),
        onError = animateThemeColor(target.onError, "theme-on-error"),
        errorContainer = animateThemeColor(target.errorContainer, "theme-error-container"),
        onErrorContainer = animateThemeColor(target.onErrorContainer, "theme-on-error-container"),
        outline = animateThemeColor(target.outline, "theme-outline"),
        outlineVariant = animateThemeColor(target.outlineVariant, "theme-outline-variant"),
        scrim = animateThemeColor(target.scrim, "theme-scrim"),
        surfaceBright = animateThemeColor(target.surfaceBright, "theme-surface-bright"),
        surfaceDim = animateThemeColor(target.surfaceDim, "theme-surface-dim"),
        surfaceContainer = animateThemeColor(target.surfaceContainer, "theme-surface-container"),
        surfaceContainerHigh = animateThemeColor(target.surfaceContainerHigh, "theme-surface-container-high"),
        surfaceContainerHighest = animateThemeColor(target.surfaceContainerHighest, "theme-surface-container-highest"),
        surfaceContainerLow = animateThemeColor(target.surfaceContainerLow, "theme-surface-container-low"),
        surfaceContainerLowest = animateThemeColor(target.surfaceContainerLowest, "theme-surface-container-lowest")
    )
}

@Composable
private fun animateThemeColor(target: Color, label: String): Color {
    if (target == Color.Unspecified) return target
    val color by animateColorAsState(
        targetValue = target,
        animationSpec = tween(
            durationMillis = ThemeColorTransitionDurationMs,
            easing = FastOutSlowInEasing
        ),
        label = label
    )
    return color
}

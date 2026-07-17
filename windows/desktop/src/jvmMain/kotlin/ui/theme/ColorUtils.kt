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
 * File: moe.ouom.neriplayer.desktop.ui.theme/ColorUtils
 * androidx.core.graphics.ColorUtils 的桌面等价实现，供取色与 HyperBackground 使用。
 */

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object DesktopColorUtils {

    fun colorToHSL(color: Int, outHsl: FloatArray) {
        rgbToHSL(color shr 16 and 0xFF, color shr 8 and 0xFF, color and 0xFF, outHsl)
    }

    fun rgbToHSL(r: Int, g: Int, b: Int, outHsl: FloatArray) {
        val rf = r / 255f
        val gf = g / 255f
        val bf = b / 255f
        val maxC = max(rf, max(gf, bf))
        val minC = min(rf, min(gf, bf))
        val deltaMaxMin = maxC - minC

        var h: Float
        val s: Float
        val l = (maxC + minC) / 2f

        if (maxC == minC) {
            h = 0f
            s = 0f
        } else {
            h = when (maxC) {
                rf -> (gf - bf) / deltaMaxMin % 6f
                gf -> (bf - rf) / deltaMaxMin + 2f
                else -> (rf - gf) / deltaMaxMin + 4f
            }
            s = deltaMaxMin / (1f - abs(2f * l - 1f))
        }

        h = h * 60f % 360f
        if (h < 0f) h += 360f

        outHsl[0] = h.coerceIn(0f, 360f)
        outHsl[1] = s.coerceIn(0f, 1f)
        outHsl[2] = l.coerceIn(0f, 1f)
    }

    fun hslToColor(hsl: FloatArray): Int {
        val h = hsl[0]
        val s = hsl[1]
        val l = hsl[2]

        val c = (1f - abs(2f * l - 1f)) * s
        val m = l - 0.5f * c
        val x = c * (1f - abs(h / 60f % 2f - 1f))
        val hueSegment = (h / 60f).toInt()

        var r = 0
        var g = 0
        var b = 0
        when (hueSegment) {
            0 -> { r = ((c + m) * 255f).roundToInt(); g = ((x + m) * 255f).roundToInt(); b = (m * 255f).roundToInt() }
            1 -> { r = ((x + m) * 255f).roundToInt(); g = ((c + m) * 255f).roundToInt(); b = (m * 255f).roundToInt() }
            2 -> { r = (m * 255f).roundToInt(); g = ((c + m) * 255f).roundToInt(); b = ((x + m) * 255f).roundToInt() }
            3 -> { r = (m * 255f).roundToInt(); g = ((x + m) * 255f).roundToInt(); b = ((c + m) * 255f).roundToInt() }
            4 -> { r = ((x + m) * 255f).roundToInt(); g = (m * 255f).roundToInt(); b = ((c + m) * 255f).roundToInt() }
            5, 6 -> { r = ((c + m) * 255f).roundToInt(); g = (m * 255f).roundToInt(); b = ((x + m) * 255f).roundToInt() }
        }
        return 0xFF000000.toInt() or
            (r.coerceIn(0, 255) shl 16) or
            (g.coerceIn(0, 255) shl 8) or
            b.coerceIn(0, 255)
    }

    fun blendARGB(color1: Int, color2: Int, ratio: Float): Int {
        val inverseRatio = 1f - ratio
        val a = (color1 ushr 24) * inverseRatio + (color2 ushr 24) * ratio
        val r = (color1 shr 16 and 0xFF) * inverseRatio + (color2 shr 16 and 0xFF) * ratio
        val g = (color1 shr 8 and 0xFF) * inverseRatio + (color2 shr 8 and 0xFF) * ratio
        val b = (color1 and 0xFF) * inverseRatio + (color2 and 0xFF) * ratio
        return (a.toInt() shl 24) or (r.toInt() shl 16) or (g.toInt() shl 8) or b.toInt()
    }
}

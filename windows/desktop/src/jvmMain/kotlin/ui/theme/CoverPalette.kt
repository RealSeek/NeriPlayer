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
 * File: moe.ouom.neriplayer.desktop.ui.theme/CoverPalette
 * androidx.palette.graphics.Palette 的桌面等价实现：
 * median-cut 颜色量化 + Vibrant/Muted 系 swatch 目标匹配，
 * 供封面动态取色（主题种子色、HyperBackground 调色板）使用。
 */

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import java.util.PriorityQueue

data class PaletteSwatch(val rgb: Int, val population: Int)

class CoverPalette internal constructor(private val swatches: List<PaletteSwatch>) {

    val dominantSwatch: PaletteSwatch? = swatches.maxByOrNull { it.population }

    val vibrantSwatch: PaletteSwatch? = selectSwatch(TARGET_NORMAL_LUMA, 0.3f, 0.7f, TARGET_VIBRANT_SATURATION, 0.35f, 1f)
    val lightVibrantSwatch: PaletteSwatch? = selectSwatch(TARGET_LIGHT_LUMA, 0.55f, 1f, TARGET_VIBRANT_SATURATION, 0.35f, 1f)
    val darkVibrantSwatch: PaletteSwatch? = selectSwatch(TARGET_DARK_LUMA, 0f, 0.45f, TARGET_VIBRANT_SATURATION, 0.35f, 1f)
    val mutedSwatch: PaletteSwatch? = selectSwatch(TARGET_NORMAL_LUMA, 0.3f, 0.7f, TARGET_MUTED_SATURATION, 0f, 0.4f)
    val lightMutedSwatch: PaletteSwatch? = selectSwatch(TARGET_LIGHT_LUMA, 0.55f, 1f, TARGET_MUTED_SATURATION, 0f, 0.4f)
    val darkMutedSwatch: PaletteSwatch? = selectSwatch(TARGET_DARK_LUMA, 0f, 0.45f, TARGET_MUTED_SATURATION, 0f, 0.4f)

    fun getVibrantColor(fallback: Int): Int = vibrantSwatch?.rgb ?: fallback
    fun getMutedColor(fallback: Int): Int = mutedSwatch?.rgb ?: fallback
    fun getDominantColor(fallback: Int): Int = dominantSwatch?.rgb ?: fallback

    private fun selectSwatch(
        targetLuma: Float,
        minLuma: Float,
        maxLuma: Float,
        targetSaturation: Float,
        minSaturation: Float,
        maxSaturation: Float
    ): PaletteSwatch? {
        val maxPopulation = swatches.maxOfOrNull { it.population } ?: return null
        var best: PaletteSwatch? = null
        var bestScore = 0f
        val hsl = FloatArray(3)
        for (swatch in swatches) {
            DesktopColorUtils.colorToHSL(swatch.rgb, hsl)
            val sat = hsl[1]
            val luma = hsl[2]
            if (sat !in minSaturation..maxSaturation || luma !in minLuma..maxLuma) continue

            val saturationScore = (1f - kotlin.math.abs(sat - targetSaturation)) * WEIGHT_SATURATION
            val lumaScore = (1f - kotlin.math.abs(luma - targetLuma)) * WEIGHT_LUMA
            val populationScore = (swatch.population.toFloat() / maxPopulation) * WEIGHT_POPULATION
            val score = saturationScore + lumaScore + populationScore
            if (best == null || score > bestScore) {
                best = swatch
                bestScore = score
            }
        }
        return best
    }

    companion object {
        private const val TARGET_DARK_LUMA = 0.26f
        private const val TARGET_NORMAL_LUMA = 0.5f
        private const val TARGET_LIGHT_LUMA = 0.74f
        private const val TARGET_MUTED_SATURATION = 0.3f
        private const val TARGET_VIBRANT_SATURATION = 1f
        private const val WEIGHT_SATURATION = 0.24f
        private const val WEIGHT_LUMA = 0.52f
        private const val WEIGHT_POPULATION = 0.24f
    }
}

/**
 * 从 ImageBitmap 提取调色板。
 * 与 androidx Palette.from(bmp).clearFilters().maximumColorCount(maxColors) 行为对齐。
 */
fun extractCoverPalette(bitmap: ImageBitmap, maxColors: Int = 16): CoverPalette {
    val pixelMap = bitmap.toPixelMap()
    val width = pixelMap.width
    val height = pixelMap.height
    // 下采样：控制参与量化的像素数量，与 Android 侧 320px 解码尺寸的量级一致
    val step = maxOf(1, (width * height) / MAX_SAMPLED_PIXELS)

    // RGB555 直方图
    val histogram = HashMap<Int, Int>(4096)
    var index = 0
    for (y in 0 until height) {
        for (x in 0 until width) {
            if (index++ % step != 0) continue
            val color = pixelMap[x, y]
            if (color.alpha < 0.5f) continue
            val quantized = quantize555(
                (color.red * 255f).toInt(),
                (color.green * 255f).toInt(),
                (color.blue * 255f).toInt()
            )
            histogram[quantized] = (histogram[quantized] ?: 0) + 1
        }
    }
    if (histogram.isEmpty()) return CoverPalette(emptyList())

    val distinctColors = histogram.keys.toIntArray()
    if (distinctColors.size <= maxColors) {
        return CoverPalette(
            distinctColors.map { PaletteSwatch(approx555ToRgb888(it), histogram[it] ?: 0) }
        )
    }

    // median-cut：按最长色轴分裂 VBox，直至达到 maxColors
    val queue = PriorityQueue<Vbox>(maxColors) { a, b -> b.volume() - a.volume() }
    queue.offer(Vbox(distinctColors, 0, distinctColors.lastIndex, histogram))
    while (queue.size < maxColors) {
        val vbox = queue.poll() ?: break
        if (!vbox.canSplit()) {
            queue.offer(vbox)
            break
        }
        queue.offer(vbox.splitBox())
        queue.offer(vbox)
    }
    return CoverPalette(queue.map { it.averageSwatch() })
}

private const val MAX_SAMPLED_PIXELS = 24_000
private const val QUANTIZE_WORD_WIDTH = 5
private const val QUANTIZE_WORD_MASK = (1 shl QUANTIZE_WORD_WIDTH) - 1

private fun quantize555(r: Int, g: Int, b: Int): Int {
    val qr = r shr (8 - QUANTIZE_WORD_WIDTH)
    val qg = g shr (8 - QUANTIZE_WORD_WIDTH)
    val qb = b shr (8 - QUANTIZE_WORD_WIDTH)
    return (qr shl (QUANTIZE_WORD_WIDTH * 2)) or (qg shl QUANTIZE_WORD_WIDTH) or qb
}

private fun quantized555Component(color: Int, component: Int): Int = when (component) {
    0 -> color shr (QUANTIZE_WORD_WIDTH * 2) and QUANTIZE_WORD_MASK
    1 -> color shr QUANTIZE_WORD_WIDTH and QUANTIZE_WORD_MASK
    else -> color and QUANTIZE_WORD_MASK
}

private fun approx555ToRgb888(color: Int): Int {
    val r = expand555(quantized555Component(color, 0))
    val g = expand555(quantized555Component(color, 1))
    val b = expand555(quantized555Component(color, 2))
    return 0xFF000000.toInt() or (r shl 16) or (g shl 8) or b
}

private fun expand555(value: Int): Int =
    (value shl (8 - QUANTIZE_WORD_WIDTH)) or (value shr (2 * QUANTIZE_WORD_WIDTH - 8))

private class Vbox(
    private val colors: IntArray,
    private val lowerIndex: Int,
    private var upperIndex: Int,
    private val histogram: Map<Int, Int>
) {
    private var minR = 0; private var maxR = 0
    private var minG = 0; private var maxG = 0
    private var minB = 0; private var maxB = 0
    private var population = 0

    init {
        fitBox()
    }

    fun volume(): Int = (maxR - minR + 1) * (maxG - minG + 1) * (maxB - minB + 1)

    fun canSplit(): Boolean = upperIndex - lowerIndex + 1 > 1

    private fun fitBox() {
        minR = Int.MAX_VALUE; minG = Int.MAX_VALUE; minB = Int.MAX_VALUE
        maxR = Int.MIN_VALUE; maxG = Int.MIN_VALUE; maxB = Int.MIN_VALUE
        population = 0
        for (i in lowerIndex..upperIndex) {
            val color = colors[i]
            population += histogram[color] ?: 0
            val r = quantized555Component(color, 0)
            val g = quantized555Component(color, 1)
            val b = quantized555Component(color, 2)
            if (r > maxR) maxR = r
            if (r < minR) minR = r
            if (g > maxG) maxG = g
            if (g < minG) minG = g
            if (b > maxB) maxB = b
            if (b < minB) minB = b
        }
    }

    fun splitBox(): Vbox {
        check(canSplit())
        val splitPoint = findSplitPoint()
        val newBox = Vbox(colors, splitPoint + 1, upperIndex, histogram)
        upperIndex = splitPoint
        fitBox()
        return newBox
    }

    private fun findSplitPoint(): Int {
        val lengthR = maxR - minR
        val lengthG = maxG - minG
        val lengthB = maxB - minB
        val longestComponent = when {
            lengthR >= lengthG && lengthR >= lengthB -> 0
            lengthG >= lengthR && lengthG >= lengthB -> 1
            else -> 2
        }
        val segment = colors.copyOfRange(lowerIndex, upperIndex + 1)
        segment.sortedBy { quantized555Component(it, longestComponent) }
            .forEachIndexed { i, value -> colors[lowerIndex + i] = value }

        val midPopulation = population / 2
        var accumulated = 0
        for (i in lowerIndex..upperIndex) {
            accumulated += histogram[colors[i]] ?: 0
            if (accumulated >= midPopulation) {
                return minOf(upperIndex - 1, i)
            }
        }
        return lowerIndex
    }

    fun averageSwatch(): PaletteSwatch {
        var sumR = 0L; var sumG = 0L; var sumB = 0L
        var totalPopulation = 0L
        for (i in lowerIndex..upperIndex) {
            val color = colors[i]
            val colorPopulation = (histogram[color] ?: 0).toLong()
            totalPopulation += colorPopulation
            sumR += colorPopulation * quantized555Component(color, 0)
            sumG += colorPopulation * quantized555Component(color, 1)
            sumB += colorPopulation * quantized555Component(color, 2)
        }
        if (totalPopulation == 0L) {
            return PaletteSwatch(approx555ToRgb888(colors[lowerIndex]), 0)
        }
        val avgR = (sumR / totalPopulation.toFloat()).toInt().coerceIn(0, QUANTIZE_WORD_MASK)
        val avgG = (sumG / totalPopulation.toFloat()).toInt().coerceIn(0, QUANTIZE_WORD_MASK)
        val avgB = (sumB / totalPopulation.toFloat()).toInt().coerceIn(0, QUANTIZE_WORD_MASK)
        val rgb = 0xFF000000.toInt() or
            (expand555(avgR) shl 16) or
            (expand555(avgG) shl 8) or
            expand555(avgB)
        return PaletteSwatch(rgb, totalPopulation.toInt())
    }
}

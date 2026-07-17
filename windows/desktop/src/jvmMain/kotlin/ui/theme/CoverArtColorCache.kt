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
 * File: moe.ouom.neriplayer.desktop.ui.theme/CoverArtColorCache
 * 与 Android 版 moe.ouom.neriplayer.util.media.CoverArtColorCache 相同的
 * 封面主色提取逻辑：Vibrant → Muted → Dominant 优先级取 seed。
 */

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.desktop.ui.component.CoverImageLoader

data class CoverArtColorSample(
    val seedHex: String,
    val baseColorArgb: Int,
    val palette: CoverPalette
)

object CoverArtColorCache {
    private const val CACHE_SIZE = 64
    private val cache = object : LinkedHashMap<String, CoverArtColorSample>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CoverArtColorSample>?): Boolean =
            size > CACHE_SIZE
    }
    private val cacheLock = Any()
    private val inFlightLoads = mutableMapOf<String, CompletableDeferred<CoverArtColorSample?>>()

    fun peek(coverUrl: String?): CoverArtColorSample? {
        if (coverUrl.isNullOrBlank()) return null
        return synchronized(cacheLock) { cache[coverUrl] }
    }

    suspend fun getOrLoad(coverUrl: String?): CoverArtColorSample? {
        val normalized = coverUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        peek(normalized)?.let { return it }

        var pendingLoad: CompletableDeferred<CoverArtColorSample?>?
        var ownsLoad = false
        synchronized(cacheLock) {
            cache[normalized]?.let { return it }
            pendingLoad = inFlightLoads[normalized]
            if (pendingLoad == null) {
                pendingLoad = CompletableDeferred()
                inFlightLoads[normalized] = pendingLoad!!
                ownsLoad = true
            }
        }
        val deferred = pendingLoad ?: return null
        if (!ownsLoad) return deferred.await()

        val sample = runCatching { loadSample(normalized) }.getOrNull()
        synchronized(cacheLock) {
            if (sample != null) cache[normalized] = sample
            inFlightLoads.remove(normalized)
        }
        deferred.complete(sample)
        return sample
    }

    private suspend fun loadSample(coverUrl: String): CoverArtColorSample? {
        val bitmap = withContext(Dispatchers.IO) { CoverImageLoader.load(coverUrl) } ?: return null
        return withContext(Dispatchers.Default) { extract(bitmap) }
    }

    private fun extract(bitmap: ImageBitmap): CoverArtColorSample {
        val palette = extractCoverPalette(bitmap, maxColors = 16)
        val baseColor = palette.getVibrantColor(
            palette.getMutedColor(
                palette.getDominantColor(0xFF808080.toInt())
            )
        )
        val r = (baseColor shr 16) and 0xFF
        val g = (baseColor shr 8) and 0xFF
        val b = baseColor and 0xFF
        return CoverArtColorSample(
            seedHex = String.format("%02X%02X%02X", r, g, b),
            baseColorArgb = baseColor,
            palette = palette
        )
    }
}

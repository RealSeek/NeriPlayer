package model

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
 */

import kotlinx.serialization.Serializable

@Serializable
data class SongItem(
    val id: Long,
    val name: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val durationMs: Long,
    val coverUrl: String?,
    val mediaUri: String? = null,
    val matchedLyric: String? = null,
    val matchedTranslatedLyric: String? = null,
    val matchedRomanizedLyric: String? = null,
    val matchedLyricSource: MusicPlatform? = null,
    val matchedSongId: String? = null,
    val userLyricOffsetMs: Long = 0L,
    val customCoverUrl: String? = null,
    val customName: String? = null,
    val customArtist: String? = null,
    val originalName: String? = null,
    val originalArtist: String? = null,
    val originalCoverUrl: String? = null,
    val originalLyric: String? = null,
    val originalTranslatedLyric: String? = null,
    val originalRomanizedLyric: String? = null,
    val localFileName: String? = null,
    val localFilePath: String? = null,
    val channelId: String? = null,
    val audioId: String? = null,
    val subAudioId: String? = null,
    val playlistContextId: String? = null,
    val sourceStableKey: String? = null,
    val streamUrl: String? = null,
    val streamMimeType: String? = null,
    val streamExpiresAt: Long? = null,
    val neteaseArtists: List<NeteaseArtistSummary>? = emptyList(),
    val addedAt: Long = 0L,
    val syncMembershipTokens: List<SyncCausalToken>? = emptyList()
)

fun SongItem.displayCoverUrl(): String? = customCoverUrl ?: coverUrl
fun SongItem.displayName(): String = customName ?: name
fun SongItem.displayArtist(): String = customArtist ?: artist

fun SongItem.withoutEphemeralStream(): SongItem {
    val hasRemoteStream = streamUrl?.startsWith("http", ignoreCase = true) == true ||
        sourceStableKey?.substringBefore(':') in setOf("netease", "bilibili", "youtube")
    if (!hasRemoteStream) return this
    return copy(
        mediaUri = mediaUri?.takeUnless { it.startsWith("http", ignoreCase = true) },
        streamUrl = null,
        streamExpiresAt = null
    )
}

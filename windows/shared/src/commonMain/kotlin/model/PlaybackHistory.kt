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
data class PlayedEntry(
    val id: Long,
    val name: String,
    val artist: String,
    val album: String,
    val albumId: Long = 0L,
    val durationMs: Long,
    val coverUrl: String?,
    val mediaUri: String? = null,
    val matchedLyric: String? = null,
    val matchedTranslatedLyric: String? = null,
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
    val playedAt: Long,
    val eventId: String? = null,
    val eventDeviceId: String? = null
)

fun SongItem.toPlayedEntry(now: Long, eventId: String? = null, eventDeviceId: String? = null): PlayedEntry {
    return PlayedEntry(
        id = id,
        name = name,
        artist = artist,
        album = album,
        albumId = albumId,
        durationMs = durationMs,
        coverUrl = coverUrl,
        mediaUri = mediaUri,
        matchedLyric = matchedLyric,
        matchedTranslatedLyric = matchedTranslatedLyric,
        matchedLyricSource = matchedLyricSource,
        matchedSongId = matchedSongId,
        userLyricOffsetMs = userLyricOffsetMs,
        customCoverUrl = customCoverUrl,
        customName = customName,
        customArtist = customArtist,
        originalName = originalName,
        originalArtist = originalArtist,
        originalCoverUrl = originalCoverUrl,
        originalLyric = originalLyric,
        originalTranslatedLyric = originalTranslatedLyric,
        localFileName = localFileName,
        localFilePath = localFilePath,
        channelId = channelId,
        audioId = audioId,
        subAudioId = subAudioId,
        playlistContextId = playlistContextId,
        sourceStableKey = sourceStableKey,
        streamUrl = streamUrl,
        streamMimeType = streamMimeType,
        streamExpiresAt = streamExpiresAt,
        neteaseArtists = neteaseArtists,
        playedAt = now,
        eventId = eventId,
        eventDeviceId = eventDeviceId
    )
}

fun PlayedEntry.toSongItem(): SongItem {
    return SongItem(
        id = id,
        name = name,
        artist = artist,
        albumId = albumId,
        album = album,
        durationMs = durationMs,
        coverUrl = coverUrl,
        mediaUri = localFilePath ?: mediaUri,
        matchedLyric = matchedLyric,
        matchedTranslatedLyric = matchedTranslatedLyric,
        matchedLyricSource = matchedLyricSource,
        matchedSongId = matchedSongId,
        userLyricOffsetMs = userLyricOffsetMs,
        customCoverUrl = customCoverUrl,
        customName = customName,
        customArtist = customArtist,
        originalName = originalName,
        originalArtist = originalArtist,
        originalCoverUrl = originalCoverUrl,
        originalLyric = originalLyric,
        originalTranslatedLyric = originalTranslatedLyric,
        localFileName = localFileName,
        localFilePath = localFilePath,
        channelId = channelId,
        audioId = audioId,
        subAudioId = subAudioId,
        playlistContextId = playlistContextId,
        sourceStableKey = sourceStableKey,
        streamUrl = streamUrl,
        streamMimeType = streamMimeType,
        streamExpiresAt = streamExpiresAt,
        neteaseArtists = neteaseArtists
    )
}

fun PlayedEntry.identityKey(): SongIdentity {
    return SongIdentity(id, album, localFilePath ?: mediaUri)
}

fun PlayedEntry.withoutEphemeralStream(): PlayedEntry {
    val hasRemoteStream = streamUrl?.startsWith("http", ignoreCase = true) == true ||
        sourceStableKey?.substringBefore(':') in setOf("netease", "bilibili", "youtube")
    if (!hasRemoteStream) return this
    return copy(
        mediaUri = mediaUri?.takeUnless { it.startsWith("http", ignoreCase = true) },
        streamUrl = null,
        streamExpiresAt = null
    )
}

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
data class Playlist(
    val id: Long,
    val name: String,
    val songs: List<SongItem> = emptyList(),
    val modifiedAt: Long,
    val customCoverUrl: String? = null,
    val songOrderVersion: Int = DISPLAY_ORDER_SONG_ORDER_VERSION
)

const val FAVORITES_PLAYLIST_ID = -1001L

fun Playlist.containsSong(song: SongItem): Boolean = songs.any {
    it.playlistIdentityKey() == song.playlistIdentityKey()
}

fun Playlist.addSong(song: SongItem, now: Long): Playlist = copy(
    songs = listOf(song) + songs.filter { it.playlistIdentityKey() != song.playlistIdentityKey() },
    modifiedAt = now
)

fun Playlist.removeSong(song: SongItem, now: Long): Playlist = copy(
    songs = songs.filter { it.playlistIdentityKey() != song.playlistIdentityKey() },
    modifiedAt = now
)

fun SongItem.playlistIdentityKey(): String = sourceStableKey?.takeIf { it.isNotBlank() }
    ?: localFilePath?.takeIf { it.isNotBlank() }?.let { "local:${it.lowercase()}" }
    ?: "song:$id:$albumId"

const val LEGACY_SONG_ORDER_VERSION = 0
const val DISPLAY_ORDER_SONG_ORDER_VERSION = 1

fun Playlist.displayCoverUrl(): String? {
    return customCoverUrl ?: songs.firstNotNullOfOrNull { song ->
        song.displayCoverUrl()?.takeIf { it.isNotBlank() }
    }
}

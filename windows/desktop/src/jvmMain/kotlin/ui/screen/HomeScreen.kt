package moe.ouom.neriplayer.desktop.ui.screen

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
 * File: moe.ouom.neriplayer.desktop.ui.screen/HomeScreen
 * 桌面版首页：布局参考官方 PC 版（Hero 歌单卡 + 最近播放 + 全部播放列表），
 * 卡片圆角、排版规范复刻 Android 版 HomeScreen 组件（ContinueCard/PlaylistCard/SectionHeader）。
 */

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import model.PlayedEntry
import model.Playlist
import model.toSongItem
import moe.ouom.neriplayer.desktop.ui.component.RemoteCoverImage

@Composable
fun HomeScreen(
    playlists: List<Playlist>,
    history: List<PlayedEntry>,
    onPlayPlaylist: (playlistId: Long, index: Int) -> Unit,
    onPlayHistory: (PlayedEntry) -> Unit,
    onOpenPlaylists: () -> Unit,
    modifier: Modifier = Modifier
) {
    val heroPlaylist = playlists.firstOrNull { it.songs.isNotEmpty() }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item(key = "home-title") {
            Text(
                text = "首页",
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)
            )
        }

        if (heroPlaylist != null) {
            item(key = "home-hero") {
                HeroPlaylistCard(
                    playlist = heroPlaylist,
                    onPlayAll = { onPlayPlaylist(heroPlaylist.id, 0) }
                )
            }
        }

        if (history.isNotEmpty()) {
            item(key = "home-continue-header") {
                SectionHeader(icon = Icons.Outlined.History, title = "最近播放")
            }
            item(key = "home-continue-row") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(
                        count = history.size.coerceAtMost(12),
                        key = { index -> "history-$index-${history[index].playedAt}" }
                    ) { index ->
                        val entry = history[index]
                        ContinueCard(entry = entry, onClick = { onPlayHistory(entry) })
                    }
                }
            }
        }

        item(key = "home-playlists-header") {
            SectionHeader(icon = Icons.AutoMirrored.Outlined.PlaylistPlay, title = "全部播放列表")
        }

        if (playlists.isEmpty()) {
            item(key = "home-playlists-empty") {
                Text(
                    text = "还没有播放列表，去媒体库创建一个吧",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            }
        } else {
            items(
                count = playlists.size,
                key = { index -> "playlist-${playlists[index].id}" }
            ) { index ->
                val playlist = playlists[index]
                PlaylistRow(
                    playlist = playlist,
                    onClick = onOpenPlaylists,
                    onPlay = { onPlayPlaylist(playlist.id, 0) }
                )
            }
        }
    }
}

/** 官方 PC 版首页顶部的大幅歌单卡片 */
@Composable
private fun HeroPlaylistCard(
    playlist: Playlist,
    onPlayAll: () -> Unit
) {
    val coverUrl = playlist.songs.firstOrNull()?.let { it.customCoverUrl ?: it.coverUrl }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(220.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable { onPlayAll() }
    ) {
        if (coverUrl != null) {
            RemoteCoverImage(
                coverUrl = coverUrl,
                contentDescription = playlist.name,
                modifier = Modifier.fillMaxSize(),
                shape = RoundedCornerShape(24.dp),
                placeholderSize = 56.dp
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.62f),
                            Color.Black.copy(alpha = 0.18f),
                            Color.Transparent
                        )
                    )
                )
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(24.dp)
        ) {
            Text(
                text = playlist.name,
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${playlist.songs.size} 首歌曲",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.8f)
            )
        }
        FilledIconButton(
            onClick = onPlayAll,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp)
                .size(56.dp),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            )
        ) {
            Icon(
                imageVector = Icons.Outlined.PlayArrow,
                contentDescription = "播放全部",
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

/** Android 版 HomeScreen SectionHeader 复刻：icon + titleLarge SemiBold */
@Composable
private fun SectionHeader(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

/** Android 版 HomeScreen ContinueCard 复刻：110dp 宽、16dp 圆角封面卡 */
@Composable
private fun ContinueCard(
    entry: PlayedEntry,
    onClick: () -> Unit
) {
    val song = entry.toSongItem()
    val coverUrl = song.customCoverUrl ?: song.coverUrl
    Column(
        modifier = Modifier
            .width(110.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(4.dp)
    ) {
        RemoteCoverImage(
            coverUrl = coverUrl,
            contentDescription = song.name,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
            shape = RoundedCornerShape(16.dp),
            placeholderSize = 32.dp
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = song.customName ?: song.name,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = song.customArtist ?: song.artist,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** 官方 PC 版首页的播放列表行：56dp 封面 + 名称 + 数量 + 播放按钮 */
@Composable
private fun PlaylistRow(
    playlist: Playlist,
    onClick: () -> Unit,
    onPlay: () -> Unit
) {
    val coverUrl = playlist.songs.firstOrNull()?.let { it.customCoverUrl ?: it.coverUrl }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 8.dp)
    ) {
        if (coverUrl != null) {
            RemoteCoverImage(
                coverUrl = coverUrl,
                contentDescription = playlist.name,
                modifier = Modifier.size(56.dp),
                shape = RoundedCornerShape(10.dp),
                placeholderSize = 28.dp
            )
        } else {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .background(
                        MaterialTheme.colorScheme.primaryContainer,
                        RoundedCornerShape(10.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.MusicNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = playlist.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${playlist.songs.size} 首",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        IconButton(onClick = onPlay, enabled = playlist.songs.isNotEmpty()) {
            Icon(
                imageVector = Icons.Outlined.PlayArrow,
                contentDescription = "播放",
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}

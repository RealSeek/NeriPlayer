package moe.ouom.neriplayer.desktop.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import model.Playlist
import model.SongItem
import moe.ouom.neriplayer.desktop.ui.component.RemoteCoverImage
import player.DesktopPlayerManager

internal data class RemoteCollectionEntry(
    val key: String,
    val title: String,
    val subtitle: String,
    val coverUrl: String?,
    val itemCount: Int?
)

internal fun replaceResolvedQueueItem(
    songs: List<SongItem>,
    index: Int,
    resolvedSong: SongItem
): List<SongItem> {
    require(index in songs.indices) { "播放索引超出队列范围" }
    return songs.toMutableList().apply { this[index] = resolvedSong }
}

@Composable
internal fun RemoteCollectionList(
    entries: List<RemoteCollectionEntry>,
    busy: Boolean,
    errorMessage: String?,
    emptyMessage: String,
    onRefresh: () -> Unit,
    onOpen: (RemoteCollectionEntry) -> Unit,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!actionLabel.isNullOrBlank() && onAction != null) {
                TextButton(onClick = onAction) { Text(actionLabel) }
                Spacer(Modifier.weight(1f))
            }
            IconButton(onClick = onRefresh, enabled = !busy) {
                Icon(Icons.Default.Refresh, contentDescription = "刷新")
            }
        }
        if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        errorMessage?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
        if (!busy && entries.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(emptyMessage, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(entries, key = RemoteCollectionEntry::key) { entry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpen(entry) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RemoteCoverImage(
                            coverUrl = entry.coverUrl,
                            contentDescription = "${entry.title}封面",
                            modifier = Modifier.size(64.dp),
                            placeholderSize = 30.dp
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                entry.title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = FontWeight.Medium
                            )
                            val metadata = buildList {
                                entry.subtitle.takeIf(String::isNotBlank)?.let(::add)
                                entry.itemCount?.takeIf { it > 0 }?.let { add("$it 首") }
                            }.joinToString(" · ")
                            if (metadata.isNotBlank()) {
                                Text(
                                    metadata,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "打开")
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun RemoteCollectionDetail(
    title: String,
    subtitle: String,
    coverUrl: String?,
    songs: List<SongItem>,
    busy: Boolean,
    errorMessage: String?,
    playerManager: DesktopPlayerManager,
    playerReady: Boolean,
    playlists: List<Playlist>,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onFavoriteSong: suspend (SongItem) -> Unit,
    onAddSongToPlaylist: suspend (Long, SongItem) -> Unit,
    onDownloadSong: suspend (SongItem) -> Result<Unit>,
    resolveForDownload: suspend (SongItem) -> Result<SongItem>,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var pendingPlaylistSong by remember { mutableStateOf<SongItem?>(null) }
    var workingKey by remember { mutableStateOf<String?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }

    Column(modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            RemoteCoverImage(
                coverUrl = coverUrl,
                contentDescription = "$title 封面",
                modifier = Modifier.size(72.dp),
                placeholderSize = 34.dp
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        subtitle,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    "${songs.size} 首",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = { playerManager.playQueue(songs) },
                enabled = playerReady && songs.isNotEmpty()
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = "播放全部")
            }
            IconButton(
                onClick = {
                    actionError = null
                    onRefresh()
                },
                enabled = !busy
            ) {
                Icon(Icons.Default.Refresh, contentDescription = "刷新")
            }
        }

        if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        (actionError ?: errorMessage)?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }

        if (!busy && songs.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("歌单中没有可播放歌曲", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                itemsIndexed(
                    songs,
                    key = { index, song -> remoteCollectionItemKey(song, index) }
                ) { index, song ->
                    val key = song.sourceStableKey ?: "${song.channelId}:${song.id}"
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(
                                enabled = playerReady && workingKey == null,
                                onClick = { playerManager.playQueue(songs, index) },
                                onDoubleClick = { playerManager.playQueue(songs, index) }
                            )
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RemoteCoverImage(
                            coverUrl = song.coverUrl,
                            contentDescription = "${song.name}封面",
                            modifier = Modifier.size(48.dp),
                            placeholderSize = 26.dp
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(song.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                song.artist,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { pendingPlaylistSong = song },
                            enabled = workingKey == null,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Default.PlaylistAdd, contentDescription = "加入歌单")
                        }
                        IconButton(
                            onClick = {
                                scope.launch {
                                    workingKey = key
                                    actionError = null
                                    runCatching { onFavoriteSong(song) }
                                        .onFailure { actionError = it.message ?: "收藏失败" }
                                    workingKey = null
                                }
                            },
                            enabled = workingKey == null,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Default.FavoriteBorder, contentDescription = "收藏")
                        }
                        IconButton(
                            onClick = {
                                scope.launch {
                                    workingKey = key
                                    actionError = null
                                    resolveForDownload(song)
                                        .fold(
                                            onSuccess = { resolved ->
                                                onDownloadSong(resolved)
                                                    .onFailure { actionError = it.message ?: "下载失败" }
                                            },
                                            onFailure = { actionError = it.message ?: "歌曲解析失败" }
                                        )
                                    workingKey = null
                                }
                            },
                            enabled = workingKey == null,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Default.Download, contentDescription = "下载")
                        }
                        if (workingKey == key) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                        } else {
                            IconButton(
                                onClick = { playerManager.playQueue(songs, index) },
                                enabled = playerReady,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = "播放")
                            }
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }

    pendingPlaylistSong?.let { song ->
        PlaylistPickerDialog(
            playlists = playlists,
            onDismiss = { pendingPlaylistSong = null },
            onSelect = { playlist ->
                scope.launch {
                    actionError = null
                    runCatching { onAddSongToPlaylist(playlist.id, song) }
                        .onSuccess { pendingPlaylistSong = null }
                        .onFailure { actionError = it.message ?: "加入歌单失败" }
                }
            }
        )
    }
}

internal fun remoteCollectionItemKey(song: SongItem, index: Int): String =
    "${song.sourceStableKey ?: "${song.channelId}:${song.id}"}:$index"

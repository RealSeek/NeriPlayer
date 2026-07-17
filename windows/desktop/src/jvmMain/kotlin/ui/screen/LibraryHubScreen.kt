package moe.ouom.neriplayer.desktop.ui.screen

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.desktop.download.DownloadStatus
import moe.ouom.neriplayer.desktop.download.DownloadTask
import moe.ouom.neriplayer.desktop.ui.component.RemoteCoverImage
import model.FAVORITES_PLAYLIST_ID
import model.PlaybackStats
import model.PlayedEntry
import model.Playlist
import model.SongItem
import model.displayCoverUrl
import model.playlistIdentityKey
import java.io.File

@Composable
fun LibraryHubScreen(
    localSongs: List<SongItem>,
    playlists: List<Playlist>,
    history: List<PlayedEntry>,
    playbackStats: PlaybackStats,
    downloadedSongs: List<SongItem>,
    downloadTasks: List<DownloadTask>,
    playerReady: Boolean,
    onFilesSelected: (List<File>) -> Unit,
    onPlayLocal: (Int) -> Unit,
    onPlayAllLocal: () -> Unit,
    onToggleFavorite: (SongItem) -> Unit,
    onPlayPlaylist: (Long, Int) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onRenamePlaylist: (Long, String) -> Unit,
    onDeletePlaylist: (Long) -> Unit,
    onAddSongToPlaylist: (Long, SongItem) -> Unit,
    onRemoveSongFromPlaylist: (Long, SongItem) -> Unit,
    onPlayHistory: (PlayedEntry) -> Unit,
    onRemoveHistory: (PlayedEntry) -> Unit,
    onClearHistory: () -> Unit,
    onPlayStatsSong: (SongItem) -> Unit,
    onPlayDownloaded: (SongItem) -> Unit,
    onCancelDownload: (String) -> Unit,
    onRetryDownload: (String) -> Unit,
    onDeleteDownload: (String) -> Unit,
    onDeleteDownloadedSong: (SongItem) -> Unit,
    platformTabs: List<Pair<String, @Composable () -> Unit>> = emptyList(),
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableStateOf(0) }
    val favorites = playlists.firstOrNull { it.id == FAVORITES_PLAYLIST_ID }
        ?: Playlist(FAVORITES_PLAYLIST_ID, "我喜欢的音乐", modifiedAt = 0L)

    // 与 Android 版一致：本地/收藏在前，登录平台居中，管理类殿后
    val localTabs = listOf("本地", "收藏", "歌单")
    val trailingTabs = listOf("历史", "统计", "下载")
    val tabTitles = localTabs + platformTabs.map { it.first } + trailingTabs
    val platformStart = localTabs.size
    val trailingStart = platformStart + platformTabs.size

    Column(modifier = modifier.fillMaxSize()) {
        ScrollableTabRow(selectedTabIndex = selectedTab, edgePadding = 16.dp) {
            tabTitles.forEachIndexed { index, title ->
                Tab(selected = selectedTab == index, onClick = { selectedTab = index }, text = { Text(title) })
            }
        }
        when {
            selectedTab == 0 -> LocalLibraryScreen(
                songs = localSongs,
                playerReady = playerReady,
                onFilesSelected = onFilesSelected,
                onPlayAll = onPlayAllLocal,
                onPlaySong = onPlayLocal,
                onFavorite = onToggleFavorite
            )

            selectedTab == 1 -> ManagedSongList(
                title = "我喜欢的音乐",
                subtitle = "${favorites.songs.size} 首歌曲",
                songs = favorites.songs,
                onPlay = { onPlayPlaylist(FAVORITES_PLAYLIST_ID, it) },
                onRemove = { onRemoveSongFromPlaylist(FAVORITES_PLAYLIST_ID, it) },
                emptyText = "还没有收藏歌曲"
            )

            selectedTab == 2 -> PlaylistsScreen(
                playlists = playlists.filterNot { it.id == FAVORITES_PLAYLIST_ID },
                candidates = (localSongs + favorites.songs).distinctBy(SongItem::playlistIdentityKey),
                onPlay = onPlayPlaylist,
                onCreate = onCreatePlaylist,
                onRename = onRenamePlaylist,
                onDelete = onDeletePlaylist,
                onAddSong = onAddSongToPlaylist,
                onRemoveSong = onRemoveSongFromPlaylist
            )

            selectedTab in platformStart until trailingStart ->
                platformTabs[selectedTab - platformStart].second()

            selectedTab == trailingStart -> HistoryList(history, onPlayHistory, onRemoveHistory, onClearHistory)
            selectedTab == trailingStart + 1 -> PlaybackStatsScreen(playbackStats, onPlayStatsSong)
            else -> DownloadsScreen(
                tasks = downloadTasks,
                downloadedSongs = downloadedSongs,
                onPlay = onPlayDownloaded,
                onCancel = onCancelDownload,
                onRetry = onRetryDownload,
                onDeleteTask = onDeleteDownload,
                onDeleteDownloadedSong = onDeleteDownloadedSong
            )
        }
    }
}

@Composable
private fun ManagedSongList(
    title: String,
    subtitle: String,
    songs: List<SongItem>,
    onPlay: (Int) -> Unit,
    onRemove: (SongItem) -> Unit,
    emptyText: String
) {
    Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (songs.isEmpty()) {
            EmptyState(emptyText)
        } else {
            val itemKeys = stableSongListKeys(songs)
            LazyColumn(modifier = Modifier.fillMaxSize().padding(top = 12.dp)) {
                itemsIndexed(songs, key = { index, _ -> itemKeys[index] }) { index, song ->
                    SongRow(
                        coverUrl = song.displayCoverUrl(),
                        title = song.customName ?: song.name,
                        subtitle = song.customArtist ?: song.artist,
                        onClick = { onPlay(index) },
                        action = {
                            IconButton(onClick = { onRemove(song) }) {
                                Icon(Icons.Default.Delete, contentDescription = "移出")
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun PlaylistsScreen(
    playlists: List<Playlist>,
    candidates: List<SongItem>,
    onPlay: (Long, Int) -> Unit,
    onCreate: (String) -> Unit,
    onRename: (Long, String) -> Unit,
    onDelete: (Long) -> Unit,
    onAddSong: (Long, SongItem) -> Unit,
    onRemoveSong: (Long, SongItem) -> Unit
) {
    var selectedId by remember { mutableStateOf<Long?>(null) }
    var dialog by remember { mutableStateOf<PlaylistDialog?>(null) }
    LaunchedEffect(playlists.map(Playlist::id)) {
        if (selectedId !in playlists.map(Playlist::id)) selectedId = playlists.firstOrNull()?.id
    }
    val selected = playlists.firstOrNull { it.id == selectedId }

    Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("自建歌单", style = MaterialTheme.typography.headlineMedium)
            Button(onClick = { dialog = PlaylistDialog.Create }) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("新建")
            }
        }
        if (playlists.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 12.dp)) {
                items(playlists, key = Playlist::id) { playlist ->
                    if (playlist.id == selectedId) {
                        Button(onClick = { selectedId = playlist.id }) { Text(playlist.name) }
                    } else {
                        OutlinedButton(onClick = { selectedId = playlist.id }) { Text(playlist.name) }
                    }
                }
            }
        }

        if (selected == null) {
            EmptyState("还没有自建歌单")
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${selected.songs.size} 首歌曲", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { dialog = PlaylistDialog.AddSong(selected.id) }) {
                    Icon(Icons.Default.PlaylistAdd, contentDescription = "添加歌曲")
                }
                IconButton(onClick = { dialog = PlaylistDialog.Rename(selected.id, selected.name) }) {
                    Icon(Icons.Default.Edit, contentDescription = "重命名")
                }
                IconButton(onClick = { dialog = PlaylistDialog.Delete(selected.id, selected.name) }) {
                    Icon(Icons.Default.Delete, contentDescription = "删除歌单")
                }
            }
            if (selected.songs.isEmpty()) {
                EmptyState("点击添加按钮向歌单加入歌曲")
            } else {
                val itemKeys = stableSongListKeys(selected.songs)
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(selected.songs, key = { index, _ -> itemKeys[index] }) { index, song ->
                        SongRow(
                            coverUrl = song.displayCoverUrl(),
                            title = song.customName ?: song.name,
                            subtitle = song.customArtist ?: song.artist,
                            onClick = { onPlay(selected.id, index) },
                            action = {
                                IconButton(onClick = { onRemoveSong(selected.id, song) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "移出")
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    when (val current = dialog) {
        PlaylistDialog.Create -> NameDialog("新建歌单", "", { dialog = null }) { onCreate(it); dialog = null }
        is PlaylistDialog.Rename -> NameDialog("重命名歌单", current.name, { dialog = null }) {
            onRename(current.id, it)
            dialog = null
        }
        is PlaylistDialog.Delete -> ConfirmDialog("删除歌单", "确定删除“${current.name}”吗？", { dialog = null }) {
            onDelete(current.id)
            dialog = null
        }
        is PlaylistDialog.AddSong -> SongPickerDialog(
            songs = candidates,
            onDismiss = { dialog = null },
            onSelected = { onAddSong(current.id, it); dialog = null }
        )
        null -> Unit
    }
}

private sealed interface PlaylistDialog {
    data object Create : PlaylistDialog
    data class Rename(val id: Long, val name: String) : PlaylistDialog
    data class Delete(val id: Long, val name: String) : PlaylistDialog
    data class AddSong(val id: Long) : PlaylistDialog
}

@Composable
private fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var value by remember(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value, { value = it }, label = { Text("名称") }, singleLine = true) },
        confirmButton = { Button(onClick = { onConfirm(value.trim()) }, enabled = value.isNotBlank()) { Text("确定") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun ConfirmDialog(title: String, message: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = { Button(onClick = onConfirm) { Text("删除") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun SongPickerDialog(songs: List<SongItem>, onDismiss: () -> Unit, onSelected: (SongItem) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加歌曲") },
        text = {
            if (songs.isEmpty()) Text("本地曲库和收藏中没有可添加的歌曲")
            else {
                val itemKeys = stableSongListKeys(songs)
                LazyColumn {
                    itemsIndexed(songs, key = { index, _ -> itemKeys[index] }) { _, song ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { onSelected(song) }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RemoteCoverImage(
                            coverUrl = song.displayCoverUrl(),
                            contentDescription = "${song.customName ?: song.name}封面",
                            modifier = Modifier.size(36.dp),
                            placeholderSize = 22.dp
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(song.customName ?: song.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(song.customArtist ?: song.artist, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}

@Composable
private fun HistoryList(
    history: List<PlayedEntry>,
    onPlay: (PlayedEntry) -> Unit,
    onRemove: (PlayedEntry) -> Unit,
    onClear: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("播放历史", style = MaterialTheme.typography.headlineMedium)
                Text("${history.size} 条记录", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedButton(onClick = onClear, enabled = history.isNotEmpty()) {
                Icon(Icons.Default.Delete, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("清空")
            }
        }
        if (history.isEmpty()) EmptyState("暂无播放记录") else LazyColumn(Modifier.fillMaxSize().padding(top = 12.dp)) {
            items(history, key = { "${it.sourceStableKey ?: it.id}:${it.playedAt}" }) { item ->
                SongRow(
                    coverUrl = item.customCoverUrl ?: item.coverUrl,
                    title = item.customName ?: item.name,
                    subtitle = item.customArtist ?: item.artist,
                    onClick = { onPlay(item) },
                    action = {
                        IconButton(onClick = { onRemove(item) }) { Icon(Icons.Default.Delete, contentDescription = "删除记录") }
                    }
                )
            }
        }
    }
}

@Composable
private fun PlaybackStatsScreen(stats: PlaybackStats, onPlay: (SongItem) -> Unit) {
    Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
        Text("播放统计", style = MaterialTheme.typography.headlineMedium)
        Text(
            "播放 ${stats.totalPlayCount} 次 · 累计 ${formatListenedTime(stats.totalListenedMs)}",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (stats.tracks.isEmpty()) EmptyState("开始播放后会在这里生成统计") else LazyColumn(Modifier.fillMaxSize().padding(top = 12.dp)) {
            items(stats.tracks.sortedByDescending { it.listenedMs }, key = { it.identityKey }) { track ->
                SongRow(
                    coverUrl = track.song.displayCoverUrl(),
                    title = track.song.customName ?: track.song.name,
                    subtitle = "${track.playCount} 次 · ${formatListenedTime(track.listenedMs)}",
                    onClick = { onPlay(track.song) },
                    action = null
                )
            }
        }
    }
}

@Composable
private fun DownloadsScreen(
    tasks: List<DownloadTask>,
    downloadedSongs: List<SongItem>,
    onPlay: (SongItem) -> Unit,
    onCancel: (String) -> Unit,
    onRetry: (String) -> Unit,
    onDeleteTask: (String) -> Unit,
    onDeleteDownloadedSong: (SongItem) -> Unit
) {
    val taskTargets = tasks.map(DownloadTask::targetPath).toSet()
    val legacySongs = downloadedSongs.filter { it.localFilePath !in taskTargets }
    Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
        Text("下载管理", style = MaterialTheme.typography.headlineMedium)
        Text("${tasks.size} 个任务 · ${downloadedSongs.size} 首可播放", color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (tasks.isEmpty() && legacySongs.isEmpty()) {
            EmptyState("还没有下载任务")
        } else {
            val legacyKeys = stableSongListKeys(legacySongs)
            LazyColumn(modifier = Modifier.fillMaxSize().padding(top = 12.dp)) {
                items(tasks, key = DownloadTask::id) { task ->
                    val downloaded = downloadedSongs.firstOrNull { it.localFilePath == task.targetPath }
                    DownloadTaskRow(task, downloaded, onPlay, onCancel, onRetry, onDeleteTask)
                }
                itemsIndexed(legacySongs, key = { index, _ -> legacyKeys[index] }) { _, song ->
                    SongRow(
                        coverUrl = song.displayCoverUrl(),
                        title = song.customName ?: song.name,
                        subtitle = song.customArtist ?: song.artist,
                        onClick = { onPlay(song) },
                        action = {
                            IconButton(onClick = { onDeleteDownloadedSong(song) }) {
                                Icon(Icons.Default.Delete, contentDescription = "删除文件")
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadTaskRow(
    task: DownloadTask,
    downloaded: SongItem?,
    onPlay: (SongItem) -> Unit,
    onCancel: (String) -> Unit,
    onRetry: (String) -> Unit,
    onDelete: (String) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().clickable(enabled = downloaded != null) { downloaded?.let(onPlay) }.padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(task.sourceSong.customName ?: task.sourceSong.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(downloadStatusText(task), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            when (task.status) {
                DownloadStatus.QUEUED, DownloadStatus.RUNNING -> IconButton(onClick = { onCancel(task.id) }) {
                    Icon(Icons.Default.Cancel, contentDescription = "取消")
                }
                DownloadStatus.FAILED, DownloadStatus.CANCELED -> IconButton(onClick = { onRetry(task.id) }) {
                    Icon(Icons.Default.Refresh, contentDescription = "重试")
                }
                DownloadStatus.COMPLETED -> Unit
            }
            IconButton(onClick = { onDelete(task.id) }) { Icon(Icons.Default.Delete, contentDescription = "删除") }
        }
        if (task.status == DownloadStatus.RUNNING) {
            if (task.totalBytes > 0) LinearProgressIndicator(progress = { task.progress }, modifier = Modifier.fillMaxWidth())
            else LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
    HorizontalDivider()
}

private fun downloadStatusText(task: DownloadTask): String = when (task.status) {
    DownloadStatus.QUEUED -> "等待下载"
    DownloadStatus.RUNNING -> if (task.totalBytes > 0) "${(task.progress * 100).toInt()}% · 第 ${task.attempt} 次" else "正在下载"
    DownloadStatus.COMPLETED -> "下载完成"
    DownloadStatus.FAILED -> task.errorMessage ?: "下载失败"
    DownloadStatus.CANCELED -> "已取消"
}

@Composable
private fun EmptyState(text: String) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SongRow(
    coverUrl: String?,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    action: (@Composable () -> Unit)?
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RemoteCoverImage(
            coverUrl = coverUrl,
            contentDescription = "$title 封面",
            modifier = Modifier.size(40.dp),
            placeholderSize = 24.dp
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        action?.invoke() ?: Icon(Icons.Default.MusicNote, contentDescription = "播放")
    }
    HorizontalDivider()
}

private fun formatListenedTime(milliseconds: Long): String {
    val totalMinutes = milliseconds / 60_000L
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return if (hours > 0) "${hours} 小时 ${minutes} 分钟" else "${minutes} 分钟"
}

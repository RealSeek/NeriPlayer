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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import api.youtube.YouTubeSearchVideo
import api.youtube.YouTubeService
import api.youtube.YouTubeAuthBundle
import auth.YouTubeBrowserLogin
import kotlinx.coroutines.launch
import lyrics.LrcLibClient
import model.MusicPlatform
import model.Playlist
import model.SongItem
import player.DesktopPlayerManager
import player.YOUTUBE_CHANNEL_ID
import moe.ouom.neriplayer.desktop.ui.component.RemoteCoverImage

@Composable
fun YouTubeMusicScreen(
    service: YouTubeService,
    playerManager: DesktopPlayerManager,
    playerReady: Boolean,
    hasCookies: Boolean,
    onImportCookies: suspend (Map<String, String>) -> Result<Unit>,
    onImportAuth: suspend (YouTubeAuthBundle) -> Result<Unit>,
    onClearCookies: suspend () -> Unit,
    onFavoriteSong: suspend (SongItem) -> Unit,
    playlists: List<Playlist>,
    onAddSongToPlaylist: suspend (Long, SongItem) -> Unit,
    onDownloadSong: suspend (SongItem) -> Result<Unit>,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var videos by remember { mutableStateOf<List<YouTubeSearchVideo>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var hasSearched by remember { mutableStateOf(false) }
    var busyVideoId by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showCookieDialog by remember { mutableStateOf(false) }
    var showBrowserLoginDialog by remember { mutableStateOf(false) }
    var pendingPlaylistSong by remember { mutableStateOf<SongItem?>(null) }

    fun search() {
        val keyword = query.trim()
        if (keyword.isEmpty() || isSearching) return
        scope.launch {
            isSearching = true
            errorMessage = null
            try {
                service.searchVideos(keyword)
                    .onSuccess {
                        videos = it
                        hasSearched = true
                    }
                    .onFailure { errorMessage = it.message ?: "YouTube 搜索失败" }
            } finally {
                isSearching = false
            }
        }
    }

    fun resolveAndRun(video: YouTubeSearchVideo, action: suspend (SongItem) -> Unit) {
        if (busyVideoId != null) return
        scope.launch {
            busyVideoId = video.videoId
            errorMessage = null
            try {
                action(resolveYouTubeSong(service, video).getOrThrow())
            } catch (error: Throwable) {
                errorMessage = error.message ?: "无法取得 YouTube 音频地址"
            } finally {
                busyVideoId = null
            }
        }
    }

    Column(modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 20.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("YouTube", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                Text(if (hasCookies) "已登录" else "匿名访问", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hasCookies) {
                    OutlinedButton(onClick = { scope.launch { onClearCookies() } }) {
                        Icon(Icons.Default.Delete, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("退出登录")
                    }
                }
                OutlinedButton(onClick = { showCookieDialog = true }) {
                    Icon(Icons.Default.Key, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("导入 Cookie")
                }
                Button(onClick = { showBrowserLoginDialog = true }) {
                    Icon(Icons.Default.OpenInBrowser, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Chrome 登录")
                }
            }
        }
        Spacer(Modifier.size(16.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("搜索视频或音乐") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                IconButton(onClick = ::search, enabled = query.isNotBlank() && !isSearching) {
                    Icon(Icons.Default.Search, contentDescription = "搜索")
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() }),
            modifier = Modifier.fillMaxWidth()
        )
        if (isSearching) LinearProgressIndicator(Modifier.fillMaxWidth())
        errorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }

        if (videos.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    if (hasSearched) "没有找到相关歌曲" else "输入关键词开始搜索",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            Text("找到 ${videos.size} 个结果", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 12.dp))
            LazyColumn(Modifier.fillMaxSize()) {
                itemsIndexed(videos, key = { _, video -> video.videoId }) { index, video ->
                    val busy = busyVideoId == video.videoId
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable(enabled = playerReady && busyVideoId == null) {
                            resolveAndRun(video) { resolved ->
                                val queue = replaceResolvedQueueItem(
                                    videos.map(::youtubeSongSeed),
                                    index,
                                    resolved
                                )
                                playerManager.playQueue(queue, index)
                            }
                        }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RemoteCoverImage(
                            coverUrl = video.coverUrl,
                            contentDescription = "${video.title} 封面",
                            modifier = Modifier.size(48.dp),
                            placeholderSize = 28.dp
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(video.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${video.uploader} · ${formatYouTubeDuration(video.durationSec)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (busy) {
                            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                        } else {
                            IconButton(onClick = { resolveAndRun(video) { pendingPlaylistSong = it } }) {
                                Icon(Icons.Default.PlaylistAdd, contentDescription = "加入歌单")
                            }
                            IconButton(
                                enabled = playerReady,
                                onClick = {
                                    resolveAndRun(video) { resolved ->
                                        val queue = replaceResolvedQueueItem(
                                            videos.map(::youtubeSongSeed),
                                            index,
                                            resolved
                                        )
                                        playerManager.playQueue(queue, index)
                                    }
                                }
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = "播放")
                            }
                            IconButton(onClick = { resolveAndRun(video, onFavoriteSong) }) {
                                Icon(Icons.Default.FavoriteBorder, contentDescription = "收藏")
                            }
                            IconButton(onClick = { resolveAndRun(video) { onDownloadSong(it).getOrThrow() } }) {
                                Icon(Icons.Default.Download, contentDescription = "下载")
                            }
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }

    if (showCookieDialog) {
        YouTubeCookieDialog(
            onDismiss = { showCookieDialog = false },
            onImport = { raw ->
                val cookies = parseYouTubeCookies(raw)
                if (cookies.isEmpty()) errorMessage = "Cookie 内容为空或格式无效" else scope.launch {
                    onImportCookies(cookies)
                        .onSuccess { showCookieDialog = false }
                        .onFailure { errorMessage = it.message ?: "Cookie 保存失败" }
                }
            }
        )
    }
    if (showBrowserLoginDialog) {
        YouTubeBrowserLoginDialog(
            onDismiss = { showBrowserLoginDialog = false },
            onAuthenticated = onImportAuth
        )
    }
    pendingPlaylistSong?.let { song ->
        PlaylistPickerDialog(playlists, { pendingPlaylistSong = null }) { playlist ->
            scope.launch { onAddSongToPlaylist(playlist.id, song) }
            pendingPlaylistSong = null
        }
    }
}

@Composable
internal fun YouTubeBrowserLoginDialog(
    onDismiss: () -> Unit,
    onAuthenticated: suspend (YouTubeAuthBundle) -> Result<Unit>
) {
    val browserLogin = remember { YouTubeBrowserLogin() }
    var statusText by remember { mutableStateOf("已打开 Chrome 登录窗口，请完成 Google 登录") }
    var failed by remember { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(browserLogin) {
        browserLogin.login()
            .onSuccess { auth ->
                onAuthenticated(auth)
                    .onSuccess { onDismiss() }
                    .onFailure {
                        statusText = it.message ?: "YouTube 登录验证失败"
                        failed = true
                    }
            }
            .onFailure {
                statusText = it.message ?: "无法完成 YouTube 网页登录"
                failed = true
            }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("YouTube Chrome 登录") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                if (!failed) CircularProgressIndicator(Modifier.size(48.dp))
                Spacer(Modifier.size(12.dp))
                Text(
                    statusText,
                    color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(if (failed) "关闭" else "取消") } }
    )
}

@Composable
internal fun YouTubeCookieDialog(onDismiss: () -> Unit, onImport: (String) -> Unit) {
    var cookieText by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("导入 YouTube Cookie") },
        text = {
            OutlinedTextField(
                value = cookieText,
                onValueChange = { cookieText = it },
                label = { Text("Cookie Header") },
                minLines = 3,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = { Button(onClick = { onImport(cookieText) }, enabled = cookieText.isNotBlank()) { Text("导入") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

internal fun parseYouTubeCookies(raw: String): Map<String, String> = raw.trim().removePrefix("Cookie:").trim()
    .split(';').mapNotNull { part ->
        val separator = part.indexOf('=')
        if (separator <= 0) null else {
            val name = part.substring(0, separator).trim()
            val value = part.substring(separator + 1).trim()
            (name to value).takeIf { name.isNotBlank() && value.isNotBlank() }
        }
    }.toMap()

internal suspend fun resolveYouTubeSong(service: YouTubeService, video: YouTubeSearchVideo): Result<SongItem> =
    runCatching {
        val source = service.resolveBestAudio(video.videoId).getOrThrow()
        video.toPlayableSong(source)
    }

internal fun YouTubeSearchVideo.toPlayableSong(source: api.youtube.YouTubeAudioSource): SongItem =
        SongItem(
            id = stableYouTubeSongId(videoId),
            name = source.title.ifBlank { title },
            artist = source.uploader.ifBlank { uploader },
            album = "YouTube",
            albumId = 0L,
            durationMs = source.durationMs.takeIf { it > 0L } ?: durationSec * 1_000L,
            coverUrl = source.coverUrl.takeIf { it.isNotBlank() } ?: coverUrl.takeIf { it.isNotBlank() },
            matchedLyricSource = MusicPlatform.YOUTUBE,
            channelId = YOUTUBE_CHANNEL_ID,
            audioId = videoId,
            sourceStableKey = "youtube:$videoId",
            streamUrl = source.url,
            streamMimeType = source.mimeType,
            streamExpiresAt = source.expiresAt ?: System.currentTimeMillis() + 30 * 60_000L
        )

internal suspend fun refreshYouTubeSong(service: YouTubeService, song: SongItem): SongItem {
    val videoId = song.audioId?.takeIf { it.isNotBlank() }
        ?: song.sourceStableKey?.removePrefix("youtube:")?.takeIf { it.isNotBlank() }
        ?: error("YouTube 歌曲缺少 videoId")
    val source = service.resolveBestAudio(videoId).getOrThrow()
    return song.copy(
        name = source.title.ifBlank { song.name },
        artist = source.uploader.ifBlank { song.artist },
        durationMs = source.durationMs.takeIf { it > 0L } ?: song.durationMs,
        coverUrl = source.coverUrl.takeIf { it.isNotBlank() } ?: song.coverUrl,
        streamUrl = source.url,
        streamMimeType = source.mimeType,
        streamExpiresAt = source.expiresAt ?: System.currentTimeMillis() + 30 * 60_000L
    )
}

internal suspend fun hydrateYouTubeSongLyrics(song: SongItem): SongItem {
    if (!song.matchedLyric.isNullOrBlank() || !song.originalLyric.isNullOrBlank()) return song
    val fallback = kotlinx.coroutines.withTimeoutOrNull(10_000L) {
        LrcLibClient.find(song.name, song.artist, song.durationMs)
    } ?: return song
    val displayLyrics = fallback.toDisplayLyrics(song.durationMs) ?: return song
    return song.copy(
        matchedLyric = displayLyrics,
        originalLyric = fallback.plainLyrics,
        matchedLyricSource = MusicPlatform.YOUTUBE
    )
}

private fun stableYouTubeSongId(videoId: String): Long = videoId.fold(1_125_899_906_842_597L) { hash, char ->
    hash * 31L + char.code
}

private fun formatYouTubeDuration(seconds: Long): String {
    val hours = seconds / 3_600L
    val minutes = seconds / 60L % 60L
    val remainder = seconds % 60L
    return if (hours > 0L) "%d:%02d:%02d".format(hours, minutes, remainder) else "%d:%02d".format(minutes, remainder)
}

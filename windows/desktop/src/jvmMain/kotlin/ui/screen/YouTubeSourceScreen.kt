package moe.ouom.neriplayer.desktop.ui.screen

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import api.youtube.YouTubeAuthBundle
import api.youtube.YouTubeRemotePlaylist
import api.youtube.YouTubeSearchVideo
import api.youtube.YouTubeService
import kotlinx.coroutines.launch
import model.MusicPlatform
import model.Playlist
import model.SongItem
import moe.ouom.neriplayer.desktop.ui.component.PlatformAccountBar
import player.DesktopPlayerManager
import player.YOUTUBE_CHANNEL_ID

internal enum class YouTubeSourceMode(val title: String) {
    RECOMMENDED("为你推荐"),
    LIBRARY("资料库")
}

@Composable
internal fun YouTubeSourceScreen(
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
    var mode by remember { mutableStateOf(YouTubeSourceMode.RECOMMENDED) }
    var remotePlaylists by remember { mutableStateOf<List<YouTubeRemotePlaylist>>(emptyList()) }
    var selectedPlaylist by remember { mutableStateOf<YouTubeRemotePlaylist?>(null) }
    var detailSongs by remember { mutableStateOf<List<SongItem>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var requestGeneration by remember { mutableStateOf(0) }
    var showBrowserLoginDialog by remember { mutableStateOf(false) }
    var showCookieDialog by remember { mutableStateOf(false) }
    var accountError by remember { mutableStateOf<String?>(null) }

    fun loadList() {
        val generation = ++requestGeneration
        val requestMode = mode
        scope.launch {
            busy = true
            errorMessage = null
            selectedPlaylist = null
            detailSongs = emptyList()
            val result = if (!hasCookies) {
                Result.failure(IllegalStateException("请先登录 YouTube Music"))
            } else if (mode == YouTubeSourceMode.RECOMMENDED) {
                service.getHomePlaylists(24)
            } else {
                service.getLibraryPlaylists()
            }
            if (generation == requestGeneration && requestMode == mode) {
                result
                    .onSuccess { remotePlaylists = it }
                    .onFailure {
                        remotePlaylists = emptyList()
                        errorMessage = it.message ?: "YouTube Music 歌单加载失败"
                    }
                busy = false
            }
        }
    }

    fun openPlaylist(playlist: YouTubeRemotePlaylist) {
        selectedPlaylist = playlist
        detailSongs = emptyList()
        val generation = ++requestGeneration
        scope.launch {
            busy = true
            errorMessage = null
            val result = service.getPlaylistTracks(playlist.browseId)
            if (generation == requestGeneration && selectedPlaylist?.browseId == playlist.browseId) {
                result
                    .onSuccess { tracks -> detailSongs = tracks.map(::youtubeSongSeed) }
                    .onFailure { errorMessage = it.message ?: "YouTube Music 歌单详情加载失败" }
                busy = false
            }
        }
    }

    LaunchedEffect(mode, hasCookies) {
        loadList()
    }

    Column(modifier.fillMaxSize()) {
        PlatformAccountBar(
            platformName = "YouTube Music",
            loggedIn = hasCookies
        ) {
            if (hasCookies) {
                OutlinedButton(onClick = { scope.launch { onClearCookies() } }) {
                    Text("退出登录")
                }
            } else {
                OutlinedButton(onClick = { showBrowserLoginDialog = true }) {
                    Text("Chrome 登录")
                }
                Button(onClick = { showCookieDialog = true }) {
                    Text("导入 Cookie")
                }
            }
        }
        accountError?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
        }

        TabRow(selectedTabIndex = mode.ordinal) {
            YouTubeSourceMode.entries.forEach { item ->
                Tab(
                    selected = mode == item,
                    onClick = { mode = item },
                    text = { Text(item.title) }
                )
            }
        }

        val selected = selectedPlaylist
        if (selected == null) {
            RemoteCollectionList(
                entries = remotePlaylists.map { playlist ->
                    RemoteCollectionEntry(
                        key = playlist.browseId,
                        title = playlist.title,
                        subtitle = playlist.subtitle.ifBlank { "YouTube Music 歌单" },
                        coverUrl = playlist.coverUrl.takeIf(String::isNotBlank),
                        itemCount = playlist.trackCount
                    )
                },
                busy = busy,
                errorMessage = errorMessage,
                emptyMessage = if (hasCookies) "暂无 YouTube Music 歌单" else "登录后可查看推荐和资料库",
                onRefresh = ::loadList,
                onOpen = { entry ->
                    remotePlaylists.firstOrNull { it.browseId == entry.key }?.let(::openPlaylist)
                },
                actionLabel = if (!hasCookies) "前往登录" else null,
                onAction = if (!hasCookies) ({ showBrowserLoginDialog = true }) else null,
                modifier = Modifier.weight(1f)
            )
        } else {
            RemoteCollectionDetail(
                title = selected.title,
                subtitle = selected.subtitle,
                coverUrl = selected.coverUrl.takeIf(String::isNotBlank),
                songs = detailSongs,
                busy = busy,
                errorMessage = errorMessage,
                playerManager = playerManager,
                playerReady = playerReady,
                playlists = playlists,
                onBack = {
                    requestGeneration++
                    selectedPlaylist = null
                    detailSongs = emptyList()
                    errorMessage = null
                },
                onRefresh = { openPlaylist(selected) },
                onFavoriteSong = onFavoriteSong,
                onAddSongToPlaylist = onAddSongToPlaylist,
                onDownloadSong = onDownloadSong,
                resolveForDownload = { song -> runCatching { refreshYouTubeSong(service, song) } },
                modifier = Modifier.weight(1f)
            )
        }
    }

    if (showBrowserLoginDialog) {
        YouTubeBrowserLoginDialog(
            onDismiss = { showBrowserLoginDialog = false },
            onAuthenticated = { auth ->
                onImportAuth(auth)
                    .onSuccess { accountError = null }
                    .onFailure { accountError = it.message ?: "YouTube 登录验证失败" }
            }
        )
    }
    if (showCookieDialog) {
        YouTubeCookieDialog(
            onDismiss = { showCookieDialog = false },
            onImport = { raw ->
                scope.launch {
                    onImportCookies(parseYouTubeCookies(raw))
                        .onSuccess {
                            accountError = null
                            showCookieDialog = false
                        }
                        .onFailure { accountError = it.message ?: "Cookie 导入失败" }
                }
            }
        )
    }
}

internal fun youtubeSongSeed(video: YouTubeSearchVideo): SongItem = SongItem(
    id = stableRemoteSongId(video.videoId),
    name = video.title,
    artist = video.uploader.ifBlank { "未知频道" },
    album = "YouTube Music",
    albumId = 0L,
    durationMs = video.durationSec * 1_000L,
    coverUrl = video.coverUrl.takeIf(String::isNotBlank),
    matchedLyricSource = MusicPlatform.YOUTUBE,
    channelId = YOUTUBE_CHANNEL_ID,
    audioId = video.videoId,
    sourceStableKey = "youtube:${video.videoId}"
)

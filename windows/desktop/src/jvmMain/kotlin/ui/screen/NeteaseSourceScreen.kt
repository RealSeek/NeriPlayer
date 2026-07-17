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
import api.bili.BiliService
import api.netease.NeteaseService
import api.netease.Playlist as NeteasePlaylist
import api.netease.SongDetail
import api.netease.buildNeteaseCoverUrl
import kotlinx.coroutines.launch
import model.MusicPlatform
import model.NeteaseArtistSummary
import model.Playlist
import model.SongItem
import moe.ouom.neriplayer.desktop.ui.component.PlatformAccountBar
import player.DesktopPlayerManager
import player.NETEASE_CHANNEL_ID

internal enum class NeteaseSourceMode(val title: String) {
    RECOMMENDED("推荐歌单"),
    TOPLIST("排行榜"),
    LIBRARY("我的歌单")
}

@Composable
internal fun NeteaseSourceScreen(
    service: NeteaseService,
    bilibiliFallbackService: BiliService,
    playerManager: DesktopPlayerManager,
    playerReady: Boolean,
    isLoggedIn: Boolean,
    onImportCookies: suspend (Map<String, String>) -> Result<Unit>,
    onQrAuthenticated: suspend (Map<String, String>) -> Unit,
    onFavoriteSong: suspend (SongItem) -> Unit,
    playlists: List<Playlist>,
    onAddSongToPlaylist: suspend (Long, SongItem) -> Unit,
    onDownloadSong: suspend (SongItem) -> Result<Unit>,
    onLogout: suspend () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(NeteaseSourceMode.RECOMMENDED) }
    var remotePlaylists by remember { mutableStateOf<List<NeteasePlaylist>>(emptyList()) }
    var selectedPlaylist by remember { mutableStateOf<NeteasePlaylist?>(null) }
    var detailSongs by remember { mutableStateOf<List<SongItem>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var requestGeneration by remember { mutableStateOf(0) }
    var showCookieDialog by remember { mutableStateOf(false) }
    var showQrDialog by remember { mutableStateOf(false) }
    var accountError by remember { mutableStateOf<String?>(null) }

    fun loadList() {
        val generation = ++requestGeneration
        val requestMode = mode
        scope.launch {
            busy = true
            errorMessage = null
            selectedPlaylist = null
            detailSongs = emptyList()
            val result = when (mode) {
                NeteaseSourceMode.RECOMMENDED -> {
                    service.warmUpSession()
                    service.getRecommendedPlaylists(30)
                }
                NeteaseSourceMode.TOPLIST -> {
                    service.warmUpSession()
                    service.getToplists()
                }
                NeteaseSourceMode.LIBRARY -> {
                    if (!isLoggedIn) Result.failure(IllegalStateException("请先登录网易云音乐"))
                    else service.getCurrentUserId().fold(
                        onSuccess = { service.getUserPlaylists(it) },
                        onFailure = { Result.failure(it) }
                    )
                }
            }
            if (generation == requestGeneration && requestMode == mode) {
                result
                    .onSuccess { remotePlaylists = it }
                    .onFailure {
                        remotePlaylists = emptyList()
                        errorMessage = it.message ?: "歌单加载失败"
                    }
                busy = false
            }
        }
    }

    fun openPlaylist(playlist: NeteasePlaylist) {
        selectedPlaylist = playlist
        detailSongs = emptyList()
        val generation = ++requestGeneration
        scope.launch {
            busy = true
            errorMessage = null
            val result = service.getPlaylistDetail(playlist.id)
            if (generation == requestGeneration && selectedPlaylist?.id == playlist.id) {
                result
                    .onSuccess { detail ->
                        selectedPlaylist = detail
                        detailSongs = detail.tracks.map(::neteaseSongSeed)
                    }
                    .onFailure { errorMessage = it.message ?: "歌单详情加载失败" }
                busy = false
            }
        }
    }

    LaunchedEffect(mode, isLoggedIn) {
        loadList()
    }

    Column(modifier.fillMaxSize()) {
        PlatformAccountBar(
            platformName = "网易云音乐",
            loggedIn = isLoggedIn
        ) {
            if (isLoggedIn) {
                OutlinedButton(onClick = { scope.launch { onLogout() } }) {
                    Text("退出登录")
                }
            } else {
                OutlinedButton(onClick = { showQrDialog = true }) {
                    Text("扫码登录")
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
            NeteaseSourceMode.entries.forEach { item ->
                Tab(
                    selected = mode == item,
                    onClick = { mode = item },
                    text = { Text(item.title) }
                )
            }
        }

        run {
            val selected = selectedPlaylist
            if (selected == null) {
                val entries = remotePlaylists.map { playlist ->
                    RemoteCollectionEntry(
                        key = playlist.id.toString(),
                        title = playlist.name,
                        subtitle = playlist.creator?.nickname.orEmpty().ifBlank {
                            if (mode == NeteaseSourceMode.TOPLIST) "网易云官方榜单" else "网易云歌单"
                        },
                        coverUrl = buildNeteaseCoverUrl(playlist.coverImgUrl, 256),
                        itemCount = playlist.trackCount.takeIf { it > 0 }
                    )
                }
                RemoteCollectionList(
                    entries = entries,
                    busy = busy,
                    errorMessage = errorMessage,
                    emptyMessage = if (mode == NeteaseSourceMode.LIBRARY && !isLoggedIn) {
                        "登录后可查看网易云歌单"
                    } else {
                        "暂无歌单"
                    },
                    onRefresh = ::loadList,
                    onOpen = { entry ->
                        remotePlaylists.firstOrNull { it.id.toString() == entry.key }?.let(::openPlaylist)
                    },
                    actionLabel = if (mode == NeteaseSourceMode.LIBRARY && !isLoggedIn) "前往登录" else null,
                    onAction = if (mode == NeteaseSourceMode.LIBRARY && !isLoggedIn) {
                        { showQrDialog = true }
                    } else null,
                    modifier = Modifier.weight(1f)
                )
            } else {
                RemoteCollectionDetail(
                    title = selected.name,
                    subtitle = selected.description.orEmpty().ifBlank {
                        selected.creator?.nickname.orEmpty()
                    },
                    coverUrl = buildNeteaseCoverUrl(selected.coverImgUrl, 320),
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
                    resolveForDownload = { song -> runCatching { refreshNeteaseSong(service, song) } },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    if (showQrDialog) {
        QrLoginDialog(
            service = service,
            onDismiss = { showQrDialog = false },
            onAuthenticated = { cookies ->
                accountError = null
                onQrAuthenticated(cookies)
            }
        )
    }
    if (showCookieDialog) {
        CookieImportDialog(
            onDismiss = { showCookieDialog = false },
            onImport = { raw ->
                scope.launch {
                    onImportCookies(parseNeteaseCookies(raw))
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

internal fun neteaseSongSeed(song: SongDetail): SongItem = SongItem(
    id = song.id,
    name = song.name.ifBlank { "未知歌曲" },
    artist = song.ar.mapNotNull { it.name.trim().takeIf(String::isNotEmpty) }
        .joinToString(", ")
        .ifBlank { "未知歌手" },
    album = song.al?.name.orEmpty().ifBlank { "未知专辑" },
    albumId = song.al?.id ?: 0L,
    durationMs = song.dt,
    coverUrl = buildNeteaseCoverUrl(song.al?.picUrl),
    matchedLyricSource = MusicPlatform.CLOUD_MUSIC,
    matchedSongId = song.id.toString(),
    channelId = NETEASE_CHANNEL_ID,
    audioId = song.id.toString(),
    sourceStableKey = "netease:${song.id}",
    neteaseArtists = song.ar.map { NeteaseArtistSummary(it.id, it.name) }
)

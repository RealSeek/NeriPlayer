package moe.ouom.neriplayer.desktop.ui.screen

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import api.bili.BiliRemotePlaylist
import api.bili.BiliSearchVideo
import api.bili.BiliService
import kotlinx.coroutines.launch
import model.MusicPlatform
import model.Playlist
import model.SongItem
import moe.ouom.neriplayer.desktop.ui.component.PlatformAccountBar
import player.BILIBILI_CHANNEL_ID
import player.DesktopPlayerManager

@Composable
internal fun BilibiliSourceScreen(
    service: BiliService,
    playerManager: DesktopPlayerManager,
    playerReady: Boolean,
    hasCookies: Boolean,
    onImportCookies: suspend (Map<String, String>) -> Result<Unit>,
    onClearCookies: suspend () -> Unit,
    onFavoriteSong: suspend (SongItem) -> Unit,
    playlists: List<Playlist>,
    onAddSongToPlaylist: suspend (Long, SongItem) -> Unit,
    onDownloadSong: suspend (SongItem) -> Result<Unit>,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var remotePlaylists by remember { mutableStateOf<List<BiliRemotePlaylist>>(emptyList()) }
    var selectedPlaylist by remember { mutableStateOf<BiliRemotePlaylist?>(null) }
    var detailSongs by remember { mutableStateOf<List<SongItem>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var requestGeneration by remember { mutableStateOf(0) }
    var showQrDialog by remember { mutableStateOf(false) }
    var showCookieDialog by remember { mutableStateOf(false) }
    var accountError by remember { mutableStateOf<String?>(null) }

    fun loadLibrary() {
        val generation = ++requestGeneration
        scope.launch {
            busy = true
            errorMessage = null
            selectedPlaylist = null
            detailSongs = emptyList()
            val result = if (!hasCookies) {
                Result.failure(IllegalStateException("请先登录 Bilibili"))
            } else {
                service.getLibraryPlaylists()
            }
            if (generation == requestGeneration) {
                result
                    .onSuccess { remotePlaylists = it }
                    .onFailure {
                        remotePlaylists = emptyList()
                        errorMessage = it.message ?: "Bilibili 收藏夹加载失败"
                    }
                busy = false
            }
        }
    }

    fun openPlaylist(playlist: BiliRemotePlaylist) {
        selectedPlaylist = playlist
        detailSongs = emptyList()
        val generation = ++requestGeneration
        scope.launch {
            busy = true
            errorMessage = null
            val result = service.getPlaylistVideos(playlist)
            if (generation == requestGeneration && selectedPlaylist?.id == playlist.id) {
                result
                    .onSuccess { videos -> detailSongs = videos.map(::bilibiliSongSeed) }
                    .onFailure { errorMessage = it.message ?: "Bilibili 收藏夹内容加载失败" }
                busy = false
            }
        }
    }

    LaunchedEffect(hasCookies) {
        loadLibrary()
    }

    Column(modifier.fillMaxSize()) {
        PlatformAccountBar(
            platformName = "哔哩哔哩",
            loggedIn = hasCookies
        ) {
            if (hasCookies) {
                OutlinedButton(onClick = { scope.launch { onClearCookies() } }) {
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

        val selected = selectedPlaylist
        if (selected == null) {
            RemoteCollectionList(
                entries = remotePlaylists.map { playlist ->
                    RemoteCollectionEntry(
                        key = "${playlist.kind}:${playlist.id}",
                        title = playlist.title,
                        subtitle = playlist.subtitle,
                        coverUrl = playlist.coverUrl.takeIf(String::isNotBlank),
                        itemCount = playlist.itemCount.takeIf { it > 0 }
                    )
                },
                busy = busy,
                errorMessage = errorMessage,
                emptyMessage = if (hasCookies) "暂无 Bilibili 收藏夹" else "登录后可查看 Bilibili 收藏夹",
                onRefresh = ::loadLibrary,
                onOpen = { entry ->
                    remotePlaylists.firstOrNull { "${it.kind}:${it.id}" == entry.key }?.let(::openPlaylist)
                },
                actionLabel = if (!hasCookies) "前往登录" else null,
                onAction = if (!hasCookies) ({ showQrDialog = true }) else null,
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
                resolveForDownload = { song -> runCatching { refreshBilibiliSong(service, song) } },
                modifier = Modifier.weight(1f)
            )
        }
    }

    if (showQrDialog) {
        BilibiliQrLoginDialog(
            service = service,
            onDismiss = { showQrDialog = false },
            onAuthenticated = { cookies ->
                onImportCookies(cookies)
                    .onSuccess { accountError = null }
                    .onFailure { accountError = it.message ?: "登录信息保存失败" }
            }
        )
    }
    if (showCookieDialog) {
        BilibiliCookieDialog(
            onDismiss = { showCookieDialog = false },
            onImport = { raw ->
                scope.launch {
                    onImportCookies(parseBilibiliCookies(raw))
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

internal fun bilibiliSongSeed(video: BiliSearchVideo): SongItem = SongItem(
    id = video.aid.takeIf { it > 0L } ?: stableRemoteSongId(video.bvid),
    name = video.title,
    artist = video.author.ifBlank { "未知 UP 主" },
    album = "Bilibili",
    albumId = 0L,
    durationMs = video.durationSec * 1_000L,
    coverUrl = video.coverUrl.takeIf(String::isNotBlank),
    matchedLyricSource = MusicPlatform.BILIBILI,
    channelId = BILIBILI_CHANNEL_ID,
    audioId = video.bvid,
    sourceStableKey = "bilibili:${video.bvid}"
)

internal fun stableRemoteSongId(value: String): Long = value.fold(1_125_899_906_842_597L) { hash, character ->
    hash * 31L + character.code
}

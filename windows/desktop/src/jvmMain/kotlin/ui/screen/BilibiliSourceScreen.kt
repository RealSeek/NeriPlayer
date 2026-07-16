package moe.ouom.neriplayer.desktop.ui.screen

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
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
import api.bili.BiliRemotePlaylist
import api.bili.BiliSearchVideo
import api.bili.BiliService
import kotlinx.coroutines.launch
import model.MusicPlatform
import model.Playlist
import model.SongItem
import player.BILIBILI_CHANNEL_ID
import player.DesktopPlayerManager

internal enum class BilibiliSourceMode(val title: String) {
    LIBRARY("我的收藏"),
    SEARCH("搜索")
}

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
    var mode by remember { mutableStateOf(BilibiliSourceMode.LIBRARY) }
    var remotePlaylists by remember { mutableStateOf<List<BiliRemotePlaylist>>(emptyList()) }
    var selectedPlaylist by remember { mutableStateOf<BiliRemotePlaylist?>(null) }
    var detailSongs by remember { mutableStateOf<List<SongItem>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var requestGeneration by remember { mutableStateOf(0) }

    fun loadLibrary() {
        if (mode != BilibiliSourceMode.LIBRARY) return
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
            if (generation == requestGeneration && mode == BilibiliSourceMode.LIBRARY) {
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

    LaunchedEffect(mode, hasCookies) {
        if (mode == BilibiliSourceMode.LIBRARY) loadLibrary() else {
            requestGeneration++
            busy = false
        }
    }

    Column(modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = mode.ordinal) {
            BilibiliSourceMode.entries.forEach { item ->
                Tab(
                    selected = mode == item,
                    onClick = { mode = item },
                    text = { Text(item.title) }
                )
            }
        }

        if (mode == BilibiliSourceMode.SEARCH) {
            BilibiliMusicScreen(
                service = service,
                playerManager = playerManager,
                playerReady = playerReady,
                hasCookies = hasCookies,
                onImportCookies = onImportCookies,
                onClearCookies = onClearCookies,
                onFavoriteSong = onFavoriteSong,
                playlists = playlists,
                onAddSongToPlaylist = onAddSongToPlaylist,
                onDownloadSong = onDownloadSong,
                modifier = Modifier.weight(1f)
            )
        } else {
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
                    onAction = if (!hasCookies) ({ mode = BilibiliSourceMode.SEARCH }) else null,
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

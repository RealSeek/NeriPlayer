package moe.ouom.neriplayer.desktop.ui.screen

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import api.bili.BiliService
import api.netease.NeteaseService
import api.youtube.YouTubeService
import api.youtube.YouTubeAuthBundle
import model.SongItem
import model.Playlist
import player.DesktopPlayerManager

private enum class OnlineSource(val title: String) {
    NETEASE("网易云"),
    BILIBILI("Bilibili"),
    YOUTUBE("YouTube")
}

@Composable
fun OnlineSourcesScreen(
    neteaseService: NeteaseService,
    bilibiliService: BiliService,
    youtubeService: YouTubeService,
    playerManager: DesktopPlayerManager,
    playerReady: Boolean,
    neteaseLoggedIn: Boolean,
    bilibiliHasCookies: Boolean,
    youtubeHasCookies: Boolean,
    onImportNeteaseCookies: suspend (Map<String, String>) -> Result<Unit>,
    onNeteaseQrAuthenticated: suspend (Map<String, String>) -> Unit,
    onNeteaseLogout: suspend () -> Unit,
    onImportBilibiliCookies: suspend (Map<String, String>) -> Result<Unit>,
    onClearBilibiliCookies: suspend () -> Unit,
    onImportYouTubeCookies: suspend (Map<String, String>) -> Result<Unit>,
    onImportYouTubeAuth: suspend (YouTubeAuthBundle) -> Result<Unit>,
    onClearYouTubeCookies: suspend () -> Unit,
    onFavoriteSong: suspend (SongItem) -> Unit,
    playlists: List<Playlist>,
    onAddSongToPlaylist: suspend (Long, SongItem) -> Unit,
    onDownloadSong: suspend (SongItem) -> Result<Unit>,
    modifier: Modifier = Modifier
) {
    var source by remember { mutableStateOf(OnlineSource.NETEASE) }

    Column(modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = source.ordinal) {
            OnlineSource.entries.forEach { item ->
                Tab(
                    selected = source == item,
                    onClick = { source = item },
                    text = { Text(item.title) }
                )
            }
        }

        when (source) {
            OnlineSource.NETEASE -> NeteaseSourceScreen(
                service = neteaseService,
                bilibiliFallbackService = bilibiliService,
                playerManager = playerManager,
                playerReady = playerReady,
                isLoggedIn = neteaseLoggedIn,
                onImportCookies = onImportNeteaseCookies,
                onQrAuthenticated = onNeteaseQrAuthenticated,
                onFavoriteSong = onFavoriteSong,
                playlists = playlists,
                onAddSongToPlaylist = onAddSongToPlaylist,
                onDownloadSong = onDownloadSong,
                onLogout = onNeteaseLogout,
                modifier = Modifier.weight(1f)
            )

            OnlineSource.BILIBILI -> BilibiliSourceScreen(
                service = bilibiliService,
                playerManager = playerManager,
                playerReady = playerReady,
                hasCookies = bilibiliHasCookies,
                onImportCookies = onImportBilibiliCookies,
                onClearCookies = onClearBilibiliCookies,
                onFavoriteSong = onFavoriteSong,
                playlists = playlists,
                onAddSongToPlaylist = onAddSongToPlaylist,
                onDownloadSong = onDownloadSong,
                modifier = Modifier.weight(1f)
            )

            OnlineSource.YOUTUBE -> YouTubeSourceScreen(
                service = youtubeService,
                playerManager = playerManager,
                playerReady = playerReady,
                hasCookies = youtubeHasCookies,
                onImportCookies = onImportYouTubeCookies,
                onImportAuth = onImportYouTubeAuth,
                onClearCookies = onClearYouTubeCookies,
                onFavoriteSong = onFavoriteSong,
                playlists = playlists,
                onAddSongToPlaylist = onAddSongToPlaylist,
                onDownloadSong = onDownloadSong,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

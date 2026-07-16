package smoke

import api.bili.BiliService
import api.youtube.YouTubeService
import kotlinx.coroutines.runBlocking
import persistence.WindowsPlayerStore

/**
 * 使用本机已保存凭据验证 Bilibili 与 YouTube Music 远端歌单链路。
 * 只输出条目数量，不输出任何凭据或账号字段。
 */
fun main() = runBlocking {
    val store = WindowsPlayerStore()
    val biliService = BiliService(initialCookies = store.loadBilibiliCookies())
    val youtubeService = YouTubeService().apply { setAuth(store.loadYouTubeAuth()) }
    try {
        val failures = mutableListOf<String>()
        runCatching {
            val biliPlaylists = biliService.getLibraryPlaylists().getOrThrow()
            check(biliPlaylists.isNotEmpty()) { "Bilibili 收藏夹为空" }
            var biliVideos = emptyList<api.bili.BiliSearchVideo>()
            for (playlist in biliPlaylists) {
                biliVideos = biliService.getPlaylistVideos(playlist).getOrThrow()
                if (biliVideos.isNotEmpty()) break
            }
            check(biliVideos.isNotEmpty()) { "Bilibili 收藏夹没有可播放视频" }
            println("Bilibili 目录冒烟成功：收藏夹=${biliPlaylists.size}，示例视频=${biliVideos.size}")
        }.onFailure { error ->
            failures += "Bilibili：${error.message}"
            println("Bilibili 目录冒烟失败：${error.message}")
        }

        runCatching {
            val youtubeLibrary = youtubeService.getLibraryPlaylists().getOrThrow()
            check(youtubeLibrary.isNotEmpty()) { "YouTube Music 资料库歌单为空" }
            var youtubeTracks = emptyList<api.youtube.YouTubeSearchVideo>()
            for (playlist in youtubeLibrary) {
                youtubeTracks = youtubeService.getPlaylistTracks(playlist.browseId).getOrThrow()
                if (youtubeTracks.isNotEmpty()) break
            }
            check(youtubeTracks.isNotEmpty()) { "YouTube Music 歌单没有可播放歌曲" }
            val youtubeHome = youtubeService.getHomePlaylists(24).getOrThrow()
            println(
                "YouTube 目录冒烟成功：资料库=${youtubeLibrary.size}，" +
                    "示例歌曲=${youtubeTracks.size}，推荐=${youtubeHome.size}"
            )
        }.onFailure { error ->
            failures += "YouTube：${error.message}"
            println("YouTube 目录冒烟失败：${error.message}")
        }

        check(failures.isEmpty()) { failures.joinToString("；") }
    } finally {
        biliService.close()
        youtubeService.close()
    }
}

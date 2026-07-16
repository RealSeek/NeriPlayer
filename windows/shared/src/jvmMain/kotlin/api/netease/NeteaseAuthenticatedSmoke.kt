package api.netease

import kotlinx.coroutines.runBlocking

fun main() = runBlocking {
    val musicU = requireNotNull(System.getenv("NERI_MUSIC_U")?.takeIf { it.isNotBlank() }) {
        "缺少 NERI_MUSIC_U 环境变量"
    }
    val service = NeteaseService()

    try {
        service.setLoginCookies(mapOf("MUSIC_U" to musicU))
        service.warmUpSession()
        check(service.isLoggedIn()) { "登录 Cookie 未生效" }

        val userId = service.getCurrentUserId().getOrThrow()
        val (songs, totalCount) = service.searchSongs("周杰伦", limit = 10).getOrThrow()
        check(songs.isNotEmpty()) { "真实搜索未返回歌曲" }

        val playable = songs.firstNotNullOfOrNull { song ->
            val songUrl = service.getSongUrl(song.id).getOrNull()
            songUrl?.takeIf(service::isSongPlayable)?.let { song to it }
        } ?: error("搜索结果中没有可播放歌曲")

        println(
            "NETEASE_AUTH_SMOKE_OK " +
                "userId=$userId total=$totalCount songId=${playable.first.id} bitrate=${playable.second.br}"
        )
    } finally {
        service.close()
    }
}

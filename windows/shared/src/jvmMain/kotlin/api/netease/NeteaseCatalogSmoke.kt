package api.netease

import kotlinx.coroutines.runBlocking

/**
 * 真实网络目录冒烟测试，不读取账号凭据。
 */
fun main() = runBlocking {
    val service = NeteaseService()
    try {
        service.warmUpSession()
        val recommended = service.getRecommendedPlaylists(10).getOrThrow()
        check(recommended.isNotEmpty()) { "网易云推荐歌单为空" }

        val toplists = service.getToplists().getOrThrow()
        check(toplists.isNotEmpty()) { "网易云排行榜为空" }

        val detail = service.getPlaylistDetail(toplists.first().id).getOrThrow()
        check(detail.tracks.isNotEmpty()) { "网易云榜单详情没有歌曲" }

        println("网易云目录冒烟成功：推荐=${recommended.size}，榜单=${toplists.size}，首榜歌曲=${detail.tracks.size}")
    } finally {
        service.close()
    }
}

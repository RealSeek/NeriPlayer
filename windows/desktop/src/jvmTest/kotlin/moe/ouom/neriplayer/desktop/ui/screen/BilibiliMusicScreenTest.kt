package moe.ouom.neriplayer.desktop.ui.screen

import api.bili.BiliService
import api.bili.BiliSearchVideo
import model.SongItem
import player.BILIBILI_CHANNEL_ID
import player.playerMediaOptions
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

class BilibiliMusicScreenTest {
    @Test
    fun `支持完整 Bilibili Cookie Header`() {
        assertEquals(
            mapOf("SESSDATA" to "token==", "bili_jct" to "csrf"),
            parseBilibiliCookies("Cookie: SESSDATA=token==; bili_jct=csrf;")
        )
    }

    @Test
    fun `Bilibili 歌曲会生成 VLC 请求头参数`() {
        val song = SongItem(
            id = 1L,
            name = "测试",
            artist = "UP",
            album = "Bilibili",
            albumId = 0L,
            durationMs = 1_000L,
            coverUrl = null,
            channelId = BILIBILI_CHANNEL_ID,
            streamUrl = "https://audio.test/song.m4s"
        )

        val options = song.playerMediaOptions()

        assertContains(options, ":http-referrer=${BiliService.REFERER}")
        assertContains(options, ":http-user-agent=${BiliService.WEB_USER_AGENT}")
    }

    @Test
    fun `自动换源优先选择同时命中歌名和歌手的结果`() {
        val song = SongItem(
            id = 2L,
            name = "精舞门",
            artist = "罗志祥",
            album = "",
            albumId = 0L,
            durationMs = 1_000L,
            coverUrl = null
        )
        val candidates = listOf(
            BiliSearchVideo(1L, "BV1", "精舞门 舞蹈教学", "舞蹈区", "", 100),
            BiliSearchVideo(2L, "BV2", "罗志祥 精舞门 官方音频", "罗志祥", "", 100)
        )

        assertEquals("BV2", selectBilibiliFallbackCandidate(candidates, song)?.bvid)
    }
}

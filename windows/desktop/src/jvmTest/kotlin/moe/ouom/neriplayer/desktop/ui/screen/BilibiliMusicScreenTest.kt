package moe.ouom.neriplayer.desktop.ui.screen

import api.bili.BiliService
import api.bili.BiliAudioSource
import api.bili.BiliSearchVideo
import model.SongItem
import player.BILIBILI_CHANNEL_ID
import player.isLegacyBilibiliSong
import player.playerMediaOptions
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNull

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

    @Test
    fun `Bilibili 音频解析完成后无需等待歌词即可播放`() {
        val video = BiliSearchVideo(3L, "BV3", "测试歌曲", "测试 UP", "https://cover.test/3", 180)
        val source = BiliAudioSource(
            bvid = "BV3",
            cid = 30L,
            partTitle = "测试歌曲",
            url = "https://audio.test/3.m4s",
            backupUrls = emptyList(),
            bitrateKbps = 192,
            mimeType = "audio/mp4"
        )

        val song = video.toPlayableSong(source)

        assertEquals(source.url, song.streamUrl)
        assertEquals("bilibili:BV3:30", song.sourceStableKey)
        assertNull(song.matchedLyric)
        assertNull(song.originalLyric)
    }

    @Test
    fun `旧安卓同步的 Bilibili 歌曲会进入在线解析`() {
        val song = SongItem(
            id = 115551380707966L,
            name = "旧同步歌曲",
            artist = "测试 UP",
            album = "Bilibili",
            albumId = 0L,
            durationMs = 180_000L,
            coverUrl = "https://i2.hdslb.com/cover.jpg"
        )

        assertEquals(true, song.isLegacyBilibiliSong())
    }
}

package moe.ouom.neriplayer.desktop.ui.screen

import api.youtube.YouTubeService
import api.youtube.YouTubeAudioSource
import api.youtube.YouTubeSearchVideo
import auth.parseDevToolsAuthCookies
import auth.parseLoginPageTarget
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import model.SongItem
import player.YOUTUBE_CHANNEL_ID
import player.playerMediaOptions
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNull

class YouTubeMusicScreenTest {
    @Test
    fun `YouTube Cookie 解析保留值中的等号`() {
        assertEquals(
            mapOf("SAPISID" to "token==", "SID" to "sid"),
            parseYouTubeCookies("Cookie: SAPISID=token==; SID=sid;")
        )
    }

    @Test
    fun `浏览器登录只采集 Google 和 YouTube Cookie`() {
        val result = Json.parseToJsonElement(
            """{"cookies":[
                {"name":"SID","value":"google-token","domain":".google.com","path":"/","secure":true},
                {"name":"SAPISID","value":"youtube-token","domain":".youtube.com","path":"/","secure":true},
                {"name":"private","value":"ignored","domain":"example.com"}
            ]}"""
        ) as JsonObject
        val cookies = parseDevToolsAuthCookies(result)

        assertEquals("google-token", cookies.first { it.name == "SID" }.value)
        assertEquals("youtube-token", cookies.first { it.name == "SAPISID" }.value)
        assertEquals(false, cookies.any { it.name == "private" })
    }

    @Test
    fun `登录页 target 优先于其他 Chrome 页面`() {
        val target = parseLoginPageTarget(
            """[
                {"id":"newtab","type":"page","url":"chrome://newtab/","webSocketDebuggerUrl":"ws://127.0.0.1/newtab"},
                {"id":"login","type":"page","url":"https://accounts.google.com/ServiceLogin","webSocketDebuggerUrl":"ws://127.0.0.1/login"}
            ]"""
        )

        assertEquals("ws://127.0.0.1/login", target?.socketUri.toString())
    }

    @Test
    fun `YouTube 歌曲生成 VLC 请求头参数`() {
        val song = SongItem(
            id = 1L,
            name = "测试",
            artist = "频道",
            album = "YouTube",
            albumId = 0L,
            durationMs = 1_000L,
            coverUrl = null,
            channelId = YOUTUBE_CHANNEL_ID,
            streamUrl = "https://audio.test/stream"
        )

        val options = song.playerMediaOptions()
        assertContains(options, ":http-referrer=${YouTubeService.REFERER}")
        assertContains(options, ":http-user-agent=${YouTubeService.WEB_USER_AGENT}")
    }

    @Test
    fun `YouTube 音频解析完成后无需等待歌词即可播放`() {
        val video = YouTubeSearchVideo(
            videoId = "video-1",
            title = "测试歌曲",
            uploader = "测试频道",
            coverUrl = "https://cover.test/1",
            durationSec = 180L,
            webpageUrl = "https://youtube.com/watch?v=video-1"
        )
        val source = YouTubeAudioSource(
            videoId = "video-1",
            title = "测试歌曲",
            uploader = "测试频道",
            coverUrl = "https://cover.test/1",
            durationMs = 180_000L,
            url = "https://audio.test/1",
            mimeType = "audio/webm",
            bitrateKbps = 160,
            expiresAt = null
        )

        val song = video.toPlayableSong(source)

        assertEquals(source.url, song.streamUrl)
        assertEquals("youtube:video-1", song.sourceStableKey)
        assertNull(song.matchedLyric)
        assertNull(song.originalLyric)
    }
}

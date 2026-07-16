package moe.ouom.neriplayer.desktop.ui.screen

import api.netease.Album
import api.netease.Artist
import api.netease.LyricContent
import api.netease.LyricResponse
import api.netease.SongDetail
import api.netease.SongUrl
import model.MusicPlatform
import model.SongItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OnlineMusicScreenTest {
    @Test
    fun `支持完整 Cookie 头和单独 MUSIC_U 值`() {
        assertEquals(
            mapOf("MUSIC_U" to "token", "__csrf" to "csrf"),
            parseNeteaseCookies("Cookie: MUSIC_U=token; __csrf=csrf;")
        )
        assertEquals(mapOf("MUSIC_U" to "token-only"), parseNeteaseCookies("token-only"))
        assertTrue(parseNeteaseCookies("  ").isEmpty())
    }

    @Test
    fun `远端网易云歌曲刷新时补齐封面和歌词`() {
        val remote = SongItem(
            id = 99L,
            name = "远端歌曲",
            artist = "远端歌手",
            album = "",
            albumId = 0L,
            durationMs = 0L,
            coverUrl = null,
            channelId = "netease",
            audioId = "123"
        )
        val resolved = mergeNeteaseSongMetadata(
            song = remote,
            songId = 123L,
            playable = SongUrl(id = 123L, url = "https://example.test/audio.mp3"),
            detail = SongDetail(
                id = 123L,
                name = "精舞门",
                ar = listOf(Artist(7L, "罗志祥")),
                al = Album(8L, "Speshow", "https://example.test/cover.jpg"),
                dt = 223_000L
            ),
            lyric = LyricResponse(
                lrc = LyricContent(lyric = "[00:01.00]第一句"),
                yrc = LyricContent(lyric = "[1000,1000](1000,1000,0)逐字歌词"),
                tlyric = LyricContent(lyric = "[00:01.00]Translation"),
                romalrc = LyricContent(lyric = "[00:01.00]zhu zi ge ci")
            ),
            resolvedAt = 1_000L
        )

        assertEquals("https://example.test/cover.jpg?param=512y512", resolved.coverUrl)
        assertEquals("[1000,1000](1000,1000,0)逐字歌词", resolved.matchedLyric)
        assertEquals("[00:01.00]Translation", resolved.matchedTranslatedLyric)
        assertEquals("[00:01.00]zhu zi ge ci", resolved.matchedRomanizedLyric)
        assertEquals(MusicPlatform.CLOUD_MUSIC, resolved.matchedLyricSource)
        assertEquals("123", resolved.matchedSongId)
        assertEquals(601_000L, resolved.streamExpiresAt)
    }
}

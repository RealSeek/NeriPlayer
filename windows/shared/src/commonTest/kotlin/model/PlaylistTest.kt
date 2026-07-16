package model

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlaylistTest {
    @Test
    fun `歌单按稳定身份去重并支持移除`() {
        val song = testSong("netease:1")
        val replacement = song.copy(name = "更新后的名称")
        val playlist = Playlist(1L, "测试歌单", modifiedAt = 1L)
            .addSong(song, 2L)
            .addSong(replacement, 3L)

        assertTrue(playlist.containsSong(song))
        assertTrue(playlist.songs.single().name == "更新后的名称")
        assertFalse(playlist.removeSong(song, 4L).containsSong(song))
    }

    private fun testSong(key: String) = SongItem(
        id = 1L,
        name = "测试歌曲",
        artist = "测试歌手",
        album = "测试专辑",
        albumId = 2L,
        durationMs = 1_000L,
        coverUrl = null,
        sourceStableKey = key
    )
}

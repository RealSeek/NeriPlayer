package moe.ouom.neriplayer.desktop.ui.screen

import kotlin.test.Test
import kotlin.test.assertEquals

class NowPlayingLyricsTest {
    @Test
    fun `点击歌词会抵消用户歌词偏移`() {
        assertEquals(4_000L, lyricSeekPosition(5_000L, 1_000L))
        assertEquals(5_500L, lyricSeekPosition(5_000L, -500L))
        assertEquals(0L, lyricSeekPosition(500L, 1_000L))
    }
}

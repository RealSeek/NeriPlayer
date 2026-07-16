package moe.ouom.neriplayer.desktop.lyrics

import lyrics.LrcLibClient
import kotlin.test.Test
import kotlin.test.assertEquals

class LrcLibClientTest {
    @Test
    fun `纯文本歌词会按时长生成 LRC`() {
        val result = LrcLibClient.Result(plainLyrics = "第一句\n第二句")
        assertEquals("[00:00.00]第一句\n[00:01.50]第二句", result.toDisplayLyrics(3_000L))
    }

    @Test
    fun `同步歌词优先于纯文本`() {
        val result = LrcLibClient.Result(
            syncedLyrics = "[00:01.00]同步",
            plainLyrics = "纯文本"
        )
        assertEquals("[00:01.00]同步", result.toDisplayLyrics(3_000L))
    }
}

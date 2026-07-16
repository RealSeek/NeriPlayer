package moe.ouom.neriplayer.desktop

import model.SongItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MainTest {
    @Test
    fun `托盘提示显示当前歌曲且空状态回退应用名`() {
        assertEquals("NeriPlayer", trayTooltip(null))
        val song = SongItem(1L, "歌曲", "歌手", "专辑", 2L, 1_000L, null)
        assertEquals("歌曲 · 歌手", trayTooltip(song))
    }

    @Test
    fun `托盘菜单字体可以显示全部中文操作`() {
        assertTrue(resolveWindowsTrayFont().canDisplayUpTo("显示窗口播放暂停上一首下一首退出") < 0)
    }
}

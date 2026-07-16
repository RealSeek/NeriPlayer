package api.netease

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NeteaseCoverUrlTest {
    private val service = NeteaseService()

    @Test
    fun `封面尺寸参数会安全追加或替换`() {
        assertEquals(
            "https://p1.music.126.net/cover.jpg?param=160y160",
            service.getCoverUrl("https://p1.music.126.net/cover.jpg", 160)
        )
        assertEquals(
            "https://p1.music.126.net/cover.jpg?quality=90&param=512y512",
            service.getCoverUrl("https://p1.music.126.net/cover.jpg?quality=90", 512)
        )
        assertEquals(
            "https://p1.music.126.net/cover.jpg?param=256y256",
            service.getCoverUrl("https://p1.music.126.net/cover.jpg?param=64y64", 256)
        )
    }

    @Test
    fun `空封面地址不会生成无效参数地址`() {
        assertNull(service.getCoverUrl(null))
        assertNull(service.getCoverUrl("  "))
    }
}

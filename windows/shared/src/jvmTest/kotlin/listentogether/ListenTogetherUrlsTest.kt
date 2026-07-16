package listentogether

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ListenTogetherUrlsTest {
    @Test
    fun `服务器地址规范化保留合法子路径`() {
        assertEquals(
            "https://example.test/worker",
            " HTTPS://example.test/worker/ ".normalizedListenTogetherBaseUrlOrNull()
        )
        assertNull("ftp://example.test".normalizedListenTogetherBaseUrlOrNull())
        assertNull("https://user@example.test".normalizedListenTogetherBaseUrlOrNull())
        assertNull("https://example.test?token=x".normalizedListenTogetherBaseUrlOrNull())
    }

    @Test
    fun `邀请链接可以从普通文本中解析`() {
        val link = buildListenTogetherInvite(
            roomId = "AB23CD",
            inviter = "测试User9",
            baseUrl = "https://example.test/worker"
        )
        val parsed = parseListenTogetherInvite("邀请你一起听：$link")

        assertEquals("AB23CD", parsed?.roomId)
        assertEquals("测试User9", parsed?.inviter)
        assertEquals("https://example.test/worker", parsed?.baseUrl)
        assertTrue(buildListenTogetherWebSocketUrl(parsed!!.baseUrl!!, parsed.roomId, "a+b")
            .startsWith("wss://example.test/worker/api/rooms/AB23CD/ws?token="))
    }
}

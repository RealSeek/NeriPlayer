package moe.ouom.neriplayer.desktop.ui.component

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URI
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull

class RemoteCoverImageTest {
    @Test
    fun `Bilibili 图床请求携带来源页`() {
        val headers = coverImageRequestHeaders(URI("https://i0.hdslb.com/bfs/archive/test.jpg"))

        assertEquals("https://www.bilibili.com/", headers["Referer"])
    }

    @Test
    fun `其他来源图片不会伪造 Bilibili 来源页`() {
        val headers = coverImageRequestHeaders(URI("https://p1.music.126.net/test.jpg"))

        assertFalse(headers.containsKey("Referer"))
    }

    @Test
    fun `HTTP 图片可以下载并解码为封面位图`() {
        val png = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="
        )
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/cover.png") { exchange ->
            exchange.responseHeaders.add("Content-Type", "image/png")
            exchange.sendResponseHeaders(200, png.size.toLong())
            exchange.responseBody.use { it.write(png) }
        }
        server.start()
        try {
            val bitmap = CoverImageLoader.load("http://127.0.0.1:${server.address.port}/cover.png")

            assertNotNull(bitmap)
            assertEquals(1, bitmap.width)
            assertEquals(1, bitmap.height)
        } finally {
            server.stop(0)
        }
    }
}

package api.netease

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class NeteaseServiceMockEngineTest {
    @Test
    fun `登录 Cookie 搜索和播放 URL 契约保持兼容`() = runBlocking {
        val requests = mutableListOf<HttpRequestData>()
        val engine = MockEngine { request ->
            requests += request
            when (request.url.encodedPath) {
                "/" -> respond(
                    content = "{}",
                    status = HttpStatusCode.OK,
                    headers = Headers.build {
                        append(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                        append(HttpHeaders.SetCookie, "NMTID=anonymous-id; Domain=music.163.com; Path=/")
                        append(HttpHeaders.SetCookie, "__csrf=csrf-token; Domain=music.163.com; Path=/")
                    }
                )

                "/weapi/cloudsearch/get/web" -> respondJson(
                    """{"code":200,"result":{"songs":[{"id":1,"name":"测试歌曲","ar":[{"id":2,"name":"测试歌手"}],"al":{"id":3,"name":"测试专辑","picUrl":"https://example.test/cover.jpg"},"dt":123000,"pop":100.0}],"songCount":1}}"""
                )

                "/weapi/song/enhance/player/url" -> respondJson(
                    """{"code":200,"data":[{"id":1,"url":"https://example.test/song.mp3","br":320000,"size":1024,"code":200}]}"""
                )

                else -> error("未处理的测试请求：${request.url}")
            }
        }
        val client = HttpClient(engine)
        val service = NeteaseService(client)

        try {
            service.setLoginCookies(mapOf("MUSIC_U" to "login-token"))
            service.warmUpSession()

            val (songs, total) = service.searchSongs("测试").getOrThrow()
            assertEquals(1, total)
            assertEquals(100.0, songs.single().pop)
            assertEquals("测试歌手", service.extractArtistNames(songs.single()))

            val songUrl = service.getSongUrl(1L).getOrThrow()
            assertNotNull(songUrl)
            assertTrue(service.isSongPlayable(songUrl))
            assertEquals(320000, songUrl.br)

            val searchRequest = requests.first { it.url.encodedPath == "/weapi/cloudsearch/get/web" }
            val cookieHeader = searchRequest.headers[HttpHeaders.Cookie].orEmpty()
            assertContains(cookieHeader, "MUSIC_U=login-token")
            assertContains(cookieHeader, "NMTID=anonymous-id")
            assertEquals("csrf-token", searchRequest.url.parameters["csrf_token"])
            assertTrue(service.isLoggedIn())

            service.logout()
            assertFalse(service.isLoggedIn())
        } finally {
            service.close()
            client.close()
        }
    }

    @Test
    fun `业务风控错误会作为搜索失败返回`() = runBlocking {
        val client = HttpClient(MockEngine { respondJson("""{"code":50000005}""") })
        val service = NeteaseService(client)
        try {
            val result = service.searchSongs("测试")
            assertTrue(result.isFailure)
            assertContains(result.exceptionOrNull()?.message.orEmpty(), "Invalid search response")
        } finally {
            service.close()
            client.close()
        }
    }

    @Test
    fun `二维码确认后登录 Cookie 会进入持久会话`() = runBlocking {
        val engine = MockEngine { request ->
            when (request.url.encodedPath) {
                "/weapi/login/qrcode/unikey" -> respondJson(
                    """{"code":200,"unikey":"qr-key"}"""
                )

                "/weapi/login/qrcode/client/login" -> respond(
                    content = """{"code":803,"message":"授权登录成功"}""",
                    status = HttpStatusCode.OK,
                    headers = Headers.build {
                        append(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                        append(HttpHeaders.SetCookie, "MUSIC_U=qr-login-token; Domain=music.163.com; Path=/")
                        append(HttpHeaders.SetCookie, "__csrf=qr-csrf; Domain=music.163.com; Path=/")
                    }
                )

                else -> error("未处理的测试请求：${request.url}")
            }
        }
        val client = HttpClient(engine)
        val service = NeteaseService(client)

        try {
            val session = service.createQrLogin().getOrThrow()
            assertEquals("qr-key", session.key)
            assertContains(session.qrContent, "codekey=qr-key")

            val check = service.checkQrLogin(session.key).getOrThrow()
            assertTrue(check.isConfirmed)
            assertEquals("qr-login-token", check.cookies["MUSIC_U"])
            assertTrue(service.isLoggedIn())
        } finally {
            service.close()
            client.close()
        }
    }

    private fun io.ktor.client.engine.mock.MockRequestHandleScope.respondJson(content: String) = respond(
        content = content,
        status = HttpStatusCode.OK,
        headers = Headers.build {
            append(HttpHeaders.ContentType, ContentType.Application.Json.toString())
        }
    )
}

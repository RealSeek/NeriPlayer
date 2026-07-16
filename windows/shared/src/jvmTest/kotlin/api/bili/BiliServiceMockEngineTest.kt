package api.bili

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
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class BiliServiceMockEngineTest {
    @Test
    fun `二维码确认会累积 Cookie 并建立登录会话`() = runBlocking {
        val client = HttpClient(MockEngine { request ->
            when (request.url.encodedPath) {
                "/x/passport-login/web/qrcode/generate" -> respondJson(
                    """{"code":0,"data":{"qrcode_key":"qr-key","url":"https://passport.test/qr"}}""",
                    Headers.build {
                        append(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                        append(HttpHeaders.SetCookie, "buvid3=device-id; Path=/; HttpOnly")
                    }
                )
                "/x/passport-login/web/qrcode/poll" -> {
                    assertEquals("qr-key", request.url.parameters["qrcode_key"])
                    assertContains(request.headers[HttpHeaders.Cookie].orEmpty(), "buvid3=device-id")
                    respondJson(
                        """{"code":0,"data":{"code":0,"message":""}}""",
                        Headers.build {
                            append(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                            append(HttpHeaders.SetCookie, "SESSDATA=login-token; Path=/; HttpOnly")
                            append(HttpHeaders.SetCookie, "bili_jct=csrf-token; Path=/")
                        }
                    )
                }
                else -> error("未处理的测试请求：${request.url}")
            }
        })
        val service = BiliService(client)
        try {
            val session = service.createQrLogin().getOrThrow()
            assertEquals("qr-key", session.key)
            val result = service.checkQrLogin(session.key).getOrThrow()
            assertTrue(result.isConfirmed)
            assertEquals("login-token", result.cookies["SESSDATA"])
            assertEquals("csrf-token", result.cookies["bili_jct"])
            assertTrue(service.hasLoginCookies())
        } finally {
            client.close()
        }
    }

    @Test
    fun `搜索和 DASH 音频解析会携带签名请求头与 Cookie`() = runBlocking {
        val requests = mutableListOf<HttpRequestData>()
        val client = HttpClient(MockEngine { request ->
            requests += request
            when (request.url.encodedPath) {
                "/x/web-interface/nav" -> respondJson(navResponse())
                "/x/web-interface/wbi/search/type" -> respondJson(
                    """{"code":0,"data":{"result":[{"type":"video","aid":123,"bvid":"BV1test","title":"<em class=\"keyword\">测试</em>音乐","author":"测试UP","pic":"//example.test/cover.jpg","duration":"03:21"}]}}"""
                )
                "/x/player/pagelist" -> respondJson(
                    """{"code":0,"data":[{"cid":456,"part":"测试分P"}]}"""
                )
                "/x/player/wbi/playurl" -> respondJson(
                    """{"code":0,"data":{"dash":{"audio":[{"baseUrl":"https://audio.test/low.m4s","backupUrl":[],"bandwidth":64000,"mimeType":"audio/mp4"},{"base_url":"https://audio.test/high.m4s","backup_url":["https://backup.test/high.m4s"],"bandwidth":192000,"mime_type":"audio/mp4"}],"dolby":null,"flac":null}}}"""
                )
                else -> error("未处理的测试请求：${request.url}")
            }
        })
        val service = BiliService(
            httpClient = client,
            initialCookies = mapOf("SESSDATA" to "login-token"),
            nowSeconds = { 1_700_000_000L }
        )

        try {
            val video = service.searchVideos("测试").getOrThrow().single()
            assertEquals("测试音乐", video.title)
            assertEquals(201, video.durationSec)
            assertEquals("https://example.test/cover.jpg", video.coverUrl)

            val audio = service.resolveBestAudio(video).getOrThrow()
            assertEquals(456L, audio.cid)
            assertEquals("https://audio.test/high.m4s", audio.url)
            assertEquals(listOf("https://backup.test/high.m4s"), audio.backupUrls)
            assertEquals(192, audio.bitrateKbps)

            val searchRequest = requests.first { it.url.encodedPath.endsWith("/search/type") }
            assertEquals("1700000000", searchRequest.url.parameters["wts"])
            assertNotNull(searchRequest.url.parameters["w_rid"])
            assertContains(searchRequest.headers[HttpHeaders.Cookie].orEmpty(), "SESSDATA=login-token")
            assertEquals(BiliService.REFERER, searchRequest.headers[HttpHeaders.Referrer])
            assertEquals(BiliService.WEB_USER_AGENT, searchRequest.headers[HttpHeaders.UserAgent])
            assertTrue(service.hasCookies())
        } finally {
            service.close()
            client.close()
        }
    }

    @Test
    fun `空 DASH 字段会安全回退到 durl`() = runBlocking {
        val client = HttpClient(MockEngine { request ->
            when (request.url.encodedPath) {
                "/x/web-interface/nav" -> respondJson(navResponse())
                "/x/player/pagelist" -> respondJson("""{"code":0,"data":[{"cid":9,"part":"单P"}]}""")
                "/x/player/wbi/playurl" -> respondJson(
                    """{"code":0,"data":{"dash":null,"durl":[{"url":"https://audio.test/fallback.mp4","backup_url":null}]}}"""
                )
                else -> error("未处理的测试请求：${request.url}")
            }
        })
        val service = BiliService(client, nowSeconds = { 1L })
        try {
            val source = service.resolveBestAudio(
                BiliSearchVideo(1L, "BVfallback", "回退", "UP", "", 10)
            ).getOrThrow()
            assertEquals("https://audio.test/fallback.mp4", source.url)
            assertTrue(source.backupUrls.isEmpty())
            assertEquals("audio/mp4", source.mimeType)
        } finally {
            client.close()
        }
    }

    private fun navResponse(): String =
        """{"code":0,"data":{"wbi_img":{"img_url":"https://i0.test/abcdefghijklmnopqrstuvwxyzABCDEF.png","sub_url":"https://i0.test/GHIJKLMNOPQRSTUVWXYZ0123456789abcd.png"}}}"""

    private fun io.ktor.client.engine.mock.MockRequestHandleScope.respondJson(
        content: String,
        headers: Headers = Headers.build {
            append(HttpHeaders.ContentType, ContentType.Application.Json.toString())
        }
    ) = respond(
        content = content,
        status = HttpStatusCode.OK,
        headers = headers
    )
}

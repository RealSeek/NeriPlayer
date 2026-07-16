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
    fun `歌词优先使用安卓同款公开接口`() = runBlocking {
        val requests = mutableListOf<HttpRequestData>()
        val client = HttpClient(MockEngine { request ->
            requests += request
            when (request.url.encodedPath) {
                "/api/song/lyric" -> respondJson(
                    """{"code":200,"lrc":{"version":1,"lyric":"[00:01.00]测试歌词"},"tlyric":{"version":1,"lyric":"[00:01.00]Test lyric"}}"""
                )
                else -> error("公开歌词成功后不应继续请求 EAPI：${request.url}")
            }
        })
        val service = NeteaseService(client)

        try {
            val lyric = service.getLyric(17282443L).getOrThrow()

            assertEquals("[00:01.00]测试歌词", lyric.lrc?.lyric)
            assertEquals("[00:01.00]Test lyric", lyric.tlyric?.lyric)
            val request = requests.single()
            assertEquals("-1", request.url.parameters["lv"])
            assertEquals("-1", request.url.parameters["yv"])
            assertEquals("17282443", request.url.parameters["id"])
        } finally {
            service.close()
            client.close()
        }
    }

    @Test
    fun `推荐排行榜与歌单详情会映射为统一歌单模型`() = runBlocking {
        val client = HttpClient(MockEngine { request ->
            when (request.url.encodedPath) {
                "/weapi/personalized/playlist" -> respondJson(
                    """{"code":200,"result":[{"id":101,"name":"每日推荐","picUrl":"https://cover.test/recommend.jpg","playCount":1234,"trackCount":20}]}"""
                )
                "/weapi/toplist/detail" -> respondJson(
                    """{"code":200,"list":[{"id":202,"name":"飙升榜","coverImgUrl":"https://cover.test/top.jpg","playCount":5678,"trackCount":100,"specialType":10}]}"""
                )
                "/api/v6/playlist/detail" -> respondJson(
                    """{"code":200,"playlist":{"id":202,"name":"飙升榜","coverImgUrl":"https://cover.test/top.jpg","trackCount":1,"tracks":[{"id":303,"name":"榜单歌曲","ar":[{"id":0,"name":null,"tns":[],"alias":[]}],"al":{"id":2,"name":null,"picUrl":"https://cover.test/song.jpg"},"dt":180000}]}}"""
                )
                else -> error("未处理的测试请求：${request.url}")
            }
        })
        val service = NeteaseService(client)
        try {
            val recommended = service.getRecommendedPlaylists().getOrThrow().single()
            assertEquals(101L, recommended.id)
            assertEquals("https://cover.test/recommend.jpg", recommended.coverImgUrl)
            assertEquals(20, recommended.trackCount)

            val toplist = service.getToplists().getOrThrow().single()
            assertEquals(202L, toplist.id)
            assertEquals(10, toplist.specialType)

            val detail = service.getPlaylistDetail(toplist.id).getOrThrow()
            assertEquals("榜单歌曲", detail.tracks.single().name)
            assertEquals(180_000L, detail.tracks.single().dt)
            assertEquals("未知歌手", service.extractArtistNames(detail.tracks.single()))
            assertEquals("", detail.tracks.single().al?.name)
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

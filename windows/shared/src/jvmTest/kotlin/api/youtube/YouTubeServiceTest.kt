package api.youtube

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class YouTubeServiceTest {
    @Test
    fun `搜索解析与 Cookie 状态通过后端契约传递`() = runBlocking {
        val backend = FakeBackend()
        val service = YouTubeService(backend)
        service.setCookies(mapOf("SAPISID" to "secret"))

        val result = service.searchVideos("测试").getOrThrow().single()
        val audio = service.resolveBestAudio(result.videoId).getOrThrow()

        assertEquals("video-id", result.videoId)
        assertEquals("https://audio.test/stream", audio.url)
        assertEquals("audio/webm", audio.mimeType)
        assertEquals(mapOf("SAPISID" to "secret"), service.getCookies())
        assertTrue(service.hasCookies())
        service.clearCookies()
        assertTrue(service.getCookies().isEmpty())
    }

    @Test
    fun `只持久化稳定 Cookie 并识别登录会话`() {
        val service = YouTubeService(FakeBackend())
        service.setCookies(
            mapOf(
                "SAPISID" to "secret",
                "__Secure-3PSIDCC" to "session",
                "temporary_page_cookie" to "discard"
            )
        )

        assertEquals("secret", service.getCookies()["SAPISID"])
        assertEquals("session", service.getCookies()["__Secure-3PSIDCC"])
        assertFalse(service.getCookies().containsKey("temporary_page_cookie"))
        assertTrue(service.hasLoginCookies())
    }

    @Test
    fun `Bootstrap 页面会识别登录和会话信号`() {
        assertTrue(parseYouTubeBootstrapLoggedIn("""{"LOGGED_IN":true}"""))
        assertTrue(parseYouTubeBootstrapLoggedIn("""{"DELEGATED_SESSION_ID":"delegate"}"""))
        assertFalse(parseYouTubeBootstrapLoggedIn("""{"LOGGED_IN":false}"""))
    }

    @Test
    fun `仅有安全会话时间戳 Cookie 不会误判为登录`() {
        val service = YouTubeService(FakeBackend())
        service.setCookies(mapOf("__Secure-3PSIDTS" to "session-token"))

        assertFalse(service.hasLoginCookies())
    }

    @Test
    fun `作用域 Cookie 只会匹配对应 YouTube 域`() {
        val auth = YouTubeAuthBundle(
            cookies = listOf(
                YouTubeAuthCookie("SAPISID", "music", ".youtube.com"),
                YouTubeAuthCookie("SID", "google", ".google.com")
            ),
            loggedIn = true
        )

        assertEquals("SAPISID=music", auth.cookieHeaderFor("https://music.youtube.com/"))
        assertEquals("SID=google", auth.cookieHeaderFor("https://accounts.google.com/"))
    }

    @Test
    fun `鉴权请求使用捕获的 Origin 和账号索引并动态签名`() {
        val auth = YouTubeAuthBundle(
            cookies = listOf(
                YouTubeAuthCookie("SAPISID", "music-secret", ".youtube.com"),
                YouTubeAuthCookie("SID", "google-secret", ".google.com")
            ),
            origin = "https://music.youtube.com",
            xGoogAuthUser = "2",
            loggedIn = true
        )

        val headers = buildYouTubeAuthHeaders(
            auth,
            "https://music.youtube.com/youtubei/v1/search",
            nowEpochSeconds = 1_700_000_000L
        )

        assertEquals("SAPISID=music-secret", headers["Cookie"])
        assertEquals("https://music.youtube.com", headers["Origin"])
        assertEquals("2", headers["X-Goog-AuthUser"])
        assertTrue(headers["Authorization"].orEmpty().startsWith("SAPISIDHASH 1700000000_"))
        assertFalse(headers["Cookie"].orEmpty().contains("google-secret"))
    }

    @Test
    fun `YouTube Music bootstrap 从 ytcfg 读取动态客户端配置`() {
        val bootstrap = parseYouTubeMusicBootstrap(
            html = """<script>ytcfg.set({
                "INNERTUBE_API_KEY":"test-key",
                "INNERTUBE_CLIENT_VERSION":"1.20260715.01.00",
                "VISITOR_DATA":"visitor-data",
                "SESSION_INDEX":2,
                "DATASYNC_ID":"sync-id||user-session"
            });</script>""",
            userAgent = "test-agent"
        )

        assertEquals("test-key", bootstrap.apiKey)
        assertEquals("1.20260715.01.00", bootstrap.clientVersion)
        assertEquals("visitor-data", bootstrap.visitorData)
        assertEquals("2", bootstrap.sessionIndex)
        assertEquals("user-session", bootstrap.userSessionId)
    }

    @Test
    fun `YouTube Music 歌曲搜索响应解析完整元数据`() {
        val root = Json.parseToJsonElement(searchResponseFixture()) as JsonObject
        val video = parseYouTubeMusicSearchResults(root).single()

        assertEquals("kffacxfA7G4", video.videoId)
        assertEquals("Baby", video.title)
        assertEquals("Justin Bieber", video.uploader)
        assertEquals("https://cover.test/544", video.coverUrl)
        assertEquals(216L, video.durationSec)
        assertEquals("https://music.youtube.com/watch?v=kffacxfA7G4", video.webpageUrl)
    }

    @Test
    fun `YouTube Music player 选择最高码率直连音频`() {
        val root = Json.parseToJsonElement(
            """{
                "playabilityStatus":{"status":"OK"},
                "videoDetails":{
                    "title":"Baby",
                    "author":"Justin Bieber",
                    "lengthSeconds":"216",
                    "thumbnail":{"thumbnails":[
                        {"url":"https://cover.test/120","width":120,"height":120},
                        {"url":"https://cover.test/544","width":544,"height":544}
                    ]}
                },
                "streamingData":{"adaptiveFormats":[
                    {"mimeType":"video/mp4","url":"https://video.test/stream","bitrate":900000},
                    {"mimeType":"audio/webm; codecs=\"opus\"","signatureCipher":"url=https%3A%2F%2Faudio.test%2Fcipher&s=encrypted","bitrate":160000},
                    {"mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","url":"https://audio.test/low?expire=2000000000","bitrate":128000,"contentLength":"1000","approxDurationMs":"216000"},
                    {"mimeType":"audio/webm; codecs=\"opus\"","url":"https://audio.test/high?expire=2000000001","bitrate":160000,"contentLength":"1200","approxDurationMs":"216001"}
                ]}
            }"""
        ) as JsonObject

        val audio = parseYouTubeMusicPlayableAudio(root, "kffacxfA7G4")

        assertEquals("https://audio.test/high?expire=2000000001", audio.url)
        assertEquals("audio/webm", audio.mimeType)
        assertEquals(160, audio.bitrateKbps)
        assertEquals(216_001L, audio.durationMs)
        assertEquals("Baby", audio.title)
        assertEquals("Justin Bieber", audio.uploader)
        assertEquals("https://cover.test/544", audio.coverUrl)
        assertEquals(2_000_000_001_000L, audio.expiresAt)
    }

    @Test
    fun `YouTube Music 资料库歌单和详情歌曲会从 browse 响应解析`() {
        val root = Json.parseToJsonElement(
            """{
                "contents":{"sectionListRenderer":{"contents":[
                    {"musicCarouselShelfRenderer":{"contents":[
                        {"musicTwoRowItemRenderer":{
                            "title":{"runs":[{"text":"我的播放列表"}]},
                            "subtitle":{"runs":[{"text":"测试用户"},{"text":" · 12 首歌曲"}]},
                            "thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[
                                {"url":"https://cover.test/120","width":120,"height":120},
                                {"url":"https://cover.test/544","width":544,"height":544}
                            ]}}},
                            "navigationEndpoint":{"browseEndpoint":{"browseId":"VLPLlibrary"}}
                        }}
                    ]}},
                    {"musicPlaylistShelfRenderer":{"contents":[
                        {"musicResponsiveListItemRenderer":{
                            "flexColumns":[
                                {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"歌单歌曲"}]}}},
                                {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"测试歌手","navigationEndpoint":{"browseEndpoint":{"browseId":"UCartist"}}},{"text":" • "},{"text":"测试专辑","navigationEndpoint":{"browseEndpoint":{"browseId":"MPREalbum"}}},{"text":" • 3:05"}]}}}
                            ],
                            "fixedColumns":[{"musicResponsiveListItemFixedColumnRenderer":{"text":{"runs":[{"text":"3:05"}]}}}],
                            "thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"https://cover.test/song","width":320,"height":320}]}}},
                            "overlay":{"musicItemThumbnailOverlayRenderer":{"content":{"musicPlayButtonRenderer":{"playNavigationEndpoint":{"watchEndpoint":{"videoId":"video-track"}}}}}}
                        }}
                    ]}}
                ]}}
            }"""
        ) as JsonObject

        val playlist = parseYouTubeMusicPlaylists(root).single()
        assertEquals("VLPLlibrary", playlist.browseId)
        assertEquals("PLlibrary", playlist.playlistId)
        assertEquals("我的播放列表", playlist.title)
        assertEquals(12, playlist.trackCount)
        assertEquals("https://cover.test/544", playlist.coverUrl)

        val track = parseYouTubeMusicPlaylistTracks(root).single()
        assertEquals("video-track", track.videoId)
        assertEquals("歌单歌曲", track.title)
        assertEquals("测试歌手", track.uploader)
        assertEquals(185L, track.durationSec)
        assertEquals("RDmix", normalizePlaylistBrowseId("RDmix"))
        assertEquals("OLAKalbum", normalizePlaylistBrowseId("OLAKalbum"))
    }

    @Test
    fun `YouTube Music 搜索使用原版 WEB_REMIX 协议`() = runBlocking {
        val requests = mutableListOf<okhttp3.Request>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests += request
            val body = if (request.method == "GET") {
                """<script>ytcfg.set({"INNERTUBE_API_KEY":"test-key","INNERTUBE_CLIENT_VERSION":"1.20260715.01.00","VISITOR_DATA":"visitor-data","SESSION_INDEX":0,"DATASYNC_ID":"sync-id||user-session"});</script>"""
            } else {
                searchResponseFixture()
            }
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
        try {
            val auth = YouTubeAuthBundle(
                cookies = listOf(YouTubeAuthCookie("SAPISID", "secret", ".youtube.com")),
                xGoogAuthUser = "0",
                loggedIn = true
            )
            val searchClient = YouTubeMusicSearchClient(
                client = client,
                authProvider = { auth },
                bootstrapOrigins = listOf("https://music.youtube.com")
            )

            val result = searchClient.search("baby").single()
            val searchRequest = requests.last()
            val requestBody = searchRequest.body!!.let { body ->
                val buffer = okio.Buffer()
                body.writeTo(buffer)
                buffer.readUtf8()
            }

            assertEquals("kffacxfA7G4", result.videoId)
            assertEquals("67", searchRequest.header("X-YouTube-Client-Name"))
            assertEquals("1.20260715.01.00", searchRequest.header("X-YouTube-Client-Version"))
            assertEquals("https://music.youtube.com", searchRequest.header("Origin"))
            assertTrue(searchRequest.header("Authorization").orEmpty().startsWith("SAPISIDHASH "))
            assertTrue(searchRequest.header("Authorization").orEmpty().endsWith("_u"))
            assertContains(requestBody, "\"clientName\":\"WEB_REMIX\"")
            assertContains(requestBody, "\"params\":\"EgWKAQIIAWoMEA4QChADEAQQCRAF\"")
            assertContains(requestBody, "\"query\":\"baby\"")
        } finally {
            client.dispatcher.executorService.shutdown()
            client.connectionPool.evictAll()
        }
    }

    @Test
    fun `搜索超时会返回明确错误而不是永久等待`() = runBlocking {
        val backend = object : YouTubeExtractorBackend {
            private var auth = YouTubeAuthBundle()

            override suspend fun search(keyword: String): List<YouTubeSearchVideo> {
                delay(5_000L)
                return emptyList()
            }

            override suspend fun resolve(videoId: String): YouTubeAudioSource = error("本测试不会解析音频")

            override fun setAuth(auth: YouTubeAuthBundle) {
                this.auth = auth
            }

            override fun getAuth(): YouTubeAuthBundle = auth
        }

        val result = YouTubeService(backend, searchTimeoutMs = 20L).searchVideos("baby")

        assertTrue(result.isFailure)
        assertContains(result.exceptionOrNull()?.message.orEmpty(), "搜索超时")
    }

    @Test
    fun `YouTube 代理优先使用环境配置且不影响其他平台`() {
        val directSelector = object : ProxySelector() {
            override fun select(uri: URI?) = listOf(Proxy.NO_PROXY)
            override fun connectFailed(uri: URI?, socketAddress: SocketAddress?, error: IOException?) = Unit
        }
        val selector = YouTubeProxySelector(
            systemSelector = directSelector,
            environment = mapOf("HTTPS_PROXY" to "http://127.0.0.1:7890"),
            localProxyPorts = emptyList()
        )

        val youtubeProxy = selector.select(URI("https://music.youtube.com/")).first()
        val thumbnailProxy = selector.select(URI("https://i.ytimg.com/vi/test/maxresdefault.jpg")).first()
        val bilibiliProxy = selector.select(URI("https://www.bilibili.com/")).first()

        assertEquals(Proxy.Type.HTTP, youtubeProxy.type())
        assertEquals(Proxy.Type.HTTP, thumbnailProxy.type())
        assertEquals(InetSocketAddress.createUnresolved("127.0.0.1", 7890), youtubeProxy.address())
        assertEquals(InetSocketAddress.createUnresolved("127.0.0.1", 7890), thumbnailProxy.address())
        assertEquals(Proxy.NO_PROXY, bilibiliProxy)
    }

    private class FakeBackend : YouTubeExtractorBackend {
        private var auth = YouTubeAuthBundle()

        override suspend fun search(keyword: String) = listOf(
            YouTubeSearchVideo("video-id", "测试视频", "测试频道", "https://cover.test", 123L, "https://youtu.be/video-id")
        )

        override suspend fun resolve(videoId: String) = YouTubeAudioSource(
            videoId,
            "测试视频",
            "测试频道",
            "https://cover.test",
            123_000L,
            "https://audio.test/stream",
            "audio/webm",
            128,
            9_999_999L
        )

        override fun setAuth(auth: YouTubeAuthBundle) {
            this.auth = auth
        }

        override fun getAuth(): YouTubeAuthBundle = auth
    }

    private fun searchResponseFixture(): String = """
        {
          "contents": {
            "tabbedSearchResultsRenderer": {
              "tabs": [{
                "tabRenderer": {
                  "content": {
                    "sectionListRenderer": {
                      "contents": [{
                        "musicShelfRenderer": {
                          "contents": [{
                            "musicResponsiveListItemRenderer": {
                              "flexColumns": [
                                {
                                  "musicResponsiveListItemFlexColumnRenderer": {
                                    "text": {"runs": [{"text": "Baby"}]}
                                  }
                                },
                                {
                                  "musicResponsiveListItemFlexColumnRenderer": {
                                    "text": {"runs": [
                                      {"text": "歌曲"},
                                      {"text": " • "},
                                      {"text": "Justin Bieber", "navigationEndpoint": {"browseEndpoint": {"browseId": "UC-test"}}},
                                      {"text": " • "},
                                      {"text": "My Worlds", "navigationEndpoint": {"browseEndpoint": {"browseId": "MPRE-test"}}},
                                      {"text": " • "},
                                      {"text": "3:36"}
                                    ]}
                                  }
                                }
                              ],
                              "fixedColumns": [{
                                "musicResponsiveListItemFixedColumnRenderer": {
                                  "text": {"runs": [{"text": "3:36"}]}
                                }
                              }],
                              "thumbnail": {
                                "musicThumbnailRenderer": {
                                  "thumbnail": {
                                    "thumbnails": [
                                      {"url": "https://cover.test/120", "width": 120, "height": 120},
                                      {"url": "https://cover.test/544", "width": 544, "height": 544}
                                    ]
                                  }
                                }
                              },
                              "navigationEndpoint": {
                                "watchEndpoint": {"videoId": "not-the-play-button-video"}
                              },
                              "overlay": {
                                "musicItemThumbnailOverlayRenderer": {
                                  "content": {
                                    "musicPlayButtonRenderer": {
                                      "playNavigationEndpoint": {
                                        "watchEndpoint": {"videoId": "kffacxfA7G4"}
                                      }
                                    }
                                  }
                                }
                              }
                            }
                          }]
                        }
                      }]
                    }
                  }
                }
              }]
            }
          }
        }
    """.trimIndent()
}

package sync

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import kotlinx.coroutines.runBlocking
import model.SongItem
import model.PlaybackStats
import model.TrackPlaybackStats
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class JvmSyncTransportsTest {
    @Test
    fun `GitHub 使用 SHA 条件更新并合并远端曲库`() = runBlocking {
        val requests = mutableListOf<HttpRequestData>()
        val remoteDocument = LibrarySyncCodec.encode(
            LibrarySyncDocument(
                deviceId = "remote",
                updatedAt = 1L,
                songs = listOf(song(2L, "remote"))
            )
        )
        val engine = MockEngine { request ->
            requests += request
            if (request.method == HttpMethod.Get) {
                respond(
                    """{"sha":"old-sha","content":"${Base64.getEncoder().encodeToString(remoteDocument.encodeToByteArray())}"}""",
                    HttpStatusCode.OK,
                    Headers.build { append(HttpHeaders.ContentType, "application/json") }
                )
            } else {
                respond(
                    """{"content":{"sha":"new-sha"}}""",
                    HttpStatusCode.OK,
                    Headers.build { append(HttpHeaders.ContentType, "application/json") }
                )
            }
        }
        val client = HttpClient(engine)
        val transport = GitHubSyncTransport(
            owner = "owner",
            repository = "repo",
            remotePath = "sync/library.json",
            branch = "main",
            token = "secret-token",
            httpClient = client
        )

        try {
            val outcome = LibrarySyncCoordinator(transport, "local", nowMillis = { 2L })
                .synchronize(listOf(song(1L, "local")))

            assertEquals(2, outcome.songs.size)
            assertEquals("new-sha", outcome.remoteRevision)
            val getRequest = requests.first()
            assertEquals("main", getRequest.url.parameters["ref"])
            assertEquals("Bearer secret-token", getRequest.headers[HttpHeaders.Authorization])
            val putBody = (requests.last().body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
            assertContains(putBody, "old-sha")
        } finally {
            transport.close()
            client.close()
        }
    }

    @Test
    fun `WebDAV 使用 ETag 条件上传`() = runBlocking {
        val requests = mutableListOf<HttpRequestData>()
        val document = LibrarySyncCodec.encode(
            LibrarySyncDocument(deviceId = "remote", updatedAt = 1L, songs = emptyList())
        )
        val engine = MockEngine { request ->
            requests += request
            if (request.method == HttpMethod.Get) {
                respond(document, HttpStatusCode.OK, Headers.build { append(HttpHeaders.ETag, "etag-1") })
            } else {
                respond("", HttpStatusCode.NoContent, Headers.build { append(HttpHeaders.ETag, "etag-2") })
            }
        }
        val client = HttpClient(engine)
        val transport = WebDavSyncTransport(
            serverUrl = "https://dav.example.test/root",
            remotePath = "neriplayer/library.json",
            username = "user",
            password = "password",
            httpClient = client
        )

        try {
            val outcome = LibrarySyncCoordinator(transport, "local").synchronize(listOf(song(1L, "local")))

            assertEquals("etag-2", outcome.remoteRevision)
            val putRequest = requests.last()
            assertEquals("etag-1", putRequest.headers[HttpHeaders.IfMatch])
            assertTrue(putRequest.headers[HttpHeaders.Authorization].orEmpty().startsWith("Basic "))
        } finally {
            transport.close()
            client.close()
        }
    }

    @Test
    fun `GitHub 条件冲突后重新下载并使用新 SHA 重试`() = runBlocking {
        val requests = mutableListOf<HttpRequestData>()
        var getCount = 0
        var putCount = 0
        val engine = MockEngine { request ->
            requests += request
            if (request.method == HttpMethod.Get) {
                getCount += 1
                val document = LibrarySyncCodec.encode(
                    LibrarySyncDocument(
                        deviceId = "remote",
                        updatedAt = getCount.toLong(),
                        songs = listOf(song(getCount.toLong() + 10L, "remote-$getCount"))
                    )
                )
                respond(
                    """{"sha":"sha-$getCount","content":"${Base64.getEncoder().encodeToString(document.encodeToByteArray())}"}""",
                    HttpStatusCode.OK,
                    Headers.build { append(HttpHeaders.ContentType, "application/json") }
                )
            } else {
                putCount += 1
                if (putCount == 1) respond("conflict", HttpStatusCode.Conflict)
                else respond(
                    """{"content":{"sha":"final-sha"}}""",
                    HttpStatusCode.OK,
                    Headers.build { append(HttpHeaders.ContentType, "application/json") }
                )
            }
        }
        val client = HttpClient(engine)
        val transport = GitHubSyncTransport("owner", "repo", "sync.json", "main", "token", client)
        try {
            val outcome = LibrarySyncCoordinator(transport, "local", nowMillis = { 10L })
                .synchronize(listOf(song(1L, "local")))

            assertEquals("final-sha", outcome.remoteRevision)
            assertEquals(2, getCount)
            assertEquals(2, putCount)
            val finalBody = (requests.last().body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
            assertContains(finalBody, "sha-2")
        } finally {
            client.close()
        }
    }

    @Test
    fun `WebDAV 412 会作为同步冲突抛出`() = runBlocking {
        val client = HttpClient(MockEngine { request ->
            if (request.method == HttpMethod.Get) {
                respond(
                    LibrarySyncCodec.encode(LibrarySyncDocument(deviceId = "remote", updatedAt = 1L)),
                    HttpStatusCode.OK,
                    Headers.build { append(HttpHeaders.ETag, "etag") }
                )
            } else {
                respond("conflict", HttpStatusCode.PreconditionFailed)
            }
        })
        val transport = WebDavSyncTransport("https://dav.example.test", "sync.json", "user", "password", client)
        try {
            val error = runCatching {
                LibrarySyncCoordinator(transport, "local", maxConflictRetries = 0)
                    .synchronize(emptyList())
            }.exceptionOrNull()

            assertTrue(error is RemoteSyncConflictException)
            assertEquals(412, (error as RemoteSyncConflictException).statusCode)
        } finally {
            client.close()
        }
    }

    @Test
    fun `旧文档 playbackStats 会迁移为远端设备分片`() = runBlocking {
        val legacyStats = PlaybackStats(
            tracks = listOf(TrackPlaybackStats("legacy", song(9L, "legacy"), playCount = 5L, listenedMs = 50L))
        )
        val legacyContent = LibrarySyncCodec.encode(
            LibrarySyncDocument(
                version = 1,
                deviceId = "legacy-device",
                updatedAt = 7L,
                legacyPlaybackStats = legacyStats
            )
        )
        val transport = object : RemoteSyncTransport {
            override suspend fun download() = RemoteSyncDocument(legacyContent, "revision")
            override suspend fun upload(content: String, expectedRevision: String?) = "new-revision"
            override fun close() = Unit
        }

        val outcome = LibrarySyncCoordinator(transport, "local-device", nowMillis = { 8L })
            .synchronize(LibrarySyncState())

        assertEquals(5L, outcome.playbackStats.totalPlayCount)
        assertEquals(2, outcome.statsByDevice.size)
    }

    private fun song(id: Long, key: String) = SongItem(
        id = id,
        name = "歌曲$id",
        artist = "歌手",
        album = "专辑",
        albumId = 1L,
        durationMs = 1_000L,
        coverUrl = null,
        sourceStableKey = key
    )
}

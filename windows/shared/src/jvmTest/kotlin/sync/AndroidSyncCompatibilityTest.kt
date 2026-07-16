package sync

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.runBlocking
import model.Playlist
import model.SongItem
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AndroidSyncCompatibilityTest {
    @Test
    fun `安卓 JSON 和省流格式可以完整往返`() {
        val data = androidData()

        assertEquals(data, AndroidSyncCodec.decode(AndroidSyncCodec.encode(data, binary = false), binary = false))
        assertEquals(data, AndroidSyncCodec.decode(AndroidSyncCodec.encode(data, binary = true), binary = true))
    }

    @Test
    fun `Windows 合并时保留安卓专属同步字段`() = runBlocking {
        val remote = androidData()
        val transport = CapturingTransport(AndroidSyncCodec.encode(remote, binary = false))
        val localSong = song(2L, "Windows 歌曲")
        val localState = LibrarySyncState(
            songs = listOf(localSong),
            playlists = listOf(Playlist(2L, "Windows 歌单", listOf(localSong), modifiedAt = 2L))
        )

        val outcome = AndroidLibrarySyncCoordinator(
            transport = transport,
            deviceId = "windows-device",
            nowMillis = { 3L }
        ).synchronize(localState)

        val uploaded = AndroidSyncCodec.decode(transport.uploadedContent!!, binary = false)
        assertEquals(remote.favoritePlaylists, uploaded.favoritePlaylists)
        assertEquals(remote.syncLog, uploaded.syncLog)
        assertEquals(remote.recentPlayDeletions, uploaded.recentPlayDeletions)
        assertEquals(remote.playlistSongDeletions, uploaded.playlistSongDeletions)
        assertEquals(setOf(1L, 2L), uploaded.playlists.filterNot { it.isDeleted }.map { it.id }.toSet())
        assertEquals(2, outcome.playlists.size)
    }

    @Test
    fun `只有 Token 时会自动创建默认私有仓库`() = runBlocking {
        val requests = mutableListOf<HttpRequestData>()
        val client = HttpClient(MockEngine { request ->
            requests += request
            when (request.url.encodedPath) {
                "/user" -> respond(
                    """{"login":"tester"}""",
                    HttpStatusCode.OK,
                    Headers.build { append(HttpHeaders.ContentType, "application/json") }
                )
                "/repos/tester/neriplayer-backup" -> respond("", HttpStatusCode.NotFound)
                "/user/repos" -> respond(
                    """{"name":"neriplayer-backup","full_name":"tester/neriplayer-backup","owner":{"login":"tester"},"default_branch":"trunk","private":true}""",
                    HttpStatusCode.Created,
                    Headers.build { append(HttpHeaders.ContentType, "application/json") }
                )
                else -> error("未预期的请求：${request.url}")
            }
        })

        try {
            val result = resolveGitHubRepository(token = "secret-token", httpClient = client)

            assertEquals(GitHubRepositoryConfiguration("tester", "neriplayer-backup", "trunk"), result)
            assertEquals(listOf(HttpMethod.Get, HttpMethod.Get, HttpMethod.Post), requests.map { it.method })
            assertTrue(requests.all { it.headers[HttpHeaders.Authorization] == "Bearer secret-token" })
        } finally {
            client.close()
        }
    }

    @Test
    fun `远端只有 JSON 时继续写回 JSON`() = runBlocking {
        val requests = mutableListOf<HttpRequestData>()
        val remoteContent = AndroidSyncCodec.encode(androidData(), binary = false)
        val client = HttpClient(MockEngine { request ->
            requests += request
            when {
                request.method == HttpMethod.Get && request.url.encodedPath.endsWith("/backup.bin") ->
                    respond("", HttpStatusCode.NotFound)
                request.method == HttpMethod.Get && request.url.encodedPath.endsWith("/backup.json") ->
                    respond(
                        """{"sha":"json-sha","content":"${Base64.getEncoder().encodeToString(remoteContent.encodeToByteArray())}"}""",
                        HttpStatusCode.OK,
                        Headers.build { append(HttpHeaders.ContentType, "application/json") }
                    )
                request.method == HttpMethod.Put && request.url.encodedPath.endsWith("/backup.json") ->
                    respond(
                        """{"content":{"sha":"new-sha"}}""",
                        HttpStatusCode.OK,
                        Headers.build { append(HttpHeaders.ContentType, "application/json") }
                    )
                else -> error("未预期的请求：${request.method} ${request.url}")
            }
        })
        val transport = AndroidGitHubSyncTransport("owner", "repo", "main", "token", client)

        try {
            val downloaded = transport.download()
            assertFalse(transport.usesBinaryFormat)
            assertEquals(remoteContent, downloaded?.content)
            assertEquals("new-sha", transport.upload(downloaded!!.content, downloaded.revision))
            assertTrue(requests.last().url.encodedPath.endsWith("/backup.json"))
        } finally {
            transport.close()
            client.close()
        }
    }

    private fun androidData(): AndroidSyncData {
        val syncSong = AndroidSyncSong(id = 1L, name = "安卓歌曲", artist = "歌手", album = "专辑")
        return AndroidSyncData(
            deviceId = "android-device",
            deviceName = "Android",
            lastModified = 1L,
            playlists = listOf(AndroidSyncPlaylist(1L, "安卓歌单", listOf(syncSong), 1L, 1L)),
            favoritePlaylists = listOf(AndroidSyncFavoritePlaylist(9L, "收藏歌单", songs = listOf(syncSong))),
            recentPlays = listOf(AndroidSyncRecentPlay(1L, syncSong, 1L, "android-device")),
            syncLog = listOf(AndroidSyncLogEntry(1L, "android-device", AndroidSyncAction.ADD_SONG, 1L, 1L)),
            recentPlayDeletions = listOf(AndroidSyncRecentPlayDeletion(8L, "专辑", null, 1L, "android-device")),
            playlistSongDeletions = listOf(AndroidSyncPlaylistSongDeletion(1L, 8L, "专辑", null, 1L, "android-device"))
        )
    }

    private fun song(id: Long, name: String) = SongItem(
        id = id,
        name = name,
        artist = "歌手",
        album = "专辑",
        albumId = id,
        durationMs = 60_000L,
        coverUrl = null,
        mediaUri = "https://example.test/$id"
    )

    private class CapturingTransport(
        private val remoteContent: String
    ) : FormatAwareRemoteSyncTransport {
        override val usesBinaryFormat: Boolean = false
        var uploadedContent: String? = null

        override suspend fun download(): RemoteSyncDocument = RemoteSyncDocument(remoteContent, "old-sha")

        override suspend fun upload(content: String, expectedRevision: String?): String {
            assertEquals("old-sha", expectedRevision)
            uploadedContent = content
            return "new-sha"
        }

        override fun close() = Unit
    }
}

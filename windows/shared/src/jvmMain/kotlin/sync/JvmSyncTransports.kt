package sync

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart
import io.ktor.http.isSuccess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.Base64

class GitHubSyncTransport(
    owner: String,
    repository: String,
    private val remotePath: String,
    private val branch: String,
    private val token: String,
    httpClient: HttpClient? = null
) : RemoteSyncTransport {
    private val ownsClient = httpClient == null
    private val client = httpClient ?: defaultSyncHttpClient()
    private val json = Json { ignoreUnknownKeys = true }
    private val contentUrl: String

    init {
        require(owner.matches(Regex("[A-Za-z0-9_.-]+"))) { "GitHub owner 格式无效" }
        require(repository.matches(Regex("[A-Za-z0-9_.-]+"))) { "GitHub repository 格式无效" }
        require(remotePath.isNotBlank()) { "GitHub 远端路径不能为空" }
        require(branch.isNotBlank()) { "GitHub 分支不能为空" }
        require(token.isNotBlank()) { "GitHub Token 不能为空" }
        val encodedPath = remotePath.trim('/').split('/').joinToString("/") { it.encodeURLPathPart() }
        contentUrl = "https://api.github.com/repos/$owner/$repository/contents/$encodedPath"
    }

    override suspend fun download(): RemoteSyncDocument? {
        val response = client.get(contentUrl) {
            githubHeaders()
            parameter("ref", branch)
        }
        if (response.status == HttpStatusCode.NotFound) return null
        check(response.status.isSuccess()) {
            "GitHub 下载失败 HTTP ${response.status.value}"
        }
        val body = json.parseToJsonElement(response.bodyAsText()).jsonObject
        val encodedContent = body["content"]?.jsonPrimitive?.content
            ?: error("GitHub 响应缺少 content")
        val revision = body["sha"]?.jsonPrimitive?.content
        val decoded = Base64.getDecoder().decode(encodedContent.filterNot(Char::isWhitespace)).decodeToString()
        return RemoteSyncDocument(decoded, revision)
    }

    override suspend fun upload(content: String, expectedRevision: String?): String? {
        val payload = buildJsonObject {
            put("message", "NeriPlayer Windows library sync")
            put("content", Base64.getEncoder().encodeToString(content.encodeToByteArray()))
            put("branch", branch)
            expectedRevision?.let { put("sha", it) }
        }
        val response = client.put(contentUrl) {
            githubHeaders()
            contentType(ContentType.Application.Json)
            setBody(payload.toString())
        }
        if (response.status == HttpStatusCode.Conflict || response.status == HttpStatusCode.PreconditionFailed) {
            throw RemoteSyncConflictException(
                response.status.value,
                "GitHub 同步冲突 HTTP ${response.status.value}"
            )
        }
        check(response.status.isSuccess()) {
            "GitHub 上传失败 HTTP ${response.status.value}"
        }
        return json.parseToJsonElement(response.bodyAsText())
            .jsonObject["content"]
            ?.jsonObject
            ?.get("sha")
            ?.jsonPrimitive
            ?.content
    }

    override fun close() {
        if (ownsClient) client.close()
    }

    private fun io.ktor.client.request.HttpRequestBuilder.githubHeaders() {
        header(HttpHeaders.Authorization, "Bearer $token")
        header(HttpHeaders.Accept, "application/vnd.github+json")
        header("X-GitHub-Api-Version", "2022-11-28")
        header(HttpHeaders.UserAgent, "NeriPlayer-Windows")
    }
}

class WebDavSyncTransport(
    serverUrl: String,
    remotePath: String,
    username: String,
    password: String,
    httpClient: HttpClient? = null
) : RemoteSyncTransport {
    private val ownsClient = httpClient == null
    private val client = httpClient ?: defaultSyncHttpClient()
    private val authorization = "Basic " + Base64.getEncoder()
        .encodeToString("$username:$password".encodeToByteArray())
    private val remoteUrl = serverUrl.trimEnd('/') + "/" + remotePath.trim('/')
        .split('/')
        .joinToString("/") { it.encodeURLPathPart() }

    init {
        require(serverUrl.startsWith("https://") || serverUrl.startsWith("http://")) {
            "WebDAV 地址必须以 http:// 或 https:// 开头"
        }
        require(remotePath.isNotBlank()) { "WebDAV 远端路径不能为空" }
        require(username.isNotBlank()) { "WebDAV 用户名不能为空" }
    }

    override suspend fun download(): RemoteSyncDocument? {
        val response = client.get(remoteUrl) {
            header(HttpHeaders.Authorization, authorization)
        }
        if (response.status == HttpStatusCode.NotFound) return null
        check(response.status.isSuccess()) {
            "WebDAV 下载失败 HTTP ${response.status.value}"
        }
        return RemoteSyncDocument(response.bodyAsText(), response.headers[HttpHeaders.ETag])
    }

    override suspend fun upload(content: String, expectedRevision: String?): String? {
        val response = client.put(remoteUrl) {
            header(HttpHeaders.Authorization, authorization)
            if (expectedRevision == null) {
                header(HttpHeaders.IfNoneMatch, "*")
            } else {
                header(HttpHeaders.IfMatch, expectedRevision)
            }
            contentType(ContentType.Application.Json)
            setBody(content)
        }
        if (response.status == HttpStatusCode.Conflict || response.status == HttpStatusCode.PreconditionFailed) {
            throw RemoteSyncConflictException(
                response.status.value,
                "WebDAV 同步冲突 HTTP ${response.status.value}"
            )
        }
        check(response.status.isSuccess()) {
            "WebDAV 上传失败 HTTP ${response.status.value}"
        }
        return response.headers[HttpHeaders.ETag]
    }

    override fun close() {
        if (ownsClient) client.close()
    }
}

data class LibrarySyncOutcome(
    val songs: List<model.SongItem>,
    val playlists: List<model.Playlist> = emptyList(),
    val history: List<model.PlayedEntry> = emptyList(),
    val playbackStats: model.PlaybackStats = model.PlaybackStats(),
    val statsByDevice: List<SyncDevicePlaybackStats> = emptyList(),
    val tombstones: List<SyncTombstone> = emptyList(),
    val remoteRevision: String?,
    val localOnlyCount: Int,
    val remoteOnlyCount: Int,
    val mergedCount: Int,
    val playlistCount: Int = playlists.size,
    val historyCount: Int = history.size,
    val tombstoneCount: Int = tombstones.size
)

class LibrarySyncCoordinator(
    private val transport: RemoteSyncTransport,
    private val deviceId: String,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val maxConflictRetries: Int = 2
) {
    suspend fun synchronize(localSongs: List<model.SongItem>): LibrarySyncOutcome {
        return synchronize(LibrarySyncState(songs = localSongs))
    }

    suspend fun synchronize(localState: LibrarySyncState): LibrarySyncOutcome {
        val updatedAt = nowMillis()
        val preparedLocal = localState.copy(
            statsByDevice = rebaseLocalStatsShard(
                aggregate = localState.playbackStats,
                existingShards = localState.statsByDevice,
                deviceId = deviceId,
                updatedAt = updatedAt
            )
        )
        var attempt = 0
        while (true) {
            val remote = transport.download()
            val remoteDocument = remote?.let { LibrarySyncCodec.decode(it.content) }
            val remoteState = remoteDocument?.toState() ?: LibrarySyncState()
            val songMerge = mergeLibraries(preparedLocal.songs, remoteState.songs)
            val merged = mergeSyncStates(preparedLocal, remoteState)
            val document = LibrarySyncDocument(
                deviceId = deviceId,
                updatedAt = updatedAt,
                songs = merged.songs,
                playlists = merged.playlists,
                history = merged.history,
                statsByDevice = merged.statsByDevice,
                tombstones = merged.tombstones
            )
            try {
                val revision = transport.upload(LibrarySyncCodec.encode(document), remote?.revision)
                return LibrarySyncOutcome(
                    songs = merged.songs,
                    playlists = merged.playlists,
                    history = merged.history,
                    playbackStats = merged.playbackStats,
                    statsByDevice = merged.statsByDevice,
                    tombstones = merged.tombstones,
                    remoteRevision = revision,
                    localOnlyCount = songMerge.localOnlyCount,
                    remoteOnlyCount = songMerge.remoteOnlyCount,
                    mergedCount = songMerge.mergedCount
                )
            } catch (conflict: RemoteSyncConflictException) {
                if (attempt >= maxConflictRetries) throw conflict
                attempt += 1
            }
        }
    }
}

private fun LibrarySyncDocument.toState(): LibrarySyncState {
    val legacyStats = legacyPlaybackStats
    val migratedShards = if (statsByDevice.isEmpty() && legacyStats != null) {
        listOf(SyncDevicePlaybackStats(deviceId, updatedAt, legacyStats))
    } else {
        statsByDevice
    }
    val aggregateStats = aggregatePlaybackStats(migratedShards)
    return LibrarySyncState(
        songs = songs,
        playlists = playlists,
        history = history,
        playbackStats = aggregateStats,
        statsByDevice = migratedShards,
        tombstones = tombstones
    )
}

internal fun defaultSyncHttpClient(): HttpClient = HttpClient(OkHttp) {
    install(HttpTimeout) {
        requestTimeoutMillis = 30_000L
        connectTimeoutMillis = 15_000L
        socketTimeoutMillis = 30_000L
    }
}

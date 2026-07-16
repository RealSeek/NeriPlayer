package api.youtube

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Dispatcher as OkHttpDispatcher
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.IOException
import java.net.URI
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

data class YouTubeSearchVideo(
    val videoId: String,
    val title: String,
    val uploader: String,
    val coverUrl: String,
    val durationSec: Long,
    val webpageUrl: String
)

data class YouTubeRemotePlaylist(
    val browseId: String,
    val playlistId: String,
    val title: String,
    val subtitle: String,
    val coverUrl: String,
    val trackCount: Int?
)

data class YouTubeAudioSource(
    val videoId: String,
    val title: String,
    val uploader: String,
    val coverUrl: String,
    val durationMs: Long,
    val url: String,
    val mimeType: String,
    val bitrateKbps: Int,
    val expiresAt: Long?
)

internal interface YouTubeExtractorBackend : AutoCloseable {
    suspend fun search(keyword: String): List<YouTubeSearchVideo>
    suspend fun resolve(videoId: String): YouTubeAudioSource
    suspend fun libraryPlaylists(): List<YouTubeRemotePlaylist> = emptyList()
    suspend fun homePlaylists(limit: Int): List<YouTubeRemotePlaylist> = emptyList()
    suspend fun playlistTracks(browseId: String): List<YouTubeSearchVideo> = emptyList()
    fun setAuth(auth: YouTubeAuthBundle)
    fun getAuth(): YouTubeAuthBundle
    suspend fun verifyLogin(): Boolean = getAuth().isUsable()
    override fun close() = Unit
}

class YouTubeService internal constructor(
    private val backend: YouTubeExtractorBackend,
    private val searchTimeoutMs: Long = DEFAULT_SEARCH_TIMEOUT_MS
) : AutoCloseable {
    constructor() : this(NewPipeYouTubeBackend())

    suspend fun searchVideos(keyword: String): Result<List<YouTubeSearchVideo>> = try {
        require(keyword.isNotBlank()) { "搜索关键词不能为空" }
        Result.success(withTimeout(searchTimeoutMs) { backend.search(keyword.trim()) })
    } catch (error: TimeoutCancellationException) {
        Result.failure(IOException("YouTube 搜索超时，请检查网络后重试", error))
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        Result.failure(error)
    }

    suspend fun resolveBestAudio(videoId: String): Result<YouTubeAudioSource> = runCatching {
        require(videoId.isNotBlank()) { "YouTube videoId 为空" }
        backend.resolve(videoId)
    }

    suspend fun getLibraryPlaylists(): Result<List<YouTubeRemotePlaylist>> = runCatching {
        check(hasLoginCookies()) { "请先登录 YouTube Music" }
        backend.libraryPlaylists()
    }

    suspend fun getHomePlaylists(limit: Int = 24): Result<List<YouTubeRemotePlaylist>> = runCatching {
        check(hasLoginCookies()) { "请先登录 YouTube Music" }
        backend.homePlaylists(limit.coerceIn(1, 50))
    }

    suspend fun getPlaylistTracks(browseId: String): Result<List<YouTubeSearchVideo>> = runCatching {
        require(browseId.isNotBlank()) { "YouTube Music 歌单 browseId 为空" }
        backend.playlistTracks(browseId)
    }

    fun setAuth(auth: YouTubeAuthBundle) = backend.setAuth(auth.sanitized())

    fun getAuth(): YouTubeAuthBundle = backend.getAuth()

    fun setCookies(cookies: Map<String, String>) = setAuth(YouTubeAuthBundle.fromLegacyCookies(cookies))

    fun getCookies(): Map<String, String> = backend.getAuth().legacyCookieMap()

    fun hasCookies(): Boolean = backend.getAuth().cookies.isNotEmpty()

    fun hasLoginCookies(): Boolean = backend.getAuth().hasLoginCookies()

    fun isLoggedIn(): Boolean = backend.getAuth().isUsable()

    suspend fun verifyLogin(): Result<Boolean> = runCatching { backend.verifyLogin() }

    fun clearCookies() = backend.setAuth(YouTubeAuthBundle())

    override fun close() = backend.close()

    companion object {
        const val WEB_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
        const val REFERER = "https://www.youtube.com/"
        private const val DEFAULT_SEARCH_TIMEOUT_MS = 30_000L
    }
}

private class NewPipeYouTubeBackend : YouTubeExtractorBackend {
    private val downloader = SHARED_YOUTUBE_DOWNLOADER

    override suspend fun search(keyword: String): List<YouTubeSearchVideo> = downloader.searchMusic(keyword)

    override suspend fun resolve(videoId: String): YouTubeAudioSource = withContext(Dispatchers.IO) {
        val innertubeResult = runCatching { downloader.resolveMusicAudio(videoId) }
        innertubeResult.getOrNull()?.let { return@withContext it }
        ensureNewPipeInitialized()
        val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId")
        val stream = info.audioStreams
            .asSequence()
            .filter(AudioStream::isUrl)
            .filter { it.content.isNotBlank() }
            .sortedWith(
                compareByDescending<AudioStream> { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
                    .thenByDescending { it.averageBitrate }
                    .thenByDescending { it.bitrate }
            )
            .firstOrNull()
            ?: throw IOException(
                "YouTube 未返回可播放音频流；Innertube：${innertubeResult.exceptionOrNull()?.message.orEmpty().ifBlank { "未知错误" }}"
            )
        YouTubeAudioSource(
            videoId = videoId,
            title = info.name.orEmpty().ifBlank { "未命名视频" },
            uploader = info.uploaderName.orEmpty().ifBlank { "未知频道" },
            coverUrl = info.thumbnails.maxByOrNull { it.width * it.height }?.url.orEmpty(),
            durationMs = info.duration.coerceAtLeast(0L) * 1_000L,
            url = stream.content,
            mimeType = stream.format?.mimeType ?: "audio/webm",
            bitrateKbps = sequenceOf(stream.averageBitrate, stream.bitrate)
                .firstOrNull { it > 0 }
                ?.let { (it + 500) / 1_000 }
                ?: 0,
            expiresAt = parseExpiryMillis(stream.content)
        )
    }

    override suspend fun libraryPlaylists(): List<YouTubeRemotePlaylist> =
        downloader.libraryPlaylists()

    override suspend fun homePlaylists(limit: Int): List<YouTubeRemotePlaylist> =
        downloader.homePlaylists(limit)

    override suspend fun playlistTracks(browseId: String): List<YouTubeSearchVideo> =
        downloader.playlistTracks(browseId)

    override fun setAuth(auth: YouTubeAuthBundle) = downloader.setAuth(auth)

    override fun getAuth(): YouTubeAuthBundle = downloader.getAuth()

    override suspend fun verifyLogin(): Boolean = withContext(Dispatchers.IO) {
        downloader.verifyLogin()
    }

    override fun close() = Unit
}

private class YouTubeOkHttpDownloader : Downloader(), AutoCloseable {
    @Volatile
    private var auth = YouTubeAuthBundle()
    private val client = OkHttpClient.Builder()
        .dispatcher(
            OkHttpDispatcher(
                Executors.newCachedThreadPool { runnable ->
                    Thread(runnable, "NeriPlayer-YouTube").apply { isDaemon = true }
                }
            )
        )
        .followRedirects(true)
        .followSslRedirects(true)
        .proxySelector(YouTubeProxySelector())
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()
    private val musicSearchClient = YouTubeMusicSearchClient(client, ::getAuth)

    fun setAuth(value: YouTubeAuthBundle) {
        auth = value.sanitized()
        musicSearchClient.clearBootstrapCache()
    }

    fun getAuth(): YouTubeAuthBundle = auth

    suspend fun searchMusic(keyword: String): List<YouTubeSearchVideo> = musicSearchClient.search(keyword)

    suspend fun resolveMusicAudio(videoId: String): YouTubeAudioSource = musicSearchClient.resolveAudio(videoId)

    suspend fun libraryPlaylists(): List<YouTubeRemotePlaylist> = musicSearchClient.getLibraryPlaylists()

    suspend fun homePlaylists(limit: Int): List<YouTubeRemotePlaylist> = musicSearchClient.getHomePlaylists(limit)

    suspend fun playlistTracks(browseId: String): List<YouTubeSearchVideo> =
        musicSearchClient.getPlaylistTracks(browseId)

    fun verifyLogin(): Boolean {
        if (!auth.hasLoginCookies()) return false
        return listOf("https://music.youtube.com/", "https://www.youtube.com/").any { url ->
            runCatching {
                val builder = okhttp3.Request.Builder()
                    .url(url)
                    .header("Cache-Control", "no-cache")
                    .header("Pragma", "no-cache")
                    .get()
                applyYouTubeHeaders(builder, url)
                client.newCall(builder.build()).execute().use { response ->
                    response.isSuccessful && parseYouTubeBootstrapLoggedIn(response.body?.string().orEmpty())
                }
            }.getOrDefault(false)
        }
    }

    override fun execute(request: Request): Response {
        val method = request.httpMethod().uppercase(Locale.ROOT)
        val builder = okhttp3.Request.Builder().url(request.url())
        request.headers().forEach { (name, values) -> values.forEach { builder.addHeader(name, it) } }
        val host = URI(request.url()).host.orEmpty().lowercase(Locale.ROOT)
        if (isTrustedYouTubeHost(host)) applyYouTubeHeaders(builder, request.url())

        when (method) {
            "GET" -> builder.get()
            "HEAD" -> builder.head()
            "POST" -> {
                val contentType = builder.build().header("Content-Type")
                    ?.toMediaTypeOrNull()
                    ?: "application/json".toMediaTypeOrNull()
                builder.post((request.dataToSend() ?: ByteArray(0)).toRequestBody(contentType))
            }
            else -> throw IOException("NewPipe 不支持请求方法：$method")
        }

        client.newCall(builder.build()).execute().use { response ->
            val responseHeaders = linkedMapOf<String, List<String>>()
            response.headers.names().forEach { name -> responseHeaders[name] = response.headers.values(name) }
            return Response(
                response.code,
                response.message,
                responseHeaders,
                response.body?.string().orEmpty(),
                response.request.url.toString()
            )
        }
    }

    private fun applyYouTubeHeaders(builder: okhttp3.Request.Builder, url: String) {
        val currentAuth = auth
        if (builder.build().header("User-Agent").isNullOrBlank()) {
            builder.header("User-Agent", currentAuth.userAgent.ifBlank { YouTubeService.WEB_USER_AGENT })
        }
        buildYouTubeAuthHeaders(currentAuth, url).forEach(builder::header)
    }

    override fun close() {
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }
}

internal fun isTrustedYouTubeHost(host: String): Boolean =
    host == "youtu.be" || host.endsWith(".youtu.be") ||
        host == "youtube.com" || host.endsWith(".youtube.com") ||
        host == "youtube-nocookie.com" || host.endsWith(".youtube-nocookie.com") ||
        host == "googlevideo.com" || host.endsWith(".googlevideo.com") ||
        host == "googleapis.com" || host.endsWith(".googleapis.com")

private fun parseExpiryMillis(url: String): Long? = runCatching {
    URI(url).rawQuery.orEmpty().split('&').firstNotNullOfOrNull { parameter ->
        val separator = parameter.indexOf('=')
        if (separator <= 0 || parameter.substring(0, separator) != "expire") null
        else parameter.substring(separator + 1).toLongOrNull()?.times(1_000L)
    }
}.getOrNull()

private fun sha1(value: String): String = MessageDigest.getInstance("SHA-1")
    .digest(value.encodeToByteArray())
    .joinToString("") { "%02x".format(it) }

internal fun parseYouTubeBootstrapLoggedIn(html: String): Boolean {
    if (Regex("\\\"LOGGED_IN\\\"\\s*:\\s*true", RegexOption.IGNORE_CASE).containsMatchIn(html)) return true
    return listOf("DELEGATED_SESSION_ID", "USER_SESSION_ID").any { key ->
        Regex("\\\"$key\\\"\\s*:\\s*\\\"[^\\\"]+\\\"").containsMatchIn(html)
    }
}

private val NEW_PIPE_LOCK = Any()
@Volatile
private var newPipeInitialized = false

private val SHARED_YOUTUBE_DOWNLOADER = YouTubeOkHttpDownloader()

private fun ensureNewPipeInitialized() {
    if (newPipeInitialized) return
    synchronized(NEW_PIPE_LOCK) {
        if (!newPipeInitialized) {
            NewPipe.init(SHARED_YOUTUBE_DOWNLOADER, Localization("zh", "CN"))
            newPipeInitialized = true
        }
    }
}

internal fun buildYouTubeAuthHeaders(
    auth: YouTubeAuthBundle,
    url: String,
    nowEpochSeconds: Long = System.currentTimeMillis() / 1_000L
): Map<String, String> {
    val uri = runCatching { URI(url) }.getOrNull() ?: return emptyMap()
    val host = uri.host.orEmpty().lowercase(Locale.ROOT)
    val isPageHost = host == "youtube.com" || host.endsWith(".youtube.com") ||
        host == "youtube-nocookie.com" || host.endsWith(".youtube-nocookie.com")
    val isApiHost = host == "googleapis.com" || host.endsWith(".googleapis.com")
    if (!isPageHost && !isApiHost) return emptyMap()
    val headers = linkedMapOf<String, String>()
    if (isPageHost) {
        val cookieHeader = auth.cookieHeaderFor(url).ifBlank {
            if (host.endsWith("youtube.com")) "CONSENT=YES+cb.20210328-17-p0.en+FX+667" else ""
        }
        if (cookieHeader.isNotBlank()) headers["Cookie"] = cookieHeader
    }
    val origin = auth.origin.ifBlank { YOUTUBE_MUSIC_ORIGIN }
    headers["Origin"] = origin
    headers["Referer"] = "$origin/"
    val authorization = buildYouTubeAuthorization(auth, origin, nowEpochSeconds)
        .ifBlank { auth.authorization }
    if (authorization.isNotBlank()) headers["Authorization"] = authorization
    auth.xGoogAuthUser.ifBlank { auth.sessionIndex }.takeIf { it.isNotBlank() }
        ?.let { headers["X-Goog-AuthUser"] = it }
    return headers
}

private fun buildYouTubeAuthorization(
    auth: YouTubeAuthBundle,
    origin: String,
    seconds: Long
): String {
    val values = auth.cookies.associate { it.name to it.value }
    fun token(value: String?, scheme: String): String? = value?.takeIf { it.isNotBlank() }?.let { sid ->
        val userSessionId = auth.userSessionId
        val hashInput = buildList {
            if (userSessionId.isNotBlank()) add(userSessionId)
            add(seconds.toString())
            add(sid)
            add(origin)
        }.joinToString(" ")
        val suffix = if (userSessionId.isBlank()) "" else "_u"
        "$scheme ${seconds}_${sha1(hashInput)}$suffix"
    }
    val sapisid = sequenceOf(
        values["SAPISID"],
        values["__Secure-3PAPISID"],
        values["__Secure-1PAPISID"],
        values["APISID"]
    ).firstOrNull { !it.isNullOrBlank() }
    return listOfNotNull(
        token(sapisid, "SAPISIDHASH"),
        token(values["__Secure-1PAPISID"], "SAPISID1PHASH"),
        token(values["__Secure-3PAPISID"], "SAPISID3PHASH")
    ).joinToString(" ")
}

package api.youtube

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.util.Locale
import java.util.TimeZone
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val MUSIC_ORIGIN = "https://music.youtube.com"
private const val WEB_ORIGIN = "https://www.youtube.com"
private const val WEB_REMIX_CLIENT_NAME = "WEB_REMIX"
private const val WEB_REMIX_CLIENT_NAME_NUMBER = "67"
private const val SONG_SEARCH_PARAMS = "EgWKAQIIAWoMEA4QChADEAQQCRAF"
private const val SEARCH_RESULT_LIMIT = 30
private const val SEARCH_PAGE_LIMIT = 10
private const val BROWSE_PAGE_LIMIT = 20
private const val LIBRARY_PLAYLISTS_BROWSE_ID = "FEmusic_liked_playlists"
private const val HOME_BROWSE_ID = "FEmusic_home"
private const val BOOTSTRAP_TTL_MS = 10L * 60L * 1_000L

internal data class YouTubeMusicBootstrap(
    val apiKey: String,
    val clientVersion: String,
    val visitorData: String,
    val sessionIndex: String,
    val userSessionId: String,
    val userAgent: String,
    val fetchedAtMs: Long = System.currentTimeMillis()
)

internal class YouTubeMusicSearchClient(
    private val client: OkHttpClient,
    private val authProvider: () -> YouTubeAuthBundle,
    private val musicOrigin: String = MUSIC_ORIGIN,
    private val bootstrapOrigins: List<String> = listOf(MUSIC_ORIGIN, WEB_ORIGIN)
) {
    @Volatile
    private var cachedBootstrap: YouTubeMusicBootstrap? = null

    fun clearBootstrapCache() {
        cachedBootstrap = null
    }

    suspend fun search(keyword: String, limit: Int = SEARCH_RESULT_LIMIT): List<YouTubeSearchVideo> {
        val requestedLimit = limit.coerceAtLeast(1)
        var bootstrap = bootstrap()
        var locale = preferredLocale()
        var lastError: IOException? = null

        for (candidate in listOf(locale, YouTubeMusicRequestLocale("zh-CN", "JP")).distinct()) {
            try {
                return searchPages(keyword, requestedLimit, bootstrap, candidate)
            } catch (error: IOException) {
                lastError = error
                clearBootstrapCache()
                bootstrap = bootstrap()
                locale = candidate
            }
        }
        throw lastError ?: IOException("YouTube Music 搜索失败")
    }

    suspend fun resolveAudio(videoId: String): YouTubeAudioSource {
        var bootstrap = bootstrap()
        var lastError: IOException? = null
        for (locale in listOf(preferredLocale(), YouTubeMusicRequestLocale("zh-CN", "JP")).distinct()) {
            try {
                return parseYouTubeMusicPlayableAudio(requestPlayer(videoId, bootstrap, locale), videoId)
            } catch (error: IOException) {
                lastError = error
                clearBootstrapCache()
                bootstrap = bootstrap()
            }
        }
        throw lastError ?: IOException("YouTube Music 未返回可播放音频")
    }

    suspend fun getLibraryPlaylists(): List<YouTubeRemotePlaylist> {
        check(authProvider().hasLoginCookies()) { "请先登录 YouTube Music" }
        return browsePlaylists(LIBRARY_PLAYLISTS_BROWSE_ID, Int.MAX_VALUE)
    }

    suspend fun getHomePlaylists(limit: Int): List<YouTubeRemotePlaylist> {
        check(authProvider().hasLoginCookies()) { "请先登录 YouTube Music" }
        return browsePlaylists(HOME_BROWSE_ID, limit.coerceAtLeast(1))
    }

    suspend fun getPlaylistTracks(browseId: String): List<YouTubeSearchVideo> {
        val normalizedBrowseId = normalizePlaylistBrowseId(browseId)
        require(normalizedBrowseId.isNotBlank()) { "YouTube Music 歌单 browseId 为空" }
        var bootstrap = bootstrap()
        val locale = preferredLocale()
        val tracks = mutableListOf<YouTubeSearchVideo>()
        var continuation: String? = null
        var page = 0
        while (page < BROWSE_PAGE_LIMIT) {
            val root = requestBrowse(normalizedBrowseId, continuation, bootstrap, locale)
            tracks += parseYouTubeMusicPlaylistTracks(root)
            continuation = findBrowseContinuation(root)
            if (continuation.isNullOrBlank()) break
            page++
            if (page > 0 && tracks.isEmpty()) {
                clearBootstrapCache()
                bootstrap = bootstrap()
            }
        }
        return tracks.distinctBy(YouTubeSearchVideo::videoId)
    }

    private suspend fun browsePlaylists(browseId: String, limit: Int): List<YouTubeRemotePlaylist> {
        var bootstrap = bootstrap()
        val locale = preferredLocale()
        val playlists = mutableListOf<YouTubeRemotePlaylist>()
        var continuation: String? = null
        var page = 0
        while (page < BROWSE_PAGE_LIMIT && playlists.size < limit) {
            val root = requestBrowse(browseId, continuation, bootstrap, locale)
            playlists += parseYouTubeMusicPlaylists(root)
            if (browseId == HOME_BROWSE_ID) break
            continuation = findBrowseContinuation(root)
            if (continuation.isNullOrBlank()) break
            page++
            if (page > 0 && playlists.isEmpty()) {
                clearBootstrapCache()
                bootstrap = bootstrap()
            }
        }
        return playlists.distinctBy(YouTubeRemotePlaylist::browseId).take(limit)
    }

    private suspend fun searchPages(
        keyword: String,
        limit: Int,
        bootstrap: YouTubeMusicBootstrap,
        locale: YouTubeMusicRequestLocale
    ): List<YouTubeSearchVideo> {
        val results = mutableListOf<YouTubeSearchVideo>()
        val seenVideoIds = linkedSetOf<String>()
        var continuation: String? = null
        var page = 0

        while (page < SEARCH_PAGE_LIMIT && results.size < limit) {
            val root = requestSearch(keyword, continuation, bootstrap, locale)
            val shelf = findSongShelf(root)
            if (page == 0 && shelf == null) {
                throw IOException("YouTube Music 搜索响应缺少歌曲结果")
            }
            parseYouTubeMusicSearchResults(root, limit - results.size).forEach { video ->
                if (seenVideoIds.add(video.videoId)) results += video
            }
            continuation = findSearchContinuation(root)
            if (continuation.isNullOrBlank()) break
            page++
        }
        return results.take(limit)
    }

    private suspend fun bootstrap(): YouTubeMusicBootstrap {
        val cached = cachedBootstrap
        if (cached != null && System.currentTimeMillis() - cached.fetchedAtMs < BOOTSTRAP_TTL_MS) {
            return cached
        }

        val auth = authProvider()
        val locale = preferredLocale()
        var lastError: IOException? = null
        for (origin in bootstrapOrigins) {
            val url = "${origin.trimEnd('/')}/"
            val builder = Request.Builder()
                .url(url)
                .header("User-Agent", auth.userAgent.ifBlank { YouTubeService.WEB_USER_AGENT })
                .header("Accept-Language", locale.acceptLanguage)
                .header("Accept", "text/html,application/xhtml+xml")
                .get()
            val signingOrigin = if (origin.contains("music.youtube.com")) MUSIC_ORIGIN else WEB_ORIGIN
            buildYouTubeAuthHeaders(auth.copy(origin = signingOrigin), url).forEach(builder::header)
            try {
                val html = executeText(builder.build())
                return parseYouTubeMusicBootstrap(
                    html = html,
                    userAgent = auth.userAgent.ifBlank { YouTubeService.WEB_USER_AGENT },
                    fallbackSessionIndex = auth.xGoogAuthUser.ifBlank { auth.sessionIndex }
                ).also { cachedBootstrap = it }
            } catch (error: IOException) {
                lastError = error
            }
        }
        throw lastError ?: IOException("无法读取 YouTube Music 初始化配置")
    }

    private suspend fun requestSearch(
        keyword: String,
        continuation: String?,
        bootstrap: YouTubeMusicBootstrap,
        locale: YouTubeMusicRequestLocale
    ): JsonObject {
        val url = "${musicOrigin.trimEnd('/')}/youtubei/v1/search".toHttpUrl().newBuilder()
            .addQueryParameter("prettyPrint", "false")
            .addQueryParameter("key", bootstrap.apiKey)
            .apply {
                continuation?.takeIf(String::isNotBlank)?.let {
                    addQueryParameter("ctoken", it)
                    addQueryParameter("continuation", it)
                }
            }
            .build()
        val body = buildJsonObject {
            put("context", buildContext(bootstrap, locale))
            put("query", keyword)
            put("params", SONG_SEARCH_PARAMS)
            continuation?.takeIf(String::isNotBlank)?.let { put("continuation", it) }
        }
        val builder = innertubeRequestBuilder(url, bootstrap, locale)
            .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))

        val responseText = executeText(builder.build())
        return runCatching { SEARCH_JSON.parseToJsonElement(responseText) as JsonObject }
            .getOrElse { throw IOException("YouTube Music 搜索响应格式无效", it) }
    }

    private suspend fun requestPlayer(
        videoId: String,
        bootstrap: YouTubeMusicBootstrap,
        locale: YouTubeMusicRequestLocale
    ): JsonObject {
        val url = "${musicOrigin.trimEnd('/')}/youtubei/v1/player".toHttpUrl().newBuilder()
            .addQueryParameter("prettyPrint", "false")
            .addQueryParameter("key", bootstrap.apiKey)
            .build()
        val body = buildJsonObject {
            put("context", buildContext(bootstrap, locale))
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
        }
        val responseText = executeText(
            innertubeRequestBuilder(url, bootstrap, locale)
                .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
        )
        return runCatching { SEARCH_JSON.parseToJsonElement(responseText) as JsonObject }
            .getOrElse { throw IOException("YouTube Music 播放响应格式无效", it) }
    }

    private suspend fun requestBrowse(
        browseId: String,
        continuation: String?,
        bootstrap: YouTubeMusicBootstrap,
        locale: YouTubeMusicRequestLocale
    ): JsonObject {
        val url = "${musicOrigin.trimEnd('/')}/youtubei/v1/browse".toHttpUrl().newBuilder()
            .addQueryParameter("prettyPrint", "false")
            .addQueryParameter("key", bootstrap.apiKey)
            .build()
        val body = buildJsonObject {
            put("context", buildContext(bootstrap, locale))
            if (continuation.isNullOrBlank()) {
                put("browseId", browseId)
            } else {
                put("continuation", continuation)
            }
        }
        val responseText = executeText(
            innertubeRequestBuilder(url, bootstrap, locale)
                .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
        )
        return runCatching { SEARCH_JSON.parseToJsonElement(responseText) as JsonObject }
            .getOrElse { throw IOException("YouTube Music 浏览响应格式无效", it) }
    }

    private fun innertubeRequestBuilder(
        url: HttpUrl,
        bootstrap: YouTubeMusicBootstrap,
        locale: YouTubeMusicRequestLocale
    ): Request.Builder {
        val currentAuth = authProvider()
        val auth = currentAuth.copy(
            origin = MUSIC_ORIGIN,
            userSessionId = bootstrap.userSessionId.ifBlank { currentAuth.userSessionId }
        )
        return Request.Builder()
            .url(url)
            .header("User-Agent", bootstrap.userAgent)
            .header("Accept-Language", locale.acceptLanguage)
            .header("Content-Type", "application/json")
            .header("X-Goog-AuthUser", bootstrap.sessionIndex)
            .header("X-YouTube-Client-Name", WEB_REMIX_CLIENT_NAME_NUMBER)
            .header("X-YouTube-Client-Version", bootstrap.clientVersion)
            .header("X-Goog-Visitor-Id", bootstrap.visitorData)
            .apply { buildYouTubeAuthHeaders(auth, url.toString()).forEach(::header) }
            .header("Origin", MUSIC_ORIGIN)
            .header("X-Origin", MUSIC_ORIGIN)
            .header("Referer", "$MUSIC_ORIGIN/")
    }

    private fun buildContext(
        bootstrap: YouTubeMusicBootstrap,
        locale: YouTubeMusicRequestLocale
    ): JsonObject = buildJsonObject {
        put("client", buildJsonObject {
            put("clientName", WEB_REMIX_CLIENT_NAME)
            put("clientVersion", bootstrap.clientVersion)
            put("hl", locale.hl)
            put("gl", locale.gl)
            put("visitorData", bootstrap.visitorData)
            put("utcOffsetMinutes", TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60_000)
            put("userAgent", bootstrap.userAgent)
            put("platform", "DESKTOP")
        })
        put("user", buildJsonObject { put("lockedSafetyMode", false) })
        put("request", buildJsonObject {
            put("internalExperimentFlags", buildJsonArray {})
            put("sessionIndex", bootstrap.sessionIndex)
        })
    }

    private suspend fun executeText(request: Request): String = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, error: IOException) {
                if (continuation.isActive) continuation.resumeWithException(error)
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use {
                        val body = it.body?.string().orEmpty()
                        if (!it.isSuccessful) {
                            throw IOException("YouTube Music 请求失败：HTTP ${it.code}")
                        }
                        if (continuation.isActive) continuation.resume(body)
                    }
                } catch (error: Throwable) {
                    if (continuation.isActive) continuation.resumeWithException(error)
                }
            }
        })
    }
}

private data class YouTubeMusicRequestLocale(val hl: String, val gl: String) {
    val acceptLanguage: String
        get() = "$hl,${gl.lowercase(Locale.ROOT)};q=0.9,en;q=0.8"
}

private fun preferredLocale(locale: Locale = Locale.getDefault()): YouTubeMusicRequestLocale {
    val country = locale.country.takeUnless { it.isBlank() || it.equals("CN", ignoreCase = true) } ?: "JP"
    val language = locale.language.ifBlank { "zh" }
    return YouTubeMusicRequestLocale(
        hl = if (language.equals("zh", ignoreCase = true)) "zh-CN" else "$language-$country",
        gl = country
    )
}

internal fun parseYouTubeMusicBootstrap(
    html: String,
    userAgent: String,
    fallbackSessionIndex: String = ""
): YouTubeMusicBootstrap {
    val source = YouTubeBootstrapSource(html)
    val dataSyncId = source.optionalString("DATASYNC_ID", "datasyncId")
    val derivedUserSessionId = dataSyncId.split("||", limit = 2).let { parts ->
        if (parts.size == 2) parts[1] else parts.firstOrNull().orEmpty()
    }
    return YouTubeMusicBootstrap(
        apiKey = source.requireString("INNERTUBE_API_KEY", "innertubeApiKey"),
        clientVersion = source.requireString(
            "INNERTUBE_CLIENT_VERSION",
            "INNERTUBE_CONTEXT_CLIENT_VERSION",
            "innertubeContextClientVersion"
        ),
        visitorData = source.requireString("VISITOR_DATA", "visitorData"),
        sessionIndex = fallbackSessionIndex.ifBlank { source.optionalString("SESSION_INDEX").ifBlank { "0" } },
        userSessionId = source.optionalString("USER_SESSION_ID").ifBlank { derivedUserSessionId },
        userAgent = userAgent
    )
}

private class YouTubeBootstrapSource(html: String) {
    private val sources = listOf(html, decodeJavascriptEscapes(html)).distinct()
    private val configuration = sources.flatMap(::extractYtcfgObjects).maxByOrNull { candidate ->
        BOOTSTRAP_FIELD_NAMES.count { candidate.findScalarDeep(it).isNullOrBlank().not() }
    }

    fun requireString(vararg fieldNames: String): String = optionalString(*fieldNames).ifBlank {
        throw IOException("YouTube Music 初始化配置缺少 ${fieldNames.first()}")
    }

    fun optionalString(vararg fieldNames: String): String {
        fieldNames.forEach { name ->
            configuration?.findScalarDeep(name)?.takeIf(String::isNotBlank)?.let { return it }
        }
        sources.forEach { source ->
            fieldNames.forEach { name ->
                val pattern = Regex(
                    "(?:[\\\"']${Regex.escape(name)}[\\\"']|\\b${Regex.escape(name)}\\b)\\s*:\\s*(?:[\\\"']([^\\\"']+)[\\\"']|([0-9]+)|(?:(true|false)))",
                    RegexOption.IGNORE_CASE
                )
                pattern.find(source)?.groupValues?.drop(1)?.firstOrNull(String::isNotBlank)?.let { return it }
            }
        }
        return ""
    }
}

private fun extractYtcfgObjects(source: String): List<JsonObject> {
    val objects = mutableListOf<JsonObject>()
    var searchStart = 0
    while (true) {
        val match = YTCFG_SET_PATTERN.find(source, searchStart) ?: break
        val objectStart = source.indexOf('{', match.range.first)
        if (objectStart < 0) break
        val objectEnd = findMatchingBrace(source, objectStart)
        if (objectEnd == null) {
            searchStart = objectStart + 1
            continue
        }
        val candidate = source.substring(objectStart, objectEnd + 1)
        runCatching { SEARCH_JSON.parseToJsonElement(candidate) as? JsonObject }.getOrNull()?.let(objects::add)
        searchStart = objectEnd + 1
    }
    return objects
}

private fun findMatchingBrace(source: String, start: Int): Int? {
    var depth = 0
    var quote = '\u0000'
    var escaped = false
    for (index in start until source.length) {
        val character = source[index]
        if (quote != '\u0000') {
            when {
                escaped -> escaped = false
                character == '\\' -> escaped = true
                character == quote -> quote = '\u0000'
            }
            continue
        }
        when (character) {
            '\"', '\'' -> quote = character
            '{' -> depth++
            '}' -> if (--depth == 0) return index
        }
    }
    return null
}

private fun decodeJavascriptEscapes(source: String): String = JAVASCRIPT_ESCAPE_PATTERN.replace(source) { match ->
    match.groupValues[1].ifBlank { match.groupValues[2] }.toInt(16).toChar().toString()
}

private fun JsonObject.findScalarDeep(fieldName: String): String? {
    (this[fieldName] as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)?.let { return it }
    values.forEach { value ->
        when (value) {
            is JsonObject -> value.findScalarDeep(fieldName)?.let { return it }
            is JsonArray -> value.forEach { item ->
                (item as? JsonObject)?.findScalarDeep(fieldName)?.let { return it }
            }
            else -> Unit
        }
    }
    return null
}

internal fun parseYouTubeMusicSearchResults(root: JsonObject, limit: Int = SEARCH_RESULT_LIMIT): List<YouTubeSearchVideo> {
    val contents = findSongShelf(root)?.array("contents") ?: return emptyList()
    return contents.mapNotNull { item ->
        val renderer = item.objectOrNull()?.objectValue("musicResponsiveListItemRenderer") ?: return@mapNotNull null
        parseSearchRenderer(renderer)
    }.distinctBy(YouTubeSearchVideo::videoId).take(limit.coerceAtLeast(1))
}

internal fun parseYouTubeMusicPlaylists(root: JsonObject): List<YouTubeRemotePlaylist> {
    val playlists = mutableListOf<YouTubeRemotePlaylist>()
    root.visitObjects { container ->
        container.objectValue("musicTwoRowItemRenderer")?.let { renderer ->
            parsePlaylistRenderer(renderer)?.let(playlists::add)
        }
        container.objectValue("musicResponsiveListItemRenderer")?.let { renderer ->
            parsePlaylistRenderer(renderer)?.let(playlists::add)
        }
    }
    return playlists.distinctBy(YouTubeRemotePlaylist::browseId)
}

internal fun parseYouTubeMusicPlaylistTracks(root: JsonObject): List<YouTubeSearchVideo> {
    val tracks = mutableListOf<YouTubeSearchVideo>()
    root.visitObjects { container ->
        container.objectValue("musicResponsiveListItemRenderer")
            ?.let(::parseSearchRenderer)
            ?.let(tracks::add)
    }
    return tracks.distinctBy(YouTubeSearchVideo::videoId)
}

private fun parsePlaylistRenderer(renderer: JsonObject): YouTubeRemotePlaylist? {
    val browseId = renderer.directPlaylistBrowseId().takeIf(String::isNotBlank) ?: return null
    val title = renderer.objectValue("title").textValue().ifBlank {
        renderer.array("flexColumns")?.objectAt(0)
            ?.objectValue("musicResponsiveListItemFlexColumnRenderer")
            ?.objectValue("text")
            .textValue()
    }
    if (title.isBlank()) return null
    val subtitle = renderer.objectValue("subtitle").textValue().ifBlank {
        renderer.array("flexColumns")?.objectAt(1)
            ?.objectValue("musicResponsiveListItemFlexColumnRenderer")
            ?.objectValue("text")
            .textValue()
    }
    return YouTubeRemotePlaylist(
        browseId = browseId,
        playlistId = browseId.removePrefix("VL"),
        title = title,
        subtitle = subtitle,
        coverUrl = renderer.objectValue("thumbnail").findThumbnailUrl(),
        trackCount = parseTrackCount(subtitle)
    )
}

private fun JsonObject.directPlaylistBrowseId(): String {
    val candidates = buildList {
        objectValue("navigationEndpoint")
            ?.objectValue("browseEndpoint")
            ?.string("browseId")
            ?.takeIf(String::isNotBlank)
            ?.let(::add)
        objectValue("title")?.array("runs").orEmpty().forEach { run ->
            run.objectOrNull()
                ?.objectValue("navigationEndpoint")
                ?.objectValue("browseEndpoint")
                ?.string("browseId")
                ?.takeIf(String::isNotBlank)
                ?.let(::add)
        }
        array("flexColumns")?.objectAt(0)
            ?.objectValue("musicResponsiveListItemFlexColumnRenderer")
            ?.objectValue("text")
            ?.array("runs")
            .orEmpty()
            .forEach { run ->
                run.objectOrNull()
                    ?.objectValue("navigationEndpoint")
                    ?.objectValue("browseEndpoint")
                    ?.string("browseId")
                    ?.takeIf(String::isNotBlank)
                    ?.let(::add)
            }
    }
    return candidates.firstOrNull(::isPlaylistBrowseId).orEmpty()
}

private fun isPlaylistBrowseId(value: String): Boolean =
    value.startsWith("VL") || value.startsWith("PL") || value.startsWith("RD") || value.startsWith("OLAK")

private fun JsonObject.visitObjects(action: (JsonObject) -> Unit) {
    action(this)
    values.forEach { value ->
        when (value) {
            is JsonObject -> value.visitObjects(action)
            is JsonArray -> value.forEach { child -> (child as? JsonObject)?.visitObjects(action) }
            else -> Unit
        }
    }
}

private fun parseTrackCount(text: String): Int? = Regex("([0-9][0-9,]*)")
    .find(text)
    ?.groupValues
    ?.getOrNull(1)
    ?.replace(",", "")
    ?.toIntOrNull()

internal fun normalizePlaylistBrowseId(value: String): String {
    val trimmed = value.trim()
    return when {
        trimmed.isBlank() || trimmed.startsWith("VL") || trimmed.startsWith("FE") ||
            trimmed.startsWith("MP") || trimmed.startsWith("RD") || trimmed.startsWith("OLAK") -> trimmed
        else -> "VL$trimmed"
    }
}

private fun findBrowseContinuation(root: JsonObject): String? {
    root.objectValue("continuationContents")?.let(::findContinuationToken)?.let { return it }
    val rendererNames = listOf(
        "musicPlaylistShelfRenderer",
        "musicPlaylistShelfContinuation",
        "musicGridRenderer",
        "gridRenderer"
    )
    rendererNames.forEach { rendererName ->
        root.findObjectValueDeep(rendererName)?.let(::findContinuationToken)?.let { return it }
    }
    return null
}

private fun JsonObject.findObjectValueDeep(name: String): JsonObject? {
    objectValue(name)?.let { return it }
    values.forEach { value ->
        when (value) {
            is JsonObject -> value.findObjectValueDeep(name)?.let { return it }
            is JsonArray -> value.forEach { child ->
                (child as? JsonObject)?.findObjectValueDeep(name)?.let { return it }
            }
            else -> Unit
        }
    }
    return null
}

private fun findContinuationToken(container: JsonObject): String? {
    var token: String? = null
    container.visitObjects { item ->
        if (token != null) return@visitObjects
        item.objectValue("continuationCommand")?.string("token")
            ?.takeIf(String::isNotBlank)
            ?.let { token = it }
        item.objectValue("nextContinuationData")?.string("continuation")
            ?.takeIf(String::isNotBlank)
            ?.let { token = token ?: it }
    }
    return token
}

internal fun parseYouTubeMusicPlayableAudio(root: JsonObject, videoId: String): YouTubeAudioSource {
    val playability = root.objectValue("playabilityStatus")
    val status = playability?.string("status").orEmpty()
    if (status != "OK") {
        val reason = playability?.string("reason").orEmpty().ifBlank { status.ifBlank { "UNKNOWN" } }
        throw IOException("YouTube Music 无法播放：$reason")
    }

    val details = root.objectValue("videoDetails")
    val fallbackDurationMs = details?.string("lengthSeconds")?.toLongOrNull()?.times(1_000L) ?: 0L
    val candidates = root.objectValue("streamingData")
        ?.array("adaptiveFormats")
        .orEmpty()
        .mapNotNull(JsonElement::objectOrNull)
        .mapNotNull { format ->
            val mimeType = format.string("mimeType").substringBefore(';').trim()
            if (!mimeType.startsWith("audio/")) return@mapNotNull null
            val url = extractPlayableFormatUrl(format).takeIf { it.startsWith("http") } ?: return@mapNotNull null
            PlayableAudioCandidate(
                url = url,
                mimeType = mimeType,
                bitrate = format.string("bitrate").toIntOrNull() ?: 0,
                contentLength = format.string("contentLength").toLongOrNull(),
                durationMs = format.string("approxDurationMs").toLongOrNull() ?: fallbackDurationMs
            )
        }
    val selected = candidates.sortedWith(
        compareByDescending<PlayableAudioCandidate> { it.contentLength != null }
            .thenByDescending { it.bitrate }
            .thenByDescending { it.contentLength ?: 0L }
            .thenByDescending(PlayableAudioCandidate::durationMs)
    ).firstOrNull() ?: throw IOException("YouTube Music 未返回可直接播放的音频格式")

    return YouTubeAudioSource(
        videoId = videoId,
        title = details?.string("title").orEmpty().ifBlank { "未命名视频" },
        uploader = details?.string("author").orEmpty().ifBlank { "未知频道" },
        coverUrl = details?.objectValue("thumbnail").findThumbnailUrl(),
        durationMs = selected.durationMs,
        url = selected.url,
        mimeType = selected.mimeType,
        bitrateKbps = if (selected.bitrate > 0) (selected.bitrate + 500) / 1_000 else 0,
        expiresAt = parseAudioExpiryMillis(selected.url)
    )
}

private data class PlayableAudioCandidate(
    val url: String,
    val mimeType: String,
    val bitrate: Int,
    val contentLength: Long?,
    val durationMs: Long
)

private fun extractPlayableFormatUrl(format: JsonObject): String {
    format.string("url").takeIf(String::isNotBlank)?.let { return it }
    val cipher = format.string("signatureCipher").ifBlank { format.string("cipher") }
    if (cipher.isBlank()) return ""
    val fields = cipher.split('&').mapNotNull { parameter ->
        val separator = parameter.indexOf('=')
        if (separator <= 0) null else {
            URLDecoder.decode(parameter.substring(0, separator), Charsets.UTF_8) to
                URLDecoder.decode(parameter.substring(separator + 1), Charsets.UTF_8)
        }
    }.toMap()
    if (!fields["s"].isNullOrBlank()) return ""
    return fields["url"].orEmpty()
}

private fun parseAudioExpiryMillis(url: String): Long? = runCatching {
    URI(url).rawQuery.orEmpty().split('&').firstNotNullOfOrNull { parameter ->
        val separator = parameter.indexOf('=')
        if (separator <= 0 || parameter.substring(0, separator) != "expire") null
        else parameter.substring(separator + 1).toLongOrNull()?.times(1_000L)
    }
}.getOrNull()

private fun parseSearchRenderer(renderer: JsonObject): YouTubeSearchVideo? {
    val videoId = extractSearchVideoId(renderer)
    val flexColumns = renderer.array("flexColumns")
    val title = flexColumns?.objectAt(0)
        ?.objectValue("musicResponsiveListItemFlexColumnRenderer")
        ?.objectValue("text")
        .textValue()
    if (videoId.isBlank() || title.isBlank()) return null

    val metadataNode = flexColumns?.objectAt(1)
        ?.objectValue("musicResponsiveListItemFlexColumnRenderer")
        ?.objectValue("text")
    val metadataRuns = metadataNode?.array("runs").orEmpty().mapNotNull(JsonElement::objectOrNull)
    val artist = metadataRuns.firstNotNullOfOrNull { run ->
        val browseId = run.objectValue("navigationEndpoint")
            ?.objectValue("browseEndpoint")
            ?.string("browseId")
            .orEmpty()
        run.string("text").takeIf { browseId.startsWith("UC") }
    }.orEmpty().ifBlank {
        metadataRuns.asSequence()
            .filterNot { run ->
                val browseId = run.objectValue("navigationEndpoint")
                    ?.objectValue("browseEndpoint")
                    ?.string("browseId")
                    .orEmpty()
                browseId.startsWith("MPRE") || browseId.contains("release_detail")
            }
            .map { it.string("text").trim() }
            .firstOrNull {
                it.isNotBlank() && !isSeparator(it) && !isTypeLabel(it) &&
                    !looksLikeDuration(it) && !looksLikeSearchStat(it)
            }
            .orEmpty()
    }.ifBlank { metadataNode.textValue() }
    val durationText = findDuration(renderer)
    val coverUrl = renderer.objectValue("thumbnail").findThumbnailUrl()

    return YouTubeSearchVideo(
        videoId = videoId,
        title = title,
        uploader = artist.ifBlank { "未知频道" },
        coverUrl = coverUrl,
        durationSec = parseDurationSeconds(durationText),
        webpageUrl = "https://music.youtube.com/watch?v=$videoId"
    )
}

private fun extractSearchVideoId(renderer: JsonObject): String {
    renderer.objectValue("overlay")
        ?.objectValue("musicItemThumbnailOverlayRenderer")
        ?.objectValue("content")
        ?.objectValue("musicPlayButtonRenderer")
        ?.objectValue("playNavigationEndpoint")
        ?.objectValue("watchEndpoint")
        ?.string("videoId")
        ?.takeIf(String::isNotBlank)
        ?.let { return it }
    renderer.objectValue("playlistItemData")
        ?.string("videoId")
        ?.takeIf(String::isNotBlank)
        ?.let { return it }
    renderer.array("flexColumns")?.forEach { column ->
        column.objectOrNull()
            ?.objectValue("musicResponsiveListItemFlexColumnRenderer")
            ?.objectValue("text")
            ?.array("runs")
            ?.forEach { run ->
                run.objectOrNull()
                    ?.objectValue("navigationEndpoint")
                    ?.objectValue("watchEndpoint")
                    ?.string("videoId")
                    ?.takeIf(String::isNotBlank)
                    ?.let { return it }
            }
    }
    return renderer.findScalarDeep("videoId").orEmpty()
}

private fun findSongShelf(root: JsonObject): JsonObject? {
    root.objectValue("continuationContents")?.objectValue("musicShelfContinuation")?.let { return it }
    val sections = root.objectValue("contents")
        ?.objectValue("tabbedSearchResultsRenderer")
        ?.array("tabs")
        ?.objectAt(0)
        ?.objectValue("tabRenderer")
        ?.objectValue("content")
        ?.objectValue("sectionListRenderer")
        ?.array("contents")
        ?: return null
    sections.forEach { sectionElement ->
        val section = sectionElement.objectOrNull() ?: return@forEach
        section.objectValue("musicShelfRenderer")?.let { return it }
        section.objectValue("itemSectionRenderer")?.array("contents")?.forEach { nested ->
            nested.objectOrNull()?.objectValue("musicShelfRenderer")?.let { return it }
        }
    }
    return null
}

private fun findSearchContinuation(root: JsonObject): String? {
    val shelf = findSongShelf(root) ?: return null
    shelf.array("continuations")?.objectAt(0)
        ?.objectValue("nextContinuationData")
        ?.string("continuation")
        ?.takeIf(String::isNotBlank)
        ?.let { return it }
    shelf.array("contents")?.forEach { item ->
        item.objectOrNull()
            ?.objectValue("continuationItemRenderer")
            ?.objectValue("continuationEndpoint")
            ?.objectValue("continuationCommand")
            ?.string("token")
            ?.takeIf(String::isNotBlank)
            ?.let { return it }
    }
    return null
}

private fun findDuration(renderer: JsonObject): String {
    sequenceOf(renderer.array("fixedColumns"), renderer.array("flexColumns")).forEach { columns ->
        columns?.forEach { column ->
            val objectValue = column.objectOrNull() ?: return@forEach
            val text = (objectValue.objectValue("musicResponsiveListItemFixedColumnRenderer")
                ?: objectValue.objectValue("musicResponsiveListItemFlexColumnRenderer"))
                ?.objectValue("text")
                .textParts()
                .firstOrNull(::looksLikeDuration)
            if (!text.isNullOrBlank()) return text
        }
    }
    return ""
}

private fun JsonObject?.findThumbnailUrl(): String {
    if (this == null) return ""
    val container = objectValue("musicThumbnailRenderer")
        ?: objectValue("croppedSquareThumbnailRenderer")
        ?: this
    val thumbnails = container.objectValue("thumbnail")?.array("thumbnails")
        ?: container.array("thumbnails")
        ?: return ""
    val candidates = thumbnails.mapNotNull { thumbnail ->
        thumbnail.objectOrNull()?.let { item ->
            val url = item.string("url").replace("&amp;", "&")
            val area = item.string("width").toLongOrNull().orZero() * item.string("height").toLongOrNull().orZero()
            url to area
        }
    }
    return if (candidates.any { it.second > 0L }) {
        candidates.maxByOrNull { it.second }?.first.orEmpty()
    } else {
        candidates.lastOrNull()?.first.orEmpty()
    }
}

private fun JsonObject?.textValue(): String = textParts().joinToString("").trim()

private fun JsonObject?.textParts(): List<String> {
    if (this == null) return emptyList()
    array("runs")?.let { runs ->
        return runs.mapNotNull { it.objectOrNull()?.string("text") }.filter(String::isNotBlank)
    }
    return listOfNotNull(string("simpleText").takeIf(String::isNotBlank))
}

private fun JsonElement.objectOrNull(): JsonObject? = this as? JsonObject
private fun JsonObject.objectValue(name: String): JsonObject? = this[name] as? JsonObject
private fun JsonObject.array(name: String): JsonArray? = this[name] as? JsonArray
private fun JsonObject.string(name: String): String = (this[name] as? JsonPrimitive)?.contentOrNull.orEmpty()
private fun JsonArray.objectAt(index: Int): JsonObject? = getOrNull(index) as? JsonObject
private fun Long?.orZero(): Long = this ?: 0L

private fun isSeparator(text: String): Boolean = text.all { it == '•' || it == '·' || it == '|' }
private fun isTypeLabel(text: String): Boolean = text.trim().lowercase(Locale.ROOT) in setOf(
    "song", "songs", "歌曲", "曲", "video", "videos", "视频", "mv"
)

private fun looksLikeSearchStat(text: String): Boolean {
    val normalized = text.trim().lowercase(Locale.ROOT)
    return normalized.contains("views") || normalized.contains("次观看") ||
        normalized.contains("次播放") || normalized.contains("播放量")
}

private fun looksLikeDuration(text: String): Boolean {
    val parts = text.trim().split(':')
    return parts.size in 2..3 && parts.all { it.toLongOrNull() != null }
}

private fun parseDurationSeconds(text: String): Long {
    val parts = text.split(':').mapNotNull(String::toLongOrNull)
    return when (parts.size) {
        2 -> parts[0] * 60L + parts[1]
        3 -> parts[0] * 3_600L + parts[1] * 60L + parts[2]
        else -> 0L
    }
}

private val SEARCH_JSON = Json { ignoreUnknownKeys = true; isLenient = true }
private val YTCFG_SET_PATTERN = Regex("""ytcfg\.set\s*\(""")
private val JAVASCRIPT_ESCAPE_PATTERN = Regex("""\\+(?:[xX]([0-9A-Fa-f]{2})|[uU]([0-9A-Fa-f]{4}))""")
private val BOOTSTRAP_FIELD_NAMES = setOf(
    "INNERTUBE_API_KEY",
    "INNERTUBE_CLIENT_VERSION",
    "INNERTUBE_CONTEXT_CLIENT_VERSION",
    "VISITOR_DATA"
)

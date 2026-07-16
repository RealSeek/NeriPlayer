package api.bili

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

data class BiliSearchVideo(
    val aid: Long,
    val bvid: String,
    val title: String,
    val author: String,
    val coverUrl: String,
    val durationSec: Int
)

enum class BiliRemotePlaylistKind {
    CREATED_FAVORITE,
    COLLECTED_FAVORITE,
    COLLECTION
}

data class BiliRemotePlaylist(
    val id: Long,
    val mid: Long,
    val title: String,
    val coverUrl: String,
    val subtitle: String,
    val itemCount: Int,
    val kind: BiliRemotePlaylistKind
)

data class BiliAudioSource(
    val bvid: String,
    val cid: Long,
    val partTitle: String,
    val url: String,
    val backupUrls: List<String>,
    val bitrateKbps: Int,
    val mimeType: String
)

data class BiliQrLoginSession(
    val key: String,
    val qrContent: String
)

data class BiliQrLoginResult(
    val code: Int,
    val message: String,
    val cookies: Map<String, String>
) {
    val isConfirmed: Boolean get() = code == 0
}

class BiliService(
    httpClient: HttpClient? = null,
    initialCookies: Map<String, String> = emptyMap(),
    private val nowSeconds: () -> Long = { System.currentTimeMillis() / 1_000L }
) {
    private val ownsClient = httpClient == null
    private val client = httpClient ?: HttpClient(OkHttp) {
        install(HttpTimeout) {
            requestTimeoutMillis = 30_000L
            connectTimeoutMillis = 15_000L
            socketTimeoutMillis = 30_000L
        }
    }
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val cookies = ConcurrentHashMap<String, String>().apply { putAll(initialCookies) }
    private val qrCookies = ConcurrentHashMap<String, String>()
    private val keyMutex = Mutex()
    private var cachedMixinKey: String? = null

    fun setCookies(value: Map<String, String>) {
        cookies.clear()
        cookies.putAll(value.filterKeys { it.isNotBlank() }.filterValues { it.isNotBlank() })
        cachedMixinKey = null
    }

    fun getCookies(): Map<String, String> = cookies.toMap()

    fun hasCookies(): Boolean = cookies.isNotEmpty()

    fun hasLoginCookies(): Boolean = !cookies["SESSDATA"].isNullOrBlank()

    fun clearCookies() = setCookies(emptyMap())

    suspend fun createQrLogin(): Result<BiliQrLoginSession> = runCatching {
        qrCookies.clear()
        val root = requestQrJson(QR_GENERATE_URL)
        checkApiCode(root, "Bilibili 二维码创建失败")
        val data = root["data"].asObjectOrNull() ?: error("Bilibili 二维码响应缺少 data")
        val key = data["qrcode_key"].contentOrNull()?.takeIf { it.isNotBlank() }
            ?: error("Bilibili 二维码响应缺少 qrcode_key")
        val content = data["url"].contentOrNull()?.takeIf { it.isNotBlank() }
            ?: error("Bilibili 二维码响应缺少 url")
        BiliQrLoginSession(key, content)
    }

    suspend fun checkQrLogin(key: String): Result<BiliQrLoginResult> = runCatching {
        require(key.isNotBlank()) { "Bilibili 二维码 key 为空" }
        val root = requestQrJson("$QR_POLL_URL?qrcode_key=${encode(key)}")
        checkApiCode(root, "Bilibili 二维码状态检查失败")
        val data = root["data"].asObjectOrNull() ?: error("Bilibili 二维码状态响应缺少 data")
        val code = data["code"].intOrNull() ?: -1
        val result = BiliQrLoginResult(
            code = code,
            message = data["message"].contentOrNull().orEmpty(),
            cookies = if (code == 0) qrCookies.toMap() else emptyMap()
        )
        if (result.isConfirmed) {
            check(!result.cookies["SESSDATA"].isNullOrBlank()) { "登录响应缺少 SESSDATA" }
            setCookies(result.cookies)
        }
        result
    }

    suspend fun searchVideos(keyword: String, page: Int = 1): Result<List<BiliSearchVideo>> = runCatching {
        require(keyword.isNotBlank()) { "搜索关键词不能为空" }
        val params = mapOf(
            "search_type" to "video",
            "keyword" to keyword,
            "order" to "totalrank",
            "duration" to "0",
            "tids" to "0",
            "page" to page.toString()
        )
        val root = requestJson(signWbiUrl(SEARCH_URL, params))
        checkApiCode(root, "Bilibili 搜索失败")
        root["data"].asObjectOrNull()?.get("result").asArrayOrNull().orEmpty().mapNotNull { element ->
            val item = element.asObjectOrNull() ?: return@mapNotNull null
            if (item["type"].contentOrNull() != "video") return@mapNotNull null
            val bvid = item["bvid"].contentOrNull()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            BiliSearchVideo(
                aid = item["aid"].longOrNull() ?: return@mapNotNull null,
                bvid = bvid,
                title = stripHtml(item["title"].contentOrNull().orEmpty()),
                author = item["author"].contentOrNull().orEmpty(),
                coverUrl = ensureHttps(item["pic"].contentOrNull()),
                durationSec = parseDuration(item["duration"].contentOrNull())
            )
        }
    }

    /**
     * 获取登录用户创建与收藏的收藏夹，以及收藏的视频合集。
     */
    suspend fun getLibraryPlaylists(): Result<List<BiliRemotePlaylist>> = runCatching {
        val mid = resolveCurrentUserMid()
        val createdRoot = requestJson(
            buildUrl(
                FAV_FOLDER_CREATED_LIST_ALL,
                mapOf("up_mid" to mid.toString(), "web_location" to "333.1387")
            )
        )
        checkApiCode(createdRoot, "Bilibili 创建收藏夹获取失败")
        val created = parseRemotePlaylists(
            createdRoot["data"].asObjectOrNull()?.get("list").asArrayOrNull(),
            BiliRemotePlaylistKind.CREATED_FAVORITE
        )

        val collected = mutableListOf<BiliRemotePlaylist>()
        var page = 1
        while (page <= MAX_LIBRARY_PAGES) {
            val root = requestJson(
                buildUrl(
                    FAV_FOLDER_COLLECTED_LIST,
                    mapOf(
                        "up_mid" to mid.toString(),
                        "pn" to page.toString(),
                        "ps" to LIBRARY_PAGE_SIZE.toString(),
                        "platform" to "web"
                    )
                )
            )
            checkApiCode(root, "Bilibili 收藏夹获取失败")
            val data = root["data"].asObjectOrNull()
            val items = parseRemotePlaylists(
                data?.get("list").asArrayOrNull(),
                BiliRemotePlaylistKind.COLLECTED_FAVORITE
            )
            collected += items
            val hasMore = data?.get("has_more").booleanLike()
                ?: (items.size >= LIBRARY_PAGE_SIZE)
            if (!hasMore || items.isEmpty()) break
            page++
        }

        (created + collected).distinctBy { "${it.kind}:${it.id}" }
    }

    /**
     * 获取收藏夹或视频合集内的全部可播放视频。
     */
    suspend fun getPlaylistVideos(playlist: BiliRemotePlaylist): Result<List<BiliSearchVideo>> = runCatching {
        if (playlist.kind == BiliRemotePlaylistKind.COLLECTION) {
            return@runCatching fetchCollectionVideos(playlist.mid, playlist.id)
        }

        val videos = mutableListOf<BiliSearchVideo>()
        var page = 1
        while (page <= MAX_CONTENT_PAGES) {
            val root = requestJson(
                buildUrl(
                    FAV_RESOURCE_LIST,
                    mapOf(
                        "media_id" to playlist.id.toString(),
                        "pn" to page.toString(),
                        "ps" to CONTENT_PAGE_SIZE.toString(),
                        "order" to "mtime",
                        "platform" to "web"
                    )
                )
            )
            checkApiCode(root, "Bilibili 收藏夹内容获取失败")
            val data = root["data"].asObjectOrNull()
            val medias = data?.get("medias").asArrayOrNull().orEmpty()
            medias.forEach { element ->
                val item = element.asObjectOrNull() ?: return@forEach
                val type = item["type"].intOrNull() ?: 0
                if (type == 21) {
                    val seasonId = item["id"].longOrNull() ?: return@forEach
                    val ownerMid = item["upper"].asObjectOrNull()?.get("mid").longOrNull() ?: 0L
                    if (ownerMid > 0L) videos += fetchCollectionVideos(ownerMid, seasonId)
                    return@forEach
                }
                val bvid = item["bvid"].contentOrNull()
                    ?: item["bv_id"].contentOrNull()
                    ?: return@forEach
                val upper = item["upper"].asObjectOrNull()
                videos += BiliSearchVideo(
                    aid = item["id"].longOrNull() ?: 0L,
                    bvid = bvid,
                    title = item["title"].contentOrNull().orEmpty().ifBlank { "未命名视频" },
                    author = upper?.get("name").contentOrNull().orEmpty().ifBlank { "未知 UP 主" },
                    coverUrl = ensureHttps(item["cover"].contentOrNull()),
                    durationSec = item["duration"].intOrNull() ?: 0
                )
            }
            val hasMore = data?.get("has_more").booleanLike()
                ?: (medias.size >= CONTENT_PAGE_SIZE)
            if (!hasMore || medias.isEmpty()) break
            page++
        }
        videos.distinctBy(BiliSearchVideo::bvid)
    }

    suspend fun resolveVideoByAid(aid: Long): Result<BiliSearchVideo> = runCatching {
        require(aid > 0L) { "Bilibili aid 无效" }
        val root = requestJson("$VIEW_URL?aid=$aid")
        checkApiCode(root, "Bilibili 视频信息获取失败")
        val data = root["data"].asObjectOrNull() ?: error("视频信息响应缺少 data")
        val owner = data["owner"].asObjectOrNull()
        BiliSearchVideo(
            aid = data["aid"].longOrNull() ?: aid,
            bvid = data["bvid"].contentOrNull()?.takeIf { it.isNotBlank() }
                ?: error("视频信息缺少 bvid"),
            title = data["title"].contentOrNull().orEmpty().ifBlank { "未命名视频" },
            author = owner?.get("name").contentOrNull().orEmpty().ifBlank { "未知 UP 主" },
            coverUrl = ensureHttps(data["pic"].contentOrNull()),
            durationSec = data["duration"].intOrNull() ?: 0
        )
    }

    suspend fun resolveBestAudio(video: BiliSearchVideo): Result<BiliAudioSource> = runCatching {
        val pageRoot = requestJson("$PAGE_LIST_URL?bvid=${encode(video.bvid)}")
        checkApiCode(pageRoot, "Bilibili 分 P 获取失败")
        val page = pageRoot["data"].asArrayOrNull()?.firstOrNull().asObjectOrNull()
            ?: error("视频没有可播放分 P")
        val cid = page["cid"].longOrNull() ?: error("分 P 缺少 cid")
        val partTitle = page["part"].contentOrNull().orEmpty().ifBlank { video.title }
        val playParams = mapOf(
            "bvid" to video.bvid,
            "cid" to cid.toString(),
            "fnval" to "272",
            "fnver" to "0",
            "fourk" to "0",
            "otype" to "json",
            "platform" to "pc"
        )
        val playRoot = requestJson(signWbiUrl(PLAY_URL, playParams))
        checkApiCode(playRoot, "Bilibili 音频地址获取失败")
        val data = playRoot["data"].asObjectOrNull() ?: error("播放响应缺少 data")
        val candidates = buildList {
            val dash = data["dash"].asObjectOrNull()
            addAll(parseAudioArray(dash?.get("audio").asArrayOrNull()))
            addAll(parseAudioArray(dash?.get("dolby").asObjectOrNull()?.get("audio").asArrayOrNull()))
            dash?.get("flac").asObjectOrNull()?.get("audio").asObjectOrNull()
                ?.let { parseAudioItem(it)?.let(::add) }
        }
        val best = candidates.maxByOrNull { it.bandwidth }
        if (best != null) {
            BiliAudioSource(
                bvid = video.bvid,
                cid = cid,
                partTitle = partTitle,
                url = best.url,
                backupUrls = best.backupUrls,
                bitrateKbps = (best.bandwidth / 1_000L).toInt(),
                mimeType = best.mimeType
            )
        } else {
            val durl = data["durl"].asArrayOrNull()?.firstOrNull().asObjectOrNull()
                ?: error("播放响应没有音频流")
            BiliAudioSource(
                bvid = video.bvid,
                cid = cid,
                partTitle = partTitle,
                url = durl["url"].contentOrNull() ?: error("durl 缺少 url"),
                backupUrls = durl["backup_url"].asArrayOrNull()?.mapNotNull { it.contentOrNull() }.orEmpty(),
                bitrateKbps = 0,
                mimeType = "audio/mp4"
            )
        }
    }

    fun close() {
        if (ownsClient) client.close()
    }

    private suspend fun signWbiUrl(baseUrl: String, originalParams: Map<String, String>): String {
        val mixinKey = keyMutex.withLock {
            cachedMixinKey ?: fetchMixinKey().also { cachedMixinKey = it }
        }
        val params = originalParams.mapValues { (_, value) -> value.replace(Regex("[!'()*]"), "") }
            .toMutableMap()
        params["wts"] = nowSeconds().toString()
        val query = params.toSortedMap().entries.joinToString("&") { (key, value) ->
            "${encode(key)}=${encode(value)}"
        }
        val wRid = md5(query + mixinKey)
        return "$baseUrl?$query&w_rid=$wRid"
    }

    private suspend fun resolveCurrentUserMid(): Long {
        cookies["DedeUserID"]?.toLongOrNull()?.takeIf { it > 0L }?.let { return it }
        val root = requestJson(NAV_URL)
        checkApiCode(root, "Bilibili 用户信息获取失败")
        return root["data"].asObjectOrNull()?.get("mid").longOrNull()?.takeIf { it > 0L }
            ?: error("Bilibili 登录会话未返回用户 UID")
    }

    private fun parseRemotePlaylists(
        items: JsonArray?,
        fallbackKind: BiliRemotePlaylistKind
    ): List<BiliRemotePlaylist> = items.orEmpty().mapNotNull { element ->
        val item = element.asObjectOrNull() ?: return@mapNotNull null
        val id = item["id"].longOrNull()
            ?: item["media_id"].longOrNull()
            ?: return@mapNotNull null
        val itemType = item["type"].intOrNull() ?: 11
        val upper = item["upper"].asObjectOrNull()
        val kind = if (itemType == 21) BiliRemotePlaylistKind.COLLECTION else fallbackKind
        BiliRemotePlaylist(
            id = id,
            mid = item["mid"].longOrNull()
                ?: upper?.get("mid").longOrNull()
                ?: cookies["DedeUserID"]?.toLongOrNull()
                ?: 0L,
            title = item["title"].contentOrNull().orEmpty().ifBlank { "未命名收藏夹" },
            coverUrl = ensureHttps(item["cover"].contentOrNull()),
            subtitle = upper?.get("name").contentOrNull().orEmpty().ifBlank {
                when (kind) {
                    BiliRemotePlaylistKind.CREATED_FAVORITE -> "我创建的收藏夹"
                    BiliRemotePlaylistKind.COLLECTED_FAVORITE -> "我收藏的收藏夹"
                    BiliRemotePlaylistKind.COLLECTION -> "视频合集"
                }
            },
            itemCount = item["media_count"].intOrNull()
                ?: item["count"].intOrNull()
                ?: 0,
            kind = kind
        )
    }

    private suspend fun fetchCollectionVideos(mid: Long, seasonId: Long): List<BiliSearchVideo> {
        require(mid > 0L) { "Bilibili 合集缺少 UP 主 mid" }
        val videos = mutableListOf<BiliSearchVideo>()
        var page = 1
        var total: Int? = null
        while (page <= MAX_CONTENT_PAGES && (total == null || videos.size < total)) {
            val root = requestJson(
                signWbiUrl(
                    COLLECTION_ARCHIVES_URL,
                    mapOf(
                        "mid" to mid.toString(),
                        "season_id" to seasonId.toString(),
                        "sort_reverse" to "false",
                        "page_num" to page.toString(),
                        "page_size" to CONTENT_PAGE_SIZE.toString(),
                        "web_location" to "333.999"
                    )
                )
            )
            checkApiCode(root, "Bilibili 合集内容获取失败")
            val data = root["data"].asObjectOrNull()
            total = data?.get("page").asObjectOrNull()?.get("total").intOrNull()
                ?: data?.get("meta").asObjectOrNull()?.get("total").intOrNull()
            val archives = data?.get("archives").asArrayOrNull().orEmpty()
            archives.forEach { element ->
                val item = element.asObjectOrNull() ?: return@forEach
                val bvid = item["bvid"].contentOrNull()?.takeIf(String::isNotBlank) ?: return@forEach
                videos += BiliSearchVideo(
                    aid = item["aid"].longOrNull() ?: 0L,
                    bvid = bvid,
                    title = item["title"].contentOrNull().orEmpty().ifBlank { "未命名视频" },
                    author = item["owner"].asObjectOrNull()?.get("name").contentOrNull().orEmpty()
                        .ifBlank { "未知 UP 主" },
                    coverUrl = ensureHttps(item["pic"].contentOrNull()),
                    durationSec = item["duration"].intOrNull() ?: 0
                )
            }
            if (archives.isEmpty() || archives.size < CONTENT_PAGE_SIZE || (total != null && videos.size >= total)) break
            page++
        }
        return videos.distinctBy(BiliSearchVideo::bvid)
    }

    private fun buildUrl(baseUrl: String, params: Map<String, String>): String {
        if (params.isEmpty()) return baseUrl
        return "$baseUrl?" + params.entries.joinToString("&") { (name, value) ->
            "${encode(name)}=${encode(value)}"
        }
    }

    private suspend fun fetchMixinKey(): String {
        val root = requestJson(NAV_URL)
        val wbiImage = root["data"].asObjectOrNull()?.get("wbi_img").asObjectOrNull()
            ?: error("Bilibili nav 响应缺少 wbi_img")
        val imageKey = wbiImage["img_url"].contentOrNull()
            ?.substringAfterLast('/')?.substringBefore('.')
            .orEmpty()
        val subKey = wbiImage["sub_url"].contentOrNull()
            ?.substringAfterLast('/')?.substringBefore('.')
            .orEmpty()
        val raw = imageKey + subKey
        require(raw.isNotBlank()) { "Bilibili WBI key 为空" }
        return buildString {
            MIXIN_INDEX.forEach { index -> raw.getOrNull(index)?.let(::append) }
        }.take(32)
    }

    private suspend fun requestJson(url: String): JsonObject {
        val response = client.get(url) {
            header(HttpHeaders.UserAgent, WEB_USER_AGENT)
            header(HttpHeaders.Referrer, REFERER)
            cookies.toSortedMap().takeIf { it.isNotEmpty() }?.let { values ->
                header(HttpHeaders.Cookie, values.entries.joinToString("; ") { (name, value) -> "$name=$value" })
            }
        }
        check(response.status.isSuccess()) { "Bilibili HTTP ${response.status.value}" }
        return json.parseToJsonElement(response.bodyAsText()).asObjectOrNull()
            ?: error("Bilibili 响应不是 JSON 对象")
    }

    private suspend fun requestQrJson(url: String): JsonObject {
        val response = client.get(url) {
            header(HttpHeaders.UserAgent, WEB_USER_AGENT)
            header(HttpHeaders.Referrer, QR_REFERER)
            header(HttpHeaders.Accept, "application/json, text/plain, */*")
            header(HttpHeaders.AcceptLanguage, "zh-CN,zh;q=0.9")
            header(HttpHeaders.CacheControl, "no-cache")
            header(HttpHeaders.Pragma, "no-cache")
            qrCookies.toSortedMap().takeIf { it.isNotEmpty() }?.let { values ->
                header(HttpHeaders.Cookie, values.entries.joinToString("; ") { (name, value) -> "$name=$value" })
            }
        }
        response.headers.getAll(HttpHeaders.SetCookie).orEmpty().forEach(::captureQrCookie)
        check(response.status.isSuccess()) { "Bilibili HTTP ${response.status.value}" }
        return json.parseToJsonElement(response.bodyAsText()).asObjectOrNull()
            ?: error("Bilibili 响应不是 JSON 对象")
    }

    private fun captureQrCookie(raw: String) {
        val pair = raw.substringBefore(';')
        val separator = pair.indexOf('=')
        if (separator <= 0) return
        val name = pair.substring(0, separator).trim()
        val value = pair.substring(separator + 1).trim()
        val expired = raw.contains("Max-Age=0", ignoreCase = true) ||
            raw.contains("Expires=Thu, 01 Jan 1970", ignoreCase = true)
        if (value.isBlank() || expired) qrCookies.remove(name) else qrCookies[name] = value
    }

    private fun checkApiCode(root: JsonObject, prefix: String) {
        val code = root["code"].intOrNull() ?: -1
        check(code == 0) {
            val message = root["message"].contentOrNull().orEmpty()
            "$prefix：code=$code $message"
        }
    }

    private fun parseAudioArray(array: JsonArray?): List<AudioCandidate> =
        array?.mapNotNull { it.asObjectOrNull()?.let(::parseAudioItem) }.orEmpty()

    private fun parseAudioItem(item: JsonObject): AudioCandidate? {
        val url = item["baseUrl"].contentOrNull()
            ?: item["base_url"].contentOrNull()
            ?: return null
        val backups = (item["backupUrl"] ?: item["backup_url"])
            .asArrayOrNull()
            ?.mapNotNull { it.contentOrNull() }
            .orEmpty()
        return AudioCandidate(
            url = url,
            backupUrls = backups,
            bandwidth = item["bandwidth"].longOrNull() ?: 0L,
            mimeType = item["mimeType"].contentOrNull()
                ?: item["mime_type"].contentOrNull()
                ?: "audio/mp4"
        )
    }

    private fun JsonElement?.asObjectOrNull(): JsonObject? = this as? JsonObject

    private fun JsonElement?.asArrayOrNull(): JsonArray? = this as? JsonArray

    private fun JsonElement?.contentOrNull(): String? = (this as? JsonPrimitive)?.contentOrNull

    private fun JsonElement?.longOrNull(): Long? = (this as? JsonPrimitive)?.longOrNull

    private fun JsonElement?.intOrNull(): Int? = (this as? JsonPrimitive)?.intOrNull

    private fun JsonElement?.booleanLike(): Boolean? = contentOrNull()?.trim()?.lowercase()?.let { value ->
        when (value) {
            "true", "1" -> true
            "false", "0" -> false
            else -> null
        }
    }

    private data class AudioCandidate(
        val url: String,
        val backupUrls: List<String>,
        val bandwidth: Long,
        val mimeType: String
    )

    companion object {
        const val WEB_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/124.0.0.0 Safari/537.36"
        const val REFERER = "https://www.bilibili.com"
        private const val QR_REFERER = "https://passport.bilibili.com/login"
        private const val QR_GENERATE_URL = "https://passport.bilibili.com/x/passport-login/web/qrcode/generate"
        private const val QR_POLL_URL = "https://passport.bilibili.com/x/passport-login/web/qrcode/poll"
        private const val NAV_URL = "https://api.bilibili.com/x/web-interface/nav"
        private const val SEARCH_URL = "https://api.bilibili.com/x/web-interface/wbi/search/type"
        private const val VIEW_URL = "https://api.bilibili.com/x/web-interface/view"
        private const val FAV_FOLDER_CREATED_LIST_ALL = "https://api.bilibili.com/x/v3/fav/folder/created/list-all"
        private const val FAV_FOLDER_COLLECTED_LIST = "https://api.bilibili.com/x/v3/fav/folder/collected/list"
        private const val FAV_RESOURCE_LIST = "https://api.bilibili.com/x/v3/fav/resource/list"
        private const val COLLECTION_ARCHIVES_URL = "https://api.bilibili.com/x/polymer/web-space/seasons_archives_list"
        private const val PAGE_LIST_URL = "https://api.bilibili.com/x/player/pagelist"
        private const val PLAY_URL = "https://api.bilibili.com/x/player/wbi/playurl"
        private const val LIBRARY_PAGE_SIZE = 50
        private const val CONTENT_PAGE_SIZE = 20
        private const val MAX_LIBRARY_PAGES = 20
        private const val MAX_CONTENT_PAGES = 100
        private val MIXIN_INDEX = intArrayOf(
            46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35,
            27, 43, 5, 49, 33, 9, 42, 19, 29, 28, 14, 39, 12, 38, 41, 13,
            37, 48, 7, 16, 24, 55, 40, 61, 26, 17, 0, 1, 60, 51, 30, 4,
            22, 25, 54, 21, 56, 62, 6, 63, 57, 20, 34, 52, 59, 11, 36, 44
        )

        private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8)
            .replace("+", "%20")

        private fun md5(value: String): String = MessageDigest.getInstance("MD5")
            .digest(value.encodeToByteArray())
            .joinToString("") { "%02x".format(it) }

        private fun ensureHttps(url: String?): String = when {
            url.isNullOrBlank() -> ""
            url.startsWith("//") -> "https:$url"
            else -> url
        }

        private fun stripHtml(value: String): String = value
            .replace(Regex("<.*?>"), "")
            .replace("&amp;", "&")
            .replace("&#39;", "'")
            .replace("&quot;", "\"")

        private fun parseDuration(value: String?): Int {
            if (value.isNullOrBlank()) return 0
            return value.split(':').mapNotNull(String::toIntOrNull).fold(0) { total, part -> total * 60 + part }
        }
    }
}

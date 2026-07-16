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
        private const val PAGE_LIST_URL = "https://api.bilibili.com/x/player/pagelist"
        private const val PLAY_URL = "https://api.bilibili.com/x/player/wbi/playurl"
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

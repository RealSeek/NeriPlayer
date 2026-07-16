package api.netease

import io.ktor.client.*
import io.ktor.client.plugins.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.util.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.concurrent.ConcurrentHashMap

/*
 * NeriPlayer - A unified Android player for streaming music and videos from multiple online platforms.
 * Copyright (C) 2025-2025 NeriPlayer developers
 * https://github.com/cwuom/NeriPlayer
 *
 * This software is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 3 of the License, or
 * (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this software.
 * If not, see <https://www.gnu.org/licenses/>.
 */

/**
 * 网易云音乐 API 客户端
 *
 * 使用 Ktor Client 实现跨平台网络请求
 */
class NeteaseApi(
    private val httpClient: HttpClient
) {
    companion object {
        private const val MAX_RESPONSE_BYTES = 4L * 1024L * 1024L
    }

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    // Cookie 存储
    private val cookieStore = ConcurrentHashMap<String, MutableMap<String, String>>()

    @Volatile
    private var persistedCookies: Map<String, String> = emptyMap()

    /**
     * 是否已登录
     */
    fun hasLogin(): Boolean = !persistedCookies["MUSIC_U"].isNullOrBlank()

    /**
     * 设置持久化 Cookie
     */
    fun setPersistedCookies(cookies: Map<String, String>) {
        val m = cookies.toMutableMap()
        m.putIfAbsent("os", "pc")
        m.putIfAbsent("appver", "8.10.35")
        persistedCookies = m.toMap()

        // 注入到 CookieJar
        seedCookieJar("music.163.com")
        seedCookieJar("interface.music.163.com")
    }

    /**
     * 获取所有 Cookie
     */
    fun getCookies(): Map<String, String> {
        val result = mutableMapOf<String, String>()
        cookieStore.values.forEach { cookies ->
            result.putAll(cookies)
        }
        return result
    }

    /**
     * 登出
     */
    fun logout() {
        cookieStore.clear()
        persistedCookies = emptyMap()
    }

    private fun seedCookieJar(host: String) {
        val hostCookies = cookieStore.getOrPut(host) { mutableMapOf() }
        persistedCookies.forEach { (name, value) ->
            hostCookies[name] = value
        }
    }

    private fun getCsrfToken(): String? {
        return cookieStore.values
            .asSequence()
            .mapNotNull { it["__csrf"] }
            .firstOrNull()
    }

    private fun buildCookieHeader(): String? {
        val cookies = mutableMapOf<String, String>()
        // 先合并运行期从服务器获得的匿名 cookie（NMTID / _ntes_nuid / __csrf 等），
        // 网易云风控依赖这些匿名 cookie，缺失会返回 code 50000005。
        cookieStore.values.forEach { hostCookies ->
            hostCookies.forEach { (name, value) -> cookies[name] = value }
        }
        // 持久化登录 cookie 覆盖同名匿名 cookie
        cookies.putAll(persistedCookies)
        cookies.putIfAbsent("os", "pc")
        cookies.putIfAbsent("appver", "8.10.35")
        if (cookies.isEmpty()) return null
        return cookies.entries.joinToString("; ") { (k, v) -> "$k=$v" }
    }

    /**
     * 访问站点首页获取 __csrf
     */
    suspend fun ensureWeapiSession() {
        request(
            url = "${NeteaseEndpoints.BASE_URL}/",
            params = emptyMap(),
            mode = CryptoMode.API,
            method = HttpMethod.Get,
            usePersistedCookies = true
        )
    }

    suspend fun createQrLoginKey(): String {
        return callWeApi(
            path = "/login/qrcode/unikey",
            params = mapOf("type" to "1")
        )
    }

    suspend fun checkQrLogin(key: String): String {
        return callWeApi(
            path = "/login/qrcode/client/login",
            params = mapOf("key" to key, "type" to "1")
        )
    }

    /**
     * 核心请求方法
     */
    suspend fun request(
        url: String,
        params: Map<String, Any>,
        mode: CryptoMode = CryptoMode.WEAPI,
        method: HttpMethod = HttpMethod.Post,
        usePersistedCookies: Boolean = true
    ): String {
        // 加密参数
        val bodyParams: Map<String, String> = when (mode) {
            CryptoMode.WEAPI -> NeteaseEncryption.weApiEncrypt(params)
            CryptoMode.EAPI -> NeteaseEncryption.eApiEncrypt(url, params)
            CryptoMode.LINUX -> NeteaseEncryption.linuxApiEncrypt(params)
            CryptoMode.API -> params.mapValues { it.value.toString() }
        }

        var finalUrl = url

        // WEAPI 需要附加 csrf_token
        if (mode == CryptoMode.WEAPI) {
            val csrf = if (usePersistedCookies) {
                persistedCookies["__csrf"] ?: getCsrfToken() ?: ""
            } else {
                getCsrfToken() ?: ""
            }
            finalUrl = URLBuilder(url).apply {
                parameters.append("csrf_token", csrf)
            }.buildString()
        }

        val response = httpClient.request(finalUrl) {
            this.method = method

            // Headers
            header("Accept", "*/*")
            header("Accept-Language", "zh-CN,zh-Hans;q=0.9")
            header("Connection", "keep-alive")
            header("Referer", "https://music.163.com")
            header("User-Agent", NeteaseEndpoints.USER_AGENT)

            if (usePersistedCookies) {
                buildCookieHeader()?.let { header("Cookie", it) }
            }

            // Body
            when (method) {
                HttpMethod.Post -> {
                    contentType(ContentType.Application.FormUrlEncoded)
                    setBody(bodyParams.entries.joinToString("&") { (k, v) ->
                        "${k.encodeURLParameter()}=${v.encodeURLParameter()}"
                    })
                }
                HttpMethod.Get -> {
                    url {
                        bodyParams.forEach { (k, v) ->
                            parameters.append(k, v)
                        }
                    }
                }
                else -> throw IllegalArgumentException("不支持的请求方法: $method")
            }
        }

        // 保存响应 Cookie
        response.headers.getAll("Set-Cookie")?.forEach { cookieHeader ->
            parseCookie(cookieHeader)?.let { (name, value, domain) ->
                val host = domain ?: Url(url).host
                cookieStore.getOrPut(host) { mutableMapOf() }[name] = value
            }
        }

        if (!response.status.isSuccess()) {
            throw Exception("网易云请求失败 HTTP ${response.status.value}")
        }

        return response.bodyAsText()
    }

    private fun parseCookie(cookieHeader: String): Triple<String, String, String?>? {
        val parts = cookieHeader.split(";")
        if (parts.isEmpty()) return null

        val nameValue = parts[0].split("=", limit = 2)
        if (nameValue.size != 2) return null

        val name = nameValue[0].trim()
        val value = nameValue[1].trim()

        var domain: String? = null
        for (i in 1 until parts.size) {
            val part = parts[i].trim()
            if (part.startsWith("Domain=", ignoreCase = true)) {
                domain = part.substring(7).trim()
            }
        }

        return Triple(name, value, domain)
    }

    /**
     * 调用 WEAPI 接口
     */
    suspend fun callWeApi(
        path: String,
        params: Map<String, Any>,
        usePersistedCookies: Boolean = true
    ): String {
        val p = if (path.startsWith("/")) path else "/$path"
        val url = "${NeteaseEndpoints.BASE_URL}/weapi$p"
        return request(url, params, CryptoMode.WEAPI, HttpMethod.Post, usePersistedCookies)
    }

    /**
     * 调用 EAPI 接口
     */
    suspend fun callEApi(
        path: String,
        params: Map<String, Any>,
        usePersistedCookies: Boolean = true
    ): String {
        val p = if (path.startsWith("/")) path else "/$path"
        val url = "${NeteaseEndpoints.INTERFACE_BASE_URL}/eapi$p"
        return request(url, params, CryptoMode.EAPI, HttpMethod.Post, usePersistedCookies)
    }

    /**
     * 调用 Linux API 接口
     */
    suspend fun callLinuxApi(
        path: String,
        params: Map<String, Any>,
        usePersistedCookies: Boolean = true
    ): String {
        val p = if (path.startsWith("/")) path else "/$path"
        val url = "${NeteaseEndpoints.BASE_URL}/api$p"
        return request(url, params, CryptoMode.LINUX, HttpMethod.Post, usePersistedCookies)
    }

    // ==================== 核心业务 API ====================

    /**
     * 搜索歌曲
     */
    suspend fun searchSongs(
        keyword: String,
        limit: Int = 30,
        offset: Int = 0,
        type: Int = 1,
        usePersistedCookies: Boolean = true
    ): String {
        val url = "${NeteaseEndpoints.BASE_URL}${NeteaseEndpoints.CLOUD_SEARCH}"
        val params = mapOf(
            "s" to keyword,
            "type" to type.toString(),
            "limit" to limit.toString(),
            "offset" to offset.toString(),
            "total" to "true"
        )
        return request(url, params, CryptoMode.WEAPI, HttpMethod.Post, usePersistedCookies)
    }

    /**
     * 获取歌曲详情
     */
    suspend fun getSongDetail(ids: List<Long>): String {
        require(ids.isNotEmpty()) { "ids must not be empty" }

        val url = "${NeteaseEndpoints.BASE_URL}${NeteaseEndpoints.SONG_DETAIL}"
        val idsParam = ids.joinToString(",")
        val detailParam = ids.joinToString(
            separator = ",",
            prefix = "[",
            postfix = "]"
        ) { id -> """{"id":$id}""" }

        val params = mapOf(
            "c" to detailParam,
            "ids" to "[$idsParam]"
        )
        return request(url, params, CryptoMode.WEAPI, HttpMethod.Post, true)
    }

    /**
     * 获取歌曲播放 URL
     */
    suspend fun getSongUrl(songId: Long, bitrate: Int = 320000): String {
        val url = "${NeteaseEndpoints.BASE_URL}${NeteaseEndpoints.SONG_URL}"
        val params = mapOf(
            "ids" to "[$songId]",
            "br" to bitrate.toString()
        )
        return request(url, params, CryptoMode.WEAPI, HttpMethod.Post, true)
    }

    /**
     * 获取歌曲下载链接（高音质）
     */
    suspend fun getSongDownloadUrl(
        songId: Long,
        level: String = "lossless"
    ): String {
        suspend fun call(usePersistedCookies: Boolean): String {
            val params = mapOf(
                "ids" to "[$songId]",
                "level" to level,
                "encodeType" to "flac"
            )
            return callEApi(
                NeteaseEndpoints.SONG_DOWNLOAD_URL,
                params,
                usePersistedCookies
            )
        }

        val preferPersistedCookies = hasLogin()
        var resp = call(preferPersistedCookies)

        // 如果返回 301 且已登录，尝试预热后重试
        return try {
            val respJson = json.parseToJsonElement(resp)
            val code = respJson.jsonObject["code"]?.toString()?.toIntOrNull() ?: 200
            if (code == 301 && hasLogin()) {
                try {
                    ensureWeapiSession()
                } catch (_: Exception) {
                }
                resp = call(true)
            }
            resp
        } catch (_: Exception) {
            resp
        }
    }

    /**
     * 获取歌词
     */
    suspend fun getLyric(songId: Long): String {
        val params = mapOf(
            "id" to songId.toString(),
            "cp" to "false",
            "lv" to 0,
            "tv" to 1,
            "rv" to 0,
            "yv" to 1,
            "ytv" to 1,
            "yrv" to 0
        )

        suspend fun call(): String = callEApi(
            NeteaseEndpoints.SONG_LYRIC,
            params,
            usePersistedCookies = true
        )

        var resp = call()

        try {
            val respJson = json.parseToJsonElement(resp)
            val code = respJson.jsonObject["code"]?.toString()?.toIntOrNull() ?: 200
            if (code == 301 && hasLogin()) {
                try {
                    ensureWeapiSession()
                } catch (_: Exception) {
                }
                resp = call()
            }
        } catch (_: Exception) {
        }

        return resp
    }

    /**
     * 获取用户账户信息
     */
    suspend fun getCurrentUserAccount(): String {
        return callWeApi("/w/nuser/account/get", emptyMap(), true)
    }

    /**
     * 获取当前登录用户的 userId
     */
    suspend fun getCurrentUserId(): Long {
        val raw = getCurrentUserAccount()
        val respJson = json.parseToJsonElement(raw)
        val code = respJson.jsonObject["code"]?.toString()?.toIntOrNull() ?: -1
        if (code != 200) {
            throw IllegalStateException("获取用户信息失败: $raw")
        }
        val profile = respJson.jsonObject["profile"] ?: throw IllegalStateException("未找到 profile: $raw")
        return profile.jsonObject["userId"]?.toString()?.toLongOrNull()
            ?: throw IllegalStateException("未找到 userId: $raw")
    }

    /**
     * 获取歌单详情
     */
    suspend fun getPlaylistDetail(playlistId: Long, n: Int = 100000, s: Int = 8): String {
        val url = "${NeteaseEndpoints.BASE_URL}${NeteaseEndpoints.PLAYLIST_DETAIL}"
        val params = mapOf(
            "id" to playlistId.toString(),
            "n" to n.toString(),
            "s" to s.toString()
        )
        return request(url, params, CryptoMode.API, HttpMethod.Post, true)
    }

    /**
     * 获取用户歌单
     */
    suspend fun getUserPlaylists(userId: Long, offset: Int = 0, limit: Int = 30): String {
        val url = "${NeteaseEndpoints.BASE_URL}${NeteaseEndpoints.USER_PLAYLIST}"
        val params = mapOf(
            "uid" to userId.toString(),
            "offset" to offset.toString(),
            "limit" to limit.toString(),
            "includeVideo" to "true"
        )
        return request(url, params, CryptoMode.WEAPI, HttpMethod.Post, true)
    }

    /**
     * 获取个性化推荐歌单。未登录时也允许使用匿名会话。
     */
    suspend fun getRecommendedPlaylists(limit: Int = 30): String {
        val url = "${NeteaseEndpoints.BASE_URL}${NeteaseEndpoints.PERSONALIZED_PLAYLIST}"
        return request(
            url = url,
            params = mapOf("limit" to limit.coerceIn(1, 100).toString()),
            mode = CryptoMode.WEAPI,
            method = HttpMethod.Post,
            usePersistedCookies = true
        )
    }

    /**
     * 获取网易云官方榜单目录，榜单本身可继续通过歌单详情接口加载。
     */
    suspend fun getToplists(): String {
        val url = "${NeteaseEndpoints.BASE_URL}${NeteaseEndpoints.TOPLIST_DETAIL}"
        return request(url, emptyMap(), CryptoMode.WEAPI, HttpMethod.Post, true)
    }

    /**
     * 喜欢/取消喜欢歌曲
     */
    suspend fun likeSong(songId: Long, like: Boolean = true, time: Long? = null): String {
        val params = mutableMapOf<String, Any>(
            "trackId" to songId.toString(),
            "like" to like.toString()
        )
        time?.let { params["time"] = it.toString() }
        return callWeApi("/song/like", params, true)
    }

    /**
     * 获取用户喜欢的歌曲 ID 列表
     */
    suspend fun getUserLikedSongIds(userId: Long): String {
        val url = "${NeteaseEndpoints.BASE_URL}${NeteaseEndpoints.SONG_LIKE_GET}"
        val params = mapOf("uid" to userId.toString())
        return request(url, params, CryptoMode.WEAPI, HttpMethod.Post, true)
    }
}

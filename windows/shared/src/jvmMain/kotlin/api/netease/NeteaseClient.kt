package api.netease

import io.ktor.client.*
import io.ktor.client.engine.okhttp.*
import io.ktor.client.request.*
import io.ktor.client.request.forms.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.util.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import logging.NPLogger
import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.GZIPInputStream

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

class NeteaseClient {
    private companion object {
        const val MAX_RESPONSE_BYTES = 4L * 1024L * 1024L
        const val LOG_TAG = "NERI-NeteaseClient"
    }

    private val httpClient: HttpClient
    private val http1RetryClient: HttpClient
    private val cookieStore: MutableMap<String, MutableList<Cookie>> = mutableMapOf()
    private val cookieLock = Mutex()

    @Volatile
    private var persistedCookies: Map<String, String> = emptyMap()

    init {
        httpClient = HttpClient(OkHttp) {
            engine {
                config {
                    followRedirects(true)
                }
            }
        }

        http1RetryClient = HttpClient(OkHttp) {
            engine {
                config {
                    followRedirects(true)
                    protocols(listOf(okhttp3.Protocol.HTTP_1_1))
                }
            }
        }
    }

    /** 是否已登录 */
    fun hasLogin(): Boolean = !persistedCookies["MUSIC_U"].isNullOrBlank()

    /** 设置/更新持久化 Cookie，并把它们注入到本实例的 CookieJar */
    suspend fun setPersistedCookies(cookies: Map<String, String>) {
        val m = cookies.toMutableMap()
        m.putIfAbsent("os", "pc")
        m.putIfAbsent("appver", "8.10.35")
        persistedCookies = m.toMap()

        seedCookieJarFromPersisted("music.163.com")
        seedCookieJarFromPersisted("interface.music.163.com")
    }

    private suspend fun seedCookieJarFromPersisted(host: String) {
        val snapshot = persistedCookies
        cookieLock.withLock {
            val list = cookieStore.getOrPut(host) { mutableListOf() }
            snapshot.forEach { (name, value) ->
                val c = Cookie(
                    name = name,
                    value = value,
                    domain = host,
                    path = "/"
                )
                list.removeAll { it.name == name && it.domain == host }
                list.add(c)
            }
        }
    }

    /** 获取当前所有 Cookie 的快照 */
    suspend fun getCookies(): Map<String, String> {
        return cookieLock.withLock {
            val result = LinkedHashMap<String, String>()
            cookieStore.values.forEach { list ->
                list.forEach { cookie -> result[cookie.name] = cookie.value }
            }
            result
        }
    }

    suspend fun logout() {
        cookieLock.withLock {
            cookieStore.clear()
        }
        persistedCookies = emptyMap()
    }

    private suspend fun getCsrfCookie(): String? = cookieLock.withLock {
        cookieStore.values
            .asSequence()
            .flatMap { it.asSequence() }
            .firstOrNull { it.name == "__csrf" }
            ?.value
    }

    private fun buildPersistedCookieHeader(): String? {
        val map = persistedCookies.toMutableMap()
        map.putIfAbsent("os", "pc")
        map.putIfAbsent("appver", "8.10.35")
        if (map.isEmpty()) return null
        return map.entries.joinToString("; ") { (k, v) -> "$k=$v" }
    }

    /** 访问一次站点首页，通常会下发 __csrf 等 Cookie */
    @Throws(IOException::class)
    suspend fun ensureWeapiSession() {
        request(
            url = "https://music.163.com/",
            params = emptyMap(),
            mode = CryptoMode.API,
            method = "GET",
            usePersistedCookies = true
        )
    }

    @Throws(IOException::class)
    suspend fun request(
        url: String,
        params: Map<String, Any>,
        mode: CryptoMode = CryptoMode.WEAPI,
        method: String = "POST",
        usePersistedCookies: Boolean = true,
        retryHttp1OnStreamReset: Boolean = false
    ): String {
        NPLogger.d(LOG_TAG, "call $url, $method, $mode")

        val bodyParams: Map<String, String> = when (mode) {
            CryptoMode.WEAPI -> NeteaseCrypto.weApiEncrypt(params)
            CryptoMode.EAPI  -> {
                val urlObj = Url(url)
                NeteaseCrypto.eApiEncrypt(urlObj.encodedPath, params)
            }
            CryptoMode.LINUX -> NeteaseCrypto.linuxApiEncrypt(params)
            CryptoMode.API   -> params.mapValues { it.value.toString() }
        }

        var requestUrl = url

        // WEAPI 的 csrf_token 优先用持久化 Cookie，再回退本地 CookieJar
        if (mode == CryptoMode.WEAPI) {
            val csrf = if (usePersistedCookies) {
                persistedCookies["__csrf"] ?: getCsrfCookie() ?: ""
            } else {
                getCsrfCookie() ?: ""
            }
            val urlBuilder = URLBuilder(url)
            urlBuilder.parameters.append("csrf_token", csrf)
            requestUrl = urlBuilder.buildString()
        }

        return try {
            executeRequest(httpClient, requestUrl, bodyParams, method, usePersistedCookies)
        } catch (error: IOException) {
            if (!retryHttp1OnStreamReset || !error.message.orEmpty().contains("stream was reset", ignoreCase = true)) {
                throw error
            }
            NPLogger.w(LOG_TAG, "HTTP/2 stream reset for $url, retrying with HTTP/1.1: ${error.message.orEmpty()}")
            executeRequest(http1RetryClient, requestUrl, bodyParams, method, usePersistedCookies)
        }
    }

    @Throws(IOException::class)
    private suspend fun executeRequest(
        client: HttpClient,
        url: String,
        bodyParams: Map<String, String>,
        method: String,
        usePersistedCookies: Boolean
    ): String {
        val response = client.request(url) {
            this.method = when (method.uppercase(Locale.getDefault())) {
                "POST" -> HttpMethod.Post
                "GET" -> HttpMethod.Get
                else -> throw IllegalArgumentException("不支持的请求方法: $method")
            }

            headers {
                append(HttpHeaders.Accept, "*/*")
                append(HttpHeaders.AcceptLanguage, "zh-CN,zh-Hans;q=0.9")
                append(HttpHeaders.Connection, "keep-alive")
                append(HttpHeaders.Referrer, "https://music.163.com")
                append(HttpHeaders.UserAgent, NeteaseEndpoints.USER_AGENT)

                if (usePersistedCookies) {
                    buildPersistedCookieHeader()?.let { append(HttpHeaders.Cookie, it) }
                }
            }

            if (method.uppercase(Locale.getDefault()) == "POST") {
                setBody(FormDataContent(Parameters.build {
                    bodyParams.forEach { (key, value) -> append(key, value) }
                }))
            } else {
                url {
                    bodyParams.forEach { (key, value) -> parameters.append(key, value) }
                }
            }
        }

        val responseBody = response.bodyAsBytes()
        val encoding = response.headers[HttpHeaders.ContentEncoding]?.lowercase(Locale.getDefault())
        val bytes = when (encoding) {
            "gzip" -> {
                GZIPInputStream(ByteArrayInputStream(responseBody)).use {
                    it.readBytes().take(MAX_RESPONSE_BYTES.toInt()).toByteArray()
                }
            }
            else -> responseBody.take(MAX_RESPONSE_BYTES.toInt()).toByteArray()
        }

        if (!response.status.isSuccess()) {
            val msg = String(bytes, StandardCharsets.UTF_8)
            throw IOException("HTTP ${response.status.value}: $msg")
        }

        // 保存响应中的 Cookie
        response.setCookie().forEach { cookie ->
            saveCookie(cookie)
        }

        return String(bytes, StandardCharsets.UTF_8)
    }

    private suspend fun saveCookie(cookie: io.ktor.http.Cookie) {
        cookieLock.withLock {
            val domain = cookie.domain ?: return@withLock
            val list = cookieStore.getOrPut(domain) { mutableListOf() }
            val newCookie = Cookie(
                name = cookie.name,
                value = cookie.value,
                domain = domain,
                path = cookie.path ?: "/"
            )
            list.removeAll { it.name == cookie.name && it.domain == domain }
            list.add(newCookie)
        }
    }

    @Throws(IOException::class)
    suspend fun callWeApi(path: String, params: Map<String, Any>, usePersistedCookies: Boolean = true): String {
        val p = if (path.startsWith("/")) path else "/$path"
        val url = "${NeteaseEndpoints.BASE_URL}/weapi$p"
        return request(url, params, CryptoMode.WEAPI, "POST", usePersistedCookies)
    }

    @Throws(IOException::class)
    suspend fun callEApi(
        path: String,
        params: Map<String, Any>,
        usePersistedCookies: Boolean = true,
        retryHttp1OnStreamReset: Boolean = false
    ): String {
        val p = if (path.startsWith("/")) path else "/$path"
        val url = "${NeteaseEndpoints.INTERFACE_BASE_URL}/eapi$p"
        return request(
            url = url,
            params = params,
            mode = CryptoMode.EAPI,
            method = "POST",
            usePersistedCookies = usePersistedCookies,
            retryHttp1OnStreamReset = retryHttp1OnStreamReset
        )
    }

    @Throws(IOException::class)
    suspend fun callLinuxApi(path: String, params: Map<String, Any>, usePersistedCookies: Boolean = true): String {
        val p = if (path.startsWith("/")) path else "/$path"
        val url = "${NeteaseEndpoints.BASE_URL}/api$p"
        return request(url, params, CryptoMode.LINUX, "POST", usePersistedCookies)
    }

    // ===== 认证相关 =====

    @Throws(IOException::class)
    suspend fun loginByPhone(phone: String, password: String, countryCode: Int = 86, remember: Boolean = true): String {
        val params = mutableMapOf<String, Any>(
            "phone" to phone,
            "countrycode" to countryCode,
            "remember" to remember.toString(),
            "password" to NeteaseCrypto.md5Hex(password),
            "type" to "1"
        )
        return callEApi(NeteaseEndpoints.LOGIN_CELLPHONE, params, usePersistedCookies = false)
    }

    @Throws(IOException::class)
    suspend fun sendCaptcha(phone: String, ctcode: Int = 86): String {
        val url = "${NeteaseEndpoints.INTERFACE_BASE_URL}${NeteaseEndpoints.CAPTCHA_SENT}"
        val params = mapOf("cellphone" to phone, "ctcode" to ctcode.toString())
        return request(url, params, CryptoMode.WEAPI, "POST", usePersistedCookies = false)
    }

    @Throws(IOException::class)
    suspend fun verifyCaptcha(phone: String, captcha: String, ctcode: Int = 86): String {
        val url = "${NeteaseEndpoints.INTERFACE_BASE_URL}${NeteaseEndpoints.CAPTCHA_VERIFY}"
        val params = mapOf("cellphone" to phone, "captcha" to captcha, "ctcode" to ctcode.toString())
        return request(url, params, CryptoMode.WEAPI, "POST", usePersistedCookies = false)
    }

    @Throws(IOException::class)
    suspend fun loginByCaptcha(phone: String, captcha: String, ctcode: Int = 86, remember: Boolean = true): String {
        val params = mutableMapOf<String, Any>(
            "phone" to phone,
            "countrycode" to ctcode.toString(),
            "remember" to remember.toString(),
            "type" to "1",
            "captcha" to captcha
        )
        return callEApi(NeteaseEndpoints.LOGIN_CELLPHONE, params, usePersistedCookies = false)
    }

    @Throws(IOException::class)
    suspend fun getCurrentUserAccount(): String {
        return callWeApi(NeteaseEndpoints.ACCOUNT_GET, emptyMap(), usePersistedCookies = true)
    }

    // ===== 业务接口 =====

    @Throws(IOException::class)
    suspend fun getRecommendedPlaylists(limit: Int = 30, usePersistedCookies: Boolean = true): String {
        val url = "${NeteaseEndpoints.BASE_URL}${NeteaseEndpoints.PERSONALIZED_PLAYLIST}"
        val params = mapOf("limit" to limit.toString())
        return request(url, params, CryptoMode.WEAPI, "POST", usePersistedCookies = usePersistedCookies)
    }

    @Throws(IOException::class)
    suspend fun searchSongs(
        keyword: String,
        limit: Int = 30,
        offset: Int = 0,
        type: Int = 1,
        usePersistedCookies: Boolean = true
    ): String {
        val url = "${NeteaseEndpoints.BASE_URL}${NeteaseEndpoints.CLOUD_SEARCH}"
        val params = mutableMapOf<String, Any>(
            "s" to keyword,
            "type" to type.toString(),
            "limit" to limit.toString(),
            "offset" to offset.toString(),
            "total" to "true"
        )
        return request(url, params, CryptoMode.WEAPI, "POST", usePersistedCookies = usePersistedCookies)
    }

    @Throws(IOException::class)
    suspend fun getSongDownloadUrl(songId: Long, level: String = "lossless"): String {
        suspend fun call(usePersistedCookies: Boolean): String {
            val params = mutableMapOf<String, Any>(
                "ids" to "[$songId]",
                "level" to level,
                "encodeType" to "flac",
            )
            return callEApi(
                NeteaseEndpoints.SONG_DOWNLOAD_URL,
                params,
                usePersistedCookies = usePersistedCookies,
                retryHttp1OnStreamReset = true
            )
        }

        val preferPersistedCookies = hasLogin()
        var resp = call(usePersistedCookies = preferPersistedCookies)
        return try {
            val code = kotlinx.serialization.json.Json.parseToJsonElement(resp)
                .let { it as? kotlinx.serialization.json.JsonObject }
                ?.get("code")
                ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() } ?: -1
            if (code == 301 && hasLogin()) {
                try { ensureWeapiSession() } catch (_: Exception) {}
                resp = call(usePersistedCookies = true)
            }
            resp
        } catch (_: Exception) {
            resp
        }
    }

    @Throws(IOException::class)
    suspend fun getSongUrl(songId: Long, bitrate: Int = 320000): String {
        val url = "${NeteaseEndpoints.BASE_URL}${NeteaseEndpoints.SONG_URL}"
        val params = mutableMapOf<String, Any>(
            "ids" to "[$songId]",
            "br" to bitrate.toString()
        )
        return request(url, params, CryptoMode.WEAPI, "POST", usePersistedCookies = true)
    }

    @Throws(IOException::class)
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
        return request(url, params, CryptoMode.WEAPI, "POST", usePersistedCookies = true)
    }

    @Throws(IOException::class)
    suspend fun getPlaylistDetail(playlistId: Long, n: Int = 100000, s: Int = 8): String {
        val url = "${NeteaseEndpoints.BASE_URL}${NeteaseEndpoints.PLAYLIST_DETAIL}"
        val params = mutableMapOf<String, Any>(
            "id" to playlistId.toString(),
            "n" to n.toString(),
            "s" to s.toString()
        )
        return request(url, params, CryptoMode.API, "POST", usePersistedCookies = true)
    }

    @Throws(IOException::class)
    suspend fun getLyricNew(songId: Long): String {
        val params = mutableMapOf<String, Any>(
            "id" to songId.toString(),
            "cp" to "false",
            "lv" to 0,
            "tv" to 1,
            "rv" to 0,
            "yv" to 1,
            "ytv" to 1,
            "yrv" to 0,
        )

        suspend fun call(): String = this.callEApi(
            NeteaseEndpoints.SONG_LYRIC,
            params,
            usePersistedCookies = true,
            retryHttp1OnStreamReset = true
        )

        var resp = call()
        try {
            val code = kotlinx.serialization.json.Json.parseToJsonElement(resp)
                .let { it as? kotlinx.serialization.json.JsonObject }
                ?.get("code")
                ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() } ?: 200
            if (code == 301 && this.hasLogin()) {
                try { this.ensureWeapiSession() } catch (_: Exception) {}
                resp = call()
            }
        } catch (_: Exception) { }
        return resp
    }

    suspend fun close() {
        httpClient.close()
        http1RetryClient.close()
    }
}

/** Cookie 数据类 */
private data class Cookie(
    val name: String,
    val value: String,
    val domain: String,
    val path: String
)

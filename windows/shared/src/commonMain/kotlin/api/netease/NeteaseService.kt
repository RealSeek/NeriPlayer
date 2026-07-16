package api.netease

import io.ktor.http.URLBuilder
import io.ktor.client.*
import io.ktor.client.engine.okhttp.*
import io.ktor.client.plugins.*
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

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
 * 网易云音乐服务高层接口
 *
 * 提供类型安全的 API 调用和结果解析
 */
class NeteaseService(
    httpClient: HttpClient? = null
) {
    private val api: NeteaseApi
    private val client: HttpClient
    private val ownsClient = httpClient == null
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    init {
        client = httpClient ?: HttpClient(OkHttp) {
            install(HttpTimeout) {
                requestTimeoutMillis = 30000
                connectTimeoutMillis = 15000
                socketTimeoutMillis = 15000
            }
        }
        api = NeteaseApi(client)
    }

    // ==================== 认证相关 ====================

    /**
     * 预热匿名会话：访问网易云首页获取风控所需的匿名 cookie
     * （NMTID / _ntes_nuid / __csrf 等）。未登录时的搜索、取流都依赖它。
     */
    suspend fun warmUpSession() {
        runCatching { api.ensureWeapiSession() }
    }

    /**
     * 设置登录 Cookie
     */
    fun setLoginCookies(cookies: Map<String, String>) {
        api.setPersistedCookies(cookies)
    }

    /**
     * 是否已登录
     */
    fun isLoggedIn(): Boolean = api.hasLogin()

    /**
     * 获取当前 Cookie
     */
    fun getCookies(): Map<String, String> = api.getCookies()

    /**
     * 登出
     */
    fun logout() = api.logout()

    fun close() {
        if (ownsClient) {
            client.close()
        }
    }

    suspend fun createQrLogin(): Result<NeteaseQrLoginSession> = runCatching {
        val response = api.createQrLoginKey()
        val responseObject = json.parseToJsonElement(response).jsonObject
        val code = responseObject["code"]?.jsonPrimitive?.content?.toIntOrNull() ?: -1
        check(code == 200) { "创建二维码失败：${response.take(300)}" }
        val key = responseObject["unikey"]?.jsonPrimitive?.content
            ?: responseObject["data"]?.jsonObject?.get("unikey")?.jsonPrimitive?.content
            ?: error("二维码响应缺少 unikey")
        NeteaseQrLoginSession(
            key = key,
            qrContent = "https://music.163.com/login?codekey=$key"
        )
    }

    suspend fun checkQrLogin(key: String): Result<NeteaseQrLoginCheckResult> = runCatching {
        val response = api.checkQrLogin(key)
        val responseObject = json.parseToJsonElement(response).jsonObject
        val code = responseObject["code"]?.jsonPrimitive?.content?.toIntOrNull() ?: -1
        val message = responseObject["message"]?.jsonPrimitive?.content
            ?: responseObject["msg"]?.jsonPrimitive?.content
            ?: when (code) {
                800 -> "二维码已失效"
                801 -> "等待扫码"
                802 -> "已扫码，等待确认"
                803 -> "登录成功"
                else -> "二维码登录状态异常"
            }
        val cookies = if (code == 803) api.getCookies() else emptyMap()
        if (code == 803 && !cookies["MUSIC_U"].isNullOrBlank()) {
            api.setPersistedCookies(cookies)
        }
        NeteaseQrLoginCheckResult(code = code, message = message, cookies = cookies)
    }

    /**
     * 获取当前用户 ID
     */
    suspend fun getCurrentUserId(): Result<Long> = runCatching {
        api.getCurrentUserId()
    }

    // ==================== 搜索 ====================

    /**
     * 搜索歌曲
     *
     * @return 返回歌曲详情列表和总数
     */
    suspend fun searchSongs(
        keyword: String,
        limit: Int = 30,
        offset: Int = 0
    ): Result<Pair<List<SongDetail>, Int>> = runCatching {
        val response = api.searchSongs(keyword, limit, offset)
        val jsonElement = json.parseToJsonElement(response)
        val resultObj = jsonElement.jsonObject["result"]?.jsonObject
            ?: throw Exception("Invalid search response: ${response.take(300)}")

        val songs = resultObj["songs"]?.jsonArray
            ?.map { json.decodeFromJsonElement(SongDetail.serializer(), it) }
            ?: emptyList()

        val songCount = resultObj["songCount"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0

        songs to songCount
    }

    // ==================== 歌曲详情 ====================

    /**
     * 获取歌曲详情
     */
    suspend fun getSongDetail(songId: Long): Result<SongDetail> = runCatching {
        val response = api.getSongDetail(listOf(songId))
        val jsonElement = json.parseToJsonElement(response)
        val songs = jsonElement.jsonObject["songs"]?.jsonArray
            ?: throw Exception("Invalid song detail response")

        if (songs.isEmpty()) {
            throw Exception("Song not found: $songId")
        }

        json.decodeFromJsonElement(SongDetail.serializer(), songs[0])
    }

    /**
     * 批量获取歌曲详情
     */
    suspend fun getSongDetails(songIds: List<Long>): Result<List<SongDetail>> = runCatching {
        if (songIds.isEmpty()) return@runCatching emptyList()

        val response = api.getSongDetail(songIds)
        val jsonElement = json.parseToJsonElement(response)
        val songs = jsonElement.jsonObject["songs"]?.jsonArray
            ?: throw Exception("Invalid song detail response")

        songs.map { json.decodeFromJsonElement(SongDetail.serializer(), it) }
    }

    // ==================== 播放 URL ====================

    /**
     * 获取歌曲播放 URL（标准音质）
     */
    suspend fun getSongUrl(songId: Long, bitrate: Int = 320000): Result<SongUrl?> = runCatching {
        val response = api.getSongUrl(songId, bitrate)
        val jsonElement = json.parseToJsonElement(response)
        val data = jsonElement.jsonObject["data"]?.jsonArray
            ?: throw Exception("Invalid song url response")

        if (data.isEmpty()) return@runCatching null

        json.decodeFromJsonElement(SongUrl.serializer(), data[0])
    }

    /**
     * 获取歌曲下载 URL（高音质）
     *
     * @param level 音质等级：standard, exhigh, lossless, hires, jyeffect, sky, jymaster
     */
    suspend fun getSongDownloadUrl(
        songId: Long,
        level: String = "lossless"
    ): Result<SongUrl?> = runCatching {
        val response = api.getSongDownloadUrl(songId, level)
        val jsonElement = json.parseToJsonElement(response)
        val data = jsonElement.jsonObject["data"]?.jsonArray
            ?: throw Exception("Invalid song download url response")

        if (data.isEmpty()) return@runCatching null

        json.decodeFromJsonElement(SongUrl.serializer(), data[0])
    }

    // ==================== 歌词 ====================

    /**
     * 获取歌词
     */
    suspend fun getLyric(songId: Long): Result<LyricResponse> = runCatching {
        val publicResult = runCatching {
            val response = client.get("${NeteaseEndpoints.BASE_URL}/api/song/lyric") {
                parameter("id", songId)
                parameter("lv", -1)
                parameter("tv", -1)
                parameter("rv", -1)
                parameter("yv", -1)
                parameter("ytv", -1)
                parameter("yrv", -1)
                header(HttpHeaders.Referrer, NeteaseEndpoints.BASE_URL)
                header(HttpHeaders.UserAgent, "Mozilla/5.0 NeriPlayer-Windows/1.0")
            }.bodyAsText()
            json.decodeFromString(LyricResponse.serializer(), response)
        }
        publicResult.getOrNull()?.takeIf { it.hasUsableLyric() }?.let { return@runCatching it }

        val eapiResult = runCatching {
            json.decodeFromString(LyricResponse.serializer(), api.getLyric(songId))
        }
        eapiResult.getOrNull()?.takeIf { it.hasUsableLyric() }
            ?: publicResult.getOrNull()
            ?: eapiResult.getOrThrow()
    }

    private fun LyricResponse.hasUsableLyric(): Boolean =
        !yrc?.lyric.isNullOrBlank() || !lrc?.lyric.isNullOrBlank()

    // ==================== 歌单 ====================

    /**
     * 获取歌单详情
     */
    suspend fun getPlaylistDetail(playlistId: Long): Result<Playlist> = runCatching {
        val response = api.getPlaylistDetail(playlistId)
        val jsonElement = json.parseToJsonElement(response)
        val playlist = jsonElement.jsonObject["playlist"]
            ?: throw Exception("Invalid playlist response")

        json.decodeFromJsonElement(Playlist.serializer(), playlist)
    }

    /**
     * 获取用户歌单列表
     */
    suspend fun getUserPlaylists(userId: Long): Result<List<Playlist>> = runCatching {
        val response = api.getUserPlaylists(userId, 0, 1000)
        val jsonElement = json.parseToJsonElement(response)
        val playlists = jsonElement.jsonObject["playlist"]?.jsonArray
            ?: throw Exception("Invalid user playlists response")

        playlists.map { json.decodeFromJsonElement(Playlist.serializer(), it) }
    }

    /**
     * 获取个性化推荐歌单。登录态失效时由调用方决定是否提示重新登录。
     */
    suspend fun getRecommendedPlaylists(limit: Int = 30): Result<List<Playlist>> = runCatching {
        val response = api.getRecommendedPlaylists(limit)
        val root = json.parseToJsonElement(response).jsonObject
        val code = root["code"]?.jsonPrimitive?.intOrNull ?: -1
        check(code == 200) { "推荐歌单获取失败：code=$code" }
        root["result"]?.jsonArray.orEmpty().mapNotNull { element ->
            parsePlaylistSummary(element.jsonObject, "picUrl")
        }
    }

    /**
     * 获取网易云官方排行榜。返回值与普通歌单共用详情加载流程。
     */
    suspend fun getToplists(): Result<List<Playlist>> = runCatching {
        val response = api.getToplists()
        val root = json.parseToJsonElement(response).jsonObject
        val code = root["code"]?.jsonPrimitive?.intOrNull ?: -1
        check(code == 200) { "排行榜获取失败：code=$code" }
        root["list"]?.jsonArray.orEmpty().mapNotNull { element ->
            parsePlaylistSummary(element.jsonObject, "coverImgUrl")
        }
    }

    // ==================== 喜欢 ====================

    /**
     * 喜欢歌曲
     */
    suspend fun likeSong(songId: Long, like: Boolean = true): Result<Boolean> = runCatching {
        val response = api.likeSong(songId, like)
        val jsonElement = json.parseToJsonElement(response)
        val code = jsonElement.jsonObject["code"]?.jsonPrimitive?.content?.toIntOrNull() ?: -1
        code == 200
    }

    /**
     * 获取用户喜欢的歌曲 ID 列表
     */
    suspend fun getUserLikedSongIds(userId: Long): Result<List<Long>> = runCatching {
        val response = api.getUserLikedSongIds(userId)
        val jsonElement = json.parseToJsonElement(response)
        val ids = jsonElement.jsonObject["ids"]?.jsonArray
            ?: throw Exception("Invalid liked songs response")

        ids.map { it.jsonPrimitive.content.toLong() }
    }

    // ==================== 工具方法 ====================

    /**
     * 从歌曲详情提取艺术家名称
     */
    fun extractArtistNames(song: SongDetail): String {
        return song.ar.mapNotNull { it.name.trim().takeIf(String::isNotEmpty) }
            .joinToString(", ")
            .ifBlank { "未知歌手" }
    }

    /**
     * 检查歌曲是否可播放
     */
    fun isSongPlayable(songUrl: SongUrl?): Boolean {
        return songUrl != null && !songUrl.url.isNullOrBlank() && songUrl.code == 200
    }

    /**
     * 获取歌曲封面 URL（指定尺寸）
     */
    fun getCoverUrl(url: String?, size: Int = 512): String? {
        return buildNeteaseCoverUrl(url, size)
    }

    private fun parsePlaylistSummary(item: JsonObject, primaryCoverField: String): Playlist? {
        val id = item["id"]?.jsonPrimitive?.longOrNull ?: return null
        val name = item["name"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank) ?: return null
        val creator = item["creator"]?.let { creatorElement ->
            runCatching { json.decodeFromJsonElement(Creator.serializer(), creatorElement) }.getOrNull()
        }
        return Playlist(
            id = id,
            name = name,
            coverImgUrl = item[primaryCoverField]?.jsonPrimitive?.contentOrNull
                ?: item["coverImgUrl"]?.jsonPrimitive?.contentOrNull
                ?: item["picUrl"]?.jsonPrimitive?.contentOrNull,
            creator = creator,
            subscribed = item["subscribed"]?.jsonPrimitive?.booleanOrNull ?: false,
            trackCount = item["trackCount"]?.jsonPrimitive?.intOrNull ?: 0,
            userId = item["userId"]?.jsonPrimitive?.longOrNull ?: creator?.userId ?: 0L,
            playCount = item["playCount"]?.jsonPrimitive?.longOrNull ?: 0L,
            bookCount = item["bookCount"]?.jsonPrimitive?.longOrNull ?: 0L,
            specialType = item["specialType"]?.jsonPrimitive?.intOrNull ?: 0,
            description = item["description"]?.jsonPrimitive?.contentOrNull
        )
    }
}

fun buildNeteaseCoverUrl(url: String?, size: Int = 512): String? {
    val normalized = url?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val normalizedSize = size.coerceAtLeast(1)
    return runCatching {
        URLBuilder(normalized).apply {
            parameters["param"] = "${normalizedSize}y$normalizedSize"
        }.buildString()
    }.getOrElse {
        val separator = if ('?' in normalized) '&' else '?'
        "$normalized${separator}param=${normalizedSize}y$normalizedSize"
    }
}

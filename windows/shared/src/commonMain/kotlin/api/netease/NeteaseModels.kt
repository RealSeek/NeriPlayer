package api.netease

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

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

/** 网易云 API 基础响应 */
@Serializable
data class NeteaseResponse<T>(
    val code: Int,
    val data: T? = null,
    val message: String? = null,
    val msg: String? = null
) {
    val isSuccess: Boolean get() = code == 200
    val errorMessage: String get() = message ?: msg ?: "Unknown error"
}

/** 歌曲详情 */
@Serializable
data class SongDetail(
    val id: Long,
    val name: String = "",
    val ar: List<Artist> = emptyList(),
    val al: Album? = null,
    val dt: Long = 0L,
    val pop: Double = 0.0,
    val fee: Int = 0,
    val privilege: Privilege? = null
)

/** 歌手信息 */
@Serializable
data class Artist(
    val id: Long,
    val name: String = "",
    val picUrl: String? = null,
    val alias: List<String> = emptyList()
)

/** 专辑信息 */
@Serializable
data class Album(
    val id: Long,
    val name: String = "",
    val picUrl: String? = null,
    val publishTime: Long = 0L
)

/** 权限信息 */
@Serializable
data class Privilege(
    val id: Long,
    val fee: Int = 0,
    val payed: Int = 0,
    val st: Int = 0,
    val pl: Int = 0,
    val dl: Int = 0,
    val sp: Int = 0,
    val cp: Int = 0,
    val subp: Int = 0,
    val cs: Boolean = false,
    val maxbr: Int = 0,
    val fl: Int = 0,
    val toast: Boolean = false,
    val flag: Int = 0
)

/** 歌曲 URL 信息 */
@Serializable
data class SongUrl(
    val id: Long,
    val url: String? = null,
    val br: Int = 0,
    val size: Long = 0L,
    val md5: String? = null,
    val code: Int = 200,
    val expi: Long = 0L,
    val type: String? = null,
    val gain: Double = 0.0,
    val fee: Int = 0,
    val uf: JsonElement? = null,
    val payed: Int = 0,
    val flag: Int = 0,
    val canExtend: Boolean = false,
    val freeTrialInfo: JsonElement? = null,
    val level: String? = null,
    val encodeType: String? = null
)

/** 歌单信息 */
@Serializable
data class Playlist(
    val id: Long,
    val name: String = "",
    val coverImgUrl: String? = null,
    val creator: Creator? = null,
    val subscribed: Boolean = false,
    val trackCount: Int = 0,
    val userId: Long = 0L,
    val playCount: Long = 0L,
    val bookCount: Long = 0L,
    val specialType: Int = 0,
    val description: String? = null,
    val tags: List<String> = emptyList(),
    val tracks: List<SongDetail> = emptyList()
)

/** 创建者信息 */
@Serializable
data class Creator(
    val userId: Long,
    val nickname: String = "",
    val avatarUrl: String? = null,
    val signature: String? = null
)

/** 用户账户信息 */
@Serializable
data class UserAccount(
    val id: Long,
    val userName: String,
    val type: Int = 0,
    val status: Int = 0,
    val whitelistAuthority: Int = 0,
    val createTime: Long = 0L,
    val tokenVersion: Int = 0,
    val ban: Int = 0,
    val baoyueVersion: Int = 0,
    val donateVersion: Int = 0,
    val vipType: Int = 0,
    val anonimousUser: Boolean = false
)

/** 用户个人信息 */
@Serializable
data class UserProfile(
    val userId: Long,
    val nickname: String,
    val avatarUrl: String? = null,
    val backgroundUrl: String? = null,
    val signature: String? = null,
    val gender: Int = 0,
    val birthday: Long = 0L,
    val province: Int = 0,
    val city: Int = 0,
    val follows: Int = 0,
    val followeds: Int = 0,
    val eventCount: Int = 0,
    val playlistCount: Int = 0,
    val playlistBeSubscribedCount: Int = 0
)

/** 歌词信息 */
@Serializable
data class LyricResponse(
    val sgc: Boolean = false,
    val sfy: Boolean = false,
    val qfy: Boolean = false,
    val lrc: LyricContent? = null,
    val klyric: LyricContent? = null,
    val tlyric: LyricContent? = null,
    val romalrc: LyricContent? = null,
    val yrc: LyricContent? = null,
    val ytlrc: LyricContent? = null,
    val code: Int = 200
)

/** 歌词内容 */
@Serializable
data class LyricContent(
    val version: Int = 0,
    val lyric: String? = null
)

/** 搜索结果 */
@Serializable
data class SearchResult(
    val songs: List<SongDetail> = emptyList(),
    val songCount: Int = 0,
    val hasMore: Boolean = false
)

/** 二维码登录会话 */
data class NeteaseQrLoginSession(
    val key: String,
    val qrContent: String
)

/** 二维码登录检查结果 */
data class NeteaseQrLoginCheckResult(
    val code: Int,
    val message: String,
    val cookies: Map<String, String> = emptyMap()
) {
    val isConfirmed: Boolean get() = code == 803
}

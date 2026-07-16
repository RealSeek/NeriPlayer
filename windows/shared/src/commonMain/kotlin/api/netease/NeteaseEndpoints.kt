package api.netease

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

/** 网易云音乐 API 端点常量 */
object NeteaseEndpoints {
    // 基础 URL
    const val BASE_URL = "https://music.163.com"
    const val INTERFACE_BASE_URL = "https://interface.music.163.com"
    const val INTERFACE3_BASE_URL = "https://interface3.music.163.com"

    // 认证相关
    const val LOGIN_CELLPHONE = "/w/login/cellphone"
    const val CAPTCHA_SENT = "/weapi/sms/captcha/sent"
    const val CAPTCHA_VERIFY = "/weapi/sms/captcha/verify"
    const val QR_UNIKEY = "/weapi/login/qrcode/unikey"
    const val QR_CHECK = "/weapi/login/qrcode/client/login"
    const val ACCOUNT_GET = "/weapi/w/nuser/account/get"

    // 歌曲相关
    const val SONG_DETAIL = "/weapi/v3/song/detail"
    const val SONG_URL = "/weapi/song/enhance/player/url"
    const val SONG_DOWNLOAD_URL = "/song/enhance/player/url/v1"
    const val SONG_LYRIC = "/song/lyric/v1"
    const val SONG_LIKE = "/weapi/song/like"
    const val SONG_LIKE_GET = "/weapi/song/like/get"

    // 歌单相关
    const val PLAYLIST_DETAIL = "/api/v6/playlist/detail"
    const val PLAYLIST_HIGHQUALITY_LIST = "/weapi/playlist/highquality/list"
    const val PLAYLIST_HIGHQUALITY_TAGS = "/api/playlist/highquality/tags"
    const val PERSONALIZED_PLAYLIST = "/weapi/personalized/playlist"
    const val TOPLIST_DETAIL = "/weapi/toplist/detail"
    const val USER_PLAYLIST = "/weapi/user/playlist"

    // 专辑相关
    const val ALBUM_DETAIL = "/weapi/v1/album"
    const val USER_ALBUMS = "/eapi/mine/rn/resource/list"

    // 歌手相关
    const val ARTIST_DETAIL = "/api/artist/head/info/get"
    const val ARTIST_DYNAMIC = "/api/artist/detail/dynamic"
    const val ARTIST_SONGS = "/api/v1/artist/songs"
    const val ARTIST_ALBUMS = "/api/artist/albums"

    // 电台相关
    const val DJ_RADIO_DETAIL = "/api/v6/playlist/detail"
    const val USER_DJ_RADIOS = "/weapi/user/djradio/get/subed"

    // 搜索
    const val CLOUD_SEARCH = "/weapi/cloudsearch/get/web"

    // User-Agent
    const val USER_AGENT = "Mozilla/5.0 (Linux; Android 10; NeriPlayer) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
    const val DESKTOP_USER_AGENT = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/149.0.0.0 Safari/537.36 Edg/149.0.0.0"
}

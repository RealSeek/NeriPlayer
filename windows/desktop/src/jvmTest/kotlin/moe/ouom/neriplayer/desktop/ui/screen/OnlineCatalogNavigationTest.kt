package moe.ouom.neriplayer.desktop.ui.screen

import api.bili.BiliSearchVideo
import api.netease.Album
import api.netease.Artist
import api.netease.SongDetail
import api.youtube.YouTubeSearchVideo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import model.SongItem
import player.BILIBILI_CHANNEL_ID
import player.NETEASE_CHANNEL_ID
import player.YOUTUBE_CHANNEL_ID

class OnlineCatalogNavigationTest {
    @Test
    fun `三个来源保留目录详情与搜索入口`() {
        assertEquals(listOf("推荐歌单", "排行榜", "我的歌单", "搜索"), NeteaseSourceMode.entries.map { it.title })
        assertEquals(listOf("我的收藏", "搜索"), BilibiliSourceMode.entries.map { it.title })
        assertEquals(listOf("为你推荐", "资料库", "搜索"), YouTubeSourceMode.entries.map { it.title })
    }

    @Test
    fun `远端目录歌曲使用稳定平台通道并延迟解析流地址`() {
        val netease = neteaseSongSeed(
            SongDetail(
                id = 1L,
                name = "网易歌曲",
                ar = listOf(Artist(2L, "歌手")),
                al = Album(3L, "专辑", "https://cover.test/netease"),
                dt = 120_000L
            )
        )
        val bili = bilibiliSongSeed(
            BiliSearchVideo(4L, "BVtest", "B站歌曲", "UP", "https://cover.test/bili", 121)
        )
        val youtube = youtubeSongSeed(
            YouTubeSearchVideo(
                "video-id",
                "YouTube 歌曲",
                "频道",
                "https://cover.test/youtube",
                122L,
                "https://music.youtube.com/watch?v=video-id"
            )
        )

        assertEquals(NETEASE_CHANNEL_ID, netease.channelId)
        assertEquals(BILIBILI_CHANNEL_ID, bili.channelId)
        assertEquals(YOUTUBE_CHANNEL_ID, youtube.channelId)
        assertNull(netease.streamUrl)
        assertNull(bili.streamUrl)
        assertNull(youtube.streamUrl)
        assertEquals("netease:1", netease.sourceStableKey)
        assertEquals("bilibili:BVtest", bili.sourceStableKey)
        assertEquals("youtube:video-id", youtube.sourceStableKey)
    }

    @Test
    fun `重复歌曲在详情列表中仍使用唯一 key`() {
        val song = youtubeSongSeed(
            YouTubeSearchVideo("same", "重复歌曲", "频道", "", 10L, "https://youtu.be/same")
        )
        assertNotEquals(remoteCollectionItemKey(song, 0), remoteCollectionItemKey(song, 1))
    }

    @Test
    fun `解析当前歌曲后仍保留完整播放队列`() {
        val seeds = listOf(
            SongItem(1L, "上一首", "歌手", "专辑", 0L, 10_000L, null, null),
            SongItem(2L, "当前歌曲", "歌手", "专辑", 0L, 20_000L, null, null),
            SongItem(3L, "下一首", "歌手", "专辑", 0L, 30_000L, null, null)
        )
        val resolved = seeds[1].copy(streamUrl = "https://audio.test/current.mp3")

        val queue = replaceResolvedQueueItem(seeds, 1, resolved)

        assertEquals(3, queue.size)
        assertEquals(seeds[0], queue[0])
        assertEquals(resolved, queue[1])
        assertEquals(seeds[2], queue[2])
    }
}

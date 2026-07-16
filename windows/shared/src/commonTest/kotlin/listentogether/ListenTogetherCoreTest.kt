package listentogether

import model.SongItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ListenTogetherCoreTest {
    @Test
    fun `歌曲模型保留稳定身份且只共享当前直链`() {
        val songs = listOf(song(1L), song(2L))

        val (tracks, index) = songs.toListenTogetherQueue(1, includeCurrentStreamUrl = true)

        assertEquals(1, index)
        assertNull(tracks[0].streamUrl)
        assertEquals("https://audio.example/2", tracks[1].streamUrl)
        assertEquals("youtubeMusic", tracks[1].channelId)
        assertEquals("youtube:2", tracks[1].stableKey)
    }

    @Test
    fun `远端轨道优先合并共享直链且不丢本地元数据`() {
        val local = song(9L).copy(customName = "自定义名称")
        val remote = local.toListenTogetherTrack(false).copy(
            name = "房间名称",
            streamUrl = "https://shared.example/9"
        )

        val restored = remote.toSongItem(local)

        assertEquals("房间名称", restored.name)
        assertEquals("自定义名称", restored.customName)
        assertEquals("https://shared.example/9", restored.streamUrl)
        assertEquals("youtube", restored.channelId)
    }

    @Test
    fun `服务端时间基准可以推导权威进度`() {
        val playback = ListenTogetherPlaybackState(
            state = "playing",
            basePositionMs = 10_000L,
            baseTimestampMs = 100_000L,
            playbackRate = 1.0
        )

        assertEquals(12_500L, playback.expectedPositionMs(nowMs = 102_000L, serverClockOffsetMs = 500L))
        assertEquals(10_000L, playback.copy(state = "paused").expectedPositionMs(999_999L))
    }

    @Test
    fun `漂移规划在小偏差时软调速大偏差时跳转`() {
        val soft = resolveListenTogetherSyncPlan(
            trackChanged = false,
            desiredPlaying = true,
            localPlaying = true,
            awaitingSharedStream = false,
            expectedPositionMs = 1_000L,
            localPositionMs = 500L,
            causeType = "PLAY"
        )
        val hard = resolveListenTogetherSyncPlan(
            trackChanged = false,
            desiredPlaying = true,
            localPlaying = true,
            awaitingSharedStream = false,
            expectedPositionMs = 5_000L,
            localPositionMs = 0L,
            causeType = "PLAY"
        )

        assertFalse(soft.shouldSeek)
        assertEquals(1.02f, soft.syncRate)
        assertTrue(hard.shouldSeek)
        assertEquals(1f, hard.syncRate)
    }

    @Test
    fun `房间号和昵称遵循服务端约束`() {
        assertEquals("AB23CD", normalizeListenTogetherRoomId("ab-23_cd"))
        assertTrue(validateListenTogetherRoomId("AB23CD"))
        assertFalse(validateListenTogetherRoomId("AB10IO"))
        assertEquals("测试User9", sanitizeListenTogetherNickname("  测试User9  "))
        assertNull(sanitizeListenTogetherNickname("User_Name"))
        assertNull(sanitizeListenTogetherNickname("UserЯ"))
        assertTrue(validateListenTogetherUserUuid("123e4567-e89b-42d3-a456-426614174000"))
    }

    private fun song(id: Long) = SongItem(
        id = id,
        name = "歌曲$id",
        artist = "艺术家",
        album = "专辑",
        albumId = 1L,
        durationMs = 180_000L,
        coverUrl = null,
        channelId = "youtube",
        audioId = id.toString(),
        sourceStableKey = "youtube:$id",
        streamUrl = "https://audio.example/$id"
    )
}

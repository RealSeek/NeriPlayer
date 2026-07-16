package player

import model.SongItem
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals

class PlaybackStatsTrackerTest {
    @Test
    fun `只累计真实播放的墙钟时间且暂停不会重复计数`() {
        val tracker = PlaybackStatsTracker(ZoneOffset.UTC)
        val song = testSong()
        val active = PlaybackInfo(isPlaying = true, playbackState = PlaybackState.STATE_READY)

        tracker.update(song, active, 1_000L)
        tracker.update(song, active, 2_000L)
        tracker.update(song, active.copy(isPlaying = false), 3_000L)
        tracker.update(song, active, 10_000L)
        tracker.update(song, active, 10_600L)

        val track = tracker.statsFlow.value.tracks.single()
        assertEquals(1L, track.playCount)
        assertEquals(1_600L, track.listenedMs)
        assertEquals(1L, tracker.statsFlow.value.daily.single().playCount)
    }

    @Test
    fun `播放结束后再次开始会增加次数且异常长间隔不计入`() {
        val tracker = PlaybackStatsTracker(ZoneOffset.UTC)
        val song = testSong()
        val active = PlaybackInfo(isPlaying = true, playbackState = PlaybackState.STATE_READY)

        tracker.update(song, active, 1_000L)
        tracker.update(song, active, 2_000L)
        tracker.update(song, PlaybackInfo(playbackState = PlaybackState.STATE_ENDED), 3_000L)
        tracker.update(song, active, 100_000L)
        tracker.update(song, active, 105_000L)

        val track = tracker.statsFlow.value.tracks.single()
        assertEquals(2L, track.playCount)
        assertEquals(1_000L, track.listenedMs)
    }

    private fun testSong() = SongItem(
        id = 1L,
        name = "测试",
        artist = "歌手",
        album = "专辑",
        albumId = 2L,
        durationMs = 60_000L,
        coverUrl = null,
        sourceStableKey = "test:1"
    )
}

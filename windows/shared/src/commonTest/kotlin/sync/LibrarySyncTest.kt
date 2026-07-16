package sync

import model.SongItem
import model.PlaybackStats
import model.Playlist
import model.TrackPlaybackStats
import model.toPlayedEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class LibrarySyncTest {
    @Test
    fun `合并保留两端独有歌曲并补齐元数据`() {
        val local = song(1L, "one").copy(matchedLyric = "[00:00]歌词")
        val remoteSame = song(1L, "one").copy(coverUrl = "https://example.test/cover.jpg")
        val remoteOnly = song(2L, "two")

        val result = mergeLibraries(listOf(local), listOf(remoteSame, remoteOnly))

        assertEquals(2, result.songs.size)
        assertEquals(0, result.localOnlyCount)
        assertEquals(1, result.remoteOnlyCount)
        assertEquals(1, result.mergedCount)
        val merged = result.songs.first { it.id == 1L }
        assertEquals("[00:00]歌词", merged.matchedLyric)
        assertEquals("https://example.test/cover.jpg", merged.coverUrl)
    }

    @Test
    fun `同步文档可以往返且拒绝未来版本`() {
        val document = LibrarySyncDocument(
            deviceId = "device-1",
            updatedAt = 123L,
            songs = listOf(song(1L, "one"))
        )

        val decoded = LibrarySyncCodec.decode(LibrarySyncCodec.encode(document))

        assertEquals(document, decoded)
        val error = runCatching {
            LibrarySyncCodec.decode("""{"version":99,"deviceId":"x","updatedAt":0,"songs":[]}""")
        }.exceptionOrNull()
        assertNotNull(error)
        assertTrue(error.message.orEmpty().contains("版本"))
    }

    @Test
    fun `版本一文档升级读取时新集合默认为空`() {
        val decoded = LibrarySyncCodec.decode(
            """{"version":1,"deviceId":"legacy","updatedAt":1,"songs":[]}"""
        )

        assertTrue(decoded.playlists.isEmpty())
        assertTrue(decoded.history.isEmpty())
        assertTrue(decoded.statsByDevice.isEmpty())
        assertTrue(decoded.tombstones.isEmpty())
    }

    @Test
    fun `墓碑会删除旧歌曲歌单和历史事件`() {
        val item = song(1L, "one").copy(addedAt = 1L)
        val playlist = Playlist(2L, "歌单", listOf(item), modifiedAt = 1L)
        val history = item.toPlayedEntry(1L, eventId = "event-1", eventDeviceId = "local")
        val remote = LibrarySyncState(
            tombstones = listOf(
                SyncTombstone(SyncEntityType.SONG, "one", 2L, "remote", "t1"),
                SyncTombstone(SyncEntityType.PLAYLIST, "2", 2L, "remote", "t2"),
                SyncTombstone(SyncEntityType.HISTORY, "event-1", 2L, "remote", "t3")
            )
        )

        val merged = mergeSyncStates(
            LibrarySyncState(listOf(item), listOf(playlist), listOf(history)),
            remote
        )

        assertTrue(merged.songs.isEmpty())
        assertTrue(merged.playlists.isEmpty())
        assertTrue(merged.history.isEmpty())
        assertEquals(3, merged.tombstones.size)
    }

    @Test
    fun `历史按事件 ID 去重且统计按设备版本聚合不翻倍`() {
        val item = song(1L, "one")
        val event = item.toPlayedEntry(10L, eventId = "event", eventDeviceId = "device-a")
        val statsA2 = PlaybackStats(listOf(TrackPlaybackStats("one", item, playCount = 3L, listenedMs = 30L)))
        val statsAOld = PlaybackStats(listOf(TrackPlaybackStats("one", item, playCount = 2L, listenedMs = 20L)))
        val statsB = PlaybackStats(listOf(TrackPlaybackStats("one", item, playCount = 4L, listenedMs = 40L)))

        val merged = mergeSyncStates(
            LibrarySyncState(
                history = listOf(event),
                statsByDevice = listOf(SyncDevicePlaybackStats("a", 2L, statsA2))
            ),
            LibrarySyncState(
                history = listOf(event),
                statsByDevice = listOf(
                    SyncDevicePlaybackStats("a", 1L, statsAOld),
                    SyncDevicePlaybackStats("b", 1L, statsB)
                )
            )
        )

        assertEquals(1, merged.history.size)
        assertEquals(7L, merged.playbackStats.totalPlayCount)
        assertEquals(70L, merged.playbackStats.totalListenedMs)
    }

    private fun song(id: Long, key: String) = SongItem(
        id = id,
        name = "歌曲$id",
        artist = "歌手",
        album = "专辑",
        albumId = 1L,
        durationMs = 1_000L,
        coverUrl = null,
        sourceStableKey = key
    )
}

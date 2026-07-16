package model

import kotlinx.serialization.Serializable

@Serializable
data class TrackPlaybackStats(
    val identityKey: String,
    val song: SongItem,
    val playCount: Long = 0L,
    val listenedMs: Long = 0L,
    val firstPlayedAt: Long = 0L,
    val lastPlayedAt: Long = 0L
)

@Serializable
data class DailyPlaybackStats(
    val date: String,
    val playCount: Long = 0L,
    val listenedMs: Long = 0L
)

@Serializable
data class PlaybackStats(
    val tracks: List<TrackPlaybackStats> = emptyList(),
    val daily: List<DailyPlaybackStats> = emptyList()
) {
    val totalPlayCount: Long
        get() = tracks.sumOf(TrackPlaybackStats::playCount)

    val totalListenedMs: Long
        get() = tracks.sumOf(TrackPlaybackStats::listenedMs)
}

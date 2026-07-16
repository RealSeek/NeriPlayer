package player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import model.DailyPlaybackStats
import model.PlaybackStats
import model.SongItem
import model.TrackPlaybackStats
import sync.syncIdentityKey
import java.time.Instant
import java.time.ZoneId

class PlaybackStatsTracker(
    private val zoneId: ZoneId = ZoneId.systemDefault()
) {
    private val tracks = linkedMapOf<String, TrackPlaybackStats>()
    private val daily = linkedMapOf<String, DailyPlaybackStats>()
    private val _statsFlow = MutableStateFlow(PlaybackStats())

    val statsFlow: StateFlow<PlaybackStats> = _statsFlow.asStateFlow()

    private var currentIdentity: String? = null
    private var sessionCounted = false
    private var lastActiveAt: Long? = null

    fun restore(stats: PlaybackStats) {
        tracks.clear()
        tracks.putAll(stats.tracks.associateBy(TrackPlaybackStats::identityKey))
        daily.clear()
        daily.putAll(stats.daily.associateBy(DailyPlaybackStats::date))
        currentIdentity = null
        sessionCounted = false
        lastActiveAt = null
        publish()
    }

    fun update(song: SongItem?, playbackInfo: PlaybackInfo, nowMillis: Long) {
        val identity = song?.syncIdentityKey()
        if (identity != currentIdentity) {
            currentIdentity = identity
            sessionCounted = false
            lastActiveAt = null
        }
        if (song == null || identity == null) return

        if (playbackInfo.playbackState == PlaybackState.STATE_ENDED ||
            playbackInfo.playbackState == PlaybackState.STATE_IDLE ||
            playbackInfo.playbackState == PlaybackState.STATE_ERROR
        ) {
            sessionCounted = false
            lastActiveAt = null
            return
        }

        val active = playbackInfo.isPlaying && playbackInfo.playbackState == PlaybackState.STATE_READY
        if (!active) {
            lastActiveAt = null
            return
        }

        val date = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate().toString()
        var changed = false
        if (!sessionCounted) {
            val previous = tracks[identity]
            tracks[identity] = TrackPlaybackStats(
                identityKey = identity,
                song = song,
                playCount = (previous?.playCount ?: 0L) + 1L,
                listenedMs = previous?.listenedMs ?: 0L,
                firstPlayedAt = previous?.firstPlayedAt?.takeIf { it > 0L } ?: nowMillis,
                lastPlayedAt = nowMillis
            )
            val day = daily[date]
            daily[date] = DailyPlaybackStats(
                date = date,
                playCount = (day?.playCount ?: 0L) + 1L,
                listenedMs = day?.listenedMs ?: 0L
            )
            sessionCounted = true
            changed = true
        }

        val delta = lastActiveAt?.let { nowMillis - it } ?: 0L
        if (delta in 1..MAX_TICK_MS) {
            val previous = tracks.getValue(identity)
            tracks[identity] = previous.copy(
                song = song,
                listenedMs = previous.listenedMs + delta,
                lastPlayedAt = nowMillis
            )
            val day = daily[date] ?: DailyPlaybackStats(date)
            daily[date] = day.copy(listenedMs = day.listenedMs + delta)
            changed = true
        }
        lastActiveAt = nowMillis
        if (changed) publish()
    }

    private fun publish() {
        _statsFlow.value = PlaybackStats(
            tracks = tracks.values.sortedByDescending(TrackPlaybackStats::lastPlayedAt),
            daily = daily.values.sortedByDescending(DailyPlaybackStats::date)
        )
    }

    companion object {
        private const val MAX_TICK_MS = 2_000L
    }
}

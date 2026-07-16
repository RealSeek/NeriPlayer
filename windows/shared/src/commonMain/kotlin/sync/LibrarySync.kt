package sync

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import model.DailyPlaybackStats
import model.PlaybackStats
import model.PlayedEntry
import model.Playlist
import model.SongItem
import model.TrackPlaybackStats
import model.normalizedSyncCausalTokens
import model.withoutEphemeralStream

@Serializable
enum class SyncEntityType {
    SONG,
    PLAYLIST,
    HISTORY
}

@Serializable
data class SyncTombstone(
    val entityType: SyncEntityType,
    val entityKey: String,
    val deletedAt: Long,
    val deviceId: String,
    val tombstoneId: String
)

@Serializable
data class SyncDevicePlaybackStats(
    val deviceId: String,
    val updatedAt: Long,
    val stats: PlaybackStats
)

@Serializable
data class LibrarySyncDocument(
    val version: Int = CURRENT_LIBRARY_SYNC_VERSION,
    val deviceId: String,
    val updatedAt: Long,
    val songs: List<SongItem> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val history: List<PlayedEntry> = emptyList(),
    val statsByDevice: List<SyncDevicePlaybackStats> = emptyList(),
    val tombstones: List<SyncTombstone> = emptyList(),
    @SerialName("playbackStats") val legacyPlaybackStats: PlaybackStats? = null
)

data class LibrarySyncState(
    val songs: List<SongItem> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val history: List<PlayedEntry> = emptyList(),
    val playbackStats: PlaybackStats = PlaybackStats(),
    val statsByDevice: List<SyncDevicePlaybackStats> = emptyList(),
    val tombstones: List<SyncTombstone> = emptyList()
)

data class LibraryMergeResult(
    val songs: List<SongItem>,
    val localOnlyCount: Int,
    val remoteOnlyCount: Int,
    val mergedCount: Int
)

object LibrarySyncCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = true
    }

    fun encode(document: LibrarySyncDocument): String = json.encodeToString(document.withoutEphemeralStreams())

    fun decode(content: String): LibrarySyncDocument {
        val document = json.decodeFromString<LibrarySyncDocument>(content)
        require(document.version <= CURRENT_LIBRARY_SYNC_VERSION) {
            "不支持的同步文档版本：${document.version}"
        }
        return document
    }
}

private fun LibrarySyncDocument.withoutEphemeralStreams(): LibrarySyncDocument = copy(
    songs = songs.map(SongItem::withoutEphemeralStream),
    playlists = playlists.map { it.copy(songs = it.songs.map(SongItem::withoutEphemeralStream)) },
    history = history.map { it.withoutEphemeralStream() },
    statsByDevice = statsByDevice.map { shard ->
        shard.copy(stats = shard.stats.copy(tracks = shard.stats.tracks.map { it.copy(song = it.song.withoutEphemeralStream()) }))
    },
    legacyPlaybackStats = legacyPlaybackStats?.copy(
        tracks = legacyPlaybackStats.tracks.map { it.copy(song = it.song.withoutEphemeralStream()) }
    )
)

fun mergeLibraries(local: List<SongItem>, remote: List<SongItem>): LibraryMergeResult {
    val localByKey = local.associateBy(SongItem::syncIdentityKey)
    val remoteByKey = remote.associateBy(SongItem::syncIdentityKey)
    val allKeys = linkedSetOf<String>().apply {
        addAll(localByKey.keys)
        addAll(remoteByKey.keys)
    }
    var localOnlyCount = 0
    var remoteOnlyCount = 0
    var mergedCount = 0

    val songs = allKeys.mapNotNull { key ->
        val localSong = localByKey[key]
        val remoteSong = remoteByKey[key]
        when {
            localSong == null -> remoteSong.also { remoteOnlyCount++ }
            remoteSong == null -> localSong.also { localOnlyCount++ }
            else -> mergeSong(localSong, remoteSong).also { mergedCount++ }
        }
    }.sortedWith(
        compareByDescending<SongItem> { it.addedAt }
            .thenBy { it.name.lowercase() }
            .thenBy { it.id }
    )

    return LibraryMergeResult(songs, localOnlyCount, remoteOnlyCount, mergedCount)
}

fun mergeSyncStates(local: LibrarySyncState, remote: LibrarySyncState): LibrarySyncState {
    val tombstones = mergeTombstones(local.tombstones, remote.tombstones)
    val tombstonesByEntity = tombstones.associateBy { it.entityType to it.entityKey }
    val songs = mergeLibraries(local.songs, remote.songs).songs.filter { song ->
        val tombstone = tombstonesByEntity[SyncEntityType.SONG to song.syncIdentityKey()]
        tombstone == null || song.addedAt > tombstone.deletedAt
    }
    val playlists = mergePlaylists(local.playlists, remote.playlists).filter { playlist ->
        val tombstone = tombstonesByEntity[SyncEntityType.PLAYLIST to playlist.id.toString()]
        tombstone == null || playlist.modifiedAt > tombstone.deletedAt
    }
    val history = mergeHistory(local.history, remote.history).filter { entry ->
        val tombstone = tombstonesByEntity[SyncEntityType.HISTORY to entry.syncEventKey()]
        tombstone == null || entry.playedAt > tombstone.deletedAt
    }.sortedByDescending(PlayedEntry::playedAt).take(MAX_SYNC_HISTORY)
    val statsByDevice = mergeStatsByDevice(local.statsByDevice, remote.statsByDevice)

    return LibrarySyncState(
        songs = songs,
        playlists = playlists,
        history = history,
        playbackStats = aggregatePlaybackStats(statsByDevice),
        statsByDevice = statsByDevice,
        tombstones = tombstones
    )
}

fun SongItem.syncIdentityKey(): String = when {
    !sourceStableKey.isNullOrBlank() -> sourceStableKey
    !localFilePath.isNullOrBlank() -> "local:${localFilePath.lowercase()}"
    else -> "song:$id:$albumId"
}

fun PlayedEntry.syncEventKey(): String = eventId?.takeIf { it.isNotBlank() }
    ?: "legacy:${eventDeviceId.orEmpty()}:$playedAt:${sourceStableKey ?: "$id:$albumId:${localFilePath ?: mediaUri.orEmpty()}"}"

fun mergeTombstones(local: List<SyncTombstone>, remote: List<SyncTombstone>): List<SyncTombstone> =
    (local + remote)
        .groupBy { it.entityType to it.entityKey }
        .values
        .map { candidates ->
            candidates.maxWithOrNull(
                compareBy<SyncTombstone>(SyncTombstone::deletedAt)
                    .thenBy(SyncTombstone::deviceId)
                    .thenBy(SyncTombstone::tombstoneId)
            )!!
        }
        .sortedWith(compareBy<SyncTombstone> { it.entityType.name }.thenBy { it.entityKey })

fun rebaseLocalStatsShard(
    aggregate: PlaybackStats,
    existingShards: List<SyncDevicePlaybackStats>,
    deviceId: String,
    updatedAt: Long
): List<SyncDevicePlaybackStats> {
    val otherShards = existingShards.filterNot { it.deviceId == deviceId }
    val otherAggregate = aggregatePlaybackStats(otherShards)
    val localStats = subtractPlaybackStats(aggregate, otherAggregate)
    return (otherShards + SyncDevicePlaybackStats(deviceId, updatedAt, localStats))
        .sortedBy(SyncDevicePlaybackStats::deviceId)
}

fun aggregatePlaybackStats(shards: List<SyncDevicePlaybackStats>): PlaybackStats {
    val tracks = linkedMapOf<String, TrackPlaybackStats>()
    val daily = linkedMapOf<String, DailyPlaybackStats>()
    shards.forEach { shard ->
        shard.stats.tracks.forEach { incoming ->
            val current = tracks[incoming.identityKey]
            tracks[incoming.identityKey] = if (current == null) incoming else current.copy(
                song = mergeSong(current.song, incoming.song),
                playCount = current.playCount + incoming.playCount,
                listenedMs = current.listenedMs + incoming.listenedMs,
                firstPlayedAt = listOf(current.firstPlayedAt, incoming.firstPlayedAt).filter { it > 0L }.minOrNull() ?: 0L,
                lastPlayedAt = maxOf(current.lastPlayedAt, incoming.lastPlayedAt)
            )
        }
        shard.stats.daily.forEach { incoming ->
            val current = daily[incoming.date]
            daily[incoming.date] = if (current == null) incoming else current.copy(
                playCount = current.playCount + incoming.playCount,
                listenedMs = current.listenedMs + incoming.listenedMs
            )
        }
    }
    return PlaybackStats(
        tracks = tracks.values.sortedByDescending(TrackPlaybackStats::lastPlayedAt),
        daily = daily.values.sortedByDescending(DailyPlaybackStats::date)
    )
}

private fun subtractPlaybackStats(total: PlaybackStats, subtract: PlaybackStats): PlaybackStats {
    val subtractTracks = subtract.tracks.associateBy(TrackPlaybackStats::identityKey)
    val tracks = total.tracks.mapNotNull { track ->
        val other = subtractTracks[track.identityKey]
        track.copy(
            playCount = (track.playCount - (other?.playCount ?: 0L)).coerceAtLeast(0L),
            listenedMs = (track.listenedMs - (other?.listenedMs ?: 0L)).coerceAtLeast(0L)
        ).takeIf { it.playCount > 0L || it.listenedMs > 0L }
    }
    val subtractDaily = subtract.daily.associateBy(DailyPlaybackStats::date)
    val daily = total.daily.mapNotNull { day ->
        val other = subtractDaily[day.date]
        day.copy(
            playCount = (day.playCount - (other?.playCount ?: 0L)).coerceAtLeast(0L),
            listenedMs = (day.listenedMs - (other?.listenedMs ?: 0L)).coerceAtLeast(0L)
        ).takeIf { it.playCount > 0L || it.listenedMs > 0L }
    }
    return PlaybackStats(tracks, daily)
}

private fun mergeStatsByDevice(
    local: List<SyncDevicePlaybackStats>,
    remote: List<SyncDevicePlaybackStats>
): List<SyncDevicePlaybackStats> = (local + remote)
    .groupBy(SyncDevicePlaybackStats::deviceId)
    .map { (deviceId, candidates) ->
        val newestTime = candidates.maxOf(SyncDevicePlaybackStats::updatedAt)
        val newest = candidates.filter { it.updatedAt == newestTime }
        SyncDevicePlaybackStats(
            deviceId = deviceId,
            updatedAt = newestTime,
            stats = newest.map(SyncDevicePlaybackStats::stats).reduce(::maxPlaybackStats)
        )
    }
    .sortedBy(SyncDevicePlaybackStats::deviceId)

private fun maxPlaybackStats(first: PlaybackStats, second: PlaybackStats): PlaybackStats {
    val tracks = (first.tracks + second.tracks).groupBy(TrackPlaybackStats::identityKey).map { (_, values) ->
        values.reduce { current, incoming ->
            current.copy(
                song = mergeSong(current.song, incoming.song),
                playCount = maxOf(current.playCount, incoming.playCount),
                listenedMs = maxOf(current.listenedMs, incoming.listenedMs),
                firstPlayedAt = listOf(current.firstPlayedAt, incoming.firstPlayedAt).filter { it > 0L }.minOrNull() ?: 0L,
                lastPlayedAt = maxOf(current.lastPlayedAt, incoming.lastPlayedAt)
            )
        }
    }
    val daily = (first.daily + second.daily).groupBy(DailyPlaybackStats::date).map { (_, values) ->
        values.reduce { current, incoming ->
            current.copy(
                playCount = maxOf(current.playCount, incoming.playCount),
                listenedMs = maxOf(current.listenedMs, incoming.listenedMs)
            )
        }
    }
    return PlaybackStats(tracks, daily)
}

private fun mergePlaylists(local: List<Playlist>, remote: List<Playlist>): List<Playlist> {
    val localMap = local.associateBy(Playlist::id)
    val remoteMap = remote.associateBy(Playlist::id)
    return (localMap.keys + remoteMap.keys).distinct().mapNotNull { id ->
        val left = localMap[id]
        val right = remoteMap[id]
        when {
            left == null -> right
            right == null -> left
            left.modifiedAt > right.modifiedAt -> left
            right.modifiedAt > left.modifiedAt -> right
            else -> {
                val preferred = listOf(left, right).minBy { "${it.name}\u0000${it.customCoverUrl.orEmpty()}" }
                preferred.copy(
                    songs = mergeLibraries(left.songs, right.songs).songs,
                    customCoverUrl = preferred.customCoverUrl ?: (if (preferred === left) right else left).customCoverUrl
                )
            }
        }
    }.sortedWith(compareBy<Playlist> { it.id >= 0L }.thenByDescending { it.modifiedAt }.thenBy { it.id })
}

private fun mergeHistory(local: List<PlayedEntry>, remote: List<PlayedEntry>): List<PlayedEntry> =
    (local + remote).groupBy(PlayedEntry::syncEventKey).map { (_, values) ->
        values.maxWithOrNull(compareBy<PlayedEntry>(PlayedEntry::playedAt).thenBy { it.name })!!
    }

private fun mergeSong(local: SongItem, remote: SongItem): SongItem {
    val preferred = if (richnessScore(remote) > richnessScore(local)) remote else local
    val fallback = if (preferred === local) remote else local
    return preferred.copy(
        name = preferred.name.ifBlank { fallback.name },
        artist = preferred.artist.ifBlank { fallback.artist },
        album = preferred.album.ifBlank { fallback.album },
        coverUrl = preferred.coverUrl ?: fallback.coverUrl,
        mediaUri = preferred.mediaUri ?: fallback.mediaUri,
        matchedLyric = preferred.matchedLyric ?: fallback.matchedLyric,
        matchedTranslatedLyric = preferred.matchedTranslatedLyric ?: fallback.matchedTranslatedLyric,
        matchedLyricSource = preferred.matchedLyricSource ?: fallback.matchedLyricSource,
        matchedSongId = preferred.matchedSongId ?: fallback.matchedSongId,
        customCoverUrl = preferred.customCoverUrl ?: fallback.customCoverUrl,
        customName = preferred.customName ?: fallback.customName,
        customArtist = preferred.customArtist ?: fallback.customArtist,
        originalName = preferred.originalName ?: fallback.originalName,
        originalArtist = preferred.originalArtist ?: fallback.originalArtist,
        originalCoverUrl = preferred.originalCoverUrl ?: fallback.originalCoverUrl,
        originalLyric = preferred.originalLyric ?: fallback.originalLyric,
        originalTranslatedLyric = preferred.originalTranslatedLyric ?: fallback.originalTranslatedLyric,
        localFileName = preferred.localFileName ?: fallback.localFileName,
        localFilePath = preferred.localFilePath ?: fallback.localFilePath,
        channelId = preferred.channelId ?: fallback.channelId,
        audioId = preferred.audioId ?: fallback.audioId,
        subAudioId = preferred.subAudioId ?: fallback.subAudioId,
        playlistContextId = preferred.playlistContextId ?: fallback.playlistContextId,
        sourceStableKey = preferred.sourceStableKey ?: fallback.sourceStableKey,
        streamUrl = preferred.streamUrl ?: fallback.streamUrl,
        streamMimeType = preferred.streamMimeType ?: fallback.streamMimeType,
        streamExpiresAt = maxOf(preferred.streamExpiresAt ?: 0L, fallback.streamExpiresAt ?: 0L).takeIf { it > 0L },
        neteaseArtists = preferred.neteaseArtists?.takeIf { it.isNotEmpty() } ?: fallback.neteaseArtists,
        addedAt = maxOf(preferred.addedAt, fallback.addedAt),
        syncMembershipTokens = (preferred.syncMembershipTokens.orEmpty() + fallback.syncMembershipTokens.orEmpty())
            .normalizedSyncCausalTokens()
    )
}

private fun richnessScore(song: SongItem): Int = listOf(
    song.coverUrl,
    song.mediaUri,
    song.matchedLyric,
    song.matchedTranslatedLyric,
    song.customCoverUrl,
    song.customName,
    song.customArtist,
    song.originalLyric,
    song.localFilePath,
    song.streamUrl
).count { !it.isNullOrBlank() }

const val CURRENT_LIBRARY_SYNC_VERSION = 2
private const val MAX_SYNC_HISTORY = 1_000

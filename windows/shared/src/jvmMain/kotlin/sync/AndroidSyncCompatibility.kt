@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package sync

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToByteArray
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber
import model.MusicPlatform
import model.PlaybackStats
import model.PlayedEntry
import model.Playlist
import model.SongItem
import model.SyncCausalToken
import model.TrackPlaybackStats
import model.normalizedSyncCausalTokens
import model.toPlayedEntry
import model.toSongItem
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

@Serializable
data class AndroidSyncData(
    @ProtoNumber(1) val version: String = "2.0",
    @ProtoNumber(2) val deviceId: String,
    @ProtoNumber(3) val deviceName: String,
    @ProtoNumber(4) val lastModified: Long = System.currentTimeMillis(),
    @ProtoNumber(5) val playlists: List<AndroidSyncPlaylist> = emptyList(),
    @ProtoNumber(6) val favoritePlaylists: List<AndroidSyncFavoritePlaylist> = emptyList(),
    @ProtoNumber(7) val recentPlays: List<AndroidSyncRecentPlay> = emptyList(),
    @ProtoNumber(8) val syncLog: List<AndroidSyncLogEntry> = emptyList(),
    @ProtoNumber(9) val recentPlayDeletions: List<AndroidSyncRecentPlayDeletion> = emptyList(),
    @ProtoNumber(10) val playbackStats: List<AndroidSyncTrackStat> = emptyList(),
    @ProtoNumber(11) val playbackStatsClearedAt: Long = 0L,
    @ProtoNumber(12) val playbackStatBuckets: List<AndroidSyncPlaybackStatBucket> = emptyList(),
    @ProtoNumber(13) val playlistSongDeletions: List<AndroidSyncPlaylistSongDeletion> = emptyList()
)

@Serializable
data class AndroidSyncPlaylist(
    @ProtoNumber(1) val id: Long,
    @ProtoNumber(2) val name: String,
    @ProtoNumber(3) val songs: List<AndroidSyncSong>,
    @ProtoNumber(4) val createdAt: Long,
    @ProtoNumber(5) val modifiedAt: Long,
    @ProtoNumber(6) val isDeleted: Boolean = false,
    @ProtoNumber(7) val songOrderVersion: Int = 0
)

@Serializable
data class AndroidSyncSong(
    @ProtoNumber(1) val id: Long = 0L,
    @ProtoNumber(2) val name: String = "",
    @ProtoNumber(3) val artist: String = "",
    @ProtoNumber(4) val album: String = "",
    @ProtoNumber(5) val albumId: Long = 0L,
    @ProtoNumber(6) val durationMs: Long = 0L,
    @ProtoNumber(7) val coverUrl: String? = null,
    @ProtoNumber(8) val mediaUri: String? = null,
    @ProtoNumber(9) val addedAt: Long = 0L,
    @ProtoNumber(10) val matchedLyric: String? = null,
    @ProtoNumber(11) val matchedTranslatedLyric: String? = null,
    @ProtoNumber(12) val matchedLyricSource: String? = null,
    @ProtoNumber(13) val matchedSongId: String? = null,
    @ProtoNumber(14) val userLyricOffsetMs: Long = 0L,
    @ProtoNumber(15) val customCoverUrl: String? = null,
    @ProtoNumber(16) val customName: String? = null,
    @ProtoNumber(17) val customArtist: String? = null,
    @ProtoNumber(18) val originalName: String? = null,
    @ProtoNumber(19) val originalArtist: String? = null,
    @ProtoNumber(20) val originalCoverUrl: String? = null,
    @ProtoNumber(21) val originalLyric: String? = null,
    @ProtoNumber(22) val originalTranslatedLyric: String? = null,
    @ProtoNumber(23) val channelId: String? = null,
    @ProtoNumber(24) val audioId: String? = null,
    @ProtoNumber(25) val subAudioId: String? = null,
    @ProtoNumber(26) val playlistContextId: String? = null,
    @ProtoNumber(27) val syncMembershipTokens: List<SyncCausalToken> = emptyList()
)

@Serializable
data class AndroidSyncRecentPlay(
    @ProtoNumber(1) val songId: Long = 0L,
    @ProtoNumber(2) val song: AndroidSyncSong = AndroidSyncSong(),
    @ProtoNumber(3) val playedAt: Long = 0L,
    @ProtoNumber(4) val deviceId: String = ""
)

@Serializable
data class AndroidSyncRecentPlayDeletion(
    @ProtoNumber(1) val songId: Long = 0L,
    @ProtoNumber(2) val album: String = "",
    @ProtoNumber(3) val mediaUri: String? = null,
    @ProtoNumber(4) val deletedAt: Long = 0L,
    @ProtoNumber(5) val deviceId: String = ""
)

@Serializable
data class AndroidSyncPlaylistSongDeletion(
    @ProtoNumber(1) val playlistId: Long = 0L,
    @ProtoNumber(2) val songId: Long = 0L,
    @ProtoNumber(3) val album: String = "",
    @ProtoNumber(4) val mediaUri: String? = null,
    @ProtoNumber(5) val deletedAt: Long = 0L,
    @ProtoNumber(6) val deviceId: String = "",
    @ProtoNumber(7) val removedMembershipTokens: List<SyncCausalToken> = emptyList()
)

@Serializable
data class AndroidSyncFavoritePlaylist(
    @ProtoNumber(1) val id: Long,
    @ProtoNumber(2) val name: String = "",
    @ProtoNumber(3) val coverUrl: String? = null,
    @ProtoNumber(4) val trackCount: Int = 0,
    @ProtoNumber(5) val source: String = "",
    @ProtoNumber(6) val songs: List<AndroidSyncSong> = emptyList(),
    @ProtoNumber(7) val addedTime: Long = 0L,
    @ProtoNumber(8) val modifiedAt: Long = addedTime,
    @ProtoNumber(9) val isDeleted: Boolean = false,
    @ProtoNumber(10) val sortOrder: Long = addedTime,
    @ProtoNumber(11) val browseId: String? = null,
    @ProtoNumber(12) val playlistId: String? = null,
    @ProtoNumber(13) val subtitle: String? = null
)

@Serializable
data class AndroidSyncLogEntry(
    @ProtoNumber(1) val timestamp: Long,
    @ProtoNumber(2) val deviceId: String,
    @ProtoNumber(3) val action: AndroidSyncAction,
    @ProtoNumber(4) val playlistId: Long? = null,
    @ProtoNumber(5) val songId: Long? = null,
    @ProtoNumber(6) val details: String? = null
)

@Serializable
enum class AndroidSyncAction {
    CREATE_PLAYLIST,
    DELETE_PLAYLIST,
    RENAME_PLAYLIST,
    ADD_SONG,
    REMOVE_SONG,
    REORDER_SONGS,
    PLAY_SONG
}

@Serializable
data class AndroidSyncPlaybackCounterShard(
    @ProtoNumber(1) val deviceId: String = "",
    @ProtoNumber(2) val epochStartedAt: Long = 0L,
    @ProtoNumber(3) val totalListenMs: Long = 0L,
    @ProtoNumber(4) val playCount: Int = 0,
    @ProtoNumber(5) val firstPlayedAt: Long = 0L,
    @ProtoNumber(6) val lastPlayedAt: Long = 0L
)

@Serializable
data class AndroidSyncTrackStat(
    @ProtoNumber(1) val identityKey: String = "",
    @ProtoNumber(2) val name: String = "",
    @ProtoNumber(3) val artist: String = "",
    @ProtoNumber(4) val album: String = "",
    @ProtoNumber(5) val totalListenMs: Long = 0L,
    @ProtoNumber(6) val playCount: Int = 0,
    @ProtoNumber(7) val lastPlayedAt: Long = 0L,
    @ProtoNumber(8) val firstPlayedAt: Long = 0L,
    @ProtoNumber(9) val coverUrl: String? = null,
    @ProtoNumber(10) val durationMs: Long = 0L,
    @ProtoNumber(11) val mediaUri: String? = null,
    @ProtoNumber(12) val id: Long = 0L,
    @ProtoNumber(13) val albumId: Long = 0L,
    @ProtoNumber(14) val counterBaseListenMs: Long = 0L,
    @ProtoNumber(15) val counterBasePlayCount: Int = 0,
    @ProtoNumber(16) val counterShards: List<AndroidSyncPlaybackCounterShard> = emptyList()
)

@Serializable
data class AndroidSyncPlaybackStatBucket(
    @ProtoNumber(1) val dayStartAt: Long = 0L,
    @ProtoNumber(2) val identityKey: String = "",
    @ProtoNumber(3) val name: String = "",
    @ProtoNumber(4) val artist: String = "",
    @ProtoNumber(5) val album: String = "",
    @ProtoNumber(6) val totalListenMs: Long = 0L,
    @ProtoNumber(7) val playCount: Int = 0,
    @ProtoNumber(8) val lastPlayedAt: Long = 0L,
    @ProtoNumber(9) val firstPlayedAt: Long = 0L,
    @ProtoNumber(10) val coverUrl: String? = null,
    @ProtoNumber(11) val durationMs: Long = 0L,
    @ProtoNumber(12) val mediaUri: String? = null,
    @ProtoNumber(13) val id: Long = 0L,
    @ProtoNumber(14) val albumId: Long = 0L,
    @ProtoNumber(15) val counterBaseListenMs: Long = 0L,
    @ProtoNumber(16) val counterBasePlayCount: Int = 0,
    @ProtoNumber(17) val counterShards: List<AndroidSyncPlaybackCounterShard> = emptyList()
)

@Serializable
private data class LegacyAndroidSyncData(
    @ProtoNumber(1) val version: String = "2.0",
    @ProtoNumber(2) val deviceId: String,
    @ProtoNumber(3) val deviceName: String,
    @ProtoNumber(4) val lastModified: Long = System.currentTimeMillis(),
    @ProtoNumber(5) val playlists: List<LegacyAndroidSyncPlaylist> = emptyList(),
    @ProtoNumber(6) val favoritePlaylists: List<LegacyAndroidSyncFavoritePlaylist> = emptyList(),
    @ProtoNumber(7) val recentPlays: List<LegacyAndroidSyncRecentPlay> = emptyList(),
    @ProtoNumber(8) val syncLog: List<LegacyAndroidSyncLogEntry> = emptyList()
) {
    fun toCurrent(): AndroidSyncData = AndroidSyncData(
        version = version,
        deviceId = deviceId,
        deviceName = deviceName,
        lastModified = lastModified,
        playlists = playlists.map(LegacyAndroidSyncPlaylist::toCurrent),
        favoritePlaylists = favoritePlaylists.map(LegacyAndroidSyncFavoritePlaylist::toCurrent),
        recentPlays = recentPlays.map(LegacyAndroidSyncRecentPlay::toCurrent),
        syncLog = syncLog.map(LegacyAndroidSyncLogEntry::toCurrent)
    )
}

@Serializable
private data class LegacyAndroidSyncPlaylist(
    @ProtoNumber(1) val id: Long,
    @ProtoNumber(2) val name: String,
    @ProtoNumber(3) val songs: List<LegacyAndroidSyncSong>,
    @ProtoNumber(4) val createdAt: Long,
    @ProtoNumber(5) val modifiedAt: Long,
    @ProtoNumber(6) val isDeleted: Boolean = false
) {
    fun toCurrent(): AndroidSyncPlaylist = AndroidSyncPlaylist(
        id = id,
        name = name,
        songs = songs.map(LegacyAndroidSyncSong::toCurrent),
        createdAt = createdAt,
        modifiedAt = modifiedAt,
        isDeleted = isDeleted
    )
}

@Serializable
private data class LegacyAndroidSyncSong(
    @ProtoNumber(1) val id: Long = 0L,
    @ProtoNumber(2) val name: String = "",
    @ProtoNumber(3) val artist: String = "",
    @ProtoNumber(4) val album: String = "",
    @ProtoNumber(5) val albumId: Long = 0L,
    @ProtoNumber(6) val durationMs: Long = 0L,
    @ProtoNumber(7) val coverUrl: String? = null,
    @ProtoNumber(8) val addedAt: Long = 0L,
    @ProtoNumber(9) val matchedLyric: String? = null,
    @ProtoNumber(10) val matchedTranslatedLyric: String? = null,
    @ProtoNumber(11) val matchedLyricSource: String? = null,
    @ProtoNumber(12) val matchedSongId: String? = null,
    @ProtoNumber(13) val userLyricOffsetMs: Long = 0L,
    @ProtoNumber(14) val customCoverUrl: String? = null,
    @ProtoNumber(15) val customName: String? = null,
    @ProtoNumber(16) val customArtist: String? = null,
    @ProtoNumber(17) val originalName: String? = null,
    @ProtoNumber(18) val originalArtist: String? = null,
    @ProtoNumber(19) val originalCoverUrl: String? = null,
    @ProtoNumber(20) val originalLyric: String? = null,
    @ProtoNumber(21) val originalTranslatedLyric: String? = null
) {
    fun toCurrent(): AndroidSyncSong = AndroidSyncSong(
        id = id,
        name = name,
        artist = artist,
        album = album,
        albumId = albumId,
        durationMs = durationMs,
        coverUrl = coverUrl,
        addedAt = addedAt,
        matchedLyric = matchedLyric,
        matchedTranslatedLyric = matchedTranslatedLyric,
        matchedLyricSource = matchedLyricSource,
        matchedSongId = matchedSongId,
        userLyricOffsetMs = userLyricOffsetMs,
        customCoverUrl = customCoverUrl,
        customName = customName,
        customArtist = customArtist,
        originalName = originalName,
        originalArtist = originalArtist,
        originalCoverUrl = originalCoverUrl,
        originalLyric = originalLyric,
        originalTranslatedLyric = originalTranslatedLyric
    )
}

@Serializable
private data class LegacyAndroidSyncRecentPlay(
    @ProtoNumber(1) val songId: Long,
    @ProtoNumber(2) val song: LegacyAndroidSyncSong,
    @ProtoNumber(3) val playedAt: Long,
    @ProtoNumber(4) val deviceId: String
) {
    fun toCurrent(): AndroidSyncRecentPlay = AndroidSyncRecentPlay(
        songId = songId,
        song = song.toCurrent(),
        playedAt = playedAt,
        deviceId = deviceId
    )
}

@Serializable
private data class LegacyAndroidSyncFavoritePlaylist(
    @ProtoNumber(1) val id: Long,
    @ProtoNumber(2) val name: String = "",
    @ProtoNumber(3) val coverUrl: String? = null,
    @ProtoNumber(4) val trackCount: Int = 0,
    @ProtoNumber(5) val source: String = "",
    @ProtoNumber(6) val songs: List<LegacyAndroidSyncSong> = emptyList(),
    @ProtoNumber(7) val addedTime: Long = 0L
) {
    fun toCurrent(): AndroidSyncFavoritePlaylist = AndroidSyncFavoritePlaylist(
        id = id,
        name = name,
        coverUrl = coverUrl,
        trackCount = trackCount,
        source = source,
        songs = songs.map(LegacyAndroidSyncSong::toCurrent),
        addedTime = addedTime,
        modifiedAt = addedTime,
        sortOrder = addedTime
    )
}

@Serializable
private data class LegacyAndroidSyncLogEntry(
    @ProtoNumber(1) val timestamp: Long,
    @ProtoNumber(2) val deviceId: String,
    @ProtoNumber(3) val action: AndroidSyncAction,
    @ProtoNumber(4) val playlistId: Long? = null,
    @ProtoNumber(5) val songId: Long? = null,
    @ProtoNumber(6) val details: String? = null
) {
    fun toCurrent(): AndroidSyncLogEntry = AndroidSyncLogEntry(
        timestamp = timestamp,
        deviceId = deviceId,
        action = action,
        playlistId = playlistId,
        songId = songId,
        details = details
    )
}

object AndroidSyncCodec {
    private const val MAX_JSON_BYTES = 8 * 1024 * 1024
    private const val MAX_COMPRESSED_BASE64_BYTES = 12 * 1024 * 1024
    private const val MAX_DECOMPRESSED_BYTES = 16 * 1024 * 1024
    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
    }

    fun encode(data: AndroidSyncData, binary: Boolean): String = if (binary) {
        val protoBytes = ProtoBuf.encodeToByteArray(data)
        Base64.getEncoder().encodeToString(compress(protoBytes))
    } else {
        json.encodeToString(data)
    }

    fun decode(content: String, binary: Boolean): AndroidSyncData = if (binary) {
        require(content.toByteArray(StandardCharsets.UTF_8).size <= MAX_COMPRESSED_BASE64_BYTES) {
            "压缩同步数据过大"
        }
        val compressed = Base64.getDecoder().decode(content)
        val protoBytes = decompress(compressed)
        runCatching { ProtoBuf.decodeFromByteArray<AndroidSyncData>(protoBytes) }
            .getOrElse { original ->
                runCatching { ProtoBuf.decodeFromByteArray<LegacyAndroidSyncData>(protoBytes).toCurrent() }
                    .getOrElse { throw original }
            }
    } else {
        require(content.toByteArray(StandardCharsets.UTF_8).size <= MAX_JSON_BYTES) { "JSON 同步数据过大" }
        json.decodeFromString(content)
    }

    private fun compress(data: ByteArray): ByteArray = ByteArrayOutputStream().use { output ->
        GZIPOutputStream(output).use { it.write(data) }
        output.toByteArray()
    }

    private fun decompress(data: ByteArray): ByteArray = ByteArrayInputStream(data).use { input ->
        ByteArrayOutputStream().use { output ->
            GZIPInputStream(input).use { gzip ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var total = 0
                while (true) {
                    val read = gzip.read(buffer)
                    if (read < 0) break
                    total += read
                    require(total <= MAX_DECOMPRESSED_BYTES) { "解压后的同步数据过大" }
                    output.write(buffer, 0, read)
                }
            }
            output.toByteArray()
        }
    }
}

interface FormatAwareRemoteSyncTransport : RemoteSyncTransport {
    val usesBinaryFormat: Boolean
}

class AndroidLibrarySyncCoordinator(
    private val transport: FormatAwareRemoteSyncTransport,
    private val deviceId: String,
    private val deviceName: String = "NeriPlayer Windows",
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val maxConflictRetries: Int = 2
) {
    suspend fun synchronize(localState: LibrarySyncState): LibrarySyncOutcome {
        val updatedAt = nowMillis()
        val preparedLocal = localState.copy(
            statsByDevice = rebaseLocalStatsShard(
                aggregate = localState.playbackStats,
                existingShards = localState.statsByDevice,
                deviceId = deviceId,
                updatedAt = updatedAt
            )
        )
        var attempt = 0
        while (true) {
            val remote = transport.download()
            val remoteData = remote?.let { AndroidSyncCodec.decode(it.content, transport.usesBinaryFormat) }
            val remoteState = remoteData?.toLibrarySyncState() ?: LibrarySyncState()
            val songMerge = mergeLibraries(preparedLocal.songs, remoteState.songs)
            val merged = mergeSyncStates(preparedLocal, remoteState)
            val document = merged.toAndroidSyncData(deviceId, deviceName, updatedAt, remoteData)
            try {
                val revision = transport.upload(
                    AndroidSyncCodec.encode(document, transport.usesBinaryFormat),
                    remote?.revision
                )
                return LibrarySyncOutcome(
                    songs = merged.songs,
                    playlists = merged.playlists,
                    history = merged.history,
                    playbackStats = merged.playbackStats,
                    statsByDevice = merged.statsByDevice,
                    tombstones = merged.tombstones,
                    remoteRevision = revision,
                    localOnlyCount = songMerge.localOnlyCount,
                    remoteOnlyCount = songMerge.remoteOnlyCount,
                    mergedCount = songMerge.mergedCount
                )
            } catch (conflict: RemoteSyncConflictException) {
                if (attempt >= maxConflictRetries) throw conflict
                attempt += 1
            }
        }
    }
}

private fun AndroidSyncData.toLibrarySyncState(): LibrarySyncState {
    val activePlaylists = playlists.filterNot(AndroidSyncPlaylist::isDeleted).map { playlist ->
        Playlist(
            id = playlist.id,
            name = playlist.name,
            songs = playlist.songs.map(AndroidSyncSong::toSongItem),
            modifiedAt = playlist.modifiedAt,
            songOrderVersion = playlist.songOrderVersion
        )
    }
    val history = recentPlays
        .filter { it.playedAt > 0L }
        .map { recent ->
            val song = recent.song.toSongItem()
            val sourceDevice = recent.deviceId.ifBlank { deviceId }
            song.toPlayedEntry(
                now = recent.playedAt,
                eventId = "$sourceDevice:${recent.playedAt}:${song.syncIdentityKey()}",
                eventDeviceId = sourceDevice
            )
        }
    val statsByDevice = playbackStats.toStatsByDevice(deviceId, lastModified)
    val statsSongs = playbackStats.map(AndroidSyncTrackStat::toSongItem)
    val songs = (activePlaylists.flatMap(Playlist::songs) + history.map(PlayedEntry::toSongItem) + statsSongs)
        .distinctBy(SongItem::syncIdentityKey)
    val playlistTombstones = playlists.filter(AndroidSyncPlaylist::isDeleted).map { playlist ->
        SyncTombstone(
            entityType = SyncEntityType.PLAYLIST,
            entityKey = playlist.id.toString(),
            deletedAt = playlist.modifiedAt,
            deviceId = deviceId,
            tombstoneId = "android-playlist:${playlist.id}:${playlist.modifiedAt}"
        )
    }
    return LibrarySyncState(
        songs = songs,
        playlists = activePlaylists,
        history = history,
        playbackStats = aggregatePlaybackStats(statsByDevice),
        statsByDevice = statsByDevice,
        tombstones = playlistTombstones
    )
}

private fun LibrarySyncState.toAndroidSyncData(
    deviceId: String,
    deviceName: String,
    updatedAt: Long,
    preserved: AndroidSyncData?
): AndroidSyncData {
    val deletedPlaylists = tombstones
        .filter { it.entityType == SyncEntityType.PLAYLIST }
        .mapNotNull { tombstone ->
            val playlistId = tombstone.entityKey.toLongOrNull() ?: return@mapNotNull null
            AndroidSyncPlaylist(
                id = playlistId,
                name = "",
                songs = emptyList(),
                createdAt = 0L,
                modifiedAt = tombstone.deletedAt,
                isDeleted = true,
                songOrderVersion = 1
            )
        }
    return AndroidSyncData(
        deviceId = deviceId,
        deviceName = deviceName,
        lastModified = updatedAt,
        playlists = playlists.map { playlist ->
            AndroidSyncPlaylist(
                id = playlist.id,
                name = playlist.name,
                songs = playlist.songs.mapNotNull(SongItem::toAndroidSyncSong),
                createdAt = playlist.id,
                modifiedAt = playlist.modifiedAt,
                isDeleted = false,
                songOrderVersion = playlist.songOrderVersion
            )
        } + deletedPlaylists,
        favoritePlaylists = preserved?.favoritePlaylists.orEmpty(),
        recentPlays = history
            .asSequence()
            .filterNot(PlayedEntry::isLocalForSync)
            .sortedByDescending(PlayedEntry::playedAt)
            .take(500)
            .mapNotNull { entry ->
                val song = entry.toSongItem().toAndroidSyncSong() ?: return@mapNotNull null
                AndroidSyncRecentPlay(
                    songId = entry.id,
                    song = song,
                    playedAt = entry.playedAt,
                    deviceId = entry.eventDeviceId?.takeIf(String::isNotBlank) ?: deviceId
                )
            }
            .toList(),
        syncLog = preserved?.syncLog.orEmpty(),
        recentPlayDeletions = preserved?.recentPlayDeletions.orEmpty(),
        playbackStats = toAndroidPlaybackStats(),
        playbackStatsClearedAt = preserved?.playbackStatsClearedAt ?: 0L,
        playbackStatBuckets = preserved?.playbackStatBuckets.orEmpty(),
        playlistSongDeletions = preserved?.playlistSongDeletions.orEmpty()
    )
}

private fun SongItem.toAndroidSyncSong(): AndroidSyncSong? {
    if (isLocalForSync()) return null
    return AndroidSyncSong(
        id = id,
        name = name,
        artist = artist,
        album = album,
        albumId = albumId,
        durationMs = durationMs.coerceAtLeast(0L),
        coverUrl = coverUrl,
        mediaUri = mediaUri?.takeUnless(::isLocalUri),
        addedAt = addedAt.coerceAtLeast(0L),
        matchedLyric = matchedLyric,
        matchedTranslatedLyric = matchedTranslatedLyric,
        matchedLyricSource = matchedLyricSource?.name,
        matchedSongId = matchedSongId,
        userLyricOffsetMs = userLyricOffsetMs,
        customCoverUrl = customCoverUrl,
        customName = customName,
        customArtist = customArtist,
        originalName = originalName,
        originalArtist = originalArtist,
        originalCoverUrl = originalCoverUrl,
        originalLyric = originalLyric,
        originalTranslatedLyric = originalTranslatedLyric,
        channelId = channelId,
        audioId = audioId,
        subAudioId = subAudioId,
        playlistContextId = playlistContextId,
        syncMembershipTokens = syncMembershipTokens.normalizedSyncCausalTokens()
    )
}

private fun AndroidSyncSong.toSongItem(): SongItem = SongItem(
    id = id,
    name = name,
    artist = artist,
    album = album,
    albumId = albumId,
    durationMs = durationMs.coerceAtLeast(0L),
    coverUrl = coverUrl,
    mediaUri = mediaUri?.takeUnless(::isLocalUri),
    matchedLyric = matchedLyric,
    matchedTranslatedLyric = matchedTranslatedLyric,
    matchedLyricSource = matchedLyricSource?.let { runCatching { MusicPlatform.valueOf(it) }.getOrNull() },
    matchedSongId = matchedSongId,
    userLyricOffsetMs = userLyricOffsetMs,
    customCoverUrl = customCoverUrl,
    customName = customName,
    customArtist = customArtist,
    originalName = originalName,
    originalArtist = originalArtist,
    originalCoverUrl = originalCoverUrl,
    originalLyric = originalLyric,
    originalTranslatedLyric = originalTranslatedLyric,
    channelId = channelId,
    audioId = audioId,
    subAudioId = subAudioId,
    playlistContextId = playlistContextId,
    sourceStableKey = channelId?.takeIf(String::isNotBlank)?.let { channel ->
        audioId?.takeIf(String::isNotBlank)?.let { "$channel:$it" }
    },
    addedAt = addedAt.coerceAtLeast(0L),
    syncMembershipTokens = syncMembershipTokens.normalizedSyncCausalTokens()
)

private fun AndroidSyncTrackStat.toSongItem(): SongItem = AndroidSyncSong(
    id = id,
    name = name,
    artist = artist,
    album = album,
    albumId = albumId,
    durationMs = durationMs,
    coverUrl = coverUrl,
    mediaUri = mediaUri
).toSongItem()

private fun List<AndroidSyncTrackStat>.toStatsByDevice(
    fallbackDeviceId: String,
    updatedAt: Long
): List<SyncDevicePlaybackStats> {
    val byDevice = linkedMapOf<String, LinkedHashMap<String, TrackPlaybackStats>>()
    fun add(deviceId: String, stat: AndroidSyncTrackStat, playCount: Long, listenedMs: Long, first: Long, last: Long) {
        if (deviceId.isBlank() || (playCount <= 0L && listenedMs <= 0L)) return
        val tracks = byDevice.getOrPut(deviceId) { linkedMapOf() }
        val current = tracks[stat.identityKey]
        val song = stat.toSongItem()
        tracks[stat.identityKey] = if (current == null) {
            TrackPlaybackStats(stat.identityKey, song, playCount, listenedMs, first, last)
        } else {
            current.copy(
                playCount = current.playCount + playCount,
                listenedMs = current.listenedMs + listenedMs,
                firstPlayedAt = minPositive(current.firstPlayedAt, first),
                lastPlayedAt = maxOf(current.lastPlayedAt, last)
            )
        }
    }
    forEach { stat ->
        stat.counterShards.forEach { shard ->
            add(
                shard.deviceId,
                stat,
                shard.playCount.toLong().coerceAtLeast(0L),
                shard.totalListenMs.coerceAtLeast(0L),
                shard.firstPlayedAt,
                shard.lastPlayedAt
            )
        }
        val shardPlayCount = stat.counterShards.sumOf { it.playCount.toLong().coerceAtLeast(0L) }
        val shardListenMs = stat.counterShards.sumOf { it.totalListenMs.coerceAtLeast(0L) }
        val basePlayCount = maxOf(stat.counterBasePlayCount.toLong(), stat.playCount.toLong() - shardPlayCount)
            .coerceAtLeast(0L)
        val baseListenMs = maxOf(stat.counterBaseListenMs, stat.totalListenMs - shardListenMs).coerceAtLeast(0L)
        add(fallbackDeviceId, stat, basePlayCount, baseListenMs, stat.firstPlayedAt, stat.lastPlayedAt)
    }
    return byDevice.map { (deviceId, tracks) ->
        SyncDevicePlaybackStats(deviceId, updatedAt, PlaybackStats(tracks = tracks.values.toList()))
    }
}

private fun LibrarySyncState.toAndroidPlaybackStats(): List<AndroidSyncTrackStat> {
    val aggregateByKey = playbackStats.tracks.associateBy(TrackPlaybackStats::identityKey)
    val keys = linkedSetOf<String>().apply {
        addAll(aggregateByKey.keys)
        statsByDevice.forEach { addAll(it.stats.tracks.map(TrackPlaybackStats::identityKey)) }
    }
    return keys.mapNotNull { key ->
        val aggregate = aggregateByKey[key]
            ?: statsByDevice.firstNotNullOfOrNull { shard -> shard.stats.tracks.firstOrNull { it.identityKey == key } }
            ?: return@mapNotNull null
        if (aggregate.song.isLocalForSync()) return@mapNotNull null
        val counterShards = statsByDevice.mapNotNull { device ->
            val track = device.stats.tracks.firstOrNull { it.identityKey == key } ?: return@mapNotNull null
            AndroidSyncPlaybackCounterShard(
                deviceId = device.deviceId,
                epochStartedAt = track.firstPlayedAt.coerceAtLeast(0L),
                totalListenMs = track.listenedMs.coerceAtLeast(0L),
                playCount = track.playCount.toAndroidCount(),
                firstPlayedAt = track.firstPlayedAt.coerceAtLeast(0L),
                lastPlayedAt = track.lastPlayedAt.coerceAtLeast(0L)
            )
        }
        AndroidSyncTrackStat(
            identityKey = key,
            name = aggregate.song.name,
            artist = aggregate.song.artist,
            album = aggregate.song.album,
            totalListenMs = aggregate.listenedMs.coerceAtLeast(0L),
            playCount = aggregate.playCount.toAndroidCount(),
            lastPlayedAt = aggregate.lastPlayedAt.coerceAtLeast(0L),
            firstPlayedAt = aggregate.firstPlayedAt.coerceAtLeast(0L),
            coverUrl = aggregate.song.coverUrl,
            durationMs = aggregate.song.durationMs.coerceAtLeast(0L),
            mediaUri = aggregate.song.mediaUri?.takeUnless(::isLocalUri),
            id = aggregate.song.id,
            albumId = aggregate.song.albumId,
            counterShards = counterShards
        )
    }
}

private fun SongItem.isLocalForSync(): Boolean = !localFilePath.isNullOrBlank() || isLocalUri(mediaUri)

private fun PlayedEntry.isLocalForSync(): Boolean = !localFilePath.isNullOrBlank() || isLocalUri(mediaUri)

private fun isLocalUri(uri: String?): Boolean = uri?.let {
    it.startsWith("file:", ignoreCase = true) || it.startsWith("content:", ignoreCase = true)
} == true

private fun Long.toAndroidCount(): Int = coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()

private fun minPositive(first: Long, second: Long): Long = when {
    first <= 0L -> second.coerceAtLeast(0L)
    second <= 0L -> first
    else -> minOf(first, second)
}

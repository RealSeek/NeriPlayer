package listentogether

import model.SongItem
import model.displayArtist
import model.displayCoverUrl
import model.displayName

fun SongItem.listenTogetherStableKey(): String {
    sourceStableKey?.takeIf { it.isNotBlank() }?.let { return it }
    val channel = channelId?.takeIf { it.isNotBlank() } ?: "local"
    val sourceId = audioId?.takeIf { it.isNotBlank() }
        ?: localFilePath?.takeIf { it.isNotBlank() }
        ?: mediaUri?.takeIf { it.isNotBlank() }
        ?: id.toString()
    return "$channel:$sourceId${subAudioId?.let { ":$it" }.orEmpty()}"
}

fun SongItem.toListenTogetherTrack(includeStreamUrl: Boolean): ListenTogetherTrack {
    val protocolChannel = when (channelId) {
        "youtube" -> "youtubeMusic"
        null, "" -> "local"
        else -> channelId
    }
    val directUrl = streamUrl
        ?.trim()
        ?.takeIf { includeStreamUrl && (it.startsWith("https://") || it.startsWith("http://")) }
    return ListenTogetherTrack(
        stableKey = listenTogetherStableKey(),
        channelId = protocolChannel,
        audioId = audioId?.takeIf { it.isNotBlank() } ?: id.toString(),
        subAudioId = subAudioId,
        playlistContextId = playlistContextId,
        mediaUri = mediaUri?.takeUnless { it.startsWith("file:", ignoreCase = true) },
        streamUrl = directUrl,
        name = displayName(),
        artist = displayArtist(),
        album = album.takeIf { it.isNotBlank() },
        durationMs = durationMs.coerceAtLeast(0L),
        coverUrl = displayCoverUrl()
    )
}

fun ListenTogetherTrack.toSongItem(localCandidate: SongItem? = null): SongItem {
    val normalizedStreamUrl = streamUrl
        ?.trim()
        ?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
    if (localCandidate != null && localCandidate.listenTogetherStableKey() == stableKey) {
        return localCandidate.copy(
            name = name,
            artist = artist,
            album = album.orEmpty(),
            durationMs = durationMs.coerceAtLeast(0L),
            coverUrl = coverUrl,
            mediaUri = normalizedStreamUrl ?: localCandidate.mediaUri,
            streamUrl = normalizedStreamUrl ?: localCandidate.streamUrl,
            channelId = channelId.toDesktopChannelId(),
            audioId = audioId,
            subAudioId = subAudioId,
            playlistContextId = playlistContextId,
            sourceStableKey = stableKey
        )
    }

    return SongItem(
        id = stablePositiveId(stableKey),
        name = name,
        artist = artist,
        album = album.orEmpty(),
        albumId = stablePositiveId("album:${album.orEmpty()}"),
        durationMs = durationMs.coerceAtLeast(0L),
        coverUrl = coverUrl,
        mediaUri = normalizedStreamUrl ?: mediaUri,
        channelId = channelId.toDesktopChannelId(),
        audioId = audioId,
        subAudioId = subAudioId,
        playlistContextId = playlistContextId,
        sourceStableKey = stableKey,
        streamUrl = normalizedStreamUrl
    )
}

fun List<SongItem>.toListenTogetherQueue(
    currentIndex: Int,
    includeCurrentStreamUrl: Boolean
): Pair<List<ListenTogetherTrack>, Int> {
    if (isEmpty()) return emptyList<ListenTogetherTrack>() to 0
    val safeIndex = currentIndex.coerceIn(0, lastIndex)
    val selected = if (size <= LISTEN_TOGETHER_MAX_QUEUE_SIZE) {
        this
    } else {
        val start = (safeIndex - LISTEN_TOGETHER_MAX_QUEUE_SIZE / 2)
            .coerceIn(0, size - LISTEN_TOGETHER_MAX_QUEUE_SIZE)
        subList(start, start + LISTEN_TOGETHER_MAX_QUEUE_SIZE)
    }
    val selectedCurrentIndex = selected.indexOfFirst {
        it.listenTogetherStableKey() == this[safeIndex].listenTogetherStableKey()
    }.coerceAtLeast(0)
    return selected.mapIndexed { index, song ->
        song.toListenTogetherTrack(includeCurrentStreamUrl && index == selectedCurrentIndex)
    } to selectedCurrentIndex
}

fun ListenTogetherPlaybackState.expectedPositionMs(
    nowMs: Long,
    serverClockOffsetMs: Long = 0L
): Long {
    val correctedNow = nowMs + serverClockOffsetMs
    return if (state == "playing") {
        (basePositionMs + (correctedNow - baseTimestampMs) * playbackRate)
            .toLong()
            .coerceAtLeast(0L)
    } else {
        basePositionMs.coerceAtLeast(0L)
    }
}

private fun String.toDesktopChannelId(): String = when (this) {
    "youtubeMusic" -> "youtube"
    "local" -> "local"
    else -> this
}

private fun stablePositiveId(value: String): Long {
    var hash = 0xcbf29ce484222325UL
    value.encodeToByteArray().forEach { byte ->
        hash = (hash xor byte.toUByte().toULong()) * 0x100000001b3UL
    }
    return (hash and Long.MAX_VALUE.toULong()).toLong().coerceAtLeast(1L)
}

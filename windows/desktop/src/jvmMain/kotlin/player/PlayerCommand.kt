package player

import model.SongItem

sealed interface PlayerCommand {
    data class SetTrack(
        val queue: List<SongItem>,
        val currentIndex: Int,
        val positionMs: Long,
        val shouldPlay: Boolean
    ) : PlayerCommand

    data class SetQueue(
        val queue: List<SongItem>,
        val currentIndex: Int
    ) : PlayerCommand

    data class Play(val positionMs: Long) : PlayerCommand
    data class Pause(val positionMs: Long) : PlayerCommand
    data class Seek(val positionMs: Long) : PlayerCommand

    data class PlaybackMode(
        val repeatMode: Int,
        val shuffleEnabled: Boolean
    ) : PlayerCommand

    data class TrackFinished(
        val finishedSong: SongItem,
        val proposedNextIndex: Int?,
        val shouldPlay: Boolean
    ) : PlayerCommand
}

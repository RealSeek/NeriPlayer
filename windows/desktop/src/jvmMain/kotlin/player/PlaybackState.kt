package player

/*
 * NeriPlayer - A unified cross-platform player for streaming music and videos.
 * Copyright (C) 2025-2026 NeriPlayer developers
 *
 * This software is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 3 of the License, or
 * (at your option) any later version.
 */

/**
 * Playback state constants
 */
object PlaybackState {
    const val STATE_IDLE = 0
    const val STATE_PREPARING = 1
    const val STATE_READY = 2
    const val STATE_BUFFERING = 3
    const val STATE_ENDED = 4
    const val STATE_ERROR = 5
}

/**
 * Repeat mode constants
 */
object RepeatMode {
    const val OFF = 0
    const val ALL = 1
    const val ONE = 2
}

/**
 * Player event for UI notification
 */
sealed class PlayerEvent {
    data class ShowError(val message: String) : PlayerEvent()
    data class ShowInfo(val message: String) : PlayerEvent()
}

/**
 * Audio effect configuration
 */
data class AudioEffectConfig(
    val speed: Float = 1.0f,
    val pitch: Float = 1.0f,
    val volumeBalance: Float = 0.0f,
    val equalizerEnabled: Boolean = false,
    val equalizerBands: List<Float> = emptyList()
) {
    companion object {
        const val MIN_SPEED = 0.25f
        const val MAX_SPEED = 4.0f
        const val MIN_PITCH = 0.25f
        const val MAX_PITCH = 2.0f
        const val MIN_BALANCE = -1.0f
        const val MAX_BALANCE = 1.0f
    }
}

/**
 * Playback info state
 */
data class PlaybackInfo(
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val playWhenReady: Boolean = false,
    val playbackState: Int = PlaybackState.STATE_IDLE,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = RepeatMode.OFF,
    val volume: Float = 1.0f,
    val audioEffect: AudioEffectConfig = AudioEffectConfig()
)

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

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.factory.discovery.NativeDiscovery
import uk.co.caprica.vlcj.binding.support.runtime.RuntimeUtil
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import uk.co.caprica.vlcj.player.component.AudioPlayerComponent
import com.sun.jna.NativeLibrary
import java.nio.file.Files
import java.nio.file.Path

/**
 * libVLC player core implementation using vlcj
 *
 * Provides low-level media playback functionality with state management
 */
class VLCPlayerCore {
    private var mediaPlayerFactory: MediaPlayerFactory? = null
    private var audioPlayerComponent: AudioPlayerComponent? = null
    private val mediaPlayer: MediaPlayer?
        get() = audioPlayerComponent?.mediaPlayer()

    private val _playbackStateFlow = MutableStateFlow(PlaybackState.STATE_IDLE)
    val playbackStateFlow: StateFlow<Int> = _playbackStateFlow.asStateFlow()

    private val _isPlayingFlow = MutableStateFlow(false)
    val isPlayingFlow: StateFlow<Boolean> = _isPlayingFlow.asStateFlow()

    private val _positionMsFlow = MutableStateFlow(0L)
    val positionMsFlow: StateFlow<Long> = _positionMsFlow.asStateFlow()

    private val _durationMsFlow = MutableStateFlow(0L)
    val durationMsFlow: StateFlow<Long> = _durationMsFlow.asStateFlow()

    private val _volumeFlow = MutableStateFlow(100)
    val volumeFlow: StateFlow<Int> = _volumeFlow.asStateFlow()

    @Volatile
    private var initialized = false

    @Volatile
    private var currentMediaUrl: String? = null

    private var currentMediaOptions: List<String> = emptyList()

    private var eventListener: PlayerEventListener? = null

    /**
     * Initialize VLC player with optional arguments
     */
    fun initialize(vlcArgs: List<String> = getDefaultVlcArgs()): Boolean {
        if (initialized) return true

        return try {
            val bundledVlc = findBundledVlcDirectory()
            val effectiveArgs = if (bundledVlc != null) {
                val bundledPath = bundledVlc.toAbsolutePath().normalize().toString()
                NativeLibrary.addSearchPath(RuntimeUtil.getLibVlcLibraryName(), bundledPath)
                System.setProperty("jna.library.path", bundledPath)
                vlcArgs
            } else {
                vlcArgs
            }

            if (bundledVlc == null && !NativeDiscovery().discover()) {
                eventListener?.onError("未检测到 VLC 3.x，请先安装 64 位 VLC Media Player")
                return false
            }
            mediaPlayerFactory = MediaPlayerFactory(effectiveArgs)
            audioPlayerComponent = AudioPlayerComponent(mediaPlayerFactory)

            setupEventListeners()

            initialized = true
            _playbackStateFlow.value = PlaybackState.STATE_IDLE
            true
        } catch (error: Throwable) {
            audioPlayerComponent?.release()
            mediaPlayerFactory?.release()
            audioPlayerComponent = null
            mediaPlayerFactory = null
            eventListener?.onError("VLC 初始化失败：${error.message ?: error::class.simpleName}")
            false
        }
    }

    /**
     * Set up event listeners for player state changes
     */
    private fun setupEventListeners() {
        mediaPlayer?.events()?.addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
            override fun playing(mediaPlayer: MediaPlayer) {
                _isPlayingFlow.value = true
                _playbackStateFlow.value = PlaybackState.STATE_READY
                eventListener?.onPlaying()
            }

            override fun paused(mediaPlayer: MediaPlayer) {
                _isPlayingFlow.value = false
                eventListener?.onPaused()
            }

            override fun stopped(mediaPlayer: MediaPlayer) {
                _isPlayingFlow.value = false
                _playbackStateFlow.value = PlaybackState.STATE_IDLE
                _positionMsFlow.value = 0L
                eventListener?.onStopped()
            }

            override fun finished(mediaPlayer: MediaPlayer) {
                _isPlayingFlow.value = false
                _playbackStateFlow.value = PlaybackState.STATE_ENDED
                eventListener?.onTrackEnded()
            }

            override fun error(mediaPlayer: MediaPlayer) {
                _isPlayingFlow.value = false
                _playbackStateFlow.value = PlaybackState.STATE_ERROR
                eventListener?.onError("Playback error occurred")
            }

            override fun buffering(mediaPlayer: MediaPlayer, newCache: Float) {
                if (newCache < 100f) {
                    _playbackStateFlow.value = PlaybackState.STATE_BUFFERING
                    eventListener?.onBuffering(newCache.toInt())
                } else {
                    _playbackStateFlow.value = PlaybackState.STATE_READY
                }
            }

            override fun lengthChanged(mediaPlayer: MediaPlayer, newLength: Long) {
                _durationMsFlow.value = newLength
            }

            override fun timeChanged(mediaPlayer: MediaPlayer, newTime: Long) {
                _positionMsFlow.value = newTime
            }
        })
    }

    /**
     * Load and play media from URL or local path
     */
    fun play(mediaUrl: String, mediaOptions: List<String> = emptyList()): Boolean {
        ensureInitialized()

        return try {
            _playbackStateFlow.value = PlaybackState.STATE_PREPARING

            val player = mediaPlayer ?: return false

            if (currentMediaUrl != mediaUrl || currentMediaOptions != mediaOptions) {
                player.media().play(mediaUrl, *mediaOptions.toTypedArray())
                currentMediaUrl = mediaUrl
                currentMediaOptions = mediaOptions.toList()
            } else {
                player.controls().play()
            }

            true
        } catch (e: Exception) {
            _playbackStateFlow.value = PlaybackState.STATE_ERROR
            eventListener?.onError("Failed to play media: ${e.message}")
            false
        }
    }

    /**
     * Pause playback
     */
    fun pause() {
        ensureInitialized()
        mediaPlayer?.controls()?.pause()
    }

    /**
     * Stop playback
     */
    fun stop() {
        ensureInitialized()
        mediaPlayer?.controls()?.stop()
        currentMediaUrl = null
        currentMediaOptions = emptyList()
    }

    /**
     * Seek to position in milliseconds
     */
    fun seekTo(positionMs: Long): Boolean {
        ensureInitialized()

        val player = mediaPlayer ?: return false
        val duration = player.status().length()

        if (duration <= 0) return false

        return try {
            player.controls().setTime(positionMs.coerceIn(0L, duration))
            true
        } catch (e: Exception) {
            eventListener?.onError("Seek failed: ${e.message}")
            false
        }
    }

    /**
     * Set volume (0-100)
     */
    fun setVolume(volume: Int): Boolean {
        ensureInitialized()

        val normalizedVolume = volume.coerceIn(0, 100)
        return try {
            mediaPlayer?.audio()?.setVolume(normalizedVolume)
            _volumeFlow.value = normalizedVolume
            true
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Get current volume (0-100)
     */
    fun getVolume(): Int {
        ensureInitialized()
        return mediaPlayer?.audio()?.volume() ?: 100
    }

    /**
     * Set playback rate (speed)
     */
    fun setRate(rate: Float): Boolean {
        ensureInitialized()

        val normalizedRate = rate.coerceIn(
            AudioEffectConfig.MIN_SPEED,
            AudioEffectConfig.MAX_SPEED
        )

        return try {
            mediaPlayer?.controls()?.setRate(normalizedRate)
            true
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Get current playback rate
     */
    fun getRate(): Float {
        ensureInitialized()
        return mediaPlayer?.status()?.rate() ?: 1.0f
    }

    /**
     * Get current position in milliseconds
     */
    fun getCurrentPosition(): Long {
        ensureInitialized()
        return mediaPlayer?.status()?.time() ?: 0L
    }

    /**
     * Get duration in milliseconds
     */
    fun getDuration(): Long {
        ensureInitialized()
        return mediaPlayer?.status()?.length() ?: 0L
    }

    /**
     * Check if currently playing
     */
    fun isPlaying(): Boolean {
        ensureInitialized()
        return mediaPlayer?.status()?.isPlaying ?: false
    }

    /**
     * Set event listener
     */
    fun setEventListener(listener: PlayerEventListener?) {
        this.eventListener = listener
    }

    internal fun currentMediaPlayer(): MediaPlayer? = mediaPlayer

    /**
     * Release resources
     */
    fun release() {
        try {
            mediaPlayer?.controls()?.stop()
            audioPlayerComponent?.release()
            mediaPlayerFactory?.release()

            audioPlayerComponent = null
            mediaPlayerFactory = null
            currentMediaUrl = null
            currentMediaOptions = emptyList()
            initialized = false

            _playbackStateFlow.value = PlaybackState.STATE_IDLE
            _isPlayingFlow.value = false
            _positionMsFlow.value = 0L
            _durationMsFlow.value = 0L
        } catch (e: Exception) {
            // Ignore errors during cleanup
        }
    }

    private fun ensureInitialized() {
        if (!initialized) {
            throw IllegalStateException("VLCPlayerCore not initialized. Call initialize() first.")
        }
    }

    private fun findBundledVlcDirectory(): Path? {
        val resourceDirectory = System.getProperty("compose.application.resources.dir")
            ?.takeIf { it.isNotBlank() }
            ?.let(Path::of)
            ?: return null
        val vlcDirectory = resourceDirectory.resolve("libvlc")
        return vlcDirectory.takeIf {
            Files.isRegularFile(it.resolve("libvlc.dll")) && Files.isDirectory(it.resolve("plugins"))
        }
    }

    companion object {
        /**
         * Get default VLC arguments optimized for audio playback
         */
        fun getDefaultVlcArgs(): List<String> {
            return listOf(
                "--quiet",
                "--no-video",
                "--audio-resampler=soxr",
                "--sout-audio",
                "--no-sout-video"
            )
        }

        /**
         * Get VLC arguments with WASAPI exclusive mode (Windows only)
         */
        fun getWasapiExclusiveArgs(): List<String> {
            return getDefaultVlcArgs() + listOf(
                "--aout=wasapi",
                "--wasapi-exclusive"
            )
        }
    }

    /**
     * Event listener interface for player events
     */
    interface PlayerEventListener {
        fun onPlaying() {}
        fun onPaused() {}
        fun onStopped() {}
        fun onTrackEnded() {}
        fun onBuffering(percent: Int) {}
        fun onError(message: String) {}
    }
}

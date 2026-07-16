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

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import api.bili.BiliService
import api.youtube.YouTubeService
import model.SongItem
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Desktop player manager - main entry point for libVLC-based audio playback
 *
 * Provides high-level API for music playback with queue management,
 * audio effects, and state synchronization
 */
class DesktopPlayerManager {
    private val vlcCore = VLCPlayerCore()
    private val playbackQueue = PlaybackQueue()
    private val audioEffects = AudioEffects()

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var progressUpdateJob: Job? = null
    private var playbackRequestId = 0L
    private var onlineSongResolver: (suspend (SongItem) -> SongItem)? = null
    private val onlineResolutionJobs = ConcurrentHashMap<String, Deferred<SongItem>>()
    private var commandInterceptor: ((PlayerCommand) -> Boolean)? = null
    private val commandSuppressionDepth = AtomicInteger(0)
    private var basePlaybackSpeed = 1f
    private var listenTogetherSyncRate = 1f
    private var playbackFailureIdentity: String? = null
    private var playbackFailureAttempts = 0

    private val _eventFlow = MutableSharedFlow<PlayerEvent>(extraBufferCapacity = 16)
    val eventFlow: SharedFlow<PlayerEvent> = _eventFlow.asSharedFlow()

    private val _currentSongFlow = MutableStateFlow<SongItem?>(null)
    val currentSongFlow: StateFlow<SongItem?> = _currentSongFlow.asStateFlow()

    private val _playbackInfoFlow = MutableStateFlow(PlaybackInfo())
    val playbackInfoFlow: StateFlow<PlaybackInfo> = _playbackInfoFlow.asStateFlow()

    val queueFlow: StateFlow<List<SongItem>> = playbackQueue.queueFlow

    @Volatile
    private var initialized = false

    init {
        setupVLCEventListener()
        setupStateFlowSync()
    }

    /**
     * Initialize player with optional WASAPI exclusive mode
     */
    fun initialize(useWasapiExclusive: Boolean = false): Boolean {
        if (initialized) return true

        val vlcArgs = if (useWasapiExclusive) {
            VLCPlayerCore.getWasapiExclusiveArgs()
        } else {
            VLCPlayerCore.getDefaultVlcArgs()
        }

        val success = vlcCore.initialize(vlcArgs)
        if (success) {
            audioEffects.setMediaPlayer(vlcCore.currentMediaPlayer())
            initialized = true
            startProgressUpdates()
        }

        return success
    }

    /**
     * Play a single song
     */
    fun play(song: SongItem, startPositionMs: Long = 0L) {
        playQueue(listOf(song), 0, startPositionMs)
    }

    /**
     * Play a list of songs starting at specified index
     */
    fun playQueue(songs: List<SongItem>, startIndex: Int = 0, startPositionMs: Long = 0L) {
        ensureInitialized()

        if (songs.isEmpty()) return

        val safeIndex = startIndex.coerceIn(0, songs.lastIndex)
        if (!allowCommand(PlayerCommand.SetTrack(songs, safeIndex, startPositionMs, shouldPlay = true))) return

        playbackQueue.setQueue(songs, safeIndex)
        playFromQueueInternal(safeIndex, startPositionMs)
    }

    fun restoreQueue(
        songs: List<SongItem>,
        currentIndex: Int,
        shuffleEnabled: Boolean,
        repeatMode: Int,
        positionMs: Long
    ) {
        playbackQueue.setQueue(songs, currentIndex)
        playbackQueue.setShuffle(shuffleEnabled)
        playbackQueue.setRepeatMode(repeatMode)
        _currentSongFlow.value = playbackQueue.currentSong
        updatePlaybackInfo {
            it.copy(
                currentIndex = playbackQueue.currentIndexFlow.value,
                shuffleEnabled = shuffleEnabled,
                repeatMode = repeatMode,
                positionMs = positionMs.coerceAtLeast(0L),
                durationMs = playbackQueue.currentSong?.durationMs ?: 0L
            )
        }
    }

    fun setOnlineSongResolver(resolver: (suspend (SongItem) -> SongItem)?) {
        onlineSongResolver = resolver
    }

    fun setCommandInterceptor(interceptor: ((PlayerCommand) -> Boolean)?) {
        commandInterceptor = interceptor
    }

    fun <T> applyRemoteCommand(block: () -> T): T {
        commandSuppressionDepth.incrementAndGet()
        return try {
            block()
        } finally {
            commandSuppressionDepth.decrementAndGet()
        }
    }

    /**
     * Play from current queue at specified index
     */
    fun playFromQueue(index: Int, startPositionMs: Long = 0L) {
        ensureInitialized()

        val queue = playbackQueue.queueFlow.value
        if (index !in queue.indices) return
        if (!allowCommand(PlayerCommand.SetTrack(queue, index, startPositionMs, shouldPlay = true))) return
        playFromQueueInternal(index, startPositionMs)
    }

    private fun playFromQueueInternal(index: Int, startPositionMs: Long = 0L) {

        if (!playbackQueue.jumpTo(index)) return

        val song = playbackQueue.currentSong ?: return
        val resolver = onlineSongResolver
        if (song.requiresStreamRefresh() && resolver != null) {
            val requestId = ++playbackRequestId
            val resolutionKey = song.onlineResolutionIdentity()
            cancelOnlineResolutionsExcept(resolutionKey)
            _currentSongFlow.value = song
            updatePlaybackInfo {
                it.copy(
                    playbackState = PlaybackState.STATE_PREPARING,
                    isPlaying = false,
                    currentIndex = index,
                    positionMs = startPositionMs.coerceAtLeast(0L),
                    durationMs = song.durationMs.coerceAtLeast(0L)
                )
            }
            val resolution = getOrStartOnlineResolution(resolutionKey, song, resolver)
            scope.launch {
                runCatching { resolution.await() }
                    .onSuccess { resolved ->
                        if (requestId != playbackRequestId || playbackQueue.currentIndexFlow.value != index) return@onSuccess
                        playbackQueue.updateAt(index, resolved)
                        playResolvedSong(resolved, index, startPositionMs)
                    }
                    .onFailure { error ->
                        if (requestId == playbackRequestId) {
                            updatePlaybackInfo { it.copy(playbackState = PlaybackState.STATE_ERROR) }
                            emitError(error.message ?: "在线音频地址刷新失败")
                        }
                    }
            }
            return
        }
        cancelOnlineResolutionsExcept(null)
        playbackRequestId += 1L
        playResolvedSong(song, index, startPositionMs)
    }

    private fun getOrStartOnlineResolution(
        key: String,
        song: SongItem,
        resolver: suspend (SongItem) -> SongItem
    ): Deferred<SongItem> {
        onlineResolutionJobs[key]?.let { return it }
        val candidate = scope.async(start = CoroutineStart.LAZY) { resolver(song) }
        val existing = onlineResolutionJobs.putIfAbsent(key, candidate)
        if (existing != null) {
            candidate.cancel()
            return existing
        }
        candidate.invokeOnCompletion { onlineResolutionJobs.remove(key, candidate) }
        candidate.start()
        return candidate
    }

    private fun cancelOnlineResolutionsExcept(keepKey: String?) {
        onlineResolutionJobs.entries.forEach { (key, job) ->
            if (key != keepKey && onlineResolutionJobs.remove(key, job)) job.cancel()
        }
    }

    private fun playResolvedSong(song: SongItem, index: Int, startPositionMs: Long) {
        val mediaUrl = song.playableSource()

        if (mediaUrl.isNullOrEmpty()) {
            emitError("没有可播放的媒体地址：${song.playerDisplayName()}")
            return
        }

        val failureIdentity = song.sourceStableKey ?: song.localFilePath ?: "${song.id}:${song.albumId}"
        if (failureIdentity != playbackFailureIdentity) {
            playbackFailureIdentity = failureIdentity
            playbackFailureAttempts = 0
        }
        _currentSongFlow.value = song
        updatePlaybackInfo { it.copy(currentIndex = index) }

        val success = vlcCore.play(mediaUrl, song.playerMediaOptions())
        if (success) applyPlaybackRate()
        if (success && startPositionMs > 0) {
            val seekRequestId = playbackRequestId
            scope.launch {
                delay(100)
                if (seekRequestId == playbackRequestId && playbackQueue.currentIndexFlow.value == index) {
                    vlcCore.seekTo(startPositionMs)
                }
            }
        }
    }

    /**
     * Toggle play/pause
     */
    fun togglePlayPause() {
        ensureInitialized()

        if (vlcCore.isPlaying()) {
            pause()
        } else {
            resume()
        }
    }

    /**
     * Pause playback
     */
    fun pause() {
        ensureInitialized()
        if (!allowCommand(PlayerCommand.Pause(vlcCore.getCurrentPosition()))) return
        vlcCore.pause()
    }

    /**
     * Resume playback
     */
    fun resume() {
        ensureInitialized()

        if (!allowCommand(PlayerCommand.Play(vlcCore.getCurrentPosition()))) return

        val song = _currentSongFlow.value
        val index = playbackQueue.currentIndexFlow.value
        if (song == null || song.requiresStreamRefresh()) {
            if (index >= 0) playFromQueueInternal(index, vlcCore.getCurrentPosition())
            return
        }
        val source = song.playableSource()
        if (source != null) {
            vlcCore.play(source, song.playerMediaOptions())
            applyPlaybackRate()
        }
    }

    /**
     * Stop playback
     */
    fun stop() {
        ensureInitialized()
        if (!allowCommand(PlayerCommand.Pause(vlcCore.getCurrentPosition()))) return
        stopInternal()
    }

    private fun stopInternal() {
        playbackRequestId += 1L
        vlcCore.stop()
        _currentSongFlow.value = null
        updatePlaybackInfo {
            it.copy(
                isPlaying = false,
                playWhenReady = false,
                positionMs = 0L,
                durationMs = 0L
            )
        }
    }

    /**
     * Play next track
     */
    fun next() {
        ensureInitialized()

        val previousIndex = playbackQueue.currentIndexFlow.value
        val nextIndex = playbackQueue.next()
        if (nextIndex != null) {
            val queue = playbackQueue.queueFlow.value
            if (allowCommand(PlayerCommand.SetTrack(queue, nextIndex, 0L, shouldPlay = true))) {
                playFromQueueInternal(nextIndex)
            } else {
                playbackQueue.jumpTo(previousIndex)
            }
        }
    }

    /**
     * Play previous track
     */
    fun previous() {
        ensureInitialized()

        val currentPosition = vlcCore.getCurrentPosition()

        if (currentPosition > 3000) {
            seekTo(0)
        } else {
            val previousCurrentIndex = playbackQueue.currentIndexFlow.value
            val previousIndex = playbackQueue.previous()
            if (previousIndex != null) {
                val queue = playbackQueue.queueFlow.value
                if (allowCommand(PlayerCommand.SetTrack(queue, previousIndex, 0L, shouldPlay = true))) {
                    playFromQueueInternal(previousIndex)
                } else {
                    playbackQueue.jumpTo(previousCurrentIndex)
                }
            }
        }
    }

    /**
     * Seek to position in milliseconds
     */
    fun seekTo(positionMs: Long) {
        ensureInitialized()
        val normalized = positionMs.coerceAtLeast(0L)
        if (!allowCommand(PlayerCommand.Seek(normalized))) return
        vlcCore.seekTo(normalized)
    }

    /**
     * Set volume (0-100)
     */
    fun setVolume(volume: Int) {
        ensureInitialized()
        vlcCore.setVolume(volume)
    }

    /**
     * Get current volume (0-100)
     */
    fun getVolume(): Int {
        ensureInitialized()
        return vlcCore.getVolume()
    }

    /**
     * Add song to end of queue
     */
    fun addToQueue(song: SongItem) {
        val proposed = playbackQueue.queueFlow.value + song
        if (!allowCommand(PlayerCommand.SetQueue(proposed, playbackQueue.currentIndexFlow.value))) return
        playbackQueue.addToEnd(song)
    }

    /**
     * Add song after current track
     */
    fun addNext(song: SongItem) {
        val current = playbackQueue.queueFlow.value
        val insertAt = (playbackQueue.currentIndexFlow.value + 1).coerceIn(0, current.size)
        val proposed = current.toMutableList().apply { add(insertAt, song) }
        if (!allowCommand(PlayerCommand.SetQueue(proposed, playbackQueue.currentIndexFlow.value))) return
        playbackQueue.addNext(song)
    }

    /**
     * 更新当前歌曲的展示与歌词元数据，不重新启动播放。
     */
    fun updateCurrentSong(updated: SongItem): Boolean {
        val index = playbackQueue.currentIndexFlow.value
        if (!playbackQueue.updateAt(index, updated)) return false
        _currentSongFlow.value = updated
        return true
    }

    /**
     * Remove song from queue
     */
    fun removeFromQueue(index: Int) {
        val current = playbackQueue.queueFlow.value
        if (index !in current.indices) return
        val proposed = current.toMutableList().apply { removeAt(index) }
        val proposedIndex = when {
            proposed.isEmpty() -> -1
            index < playbackQueue.currentIndexFlow.value -> playbackQueue.currentIndexFlow.value - 1
            else -> playbackQueue.currentIndexFlow.value.coerceAtMost(proposed.lastIndex)
        }
        if (!allowCommand(PlayerCommand.SetQueue(proposed, proposedIndex))) return
        playbackQueue.removeAt(index)
    }

    /**
     * 调整队列顺序，并保持当前播放歌曲不变。
     */
    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val current = playbackQueue.queueFlow.value
        if (fromIndex !in current.indices || toIndex !in current.indices || fromIndex == toIndex) return
        val currentIndex = playbackQueue.currentIndexFlow.value
        val proposed = current.toMutableList().apply {
            add(toIndex, removeAt(fromIndex))
        }
        val proposedIndex = when {
            currentIndex == fromIndex -> toIndex
            fromIndex < currentIndex && toIndex >= currentIndex -> currentIndex - 1
            fromIndex > currentIndex && toIndex <= currentIndex -> currentIndex + 1
            else -> currentIndex
        }
        if (!allowCommand(PlayerCommand.SetQueue(proposed, proposedIndex))) return
        playbackQueue.setQueue(proposed, proposedIndex)
        updatePlaybackInfo { it.copy(currentIndex = proposedIndex) }
    }

    /**
     * Clear entire queue
     */
    fun clearQueue() {
        if (!allowCommand(PlayerCommand.SetQueue(emptyList(), -1))) return
        stopInternal()
        playbackQueue.clear()
    }

    /**
     * Toggle shuffle mode
     */
    fun toggleShuffle() {
        setShuffle(!playbackQueue.shuffleEnabledFlow.value)
    }

    /**
     * Set shuffle enabled
     */
    fun setShuffle(enabled: Boolean) {
        if (!allowCommand(PlayerCommand.PlaybackMode(playbackQueue.repeatModeFlow.value, enabled))) return
        playbackQueue.setShuffle(enabled)
    }

    /**
     * Cycle repeat mode
     */
    fun cycleRepeatMode() {
        val nextMode = when (playbackQueue.repeatModeFlow.value) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            else -> RepeatMode.OFF
        }
        setRepeatMode(nextMode)
    }

    /**
     * Set repeat mode
     */
    fun setRepeatMode(mode: Int) {
        if (!allowCommand(PlayerCommand.PlaybackMode(mode, playbackQueue.shuffleEnabledFlow.value))) return
        playbackQueue.setRepeatMode(mode)
    }

    /**
     * Set playback speed
     */
    fun setSpeed(speed: Float) {
        basePlaybackSpeed = speed.coerceIn(AudioEffectConfig.MIN_SPEED, AudioEffectConfig.MAX_SPEED)
        audioEffects.setSpeed(basePlaybackSpeed)
        applyPlaybackRate()
    }

    fun setListenTogetherSyncRate(rate: Float) {
        listenTogetherSyncRate = rate.coerceIn(0.95f, 1.05f)
        applyPlaybackRate()
    }

    /**
     * Set pitch adjustment
     */
    fun setPitch(pitch: Float) {
        audioEffects.setPitch(pitch)
    }

    /**
     * Set volume balance
     */
    fun setVolumeBalance(balance: Float) {
        audioEffects.setVolumeBalance(balance)
    }

    /**
     * Enable/disable equalizer
     */
    fun setEqualizerEnabled(enabled: Boolean) {
        audioEffects.setEqualizerEnabled(enabled)
    }

    /**
     * Set equalizer bands
     */
    fun setEqualizerBands(bands: List<Float>) {
        audioEffects.setEqualizerBands(bands)
    }

    /**
     * Set equalizer preset
     */
    fun setEqualizerPreset(preset: EqualizerPreset) {
        audioEffects.setEqualizerPreset(preset)
    }

    /**
     * Reset all audio effects
     */
    fun resetAudioEffects() {
        basePlaybackSpeed = 1f
        listenTogetherSyncRate = 1f
        audioEffects.resetAllEffects()
    }

    /**
     * Get current queue
     */
    fun getCurrentQueue(): List<SongItem> {
        return playbackQueue.queueFlow.value
    }

    /**
     * Get current playback position
     */
    fun getCurrentPosition(): Long {
        return vlcCore.getCurrentPosition()
    }

    /**
     * Get track duration
     */
    fun getDuration(): Long {
        return vlcCore.getDuration()
    }

    /**
     * Check if player is playing
     */
    fun isPlaying(): Boolean {
        return vlcCore.isPlaying()
    }

    /**
     * Release all resources
     */
    fun release() {
        progressUpdateJob?.cancel()
        cancelOnlineResolutionsExcept(null)
        scope.cancel()

        commandInterceptor = null

        vlcCore.release()
        audioEffects.release()
        playbackQueue.clear()

        initialized = false
    }

    fun isInitialized(): Boolean = initialized

    private fun setupVLCEventListener() {
        vlcCore.setEventListener(object : VLCPlayerCore.PlayerEventListener {
            override fun onPlaying() {
                updatePlaybackInfo { it.copy(isPlaying = true, playWhenReady = true) }
            }

            override fun onPaused() {
                updatePlaybackInfo { it.copy(isPlaying = false) }
            }

            override fun onStopped() {
                updatePlaybackInfo { it.copy(isPlaying = false, positionMs = 0L) }
            }

            override fun onTrackEnded() {
                handleTrackEnded()
            }

            override fun onBuffering(percent: Int) {
                // Can emit buffering events if needed
            }

            override fun onError(message: String) {
                scope.launch { recoverFromPlaybackError(message) }
            }
        })
    }

    private fun setupStateFlowSync() {
        scope.launch {
            playbackQueue.queueFlow.collect { queue ->
                // Queue updates are automatically reflected
            }
        }

        scope.launch {
            playbackQueue.currentIndexFlow.collect { index ->
                updatePlaybackInfo { it.copy(currentIndex = index) }
            }
        }

        scope.launch {
            playbackQueue.shuffleEnabledFlow.collect { enabled ->
                updatePlaybackInfo { it.copy(shuffleEnabled = enabled) }
            }
        }

        scope.launch {
            playbackQueue.repeatModeFlow.collect { mode ->
                updatePlaybackInfo { it.copy(repeatMode = mode) }
            }
        }

        scope.launch {
            audioEffects.effectConfigFlow.collect { config ->
                updatePlaybackInfo { it.copy(audioEffect = config) }
            }
        }

        scope.launch {
            vlcCore.isPlayingFlow.collect { playing ->
                updatePlaybackInfo { it.copy(isPlaying = playing) }
            }
        }

        scope.launch {
            vlcCore.playbackStateFlow.collect { state ->
                updatePlaybackInfo { it.copy(playbackState = state) }
            }
        }

        scope.launch {
            vlcCore.volumeFlow.collect { volume ->
                updatePlaybackInfo { it.copy(volume = volume / 100f) }
            }
        }
    }

    private fun startProgressUpdates() {
        progressUpdateJob?.cancel()
        progressUpdateJob = scope.launch {
            while (isActive) {
                val position = vlcCore.getCurrentPosition()
                val duration = vlcCore.getDuration()
                updatePlaybackInfo { it.copy(positionMs = position, durationMs = duration) }
                delay(100)
            }
        }
    }

    private fun handleTrackEnded() {
        val finishedSong = _currentSongFlow.value
        val proposedNextIndex = if (playbackQueue.hasNext) playbackQueue.next() else null
        if (finishedSong != null) {
            if (!allowCommand(PlayerCommand.TrackFinished(finishedSong, proposedNextIndex, proposedNextIndex != null))) {
                updatePlaybackInfo { it.copy(isPlaying = false) }
                return
            }
        }
        if (proposedNextIndex != null) {
            playFromQueueInternal(proposedNextIndex)
        } else {
            updatePlaybackInfo { it.copy(isPlaying = false) }
        }
    }

    private suspend fun recoverFromPlaybackError(message: String) {
        val song = _currentSongFlow.value
        val index = playbackQueue.currentIndexFlow.value
        val isOnline = song?.channelId?.let {
            it in setOf(NETEASE_CHANNEL_ID, BILIBILI_CHANNEL_ID, YOUTUBE_CHANNEL_ID)
        } == true
        if (song != null && isOnline && onlineSongResolver != null && playbackFailureAttempts < 1 && index >= 0) {
            playbackFailureAttempts += 1
            val refreshRequired = song.copy(streamUrl = null, streamExpiresAt = 0L)
            playbackQueue.updateAt(index, refreshRequired)
            _currentSongFlow.value = refreshRequired
            emitInfo("播放失败，正在刷新音频地址并重试")
            delay(300L)
            playFromQueueInternal(index, playbackInfoFlow.value.positionMs)
            return
        }
        emitError(message)
        if (song != null && isOnline && playbackQueue.hasNext) {
            emitInfo("当前歌曲无法播放，已自动跳到下一首")
            delay(300L)
            next()
        }
    }

    private fun updatePlaybackInfo(update: (PlaybackInfo) -> PlaybackInfo) {
        _playbackInfoFlow.value = update(_playbackInfoFlow.value)
    }

    private fun emitError(message: String) {
        scope.launch {
            _eventFlow.emit(PlayerEvent.ShowError(message))
        }
    }

    private fun emitInfo(message: String) {
        scope.launch {
            _eventFlow.emit(PlayerEvent.ShowInfo(message))
        }
    }

    private fun ensureInitialized() {
        if (!initialized) {
            throw IllegalStateException("DesktopPlayerManager not initialized. Call initialize() first.")
        }
    }

    private fun allowCommand(command: PlayerCommand): Boolean {
        if (commandSuppressionDepth.get() > 0) return true
        return commandInterceptor?.invoke(command) != false
    }

    private fun applyPlaybackRate() {
        audioEffects.setTemporarySpeed(basePlaybackSpeed * listenTogetherSyncRate)
    }

    companion object {
        private var instance: DesktopPlayerManager? = null

        /**
         * Get singleton instance
         */
        fun getInstance(): DesktopPlayerManager {
            return instance ?: synchronized(this) {
                instance ?: DesktopPlayerManager().also { instance = it }
            }
        }
    }
}

internal fun SongItem.playableSource(): String? =
    localFilePath?.takeIf { it.isNotBlank() }
        ?: mediaUri?.takeIf { it.isNotBlank() }
        ?: streamUrl?.takeIf { it.isNotBlank() }

internal fun SongItem.playerMediaOptions(): List<String> = when (channelId) {
    BILIBILI_CHANNEL_ID -> listOf(
        ":http-referrer=${BiliService.REFERER}",
        ":http-user-agent=${BiliService.WEB_USER_AGENT}"
    )

    YOUTUBE_CHANNEL_ID -> listOf(
        ":http-referrer=${YouTubeService.REFERER}",
        ":http-user-agent=${YouTubeService.WEB_USER_AGENT}"
    )

    else -> emptyList()
}

const val BILIBILI_CHANNEL_ID = "bilibili"
const val YOUTUBE_CHANNEL_ID = "youtube"
const val NETEASE_CHANNEL_ID = "netease"

internal fun SongItem.isLegacyBilibiliSong(): Boolean {
    if (!channelId.isNullOrBlank() || id <= 0L) return false
    if (!localFilePath.isNullOrBlank() || !mediaUri.isNullOrBlank() || !streamUrl.isNullOrBlank()) return false
    val albumHint = album.substringBefore('|').trim().let { platform ->
        platform.equals("Bilibili", ignoreCase = true) || platform.equals("bili", ignoreCase = true)
    }
    val coverHint = coverUrl.orEmpty().let { url ->
        url.contains("hdslb.com", ignoreCase = true) || url.contains("biliimg.com", ignoreCase = true)
    }
    return albumHint || coverHint
}

private fun SongItem.requiresStreamRefresh(nowMillis: Long = System.currentTimeMillis()): Boolean {
    val expiresAt = streamExpiresAt
    val isOnline = channelId in setOf(NETEASE_CHANNEL_ID, BILIBILI_CHANNEL_ID, YOUTUBE_CHANNEL_ID) ||
        isLegacyBilibiliSong()
    return isOnline && (
        streamUrl.isNullOrBlank() || expiresAt == null || expiresAt <= nowMillis + 60_000L
        )
}

private fun SongItem.onlineResolutionIdentity(): String =
    sourceStableKey ?: "${channelId.orEmpty()}:${audioId.orEmpty()}:${id}:${albumId}"

internal fun SongItem.playerDisplayName(): String =
    (customName ?: name).ifBlank { "未知歌曲" }

internal fun SongItem.playerDisplayArtist(): String =
    (customArtist ?: artist).ifBlank { "未知艺术家" }

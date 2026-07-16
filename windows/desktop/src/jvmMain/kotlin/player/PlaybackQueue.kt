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
import model.SongItem
import kotlin.random.Random

/**
 * Manages playback queue with shuffle and repeat support
 *
 * Implements shuffle history for previous track support
 */
class PlaybackQueue {
    private val _queueFlow = MutableStateFlow<List<SongItem>>(emptyList())
    val queueFlow: StateFlow<List<SongItem>> = _queueFlow.asStateFlow()

    private val _currentIndexFlow = MutableStateFlow(-1)
    val currentIndexFlow: StateFlow<Int> = _currentIndexFlow.asStateFlow()

    private val _shuffleEnabledFlow = MutableStateFlow(false)
    val shuffleEnabledFlow: StateFlow<Boolean> = _shuffleEnabledFlow.asStateFlow()

    private val _repeatModeFlow = MutableStateFlow(RepeatMode.OFF)
    val repeatModeFlow: StateFlow<Int> = _repeatModeFlow.asStateFlow()

    private val shuffleHistory = mutableListOf<Int>()
    private val shuffleFuture = mutableListOf<Int>()
    private var shuffleBag = mutableListOf<Int>()

    val currentSong: SongItem?
        get() {
            val index = _currentIndexFlow.value
            val queue = _queueFlow.value
            return if (index in queue.indices) queue[index] else null
        }

    val hasNext: Boolean
        get() {
            val queue = _queueFlow.value
            val index = _currentIndexFlow.value
            val repeatMode = _repeatModeFlow.value
            val shuffleEnabled = _shuffleEnabledFlow.value

            return when {
                queue.isEmpty() -> false
                repeatMode == RepeatMode.ONE -> true
                repeatMode == RepeatMode.ALL -> true
                shuffleEnabled -> true
                else -> index < queue.size - 1
            }
        }

    val hasPrevious: Boolean
        get() {
            val queue = _queueFlow.value
            val index = _currentIndexFlow.value
            val repeatMode = _repeatModeFlow.value
            val shuffleEnabled = _shuffleEnabledFlow.value

            return when {
                queue.isEmpty() -> false
                repeatMode == RepeatMode.ONE -> true
                repeatMode == RepeatMode.ALL -> true
                shuffleEnabled -> shuffleHistory.isNotEmpty()
                else -> index > 0
            }
        }

    /**
     * Replace entire queue
     */
    fun setQueue(songs: List<SongItem>, startIndex: Int = 0) {
        _queueFlow.value = songs
        _currentIndexFlow.value = startIndex.coerceIn(-1, songs.size - 1)
        resetShuffleState()
    }

    /**
     * Add song to end of queue
     */
    fun addToEnd(song: SongItem) {
        val currentQueue = _queueFlow.value.toMutableList()
        currentQueue.add(song)
        _queueFlow.value = currentQueue
        updateShuffleBag()
    }

    /**
     * Add song after current position
     */
    fun addNext(song: SongItem) {
        val currentQueue = _queueFlow.value.toMutableList()
        val currentIndex = _currentIndexFlow.value

        val insertPosition = if (currentIndex < 0) 0 else currentIndex + 1
        currentQueue.add(insertPosition, song)
        _queueFlow.value = currentQueue
        updateShuffleBag()
    }

    fun updateAt(index: Int, song: SongItem): Boolean {
        val current = _queueFlow.value
        if (index !in current.indices) return false
        _queueFlow.value = current.toMutableList().apply { this[index] = song }
        return true
    }

    /**
     * Remove song at index
     */
    fun removeAt(index: Int): Boolean {
        val currentQueue = _queueFlow.value
        if (index !in currentQueue.indices) return false

        val newQueue = currentQueue.toMutableList()
        newQueue.removeAt(index)
        _queueFlow.value = newQueue

        val currentIndex = _currentIndexFlow.value
        if (index < currentIndex) {
            _currentIndexFlow.value = currentIndex - 1
        } else if (index == currentIndex) {
            if (newQueue.isEmpty()) {
                _currentIndexFlow.value = -1
            } else if (currentIndex >= newQueue.size) {
                _currentIndexFlow.value = newQueue.size - 1
            }
        }

        updateShuffleBag()
        return true
    }

    /**
     * Clear queue
     */
    fun clear() {
        _queueFlow.value = emptyList()
        _currentIndexFlow.value = -1
        resetShuffleState()
    }

    /**
     * Move to next track
     */
    fun next(): Int? {
        val queue = _queueFlow.value
        if (queue.isEmpty()) return null

        val currentIndex = _currentIndexFlow.value
        val repeatMode = _repeatModeFlow.value
        val shuffleEnabled = _shuffleEnabledFlow.value

        val nextIndex = when {
            repeatMode == RepeatMode.ONE -> currentIndex
            shuffleEnabled -> getNextShuffleIndex()
            currentIndex < queue.size - 1 -> currentIndex + 1
            repeatMode == RepeatMode.ALL -> 0
            else -> null
        }

        if (nextIndex != null) {
            if (shuffleEnabled && nextIndex != currentIndex) {
                shuffleHistory.add(currentIndex)
            }
            _currentIndexFlow.value = nextIndex
        }

        return nextIndex
    }

    /**
     * Move to previous track
     */
    fun previous(): Int? {
        val queue = _queueFlow.value
        if (queue.isEmpty()) return null

        val currentIndex = _currentIndexFlow.value
        val repeatMode = _repeatModeFlow.value
        val shuffleEnabled = _shuffleEnabledFlow.value

        val previousIndex = when {
            repeatMode == RepeatMode.ONE -> currentIndex
            shuffleEnabled -> getPreviousShuffleIndex()
            currentIndex > 0 -> currentIndex - 1
            repeatMode == RepeatMode.ALL -> queue.size - 1
            else -> null
        }

        if (previousIndex != null) {
            _currentIndexFlow.value = previousIndex
        }

        return previousIndex
    }

    /**
     * Jump to specific index
     */
    fun jumpTo(index: Int): Boolean {
        val queue = _queueFlow.value
        if (index !in queue.indices) return false

        val currentIndex = _currentIndexFlow.value
        if (_shuffleEnabledFlow.value && currentIndex != index) {
            if (currentIndex >= 0) {
                shuffleHistory.add(currentIndex)
            }
            shuffleFuture.clear()
        }

        _currentIndexFlow.value = index
        return true
    }

    /**
     * Toggle shuffle mode
     */
    fun toggleShuffle() {
        val newShuffleState = !_shuffleEnabledFlow.value
        _shuffleEnabledFlow.value = newShuffleState

        if (newShuffleState) {
            resetShuffleState()
        } else {
            clearShuffleState()
        }
    }

    /**
     * Set shuffle enabled state
     */
    fun setShuffle(enabled: Boolean) {
        if (_shuffleEnabledFlow.value == enabled) return

        _shuffleEnabledFlow.value = enabled
        if (enabled) {
            resetShuffleState()
        } else {
            clearShuffleState()
        }
    }

    /**
     * Cycle through repeat modes: OFF -> ALL -> ONE -> OFF
     */
    fun cycleRepeatMode() {
        _repeatModeFlow.value = when (_repeatModeFlow.value) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
            else -> RepeatMode.OFF
        }
    }

    /**
     * Set repeat mode
     */
    fun setRepeatMode(mode: Int) {
        if (mode in listOf(RepeatMode.OFF, RepeatMode.ALL, RepeatMode.ONE)) {
            _repeatModeFlow.value = mode
        }
    }

    private fun getNextShuffleIndex(): Int? {
        val queue = _queueFlow.value
        if (queue.isEmpty()) return null

        if (shuffleFuture.isNotEmpty()) {
            return shuffleFuture.removeFirst()
        }

        if (shuffleBag.isEmpty()) {
            if (_repeatModeFlow.value == RepeatMode.ALL) {
                refillShuffleBag()
            } else {
                return null
            }
        }

        if (shuffleBag.isEmpty()) return null

        val randomIndex = Random.nextInt(shuffleBag.size)
        return shuffleBag.removeAt(randomIndex)
    }

    private fun getPreviousShuffleIndex(): Int? {
        if (shuffleHistory.isEmpty()) return null

        val previousIndex = shuffleHistory.removeLast()
        val currentIndex = _currentIndexFlow.value

        if (currentIndex >= 0) {
            shuffleFuture.add(0, currentIndex)
        }

        return previousIndex
    }

    private fun refillShuffleBag() {
        val queue = _queueFlow.value
        val currentIndex = _currentIndexFlow.value

        shuffleBag.clear()
        shuffleBag.addAll(queue.indices.filter { it != currentIndex })
    }

    private fun resetShuffleState() {
        shuffleHistory.clear()
        shuffleFuture.clear()
        refillShuffleBag()
    }

    private fun clearShuffleState() {
        shuffleHistory.clear()
        shuffleFuture.clear()
        shuffleBag.clear()
    }

    private fun updateShuffleBag() {
        if (!_shuffleEnabledFlow.value) return

        val queue = _queueFlow.value
        val currentIndex = _currentIndexFlow.value

        val validIndices = queue.indices.filter { it != currentIndex }.toSet()
        shuffleBag.retainAll(validIndices)

        val missingIndices = validIndices - shuffleBag.toSet()
        shuffleBag.addAll(missingIndices)
    }
}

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
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.Equalizer
import kotlin.math.ln
import kotlin.math.pow

/**
 * Audio effects controller for equalizer, speed, pitch, and volume balance
 */
class AudioEffects {
    private val _effectConfigFlow = MutableStateFlow(AudioEffectConfig())
    val effectConfigFlow: StateFlow<AudioEffectConfig> = _effectConfigFlow.asStateFlow()

    private var mediaPlayer: MediaPlayer? = null
    private var equalizer: Equalizer? = null

    /**
     * Set media player instance
     */
    fun setMediaPlayer(player: MediaPlayer?) {
        this.mediaPlayer = player
        applyAllEffects()
    }

    /**
     * Set playback speed (0.25x - 4.0x)
     */
    fun setSpeed(speed: Float): Boolean {
        val normalizedSpeed = speed.coerceIn(
            AudioEffectConfig.MIN_SPEED,
            AudioEffectConfig.MAX_SPEED
        )

        val config = _effectConfigFlow.value.copy(speed = normalizedSpeed)
        _effectConfigFlow.value = config

        return applySpeed(normalizedSpeed)
    }

    /**
     * 临时调整实际播放倍率，不改变用户保存的基础倍速。
     */
    fun setTemporarySpeed(speed: Float): Boolean {
        return applySpeed(speed.coerceIn(AudioEffectConfig.MIN_SPEED, AudioEffectConfig.MAX_SPEED))
    }

    /**
     * Set pitch adjustment (0.25 - 2.0)
     * Note: VLC doesn't support pitch adjustment independently from speed
     */
    fun setPitch(pitch: Float): Boolean {
        val normalizedPitch = pitch.coerceIn(
            AudioEffectConfig.MIN_PITCH,
            AudioEffectConfig.MAX_PITCH
        )

        val config = _effectConfigFlow.value.copy(pitch = normalizedPitch)
        _effectConfigFlow.value = config

        return true
    }

    /**
     * Convert pitch to semitone offset
     */
    fun pitchToSemitones(pitch: Float): Float {
        val normalizedPitch = pitch.coerceIn(
            AudioEffectConfig.MIN_PITCH,
            AudioEffectConfig.MAX_PITCH
        ).toDouble()
        return ((ln(normalizedPitch) / ln(2.0)) * 12.0).toFloat()
    }

    /**
     * Convert semitone offset to pitch
     */
    fun semitonesToPitch(semitones: Float): Float {
        val pitch = 2.0.pow(semitones / 12.0).toFloat()
        return pitch.coerceIn(AudioEffectConfig.MIN_PITCH, AudioEffectConfig.MAX_PITCH)
    }

    /**
     * Set volume balance (-1.0 left, 0.0 center, 1.0 right)
     */
    fun setVolumeBalance(balance: Float): Boolean {
        val normalizedBalance = balance.coerceIn(
            AudioEffectConfig.MIN_BALANCE,
            AudioEffectConfig.MAX_BALANCE
        )

        val config = _effectConfigFlow.value.copy(volumeBalance = normalizedBalance)
        _effectConfigFlow.value = config

        return applyVolumeBalance(normalizedBalance)
    }

    /**
     * Enable or disable equalizer
     */
    fun setEqualizerEnabled(enabled: Boolean): Boolean {
        val config = _effectConfigFlow.value.copy(equalizerEnabled = enabled)
        _effectConfigFlow.value = config

        return applyEqualizerEnabled(enabled)
    }

    /**
     * Set equalizer band levels (in dB, typically -20 to +20)
     */
    fun setEqualizerBands(bands: List<Float>): Boolean {
        val config = _effectConfigFlow.value.copy(equalizerBands = bands)
        _effectConfigFlow.value = config

        return applyEqualizerBands(bands)
    }

    /**
     * Set equalizer preset
     */
    fun setEqualizerPreset(preset: EqualizerPreset): Boolean {
        val config = _effectConfigFlow.value.copy(
            equalizerEnabled = true,
            equalizerBands = preset.bands
        )
        _effectConfigFlow.value = config

        applyEqualizerEnabled(true)
        return applyEqualizerBands(preset.bands)
    }

    /**
     * Reset all effects to default
     */
    fun resetAllEffects() {
        _effectConfigFlow.value = AudioEffectConfig()
        applyAllEffects()
    }

    /**
     * Apply all current effects to player
     */
    fun applyAllEffects() {
        val config = _effectConfigFlow.value
        applySpeed(config.speed)
        applyVolumeBalance(config.volumeBalance)
        applyEqualizerEnabled(config.equalizerEnabled)
        if (config.equalizerEnabled) {
            applyEqualizerBands(config.equalizerBands)
        }
    }

    private fun applySpeed(speed: Float): Boolean {
        val player = mediaPlayer ?: return false
        return try {
            player.controls().setRate(speed)
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun applyVolumeBalance(balance: Float): Boolean {
        if (mediaPlayer == null) return false
        // libVLC 的 Java API 不提供连续左右声道平衡，不能用总音量伪装该效果。
        return balance == 0f
    }

    private fun applyEqualizerEnabled(enabled: Boolean): Boolean {
        val player = mediaPlayer ?: return false

        return try {
            if (enabled) {
                if (equalizer == null) {
                    equalizer = player.audio().equalizer()
                }
                player.audio().setEqualizer(equalizer)
            } else {
                player.audio().setEqualizer(null)
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun applyEqualizerBands(bands: List<Float>): Boolean {
        val eq = equalizer ?: return false
        val player = mediaPlayer ?: return false

        return try {
            val bandCount = eq.bandCount()
            bands.forEachIndexed { index, level ->
                if (index < bandCount) {
                    eq.setAmp(index, level)
                }
            }
            player.audio().setEqualizer(eq)
            true
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Release resources
     */
    fun release() {
        equalizer = null
        mediaPlayer = null
    }

    companion object {
        /**
         * Common equalizer presets
         */
        val PRESETS = listOf(
            EqualizerPreset("Flat", listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)),
            EqualizerPreset("Acoustic", listOf(4f, 3f, 2f, 1f, 2f, 2f, 3f, 3f, 3f, 2f)),
            EqualizerPreset("Bass Boost", listOf(8f, 6f, 5f, 3f, 1f, 0f, -1f, -2f, -3f, -3f)),
            EqualizerPreset("Bass Reducer", listOf(-8f, -6f, -4f, -2f, 0f, 1f, 1f, 1f, 1f, 0f)),
            EqualizerPreset("Classical", listOf(4f, 3f, 2f, 0f, -1f, -1f, 0f, 2f, 3f, 4f)),
            EqualizerPreset("Dance", listOf(6f, 5f, 3f, 1f, 0f, -1f, -2f, -2f, 0f, 1f)),
            EqualizerPreset("Electronic", listOf(5f, 4f, 2f, 0f, -1f, 2f, 1f, 2f, 4f, 5f)),
            EqualizerPreset("Hip Hop", listOf(7f, 5f, 2f, 1f, -1f, -1f, 1f, 0f, 2f, 3f)),
            EqualizerPreset("Jazz", listOf(3f, 2f, 1f, 2f, -1f, -1f, 0f, 1f, 2f, 3f)),
            EqualizerPreset("Pop", listOf(-1f, 2f, 4f, 5f, 4f, 1f, -1f, -2f, -1f, 0f)),
            EqualizerPreset("Rock", listOf(6f, 4f, 2f, 0f, -2f, -3f, -1f, 1f, 3f, 5f)),
            EqualizerPreset("Vocal Boost", listOf(-2f, -1f, 0f, 2f, 5f, 5f, 4f, 2f, 1f, 0f)),
            EqualizerPreset("Treble Boost", listOf(-3f, -2f, -1f, 1f, 3f, 5f, 7f, 8f, 8f, 8f)),
            EqualizerPreset("Treble Reducer", listOf(1f, 1f, 0f, -1f, -2f, -4f, -6f, -7f, -8f, -8f))
        )

        fun findPreset(name: String): EqualizerPreset? {
            return PRESETS.firstOrNull { it.name.equals(name, ignoreCase = true) }
        }
    }
}

/**
 * Equalizer preset definition
 */
data class EqualizerPreset(
    val name: String,
    val bands: List<Float>
)

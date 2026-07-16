package player

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayInputStream
import javax.sound.sampled.AudioFileFormat
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioInputStream
import javax.sound.sampled.AudioSystem
import kotlin.io.path.createTempFile
import kotlin.io.path.deleteIfExists
import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class VLCPlayerCoreIntegrationTest {
    @Test
    fun `随包 libVLC 可以解码并播放 WAV`() = runBlocking {
        val audioFile = createTestWave()
        val player = VLCPlayerCore()
        var playbackError: String? = null
        player.setEventListener(object : VLCPlayerCore.PlayerEventListener {
            override fun onError(message: String) {
                playbackError = message
            }
        })

        try {
            assertTrue(
                player.initialize(VLCPlayerCore.getDefaultVlcArgs() + "--aout=dummy"),
                "内置 libVLC 应初始化成功：$playbackError"
            )
            assertTrue(player.play(audioFile.toAbsolutePath().toString()))

            val readyState = withTimeout(10_000L) {
                player.playbackStateFlow.first {
                    it == PlaybackState.STATE_READY || it == PlaybackState.STATE_ERROR
                }
            }
            assertEquals(PlaybackState.STATE_READY, readyState, playbackError)

            val durationMs = withTimeout(10_000L) {
                player.durationMsFlow.first { it > 0L }
            }
            assertTrue(durationMs in 900L..1_100L, "测试 WAV 时长异常：$durationMs ms")
        } finally {
            player.release()
            audioFile.deleteIfExists()
        }
    }

    private fun createTestWave() = createTempFile("neriplayer-vlc-", ".wav").also { path ->
        val sampleRate = 44_100
        val sampleCount = sampleRate
        val pcm = ByteArray(sampleCount * 2)
        repeat(sampleCount) { index ->
            val sample = (12_000 * sin(2.0 * PI * 440.0 * index / sampleRate)).toInt().toShort()
            pcm[index * 2] = (sample.toInt() and 0xff).toByte()
            pcm[index * 2 + 1] = (sample.toInt() shr 8 and 0xff).toByte()
        }

        val format = AudioFormat(sampleRate.toFloat(), 16, 1, true, false)
        AudioInputStream(ByteArrayInputStream(pcm), format, sampleCount.toLong()).use { audio ->
            AudioSystem.write(audio, AudioFileFormat.Type.WAVE, path.toFile())
        }
    }
}

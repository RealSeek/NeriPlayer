package moe.ouom.neriplayer.desktop.download

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import model.SongItem
import kotlin.io.path.createTempDirectory

class AudioDownloadManagerTest {
    @Test
    fun `文件名清理和扩展名推断符合 Windows 规则`() {
        assertEquals("歌手_歌曲", AudioDownloadManager.sanitizeFileName("歌手:歌曲."))
        assertEquals("flac", AudioDownloadManager.inferExtension("https://example.test/audio/file.flac?token=x"))
        assertEquals("mp3", AudioDownloadManager.inferExtension("https://example.test/stream?id=1"))
    }

    @Test
    fun `恢复时会把未完成任务标记为可重试失败`() {
        val root = createTempDirectory("neriplayer-download-test-")
        val song = SongItem(1L, "测试", "歌手", "专辑", 2L, 1_000L, null, streamUrl = "https://example.test/a.mp3")
        val manager = AudioDownloadManager(root, nowMillis = { 20L })
        manager.restore(
            listOf(
                DownloadTask(
                    id = "task",
                    sourceSong = song,
                    status = DownloadStatus.RUNNING,
                    targetPath = root.resolve("a.mp3").toString(),
                    temporaryPath = root.resolve("a.part").toString(),
                    createdAt = 10L,
                    updatedAt = 10L
                )
            )
        )

        val restored = manager.tasksFlow.value.single()
        assertEquals(DownloadStatus.FAILED, restored.status)
        assertTrue(restored.errorMessage.orEmpty().contains("重试"))
        manager.close()
    }

    @Test
    fun `恢复时拒绝下载目录外的篡改路径`() {
        val root = createTempDirectory("neriplayer-download-root-")
        val outside = createTempDirectory("neriplayer-download-outside-")
        val song = SongItem(1L, "测试", "歌手", "专辑", 2L, 1_000L, null, streamUrl = "https://example.test/a.mp3")
        val manager = AudioDownloadManager(root)
        manager.restore(
            listOf(
                DownloadTask(
                    "evil",
                    song,
                    targetPath = outside.resolve("evil.mp3").toString(),
                    temporaryPath = outside.resolve("evil.part").toString(),
                    createdAt = 1L,
                    updatedAt = 1L
                )
            )
        )

        assertTrue(manager.tasksFlow.value.isEmpty())
        manager.close()
    }
}

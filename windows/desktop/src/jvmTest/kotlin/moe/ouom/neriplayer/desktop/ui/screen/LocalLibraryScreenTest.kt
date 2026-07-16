package moe.ouom.neriplayer.desktop.ui.screen

import java.nio.file.Files
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class LocalLibraryScreenTest {
    @Test
    fun `递归扫描音频并读取同名歌词封面`() {
        val root = Files.createTempDirectory("neriplayer-local-library-test")
        try {
            val nested = Files.createDirectories(root.resolve("专辑"))
            val audio = nested.resolve("歌手 - 歌名.flac").apply { writeBytes(byteArrayOf()) }
            nested.resolve("歌手 - 歌名.yrc").writeText("[0,1000](0,1000,0)歌词")
            nested.resolve("歌手 - 歌名.translated.lrc").writeText("[00:00.00]翻译")
            nested.resolve("歌手 - 歌名.romanized.lrc").writeText("[00:00.00]ge ci")
            nested.resolve("cover.jpg").writeBytes(byteArrayOf(1, 2, 3))
            root.resolve("另一首.MP3").writeBytes(byteArrayOf())
            root.resolve("忽略.txt").writeText("不是音频")

            val scanned = scanAudioFiles(root.toFile())
            assertEquals(2, scanned.size)
            assertTrue(scanned.any { it.name == "歌手 - 歌名.flac" })

            val song = audio.toFile().toLocalSongItem()
            assertEquals("歌名", song.name)
            assertEquals("歌手", song.artist)
            assertEquals("[0,1000](0,1000,0)歌词", song.originalLyric)
            assertEquals("[00:00.00]翻译", song.originalTranslatedLyric)
            assertEquals("[00:00.00]ge ci", song.originalRomanizedLyric)
            assertNotNull(song.customCoverUrl)
        } finally {
            root.toFile().deleteRecursively()
        }
    }
}

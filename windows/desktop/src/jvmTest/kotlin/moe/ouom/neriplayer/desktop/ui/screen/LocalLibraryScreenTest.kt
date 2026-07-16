package moe.ouom.neriplayer.desktop.ui.screen

import model.SongItem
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

    @Test
    fun `同步歌曲列表键包含完整身份且始终唯一`() {
        fun song(albumId: Long) = SongItem(
            id = 28_272_045L,
            name = "again",
            artist = "YUI",
            album = "",
            albumId = albumId,
            durationMs = 0L,
            coverUrl = null
        )
        val songs = listOf(song(0L), song(492_527L), song(0L))

        val keys = stableSongListKeys(songs)

        assertEquals(keys.size, keys.distinct().size)
        assertEquals(listOf("song:28272045:0#0", "song:28272045:492527#0", "song:28272045:0#1"), keys)
    }
}

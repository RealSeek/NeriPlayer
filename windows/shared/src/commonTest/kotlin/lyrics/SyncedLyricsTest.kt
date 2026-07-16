package lyrics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SyncedLyricsTest {
    @Test
    fun `LRC 支持百分秒毫秒旧格式和多时间标签`() {
        val lines = parseLrc(
            """
            [00:01.2]第一行
            [00:02.34]第二行
            [0:03:456]第三行
            [00:04.000][00:05.000]重复行
            """.trimIndent()
        )

        assertEquals(listOf(1_200L, 2_340L, 3_456L, 4_000L, 5_000L), lines.map { it.startTimeMs })
        assertEquals("重复行", lines.last().text)
        assertEquals(10_000L, lines.last().endTimeMs)
    }

    @Test
    fun `YRC 可以计算逐字进度`() {
        val line = parseYrc("[1000,1000](1000,500,0)你(1500,500,0)好").single()

        assertEquals("你好", line.text)
        assertEquals(0f, calculateLineProgress(line, 900L))
        assertTrue(calculateLineProgress(line, 1_250L) in 0.24f..0.26f)
        assertTrue(calculateLineProgress(line, 1_750L) in 0.74f..0.76f)
        assertEquals(1f, calculateLineProgress(line, 2_000L))
    }

    @Test
    fun `当前行查找覆盖空列表和时间边界`() {
        val lines = listOf(
            LyricLine("一", 1_000L, 2_000L),
            LyricLine("二", 2_000L, 3_000L)
        )

        assertEquals(-1, findCurrentLineIndex(emptyList(), 0L))
        assertEquals(-1, findCurrentLineIndex(lines, 0L))
        assertEquals(-1, findCurrentLineIndex(lines, 999L))
        assertEquals(0, findCurrentLineIndex(lines, 1_000L))
        assertEquals(0, findCurrentLineIndex(lines, 1_999L))
        assertEquals(1, findCurrentLineIndex(lines, 2_000L))
        assertEquals(1, findCurrentLineIndex(lines, 9_000L))
    }

    @Test
    fun `翻译优先按重叠区间匹配`() {
        val lines = listOf(
            LyricLine("原文一", 2_000L, 2_600L),
            LyricLine("原文二", 2_600L, 3_400L)
        )
        val translations = listOf(LyricLine("译文一", 1_800L, 2_500L))

        val matches = matchTranslations(lines, translations)

        assertEquals("译文一", matches[0]?.text)
        assertEquals(null, matches[1])
    }
}

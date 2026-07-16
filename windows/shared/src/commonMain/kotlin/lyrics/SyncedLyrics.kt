package lyrics

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class WordTiming(
    val startTimeMs: Long,
    val endTimeMs: Long,
    val charCount: Int = 0
)

data class LyricLine(
    val text: String,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val words: List<WordTiming>? = null
)

private val legacyTimestampRegex = Regex("""\[(\d{1,2}):(\d{2}):(\d{2,3})]""")
private val yrcMarkerRegex = Regex("""\[\d+,\s*\d+]\(\d+,""")

fun parseLyrics(content: String): List<LyricLine> =
    if (content.contains(yrcMarkerRegex)) parseYrc(content) else parseLrc(content)

fun parseLrc(content: String): List<LyricLine> {
    val normalized = legacyTimestampRegex.replace(content) { match ->
        val minutes = match.groupValues[1].padStart(2, '0')
        "[$minutes:${match.groupValues[2]}.${match.groupValues[3]}]"
    }
    val timestampRegex = Regex("""\[(\d{1,3}):(\d{2})(?:\.(\d{1,3}))?]""")
    val timeline = mutableListOf<Pair<Long, String>>()

    normalized.lineSequence().forEach { rawLine ->
        val line = rawLine.trim()
        if (line.isEmpty() || line.startsWith("{") || line.startsWith("}")) return@forEach
        val timestamps = timestampRegex.findAll(line).toList()
        if (timestamps.isEmpty()) return@forEach
        val text = line.substring(timestamps.last().range.last + 1).trim()
        if (text.isEmpty()) return@forEach

        timestamps.forEach { timestamp ->
            val minutes = timestamp.groupValues[1].toLong()
            val seconds = timestamp.groupValues[2].toLong()
            val fraction = timestamp.groupValues[3]
            val millis = when (fraction.length) {
                0 -> 0L
                1 -> fraction.toLong() * 100L
                2 -> fraction.toLong() * 10L
                else -> fraction.toLong()
            }
            timeline += (minutes * 60_000L + seconds * 1_000L + millis) to text
        }
    }

    timeline.sortBy { it.first }
    return timeline.mapIndexed { index, (start, text) ->
        val nextStart = timeline.getOrNull(index + 1)?.first
        LyricLine(
            text = text,
            startTimeMs = start,
            endTimeMs = nextStart?.coerceAtLeast(start + 1L) ?: start + 5_000L
        )
    }
}

fun parseYrc(content: String): List<LyricLine> {
    val headerRegex = Regex("""\[(\d+),\s*(\d+)]""")
    val wordRegex = Regex("""\((\d+),\s*(\d+),\s*[-\d]+\)([^()\n\r]+)""")
    val lines = mutableListOf<LyricLine>()

    content.lineSequence().forEach { rawLine ->
        val line = rawLine.trim()
        val header = headerRegex.find(line) ?: return@forEach
        val start = header.groupValues[1].toLong()
        val duration = header.groupValues[2].toLong().coerceAtLeast(1L)
        val wordMatches = wordRegex.findAll(line).toList()

        if (wordMatches.isEmpty()) {
            val text = line.substringAfter(']').trim()
            if (text.isNotEmpty()) {
                lines += LyricLine(text, start, start + duration)
            }
        } else {
            val text = buildString { wordMatches.forEach { append(it.groupValues[3]) } }
            val words = wordMatches.map { match ->
                val wordStart = match.groupValues[1].toLong()
                val wordDuration = match.groupValues[2].toLong().coerceAtLeast(1L)
                WordTiming(wordStart, wordStart + wordDuration, match.groupValues[3].length)
            }
            lines += LyricLine(text, start, start + duration, words)
        }
    }
    return lines.sortedBy(LyricLine::startTimeMs)
}

fun findCurrentLineIndex(lines: List<LyricLine>, currentTimeMs: Long): Int {
    if (lines.isEmpty()) return -1
    var low = 0
    var high = lines.lastIndex
    var result = -1
    while (low <= high) {
        val middle = (low + high) ushr 1
        if (lines[middle].startTimeMs <= currentTimeMs) {
            result = middle
            low = middle + 1
        } else {
            high = middle - 1
        }
    }
    return result
}

fun calculateLineProgress(line: LyricLine, currentTimeMs: Long): Float {
    if (currentTimeMs <= line.startTimeMs) return 0f
    if (currentTimeMs >= line.endTimeMs) return 1f

    val words = line.words
    val totalChars = line.text.length
    if (words.isNullOrEmpty() || totalChars == 0) {
        val duration = (line.endTimeMs - line.startTimeMs).coerceAtLeast(1L)
        return ((currentTimeMs - line.startTimeMs).toFloat() / duration).coerceIn(0f, 1f)
    }

    var completedChars = 0
    words.forEach { word ->
        if (currentTimeMs < word.startTimeMs) return completedChars.toFloat() / totalChars
        if (currentTimeMs < word.endTimeMs) {
            val duration = (word.endTimeMs - word.startTimeMs).coerceAtLeast(1L)
            val partial = (currentTimeMs - word.startTimeMs).toFloat() / duration
            return ((completedChars + partial * word.charCount) / totalChars).coerceIn(0f, 1f)
        }
        completedChars += word.charCount
    }
    return 1f
}

fun matchTranslations(
    lines: List<LyricLine>,
    translations: List<LyricLine>,
    toleranceMs: Long = 450L
): Map<Int, LyricLine> {
    if (lines.isEmpty() || translations.isEmpty()) return emptyMap()
    val matches = linkedMapOf<Int, LyricLine>()
    var translationIndex = 0

    lines.forEachIndexed { lineIndex, line ->
        while (translationIndex < translations.size) {
            val translation = translations[translationIndex]
            val currentDistance = startDistance(translation.startTimeMs, line)
            val nextLine = lines.getOrNull(lineIndex + 1)
            val nextDistance = nextLine?.let { startDistance(translation.startTimeMs, it) } ?: Long.MAX_VALUE
            val currentOverlap = intervalOverlap(line, translation)
            val nextOverlap = nextLine?.let { intervalOverlap(it, translation) } ?: 0L

            if (
                translation.startTimeMs < line.startTimeMs &&
                currentDistance > 2_000L &&
                currentOverlap <= 0L
            ) {
                translationIndex++
                continue
            }

            val shouldMatch =
                (currentOverlap > 0L && currentOverlap >= nextOverlap) ||
                    (currentDistance <= toleranceMs && currentDistance <= nextDistance) ||
                    (currentDistance <= 2_000L && currentDistance <= nextDistance)
            if (shouldMatch) {
                matches[lineIndex] = translation
                translationIndex++
            }
            break
        }
    }
    return matches
}

fun findBestMatchingTranslation(
    translations: List<LyricLine>,
    lineStartMs: Long,
    lineEndMs: Long,
    toleranceMs: Long = 1_500L
): LyricLine? {
    val target = LyricLine("", lineStartMs, lineEndMs)
    val overlapping = translations
        .map { it to intervalOverlap(target, it) }
        .filter { it.second > 0L }
        .maxWithOrNull(
            compareBy<Pair<LyricLine, Long>> { it.second }
                .thenByDescending { -abs(it.first.startTimeMs - lineStartMs) }
        )
        ?.first
    if (overlapping != null) return overlapping
    return translations.minByOrNull { abs(it.startTimeMs - lineStartMs) }
        ?.takeIf { abs(it.startTimeMs - lineStartMs) <= toleranceMs }
}

private fun intervalOverlap(first: LyricLine, second: LyricLine): Long =
    min(normalizedEnd(first), normalizedEnd(second)) - max(first.startTimeMs, second.startTimeMs)

private fun startDistance(timestampMs: Long, line: LyricLine): Long = when {
    timestampMs < line.startTimeMs -> line.startTimeMs - timestampMs
    timestampMs >= normalizedEnd(line) -> timestampMs - normalizedEnd(line) + 1L
    else -> 0L
}

private fun normalizedEnd(line: LyricLine): Long =
    if (line.endTimeMs > line.startTimeMs) line.endTimeMs else line.startTimeMs + 1L

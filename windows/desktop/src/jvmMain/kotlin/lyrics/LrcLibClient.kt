package lyrics

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/** LRCLIB 的无密钥歌词补全客户端。 */
object LrcLibClient {
    private const val BASE_URL = "https://lrclib.net/api"
    private val json = Json { ignoreUnknownKeys = true }
    private val client = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(8))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()

    @Serializable
    data class Result(
        val syncedLyrics: String? = null,
        val plainLyrics: String? = null
    ) {
        fun toDisplayLyrics(durationMs: Long): String? {
            syncedLyrics?.takeIf { it.isNotBlank() }?.let { return it }
            val lines = plainLyrics.orEmpty().lineSequence()
                .map(String::trim)
                .filter(String::isNotBlank)
                .toList()
            if (lines.isEmpty()) return null
            val step = (durationMs.coerceAtLeast(lines.size * 1_000L) / lines.size).coerceAtLeast(1_000L)
            return lines.mapIndexed { index, line ->
                val time = index * step
                val minutes = time / 60_000L
                val seconds = time / 1_000L % 60L
                val fraction = time % 1_000L / 10L
                "[%02d:%02d.%02d]%s".format(minutes, seconds, fraction, line)
            }.joinToString("\n")
        }
    }

    suspend fun find(track: String, artist: String, durationMs: Long): Result? = withContext(Dispatchers.IO) {
        val query = listOf(
            "track_name" to track,
            "artist_name" to artist,
            "duration" to (durationMs / 1_000L).coerceAtLeast(0L).toString()
        ).joinToString("&") { (key, value) -> "$key=${encode(value)}" }
        request("$BASE_URL/get?$query")
            ?: request("$BASE_URL/search?q=${encode("$track $artist")}")
    }

    private fun request(url: String): Result? {
        val request = HttpRequest.newBuilder(URI(url))
            .timeout(Duration.ofSeconds(12))
            .header("User-Agent", "NeriPlayer-Windows/1.0")
            .GET()
            .build()
        val response = runCatching { client.send(request, HttpResponse.BodyHandlers.ofString()) }.getOrNull()
            ?: return null
        if (response.statusCode() !in 200..299 || response.body().isBlank()) return null
        return runCatching {
            if (response.body().trimStart().startsWith("[")) {
                json.decodeFromString<List<Result>>(response.body()).firstOrNull()
            } else {
                json.decodeFromString<Result>(response.body())
            }
        }.getOrNull()
    }

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8)
}

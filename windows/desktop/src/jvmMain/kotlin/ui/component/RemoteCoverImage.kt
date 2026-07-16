package moe.ouom.neriplayer.desktop.ui.component

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import api.youtube.YouTubeProxySelector
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jetbrains.skia.Image as SkiaImage
import java.net.URI
import java.nio.file.Files
import java.nio.file.Paths
import java.util.LinkedHashMap
import java.util.Locale
import java.util.concurrent.TimeUnit

@Composable
fun RemoteCoverImage(
    coverUrl: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.small,
    placeholderSize: Dp = 32.dp
) {
    val normalizedUrl = coverUrl?.trim()?.takeIf { it.isNotEmpty() }
    val bitmap by produceState<ImageBitmap?>(initialValue = null, key1 = normalizedUrl) {
        value = normalizedUrl?.let { url ->
            withContext(Dispatchers.IO) { CoverImageLoader.load(url) }
        }
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Default.MusicNote,
                contentDescription = contentDescription,
                modifier = Modifier.size(placeholderSize),
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }
}

internal object CoverImageLoader {
    private const val MAX_IMAGE_BYTES = 10 * 1024 * 1024
    private const val MAX_CACHE_ENTRIES = 96

    private val client = OkHttpClient.Builder()
        .proxySelector(YouTubeProxySelector())
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
    private val cache = object : LinkedHashMap<String, ImageBitmap>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean =
            size > MAX_CACHE_ENTRIES
    }

    fun load(url: String): ImageBitmap? {
        synchronized(cache) { cache[url]?.let { return it } }
        val bytes = runCatching { readBytes(url) }.getOrNull() ?: return null
        val bitmap = runCatching { SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()
            ?: return null
        synchronized(cache) { cache[url] = bitmap }
        return bitmap
    }

    private fun readBytes(value: String): ByteArray? {
        val uri = runCatching { URI(value) }.getOrNull()
        return when (uri?.scheme?.lowercase()) {
            "http", "https" -> readHttp(uri)
            "file" -> readFile(Paths.get(uri))
            null -> runCatching { readFile(Paths.get(value)) }.getOrNull()
            else -> null
        }
    }

    private fun readHttp(uri: URI): ByteArray? {
        val builder = Request.Builder().url(uri.toString()).get()
        coverImageRequestHeaders(uri).forEach(builder::header)
        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body ?: return null
            val declaredLength = body.contentLength()
            if (declaredLength > MAX_IMAGE_BYTES) return null
            body.byteStream().use { input ->
                val bytes = input.readNBytes(MAX_IMAGE_BYTES + 1)
                return bytes.takeIf { it.size <= MAX_IMAGE_BYTES }
            }
        }
    }

    private fun readFile(path: java.nio.file.Path): ByteArray? {
        if (!Files.isRegularFile(path) || Files.size(path) > MAX_IMAGE_BYTES) return null
        return Files.readAllBytes(path)
    }
}

internal fun coverImageRequestHeaders(uri: URI): Map<String, String> {
    val host = uri.host.orEmpty().lowercase(Locale.ROOT)
    return linkedMapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 NeriPlayer/1.0",
        "Accept" to "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8"
    ).apply {
        if (
            host == "bilibili.com" || host.endsWith(".bilibili.com") ||
            host == "hdslb.com" || host.endsWith(".hdslb.com") ||
            host == "biliimg.com" || host.endsWith(".biliimg.com")
        ) {
            put("Referer", "https://www.bilibili.com/")
        }
    }
}

package api.youtube

import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.Socket
import java.net.SocketAddress
import java.net.URI
import java.util.Locale

class YouTubeProxySelector(
    private val systemSelector: ProxySelector? = ProxySelector.getDefault(),
    private val environment: Map<String, String> = System.getenv(),
    private val localProxyPorts: List<Int> = listOf(7890, 7897, 10809)
) : ProxySelector() {
    @Volatile
    private var cachedLocalProxy: Proxy? = null

    @Volatile
    private var localProbeCompleted = false

    override fun select(uri: URI?): List<Proxy> {
        if (uri == null || !isYouTubeProxyHost(uri.host.orEmpty().lowercase(Locale.ROOT))) {
            return systemSelector?.select(uri).orEmpty().ifEmpty { listOf(Proxy.NO_PROXY) }
        }

        parseConfiguredProxy(uri)?.let { return listOf(it, Proxy.NO_PROXY) }
        systemSelector?.select(uri)
            ?.firstOrNull { it != null && it.type() != Proxy.Type.DIRECT }
            ?.let { return listOf(it, Proxy.NO_PROXY) }
        detectLocalProxy()?.let { return listOf(it, Proxy.NO_PROXY) }
        return listOf(Proxy.NO_PROXY)
    }

    override fun connectFailed(uri: URI?, socketAddress: SocketAddress?, error: IOException?) = Unit

    private fun parseConfiguredProxy(uri: URI): Proxy? {
        val propertyPrefix = if (uri.scheme.equals("https", ignoreCase = true)) "https" else "http"
        val propertyHost = System.getProperty("$propertyPrefix.proxyHost").orEmpty().trim()
        if (propertyHost.isNotBlank()) {
            val propertyPort = System.getProperty("$propertyPrefix.proxyPort")?.toIntOrNull()
                ?: if (propertyPrefix == "https") 443 else 80
            return Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved(propertyHost, propertyPort))
        }

        val raw = sequenceOf(
            environment["${propertyPrefix.uppercase(Locale.ROOT)}_PROXY"],
            environment["${propertyPrefix.lowercase(Locale.ROOT)}_proxy"],
            environment["ALL_PROXY"],
            environment["all_proxy"]
        ).firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()
        if (raw.isBlank()) return null
        val proxyUri = runCatching { URI(if (raw.contains("://")) raw else "http://$raw") }.getOrNull()
            ?: return null
        val host = proxyUri.host.orEmpty().ifBlank { return null }
        val type = if (proxyUri.scheme.startsWith("socks", ignoreCase = true)) Proxy.Type.SOCKS else Proxy.Type.HTTP
        val port = proxyUri.port.takeIf { it > 0 } ?: when (type) {
            Proxy.Type.SOCKS -> 1080
            else -> 8080
        }
        return Proxy(type, InetSocketAddress.createUnresolved(host, port))
    }

    private fun detectLocalProxy(): Proxy? {
        if (localProbeCompleted) return cachedLocalProxy
        synchronized(this) {
            if (localProbeCompleted) return cachedLocalProxy
            cachedLocalProxy = localProxyPorts.firstOrNull(::isLoopbackPortOpen)?.let { port ->
                Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", port))
            }
            localProbeCompleted = true
            return cachedLocalProxy
        }
    }

    private fun isLoopbackPortOpen(port: Int): Boolean = runCatching {
        Socket().use { socket -> socket.connect(InetSocketAddress("127.0.0.1", port), 120) }
        true
    }.getOrDefault(false)
}

private fun isYouTubeProxyHost(host: String): Boolean =
    isTrustedYouTubeHost(host) ||
        host == "ytimg.com" || host.endsWith(".ytimg.com") ||
        host == "ggpht.com" || host.endsWith(".ggpht.com") ||
        host == "googleusercontent.com" || host.endsWith(".googleusercontent.com") ||
        host == "youtubeusercontent.com" || host.endsWith(".youtubeusercontent.com")

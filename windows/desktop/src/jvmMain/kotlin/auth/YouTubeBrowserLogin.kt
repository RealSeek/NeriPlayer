package auth

import api.youtube.YOUTUBE_MUSIC_ORIGIN
import api.youtube.YouTubeAuthBundle
import api.youtube.YouTubeAuthCookie
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.WebSocket
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext

internal class YouTubeBrowserLogin(
    private val browserPathResolver: () -> Path? = ::findGoogleChrome
) {
    suspend fun login(timeoutMillis: Long = LOGIN_TIMEOUT_MILLIS): Result<YouTubeAuthBundle> = try {
        Result.success(withContext(Dispatchers.IO) { loginBlocking(timeoutMillis) })
    } catch (_: TimeoutCancellationException) {
        Result.failure(IllegalStateException("YouTube 登录超时，请重新打开 Chrome 登录"))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Throwable) {
        Result.failure(error)
    }

    private suspend fun loginBlocking(timeoutMillis: Long): YouTubeAuthBundle {
        val browser = browserPathResolver() ?: error("未找到 Google Chrome，请先安装 Chrome 后重试")
        val tempRoot = Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().normalize()
        val profile = Files.createTempDirectory(tempRoot, PROFILE_PREFIX).toAbsolutePath().normalize()
        check(profile.startsWith(tempRoot) && profile.fileName.toString().startsWith(PROFILE_PREFIX)) {
            "YouTube 临时登录目录无效"
        }
        val debugPort = reserveLoopbackPort()
        val process = ProcessBuilder(
            browser.toString(),
            "--user-data-dir=$profile",
            "--remote-debugging-port=$debugPort",
            "--remote-allow-origins=*",
            "--no-first-run",
            "--no-default-browser-check",
            "--new-window",
            LOGIN_URL
        )
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()

        var session: CdpPageSession? = null
        try {
            return withTimeout(timeoutMillis) {
                var targetId = ""
                var bestHeaders = CapturedRequestHeaders()
                while (true) {
                    coroutineContext.ensureActive()
                    val target = withTimeout(CHROME_START_TIMEOUT_MILLIS) { waitForLoginTarget(debugPort) }
                    if (session == null || target.id != targetId || session?.isClosed == true) {
                        session?.close()
                        val replacement = runCatching {
                            CdpPageSession(target.socketUri).also { it.enable() }
                        }.getOrNull()
                        if (replacement == null) {
                            session = null
                            delay(RECONNECT_DELAY_MILLIS)
                            continue
                        }
                        session = replacement
                        targetId = target.id
                    }

                    val currentSession = session ?: continue
                    val snapshotResult = runCatching {
                        val cookies = currentSession.readCookies()
                        val pageState = currentSession.readPageState()
                        Triple(cookies, pageState, currentSession.capturedHeaders())
                    }
                    if (snapshotResult.isFailure) {
                        session?.close()
                        session = null
                        delay(RECONNECT_DELAY_MILLIS)
                        continue
                    }
                    val snapshot = snapshotResult.getOrThrow()
                    bestHeaders = bestHeaders.merge(snapshot.third)
                    val cookies = snapshot.first
                    val pageState = snapshot.second
                    val hasLoginCookies = cookies.any { isLoginCookie(it.name) && it.value.isNotBlank() }
                    val hasLiveSession = pageState.hasLiveSignal() || bestHeaders.authorization.isNotBlank()
                    if (hasLoginCookies && hasLiveSession) {
                        return@withTimeout YouTubeAuthBundle(
                            cookies = cookies,
                            cookieHeader = bestHeaders.cookieHeader,
                            authorization = bestHeaders.authorization,
                            xGoogAuthUser = bestHeaders.xGoogAuthUser.ifBlank { pageState.sessionIndex },
                            origin = bestHeaders.origin.ifBlank { YOUTUBE_MUSIC_ORIGIN },
                            userAgent = bestHeaders.userAgent.ifBlank { pageState.userAgent },
                            sessionIndex = pageState.sessionIndex,
                            delegatedSessionId = pageState.delegatedSessionId,
                            userSessionId = pageState.userSessionId,
                            loggedIn = pageState.loggedIn,
                            savedAt = System.currentTimeMillis()
                        ).sanitized(System.currentTimeMillis())
                    }
                    delay(POLL_INTERVAL_MILLIS)
                }
                error("Chrome 登录轮询意外结束")
            }
        } finally {
            session?.close()
            closeBrowserViaDevTools(debugPort)
            closeBrowser(process)
            repeat(8) { attempt ->
                if (!profile.toFile().exists() || profile.toFile().deleteRecursively()) return@repeat
                if (attempt < 7) delay(250L)
            }
        }
    }

    private suspend fun waitForLoginTarget(debugPort: Int): LoginPageTarget {
        while (true) {
            val target = runCatching {
                val request = HttpRequest.newBuilder(URI("http://127.0.0.1:$debugPort/json/list")).GET().build()
                parseLoginPageTarget(CDP_HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString()).body())
            }.getOrNull()
            if (target != null) return target
            delay(100L)
        }
    }

    private fun closeBrowserViaDevTools(debugPort: Int) {
        val socketUri = runCatching {
            val request = HttpRequest.newBuilder(URI("http://127.0.0.1:$debugPort/json/version")).GET().build()
            val root = CDP_JSON.parseToJsonElement(
                CDP_HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString()).body()
            ) as? JsonObject
            root?.string("webSocketDebuggerUrl")?.let(::URI)
        }.getOrNull() ?: return
        val socket = runCatching {
            CDP_HTTP_CLIENT.newWebSocketBuilder().buildAsync(socketUri, ClosingListener).get(3L, TimeUnit.SECONDS)
        }.getOrNull() ?: return
        runCatching {
            socket.sendText("""{"id":1,"method":"Browser.close"}""", true).get(3L, TimeUnit.SECONDS)
        }
    }

    private fun closeBrowser(process: Process) {
        process.descendants().forEach { child -> runCatching { child.destroy() } }
        runCatching { process.destroy() }
        if (runCatching { process.waitFor(2L, TimeUnit.SECONDS) }.getOrDefault(true)) return
        process.descendants().forEach { child -> runCatching { child.destroyForcibly() } }
        runCatching { process.destroyForcibly() }
    }

    companion object {
        private const val PROFILE_PREFIX = "neriplayer-youtube-login-"
        private const val LOGIN_TIMEOUT_MILLIS = 5 * 60_000L
        private const val CHROME_START_TIMEOUT_MILLIS = 15_000L
        private const val POLL_INTERVAL_MILLIS = 750L
        private const val RECONNECT_DELAY_MILLIS = 250L
        private const val LOGIN_URL =
            "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fmusic.youtube.com%2F"
    }
}

private class CdpPageSession(private val socketUri: URI) : WebSocket.Listener, AutoCloseable {
    private val nextId = AtomicInteger(1)
    private val pending = ConcurrentHashMap<Int, CompletableFuture<JsonObject>>()
    private val requestUrls = ConcurrentHashMap<String, String>()
    private val pendingExtraHeaders = ConcurrentHashMap<String, JsonObject>()
    private val messageBuffer = StringBuilder()
    private val headerLock = Any()
    private var bestHeaders = CapturedRequestHeaders()
    private lateinit var socket: WebSocket
    @Volatile
    var isClosed: Boolean = false
        private set

    init {
        socket = CDP_HTTP_CLIENT.newWebSocketBuilder()
            .buildAsync(socketUri, this)
            .get(10L, TimeUnit.SECONDS)
    }

    fun enable() {
        command("Page.enable")
        command("Network.enable")
        command("Runtime.enable")
    }

    fun readCookies(): List<YouTubeAuthCookie> {
        val result = command(
            "Network.getCookies",
            buildJsonObject {
                put("urls", JsonArray(COOKIE_URLS.map(::JsonPrimitive)))
            }
        )
        return parseDevToolsAuthCookies(result)
    }

    fun readPageState(): ObservedPageState {
        val result = command(
            "Runtime.evaluate",
            buildJsonObject {
                put("expression", RUNTIME_STATE_EXPRESSION)
                put("returnByValue", true)
            }
        )
        val value = (((result["result"] as? JsonObject)?.get("value")) as? JsonObject)
            ?: return ObservedPageState()
        return ObservedPageState(
            loggedIn = value.boolean("loggedIn"),
            sessionIndex = value.string("sessionIndex"),
            delegatedSessionId = value.string("delegatedSessionId"),
            userSessionId = value.string("userSessionId"),
            userAgent = value.string("userAgent")
        )
    }

    fun capturedHeaders(): CapturedRequestHeaders = synchronized(headerLock) { bestHeaders }

    private fun command(method: String, params: JsonObject = JsonObject(emptyMap())): JsonObject {
        check(!isClosed) { "Chrome 登录页面连接已关闭" }
        val id = nextId.getAndIncrement()
        val future = CompletableFuture<JsonObject>()
        pending[id] = future
        val payload = buildJsonObject {
            put("id", id)
            put("method", method)
            if (params.isNotEmpty()) put("params", params)
        }
        try {
            socket.sendText(payload.toString(), true).get(10L, TimeUnit.SECONDS)
            val response = future.get(10L, TimeUnit.SECONDS)
            val protocolError = response["error"] as? JsonObject
            if (protocolError != null) {
                error("Chrome 调试协议失败：${protocolError.string("message").ifBlank { method }}")
            }
            return response["result"] as? JsonObject ?: JsonObject(emptyMap())
        } finally {
            pending.remove(id)
        }
    }

    override fun onOpen(webSocket: WebSocket) {
        webSocket.request(1L)
    }

    override fun onText(webSocket: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
        synchronized(messageBuffer) {
            messageBuffer.append(data)
            if (last) {
                val message = messageBuffer.toString()
                messageBuffer.setLength(0)
                handleMessage(message)
            }
        }
        webSocket.request(1L)
        return null
    }

    private fun handleMessage(message: String) {
        val root = runCatching { CDP_JSON.parseToJsonElement(message) as? JsonObject }
            .getOrNull() ?: return
        val id = root.int("id")
        if (id != null) {
            pending.remove(id)?.complete(root)
            return
        }
        val method = root.string("method")
        val params = root["params"] as? JsonObject ?: return
        when (method) {
            "Network.requestWillBeSent" -> handleRequestWillBeSent(params)
            "Network.requestWillBeSentExtraInfo" -> handleRequestExtraInfo(params)
        }
    }

    private fun handleRequestWillBeSent(params: JsonObject) {
        val requestId = params.string("requestId")
        val request = params["request"] as? JsonObject ?: return
        val url = request.string("url")
        if (requestId.isNotBlank()) requestUrls[requestId] = url
        capture(url, request["headers"] as? JsonObject)
        pendingExtraHeaders.remove(requestId)?.let { capture(url, it) }
    }

    private fun handleRequestExtraInfo(params: JsonObject) {
        val requestId = params.string("requestId")
        val headers = params["headers"] as? JsonObject ?: return
        val url = requestUrls[requestId]
        if (url.isNullOrBlank()) pendingExtraHeaders[requestId] = headers else capture(url, headers)
    }

    private fun capture(url: String, headers: JsonObject?) {
        val uri = runCatching { URI(url) }.getOrNull() ?: return
        val host = uri.host.orEmpty().lowercase()
        if (host != "youtube.com" && !host.endsWith(".youtube.com")) return
        val values = headers?.entries.orEmpty().associate { (name, value) ->
            name.lowercase() to (value as? JsonPrimitive)?.contentOrNull.orEmpty()
        }
        val candidate = CapturedRequestHeaders(
            cookieHeader = values["cookie"].orEmpty(),
            authorization = values["authorization"].orEmpty(),
            xGoogAuthUser = values["x-goog-authuser"].orEmpty(),
            origin = values["origin"].orEmpty(),
            userAgent = values["user-agent"].orEmpty(),
            score = (if (host == "music.youtube.com") 10 else 0) +
                (if (!values["authorization"].isNullOrBlank()) 8 else 0) +
                (if (!values["cookie"].isNullOrBlank()) 4 else 0)
        )
        synchronized(headerLock) {
            if (candidate.score >= bestHeaders.score) bestHeaders = bestHeaders.merge(candidate)
        }
    }

    override fun onClose(webSocket: WebSocket, statusCode: Int, reason: String): CompletionStage<*>? {
        failPending(IllegalStateException("Chrome 登录页面连接已关闭"))
        return null
    }

    override fun onError(webSocket: WebSocket, error: Throwable) {
        failPending(error)
    }

    private fun failPending(error: Throwable) {
        isClosed = true
        pending.values.forEach { it.completeExceptionally(error) }
        pending.clear()
    }

    override fun close() {
        if (isClosed) return
        isClosed = true
        runCatching { socket.sendClose(WebSocket.NORMAL_CLOSURE, "完成").get(2L, TimeUnit.SECONDS) }
        failPending(IllegalStateException("Chrome 登录页面连接已关闭"))
    }

    companion object {
        private val COOKIE_URLS = listOf(
            "https://accounts.google.com/",
            "https://www.google.com/",
            "https://music.youtube.com/",
            "https://www.youtube.com/",
            "https://m.youtube.com/",
            "https://youtube.com/"
        )
        private const val RUNTIME_STATE_EXPRESSION = """
            (() => {
              const cfg = window.ytcfg;
              const get = (key) => cfg && typeof cfg.get === 'function' ? cfg.get(key) : undefined;
              return {
                loggedIn: get('LOGGED_IN') === true,
                sessionIndex: String(get('SESSION_INDEX') ?? ''),
                delegatedSessionId: String(get('DELEGATED_SESSION_ID') ?? ''),
                userSessionId: String(get('USER_SESSION_ID') ?? ''),
                userAgent: navigator.userAgent || ''
              };
            })()
        """
    }
}

internal fun parseDevToolsAuthCookies(result: JsonObject): List<YouTubeAuthCookie> {
    val cookies = result["cookies"] as? JsonArray ?: return emptyList()
    return cookies.mapNotNull { element ->
        val item = element as? JsonObject ?: return@mapNotNull null
        val name = item.string("name")
        val value = item.string("value")
        val domain = item.string("domain")
        if (name.isBlank() || value.isBlank() || !isGoogleOrYouTubeDomain(domain)) return@mapNotNull null
        YouTubeAuthCookie(
            name = name,
            value = value,
            domain = domain,
            path = item.string("path").ifBlank { "/" },
            secure = item.boolean("secure"),
            httpOnly = item.boolean("httpOnly"),
            expiresAtEpochSeconds = item.double("expires").toLong().coerceAtLeast(0L),
            sameSite = item.string("sameSite")
        )
    }
}

internal fun parseLoginPageTarget(payload: String): LoginPageTarget? {
    val targets = runCatching { CDP_JSON.parseToJsonElement(payload) as? JsonArray }
        .getOrNull().orEmpty()
    val pages = targets.mapNotNull { element ->
        val target = element as? JsonObject ?: return@mapNotNull null
        val type = target.string("type")
        val url = target.string("url")
        val id = target.string("id")
        val socket = target.string("webSocketDebuggerUrl")
        if (type != "page" || id.isBlank() || socket.isBlank()) null
        else LoginPageTarget(id, url, URI(socket))
    }
    return pages.firstOrNull { URI(it.url).host.equals("music.youtube.com", ignoreCase = true) }
        ?: pages.firstOrNull { page ->
            val host = runCatching { URI(page.url).host.orEmpty().lowercase() }.getOrDefault("")
            host == "accounts.google.com" || host == "www.youtube.com" || host.endsWith(".youtube.com")
        }
}

internal fun findGoogleChrome(): Path? {
    val candidates = buildList {
        val programFiles = System.getenv("ProgramFiles")
        val programFilesX86 = System.getenv("ProgramFiles(x86)")
        val localAppData = System.getenv("LOCALAPPDATA")
        listOfNotNull(programFiles, programFilesX86).forEach { root ->
            add(Path.of(root, "Google", "Chrome", "Application", "chrome.exe"))
        }
        if (!localAppData.isNullOrBlank()) {
            add(Path.of(localAppData, "Google", "Chrome", "Application", "chrome.exe"))
        }
    }
    return candidates.firstOrNull(Files::isRegularFile)
}

private fun reserveLoopbackPort(): Int =
    ServerSocket(0, 50, InetAddress.getLoopbackAddress()).use { it.localPort }

private val CDP_JSON = Json { ignoreUnknownKeys = true }
private val CDP_HTTP_CLIENT = HttpClient.newHttpClient()

private fun isLoginCookie(name: String): Boolean =
    name in setOf("SAPISID", "APISID", "SSID", "SID", "LOGIN_INFO") ||
        name == "__Secure-1PAPISID" || name == "__Secure-3PAPISID" ||
        name == "__Secure-1PSID" || name == "__Secure-3PSID"

private fun isGoogleOrYouTubeDomain(domain: String): Boolean {
    val normalized = domain.trimStart('.').lowercase()
    return normalized == "google.com" || normalized.endsWith(".google.com") ||
        normalized == "youtube.com" || normalized.endsWith(".youtube.com")
}

internal data class LoginPageTarget(val id: String, val url: String, val socketUri: URI)

private data class ObservedPageState(
    val loggedIn: Boolean = false,
    val sessionIndex: String = "",
    val delegatedSessionId: String = "",
    val userSessionId: String = "",
    val userAgent: String = ""
) {
    fun hasLiveSignal(): Boolean = loggedIn || delegatedSessionId.isNotBlank() || userSessionId.isNotBlank()
}

private data class CapturedRequestHeaders(
    val cookieHeader: String = "",
    val authorization: String = "",
    val xGoogAuthUser: String = "",
    val origin: String = "",
    val userAgent: String = "",
    val score: Int = 0
) {
    fun merge(other: CapturedRequestHeaders): CapturedRequestHeaders = CapturedRequestHeaders(
        cookieHeader = other.cookieHeader.ifBlank { cookieHeader },
        authorization = other.authorization.ifBlank { authorization },
        xGoogAuthUser = other.xGoogAuthUser.ifBlank { xGoogAuthUser },
        origin = other.origin.ifBlank { origin },
        userAgent = other.userAgent.ifBlank { userAgent },
        score = maxOf(score, other.score)
    )
}

private object ClosingListener : WebSocket.Listener {
    override fun onOpen(webSocket: WebSocket) {
        webSocket.request(1L)
    }
}

private fun JsonObject.string(name: String): String =
    (this[name] as? JsonPrimitive)?.contentOrNull.orEmpty()

private fun JsonObject.boolean(name: String): Boolean =
    (this[name] as? JsonPrimitive)?.booleanOrNull ?: false

private fun JsonObject.double(name: String): Double =
    (this[name] as? JsonPrimitive)?.doubleOrNull ?: 0.0

private fun JsonObject.int(name: String): Int? =
    (this[name] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()

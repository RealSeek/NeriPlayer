package listentogether

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.Closeable
import java.util.concurrent.TimeUnit

interface ListenTogetherSocket : Closeable {
    fun send(event: ListenTogetherEvent): Boolean
    fun sendPing(clientTimeMs: Long): Boolean
}

interface ListenTogetherSocketListener {
    fun onOpen()
    fun onMessage(message: ListenTogetherSocketEnvelope)
    fun onClosed(reason: String?)
    fun onFailure(message: String)
}

interface ListenTogetherTransport : Closeable {
    suspend fun createRoom(baseUrl: String, request: ListenTogetherCreateRoomRequest): ListenTogetherRoomResponse
    suspend fun joinRoom(baseUrl: String, roomId: String, request: ListenTogetherJoinRoomRequest): ListenTogetherRoomResponse
    suspend fun getState(baseUrl: String, roomId: String): ListenTogetherStateResponse
    suspend fun sendControl(baseUrl: String, roomId: String, token: String, event: ListenTogetherEvent): ListenTogetherControlResponse
    suspend fun testAvailability(baseUrl: String): Result<Unit>
    fun openSocket(wsUrl: String, listener: ListenTogetherSocketListener): ListenTogetherSocket
}

class OkHttpListenTogetherTransport(
    private val client: OkHttpClient = defaultListenTogetherHttpClient()
) : ListenTogetherTransport {
    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    override suspend fun createRoom(
        baseUrl: String,
        request: ListenTogetherCreateRoomRequest
    ): ListenTogetherRoomResponse = post(
        url = "${resolveListenTogetherBaseUrl(baseUrl)}/api/rooms",
        body = json.encodeToString(request)
    )

    override suspend fun joinRoom(
        baseUrl: String,
        roomId: String,
        request: ListenTogetherJoinRoomRequest
    ): ListenTogetherRoomResponse = post(
        url = "${resolveListenTogetherBaseUrl(baseUrl)}/api/rooms/${normalizeListenTogetherRoomId(roomId)}/join",
        body = json.encodeToString(request)
    )

    override suspend fun getState(baseUrl: String, roomId: String): ListenTogetherStateResponse =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url("${resolveListenTogetherBaseUrl(baseUrl)}/api/rooms/${normalizeListenTogetherRoomId(roomId)}/state")
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                decodeResponse(response)
            }
        }

    override suspend fun sendControl(
        baseUrl: String,
        roomId: String,
        token: String,
        event: ListenTogetherEvent
    ): ListenTogetherControlResponse = post(
        url = "${resolveListenTogetherBaseUrl(baseUrl)}/api/rooms/${normalizeListenTogetherRoomId(roomId)}/control",
        body = json.encodeToString(event),
        bearerToken = token
    )

    override suspend fun testAvailability(baseUrl: String): Result<Unit> = runCatching {
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url("${resolveListenTogetherBaseUrl(baseUrl)}/healthz")
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                check(response.isSuccessful) { "服务器返回 HTTP ${response.code}" }
                val body = response.body?.string().orEmpty()
                check(body.length <= MAX_RESPONSE_CHARS && "neriplayer-listen-together-worker" in body) {
                    "目标地址不是 NeriPlayer 一起听服务"
                }
            }
        }
    }

    override fun openSocket(wsUrl: String, listener: ListenTogetherSocketListener): ListenTogetherSocket {
        val request = Request.Builder().url(wsUrl).build()
        val socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                listener.onOpen()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (text.length > MAX_RESPONSE_CHARS) {
                    webSocket.close(1009, "message too large")
                    listener.onFailure("一起听服务器消息超过 2 MiB 限制")
                    return
                }
                runCatching { json.decodeFromString<ListenTogetherSocketEnvelope>(text) }
                    .onSuccess(listener::onMessage)
                    .onFailure { listener.onFailure("无法解析一起听服务器消息") }
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                onMessage(webSocket, bytes.utf8())
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                listener.onClosed(reason.takeIf { it.isNotBlank() })
            }

            override fun onFailure(webSocket: WebSocket, error: Throwable, response: Response?) {
                listener.onFailure(error.message ?: "WebSocket 连接失败")
            }
        })
        return object : ListenTogetherSocket {
            override fun send(event: ListenTogetherEvent): Boolean =
                socket.send(json.encodeToString(event))

            override fun sendPing(clientTimeMs: Long): Boolean =
                socket.send("{\"type\":\"np_ping\",\"t\":$clientTimeMs}")

            override fun close() {
                socket.close(1000, "client closed")
            }
        }
    }

    override fun close() {
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }

    private suspend inline fun <reified T> post(
        url: String,
        body: String,
        bearerToken: String? = null
    ): T = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .post(body.toRequestBody(JSON_MEDIA_TYPE))
            .apply { if (!bearerToken.isNullOrBlank()) header("Authorization", "Bearer $bearerToken") }
            .build()
        client.newCall(request).execute().use { response -> decodeResponse(response) }
    }

    private inline fun <reified T> decodeResponse(response: Response): T {
        val body = response.body?.string().orEmpty()
        check(body.length <= MAX_RESPONSE_CHARS) { "一起听服务器响应超过 2 MiB 限制" }
        return runCatching { json.decodeFromString<T>(body) }
            .getOrElse {
                throw IllegalStateException("一起听服务器返回了无法识别的响应（HTTP ${response.code}）")
            }
    }

    private companion object {
        const val MAX_RESPONSE_CHARS = 2 * 1024 * 1024
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

private fun defaultListenTogetherHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(30, TimeUnit.SECONDS)
    .writeTimeout(30, TimeUnit.SECONDS)
    .pingInterval(20, TimeUnit.SECONDS)
    .build()

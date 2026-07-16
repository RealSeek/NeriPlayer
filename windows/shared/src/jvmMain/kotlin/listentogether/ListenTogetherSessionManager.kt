package listentogether

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.Closeable
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.min

sealed interface ListenTogetherSessionEvent {
    data class RoomStateUpdated(
        val state: ListenTogetherRoomState,
        val cause: ListenTogetherCause?,
        val expectedPositionMs: Long?
    ) : ListenTogetherSessionEvent

    data class LinkRequested(val message: ListenTogetherSocketEnvelope) : ListenTogetherSessionEvent
    data class Message(val text: String) : ListenTogetherSessionEvent
    data class Error(val text: String) : ListenTogetherSessionEvent
}

class ListenTogetherSessionManager(
    private val transport: ListenTogetherTransport = OkHttpListenTogetherTransport(),
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val reconnectDelay: suspend (Long) -> Unit = { delay(it) }
) : Closeable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val clientInstanceId = UUID.randomUUID().toString()
    private val clientSequence = AtomicLong(0L)
    private val httpControlMutex = Mutex()

    private val _sessionStateFlow = MutableStateFlow(ListenTogetherSessionState())
    val sessionStateFlow: StateFlow<ListenTogetherSessionState> = _sessionStateFlow.asStateFlow()

    private val _roomStateFlow = MutableStateFlow<ListenTogetherRoomState?>(null)
    val roomStateFlow: StateFlow<ListenTogetherRoomState?> = _roomStateFlow.asStateFlow()

    private val _eventFlow = MutableSharedFlow<ListenTogetherSessionEvent>(extraBufferCapacity = 32)
    val eventFlow: SharedFlow<ListenTogetherSessionEvent> = _eventFlow.asSharedFlow()

    private val _serverClockOffsetMsFlow = MutableStateFlow(0L)
    val serverClockOffsetMsFlow: StateFlow<Long> = _serverClockOffsetMsFlow.asStateFlow()

    @Volatile
    private var socket: ListenTogetherSocket? = null
    @Volatile
    private var socketGeneration = 0L
    @Volatile
    private var intentionallyDisconnected = false
    @Volatile
    private var lastSocketMessageAt = 0L

    private var reconnectJob: Job? = null
    private var maintenanceJob: Job? = null
    private var reconnectAttempts = 0
    @Volatile
    private var pendingTrackFinishedEvent: ListenTogetherEvent? = null

    suspend fun createRoom(
        baseUrl: String,
        userUuid: String,
        nickname: String,
        initialSnapshot: ListenTogetherInitialSnapshot
    ): ListenTogetherRoomState {
        val normalizedBaseUrl = resolveListenTogetherBaseUrl(baseUrl)
        val normalizedNickname = sanitizeListenTogetherNickname(nickname)
            ?: throw IllegalArgumentException("昵称只能包含中英文和数字，长度为 1-24 个字符")
        val normalizedUserUuid = userUuid.trim().takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("一起听身份不能为空")
        require(validateListenTogetherUserUuid(normalizedUserUuid)) { "一起听身份格式无效，请重置身份" }
        val response = transport.createRoom(
            normalizedBaseUrl,
            ListenTogetherCreateRoomRequest(normalizedUserUuid, normalizedNickname, initialSnapshot)
        )
        return acceptRoomResponse(normalizedBaseUrl, response)
    }

    suspend fun joinRoom(
        baseUrl: String,
        roomId: String,
        userUuid: String,
        nickname: String
    ): ListenTogetherRoomState {
        val normalizedRoomId = normalizeListenTogetherRoomId(roomId)
        require(validateListenTogetherRoomId(normalizedRoomId)) { "房间号必须为 6 位字母或数字" }
        val normalizedBaseUrl = resolveListenTogetherBaseUrl(baseUrl)
        val normalizedNickname = sanitizeListenTogetherNickname(nickname)
            ?: throw IllegalArgumentException("昵称只能包含中英文和数字，长度为 1-24 个字符")
        val normalizedUserUuid = userUuid.trim().takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("一起听身份不能为空")
        require(validateListenTogetherUserUuid(normalizedUserUuid)) { "一起听身份格式无效，请重置身份" }
        val response = transport.joinRoom(
            normalizedBaseUrl,
            normalizedRoomId,
            ListenTogetherJoinRoomRequest(normalizedUserUuid, normalizedNickname)
        )
        return acceptRoomResponse(normalizedBaseUrl, response)
    }

    suspend fun refreshRoomState(): ListenTogetherRoomState {
        val session = _sessionStateFlow.value
        val baseUrl = session.baseUrl ?: error("尚未加入一起听房间")
        val roomId = session.roomId ?: error("尚未加入一起听房间")
        val startedAt = nowMillis()
        val response = transport.getState(baseUrl, roomId)
        val receivedAt = nowMillis()
        if (!response.ok || response.state == null) {
            throw IllegalStateException(localizedListenTogetherError(response.error))
        }
        response.serverNowMs?.let { updateClockOffset(it - ((startedAt + receivedAt) / 2L)) }
        acceptRoomState(response.state, null, response.expectedPositionMs)
        return response.state
    }

    suspend fun testServerAvailability(baseUrl: String): Result<Unit> =
        transport.testAvailability(resolveListenTogetherBaseUrl(baseUrl))

    fun connectWebSocket() {
        val session = _sessionStateFlow.value
        val wsUrl = session.wsUrl ?: return publishError("缺少一起听 WebSocket 地址")
        intentionallyDisconnected = false
        reconnectJob?.cancel()
        openSocket(wsUrl)
    }

    fun disconnectWebSocket() {
        intentionallyDisconnected = true
        reconnectJob?.cancel()
        stopMaintenance()
        socketGeneration += 1L
        socket?.close()
        socket = null
        _sessionStateFlow.value = _sessionStateFlow.value.copy(
            connectionState = ListenTogetherConnectionState.DISCONNECTED
        )
    }

    fun leaveRoom() {
        disconnectWebSocket()
        _roomStateFlow.value = null
        _sessionStateFlow.value = ListenTogetherSessionState()
        reconnectAttempts = 0
        _serverClockOffsetMsFlow.value = 0L
    }

    fun sendPing(): Boolean = socket?.sendPing(nowMillis()) == true

    fun sendEvent(event: ListenTogetherEvent): Boolean {
        val session = _sessionStateFlow.value
        if (session.roomId == null || session.token == null || session.baseUrl == null) return false
        val prepared = prepareEvent(event)
        if (prepared.type == ListenTogetherEventTypes.TRACK_FINISHED) {
            pendingTrackFinishedEvent = prepared
        }
        if (socket?.send(prepared) == true) return true
        scope.launch { sendEventOverHttp(session, prepared) }
        return true
    }

    fun updateRoomSettings(settings: ListenTogetherRoomSettings): Boolean = sendEvent(
        ListenTogetherEvent(
            type = ListenTogetherEventTypes.UPDATE_SETTINGS,
            roomSettings = settings
        )
    )

    fun expectedPositionMs(state: ListenTogetherRoomState? = _roomStateFlow.value): Long {
        val roomState = state ?: return 0L
        return roomState.playback.expectedPositionMs(nowMillis(), _serverClockOffsetMsFlow.value)
    }

    fun isController(): Boolean {
        val session = _sessionStateFlow.value
        return resolveListenTogetherRole(session.userUuid, _roomStateFlow.value, session.role) == "controller"
    }

    fun reportLocalError(message: String) {
        publishError(message)
    }

    override fun close() {
        leaveRoom()
        scope.cancel()
        transport.close()
    }

    private fun acceptRoomResponse(baseUrl: String, response: ListenTogetherRoomResponse): ListenTogetherRoomState {
        if (!response.ok || response.state == null) {
            throw IllegalStateException(localizedListenTogetherError(response.error))
        }
        val roomId = response.roomId ?: response.state.roomId
        val token = response.token ?: throw IllegalStateException("服务器未返回房间令牌")
        val wsUrl = response.wsUrl ?: buildListenTogetherWebSocketUrl(baseUrl, roomId, token)
        _sessionStateFlow.value = ListenTogetherSessionState(
            baseUrl = baseUrl,
            roomId = roomId,
            userUuid = response.userUuid ?: response.userId,
            nickname = response.nickname,
            role = response.role,
            token = token,
            wsUrl = wsUrl,
            connectionState = ListenTogetherConnectionState.DISCONNECTED,
            expectedPositionMs = response.state.playback.basePositionMs,
            roomNotice = roomNotice(response.state)
        )
        _roomStateFlow.value = response.state
        reconnectAttempts = 0
        return response.state
    }

    private fun openSocket(wsUrl: String) {
        socketGeneration += 1L
        val generation = socketGeneration
        socket?.close()
        socket = null
        _sessionStateFlow.value = _sessionStateFlow.value.copy(
            connectionState = ListenTogetherConnectionState.CONNECTING,
            lastError = null
        )
        socket = transport.openSocket(wsUrl, object : ListenTogetherSocketListener {
            override fun onOpen() {
                scope.launch {
                    if (generation != socketGeneration) return@launch
                    reconnectAttempts = 0
                    lastSocketMessageAt = nowMillis()
                    _sessionStateFlow.value = _sessionStateFlow.value.copy(
                        connectionState = ListenTogetherConnectionState.CONNECTED,
                        lastError = null
                    )
                    startMaintenance(generation)
                }
            }

            override fun onMessage(message: ListenTogetherSocketEnvelope) {
                scope.launch {
                    if (generation != socketGeneration) return@launch
                    lastSocketMessageAt = nowMillis()
                    handleSocketMessage(message)
                }
            }

            override fun onClosed(reason: String?) {
                scope.launch { handleSocketFailure(generation, reason ?: "连接已关闭") }
            }

            override fun onFailure(message: String) {
                scope.launch { handleSocketFailure(generation, message) }
            }
        })
    }

    private fun handleSocketMessage(message: ListenTogetherSocketEnvelope) {
        message.nowMs?.let { serverNow ->
            val estimatedOffset = if (message.type == "np_pong" && message.t != null) {
                serverNow - ((message.t + nowMillis()) / 2L)
            } else {
                serverNow - nowMillis()
            }
            updateClockOffset(estimatedOffset)
        }
        when (message.type) {
            "welcome", "room_state_updated", "room_suspended", "room_resumed" -> {
                if (message.causedBy?.type == ListenTogetherEventTypes.TRACK_FINISHED) {
                    pendingTrackFinishedEvent = null
                }
                message.state?.let { acceptRoomState(it, message.causedBy, message.expectedPositionMs) }
            }

            "room_closed" -> {
                message.state?.let { acceptRoomState(it, message.causedBy, message.expectedPositionMs) }
                publishError(localizedListenTogetherError(message.message ?: message.state?.closedReason ?: "room closed"))
                disconnectWebSocket()
            }

            "link_requested" -> _eventFlow.tryEmit(ListenTogetherSessionEvent.LinkRequested(message))
            "control_result" -> {
                if (message.ok == false || message.result?.ok == false) {
                    val error = message.message ?: message.result?.error
                    if (!trySendLegacyTrackFinishedFallback(error)) {
                        publishError(localizedListenTogetherError(error))
                    }
                } else if (message.result?.applied?.causedBy?.type == ListenTogetherEventTypes.TRACK_FINISHED) {
                    pendingTrackFinishedEvent = null
                }
            }

            "error" -> publishError(localizedListenTogetherError(message.message))
        }
    }

    private fun acceptRoomState(
        state: ListenTogetherRoomState,
        cause: ListenTogetherCause?,
        expectedPositionMs: Long?
    ) {
        val current = _roomStateFlow.value
        if (current != null && (current.roomId != state.roomId || state.version < current.version)) return
        _roomStateFlow.value = state
        val role = resolveListenTogetherRole(_sessionStateFlow.value.userUuid, state, _sessionStateFlow.value.role)
        _sessionStateFlow.value = _sessionStateFlow.value.copy(
            role = role,
            expectedPositionMs = expectedPositionMs ?: this.expectedPositionMs(state),
            roomNotice = roomNotice(state),
            lastError = null
        )
        _eventFlow.tryEmit(ListenTogetherSessionEvent.RoomStateUpdated(state, cause, expectedPositionMs))
    }

    private fun trySendLegacyTrackFinishedFallback(error: String?): Boolean {
        val pending = pendingTrackFinishedEvent ?: return false
        val normalizedError = error.orEmpty().lowercase()
        if ("unsupported" !in normalizedError && "unknown" !in normalizedError) return false
        val state = _roomStateFlow.value ?: return false
        val nextIndex = pending.nextIndex?.takeIf { it in state.queue.indices } ?: return false
        pendingTrackFinishedEvent = null
        return sendEvent(
            ListenTogetherEvent(
                type = ListenTogetherEventTypes.SET_TRACK,
                currentIndex = nextIndex,
                track = state.queue[nextIndex],
                positionMs = 0L,
                shouldPlay = pending.shouldPlay ?: true
            )
        )
    }

    private suspend fun sendEventOverHttp(session: ListenTogetherSessionState, event: ListenTogetherEvent) {
        val baseUrl = session.baseUrl ?: return
        val roomId = session.roomId ?: return
        val token = session.token ?: return
        httpControlMutex.withLock {
            var lastError: String? = null
            repeat(3) { attempt ->
                val response = runCatching { transport.sendControl(baseUrl, roomId, token, event) }
                    .onFailure { lastError = it.message ?: "一起听控制请求失败" }
                    .getOrNull()
                if (response != null) {
                    if (!response.ok) {
                        lastError = localizedListenTogetherError(response.error)
                    } else {
                        response.applied?.state?.let {
                            acceptRoomState(it, response.applied.causedBy, response.applied.expectedPositionMs)
                        }
                        return@withLock
                    }
                }
                if (attempt < 2) delay(500L shl attempt)
            }
            publishError(lastError ?: "一起听控制请求失败")
        }
    }

    private fun prepareEvent(event: ListenTogetherEvent): ListenTogetherEvent = event.copy(
        eventId = event.eventId ?: "evt-${nowMillis()}-${UUID.randomUUID()}",
        clientTimeMs = event.clientTimeMs ?: nowMillis(),
        clientInstanceId = event.clientInstanceId ?: clientInstanceId,
        clientSequence = event.clientSequence ?: clientSequence.incrementAndGet()
    )

    private fun handleSocketFailure(generation: Long, message: String) {
        if (generation != socketGeneration || intentionallyDisconnected) return
        stopMaintenance()
        socket = null
        _sessionStateFlow.value = _sessionStateFlow.value.copy(
            connectionState = ListenTogetherConnectionState.DISCONNECTED,
            lastError = message
        )
        scheduleReconnect()
    }

    private fun scheduleReconnect() {
        if (intentionallyDisconnected || _sessionStateFlow.value.roomId == null) return
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            while (isActive && !intentionallyDisconnected && _sessionStateFlow.value.roomId != null) {
                reconnectAttempts += 1
                val delayMs = min(30_000L, 1_000L shl (reconnectAttempts - 1).coerceAtMost(5))
                reconnectDelay(delayMs)
                if (intentionallyDisconnected) return@launch
                if (reconnectAttempts >= 3 && !recoverMembership()) continue
                val wsUrl = _sessionStateFlow.value.wsUrl ?: continue
                openSocket(wsUrl)
                return@launch
            }
        }
    }

    private suspend fun recoverMembership(): Boolean {
        val session = _sessionStateFlow.value
        val baseUrl = session.baseUrl ?: return false
        val roomId = session.roomId ?: return false
        val userUuid = session.userUuid ?: return false
        val nickname = session.nickname ?: return false
        return runCatching {
            val response = transport.joinRoom(
                baseUrl,
                roomId,
                ListenTogetherJoinRoomRequest(userUuid, nickname)
            )
            acceptRoomResponse(baseUrl, response)
            true
        }.getOrElse {
            publishError("无法恢复一起听房间身份：${it.message.orEmpty()}")
            false
        }
    }

    private fun startMaintenance(generation: Long) {
        stopMaintenance()
        maintenanceJob = scope.launch {
            while (isActive && generation == socketGeneration) {
                delay(10_000L)
                socket?.sendPing(nowMillis())
                if (nowMillis() - lastSocketMessageAt > 30_000L) {
                    val refreshed = runCatching { refreshRoomState() }
                        .onFailure { publishError("房间状态刷新失败：${it.message.orEmpty()}") }
                        .isSuccess
                    if (!refreshed || nowMillis() - lastSocketMessageAt > 45_000L) {
                        handleSocketFailure(generation, "一起听 WebSocket 长时间无响应，正在重连")
                        return@launch
                    }
                }
            }
        }
    }

    private fun stopMaintenance() {
        maintenanceJob?.cancel()
        maintenanceJob = null
    }

    private fun updateClockOffset(candidate: Long) {
        if (abs(candidate) > 24 * 60 * 60 * 1_000L) return
        val current = _serverClockOffsetMsFlow.value
        _serverClockOffsetMsFlow.value = if (current == 0L) candidate else (current * 3L + candidate) / 4L
    }

    private fun roomNotice(state: ListenTogetherRoomState): String? = when (state.roomStatus) {
        ListenTogetherRoomStatuses.CONTROLLER_OFFLINE -> "房主已离线，房间将在宽限期结束后关闭"
        ListenTogetherRoomStatuses.CLOSED -> localizedListenTogetherError(state.closedReason ?: "room closed")
        else -> null
    }

    private fun publishError(message: String) {
        _sessionStateFlow.value = _sessionStateFlow.value.copy(lastError = message)
        _eventFlow.tryEmit(ListenTogetherSessionEvent.Error(message))
    }
}

fun localizedListenTogetherError(error: String?): String = when (error?.trim()?.lowercase()) {
    null, "" -> "一起听请求失败"
    "room not found", "room_not_found", "not found in do" -> "房间不存在或已经关闭"
    "room closed" -> "房间已经关闭"
    "unauthorized" -> "房间身份已失效，请重新加入"
    "controller offline" -> "房主已离线，暂时不能控制播放"
    "member control disabled" -> "房主未允许听众控制播放"
    "only controller can control playback" -> "只有房主可以控制播放"
    "only controller can update settings" -> "只有房主可以修改房间设置"
    "audio link sharing disabled" -> "房间未启用音频直链共享"
    "link request throttled" -> "请求音频直链过于频繁"
    "session_not_found" -> "房间连接已失效，正在尝试恢复"
    else -> error ?: "一起听请求失败"
}

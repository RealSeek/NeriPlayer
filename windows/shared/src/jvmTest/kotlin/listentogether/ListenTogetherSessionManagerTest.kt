package listentogether

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ListenTogetherSessionManagerTest {
    @Test
    fun `创建房间后连接并接收版本化状态`() = runBlocking {
        val transport = FakeTransport()
        val manager = ListenTogetherSessionManager(transport, nowMillis = { 2_000L })
        try {
            manager.createRoom(
                DEFAULT_LISTEN_TOGETHER_BASE_URL,
                USER_ONE,
                "User1",
                ListenTogetherInitialSnapshot(queue = listOf(track()))
            )
            manager.connectWebSocket()
            transport.listener?.onOpen()
            transport.listener?.onMessage(
                ListenTogetherSocketEnvelope(
                    type = "room_state_updated",
                    state = roomState(version = 2L),
                    expectedPositionMs = 1_250L,
                    nowMs = 2_100L,
                    causedBy = ListenTogetherCause(userUuid = USER_TWO, type = "PLAY")
                )
            )
            delay(50L)

            assertEquals(ListenTogetherConnectionState.CONNECTED, manager.sessionStateFlow.value.connectionState)
            assertEquals(2L, manager.roomStateFlow.value?.version)
            assertEquals(1_250L, manager.sessionStateFlow.value.expectedPositionMs)
            assertTrue(manager.serverClockOffsetMsFlow.value > 0L)
        } finally {
            manager.close()
        }
    }

    @Test
    fun `发送事件会补齐幂等与客户端顺序字段`() = runBlocking {
        val transport = FakeTransport()
        val manager = ListenTogetherSessionManager(transport)
        try {
            manager.createRoom(
                DEFAULT_LISTEN_TOGETHER_BASE_URL,
                USER_ONE,
                "User1",
                ListenTogetherInitialSnapshot(queue = listOf(track()))
            )
            manager.connectWebSocket()
            transport.listener?.onOpen()
            delay(20L)

            assertTrue(manager.sendEvent(ListenTogetherEvent(type = ListenTogetherEventTypes.PLAY)))
            val sent = assertNotNull(transport.sentEvents.singleOrNull())
            assertNotNull(sent.eventId)
            assertNotNull(sent.clientInstanceId)
            assertEquals(1L, sent.clientSequence)
        } finally {
            manager.close()
        }
    }

    @Test
    fun `身份恢复暂时失败后仍会继续自动重连`() = runBlocking {
        val transport = FakeTransport().apply { joinFailuresRemaining = 1 }
        val manager = ListenTogetherSessionManager(transport, reconnectDelay = {})
        try {
            manager.createRoom(
                DEFAULT_LISTEN_TOGETHER_BASE_URL,
                USER_ONE,
                "User1",
                ListenTogetherInitialSnapshot(queue = listOf(track()))
            )
            manager.connectWebSocket()

            repeat(3) {
                val listener = waitFor { transport.listeners.getOrNull(it) }
                listener.onFailure("测试断线")
                waitUntil { transport.openSocketCount >= it + 2 }
            }

            waitUntil { transport.joinCalls >= 2 }
            assertEquals(2, transport.joinCalls)
            assertEquals(4, transport.openSocketCount)
            assertEquals(ListenTogetherConnectionState.CONNECTING, manager.sessionStateFlow.value.connectionState)
        } finally {
            manager.close()
        }
    }

    @Test
    fun `WebSocket 发送失败后 HTTP 控制最多重试三次`() = runBlocking {
        val transport = FakeTransport().apply {
            socketSendSucceeds = false
            controlFailuresRemaining = 2
        }
        val manager = ListenTogetherSessionManager(transport)
        try {
            manager.createRoom(
                DEFAULT_LISTEN_TOGETHER_BASE_URL,
                USER_ONE,
                "User1",
                ListenTogetherInitialSnapshot(queue = listOf(track()))
            )
            manager.connectWebSocket()
            transport.listener?.onOpen()

            assertTrue(manager.sendEvent(ListenTogetherEvent(type = ListenTogetherEventTypes.PLAY)))
            waitUntil { transport.sendControlCalls == 3 }
            assertEquals(3, transport.sendControlCalls)
            assertEquals(null, manager.sessionStateFlow.value.lastError)
        } finally {
            manager.close()
        }
    }

    @Test
    fun `旧服务端拒绝曲终事件时自动降级为设置曲目`() = runBlocking {
        val transport = FakeTransport()
        val manager = ListenTogetherSessionManager(transport)
        try {
            manager.createRoom(
                DEFAULT_LISTEN_TOGETHER_BASE_URL,
                USER_ONE,
                "User1",
                ListenTogetherInitialSnapshot(queue = listOf(track()))
            )
            manager.connectWebSocket()
            transport.listener?.onOpen()
            manager.sendEvent(
                ListenTogetherEvent(
                    type = ListenTogetherEventTypes.TRACK_FINISHED,
                    nextIndex = 0,
                    shouldPlay = true,
                    finishedTrackStableKey = track().stableKey
                )
            )
            transport.listener?.onMessage(
                ListenTogetherSocketEnvelope(
                    type = "control_result",
                    ok = false,
                    message = "unsupported event type"
                )
            )

            waitUntil { transport.sentEvents.size >= 2 }
            assertEquals(ListenTogetherEventTypes.SET_TRACK, transport.sentEvents.last().type)
            assertEquals(0, transport.sentEvents.last().currentIndex)
        } finally {
            manager.close()
        }
    }

    private suspend fun <T> waitFor(value: () -> T?): T {
        repeat(100) {
            value()?.let { return it }
            delay(10L)
        }
        error("等待异步状态超时")
    }

    private suspend fun waitUntil(condition: () -> Boolean) {
        repeat(300) {
            if (condition()) return
            delay(10L)
        }
        error("等待异步状态超时")
    }

    private class FakeTransport : ListenTogetherTransport {
        @Volatile
        var listener: ListenTogetherSocketListener? = null
        val listeners = CopyOnWriteArrayList<ListenTogetherSocketListener>()
        @Volatile
        var openSocketCount = 0
        @Volatile
        var joinCalls = 0
        @Volatile
        var joinFailuresRemaining = 0
        @Volatile
        var sendControlCalls = 0
        @Volatile
        var controlFailuresRemaining = 0
        @Volatile
        var socketSendSucceeds = true
        val sentEvents = CopyOnWriteArrayList<ListenTogetherEvent>()

        override suspend fun createRoom(
            baseUrl: String,
            request: ListenTogetherCreateRoomRequest
        ) = roomResponse("controller", request.userUuid, request.nickname)

        override suspend fun joinRoom(
            baseUrl: String,
            roomId: String,
            request: ListenTogetherJoinRoomRequest
        ): ListenTogetherRoomResponse {
            joinCalls += 1
            if (joinFailuresRemaining > 0) {
                joinFailuresRemaining -= 1
                error("测试恢复失败")
            }
            return roomResponse("listener", request.userUuid, request.nickname)
        }

        override suspend fun getState(baseUrl: String, roomId: String) =
            ListenTogetherStateResponse(true, roomState(2L), expectedPositionMs = 1_000L, serverNowMs = 2_000L)

        override suspend fun sendControl(
            baseUrl: String,
            roomId: String,
            token: String,
            event: ListenTogetherEvent
        ): ListenTogetherControlResponse {
            sendControlCalls += 1
            if (controlFailuresRemaining > 0) {
                controlFailuresRemaining -= 1
                error("测试控制请求失败")
            }
            return ListenTogetherControlResponse(true)
        }

        override suspend fun testAvailability(baseUrl: String) = Result.success(Unit)

        override fun openSocket(wsUrl: String, listener: ListenTogetherSocketListener): ListenTogetherSocket {
            openSocketCount += 1
            this.listener = listener
            listeners += listener
            return object : ListenTogetherSocket {
                override fun send(event: ListenTogetherEvent): Boolean {
                    if (socketSendSucceeds) sentEvents += event
                    return socketSendSucceeds
                }

                override fun sendPing(clientTimeMs: Long) = true
                override fun close() = Unit
            }
        }

        override fun close() = Unit
    }

    private companion object {
        const val USER_ONE = "123e4567-e89b-42d3-a456-426614174000"
        const val USER_TWO = "123e4567-e89b-42d3-b456-426614174001"

        fun track() = ListenTogetherTrack("youtube:1", "youtubeMusic", "1", name = "歌", artist = "人")

        fun roomState(version: Long) = ListenTogetherRoomState(
            roomId = "AB23CD",
            version = version,
            controllerUserUuid = USER_ONE,
            queue = listOf(track()),
            track = track(),
            playback = ListenTogetherPlaybackState(baseTimestampMs = 1_000L)
        )

        fun roomResponse(role: String, userUuid: String, nickname: String) = ListenTogetherRoomResponse(
            ok = true,
            roomId = "AB23CD",
            userUuid = userUuid,
            nickname = nickname,
            role = role,
            token = "token",
            state = roomState(1L),
            wsUrl = "wss://example.test/ws"
        )
    }
}

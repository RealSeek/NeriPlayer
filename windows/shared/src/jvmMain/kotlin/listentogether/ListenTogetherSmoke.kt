package listentogether

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.UUID

fun main() = runBlocking {
    val controller = ListenTogetherSessionManager()
    val listener = ListenTogetherSessionManager()
    try {
        val track = ListenTogetherTrack(
            stableKey = "youtube:dQw4w9WgXcQ",
            channelId = "youtubeMusic",
            audioId = "dQw4w9WgXcQ",
            streamUrl = "https://example.test/audio",
            name = "NeriPlayer 一起听冒烟",
            artist = "NeriPlayer",
            durationMs = 180_000L
        )
        val created = controller.createRoom(
            baseUrl = DEFAULT_LISTEN_TOGETHER_BASE_URL,
            userUuid = UUID.randomUUID().toString(),
            nickname = "NeriSmokeHost",
            initialSnapshot = ListenTogetherInitialSnapshot(
                queue = listOf(track),
                track = track,
                isPlaying = true,
                settings = ListenTogetherRoomSettings(allowMemberControl = true)
            )
        )
        controller.connectWebSocket()
        withTimeout(15_000L) {
            controller.sessionStateFlow.first { it.connectionState == ListenTogetherConnectionState.CONNECTED }
        }

        listener.joinRoom(
            baseUrl = DEFAULT_LISTEN_TOGETHER_BASE_URL,
            roomId = created.roomId,
            userUuid = UUID.randomUUID().toString(),
            nickname = "NeriSmokeListener"
        )
        listener.connectWebSocket()
        withTimeout(15_000L) {
            listener.sessionStateFlow.first { it.connectionState == ListenTogetherConnectionState.CONNECTED }
        }

        val linkRequest = async {
            withTimeout(15_000L) {
                controller.eventFlow.first { it is ListenTogetherSessionEvent.LinkRequested }
                    as ListenTogetherSessionEvent.LinkRequested
            }
        }
        check(
            listener.sendEvent(
                ListenTogetherEvent(
                    type = ListenTogetherEventTypes.REQUEST_LINK,
                    currentIndex = 0,
                    track = track.copy(streamUrl = null),
                    requestTrackStableKey = track.stableKey
                )
            )
        )
        val requestedStableKey = linkRequest.await().message.requestTrackStableKey
        check(requestedStableKey == track.stableKey) { "房主未收到直链请求" }
        val linkVersion = listener.roomStateFlow.value?.version ?: 0L
        check(
            controller.sendEvent(
                ListenTogetherEvent(
                    type = ListenTogetherEventTypes.LINK_READY,
                    currentIndex = 0,
                    track = track,
                    queue = listOf(track),
                    positionMs = 500L,
                    state = "playing",
                    requestTrackStableKey = track.stableKey
                )
            )
        )
        withTimeout(15_000L) {
            listener.roomStateFlow.first { state ->
                state != null && state.version > linkVersion && state.track?.streamUrl == track.streamUrl
            }
        }

        val beforeVersion = listener.roomStateFlow.value?.version ?: 0L
        check(
            listener.sendEvent(
                ListenTogetherEvent(
                    type = ListenTogetherEventTypes.REQUEST_PAUSE,
                    positionMs = 1_000L,
                    currentIndex = 0,
                    track = track,
                    queue = listOf(track),
                    state = "paused",
                    shouldPlay = false,
                    requestTrackStableKey = track.stableKey
                )
            )
        )
        val paused = withTimeout(15_000L) {
            listener.roomStateFlow.first { state ->
                state != null && state.version > beforeVersion && state.playback.state == "paused"
            }
        }
        check(paused?.members?.size == 2) { "成员状态未同步" }
        println("LISTEN_TOGETHER_SMOKE_OK room=${created.roomId} version=${paused.version} members=${paused.members.size}")
    } finally {
        listener.close()
        controller.close()
    }
}

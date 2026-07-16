package listentogether

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

const val DEFAULT_LISTEN_TOGETHER_BASE_URL = "https://neriplayer.hancat.work"
const val LISTEN_TOGETHER_MAX_QUEUE_SIZE = 2_000

@Serializable
data class ListenTogetherTrack(
    val stableKey: String,
    val channelId: String,
    val audioId: String,
    val subAudioId: String? = null,
    val playlistContextId: String? = null,
    val mediaUri: String? = null,
    val streamUrl: String? = null,
    val name: String,
    val artist: String,
    val album: String? = null,
    val durationMs: Long = 0L,
    val coverUrl: String? = null
)

@Serializable
data class ListenTogetherRoomSettings(
    val allowMemberControl: Boolean = true,
    val autoPauseOnMemberChange: Boolean = true,
    val shareAudioLinks: Boolean = true
)

@Serializable
data class ListenTogetherMember(
    val userUuid: String = "",
    val nickname: String = "",
    val userId: String? = null,
    val role: String = "listener",
    val joinedAt: Long = 0L
)

@Serializable
data class ListenTogetherPlaybackState(
    val state: String = "paused",
    val basePositionMs: Long = 0L,
    val baseTimestampMs: Long = 0L,
    val playbackRate: Double = 1.0,
    val repeatMode: Int? = null,
    val shuffleEnabled: Boolean? = null
)

@Serializable
data class ListenTogetherRoomState(
    val roomId: String,
    val version: Long,
    val schemaVersion: Int = 1,
    val controllerUserUuid: String? = null,
    val controllerUserId: String? = null,
    val controllerHeartbeatAt: Long? = null,
    val settings: ListenTogetherRoomSettings = ListenTogetherRoomSettings(),
    val members: List<ListenTogetherMember> = emptyList(),
    val queue: List<ListenTogetherTrack> = emptyList(),
    val currentIndex: Int = 0,
    val track: ListenTogetherTrack? = null,
    val playback: ListenTogetherPlaybackState = ListenTogetherPlaybackState(),
    val controllerOfflineSince: Long? = null,
    val roomStatus: String = ListenTogetherRoomStatuses.ACTIVE,
    val closedReason: String? = null,
    val updatedAt: Long = 0L
)

object ListenTogetherRoomStatuses {
    const val ACTIVE = "active"
    const val CONTROLLER_OFFLINE = "controller_offline"
    const val CLOSED = "closed"
}

@Serializable
data class ListenTogetherInitialSnapshot(
    val queue: List<ListenTogetherTrack> = emptyList(),
    val currentIndex: Int = 0,
    val track: ListenTogetherTrack? = null,
    val settings: ListenTogetherRoomSettings = ListenTogetherRoomSettings(),
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val repeatMode: Int = 0,
    val shuffleEnabled: Boolean = false
)

@Serializable
data class ListenTogetherCreateRoomRequest(
    val userUuid: String,
    val nickname: String,
    val initialSnapshot: ListenTogetherInitialSnapshot
)

@Serializable
data class ListenTogetherJoinRoomRequest(
    val userUuid: String,
    val nickname: String
)

@Serializable
data class ListenTogetherRoomResponse(
    val ok: Boolean,
    val roomId: String? = null,
    val userUuid: String? = null,
    val userId: String? = null,
    val nickname: String? = null,
    val role: String? = null,
    val autoPauseOnJoin: Boolean = false,
    val token: String? = null,
    val state: ListenTogetherRoomState? = null,
    val wsUrl: String? = null,
    val error: String? = null
)

@Serializable
data class ListenTogetherStateResponse(
    val ok: Boolean,
    val state: ListenTogetherRoomState? = null,
    val expectedPositionMs: Long? = null,
    val serverNowMs: Long? = null,
    val autoPauseOnJoin: Boolean = false,
    val error: String? = null
)

@Serializable
data class ListenTogetherCause(
    val userUuid: String? = null,
    val userId: String? = null,
    val nickname: String? = null,
    val eventId: String? = null,
    val type: String? = null
)

@Serializable
data class ListenTogetherAppliedEvent(
    val type: String,
    val roomId: String? = null,
    val version: Long? = null,
    val state: ListenTogetherRoomState? = null,
    val expectedPositionMs: Long? = null,
    val nowMs: Long? = null,
    val causedBy: ListenTogetherCause? = null
)

@Serializable
data class ListenTogetherControlResponse(
    val ok: Boolean,
    val applied: ListenTogetherAppliedEvent? = null,
    val error: String? = null
)

@Serializable
data class ListenTogetherEvent(
    val type: String,
    val eventId: String? = null,
    val clientTimeMs: Long? = null,
    val clientInstanceId: String? = null,
    val clientSequence: Long? = null,
    val positionMs: Long? = null,
    val currentIndex: Int? = null,
    val nextIndex: Int? = null,
    val track: ListenTogetherTrack? = null,
    val queue: List<ListenTogetherTrack>? = null,
    val roomSettings: ListenTogetherRoomSettings? = null,
    val shouldPlay: Boolean? = null,
    val state: String? = null,
    val repeatMode: Int? = null,
    val shuffleEnabled: Boolean? = null,
    val requestTrackStableKey: String? = null,
    val finishedTrackStableKey: String? = null
)

@Serializable
data class ListenTogetherSocketEnvelope(
    val type: String,
    val sessionId: String? = null,
    val userUuid: String? = null,
    val userId: String? = null,
    val nickname: String? = null,
    val role: String? = null,
    val autoPauseOnJoin: Boolean = false,
    val state: ListenTogetherRoomState? = null,
    val expectedPositionMs: Long? = null,
    val nowMs: Long? = null,
    val t: Long? = null,
    val ok: Boolean? = null,
    val result: ListenTogetherControlResponse? = null,
    val message: String? = null,
    val roomId: String? = null,
    val version: Long? = null,
    val causedBy: ListenTogetherCause? = null,
    val track: ListenTogetherTrack? = null,
    val queue: List<ListenTogetherTrack>? = null,
    val positionMs: Long? = null,
    val currentIndex: Int? = null,
    val requestTrackStableKey: String? = null,
    val shouldPlay: Boolean? = null,
    val stateName: String? = null,
    val repeatMode: Int? = null,
    val shuffleEnabled: Boolean? = null,
    val clientTimeMs: Long? = null,
    val clientInstanceId: String? = null,
    val clientSequence: Long? = null,
    val requestSequence: Long? = null
)

@Serializable
enum class ListenTogetherConnectionState {
    @SerialName("disconnected")
    DISCONNECTED,

    @SerialName("connecting")
    CONNECTING,

    @SerialName("connected")
    CONNECTED
}

data class ListenTogetherSessionState(
    val baseUrl: String? = null,
    val roomId: String? = null,
    val userUuid: String? = null,
    val nickname: String? = null,
    val role: String? = null,
    val token: String? = null,
    val wsUrl: String? = null,
    val connectionState: ListenTogetherConnectionState = ListenTogetherConnectionState.DISCONNECTED,
    val lastError: String? = null,
    val expectedPositionMs: Long? = null,
    val roomNotice: String? = null
)

data class ListenTogetherInvite(
    val roomId: String,
    val inviter: String? = null,
    val baseUrl: String? = null
)

object ListenTogetherEventTypes {
    const val PLAY = "PLAY"
    const val PAUSE = "PAUSE"
    const val SEEK = "SEEK"
    const val PLAYBACK_MODE = "PLAYBACK_MODE"
    const val SET_TRACK = "SET_TRACK"
    const val SET_QUEUE = "SET_QUEUE"
    const val HEARTBEAT = "HEARTBEAT"
    const val TRACK_FINISHED = "TRACK_FINISHED"
    const val REQUEST_PLAY = "REQUEST_PLAY"
    const val REQUEST_PAUSE = "REQUEST_PAUSE"
    const val REQUEST_SEEK = "REQUEST_SEEK"
    const val REQUEST_PLAYBACK_MODE = "REQUEST_PLAYBACK_MODE"
    const val REQUEST_SET_TRACK = "REQUEST_SET_TRACK"
    const val REQUEST_LINK = "REQUEST_LINK"
    const val LINK_READY = "LINK_READY"
    const val UPDATE_SETTINGS = "UPDATE_SETTINGS"
}

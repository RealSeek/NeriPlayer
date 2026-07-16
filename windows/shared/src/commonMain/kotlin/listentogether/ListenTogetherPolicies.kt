package listentogether

import kotlin.math.abs

data class ListenTogetherSyncPlan(
    val shouldReloadQueue: Boolean,
    val expectedPositionMs: Long,
    val signedDriftMs: Long,
    val shouldSeek: Boolean,
    val shouldPlay: Boolean,
    val shouldPause: Boolean,
    val syncRate: Float
)

fun resolveListenTogetherSyncPlan(
    trackChanged: Boolean,
    desiredPlaying: Boolean,
    localPlaying: Boolean,
    awaitingSharedStream: Boolean,
    expectedPositionMs: Long,
    localPositionMs: Long,
    causeType: String?
): ListenTogetherSyncPlan {
    val drift = expectedPositionMs - localPositionMs
    val absoluteDrift = abs(drift)
    val passive = causeType in setOf("HEARTBEAT", "WATCHDOG", "MEMBER_JOINED", "MEMBER_LEFT")
    val shouldSeek = when {
        trackChanged -> expectedPositionMs > 0L
        !desiredPlaying -> absoluteDrift > 500L
        causeType == "HEARTBEAT" -> absoluteDrift > 2_500L
        passive -> absoluteDrift > 2_000L
        else -> absoluteDrift > 1_500L
    }
    val syncRate = when {
        !desiredPlaying || shouldSeek || absoluteDrift < 250L -> 1f
        drift > 0L -> 1.02f
        else -> 0.98f
    }
    return ListenTogetherSyncPlan(
        shouldReloadQueue = trackChanged,
        expectedPositionMs = expectedPositionMs.coerceAtLeast(0L),
        signedDriftMs = drift,
        shouldSeek = shouldSeek,
        shouldPlay = desiredPlaying && !localPlaying && !awaitingSharedStream,
        shouldPause = !desiredPlaying && localPlaying,
        syncRate = syncRate
    )
}

fun resolveListenTogetherRole(
    userUuid: String?,
    roomState: ListenTogetherRoomState?,
    fallbackRole: String?
): String? {
    if (userUuid.isNullOrBlank() || roomState == null) return fallbackRole
    val controllerId = roomState.controllerUserUuid ?: roomState.controllerUserId
    return if (controllerId == userUuid) "controller" else "listener"
}

fun normalizeListenTogetherRoomId(value: String): String = value
    .uppercase()
    .filter { it in LISTEN_TOGETHER_ROOM_ID_CHARACTERS }
    .take(6)

fun validateListenTogetherRoomId(value: String): Boolean =
    normalizeListenTogetherRoomId(value).length == 6

fun sanitizeListenTogetherNickname(value: String): String? {
    val normalized = value.trim().take(24)
    if (normalized.isBlank()) return null
    return normalized.takeIf { nickname ->
        nickname.all { character -> character.isAsciiLetterOrDigit() || character in '\u4e00'..'\u9fff' }
    }
}

fun validateListenTogetherUserUuid(value: String): Boolean =
    LISTEN_TOGETHER_UUID_REGEX.matches(value.trim())

private fun Char.isAsciiLetterOrDigit(): Boolean =
    this in 'A'..'Z' || this in 'a'..'z' || this in '0'..'9'

private const val LISTEN_TOGETHER_ROOM_ID_CHARACTERS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
private val LISTEN_TOGETHER_UUID_REGEX = Regex(
    "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-5][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$"
)

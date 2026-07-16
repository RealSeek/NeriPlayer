package listentogether

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import model.SongItem
import player.DesktopPlayerManager
import player.PlayerCommand
import player.RepeatMode
import player.playableSource
import java.io.Closeable
import kotlin.math.abs

class DesktopListenTogetherController(
    private val sessionManager: ListenTogetherSessionManager,
    private val playerManager: DesktopPlayerManager
) : Closeable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var heartbeatJob: Job? = null
    private var syncJob: Job? = null
    private var lastAppliedVersion = -1L
    private var lastCauseType: String? = null
    private var lastLinkRequestAt = 0L

    init {
        playerManager.setCommandInterceptor(::handleLocalCommand)
        scope.launch {
            sessionManager.eventFlow.collectLatest { event ->
                when (event) {
                    is ListenTogetherSessionEvent.RoomStateUpdated -> {
                        lastCauseType = event.cause?.type
                        applyRoomState(event.state, event.cause)
                    }

                    is ListenTogetherSessionEvent.LinkRequested -> publishRequestedLink(event.message)
                    else -> Unit
                }
            }
        }
        scope.launch {
            sessionManager.sessionStateFlow.collectLatest { session ->
                if (session.roomId == null) {
                    stopLoops()
                    playerManager.setListenTogetherSyncRate(1f)
                } else {
                    startLoops()
                }
            }
        }
    }

    fun createInitialSnapshot(settings: ListenTogetherRoomSettings): ListenTogetherInitialSnapshot {
        val queue = playerManager.queueFlow.value
        require(queue.isNotEmpty()) { "当前队列为空，先播放一首歌曲再创建房间" }
        val currentIndex = playerManager.playbackInfoFlow.value.currentIndex.coerceIn(0, queue.lastIndex)
        require(queue[currentIndex].isShareableListenTogetherSong()) {
            "本地文件无法提供给其他设备，请先播放在线歌曲"
        }
        val (sharedQueue, sharedIndex) = queue.toListenTogetherQueue(
            currentIndex = currentIndex,
            includeCurrentStreamUrl = settings.shareAudioLinks
        )
        val playback = playerManager.playbackInfoFlow.value
        return ListenTogetherInitialSnapshot(
            queue = sharedQueue,
            currentIndex = sharedIndex,
            track = sharedQueue.getOrNull(sharedIndex),
            settings = settings,
            isPlaying = playback.isPlaying,
            positionMs = playback.positionMs.coerceAtLeast(0L),
            repeatMode = playback.repeatMode.listenTogetherProtocolRepeatMode(),
            shuffleEnabled = playback.shuffleEnabled
        )
    }

    fun applyCurrentRoomState() {
        sessionManager.roomStateFlow.value?.let { applyRoomState(it, null) }
    }

    override fun close() {
        playerManager.setCommandInterceptor(null)
        playerManager.setListenTogetherSyncRate(1f)
        stopLoops()
        scope.cancel()
    }

    private fun handleLocalCommand(command: PlayerCommand): Boolean {
        val session = sessionManager.sessionStateFlow.value
        val room = sessionManager.roomStateFlow.value ?: return true
        if (session.roomId == null) return true
        if (room.roomStatus == ListenTogetherRoomStatuses.CONTROLLER_OFFLINE && !sessionManager.isController()) {
            sessionManager.reportLocalError("房主已离线，暂时不能控制播放")
            return false
        }
        if (!sessionManager.isController() && !room.settings.allowMemberControl) {
            sessionManager.reportLocalError("房主未允许听众控制播放")
            return false
        }
        if (command is PlayerCommand.SetTrack && command.queue.getOrNull(command.currentIndex)
                ?.isShareableListenTogetherSong() != true
        ) {
            sessionManager.reportLocalError("一起听期间不能切换到仅本机可用的音乐")
            return false
        }
        if (command is PlayerCommand.SetQueue && !sessionManager.isController()) {
            sessionManager.reportLocalError("只有房主可以直接修改房间队列")
            return false
        }

        val event = buildEvent(command, room) ?: return true
        val sent = sessionManager.sendEvent(event)
        if (!sent) {
            sessionManager.reportLocalError("一起听连接尚未准备好")
            return false
        }
        return command !is PlayerCommand.TrackFinished
    }

    private fun buildEvent(command: PlayerCommand, room: ListenTogetherRoomState): ListenTogetherEvent? {
        val controller = sessionManager.isController()
        val playback = playerManager.playbackInfoFlow.value
        val queue = when (command) {
            is PlayerCommand.SetTrack -> command.queue
            is PlayerCommand.SetQueue -> command.queue
            else -> playerManager.queueFlow.value
        }
        val rawIndex = when (command) {
            is PlayerCommand.SetTrack -> command.currentIndex
            is PlayerCommand.SetQueue -> command.currentIndex
            else -> playback.currentIndex
        }
        val safeIndex = rawIndex.coerceIn(0, queue.lastIndex.coerceAtLeast(0))
        val (sharedQueue, sharedIndex) = queue.toListenTogetherQueue(
            currentIndex = safeIndex,
            includeCurrentStreamUrl = controller && room.settings.shareAudioLinks
        )
        val sharedTrack = sharedQueue.getOrNull(sharedIndex)
        val common = ListenTogetherEvent(
            type = "",
            positionMs = playback.positionMs.coerceAtLeast(0L),
            currentIndex = sharedIndex,
            track = sharedTrack,
            queue = sharedQueue,
            state = if (playback.isPlaying) "playing" else "paused",
            shouldPlay = playback.isPlaying,
            repeatMode = playback.repeatMode.listenTogetherProtocolRepeatMode(),
            shuffleEnabled = playback.shuffleEnabled
        )
        return when (command) {
            is PlayerCommand.SetTrack -> common.copy(
                type = if (controller) ListenTogetherEventTypes.SET_TRACK else ListenTogetherEventTypes.REQUEST_SET_TRACK,
                positionMs = command.positionMs.coerceAtLeast(0L),
                shouldPlay = command.shouldPlay,
                state = if (command.shouldPlay) "playing" else "paused"
            )

            is PlayerCommand.SetQueue -> common.copy(type = ListenTogetherEventTypes.SET_QUEUE)
            is PlayerCommand.Play -> common.copy(
                type = if (controller) ListenTogetherEventTypes.PLAY else ListenTogetherEventTypes.REQUEST_PLAY,
                positionMs = command.positionMs,
                state = "playing",
                shouldPlay = true,
                requestTrackStableKey = sharedTrack?.stableKey
            )

            is PlayerCommand.Pause -> common.copy(
                type = if (controller) ListenTogetherEventTypes.PAUSE else ListenTogetherEventTypes.REQUEST_PAUSE,
                positionMs = command.positionMs,
                state = "paused",
                shouldPlay = false,
                requestTrackStableKey = sharedTrack?.stableKey
            )

            is PlayerCommand.Seek -> common.copy(
                type = if (controller) ListenTogetherEventTypes.SEEK else ListenTogetherEventTypes.REQUEST_SEEK,
                positionMs = command.positionMs,
                requestTrackStableKey = sharedTrack?.stableKey
            )

            is PlayerCommand.PlaybackMode -> common.copy(
                type = if (controller) ListenTogetherEventTypes.PLAYBACK_MODE else ListenTogetherEventTypes.REQUEST_PLAYBACK_MODE,
                repeatMode = command.repeatMode.listenTogetherProtocolRepeatMode(),
                shuffleEnabled = command.shuffleEnabled
            )

            is PlayerCommand.TrackFinished -> common.copy(
                type = ListenTogetherEventTypes.TRACK_FINISHED,
                nextIndex = command.proposedNextIndex,
                shouldPlay = command.shouldPlay,
                finishedTrackStableKey = command.finishedSong.listenTogetherStableKey(),
                track = command.proposedNextIndex?.let(sharedQueue::getOrNull)
            )
        }
    }

    private fun applyRoomState(
        state: ListenTogetherRoomState,
        cause: ListenTogetherCause?,
        allowSameVersion: Boolean = false
    ) {
        if (state.version < lastAppliedVersion || (!allowSameVersion && state.version == lastAppliedVersion)) return
        lastAppliedVersion = state.version
        if (state.roomStatus == ListenTogetherRoomStatuses.CLOSED) {
            playerManager.setListenTogetherSyncRate(1f)
            return
        }
        val sharedQueue = state.queue
        if (sharedQueue.isEmpty()) {
            playerManager.applyRemoteCommand { if (playerManager.isInitialized()) playerManager.pause() }
            return
        }
        val targetIndex = state.currentIndex.coerceIn(0, sharedQueue.lastIndex)
        val targetTrack = state.track ?: sharedQueue[targetIndex]
        val localQueue = playerManager.queueFlow.value
        val mergedQueue = sharedQueue.map { track ->
            track.toSongItem(localQueue.firstOrNull { it.listenTogetherStableKey() == track.stableKey })
        }
        val localSong = playerManager.currentSongFlow.value
        val targetSong = mergedQueue[targetIndex]
        val sameTrack = localSong?.listenTogetherStableKey() == targetTrack.stableKey
        val streamChanged = sameTrack && targetTrack.streamUrl != null &&
            targetTrack.streamUrl != localSong?.playableSource()
        val trackChanged = !sameTrack || streamChanged || playerManager.playbackInfoFlow.value.currentIndex != targetIndex
        val awaitingSharedStream = !sessionManager.isController() &&
            state.settings.shareAudioLinks &&
            targetTrack.streamUrl.isNullOrBlank() &&
            targetSong.playableSource().isNullOrBlank()

        if (awaitingSharedStream) {
            requestSharedLink(targetTrack, targetIndex)
            playerManager.applyRemoteCommand {
                if (playerManager.isInitialized() && playerManager.currentSongFlow.value != null) playerManager.pause()
                playerManager.restoreQueue(
                    songs = mergedQueue,
                    currentIndex = targetIndex,
                    shuffleEnabled = state.playback.shuffleEnabled == true,
                    repeatMode = state.playback.repeatMode.toDesktopRepeatMode(),
                    positionMs = sessionManager.expectedPositionMs(state)
                )
            }
            return
        }

        val expectedPosition = sessionManager.expectedPositionMs(state)
        val playback = playerManager.playbackInfoFlow.value
        val plan = resolveListenTogetherSyncPlan(
            trackChanged = trackChanged,
            desiredPlaying = state.playback.state == "playing",
            localPlaying = playback.isPlaying,
            awaitingSharedStream = false,
            expectedPositionMs = expectedPosition,
            localPositionMs = playback.positionMs,
            causeType = cause?.type
        )
        playerManager.applyRemoteCommand {
            applyPlaybackMode(state)
            if (plan.shouldReloadQueue) {
                playerManager.playQueue(mergedQueue, targetIndex, plan.expectedPositionMs)
                if (state.playback.state != "playing") playerManager.pause()
            } else {
                if (plan.shouldSeek) playerManager.seekTo(plan.expectedPositionMs)
                if (plan.shouldPlay) playerManager.resume()
                if (plan.shouldPause) playerManager.pause()
            }
            playerManager.setListenTogetherSyncRate(plan.syncRate)
        }
    }

    private fun applyPlaybackMode(state: ListenTogetherRoomState) {
        val desktopRepeatMode = state.playback.repeatMode.toDesktopRepeatMode()
        playerManager.setRepeatMode(desktopRepeatMode)
        playerManager.setShuffle(state.playback.shuffleEnabled == true)
    }

    private fun requestSharedLink(track: ListenTogetherTrack, currentIndex: Int) {
        val now = System.currentTimeMillis()
        if (now - lastLinkRequestAt < 1_500L) return
        lastLinkRequestAt = now
        sessionManager.sendEvent(
            ListenTogetherEvent(
                type = ListenTogetherEventTypes.REQUEST_LINK,
                currentIndex = currentIndex,
                track = track,
                requestTrackStableKey = track.stableKey
            )
        )
    }

    private fun publishRequestedLink(message: ListenTogetherSocketEnvelope) {
        if (!sessionManager.isController()) return
        val stableKey = message.requestTrackStableKey ?: message.track?.stableKey ?: return
        val queue = playerManager.queueFlow.value
        val index = queue.indexOfFirst { it.listenTogetherStableKey() == stableKey }
        if (index < 0) return
        val song = queue[index]
        val streamUrl = song.playableSource()
            ?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
            ?: return
        val (sharedQueue, sharedIndex) = queue.toListenTogetherQueue(index, includeCurrentStreamUrl = true)
        val track = sharedQueue.getOrNull(sharedIndex)?.copy(streamUrl = streamUrl) ?: return
        sessionManager.sendEvent(
            ListenTogetherEvent(
                type = ListenTogetherEventTypes.LINK_READY,
                currentIndex = sharedIndex,
                track = track,
                queue = sharedQueue.toMutableList().apply { this[sharedIndex] = track },
                positionMs = playerManager.playbackInfoFlow.value.positionMs,
                state = if (playerManager.playbackInfoFlow.value.isPlaying) "playing" else "paused",
                requestTrackStableKey = stableKey
            )
        )
    }

    private fun startLoops() {
        if (heartbeatJob?.isActive != true) {
            heartbeatJob = scope.launch {
                while (true) {
                    val playing = playerManager.playbackInfoFlow.value.isPlaying
                    delay(if (playing) 22_000L else 25_000L)
                    if (sessionManager.isController()) {
                        val room = sessionManager.roomStateFlow.value ?: continue
                        val heartbeat = buildEvent(
                            PlayerCommand.Play(playerManager.playbackInfoFlow.value.positionMs),
                            room
                        )?.copy(
                            type = ListenTogetherEventTypes.HEARTBEAT,
                            state = if (playerManager.playbackInfoFlow.value.isPlaying) "playing" else "paused"
                        )
                        heartbeat?.let(sessionManager::sendEvent)
                    }
                }
            }
        }
        if (syncJob?.isActive != true) {
            syncJob = scope.launch {
                while (true) {
                    delay(1_000L)
                    val state = sessionManager.roomStateFlow.value ?: continue
                    if (!sessionManager.isController() && state.playback.state == "playing") {
                        val expected = sessionManager.expectedPositionMs(state)
                        val local = playerManager.playbackInfoFlow.value.positionMs
                        if (abs(expected - local) > 250L) {
                            applyRoomState(
                                state,
                                ListenTogetherCause(type = lastCauseType),
                                allowSameVersion = true
                            )
                        }
                    }
                }
            }
        }
    }

    private fun stopLoops() {
        heartbeatJob?.cancel()
        heartbeatJob = null
        syncJob?.cancel()
        syncJob = null
    }
}

internal fun Int.listenTogetherProtocolRepeatMode(): Int = when (this) {
    RepeatMode.ONE -> 1
    RepeatMode.ALL -> 2
    else -> 0
}

private fun Int?.toDesktopRepeatMode(): Int = when (this) {
    1 -> RepeatMode.ONE
    2 -> RepeatMode.ALL
    else -> RepeatMode.OFF
}

private fun SongItem.isShareableListenTogetherSong(): Boolean {
    val source = playableSource()
    return channelId in setOf("netease", "bilibili", "youtube") ||
        source?.startsWith("https://") == true || source?.startsWith("http://") == true
}

package moe.ouom.neriplayer.desktop.ui

/*
 * NeriPlayer - A unified Android player for streaming music and videos from multiple online platforms.
 * Copyright (C) 2025-2025 NeriPlayer developers
 * https://github.com/cwuom/NeriPlayer
 *
 * This software is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 3 of the License, or
 * (at your option) any later version.
 */

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.EaseInOutCubic
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.withContext
import api.bili.BiliService
import api.netease.NeteaseService
import api.youtube.YouTubeService
import moe.ouom.neriplayer.desktop.ui.background.HyperBackground
import moe.ouom.neriplayer.desktop.ui.component.NeriMiniPlayer
import moe.ouom.neriplayer.desktop.download.AudioDownloadManager
import moe.ouom.neriplayer.desktop.ui.navigation.NeriNavigationRail
import moe.ouom.neriplayer.desktop.ui.navigation.Screen
import moe.ouom.neriplayer.desktop.ui.screen.AppSettingsScreen
import moe.ouom.neriplayer.desktop.ui.screen.BilibiliSourceScreen
import moe.ouom.neriplayer.desktop.ui.screen.HomeScreen
import moe.ouom.neriplayer.desktop.ui.screen.LibraryHubScreen
import moe.ouom.neriplayer.desktop.ui.screen.ListenTogetherScreen
import moe.ouom.neriplayer.desktop.ui.screen.NeteaseSourceScreen
import moe.ouom.neriplayer.desktop.ui.screen.OnlineSourcesScreen
import moe.ouom.neriplayer.desktop.ui.screen.NowPlayingScreen
import moe.ouom.neriplayer.desktop.ui.screen.QueueScreen
import moe.ouom.neriplayer.desktop.ui.screen.YouTubeSourceScreen
import moe.ouom.neriplayer.desktop.ui.screen.toLocalSongItem
import moe.ouom.neriplayer.desktop.ui.screen.refreshYouTubeSong
import moe.ouom.neriplayer.desktop.ui.screen.refreshBilibiliSong
import moe.ouom.neriplayer.desktop.ui.screen.refreshNeteaseSong
import moe.ouom.neriplayer.desktop.ui.screen.hydrateNeteaseSongLyrics
import moe.ouom.neriplayer.desktop.ui.screen.hydrateBilibiliSongLyrics
import moe.ouom.neriplayer.desktop.ui.screen.hydrateYouTubeSongLyrics
import moe.ouom.neriplayer.desktop.ui.screen.fallbackNeteaseSongToBilibili
import moe.ouom.neriplayer.desktop.ui.theme.CoverArtColorCache
import moe.ouom.neriplayer.desktop.ui.theme.NeriTheme
import moe.ouom.neriplayer.desktop.ui.theme.paletteStyleFromName
import player.DesktopPlayerManager
import player.PlaybackState
import player.PlaybackStatsTracker
import player.PlayerEvent
import player.YOUTUBE_CHANNEL_ID
import player.BILIBILI_CHANNEL_ID
import player.NETEASE_CHANNEL_ID
import player.isLegacyBilibiliSong
import persistence.AudioSettings
import persistence.DownloadTasksSnapshot
import persistence.PlaybackQueueSnapshot
import persistence.PlaybackHistorySnapshot
import persistence.PlaybackStatsSnapshot
import persistence.PlaylistsSnapshot
import persistence.ListenTogetherSettings
import persistence.SyncProviderType
import persistence.SyncSettings
import persistence.WindowsPlayerStore
import sync.AndroidGitHubSyncTransport
import sync.AndroidLibrarySyncCoordinator
import sync.LibrarySyncState
import sync.LibrarySyncCoordinator
import sync.SyncDevicePlaybackStats
import sync.SyncEntityType
import sync.SyncTombstone
import sync.WebDavSyncTransport
import sync.resolveGitHubRepository
import java.util.UUID
import java.nio.file.Files
import java.nio.file.Path
import model.FAVORITES_PLAYLIST_ID
import model.PlayedEntry
import model.Playlist
import model.addSong
import model.containsSong
import model.removeSong
import model.playlistIdentityKey
import model.toPlayedEntry
import model.toSongItem
import sync.syncIdentityKey
import sync.syncEventKey
import listentogether.DesktopListenTogetherController
import listentogether.ListenTogetherInvite
import listentogether.ListenTogetherSessionEvent
import listentogether.ListenTogetherSessionManager

@OptIn(FlowPreview::class)
@Composable
fun MainWindow(
    playerManager: DesktopPlayerManager,
    initialFiles: List<java.io.File> = emptyList(),
    initialInvite: ListenTogetherInvite? = null
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val playerStore = remember { WindowsPlayerStore() }
    val neteaseService = remember { NeteaseService() }
    val bilibiliService = remember { BiliService() }
    val youtubeService = remember { YouTubeService() }
    val downloadManager = remember { AudioDownloadManager() }
    val statsTracker = remember { PlaybackStatsTracker() }
    val listenTogetherSessionManager = remember { ListenTogetherSessionManager() }
    val listenTogetherController = remember(playerManager, listenTogetherSessionManager) {
        DesktopListenTogetherController(listenTogetherSessionManager, playerManager)
    }
    val localSongs = remember { mutableStateListOf<model.SongItem>() }
    val playlists = remember {
        mutableStateListOf(
            Playlist(
                id = FAVORITES_PLAYLIST_ID,
                name = "我喜欢的音乐",
                modifiedAt = System.currentTimeMillis()
            )
        )
    }
    val playbackHistory = remember { mutableStateListOf<PlayedEntry>() }
    val syncTombstones = remember { mutableStateListOf<SyncTombstone>() }
    var currentScreen by remember { mutableStateOf<Screen>(Screen.Home) }
    var playerReady by remember { mutableStateOf(false) }
    var persistenceReady by remember { mutableStateOf(false) }
    var neteaseLoggedIn by remember { mutableStateOf(false) }
    var bilibiliHasCookies by remember { mutableStateOf(false) }
    var youtubeHasCookies by remember { mutableStateOf(false) }
    var syncSettings by remember { mutableStateOf<SyncSettings?>(null) }
    var audioSettings by remember { mutableStateOf(AudioSettings()) }
    var listenTogetherSettings by remember(playerStore) {
        mutableStateOf(playerStore.loadListenTogetherSettings())
    }
    var pendingListenTogetherInvite by remember(initialInvite) { mutableStateOf(initialInvite) }
    var statsByDevice by remember { mutableStateOf<List<SyncDevicePlaybackStats>>(emptyList()) }
    val defaultDeviceId = remember(playerStore) { playerStore.loadOrCreateDeviceId() }

    val currentSong by playerManager.currentSongFlow.collectAsState()
    val playbackInfo by playerManager.playbackInfoFlow.collectAsState()
    val queue by playerManager.queueFlow.collectAsState()
    val downloadTasks by downloadManager.tasksFlow.collectAsState()
    val playbackStats by statsTracker.statsFlow.collectAsState()
    val listenTogetherSession by listenTogetherSessionManager.sessionStateFlow.collectAsState()

    fun persistSyncStateNow() {
        playerStore.saveSyncedState(
            LibrarySyncState(
                localSongs.toList(),
                playlists.toList(),
                playbackHistory.toList(),
                statsTracker.statsFlow.value,
                statsByDevice,
                syncTombstones.toList()
            )
        )
    }

    fun replacePlaylist(updated: Playlist) {
        val index = playlists.indexOfFirst { it.id == updated.id }
        if (index >= 0) playlists[index] = updated else playlists.add(updated)
    }

    fun toggleFavorite(song: model.SongItem) {
        val favorites = playlists.firstOrNull { it.id == FAVORITES_PLAYLIST_ID }
            ?: Playlist(FAVORITES_PLAYLIST_ID, "我喜欢的音乐", modifiedAt = System.currentTimeMillis())
        replacePlaylist(
            if (favorites.containsSong(song)) favorites.removeSong(song, System.currentTimeMillis())
            else favorites.addSong(song, System.currentTimeMillis())
        )
    }

    fun updateCurrentSongMetadata(updated: model.SongItem) {
        if (!playerManager.updateCurrentSong(updated)) return
        val key = updated.playlistIdentityKey()
        fun matchesStoredSong(song: model.SongItem): Boolean =
            song.playlistIdentityKey() == key ||
                (song.sourceStableKey.isNullOrBlank() && song.id == updated.id && song.albumId == updated.albumId)
        localSongs.indexOfFirst(::matchesStoredSong)
            .takeIf { it >= 0 }
            ?.let { localSongs[it] = updated }
        playlists.toList().forEach { playlist ->
            val songs = playlist.songs.map { if (matchesStoredSong(it)) updated else it }
            if (songs != playlist.songs) replacePlaylist(playlist.copy(songs = songs, modifiedAt = System.currentTimeMillis()))
        }
        playbackHistory.indexOfFirst { entry ->
            entry.sourceStableKey?.let { it == updated.sourceStableKey }
                ?: (entry.id == updated.id && entry.albumId == updated.albumId)
        }.takeIf { it >= 0 }?.let { index ->
            val existing = playbackHistory[index]
            playbackHistory[index] = updated.toPlayedEntry(
                now = existing.playedAt,
                eventId = existing.eventId,
                eventDeviceId = existing.eventDeviceId
            )
        }
        playerStore.saveLibrary(localSongs.toList())
        persistSyncStateNow()
    }

    fun addSongToPlaylist(playlistId: Long, song: model.SongItem) {
        playlists.firstOrNull { it.id == playlistId }?.let {
            replacePlaylist(it.addSong(song, System.currentTimeMillis()))
        }
    }

    fun removeSongFromPlaylist(playlistId: Long, song: model.SongItem) {
        playlists.firstOrNull { it.id == playlistId }?.let {
            replacePlaylist(it.removeSong(song, System.currentTimeMillis()))
        }
    }

    fun deleteDownloadedSong(song: model.SongItem) {
        val path = song.localFilePath?.let(Path::of) ?: return
        val downloadRoot = AudioDownloadManager.defaultDownloadDirectory().toAbsolutePath().normalize()
        val normalized = path.toAbsolutePath().normalize()
        if (!normalized.startsWith(downloadRoot)) return
        runCatching { Files.deleteIfExists(normalized) }
        localSongs.removeAll { it.localFilePath == song.localFilePath }
        syncTombstones.addOrReplace(
            SyncTombstone(
                SyncEntityType.SONG,
                song.syncIdentityKey(),
                System.currentTimeMillis(),
                defaultDeviceId,
                UUID.randomUUID().toString()
            )
        )
        persistSyncStateNow()
    }

    fun deleteDownloadTask(taskId: String) {
        val removed = downloadManager.delete(taskId) ?: return
        localSongs.removeAll { it.localFilePath == removed.targetPath }
        syncTombstones.addOrReplace(
            SyncTombstone(
                SyncEntityType.SONG,
                removed.sourceSong.syncIdentityKey(),
                System.currentTimeMillis(),
                defaultDeviceId,
                UUID.randomUUID().toString()
            )
        )
        persistSyncStateNow()
    }

    LaunchedEffect(playerManager, playerStore) {
        val restored = withContext(Dispatchers.IO) {
            RestoredPlayerData(
                library = playerStore.loadLibrary(),
                queue = playerStore.loadQueue(),
                playlists = playerStore.loadPlaylists(),
                history = playerStore.loadPlaybackHistory(),
                downloads = playerStore.loadDownloadTasks(),
                stats = playerStore.loadPlaybackStats(),
                audioSettings = playerStore.loadAudioSettings(),
                listenTogetherSettings = playerStore.loadListenTogetherSettings(),
                syncedState = playerStore.loadSyncedState()
            )
        }
        val restoredSync = restored.syncedState?.toSyncState()
        localSongs.clear()
        localSongs.addAll(
            (restoredSync?.songs ?: restored.library.songs).filter {
                it.localFilePath?.let { path -> java.io.File(path).exists() } != false
            }
        )
        playlists.clear()
        playlists.addAll(restoredSync?.playlists ?: restored.playlists.playlists)
        if (playlists.none { it.id == FAVORITES_PLAYLIST_ID }) {
            playlists += Playlist(
                id = FAVORITES_PLAYLIST_ID,
                name = "我喜欢的音乐",
                modifiedAt = System.currentTimeMillis()
            )
        }
        playbackHistory.clear()
        playbackHistory.addAll(restoredSync?.history ?: restored.history.entries)
        syncTombstones.clear()
        syncTombstones.addAll(restoredSync?.tombstones.orEmpty())
        statsByDevice = restoredSync?.statsByDevice.orEmpty()
        downloadManager.restore(restored.downloads.tasks)
        statsTracker.restore(restoredSync?.playbackStats ?: restored.stats.stats)
        audioSettings = restored.audioSettings
        listenTogetherSettings = restored.listenTogetherSettings
        playerManager.restoreQueue(
            songs = restored.queue.songs,
            currentIndex = restored.queue.currentIndex,
            shuffleEnabled = restored.queue.shuffleEnabled,
            repeatMode = restored.queue.repeatMode,
            positionMs = restored.queue.positionMs
        )

        playerReady = withContext(Dispatchers.IO) {
            playerManager.initialize(restored.audioSettings.wasapiExclusive)
        }
        if (playerReady) {
            playerManager.setVolume(restored.audioSettings.volume)
            playerManager.setSpeed(restored.audioSettings.speed)
            playerManager.setEqualizerEnabled(restored.audioSettings.equalizerEnabled)
            if (restored.audioSettings.equalizerEnabled) {
                playerManager.setEqualizerBands(restored.audioSettings.equalizerBands)
            }
        }
        val startupSongs = initialFiles.map { file ->
            file.toLocalSongItem().let { if (it.addedAt > 0L) it else it.copy(addedAt = System.currentTimeMillis()) }
        }
        if (startupSongs.isNotEmpty()) {
            val existingPaths = localSongs.mapNotNull { it.localFilePath }.toSet()
            localSongs.addAll(startupSongs.filter { it.localFilePath !in existingPaths })
            if (playerReady) {
                playerManager.playQueue(startupSongs)
            }
        }
        persistenceReady = true
        if (!playerReady) {
            snackbarHostState.showSnackbar("未检测到 64 位 VLC 3.x，安装后重启 NeriPlayer 即可播放")
        }
    }

    LaunchedEffect(playerStore, persistenceReady) {
        if (!persistenceReady) return@LaunchedEffect
        snapshotFlow { localSongs.toList() }
            .drop(1)
            .debounce(500)
            .collectLatest { songs ->
                withContext(Dispatchers.IO) { playerStore.saveLibrary(songs) }
            }
    }

    LaunchedEffect(downloadManager, playerStore, persistenceReady) {
        if (!persistenceReady) return@LaunchedEffect
        downloadManager.completedFlow.collectLatest { downloaded ->
            val persisted = if (downloaded.addedAt > 0L) downloaded else downloaded.copy(addedAt = System.currentTimeMillis())
            val existingIndex = localSongs.indexOfFirst { it.localFilePath == persisted.localFilePath }
            if (existingIndex >= 0) localSongs[existingIndex] = persisted else localSongs.add(persisted)
            withContext(Dispatchers.IO) { playerStore.saveLibrary(localSongs.toList()) }
            snackbarHostState.showSnackbar("下载完成：${persisted.customName ?: persisted.name}")
        }
    }

    LaunchedEffect(downloadManager, playerStore, persistenceReady) {
        if (!persistenceReady) return@LaunchedEffect
        downloadManager.tasksFlow
            .drop(1)
            .debounce(500)
            .collectLatest { tasks -> withContext(Dispatchers.IO) { playerStore.saveDownloadTasks(tasks) } }
    }

    LaunchedEffect(statsTracker, playerManager, persistenceReady) {
        if (!persistenceReady) return@LaunchedEffect
        combine(playerManager.currentSongFlow, playerManager.playbackInfoFlow) { song, info -> song to info }
            .collect { (song, info) -> statsTracker.update(song, info, System.currentTimeMillis()) }
    }

    LaunchedEffect(statsTracker, playerStore, persistenceReady) {
        if (!persistenceReady) return@LaunchedEffect
        statsTracker.statsFlow
            .drop(1)
            .debounce(2_000)
            .collectLatest { stats -> withContext(Dispatchers.IO) { playerStore.savePlaybackStats(stats) } }
    }

    LaunchedEffect(playerStore, statsTracker, persistenceReady) {
        if (!persistenceReady) return@LaunchedEffect
        combine(
            snapshotFlow {
                SyncMutableSnapshot(
                    songs = localSongs.toList(),
                    playlists = playlists.toList(),
                    history = playbackHistory.toList(),
                    statsByDevice = statsByDevice,
                    tombstones = syncTombstones.toList()
                )
            },
            statsTracker.statsFlow
        ) { mutable, stats ->
            LibrarySyncState(
                songs = mutable.songs,
                playlists = mutable.playlists,
                history = mutable.history,
                playbackStats = stats,
                statsByDevice = mutable.statsByDevice,
                tombstones = mutable.tombstones
            )
        }
            .drop(1)
            .debounce(1_000)
            .collectLatest { state -> withContext(Dispatchers.IO) { playerStore.saveSyncedState(state) } }
    }

    LaunchedEffect(playerStore, persistenceReady) {
        if (!persistenceReady) return@LaunchedEffect
        snapshotFlow { audioSettings }
            .drop(1)
            .debounce(500)
            .collectLatest { settings -> withContext(Dispatchers.IO) { playerStore.saveAudioSettings(settings) } }
    }

    LaunchedEffect(neteaseService, playerStore) {
        val savedCookies = withContext(Dispatchers.IO) { playerStore.loadNeteaseCookies() }
        if (savedCookies.isNotEmpty()) {
            neteaseService.setLoginCookies(savedCookies)
        }
        neteaseService.warmUpSession()
        neteaseLoggedIn = neteaseService.isLoggedIn()
    }

    LaunchedEffect(bilibiliService, playerStore) {
        val savedCookies = withContext(Dispatchers.IO) { playerStore.loadBilibiliCookies() }
        bilibiliService.setCookies(savedCookies)
        bilibiliHasCookies = bilibiliService.hasLoginCookies()
    }

    LaunchedEffect(youtubeService, playerStore) {
        val savedAuth = withContext(Dispatchers.IO) { playerStore.loadYouTubeAuth() }
        youtubeService.setAuth(savedAuth)
        youtubeHasCookies = youtubeService.isLoggedIn()
    }

    LaunchedEffect(playerStore) {
        syncSettings = withContext(Dispatchers.IO) { playerStore.loadSyncSettings() }
    }

    LaunchedEffect(playerManager, playerStore, persistenceReady) {
        if (!persistenceReady) return@LaunchedEffect
        combine(playerManager.queueFlow, playerManager.playbackInfoFlow) { songs, info ->
            PlaybackQueueSnapshot(
                songs = songs,
                currentIndex = info.currentIndex,
                shuffleEnabled = info.shuffleEnabled,
                repeatMode = info.repeatMode,
                positionMs = info.positionMs
            )
        }
            .drop(1)
            .debounce(750)
            .collectLatest { snapshot ->
                withContext(Dispatchers.IO) { playerStore.saveQueue(snapshot) }
            }
    }

    LaunchedEffect(playerStore, persistenceReady) {
        if (!persistenceReady) return@LaunchedEffect
        snapshotFlow { playlists.toList() to playbackHistory.toList() }
            .drop(1)
            .debounce(500)
            .collectLatest { (playlistSnapshot, historySnapshot) ->
                withContext(Dispatchers.IO) {
                    playerStore.savePlaylists(playlistSnapshot)
                    playerStore.savePlaybackHistory(historySnapshot)
                }
            }
    }

    LaunchedEffect(playerManager, persistenceReady) {
        if (!persistenceReady) return@LaunchedEffect
        var lastSongKey: String? = null
        combine(playerManager.currentSongFlow, playerManager.playbackInfoFlow) { song, info -> song to info }
            .collect { (song, info) ->
            if (song == null || !info.isPlaying || info.playbackState != PlaybackState.STATE_READY) {
                lastSongKey = null
                return@collect
            }
            val songKey = song.syncIdentityKey()
            if (songKey == lastSongKey) return@collect
            lastSongKey = songKey
            playbackHistory.removeAll { entry ->
                entry.sourceStableKey?.let { it == song.sourceStableKey }
                    ?: (entry.id == song.id && entry.albumId == song.albumId)
            }
            playbackHistory.add(
                0,
                song.toPlayedEntry(
                    now = System.currentTimeMillis(),
                    eventId = UUID.randomUUID().toString(),
                    eventDeviceId = defaultDeviceId
                )
            )
            while (playbackHistory.size > MAX_HISTORY_ENTRIES) {
                playbackHistory.removeLast()
            }
        }
    }

    LaunchedEffect(playerManager) {
        playerManager.eventFlow.collectLatest { event ->
            val message = when (event) {
                is PlayerEvent.ShowError -> event.message
                is PlayerEvent.ShowInfo -> event.message
            }
            snackbarHostState.showSnackbar(message)
        }
    }

    LaunchedEffect(listenTogetherSessionManager) {
        listenTogetherSessionManager.eventFlow.collectLatest { event ->
            when (event) {
                is ListenTogetherSessionEvent.Error -> snackbarHostState.showSnackbar(event.text)
                is ListenTogetherSessionEvent.Message -> snackbarHostState.showSnackbar(event.text)
                else -> Unit
            }
        }
    }

    DisposableEffect(playerManager, playerStore) {
        onDispose {
            playerStore.saveLibrary(localSongs.toList())
            val info = playerManager.playbackInfoFlow.value
            playerStore.saveQueue(
                PlaybackQueueSnapshot(
                    songs = playerManager.queueFlow.value,
                    currentIndex = info.currentIndex,
                    shuffleEnabled = info.shuffleEnabled,
                    repeatMode = info.repeatMode,
                    positionMs = info.positionMs
                )
            )
            playerStore.savePlaylists(playlists.toList())
            playerStore.savePlaybackHistory(playbackHistory.toList())
            playerStore.saveDownloadTasks(downloadManager.tasksFlow.value)
            playerStore.savePlaybackStats(statsTracker.statsFlow.value)
            playerStore.saveAudioSettings(audioSettings)
            playerStore.saveListenTogetherSettings(listenTogetherSettings)
            playerStore.saveSyncedState(
                LibrarySyncState(
                    localSongs.toList(),
                    playlists.toList(),
                    playbackHistory.toList(),
                    statsTracker.statsFlow.value,
                    statsByDevice,
                    syncTombstones.toList()
                )
            )
            downloadManager.close()
            listenTogetherController.close()
            listenTogetherSessionManager.close()
            playerManager.release()
        }
    }

    DisposableEffect(neteaseService) {
        onDispose { neteaseService.close() }
    }

    DisposableEffect(bilibiliService) {
        onDispose { bilibiliService.close() }
    }

    DisposableEffect(youtubeService, playerManager, downloadManager) {
        val resolver: suspend (model.SongItem) -> model.SongItem = { song ->
            when {
                song.channelId == NETEASE_CHANNEL_ID -> runCatching { refreshNeteaseSong(neteaseService, song) }
                    .getOrElse { fallbackNeteaseSongToBilibili(bilibiliService, song) }
                song.channelId == BILIBILI_CHANNEL_ID || song.isLegacyBilibiliSong() ->
                    refreshBilibiliSong(bilibiliService, song)
                song.channelId == YOUTUBE_CHANNEL_ID -> refreshYouTubeSong(youtubeService, song)
                else -> song
            }
        }
        playerManager.setOnlineSongResolver(resolver)
        downloadManager.setOnlineSongResolver(resolver)
        onDispose {
            playerManager.setOnlineSongResolver(null)
            downloadManager.setOnlineSongResolver(null)
            youtubeService.close()
        }
    }

    LaunchedEffect(currentSong?.sourceStableKey, currentSong?.streamUrl, playerReady) {
        val song = currentSong ?: return@LaunchedEffect
        if (
            !playerReady ||
            song.channelId !in setOf(NETEASE_CHANNEL_ID, BILIBILI_CHANNEL_ID, YOUTUBE_CHANNEL_ID) ||
            song.streamUrl.isNullOrBlank()
        ) {
            return@LaunchedEffect
        }
        val hasLegacyStoredCopy = localSongs.any {
            it.sourceStableKey.isNullOrBlank() && it.id == song.id && it.albumId == song.albumId
        } || playlists.any { playlist ->
            playlist.songs.any { it.sourceStableKey.isNullOrBlank() && it.id == song.id && it.albumId == song.albumId }
        }
        if (hasLegacyStoredCopy) updateCurrentSongMetadata(song)
        if (!song.matchedLyric.isNullOrBlank() || !song.originalLyric.isNullOrBlank()) return@LaunchedEffect

        val hydrated = when (song.channelId) {
            NETEASE_CHANNEL_ID -> hydrateNeteaseSongLyrics(neteaseService, song)
            BILIBILI_CHANNEL_ID -> hydrateBilibiliSongLyrics(song)
            YOUTUBE_CHANNEL_ID -> hydrateYouTubeSongLyrics(song)
            else -> song
        }
        val active = playerManager.currentSongFlow.value ?: return@LaunchedEffect
        if (
            hydrated !== song &&
            active.sourceStableKey == song.sourceStableKey &&
            active.audioId == song.audioId &&
            (!hydrated.matchedLyric.isNullOrBlank() || !hydrated.originalLyric.isNullOrBlank())
        ) {
            updateCurrentSongMetadata(
                active.copy(
                    matchedLyric = hydrated.matchedLyric ?: active.matchedLyric,
                    matchedTranslatedLyric = hydrated.matchedTranslatedLyric ?: active.matchedTranslatedLyric,
                    matchedRomanizedLyric = hydrated.matchedRomanizedLyric ?: active.matchedRomanizedLyric,
                    originalLyric = hydrated.originalLyric ?: active.originalLyric,
                    matchedLyricSource = hydrated.matchedLyricSource ?: active.matchedLyricSource,
                    matchedSongId = hydrated.matchedSongId ?: active.matchedSongId
                )
            )
        }
    }

    // ==== 主题状态（对齐 Android 版 NeriApp 的主题接线）====
    var themeSettings by remember { mutableStateOf(playerStore.loadThemeSettings()) }
    LaunchedEffect(playerStore) {
        snapshotFlow { themeSettings }
            .drop(1)
            .debounce(500)
            .collectLatest { settings ->
                withContext(Dispatchers.IO) { playerStore.saveThemeSettings(settings) }
            }
    }

    var showNowPlaying by remember { mutableStateOf(false) }
    val displayCoverUrl = currentSong?.customCoverUrl ?: currentSong?.coverUrl

    // 封面动态取色：与 Android 版一致，播放页种子色跟随当前封面
    var coverSeedHex by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(displayCoverUrl, themeSettings.dynamicColor) {
        if (!themeSettings.dynamicColor || displayCoverUrl.isNullOrBlank()) {
            coverSeedHex = null
            return@LaunchedEffect
        }
        CoverArtColorCache.getOrLoad(displayCoverUrl)?.let { coverSeedHex = it.seedHex }
    }

    val isPlaybackWaiting = playbackInfo.playWhenReady &&
        (playbackInfo.playbackState == PlaybackState.STATE_PREPARING ||
            playbackInfo.playbackState == PlaybackState.STATE_BUFFERING)
    val themePaletteStyle = paletteStyleFromName(themeSettings.paletteStyle)

    // ==== 平台账号与歌曲操作回调（媒体库与探索页共用）====
    val importNeteaseCookiesAction: suspend (Map<String, String>) -> Result<Unit> = { cookies ->
        runCatching {
            neteaseService.setLoginCookies(cookies)
            neteaseService.warmUpSession()
            check(neteaseService.isLoggedIn()) { "Cookie 中缺少有效的 MUSIC_U" }
            withContext(Dispatchers.IO) {
                playerStore.saveNeteaseCookies(neteaseService.getCookies())
            }
            neteaseLoggedIn = true
        }
    }
    val neteaseQrAuthenticatedAction: suspend (Map<String, String>) -> Unit = { cookies ->
        neteaseService.setLoginCookies(cookies)
        withContext(Dispatchers.IO) {
            playerStore.saveNeteaseCookies(neteaseService.getCookies())
        }
        neteaseLoggedIn = true
    }
    val neteaseLogoutAction: suspend () -> Unit = {
        neteaseService.logout()
        withContext(Dispatchers.IO) { playerStore.saveNeteaseCookies(emptyMap()) }
        neteaseLoggedIn = false
    }
    val importBilibiliCookiesAction: suspend (Map<String, String>) -> Result<Unit> = { cookies ->
        val previousCookies = bilibiliService.getCookies()
        runCatching {
            bilibiliService.setCookies(cookies)
            check(bilibiliService.hasLoginCookies()) { "Cookie 中缺少有效的 SESSDATA" }
            withContext(Dispatchers.IO) {
                playerStore.saveBilibiliCookies(bilibiliService.getCookies())
            }
            bilibiliHasCookies = true
        }.onFailure { bilibiliService.setCookies(previousCookies) }
    }
    val clearBilibiliCookiesAction: suspend () -> Unit = {
        bilibiliService.clearCookies()
        withContext(Dispatchers.IO) {
            playerStore.saveBilibiliCookies(emptyMap())
        }
        bilibiliHasCookies = false
    }
    val importYouTubeCookiesAction: suspend (Map<String, String>) -> Result<Unit> = { cookies ->
        val previousAuth = youtubeService.getAuth()
        runCatching {
            youtubeService.setCookies(cookies)
            check(youtubeService.isLoggedIn()) { "未检测到有效的 YouTube 登录 Cookie" }
            withContext(Dispatchers.IO) {
                playerStore.saveYouTubeAuth(youtubeService.getAuth())
            }
            youtubeHasCookies = true
        }.onFailure { youtubeService.setAuth(previousAuth) }
    }
    val importYouTubeAuthAction: suspend (api.youtube.YouTubeAuthBundle) -> Result<Unit> = { auth ->
        val previousAuth = youtubeService.getAuth()
        runCatching {
            youtubeService.setAuth(auth)
            check(youtubeService.isLoggedIn()) { "Chrome 未捕获到可用的 YouTube 会话" }
            withContext(Dispatchers.IO) {
                playerStore.saveYouTubeAuth(youtubeService.getAuth())
            }
            youtubeHasCookies = true
        }.onFailure { youtubeService.setAuth(previousAuth) }
    }
    val clearYouTubeCookiesAction: suspend () -> Unit = {
        youtubeService.clearCookies()
        withContext(Dispatchers.IO) { playerStore.saveYouTubeAuth(api.youtube.YouTubeAuthBundle()) }
        youtubeHasCookies = false
    }
    val favoriteSongAction: suspend (model.SongItem) -> Unit = { song ->
        val favorites = playlists.firstOrNull { it.id == FAVORITES_PLAYLIST_ID }
            ?: Playlist(FAVORITES_PLAYLIST_ID, "我喜欢的音乐", modifiedAt = System.currentTimeMillis())
        replacePlaylist(favorites.addSong(song, System.currentTimeMillis()))
    }
    val downloadSongAction: suspend (model.SongItem) -> Result<Unit> = { song ->
        runCatching {
            downloadManager.enqueue(song)
            Unit
        }
    }

    NeriTheme(
        followSystemDark = themeSettings.followSystemDark,
        forceDark = themeSettings.forceDark,
        seedColorHex = themeSettings.seedColorHex,
        paletteStyle = themePaletteStyle
    ) {
        Box(
            modifier = androidx.compose.ui.Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            Row(modifier = androidx.compose.ui.Modifier.fillMaxSize()) {
                NeriNavigationRail(
                    currentScreen = currentScreen,
                    onScreenSelected = { currentScreen = it },
                    modifier = androidx.compose.ui.Modifier.fillMaxHeight()
                )

                Box(modifier = androidx.compose.ui.Modifier.weight(1f).fillMaxHeight()) {
                    AnimatedContent(
                        targetState = currentScreen,
                        modifier = androidx.compose.ui.Modifier.fillMaxSize(),
                        label = "screen_transition",
                        transitionSpec = {
                            (scaleIn(
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                    stiffness = Spring.StiffnessLow
                                ),
                                initialScale = 0.85f
                            ) + fadeIn(animationSpec = tween(300, easing = EaseInOutCubic)))
                                .togetherWith(
                                    scaleOut(
                                        animationSpec = tween(200, easing = EaseInOutCubic),
                                        targetScale = 0.95f
                                    ) + fadeOut(animationSpec = tween(200, easing = EaseInOutCubic))
                                )
                        }
                    ) { screen ->
                        Box(modifier = androidx.compose.ui.Modifier.fillMaxSize()) {
                            when (screen) {
                                Screen.Home -> HomeScreen(
                                    playlists = playlists,
                                    history = playbackHistory,
                                    onPlayPlaylist = { playlistId, index ->
                                        playlists.firstOrNull { it.id == playlistId }?.let { playlist ->
                                            playerManager.playQueue(playlist.songs, index)
                                        }
                                    },
                                    onPlayHistory = { entry -> playerManager.play(entry.toSongItem()) },
                                    onOpenPlaylists = { currentScreen = Screen.Library }
                                )

                                Screen.Library -> LibraryHubScreen(
                                    localSongs = localSongs,
                                    playlists = playlists,
                                    history = playbackHistory,
                                    playbackStats = playbackStats,
                                    downloadedSongs = localSongs.filter {
                                        it.channelId == AudioDownloadManager.DOWNLOAD_CHANNEL_ID
                                    },
                                    downloadTasks = downloadTasks,
                                    playerReady = playerReady,
                                    onFilesSelected = { files ->
                                        val existingPaths = localSongs.mapNotNull { it.localFilePath }.toSet()
                                        localSongs.addAll(
                                            files
                                                .map { file ->
                                                    file.toLocalSongItem().let {
                                                        if (it.addedAt > 0L) it else it.copy(addedAt = System.currentTimeMillis())
                                                    }
                                                }
                                                .filter { it.localFilePath !in existingPaths }
                                        )
                                    },
                                    onPlayAllLocal = { playerManager.playQueue(localSongs.toList()) },
                                    onPlayLocal = { index -> playerManager.playQueue(localSongs.toList(), index) },
                                    onToggleFavorite = ::toggleFavorite,
                                    onPlayPlaylist = { playlistId, index ->
                                        playlists.firstOrNull { it.id == playlistId }?.let { playlist ->
                                            playerManager.playQueue(playlist.songs, index)
                                        }
                                    },
                                    onCreatePlaylist = { name ->
                                        var id = System.currentTimeMillis().coerceAtLeast(1L)
                                        while (playlists.any { it.id == id }) id += 1L
                                        playlists.add(Playlist(id, name, modifiedAt = System.currentTimeMillis()))
                                    },
                                    onRenamePlaylist = { id, name ->
                                        if (id != FAVORITES_PLAYLIST_ID) playlists.firstOrNull { it.id == id }?.let {
                                            replacePlaylist(it.copy(name = name, modifiedAt = System.currentTimeMillis()))
                                        }
                                    },
                                    onDeletePlaylist = { id ->
                                        if (id != FAVORITES_PLAYLIST_ID && playlists.removeAll { it.id == id }) {
                                            syncTombstones.addOrReplace(
                                                SyncTombstone(
                                                    SyncEntityType.PLAYLIST,
                                                    id.toString(),
                                                    System.currentTimeMillis(),
                                                    defaultDeviceId,
                                                    UUID.randomUUID().toString()
                                                )
                                            )
                                            persistSyncStateNow()
                                        }
                                    },
                                    onAddSongToPlaylist = ::addSongToPlaylist,
                                    onRemoveSongFromPlaylist = ::removeSongFromPlaylist,
                                    onPlayHistory = { entry -> playerManager.play(entry.toSongItem()) },
                                    onRemoveHistory = { entry ->
                                        if (playbackHistory.remove(entry)) {
                                            syncTombstones.addOrReplace(
                                                SyncTombstone(
                                                    SyncEntityType.HISTORY,
                                                    entry.syncEventKey(),
                                                    System.currentTimeMillis(),
                                                    defaultDeviceId,
                                                    UUID.randomUUID().toString()
                                                )
                                            )
                                            persistSyncStateNow()
                                        }
                                    },
                                    onClearHistory = {
                                        val deletedAt = System.currentTimeMillis()
                                        playbackHistory.forEach { entry ->
                                            syncTombstones.addOrReplace(
                                                SyncTombstone(
                                                    SyncEntityType.HISTORY,
                                                    entry.syncEventKey(),
                                                    deletedAt,
                                                    defaultDeviceId,
                                                    UUID.randomUUID().toString()
                                                )
                                            )
                                        }
                                        playbackHistory.clear()
                                        persistSyncStateNow()
                                    },
                                    onPlayStatsSong = playerManager::play,
                                    onPlayDownloaded = playerManager::play,
                                    onCancelDownload = downloadManager::cancel,
                                    onRetryDownload = downloadManager::retry,
                                    onDeleteDownload = ::deleteDownloadTask,
                                    onDeleteDownloadedSong = ::deleteDownloadedSong,
                                    platformTabs = listOf<Pair<String, @Composable () -> Unit>>(
                                        "网易云" to {
                                            NeteaseSourceScreen(
                                                service = neteaseService,
                                                bilibiliFallbackService = bilibiliService,
                                                playerManager = playerManager,
                                                playerReady = playerReady,
                                                isLoggedIn = neteaseLoggedIn,
                                                onImportCookies = importNeteaseCookiesAction,
                                                onQrAuthenticated = neteaseQrAuthenticatedAction,
                                                onFavoriteSong = favoriteSongAction,
                                                playlists = playlists.filterNot { it.id == FAVORITES_PLAYLIST_ID },
                                                onAddSongToPlaylist = ::addSongToPlaylist,
                                                onDownloadSong = downloadSongAction,
                                                onLogout = neteaseLogoutAction
                                            )
                                        },
                                        "YouTube" to {
                                            YouTubeSourceScreen(
                                                service = youtubeService,
                                                playerManager = playerManager,
                                                playerReady = playerReady,
                                                hasCookies = youtubeHasCookies,
                                                onImportCookies = importYouTubeCookiesAction,
                                                onImportAuth = importYouTubeAuthAction,
                                                onClearCookies = clearYouTubeCookiesAction,
                                                onFavoriteSong = favoriteSongAction,
                                                playlists = playlists.filterNot { it.id == FAVORITES_PLAYLIST_ID },
                                                onAddSongToPlaylist = ::addSongToPlaylist,
                                                onDownloadSong = downloadSongAction
                                            )
                                        },
                                        "哔哩哔哩" to {
                                            BilibiliSourceScreen(
                                                service = bilibiliService,
                                                playerManager = playerManager,
                                                playerReady = playerReady,
                                                hasCookies = bilibiliHasCookies,
                                                onImportCookies = importBilibiliCookiesAction,
                                                onClearCookies = clearBilibiliCookiesAction,
                                                onFavoriteSong = favoriteSongAction,
                                                playlists = playlists.filterNot { it.id == FAVORITES_PLAYLIST_ID },
                                                onAddSongToPlaylist = ::addSongToPlaylist,
                                                onDownloadSong = downloadSongAction
                                            )
                                        }
                                    )
                                )

                                Screen.Explore -> OnlineSourcesScreen(
                                    neteaseService = neteaseService,
                                    bilibiliService = bilibiliService,
                                    youtubeService = youtubeService,
                                    playerManager = playerManager,
                                    playerReady = playerReady,
                                    neteaseLoggedIn = neteaseLoggedIn,
                                    bilibiliHasCookies = bilibiliHasCookies,
                                    youtubeHasCookies = youtubeHasCookies,
                                    onImportNeteaseCookies = importNeteaseCookiesAction,
                                    onNeteaseQrAuthenticated = neteaseQrAuthenticatedAction,
                                    onNeteaseLogout = neteaseLogoutAction,
                                    onImportBilibiliCookies = importBilibiliCookiesAction,
                                    onClearBilibiliCookies = clearBilibiliCookiesAction,
                                    onImportYouTubeCookies = importYouTubeCookiesAction,
                                    onImportYouTubeAuth = importYouTubeAuthAction,
                                    onClearYouTubeCookies = clearYouTubeCookiesAction,
                                    onFavoriteSong = favoriteSongAction,
                                    playlists = playlists.filterNot { it.id == FAVORITES_PLAYLIST_ID },
                                    onAddSongToPlaylist = ::addSongToPlaylist,
                                    onDownloadSong = downloadSongAction
                                )
                                Screen.Queue -> QueueScreen(
                                    songs = queue,
                                    currentIndex = playbackInfo.currentIndex,
                                    shuffleEnabled = playbackInfo.shuffleEnabled,
                                    repeatMode = playbackInfo.repeatMode,
                                    onPlaySong = playerManager::playFromQueue,
                                    onRemoveSong = playerManager::removeFromQueue,
                                    onMoveSong = playerManager::moveQueueItem,
                                    onClearQueue = playerManager::clearQueue,
                                    onToggleShuffle = playerManager::toggleShuffle,
                                    onCycleRepeatMode = playerManager::cycleRepeatMode
                                )
                                Screen.ListenTogether -> ListenTogetherScreen(
                                    sessionManager = listenTogetherSessionManager,
                                    controller = listenTogetherController,
                                    settings = listenTogetherSettings,
                                    onSettingsChanged = { settings ->
                                        listenTogetherSettings = settings
                                        playerStore.saveListenTogetherSettings(settings)
                                    },
                                    pendingInvite = pendingListenTogetherInvite,
                                    onInviteConsumed = { pendingListenTogetherInvite = null }
                                )
                                Screen.Settings -> AppSettingsScreen(
                                    themeSettings = themeSettings,
                                    onThemeSettingsChanged = { themeSettings = it },
                                    audioSettings = audioSettings,
                                    onAudioSettingsChanged = { settings ->
                                        audioSettings = settings
                                        if (playerReady) {
                                            playerManager.setSpeed(settings.speed)
                                            playerManager.setEqualizerEnabled(settings.equalizerEnabled)
                                            if (settings.equalizerEnabled) {
                                                playerManager.setEqualizerBands(settings.equalizerBands)
                                            }
                                        }
                                    },
                                    syncSettings = syncSettings,
                                    defaultDeviceId = syncSettings?.deviceId ?: defaultDeviceId,
                                    onSaveSync = { settings ->
                                        withContext(Dispatchers.IO) { playerStore.saveSyncSettings(settings) }
                                        syncSettings = settings
                                    },
                                    onSync = { settings ->
                                        runCatching {
                                            val localState = LibrarySyncState(
                                                songs = localSongs.toList(),
                                                playlists = playlists.toList(),
                                                history = playbackHistory.toList(),
                                                playbackStats = statsTracker.statsFlow.value,
                                                statsByDevice = statsByDevice,
                                                tombstones = syncTombstones.toList()
                                            )
                                            val outcome = when (settings.provider) {
                                                SyncProviderType.GITHUB -> {
                                                    val repository = resolveGitHubRepository(
                                                        token = settings.githubToken,
                                                        preferredOwner = settings.githubOwner,
                                                        preferredRepository = settings.githubRepository
                                                    )
                                                    val resolvedSettings = settings.copy(
                                                        githubOwner = repository.owner,
                                                        githubRepository = repository.repository,
                                                        githubBranch = repository.defaultBranch,
                                                        githubPath = "backup.json"
                                                    )
                                                    withContext(Dispatchers.IO) {
                                                        playerStore.saveSyncSettings(resolvedSettings)
                                                    }
                                                    syncSettings = resolvedSettings
                                                    val transport = AndroidGitHubSyncTransport(
                                                        owner = repository.owner,
                                                        repository = repository.repository,
                                                        branch = repository.defaultBranch,
                                                        token = settings.githubToken
                                                    )
                                                    try {
                                                        AndroidLibrarySyncCoordinator(
                                                            transport = transport,
                                                            deviceId = settings.deviceId
                                                        ).synchronize(localState)
                                                    } finally {
                                                        transport.close()
                                                    }
                                                }

                                                SyncProviderType.WEBDAV -> {
                                                    val transport = WebDavSyncTransport(
                                                        serverUrl = settings.webDavServerUrl,
                                                        remotePath = settings.webDavPath,
                                                        username = settings.webDavUsername,
                                                        password = settings.webDavPassword
                                                    )
                                                    try {
                                                        LibrarySyncCoordinator(
                                                            transport = transport,
                                                            deviceId = settings.deviceId
                                                        ).synchronize(localState)
                                                    } finally {
                                                        transport.close()
                                                    }
                                                }
                                            }
                                            run {
                                                localSongs.clear()
                                                localSongs.addAll(outcome.songs)
                                                playlists.clear()
                                                playlists.addAll(outcome.playlists)
                                                if (playlists.none { it.id == FAVORITES_PLAYLIST_ID }) {
                                                    playlists += Playlist(
                                                        FAVORITES_PLAYLIST_ID,
                                                        "我喜欢的音乐",
                                                        modifiedAt = System.currentTimeMillis()
                                                    )
                                                }
                                                playbackHistory.clear()
                                                playbackHistory.addAll(outcome.history)
                                                statsTracker.restore(outcome.playbackStats)
                                                statsByDevice = outcome.statsByDevice
                                                syncTombstones.clear()
                                                syncTombstones.addAll(outcome.tombstones)
                                                withContext(Dispatchers.IO) {
                                                    playerStore.saveLibrary(outcome.songs)
                                                    playerStore.savePlaylists(playlists.toList())
                                                    playerStore.savePlaybackHistory(outcome.history)
                                                    playerStore.savePlaybackStats(outcome.playbackStats)
                                                    playerStore.saveSyncedState(
                                                        LibrarySyncState(
                                                            outcome.songs,
                                                            playlists.toList(),
                                                            outcome.history,
                                                            outcome.playbackStats,
                                                            outcome.statsByDevice,
                                                            outcome.tombstones
                                                        )
                                                    )
                                                }
                                                outcome
                                            }
                                        }
                                    },
                                    listenTogetherSettings = listenTogetherSettings,
                                    listenTogetherSessionActive = listenTogetherSession.roomId != null,
                                    onListenTogetherSettingsChanged = { settings ->
                                        listenTogetherSettings = settings
                                        playerStore.saveListenTogetherSettings(settings)
                                    },
                                    onResetListenTogetherIdentity = {
                                        if (listenTogetherSessionManager.sessionStateFlow.value.roomId == null) {
                                            listenTogetherSettings = playerStore.resetListenTogetherIdentity(
                                                listenTogetherSettings
                                            )
                                        }
                                    },
                                    onTestListenTogetherServer = listenTogetherSessionManager::testServerAvailability
                                )
                            }
                        }
                    }

                    // MiniPlayer 吸底：Android 版 NeriMiniPlayer 式样与出入场动画
                    androidx.compose.animation.AnimatedVisibility(
                        visible = currentSong != null && !showNowPlaying,
                        modifier = androidx.compose.ui.Modifier.align(Alignment.BottomCenter),
                        enter = slideInVertically(
                            animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                            initialOffsetY = { it / 2 }
                        ) + fadeIn(animationSpec = tween(durationMillis = 180)),
                        exit = slideOutVertically(
                            animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                            targetOffsetY = { it / 2 }
                        ) + fadeOut(animationSpec = tween(durationMillis = 120))
                    ) {
                        NeriMiniPlayer(
                            title = currentSong?.let { (it.customName ?: it.name).ifBlank { "未知歌曲" } }
                                ?: "未在播放",
                            artist = currentSong?.let { (it.customArtist ?: it.artist).ifBlank { "未知艺术家" } }
                                ?: "从媒体库中选择歌曲",
                            coverUrl = displayCoverUrl,
                            isPlaying = playbackInfo.isPlaying,
                            positionMs = playbackInfo.positionMs,
                            durationMs = playbackInfo.durationMs,
                            playPauseEnabled = playerReady && currentSong != null,
                            isPlaybackWaiting = isPlaybackWaiting,
                            onPlayPause = playerManager::togglePlayPause,
                            onPrevious = playerManager::previous,
                            onNext = playerManager::next,
                            onExpand = { showNowPlaying = true },
                            modifier = androidx.compose.ui.Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = androidx.compose.ui.Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 80.dp)
            )

            // 正在播放全屏覆盖层：Android 版行为（底部滑入 + 强制深色 + 封面取色 + 流体背景）
            AnimatedVisibility(
                visible = showNowPlaying,
                enter = slideInVertically(
                    animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing),
                    initialOffsetY = { fullHeight -> fullHeight }
                ) + fadeIn(animationSpec = tween(durationMillis = 150)),
                exit = slideOutVertically(
                    animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing),
                    targetOffsetY = { fullHeight -> fullHeight }
                ) + fadeOut(animationSpec = tween(durationMillis = 150))
            ) {
                val effectiveSeedHex = if (themeSettings.dynamicColor) {
                    coverSeedHex ?: themeSettings.seedColorHex
                } else {
                    themeSettings.seedColorHex
                }
                NeriTheme(
                    followSystemDark = false,
                    forceDark = true,
                    seedColorHex = effectiveSeedHex,
                    paletteStyle = themePaletteStyle
                ) {
                    Box(
                        modifier = androidx.compose.ui.Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                    ) {
                        if (themeSettings.nowPlayingDynamicBackground) {
                            HyperBackground(
                                modifier = androidx.compose.ui.Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { alpha = 0.80f },
                                isDark = true,
                                coverUrl = displayCoverUrl
                            )
                        }
                        NowPlayingScreen(
                            song = currentSong,
                            playbackInfo = playbackInfo,
                            onSeekTo = playerManager::seekTo,
                            onOpenListenTogether = {
                                showNowPlaying = false
                                currentScreen = Screen.ListenTogether
                            },
                            isFavorite = currentSong?.let { song ->
                                playlists.firstOrNull { it.id == FAVORITES_PLAYLIST_ID }?.containsSong(song) == true
                            } == true,
                            onToggleFavorite = { currentSong?.let(::toggleFavorite) },
                            onDownload = { currentSong?.let { downloadManager.enqueue(it) } },
                            onOpenQueue = {
                                showNowPlaying = false
                                currentScreen = Screen.Queue
                            },
                            onPlayPause = playerManager::togglePlayPause,
                            onPrevious = playerManager::previous,
                            onNext = playerManager::next,
                            onVolumeChange = { volume ->
                                val normalized = (volume * 100).toInt().coerceIn(0, 100)
                                audioSettings = audioSettings.copy(volume = normalized)
                                playerManager.setVolume(normalized)
                            },
                            onToggleShuffle = playerManager::toggleShuffle,
                            onCycleRepeatMode = playerManager::cycleRepeatMode,
                            onLyricOffsetChange = { offset ->
                                currentSong?.let { updateCurrentSongMetadata(it.copy(userLyricOffsetMs = offset)) }
                            },
                            onLyricsChanged = { lyric, translation, romanization ->
                                currentSong?.let {
                                    updateCurrentSongMetadata(
                                        it.copy(
                                            matchedLyric = lyric,
                                            matchedTranslatedLyric = translation,
                                            matchedRomanizedLyric = romanization
                                        )
                                    )
                                }
                            },
                            onNavigateUp = { showNowPlaying = false }
                        )
                    }
                }
            }
        }
    }
}

private data class RestoredPlayerData(
    val library: persistence.LocalLibrarySnapshot,
    val queue: PlaybackQueueSnapshot,
    val playlists: PlaylistsSnapshot,
    val history: PlaybackHistorySnapshot,
    val downloads: DownloadTasksSnapshot,
    val stats: PlaybackStatsSnapshot,
    val audioSettings: AudioSettings,
    val listenTogetherSettings: ListenTogetherSettings,
    val syncedState: persistence.SyncedStateSnapshot?
)

private data class SyncMutableSnapshot(
    val songs: List<model.SongItem>,
    val playlists: List<Playlist>,
    val history: List<PlayedEntry>,
    val statsByDevice: List<SyncDevicePlaybackStats>,
    val tombstones: List<SyncTombstone>
)

private fun MutableList<SyncTombstone>.addOrReplace(tombstone: SyncTombstone) {
    removeAll { it.entityType == tombstone.entityType && it.entityKey == tombstone.entityKey }
    add(tombstone)
}

private const val MAX_HISTORY_ENTRIES = 1_000

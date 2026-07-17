package persistence

import api.youtube.YouTubeAuthBundle
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import moe.ouom.neriplayer.desktop.download.DownloadTask
import model.SongItem
import model.PlayedEntry
import model.Playlist
import model.PlaybackStats
import model.withoutEphemeralStream
import player.RepeatMode
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlin.io.path.exists
import sync.LibrarySyncState
import sync.SyncDevicePlaybackStats
import sync.SyncTombstone
import listentogether.DEFAULT_LISTEN_TOGETHER_BASE_URL
import listentogether.resolveListenTogetherBaseUrl
import listentogether.sanitizeListenTogetherNickname

const val CURRENT_SCHEMA_VERSION = 1

@Serializable
data class LocalLibrarySnapshot(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val songs: List<SongItem> = emptyList()
)

@Serializable
data class PlaybackQueueSnapshot(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val songs: List<SongItem> = emptyList(),
    val currentIndex: Int = -1,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = RepeatMode.OFF,
    val positionMs: Long = 0L
)

@Serializable
data class PlaylistsSnapshot(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val playlists: List<Playlist> = emptyList()
)

@Serializable
data class PlaybackHistorySnapshot(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val entries: List<PlayedEntry> = emptyList()
)

@Serializable
data class DownloadTasksSnapshot(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val tasks: List<DownloadTask> = emptyList()
)

@Serializable
data class PlaybackStatsSnapshot(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val stats: PlaybackStats = PlaybackStats()
)

@Serializable
data class AudioSettings(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val volume: Int = 100,
    val speed: Float = 1f,
    val equalizerEnabled: Boolean = false,
    val equalizerBands: List<Float> = List(10) { 0f },
    val wasapiExclusive: Boolean = false
)

@Serializable
data class ListenTogetherSettings(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val workerBaseUrl: String = DEFAULT_LISTEN_TOGETHER_BASE_URL,
    val userUuid: String = "",
    val nickname: String = "",
    val allowMemberControl: Boolean = true,
    val autoPauseOnMemberChange: Boolean = true,
    val shareAudioLinks: Boolean = true
)

@Serializable
data class SyncedStateSnapshot(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val songs: List<SongItem> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val history: List<PlayedEntry> = emptyList(),
    val playbackStats: PlaybackStats = PlaybackStats(),
    val statsByDevice: List<SyncDevicePlaybackStats> = emptyList(),
    val tombstones: List<SyncTombstone> = emptyList()
) {
    fun toSyncState(): LibrarySyncState = LibrarySyncState(
        songs, playlists, history, playbackStats, statsByDevice, tombstones
    )
}

@Serializable
private data class DeviceIdentitySnapshot(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val deviceId: String
)

@Serializable
private data class ProtectedCookieSnapshot(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val protectedPayload: String = ""
)

@Serializable
private data class CookiePayload(
    val cookies: Map<String, String> = emptyMap()
)

@Serializable
enum class SyncProviderType {
    GITHUB,
    WEBDAV
}

/** 主题外观设置，字段语义与 Android 版 ThemePreferences 对齐 */
@Serializable
data class ThemeSettings(
    val schemaVersion: Int = 1,
    /** 跟随系统深浅色 */
    val followSystemDark: Boolean = true,
    /** 强制深色模式 */
    val forceDark: Boolean = false,
    /** 播放页跟随封面动态取色（对应 Android 版动态取色开关） */
    val dynamicColor: Boolean = true,
    /** 主题种子色（不含 # 前缀的 RRGGBB） */
    val seedColorHex: String = "0061A4",
    /** materialkolor 调色板风格名称 */
    val paletteStyle: String = "TonalSpot",
    /** 播放页动态流体背景 */
    val nowPlayingDynamicBackground: Boolean = true
)

@Serializable
data class SyncSettings(
    val provider: SyncProviderType = SyncProviderType.GITHUB,
    val deviceId: String,
    val githubOwner: String = "",
    val githubRepository: String = "neriplayer-backup",
    val githubBranch: String = "main",
    val githubPath: String = "backup.json",
    val githubToken: String = "",
    val webDavServerUrl: String = "",
    val webDavPath: String = "neriplayer/library.json",
    val webDavUsername: String = "",
    val webDavPassword: String = ""
)

class WindowsPlayerStore(
    private val rootDirectory: Path = defaultRootDirectory(),
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val credentialProtector: CredentialProtector = WindowsCredentialProtector()
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = true
    }
    private val lock = Any()

    fun loadLibrary(): LocalLibrarySnapshot = synchronized(lock) {
        readSnapshot(rootDirectory.resolve(LIBRARY_FILE), LocalLibrarySnapshot())
    }

    fun saveLibrary(songs: List<SongItem>) = synchronized(lock) {
        writeSnapshot(rootDirectory.resolve(LIBRARY_FILE), LocalLibrarySnapshot(songs = songs.map(SongItem::withoutEphemeralStream)))
    }

    fun loadQueue(): PlaybackQueueSnapshot = synchronized(lock) {
        val snapshot = readSnapshot(rootDirectory.resolve(QUEUE_FILE), PlaybackQueueSnapshot())
        snapshot.copy(
            currentIndex = snapshot.currentIndex.coerceIn(-1, snapshot.songs.lastIndex),
            repeatMode = snapshot.repeatMode.takeIf { it in RepeatMode.OFF..RepeatMode.ONE } ?: RepeatMode.OFF,
            positionMs = snapshot.positionMs.coerceAtLeast(0L)
        )
    }

    fun saveQueue(snapshot: PlaybackQueueSnapshot) = synchronized(lock) {
        writeSnapshot(
            rootDirectory.resolve(QUEUE_FILE),
            snapshot.copy(
                schemaVersion = CURRENT_SCHEMA_VERSION,
                songs = snapshot.songs.map(SongItem::withoutEphemeralStream),
                currentIndex = snapshot.currentIndex.coerceIn(-1, snapshot.songs.lastIndex),
                positionMs = snapshot.positionMs.coerceAtLeast(0L)
            )
        )
    }

    fun loadPlaylists(): PlaylistsSnapshot = synchronized(lock) {
        readSnapshot(rootDirectory.resolve(PLAYLISTS_FILE), PlaylistsSnapshot())
    }

    fun savePlaylists(playlists: List<Playlist>) = synchronized(lock) {
        writeSnapshot(
            rootDirectory.resolve(PLAYLISTS_FILE),
            PlaylistsSnapshot(playlists = playlists.map { it.copy(songs = it.songs.map(SongItem::withoutEphemeralStream)) })
        )
    }

    fun loadPlaybackHistory(): PlaybackHistorySnapshot = synchronized(lock) {
        readSnapshot(rootDirectory.resolve(HISTORY_FILE), PlaybackHistorySnapshot())
    }

    fun savePlaybackHistory(entries: List<PlayedEntry>) = synchronized(lock) {
        writeSnapshot(
            rootDirectory.resolve(HISTORY_FILE),
            PlaybackHistorySnapshot(entries = entries.take(MAX_HISTORY_ENTRIES).map { it.withoutEphemeralStream() })
        )
    }

    fun loadDownloadTasks(): DownloadTasksSnapshot = synchronized(lock) {
        readSnapshot(rootDirectory.resolve(DOWNLOADS_FILE), DownloadTasksSnapshot())
    }

    fun saveDownloadTasks(tasks: List<DownloadTask>) = synchronized(lock) {
        writeSnapshot(
            rootDirectory.resolve(DOWNLOADS_FILE),
            DownloadTasksSnapshot(tasks = tasks.map { it.copy(sourceSong = it.sourceSong.withoutEphemeralStream()) })
        )
    }

    fun loadPlaybackStats(): PlaybackStatsSnapshot = synchronized(lock) {
        readSnapshot(rootDirectory.resolve(STATS_FILE), PlaybackStatsSnapshot())
    }

    fun savePlaybackStats(stats: PlaybackStats) = synchronized(lock) {
        writeSnapshot(rootDirectory.resolve(STATS_FILE), PlaybackStatsSnapshot(stats = stats.withoutEphemeralStreams()))
    }

    fun loadAudioSettings(): AudioSettings = synchronized(lock) {
        val loaded = readSnapshot(rootDirectory.resolve(AUDIO_SETTINGS_FILE), AudioSettings())
        loaded.copy(
            volume = loaded.volume.coerceIn(0, 100),
            speed = loaded.speed.coerceIn(0.25f, 4f),
            equalizerBands = loaded.equalizerBands.take(10).map { it.coerceIn(-20f, 20f) }
                .let { it + List((10 - it.size).coerceAtLeast(0)) { 0f } }
        )
    }

    fun saveAudioSettings(settings: AudioSettings) = synchronized(lock) {
        writeSnapshot(
            rootDirectory.resolve(AUDIO_SETTINGS_FILE),
            settings.copy(schemaVersion = CURRENT_SCHEMA_VERSION)
        )
    }

    fun loadListenTogetherSettings(): ListenTogetherSettings = synchronized(lock) {
        val path = rootDirectory.resolve(LISTEN_TOGETHER_FILE)
        val fallbackIdentity = createListenTogetherIdentity()
        val loaded = readSnapshot(
            path,
            ListenTogetherSettings(
                userUuid = fallbackIdentity.first,
                nickname = fallbackIdentity.second
            )
        )
        val userUuid = loaded.userUuid.trim().takeIf { it.isNotBlank() } ?: fallbackIdentity.first
        val nickname = sanitizeListenTogetherNickname(loaded.nickname) ?: fallbackIdentity.second
        val normalized = loaded.copy(
            schemaVersion = CURRENT_SCHEMA_VERSION,
            workerBaseUrl = resolveListenTogetherBaseUrl(loaded.workerBaseUrl),
            userUuid = userUuid,
            nickname = nickname
        )
        if (!path.exists() || normalized != loaded) writeSnapshot(path, normalized)
        normalized
    }

    fun saveListenTogetherSettings(settings: ListenTogetherSettings) = synchronized(lock) {
        val fallbackIdentity = createListenTogetherIdentity()
        writeSnapshot(
            rootDirectory.resolve(LISTEN_TOGETHER_FILE),
            settings.copy(
                schemaVersion = CURRENT_SCHEMA_VERSION,
                workerBaseUrl = resolveListenTogetherBaseUrl(settings.workerBaseUrl),
                userUuid = settings.userUuid.trim().takeIf { it.isNotBlank() } ?: fallbackIdentity.first,
                nickname = sanitizeListenTogetherNickname(settings.nickname) ?: fallbackIdentity.second
            )
        )
    }

    fun resetListenTogetherIdentity(settings: ListenTogetherSettings): ListenTogetherSettings = synchronized(lock) {
        val identity = createListenTogetherIdentity()
        settings.copy(userUuid = identity.first, nickname = identity.second).also(::saveListenTogetherSettings)
    }

    fun loadSyncedState(): SyncedStateSnapshot? = synchronized(lock) {
        val path = rootDirectory.resolve(SYNCED_STATE_FILE)
        if (!path.exists()) return@synchronized null
        readSnapshot(path, SyncedStateSnapshot()).takeIf { path.exists() }
    }

    fun saveSyncedState(state: LibrarySyncState) = synchronized(lock) {
        val sanitized = state.withoutEphemeralStreams()
        writeSnapshot(
            rootDirectory.resolve(SYNCED_STATE_FILE),
            SyncedStateSnapshot(
                songs = sanitized.songs,
                playlists = sanitized.playlists,
                history = sanitized.history,
                playbackStats = sanitized.playbackStats,
                statsByDevice = sanitized.statsByDevice,
                tombstones = sanitized.tombstones
            )
        )
    }

    fun loadOrCreateDeviceId(): String = synchronized(lock) {
        val path = rootDirectory.resolve(DEVICE_FILE)
        if (path.exists()) {
            val restored = readSnapshot(path, DeviceIdentitySnapshot(deviceId = ""))
            if (restored.deviceId.isNotBlank()) return@synchronized restored.deviceId
        }
        val created = UUID.randomUUID().toString()
        writeSnapshot(path, DeviceIdentitySnapshot(deviceId = created))
        created
    }

    fun loadNeteaseCookies(): Map<String, String> = synchronized(lock) {
        loadProtectedCookies(rootDirectory.resolve(NETEASE_AUTH_FILE))
    }

    fun saveNeteaseCookies(cookies: Map<String, String>) = synchronized(lock) {
        saveProtectedCookies(rootDirectory.resolve(NETEASE_AUTH_FILE), cookies)
    }

    fun loadBilibiliCookies(): Map<String, String> = synchronized(lock) {
        loadProtectedCookies(rootDirectory.resolve(BILIBILI_AUTH_FILE))
    }

    fun saveBilibiliCookies(cookies: Map<String, String>) = synchronized(lock) {
        saveProtectedCookies(rootDirectory.resolve(BILIBILI_AUTH_FILE), cookies)
    }

    fun loadYouTubeCookies(): Map<String, String> = synchronized(lock) {
        loadYouTubeAuth().legacyCookieMap()
    }

    fun saveYouTubeCookies(cookies: Map<String, String>) = synchronized(lock) {
        saveYouTubeAuth(YouTubeAuthBundle.fromLegacyCookies(cookies))
    }

    fun loadYouTubeAuth(): YouTubeAuthBundle = synchronized(lock) {
        val path = rootDirectory.resolve(YOUTUBE_AUTH_FILE)
        if (!path.exists()) return@synchronized YouTubeAuthBundle()
        try {
            val snapshot = readSnapshot(path, ProtectedCookieSnapshot())
            if (snapshot.protectedPayload.isBlank()) return@synchronized YouTubeAuthBundle()
            val plainText = credentialProtector.unprotect(snapshot.protectedPayload)
            val restored = runCatching { json.decodeFromString<YouTubeAuthBundle>(plainText) }
                .getOrElse {
                    YouTubeAuthBundle.fromLegacyCookies(
                        json.decodeFromString<CookiePayload>(plainText).cookies,
                        assumeLoggedIn = false
                    )
                }
                .sanitized()
            if (plainText.trimStart().contains("\"cookies\":{") && restored.cookies.isNotEmpty()) {
                saveYouTubeAuth(restored)
            }
            restored
        } catch (_: Exception) {
            preserveCorruptFile(path)
            YouTubeAuthBundle()
        }
    }

    fun saveYouTubeAuth(auth: YouTubeAuthBundle) = synchronized(lock) {
        val path = rootDirectory.resolve(YOUTUBE_AUTH_FILE)
        val sanitized = auth.sanitized()
        if (sanitized.cookies.isEmpty() && sanitized.authorization.isBlank()) {
            Files.deleteIfExists(path)
            return@synchronized
        }
        val plainText = json.encodeToString(sanitized)
        writeSnapshot(
            path,
            ProtectedCookieSnapshot(protectedPayload = credentialProtector.protect(plainText))
        )
    }

    private fun loadProtectedCookies(path: Path): Map<String, String> {
        if (!path.exists()) return emptyMap()

        return try {
            val snapshot = readSnapshot(path, ProtectedCookieSnapshot())
            if (snapshot.protectedPayload.isBlank()) {
                emptyMap()
            } else {
                val plainText = credentialProtector.unprotect(snapshot.protectedPayload)
                json.decodeFromString<CookiePayload>(plainText).cookies
            }
        } catch (_: Exception) {
            preserveCorruptFile(path)
            emptyMap()
        }
    }

    private fun saveProtectedCookies(path: Path, cookies: Map<String, String>) {
        if (cookies.isEmpty()) {
            Files.deleteIfExists(path)
            return
        }

        val plainText = json.encodeToString(CookiePayload(cookies))
        writeSnapshot(
            path,
            ProtectedCookieSnapshot(protectedPayload = credentialProtector.protect(plainText))
        )
    }

    fun loadSyncSettings(): SyncSettings? = synchronized(lock) {
        val path = rootDirectory.resolve(SYNC_FILE)
        if (!path.exists()) return@synchronized null
        try {
            val snapshot = readSnapshot(path, ProtectedCookieSnapshot())
            if (snapshot.protectedPayload.isBlank()) return@synchronized null
            val plainText = credentialProtector.unprotect(snapshot.protectedPayload)
            json.decodeFromString<SyncSettings>(plainText).let { settings ->
                val normalized = if (settings.provider == SyncProviderType.GITHUB) {
                    settings.copy(
                        githubRepository = settings.githubRepository.ifBlank { "neriplayer-backup" },
                        githubPath = "backup.json"
                    )
                } else {
                    settings
                }
                if (normalized != settings) saveSyncSettings(normalized)
                normalized
            }
        } catch (_: Exception) {
            preserveCorruptFile(path)
            null
        }
    }

    fun saveSyncSettings(settings: SyncSettings) = synchronized(lock) {
        val plainText = json.encodeToString(settings)
        writeSnapshot(
            rootDirectory.resolve(SYNC_FILE),
            ProtectedCookieSnapshot(protectedPayload = credentialProtector.protect(plainText))
        )
    }

    fun loadThemeSettings(): ThemeSettings = synchronized(lock) {
        val loaded = readSnapshot(rootDirectory.resolve(THEME_SETTINGS_FILE), ThemeSettings())
        loaded.copy(
            seedColorHex = loaded.seedColorHex
                .removePrefix("#")
                .uppercase()
                .takeIf { it.length == 6 && it.all { ch -> ch.isDigit() || ch in 'A'..'F' } }
                ?: ThemeSettings().seedColorHex
        )
    }

    fun saveThemeSettings(settings: ThemeSettings) = synchronized(lock) {
        writeSnapshot(rootDirectory.resolve(THEME_SETTINGS_FILE), settings)
    }

    private inline fun <reified T> readSnapshot(path: Path, fallback: T): T {
        if (!path.exists()) return fallback

        return try {
            json.decodeFromString<T>(Files.readString(path)).also { snapshot ->
                val version = when (snapshot) {
                    is LocalLibrarySnapshot -> snapshot.schemaVersion
                    is PlaybackQueueSnapshot -> snapshot.schemaVersion
                    is PlaylistsSnapshot -> snapshot.schemaVersion
                    is PlaybackHistorySnapshot -> snapshot.schemaVersion
                    is DownloadTasksSnapshot -> snapshot.schemaVersion
                    is PlaybackStatsSnapshot -> snapshot.schemaVersion
                    is AudioSettings -> snapshot.schemaVersion
                    is ListenTogetherSettings -> snapshot.schemaVersion
                    is SyncedStateSnapshot -> snapshot.schemaVersion
                    is DeviceIdentitySnapshot -> snapshot.schemaVersion
                    is ProtectedCookieSnapshot -> snapshot.schemaVersion
                    else -> CURRENT_SCHEMA_VERSION
                }
                if (version > CURRENT_SCHEMA_VERSION) {
                    throw SerializationException("不支持的数据版本：$version")
                }
            }
        } catch (_: Exception) {
            preserveCorruptFile(path)
            fallback
        }
    }

    private inline fun <reified T> writeSnapshot(path: Path, snapshot: T) {
        Files.createDirectories(rootDirectory)
        val temporaryPath = path.resolveSibling("${path.fileName}.tmp")
        Files.writeString(temporaryPath, json.encodeToString(snapshot))

        try {
            Files.move(
                temporaryPath,
                path,
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temporaryPath, path, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun preserveCorruptFile(path: Path) {
        runCatching {
            val backupPath = path.resolveSibling("${path.fileName}.corrupt.${nowMillis()}")
            Files.move(path, backupPath, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    companion object {
        private const val LIBRARY_FILE = "library.json"
        private const val QUEUE_FILE = "queue.json"
        private const val NETEASE_AUTH_FILE = "auth.json"
        private const val BILIBILI_AUTH_FILE = "bilibili-auth.json"
        private const val YOUTUBE_AUTH_FILE = "youtube-auth.json"
        private const val SYNC_FILE = "sync.json"
        private const val PLAYLISTS_FILE = "playlists.json"
        private const val HISTORY_FILE = "history.json"
        private const val DOWNLOADS_FILE = "downloads.json"
        private const val STATS_FILE = "playback-stats.json"
        private const val AUDIO_SETTINGS_FILE = "audio-settings.json"
        private const val THEME_SETTINGS_FILE = "theme-settings.json"
        private const val LISTEN_TOGETHER_FILE = "listen-together.json"
        private const val SYNCED_STATE_FILE = "synced-state.json"
        private const val DEVICE_FILE = "device.json"
        private const val MAX_HISTORY_ENTRIES = 1_000

        fun defaultRootDirectory(): Path {
            val appData = System.getenv("APPDATA")
                ?.takeIf { it.isNotBlank() }
                ?.let(Path::of)
                ?: Path.of(System.getProperty("user.home"), "AppData", "Roaming")
            return appData.resolve("NeriPlayer")
        }
    }

    private fun createListenTogetherIdentity(): Pair<String, String> {
        val userUuid = UUID.randomUUID().toString()
        val nickname = "Neri${userUuid.filter(Char::isLetterOrDigit).take(6).uppercase()}"
        return userUuid to nickname
    }
}

private fun PlaybackStats.withoutEphemeralStreams(): PlaybackStats = copy(
    tracks = tracks.map { it.copy(song = it.song.withoutEphemeralStream()) }
)

private fun LibrarySyncState.withoutEphemeralStreams(): LibrarySyncState = copy(
    songs = songs.map(SongItem::withoutEphemeralStream),
    playlists = playlists.map { it.copy(songs = it.songs.map(SongItem::withoutEphemeralStream)) },
    history = history.map { it.withoutEphemeralStream() },
    playbackStats = playbackStats.withoutEphemeralStreams(),
    statsByDevice = statsByDevice.map { it.copy(stats = it.stats.withoutEphemeralStreams()) }
)

package persistence

import api.youtube.YouTubeAuthBundle
import api.youtube.YouTubeAuthCookie
import model.SongItem
import model.PlaybackStats
import model.TrackPlaybackStats
import moe.ouom.neriplayer.desktop.download.DownloadStatus
import moe.ouom.neriplayer.desktop.download.DownloadTask
import sync.LibrarySyncState
import sync.SyncEntityType
import sync.SyncTombstone
import player.RepeatMode
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import kotlin.io.path.createTempDirectory
import kotlin.io.path.exists
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WindowsPlayerStoreTest {
    private lateinit var root: Path

    @BeforeTest
    fun setUp() {
        root = createTempDirectory("neriplayer-store-")
    }

    @AfterTest
    fun tearDown() {
        Files.walk(root).use { paths ->
            paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists)
        }
    }

    @Test
    fun `曲库和队列可以完整往返`() {
        val store = WindowsPlayerStore(root)
        val song = testSong()

        store.saveLibrary(listOf(song))
        store.saveQueue(
            PlaybackQueueSnapshot(
                songs = listOf(song),
                currentIndex = 0,
                shuffleEnabled = true,
                repeatMode = RepeatMode.ALL,
                positionMs = 12_345L
            )
        )

        assertEquals(listOf(song), store.loadLibrary().songs)
        assertEquals(
            PlaybackQueueSnapshot(
                songs = listOf(song),
                currentIndex = 0,
                shuffleEnabled = true,
                repeatMode = RepeatMode.ALL,
                positionMs = 12_345L
            ),
            store.loadQueue()
        )
        assertFalse(root.resolve("library.json.tmp").exists())
        assertFalse(root.resolve("queue.json.tmp").exists())
    }

    @Test
    fun `损坏文件会被保留并回退为空状态`() {
        val libraryFile = root.resolve("library.json")
        Files.writeString(libraryFile, "{not-json")
        val store = WindowsPlayerStore(root, nowMillis = { 42L })

        assertTrue(store.loadLibrary().songs.isEmpty())
        assertFalse(libraryFile.exists())
        assertTrue(root.resolve("library.json.corrupt.42").exists())
    }

    @Test
    fun `队列索引和模式会被校正且接受未知字段`() {
        Files.writeString(
            root.resolve("queue.json"),
            """{"schemaVersion":1,"songs":[],"currentIndex":99,"shuffleEnabled":false,"repeatMode":99,"positionMs":-1,"futureField":true}"""
        )

        val snapshot = WindowsPlayerStore(root).loadQueue()

        assertEquals(-1, snapshot.currentIndex)
        assertEquals(RepeatMode.OFF, snapshot.repeatMode)
        assertEquals(0L, snapshot.positionMs)
    }

    @Test
    fun `网易云 Cookie 加密保存且可以恢复`() {
        val protector = testProtector()
        val store = WindowsPlayerStore(root, credentialProtector = protector)
        val cookies = mapOf("MUSIC_U" to "sensitive-cookie", "__csrf" to "csrf-value")

        store.saveNeteaseCookies(cookies)

        assertEquals(cookies, store.loadNeteaseCookies())
        val savedText = Files.readString(root.resolve("auth.json"))
        assertFalse(savedText.contains("sensitive-cookie"))
        assertFalse(savedText.contains("csrf-value"))

        store.saveNeteaseCookies(emptyMap())
        assertFalse(root.resolve("auth.json").exists())
    }

    @Test
    fun `Bilibili Cookie 独立加密保存且可以清除`() {
        val store = WindowsPlayerStore(root, credentialProtector = testProtector())
        val cookies = mapOf("SESSDATA" to "bilibili-secret", "bili_jct" to "csrf-secret")

        store.saveBilibiliCookies(cookies)

        assertEquals(cookies, store.loadBilibiliCookies())
        val savedText = Files.readString(root.resolve("bilibili-auth.json"))
        assertFalse(savedText.contains("bilibili-secret"))
        assertFalse(savedText.contains("csrf-secret"))
        assertFalse(root.resolve("auth.json").exists())

        store.saveBilibiliCookies(emptyMap())
        assertFalse(root.resolve("bilibili-auth.json").exists())
    }

    @Test
    fun `YouTube Cookie 使用独立 DPAPI 载荷文件`() {
        val store = WindowsPlayerStore(root, credentialProtector = testProtector())
        val cookies = mapOf("SAPISID" to "youtube-secret", "SID" to "sid-secret")

        store.saveYouTubeCookies(cookies)

        assertEquals(cookies, store.loadYouTubeCookies())
        val savedText = Files.readString(root.resolve("youtube-auth.json"))
        assertFalse(savedText.contains("youtube-secret"))
        assertFalse(root.resolve("auth.json").exists())
        assertFalse(root.resolve("bilibili-auth.json").exists())
    }

    @Test
    fun `YouTube 结构化鉴权包完整加密恢复`() {
        val store = WindowsPlayerStore(root, credentialProtector = testProtector())
        val auth = YouTubeAuthBundle(
            cookies = listOf(YouTubeAuthCookie("SAPISID", "youtube-secret", ".youtube.com")),
            cookieHeader = "SAPISID=youtube-secret",
            authorization = "SAPISIDHASH secret-auth",
            xGoogAuthUser = "2",
            origin = "https://music.youtube.com",
            userAgent = "Chrome-Test",
            sessionIndex = "2",
            loggedIn = true,
            savedAt = 123L
        )

        store.saveYouTubeAuth(auth)

        assertEquals(auth.sanitized(), store.loadYouTubeAuth())
        val savedText = Files.readString(root.resolve("youtube-auth.json"))
        assertFalse(savedText.contains("youtube-secret"))
        assertFalse(savedText.contains("secret-auth"))
    }

    @Test
    fun `旧版 YouTube Cookie 载荷会迁移为结构化鉴权包`() {
        val protector = testProtector()
        val legacyPayload = protector.protect("""{"cookies":{"SAPISID":"legacy-secret"}}""")
        Files.writeString(
            root.resolve("youtube-auth.json"),
            """{"schemaVersion":1,"protectedPayload":"$legacyPayload"}"""
        )
        val store = WindowsPlayerStore(root, credentialProtector = protector)

        val restored = store.loadYouTubeAuth()

        assertEquals("legacy-secret", restored.legacyCookieMap()["SAPISID"])
        assertFalse(restored.isUsable())
        assertFalse(Files.readString(root.resolve("youtube-auth.json")).contains("legacy-secret"))
    }

    @Test
    fun `同步配置包含凭据但磁盘文件不含明文`() {
        val store = WindowsPlayerStore(root, credentialProtector = testProtector())
        val settings = SyncSettings(
            provider = SyncProviderType.GITHUB,
            deviceId = "device-id",
            githubOwner = "owner",
            githubRepository = "repo",
            githubToken = "github-secret"
        )

        store.saveSyncSettings(settings)

        assertEquals(settings, store.loadSyncSettings())
        val savedText = Files.readString(root.resolve("sync.json"))
        assertFalse(savedText.contains("github-secret"))
    }

    @Test
    fun `旧版 GitHub 配置会迁移到安卓兼容仓库路径`() {
        val store = WindowsPlayerStore(root, credentialProtector = testProtector())
        store.saveSyncSettings(
            SyncSettings(
                deviceId = "device-id",
                githubRepository = "",
                githubPath = "neriplayer/library.json",
                githubToken = "github-secret"
            )
        )

        val migrated = store.loadSyncSettings()!!

        assertEquals("neriplayer-backup", migrated.githubRepository)
        assertEquals("backup.json", migrated.githubPath)
        assertEquals(migrated, store.loadSyncSettings())
    }

    @Test
    fun `一起听设置会生成稳定身份并完整往返`() {
        val store = WindowsPlayerStore(root)
        val generated = store.loadListenTogetherSettings()

        assertTrue(generated.userUuid.isNotBlank())
        assertTrue(generated.nickname.startsWith("Neri"))
        assertEquals(generated, store.loadListenTogetherSettings())

        val changed = generated.copy(
            workerBaseUrl = "https://example.test/worker/",
            nickname = "测试User9",
            allowMemberControl = false,
            autoPauseOnMemberChange = false,
            shareAudioLinks = false
        )
        store.saveListenTogetherSettings(changed)
        assertEquals(changed.copy(workerBaseUrl = "https://example.test/worker"), store.loadListenTogetherSettings())

        val reset = store.resetListenTogetherIdentity(changed)
        assertTrue(reset.userUuid != changed.userUuid)
        assertEquals(reset.userUuid, store.loadListenTogetherSettings().userUuid)
    }

    @Test
    fun `下载任务播放统计和音频设置可以完整往返`() {
        val store = WindowsPlayerStore(root)
        val song = testSong()
        val task = DownloadTask(
            id = "task-1",
            sourceSong = song,
            status = DownloadStatus.FAILED,
            targetPath = root.resolve("song.mp3").toString(),
            temporaryPath = root.resolve("song.part").toString(),
            createdAt = 1L,
            updatedAt = 2L
        )
        val stats = PlaybackStats(
            tracks = listOf(TrackPlaybackStats("local:test", song, playCount = 2L, listenedMs = 3_000L))
        )
        val audio = AudioSettings(
            volume = 37,
            speed = 1.5f,
            equalizerEnabled = true,
            equalizerBands = listOf(3f),
            wasapiExclusive = true
        )

        store.saveDownloadTasks(listOf(task))
        store.savePlaybackStats(stats)
        store.saveAudioSettings(audio)

        assertEquals(listOf(task), store.loadDownloadTasks().tasks)
        assertEquals(stats, store.loadPlaybackStats().stats)
        val restoredAudio = store.loadAudioSettings()
        assertEquals(37, restoredAudio.volume)
        assertEquals(1.5f, restoredAudio.speed)
        assertEquals(true, restoredAudio.equalizerEnabled)
        assertEquals(10, restoredAudio.equalizerBands.size)
        assertEquals(3f, restoredAudio.equalizerBands.first())
        assertEquals(true, restoredAudio.wasapiExclusive)
    }

    @Test
    fun `旧版音频设置使用默认音量且越界值会被校正`() {
        val settingsFile = root.resolve("audio-settings.json")
        Files.writeString(settingsFile, """{"schemaVersion":1,"speed":1.25}""")
        val store = WindowsPlayerStore(root)

        assertEquals(100, store.loadAudioSettings().volume)

        store.saveAudioSettings(AudioSettings(volume = -10))
        assertEquals(0, store.loadAudioSettings().volume)

        store.saveAudioSettings(AudioSettings(volume = 150))
        assertEquals(100, store.loadAudioSettings().volume)
    }

    @Test
    fun `聚合同步状态原子保存且设备 ID 稳定`() {
        val store = WindowsPlayerStore(root)
        val state = LibrarySyncState(
            songs = listOf(testSong()),
            tombstones = listOf(SyncTombstone(SyncEntityType.PLAYLIST, "9", 10L, "device", "tombstone"))
        )

        store.saveSyncedState(state)

        assertEquals(state, store.loadSyncedState()?.toSyncState())
        assertFalse(root.resolve("synced-state.json.tmp").exists())
        val deviceId = store.loadOrCreateDeviceId()
        assertTrue(deviceId.isNotBlank())
        assertEquals(deviceId, store.loadOrCreateDeviceId())
    }

    @Test
    fun `临时签名流地址不会写入持久化文件`() {
        val store = WindowsPlayerStore(root)
        val secretUrl = "https://audio.example.test/stream?signature=secret-token"
        val song = testSong().copy(
            channelId = "youtube",
            audioId = "video",
            sourceStableKey = "youtube:video",
            streamUrl = secretUrl,
            streamExpiresAt = 9_999L
        )

        store.saveLibrary(listOf(song))
        store.saveQueue(PlaybackQueueSnapshot(songs = listOf(song)))
        store.savePlaylists(listOf(model.Playlist(1L, "歌单", listOf(song), 1L)))
        store.saveDownloadTasks(
            listOf(
                DownloadTask("task", song, DownloadStatus.FAILED, targetPath = root.resolve("x").toString(), temporaryPath = root.resolve("x.part").toString(), createdAt = 1L, updatedAt = 1L)
            )
        )
        store.saveSyncedState(LibrarySyncState(songs = listOf(song)))

        Files.list(root).use { files ->
            files.filter { Files.isRegularFile(it) }.forEach { path ->
                assertFalse(Files.readString(path).contains("secret-token"), path.fileName.toString())
            }
        }
        assertEquals(null, store.loadLibrary().songs.single().streamUrl)
    }

    private fun testProtector() = object : CredentialProtector {
        override fun protect(plainText: String): String = Base64.getEncoder()
            .encodeToString(plainText.reversed().encodeToByteArray())

        override fun unprotect(protectedText: String): String = Base64.getDecoder()
            .decode(protectedText)
            .decodeToString()
            .reversed()
    }

    private fun testSong() = SongItem(
        id = 1L,
        name = "测试歌曲",
        artist = "测试艺术家",
        album = "测试专辑",
        albumId = 2L,
        durationMs = 180_000L,
        coverUrl = null,
        mediaUri = "file:///C:/Music/test.mp3",
        localFileName = "test.mp3",
        localFilePath = "C:\\Music\\test.mp3",
        sourceStableKey = "local:C:\\Music\\test.mp3"
    )
}

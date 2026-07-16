package moe.ouom.neriplayer.desktop.download

import api.bili.BiliService
import api.youtube.YouTubeService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import model.SongItem
import model.playlistIdentityKey
import player.BILIBILI_CHANNEL_ID
import player.YOUTUBE_CHANNEL_ID
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.Duration
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

@Serializable
enum class DownloadStatus {
    QUEUED,
    RUNNING,
    COMPLETED,
    FAILED,
    CANCELED
}

@Serializable
data class DownloadTask(
    val id: String,
    val sourceSong: SongItem,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val targetPath: String,
    val temporaryPath: String,
    val attempt: Int = 1,
    val errorMessage: String? = null,
    val createdAt: Long,
    val updatedAt: Long
) {
    val progress: Float
        get() = if (totalBytes > 0L) (bytesDownloaded.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
}

class AudioDownloadManager(
    private val downloadDirectory: Path = defaultDownloadDirectory(),
    private val nowMillis: () -> Long = System::currentTimeMillis
) : AutoCloseable {
    private val httpClient = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NORMAL)
        .connectTimeout(Duration.ofSeconds(20))
        .build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<String, Job>()
    private val taskLock = Any()
    private val _tasksFlow = MutableStateFlow<List<DownloadTask>>(emptyList())
    private val _completedFlow = MutableSharedFlow<SongItem>(extraBufferCapacity = 8)
    private var onlineSongResolver: (suspend (SongItem) -> SongItem)? = null

    val tasksFlow: StateFlow<List<DownloadTask>> = _tasksFlow.asStateFlow()
    val completedFlow: SharedFlow<SongItem> = _completedFlow.asSharedFlow()

    fun setOnlineSongResolver(resolver: (suspend (SongItem) -> SongItem)?) {
        onlineSongResolver = resolver
    }

    fun restore(tasks: List<DownloadTask>) {
        val now = nowMillis()
        _tasksFlow.value = tasks.filter { task ->
            isManagedPath(Path.of(task.targetPath)) && isManagedPath(Path.of(task.temporaryPath))
        }.map { task ->
            if (task.status == DownloadStatus.RUNNING || task.status == DownloadStatus.QUEUED) {
                task.copy(
                    status = DownloadStatus.FAILED,
                    errorMessage = "应用退出前下载未完成，可点击重试",
                    updatedAt = now
                )
            } else {
                task
            }
        }
    }

    fun enqueue(song: SongItem): String {
        requireNotNull(song.streamUrl ?: song.mediaUri) { "歌曲缺少下载地址" }
        val identity = song.playlistIdentityKey()
        synchronized(taskLock) { _tasksFlow.value }.firstOrNull { existing ->
            existing.sourceSong.playlistIdentityKey() == identity && when (existing.status) {
                DownloadStatus.QUEUED, DownloadStatus.RUNNING -> true
                DownloadStatus.COMPLETED -> Files.isRegularFile(Path.of(existing.targetPath))
                else -> false
            }
        }?.let { return it.id }

        val id = UUID.randomUUID().toString()
        val (target, temporary) = buildPaths(song, id)
        val now = nowMillis()
        val task = DownloadTask(
            id = id,
            sourceSong = song,
            targetPath = target.toString(),
            temporaryPath = temporary.toString(),
            createdAt = now,
            updatedAt = now
        )
        updateTask(task)
        launch(task.id)
        return id
    }

    fun cancel(taskId: String) {
        jobs.remove(taskId)?.cancel()
        findTask(taskId)?.let { task ->
            deleteIfManaged(Path.of(task.temporaryPath))
            updateTask(
                task.copy(
                    status = DownloadStatus.CANCELED,
                    errorMessage = null,
                    updatedAt = nowMillis()
                )
            )
        }
    }

    fun retry(taskId: String) {
        val task = findTask(taskId) ?: return
        if (task.status !in setOf(DownloadStatus.FAILED, DownloadStatus.CANCELED)) return
        deleteIfManaged(Path.of(task.temporaryPath))
        updateTask(
            task.copy(
                status = DownloadStatus.QUEUED,
                bytesDownloaded = 0L,
                totalBytes = 0L,
                attempt = task.attempt + 1,
                errorMessage = null,
                updatedAt = nowMillis()
            )
        )
        launch(taskId)
    }

    fun delete(taskId: String): DownloadTask? {
        jobs.remove(taskId)?.cancel()
        val task = findTask(taskId) ?: return null
        deleteIfManaged(Path.of(task.temporaryPath))
        deleteIfManaged(Path.of(task.targetPath))
        synchronized(taskLock) {
            _tasksFlow.value = _tasksFlow.value.filterNot { it.id == taskId }
        }
        return task
    }

    private fun launch(taskId: String) {
        val taskAttempt = findTask(taskId)?.attempt ?: return
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val original = findTask(taskId) ?: return@launch
                updateTask(original.copy(status = DownloadStatus.RUNNING, updatedAt = nowMillis()))
                val downloaded = download(findTask(taskId) ?: return@launch)
                val current = findTask(taskId)?.takeIf { it.attempt == taskAttempt } ?: return@launch
                val completed = current.copy(
                    status = DownloadStatus.COMPLETED,
                    bytesDownloaded = Files.size(Path.of(downloaded.localFilePath)),
                    errorMessage = null,
                    updatedAt = nowMillis()
                )
                updateTask(completed)
                _completedFlow.emit(downloaded)
            } catch (error: CancellationException) {
                findTask(taskId)?.takeIf { it.attempt == taskAttempt }?.let { task ->
                    deleteIfManaged(Path.of(task.temporaryPath))
                    updateTask(task.copy(status = DownloadStatus.CANCELED, updatedAt = nowMillis()))
                }
                throw error
            } catch (error: Throwable) {
                findTask(taskId)?.takeIf { it.attempt == taskAttempt }?.let { task ->
                    deleteIfManaged(Path.of(task.temporaryPath))
                    updateTask(
                        task.copy(
                            status = DownloadStatus.FAILED,
                            errorMessage = error.message ?: "下载失败",
                            updatedAt = nowMillis()
                        )
                    )
                }
            } finally {
                currentCoroutineContext()[Job]?.let { jobs.remove(taskId, it) }
            }
        }
        jobs[taskId] = job
        job.start()
    }

    private suspend fun download(task: DownloadTask): SongItem {
        val song = onlineSongResolver?.invoke(task.sourceSong) ?: task.sourceSong
        if (song != task.sourceSong) {
            findTask(task.id)?.let { updateTask(it.copy(sourceSong = song, updatedAt = nowMillis())) }
        }
        val sourceUrl = song.streamUrl ?: song.mediaUri ?: error("歌曲缺少下载地址")
        require(isManagedPath(Path.of(task.targetPath)) && isManagedPath(Path.of(task.temporaryPath))) {
            "下载任务路径不在 NeriPlayer 下载目录内"
        }
        val requestBuilder = HttpRequest.newBuilder(URI(sourceUrl))
            .timeout(Duration.ofMinutes(10))
            .header(
                "User-Agent",
                when (song.channelId) {
                    BILIBILI_CHANNEL_ID -> BiliService.WEB_USER_AGENT
                    YOUTUBE_CHANNEL_ID -> YouTubeService.WEB_USER_AGENT
                    else -> "NeriPlayer-Windows"
                }
            )
            .GET()
        when (song.channelId) {
            BILIBILI_CHANNEL_ID -> requestBuilder.header("Referer", BiliService.REFERER)
            YOUTUBE_CHANNEL_ID -> requestBuilder.header("Referer", YouTubeService.REFERER)
        }
        val response = httpClient.send(requestBuilder.build(), HttpResponse.BodyHandlers.ofInputStream())
        check(response.statusCode() in 200..299) { "下载失败 HTTP ${response.statusCode()}" }

        Files.createDirectories(downloadDirectory)
        val target = Path.of(task.targetPath)
        val temporary = Path.of(task.temporaryPath)
        val totalBytes = response.headers().firstValueAsLong("Content-Length").orElse(0L)
        updateTask(task.copy(totalBytes = totalBytes, updatedAt = nowMillis()))

        try {
            response.body().use { input ->
                Files.newOutputStream(temporary).buffered().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var downloadedBytes = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        downloadedBytes += count
                        findTask(task.id)?.takeIf { it.attempt == task.attempt }?.let { current ->
                            updateTask(
                                current.copy(
                                    bytesDownloaded = downloadedBytes,
                                    totalBytes = totalBytes,
                                    updatedAt = nowMillis()
                                )
                            )
                        }
                    }
                }
            }
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (error: Throwable) {
            Files.deleteIfExists(temporary)
            throw error
        }

        return song.copy(
            mediaUri = target.toUri().toASCIIString(),
            localFileName = target.fileName.toString(),
            localFilePath = target.toAbsolutePath().normalize().toString(),
            channelId = DOWNLOAD_CHANNEL_ID
        )
    }

    private fun buildPaths(song: SongItem, taskId: String): Pair<Path, Path> {
        val extension = when (song.streamMimeType?.substringBefore(';')?.lowercase()) {
            "audio/mp4", "audio/aac" -> "m4a"
            "audio/webm" -> "webm"
            "audio/ogg", "audio/opus" -> "ogg"
            "audio/flac" -> "flac"
            else -> if (song.channelId == BILIBILI_CHANNEL_ID) "m4a" else inferExtension(song.streamUrl ?: song.mediaUri.orEmpty())
        }
        val baseName = sanitizeFileName("${song.artist} - ${song.name}").take(120).ifBlank { "song-${song.id}" }
        val target = downloadDirectory.resolve("$baseName-${song.id}.$extension").toAbsolutePath().normalize()
        val temporary = target.resolveSibling("${target.fileName}.${taskId.take(8)}.part")
        return target to temporary
    }

    private fun findTask(id: String): DownloadTask? = synchronized(taskLock) {
        _tasksFlow.value.firstOrNull { it.id == id }
    }

    private fun updateTask(task: DownloadTask) {
        synchronized(taskLock) {
            val current = _tasksFlow.value
            val index = current.indexOfFirst { it.id == task.id }
            _tasksFlow.value = if (index < 0) listOf(task) + current else current.toMutableList().apply { this[index] = task }
        }
    }

    private fun isManagedPath(path: Path): Boolean {
        val root = downloadDirectory.toAbsolutePath().normalize()
        return path.toAbsolutePath().normalize().startsWith(root)
    }

    private fun deleteIfManaged(path: Path) {
        val normalized = path.toAbsolutePath().normalize()
        if (isManagedPath(normalized)) runCatching { Files.deleteIfExists(normalized) }
    }

    override fun close() {
        jobs.values.forEach(Job::cancel)
        jobs.clear()
        scope.cancel()
    }

    companion object {
        const val DOWNLOAD_CHANNEL_ID = "download"

        fun defaultDownloadDirectory(): Path =
            Path.of(System.getProperty("user.home"), "Music", "NeriPlayer")

        internal fun sanitizeFileName(value: String): String =
            value.replace(Regex("""[<>:"/\\|?*\u0000-\u001F]"""), "_").trim().trimEnd('.')

        internal fun inferExtension(url: String): String {
            val extension = runCatching { URI(url).path.substringAfterLast('.', "") }.getOrDefault("")
                .lowercase()
            return extension.takeIf { it.matches(Regex("[a-z0-9]{2,5}")) } ?: "mp3"
        }
    }
}

package moe.ouom.neriplayer.desktop.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import api.bili.BiliSearchVideo
import api.bili.BiliService
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import lyrics.LrcLibClient
import model.MusicPlatform
import model.SongItem
import model.Playlist
import moe.ouom.neriplayer.desktop.ui.component.RemoteCoverImage
import player.BILIBILI_CHANNEL_ID
import player.DesktopPlayerManager
import java.net.URI

@Composable
fun BilibiliMusicScreen(
    service: BiliService,
    playerManager: DesktopPlayerManager,
    playerReady: Boolean,
    hasCookies: Boolean,
    onImportCookies: suspend (Map<String, String>) -> Result<Unit>,
    onClearCookies: suspend () -> Unit,
    onFavoriteSong: suspend (SongItem) -> Unit,
    playlists: List<Playlist>,
    onAddSongToPlaylist: suspend (Long, SongItem) -> Unit,
    onDownloadSong: suspend (SongItem) -> Result<Unit>,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var videos by remember { mutableStateOf<List<BiliSearchVideo>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var busyVideoId by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showCookieDialog by remember { mutableStateOf(false) }
    var showQrDialog by remember { mutableStateOf(false) }
    var pendingPlaylistSong by remember { mutableStateOf<SongItem?>(null) }

    fun search() {
        val keyword = query.trim()
        if (keyword.isEmpty() || isSearching) return
        scope.launch {
            isSearching = true
            errorMessage = null
            service.searchVideos(keyword)
                .onSuccess { videos = it }
                .onFailure { errorMessage = it.message ?: "Bilibili 搜索失败" }
            isSearching = false
        }
    }

    fun resolveAndRun(video: BiliSearchVideo, action: suspend (SongItem) -> Unit) {
        if (busyVideoId != null) return
        scope.launch {
            busyVideoId = video.bvid
            errorMessage = null
            try {
                val song = resolveBilibiliSong(service, video).getOrThrow()
                action(song)
            } catch (error: Throwable) {
                errorMessage = error.message ?: "无法取得 Bilibili 音频地址"
            } finally {
                busyVideoId = null
            }
        }
    }

    Column(modifier = modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 20.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Bilibili", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    if (hasCookies) "已登录" else "匿名访问",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hasCookies) {
                    OutlinedButton(onClick = { scope.launch { onClearCookies() } }) {
                        Icon(Icons.Default.Delete, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("退出登录")
                    }
                }
                OutlinedButton(onClick = { showCookieDialog = true }) {
                    Icon(Icons.Default.Key, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("导入 Cookie")
                }
                Button(onClick = { showQrDialog = true }) {
                    Icon(Icons.Default.QrCode2, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("扫码登录")
                }
            }
        }

        Spacer(Modifier.size(16.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("搜索视频或音乐") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                IconButton(onClick = ::search, enabled = query.isNotBlank() && !isSearching) {
                    Icon(Icons.Default.Search, contentDescription = "搜索")
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() }),
            modifier = Modifier.fillMaxWidth()
        )

        if (isSearching) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        errorMessage?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
        }

        if (videos.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("输入关键词开始搜索", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            Text(
                "找到 ${videos.size} 个结果",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)
            )
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                itemsIndexed(videos, key = { _, video -> video.bvid }) { index, video ->
                    val busy = busyVideoId == video.bvid
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = playerReady && busyVideoId == null) {
                                resolveAndRun(video) { resolved ->
                                    val queue = replaceResolvedQueueItem(
                                        videos.map(::bilibiliSongSeed),
                                        index,
                                        resolved
                                    )
                                    playerManager.playQueue(queue, index)
                                }
                            }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RemoteCoverImage(
                            coverUrl = video.coverUrl,
                            contentDescription = "${video.title} 封面",
                            modifier = Modifier.size(48.dp),
                            placeholderSize = 28.dp
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(video.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${video.author} · ${formatBilibiliDuration(video.durationSec)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (busy) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                        } else {
                            IconButton(
                                enabled = busyVideoId == null,
                                onClick = { resolveAndRun(video) { pendingPlaylistSong = it } }
                            ) {
                                Icon(Icons.Default.PlaylistAdd, contentDescription = "加入歌单")
                            }
                            IconButton(
                                enabled = playerReady && busyVideoId == null,
                                onClick = {
                                    resolveAndRun(video) { resolved ->
                                        val queue = replaceResolvedQueueItem(
                                            videos.map(::bilibiliSongSeed),
                                            index,
                                            resolved
                                        )
                                        playerManager.playQueue(queue, index)
                                    }
                                }
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = "播放")
                            }
                            IconButton(
                                enabled = busyVideoId == null,
                                onClick = { resolveAndRun(video, onFavoriteSong) }
                            ) {
                                Icon(Icons.Default.FavoriteBorder, contentDescription = "收藏")
                            }
                            IconButton(
                                enabled = busyVideoId == null,
                                onClick = { resolveAndRun(video) { onDownloadSong(it).getOrThrow() } }
                            ) {
                                Icon(Icons.Default.Download, contentDescription = "下载")
                            }
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }

    if (showCookieDialog) {
        BilibiliCookieDialog(
            onDismiss = { showCookieDialog = false },
            onImport = { raw ->
                val parsed = parseBilibiliCookies(raw)
                if (parsed.isEmpty()) {
                    errorMessage = "Cookie 内容为空或格式无效"
                    return@BilibiliCookieDialog
                }
                scope.launch {
                    onImportCookies(parsed)
                        .onSuccess { showCookieDialog = false }
                        .onFailure { errorMessage = it.message ?: "Cookie 保存失败" }
                }
            }
        )
    }

    if (showQrDialog) {
        BilibiliQrLoginDialog(
            service = service,
            onDismiss = { showQrDialog = false },
            onAuthenticated = onImportCookies
        )
    }

    pendingPlaylistSong?.let { song ->
        PlaylistPickerDialog(
            playlists = playlists,
            onDismiss = { pendingPlaylistSong = null },
            onSelect = { playlist ->
                scope.launch { onAddSongToPlaylist(playlist.id, song) }
                pendingPlaylistSong = null
            }
        )
    }
}

@Composable
internal fun BilibiliQrLoginDialog(
    service: BiliService,
    onDismiss: () -> Unit,
    onAuthenticated: suspend (Map<String, String>) -> Result<Unit>
) {
    var qrContent by remember { mutableStateOf<String?>(null) }
    var statusText by remember { mutableStateOf("正在创建二维码") }
    var failed by remember { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(service) {
        val session = service.createQrLogin().getOrElse {
            statusText = it.message ?: "二维码创建失败"
            failed = true
            return@LaunchedEffect
        }
        qrContent = session.qrContent
        while (isActive) {
            val check = service.checkQrLogin(session.key).getOrElse {
                statusText = it.message ?: "二维码状态检查失败"
                failed = true
                return@LaunchedEffect
            }
            statusText = when (check.code) {
                0 -> "登录成功"
                86101 -> "等待扫码"
                86090 -> "已扫码，请在手机上确认"
                86038 -> "二维码已失效，请关闭后重试"
                else -> check.message.ifBlank { "未知状态：${check.code}" }
            }
            if (check.code == 0) {
                onAuthenticated(check.cookies).getOrElse {
                    statusText = it.message ?: "登录信息保存失败"
                    failed = true
                    return@LaunchedEffect
                }
                onDismiss()
                return@LaunchedEffect
            }
            if (check.code == 86038) {
                failed = true
                return@LaunchedEffect
            }
            delay(1_500L)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Bilibili 扫码登录") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                val content = qrContent
                if (content == null) CircularProgressIndicator(Modifier.size(48.dp)) else QrCode(content)
                Spacer(Modifier.size(12.dp))
                Text(
                    statusText,
                    color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}

@Composable
internal fun BilibiliCookieDialog(onDismiss: () -> Unit, onImport: (String) -> Unit) {
    var cookieText by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("导入 Bilibili Cookie") },
        text = {
            OutlinedTextField(
                value = cookieText,
                onValueChange = { cookieText = it },
                label = { Text("Cookie Header") },
                minLines = 3,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(onClick = { onImport(cookieText) }, enabled = cookieText.isNotBlank()) {
                Text("导入")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

internal fun parseBilibiliCookies(raw: String): Map<String, String> {
    val normalized = raw.trim().removePrefix("Cookie:").trim()
    return normalized.split(';').mapNotNull { part ->
        val item = part.trim()
        val separator = item.indexOf('=')
        if (separator <= 0) return@mapNotNull null
        val name = item.substring(0, separator).trim()
        val value = item.substring(separator + 1).trim()
        (name to value).takeIf { name.isNotBlank() && value.isNotBlank() }
    }.toMap()
}

internal suspend fun resolveBilibiliSong(
    service: BiliService,
    video: BiliSearchVideo
): Result<SongItem> = runCatching {
    val source = service.resolveBestAudio(video).getOrThrow()
    video.toPlayableSong(source)
}

internal fun BiliSearchVideo.toPlayableSong(source: api.bili.BiliAudioSource): SongItem =
    SongItem(
        id = aid,
        name = source.partTitle.ifBlank { title },
        artist = author.ifBlank { "未知 UP 主" },
        album = "Bilibili",
        albumId = 0L,
        durationMs = durationSec * 1_000L,
        coverUrl = coverUrl.takeIf { it.isNotBlank() },
        matchedLyricSource = MusicPlatform.BILIBILI,
        channelId = BILIBILI_CHANNEL_ID,
        audioId = bvid,
        subAudioId = source.cid.toString(),
        sourceStableKey = "bilibili:$bvid:${source.cid}",
        streamUrl = source.url,
        streamMimeType = source.mimeType,
        streamExpiresAt = parseBilibiliExpiry(source.url) ?: System.currentTimeMillis() + 30 * 60_000L
    )

internal suspend fun refreshBilibiliSong(service: BiliService, song: SongItem): SongItem {
    val storedSourceId = song.audioId?.takeIf { it.isNotBlank() }
        ?: song.sourceStableKey?.substringAfter("bilibili:", "")?.substringBefore(':')?.takeIf { it.isNotBlank() }
    val storedBvid = storedSourceId?.takeIf { it.startsWith("BV", ignoreCase = true) }
    val video = if (storedBvid != null) {
        BiliSearchVideo(
            aid = song.id,
            bvid = storedBvid,
            title = song.name,
            author = song.artist,
            coverUrl = song.coverUrl.orEmpty(),
            durationSec = (song.durationMs / 1_000L).toInt()
        )
    } else {
        val aid = storedSourceId?.toLongOrNull()?.takeIf { it > 0L }
            ?: song.id.takeIf { it > 0L }
            ?: error("Bilibili 歌曲缺少 aid 或 bvid")
        service.resolveVideoByAid(aid).getOrThrow()
    }
    val source = service.resolveBestAudio(video).getOrThrow()
    return song.copy(
        name = video.title.ifBlank { song.name },
        artist = video.author.ifBlank { song.artist },
        coverUrl = video.coverUrl.takeIf { it.isNotBlank() } ?: song.coverUrl,
        channelId = BILIBILI_CHANNEL_ID,
        audioId = video.bvid,
        subAudioId = source.cid.toString(),
        sourceStableKey = "bilibili:${video.bvid}:${source.cid}",
        streamUrl = source.url,
        streamMimeType = source.mimeType,
        streamExpiresAt = parseBilibiliExpiry(source.url) ?: System.currentTimeMillis() + 30 * 60_000L
    )
}

internal suspend fun hydrateBilibiliSongLyrics(song: SongItem): SongItem {
    if (!song.matchedLyric.isNullOrBlank() || !song.originalLyric.isNullOrBlank()) return song
    val fallback = kotlinx.coroutines.withTimeoutOrNull(10_000L) {
        LrcLibClient.find(song.name, song.artist, song.durationMs)
    } ?: return song
    val displayLyrics = fallback.toDisplayLyrics(song.durationMs) ?: return song
    return song.copy(
        matchedLyric = displayLyrics,
        originalLyric = fallback.plainLyrics,
        matchedLyricSource = MusicPlatform.BILIBILI
    )
}

internal suspend fun fallbackNeteaseSongToBilibili(service: BiliService, song: SongItem): SongItem {
    val candidates = service.searchVideos("${song.name} ${song.artist}").getOrThrow()
    val selected = selectBilibiliFallbackCandidate(candidates, song)
        ?: error("Bilibili 未找到可用的自动换源结果")
    val source = service.resolveBestAudio(selected).getOrThrow()
    return song.copy(
        channelId = BILIBILI_CHANNEL_ID,
        audioId = selected.bvid,
        subAudioId = source.cid.toString(),
        sourceStableKey = "bilibili:${selected.bvid}:${source.cid}",
        streamUrl = source.url,
        streamMimeType = source.mimeType,
        streamExpiresAt = parseBilibiliExpiry(source.url) ?: System.currentTimeMillis() + 30 * 60_000L
    )
}

internal fun selectBilibiliFallbackCandidate(
    candidates: List<BiliSearchVideo>,
    song: SongItem
): BiliSearchVideo? = candidates.maxByOrNull { video ->
        var score = 0
        if (video.title.contains(song.name, ignoreCase = true)) score += 4
        if (video.title.contains(song.artist, ignoreCase = true)) score += 2
        if (video.author.contains(song.artist, ignoreCase = true)) score += 3
        score
    }

private fun parseBilibiliExpiry(url: String): Long? = runCatching {
    URI(url).rawQuery.orEmpty().split('&').firstNotNullOfOrNull { parameter ->
        val separator = parameter.indexOf('=')
        if (separator <= 0) null else {
            val name = parameter.take(separator)
            if (name !in setOf("deadline", "expires", "expire")) null
            else parameter.substring(separator + 1).toLongOrNull()?.times(1_000L)
        }
    }
}.getOrNull()

private fun formatBilibiliDuration(durationSec: Int): String {
    val hours = durationSec / 3_600
    val minutes = durationSec / 60 % 60
    val seconds = durationSec % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds)
    else "%d:%02d".format(minutes, seconds)
}

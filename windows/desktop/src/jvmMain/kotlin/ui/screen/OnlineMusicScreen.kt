package moe.ouom.neriplayer.desktop.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Download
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import api.netease.NeteaseService
import api.bili.BiliService
import lyrics.LrcLibClient
import api.netease.LyricResponse
import api.netease.SongDetail
import api.netease.SongUrl
import api.netease.buildNeteaseCoverUrl
import moe.ouom.neriplayer.desktop.ui.component.RemoteCoverImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import model.MusicPlatform
import model.NeteaseArtistSummary
import model.Playlist
import model.SongItem
import player.DesktopPlayerManager
import player.NETEASE_CHANNEL_ID

@Composable
fun OnlineMusicScreen(
    service: NeteaseService,
    bilibiliFallbackService: BiliService,
    playerManager: DesktopPlayerManager,
    playerReady: Boolean,
    isLoggedIn: Boolean,
    onImportCookies: suspend (Map<String, String>) -> Result<Unit>,
    onQrAuthenticated: suspend (Map<String, String>) -> Unit,
    onFavoriteSong: suspend (SongItem) -> Unit,
    playlists: List<Playlist>,
    onAddSongToPlaylist: suspend (Long, SongItem) -> Unit,
    onDownloadSong: suspend (SongItem) -> Result<Unit>,
    onLogout: suspend () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var songs by remember { mutableStateOf<List<SongDetail>>(emptyList()) }
    var totalCount by remember { mutableStateOf(0) }
    var isSearching by remember { mutableStateOf(false) }
    var playingSongId by remember { mutableStateOf<Long?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showCookieDialog by remember { mutableStateOf(false) }
    var showQrDialog by remember { mutableStateOf(false) }
    var pendingPlaylistSong by remember { mutableStateOf<SongItem?>(null) }

    fun search() {
        val keyword = query.trim()
        if (keyword.isEmpty() || !isLoggedIn || isSearching) return
        scope.launch {
            isSearching = true
            errorMessage = null
            try {
                service.searchSongs(keyword)
                    .onSuccess { (result, total) ->
                        songs = result
                        totalCount = total
                    }
                    .onFailure { errorMessage = it.message ?: "搜索失败" }
            } finally {
                isSearching = false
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
                Text("网易云音乐", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    if (isLoggedIn) "已登录" else "未登录",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isLoggedIn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                )
            }
            if (isLoggedIn) {
                OutlinedButton(onClick = { scope.launch { onLogout() } }) {
                    Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("退出登录")
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showQrDialog = true }) {
                        Icon(Icons.Default.QrCode2, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("扫码登录")
                    }
                    Button(onClick = { showCookieDialog = true }) {
                        Icon(Icons.Default.Key, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("导入 Cookie")
                    }
                }
            }
        }

        Spacer(Modifier.size(16.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("搜索歌曲、歌手或专辑") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                IconButton(onClick = ::search, enabled = isLoggedIn && query.isNotBlank() && !isSearching) {
                    Icon(Icons.Default.Search, contentDescription = "搜索")
                }
            },
            enabled = isLoggedIn,
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() }),
            modifier = Modifier.fillMaxWidth()
        )

        if (isSearching) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        errorMessage?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
        }

        if (songs.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    if (isLoggedIn) "输入关键词开始搜索" else "导入网易云 Cookie 后即可搜索",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            Text(
                "找到 $totalCount 首歌曲",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)
            )
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                itemsIndexed(songs, key = { _, song -> song.id }) { index, song ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = playerReady && playingSongId == null) {
                                scope.launch {
                                    playingSongId = song.id
                                    errorMessage = null
                                    try {
                                        resolveSong(service, song, bilibiliFallbackService)
                                            .onSuccess { resolved ->
                                                val queue = replaceResolvedQueueItem(
                                                    songs.map(::neteaseSongSeed),
                                                    index,
                                                    resolved
                                                )
                                                playerManager.playQueue(queue, index)
                                            }
                                            .onFailure { errorMessage = it.message ?: "无法播放此歌曲" }
                                    } finally {
                                        playingSongId = null
                                    }
                                }
                            }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RemoteCoverImage(
                            coverUrl = service.getCoverUrl(song.al?.picUrl, 160),
                            contentDescription = "${song.name} 封面",
                            modifier = Modifier.size(48.dp),
                            placeholderSize = 28.dp
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(song.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${service.extractArtistNames(song)} · ${song.al?.name ?: "未知专辑"}",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = {
                                scope.launch {
                                    playingSongId = song.id
                                    errorMessage = null
                                    try {
                                        resolveSong(service, song, bilibiliFallbackService)
                                            .onSuccess { pendingPlaylistSong = it }
                                            .onFailure { errorMessage = it.message ?: "歌曲解析失败" }
                                    } finally {
                                        playingSongId = null
                                    }
                                }
                            },
                            enabled = playingSongId == null
                        ) {
                            Icon(Icons.Default.PlaylistAdd, contentDescription = "加入歌单")
                        }
                        IconButton(
                            onClick = {
                                scope.launch {
                                    playingSongId = song.id
                                    errorMessage = null
                                    try {
                                        resolveSong(service, song, bilibiliFallbackService)
                                            .onSuccess { onFavoriteSong(it) }
                                            .onFailure { errorMessage = it.message ?: "收藏失败" }
                                    } finally {
                                        playingSongId = null
                                    }
                                }
                            },
                            enabled = playingSongId == null
                        ) {
                            Icon(Icons.Default.FavoriteBorder, contentDescription = "收藏")
                        }
                        IconButton(
                            onClick = {
                                scope.launch {
                                    playingSongId = song.id
                                    errorMessage = null
                                    try {
                                        resolveSong(service, song, bilibiliFallbackService)
                                            .fold(
                                                onSuccess = { resolved ->
                                                    onDownloadSong(resolved)
                                                        .onFailure { errorMessage = it.message ?: "下载失败" }
                                                },
                                                onFailure = { errorMessage = it.message ?: "下载失败" }
                                            )
                                    } finally {
                                        playingSongId = null
                                    }
                                }
                            },
                            enabled = playingSongId == null
                        ) {
                            Icon(Icons.Default.Download, contentDescription = "下载")
                        }
                        if (playingSongId == song.id) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.PlayArrow, contentDescription = "播放")
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }

    if (showCookieDialog) {
        CookieImportDialog(
            onDismiss = { showCookieDialog = false },
            onImport = { rawCookie ->
                scope.launch {
                    val cookies = parseNeteaseCookies(rawCookie)
                    if (cookies["MUSIC_U"].isNullOrBlank()) {
                        errorMessage = "Cookie 中缺少 MUSIC_U"
                        return@launch
                    }
                    onImportCookies(cookies)
                        .onSuccess { showCookieDialog = false }
                        .onFailure { errorMessage = it.message ?: "Cookie 导入失败" }
                }
            }
        )
    }

    if (showQrDialog) {
        QrLoginDialog(
            service = service,
            onDismiss = { showQrDialog = false },
            onAuthenticated = onQrAuthenticated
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
internal fun QrLoginDialog(
    service: NeteaseService,
    onDismiss: () -> Unit,
    onAuthenticated: suspend (Map<String, String>) -> Unit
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
                800 -> "二维码已失效，请关闭后重试"
                801 -> "等待扫码"
                802 -> "已扫码，请在手机上确认"
                803 -> "登录成功"
                else -> check.message
            }
            if (check.code == 803) {
                if (check.cookies["MUSIC_U"].isNullOrBlank()) {
                    statusText = "登录响应缺少 MUSIC_U"
                    failed = true
                    return@LaunchedEffect
                }
                onAuthenticated(check.cookies)
                onDismiss()
                return@LaunchedEffect
            }
            if (check.code == 800) {
                failed = true
                return@LaunchedEffect
            }
            delay(2_000L)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("网易云扫码登录") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                val content = qrContent
                if (content == null) {
                    CircularProgressIndicator(modifier = Modifier.size(48.dp))
                } else {
                    QrCode(content)
                }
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
internal fun QrCode(content: String) {
    val matrix = remember(content) {
        QRCodeWriter().encode(
            content,
            BarcodeFormat.QR_CODE,
            256,
            256,
            mapOf(EncodeHintType.MARGIN to 2)
        )
    }
    Canvas(modifier = Modifier.size(256.dp).background(Color.White)) {
        val cellWidth = size.width / matrix.width
        val cellHeight = size.height / matrix.height
        for (x in 0 until matrix.width) {
            for (y in 0 until matrix.height) {
                if (matrix[x, y]) {
                    drawRect(
                        color = Color.Black,
                        topLeft = androidx.compose.ui.geometry.Offset(x * cellWidth, y * cellHeight),
                        size = androidx.compose.ui.geometry.Size(cellWidth, cellHeight)
                    )
                }
            }
        }
    }
}

@Composable
internal fun CookieImportDialog(
    onDismiss: () -> Unit,
    onImport: (String) -> Unit
) {
    var cookieText by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("导入网易云 Cookie") },
        text = {
            OutlinedTextField(
                value = cookieText,
                onValueChange = { cookieText = it },
                label = { Text("Cookie") },
                minLines = 3,
                maxLines = 6,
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

internal fun parseNeteaseCookies(rawCookie: String): Map<String, String> {
    val normalized = rawCookie.trim().removePrefix("Cookie:").trim().trimEnd(';')
    if (normalized.isBlank()) return emptyMap()
    if ('=' !in normalized) return mapOf("MUSIC_U" to normalized)

    return normalized
        .split(';', '\n', '\r')
        .mapNotNull { part ->
            val pair = part.trim().split('=', limit = 2)
            val name = pair.getOrNull(0)?.trim().orEmpty()
            val value = pair.getOrNull(1)?.trim().orEmpty()
            if (name.isBlank() || value.isBlank()) null else name to value
        }
        .toMap()
}

private suspend fun resolveSong(
    service: NeteaseService,
    song: SongDetail,
    bilibiliFallbackService: BiliService
): Result<SongItem> {
    val primary = runCatching {
    val standardUrl = service.getSongUrl(song.id).getOrThrow()
    val playableUrl = standardUrl?.takeIf(service::isSongPlayable)
        ?: service.getSongDownloadUrl(song.id, "exhigh").getOrThrow()?.takeIf(service::isSongPlayable)
        ?: error("网易云未返回可播放地址，歌曲可能需要会员或版权受限")
    val lyric = service.getLyric(song.id).getOrNull()
    val lrcLib = if (lyric?.yrc?.lyric.isNullOrBlank() && lyric?.lrc?.lyric.isNullOrBlank()) {
        LrcLibClient.find(song.name, service.extractArtistNames(song), song.dt)
    } else null

    SongItem(
        id = song.id,
        name = song.name,
        artist = service.extractArtistNames(song),
        album = song.al?.name.orEmpty(),
        albumId = song.al?.id ?: 0L,
        durationMs = song.dt,
        coverUrl = service.getCoverUrl(song.al?.picUrl),
        matchedLyric = lyric?.yrc?.lyric?.takeIf { it.isNotBlank() }
            ?: lyric?.lrc?.lyric,
        matchedTranslatedLyric = lyric?.ytlrc?.lyric?.takeIf { it.isNotBlank() }
            ?: lyric?.tlyric?.lyric,
        matchedRomanizedLyric = lyric?.romalrc?.lyric,
        matchedLyricSource = MusicPlatform.CLOUD_MUSIC,
        matchedSongId = song.id.toString(),
        sourceStableKey = "netease:${song.id}",
        streamUrl = requireNotNull(playableUrl.url),
        streamMimeType = "audio/mpeg",
        streamExpiresAt = System.currentTimeMillis() + 10 * 60_000L,
        channelId = NETEASE_CHANNEL_ID,
        audioId = song.id.toString(),
        neteaseArtists = song.ar.map { NeteaseArtistSummary(it.id, it.name) }
    ).let { resolved ->
        resolved.copy(
            matchedLyric = resolved.matchedLyric ?: lrcLib?.toDisplayLyrics(song.dt),
            originalLyric = lrcLib?.plainLyrics
        )
    }
    }
    if (primary.isSuccess) return primary

    val lyric = service.getLyric(song.id).getOrNull()
    val seed = SongItem(
        id = song.id,
        name = song.name,
        artist = service.extractArtistNames(song),
        album = song.al?.name.orEmpty(),
        albumId = song.al?.id ?: 0L,
        durationMs = song.dt,
        coverUrl = service.getCoverUrl(song.al?.picUrl),
        matchedLyric = lyric?.yrc?.lyric?.takeIf { it.isNotBlank() } ?: lyric?.lrc?.lyric,
        matchedTranslatedLyric = lyric?.ytlrc?.lyric?.takeIf { it.isNotBlank() } ?: lyric?.tlyric?.lyric,
        matchedRomanizedLyric = lyric?.romalrc?.lyric,
        matchedLyricSource = MusicPlatform.CLOUD_MUSIC,
        matchedSongId = song.id.toString(),
        sourceStableKey = "netease:${song.id}",
        channelId = NETEASE_CHANNEL_ID,
        audioId = song.id.toString(),
        neteaseArtists = song.ar.map { NeteaseArtistSummary(it.id, it.name) }
    )
    return runCatching { fallbackNeteaseSongToBilibili(bilibiliFallbackService, seed) }
        .recoverCatching { throw primary.exceptionOrNull() ?: it }
}

internal suspend fun refreshNeteaseSong(service: NeteaseService, song: SongItem): SongItem {
    val songId = song.audioId?.toLongOrNull() ?: song.matchedSongId?.toLongOrNull() ?: song.id
    return coroutineScope {
        val needsMetadataRefresh = song.name.isBlank() || song.name == "未知歌曲" ||
            song.artist.isBlank() || song.artist == "未知歌手" ||
            song.album.isBlank() || song.album == "未知专辑" || song.coverUrl.isNullOrBlank()
        val detail = if (needsMetadataRefresh) {
            async { service.getSongDetail(songId).getOrNull() }
        } else null
        val lyric = async { service.getLyric(songId).getOrNull() }
        val playable = service.getSongUrl(songId).getOrThrow()?.takeIf(service::isSongPlayable)
            ?: service.getSongDownloadUrl(songId, "exhigh").getOrThrow()?.takeIf(service::isSongPlayable)
            ?: error("网易云未返回可播放地址，歌曲可能需要会员或版权受限")
        val lyricResult = kotlinx.coroutines.withTimeoutOrNull(1_500L) { lyric.await() }
            ?: lyric.cancel().let { null }
        val detailResult = detail?.let { deferred ->
            kotlinx.coroutines.withTimeoutOrNull(1_500L) { deferred.await() }
                ?: deferred.cancel().let { null }
        }
        mergeNeteaseSongMetadata(song, songId, playable, detailResult, lyricResult)
    }
}

internal suspend fun hydrateNeteaseSongLyrics(service: NeteaseService, song: SongItem): SongItem {
    if (!song.matchedLyric.isNullOrBlank() || !song.originalLyric.isNullOrBlank()) return song
    val songId = song.audioId?.toLongOrNull() ?: song.matchedSongId?.toLongOrNull() ?: song.id
    val lyric = kotlinx.coroutines.withTimeoutOrNull(5_000L) {
        service.getLyric(songId).getOrNull()
    }
    val resolvedLyric = lyric?.yrc?.lyric?.takeIf { it.isNotBlank() }
        ?: lyric?.lrc?.lyric?.takeIf { it.isNotBlank() }
    if (resolvedLyric != null) {
        return song.copy(
            matchedLyric = resolvedLyric,
            matchedTranslatedLyric = lyric?.ytlrc?.lyric?.takeIf { it.isNotBlank() }
                ?: lyric?.tlyric?.lyric?.takeIf { it.isNotBlank() },
            matchedRomanizedLyric = lyric?.romalrc?.lyric?.takeIf { it.isNotBlank() },
            matchedLyricSource = MusicPlatform.CLOUD_MUSIC,
            matchedSongId = songId.toString()
        )
    }

    val fallback = kotlinx.coroutines.withTimeoutOrNull(10_000L) {
        LrcLibClient.find(song.name, song.artist, song.durationMs)
    } ?: return song
    val displayLyrics = fallback.toDisplayLyrics(song.durationMs) ?: return song
    return song.copy(
        matchedLyric = displayLyrics,
        originalLyric = fallback.plainLyrics,
        matchedLyricSource = MusicPlatform.CLOUD_MUSIC,
        matchedSongId = songId.toString()
    )
}

internal fun mergeNeteaseSongMetadata(
    song: SongItem,
    songId: Long,
    playable: SongUrl,
    detail: SongDetail?,
    lyric: LyricResponse?,
    resolvedAt: Long = System.currentTimeMillis()
): SongItem {
    val resolvedLyric = lyric?.yrc?.lyric?.takeIf { it.isNotBlank() }
        ?: lyric?.lrc?.lyric?.takeIf { it.isNotBlank() }
    val resolvedTranslation = lyric?.ytlrc?.lyric?.takeIf { it.isNotBlank() }
        ?: lyric?.tlyric?.lyric?.takeIf { it.isNotBlank() }
    val resolvedRomanization = lyric?.romalrc?.lyric?.takeIf { it.isNotBlank() }
    return song.copy(
        name = detail?.name?.takeIf { it.isNotBlank() } ?: song.name,
        artist = detail?.ar?.joinToString(", ") { it.name }?.takeIf { it.isNotBlank() } ?: song.artist,
        album = detail?.al?.name?.takeIf { it.isNotBlank() } ?: song.album,
        albumId = detail?.al?.id ?: song.albumId,
        durationMs = detail?.dt?.takeIf { it > 0L } ?: song.durationMs,
        coverUrl = buildNeteaseCoverUrl(detail?.al?.picUrl) ?: song.coverUrl,
        matchedLyric = resolvedLyric ?: song.matchedLyric,
        matchedTranslatedLyric = resolvedTranslation ?: song.matchedTranslatedLyric,
        matchedRomanizedLyric = resolvedRomanization ?: song.matchedRomanizedLyric,
        matchedLyricSource = if (resolvedLyric != null) MusicPlatform.CLOUD_MUSIC else song.matchedLyricSource,
        matchedSongId = if (resolvedLyric != null) songId.toString() else song.matchedSongId,
        neteaseArtists = detail?.ar?.map { NeteaseArtistSummary(it.id, it.name) } ?: song.neteaseArtists,
        channelId = NETEASE_CHANNEL_ID,
        audioId = songId.toString(),
        streamUrl = requireNotNull(playable.url),
        streamMimeType = "audio/mpeg",
        streamExpiresAt = resolvedAt + 10 * 60_000L
    )
}

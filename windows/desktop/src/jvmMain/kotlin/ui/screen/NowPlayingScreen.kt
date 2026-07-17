package moe.ouom.neriplayer.desktop.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import lyrics.calculateLineProgress
import lyrics.findCurrentLineIndex
import lyrics.matchTranslations
import lyrics.parseLyrics
import model.SongItem
import model.displayCoverUrl
import moe.ouom.neriplayer.desktop.ui.component.PlaybackControlIndicator
import moe.ouom.neriplayer.desktop.ui.component.RemoteCoverImage
import moe.ouom.neriplayer.desktop.ui.component.WaveformSlider
import player.PlaybackInfo
import player.PlaybackState
import player.RepeatMode
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

@Composable
fun NowPlayingScreen(
    song: SongItem?,
    playbackInfo: PlaybackInfo,
    onSeekTo: (Long) -> Unit,
    onOpenListenTogether: () -> Unit,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onDownload: () -> Unit,
    onOpenQueue: () -> Unit,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeatMode: () -> Unit,
    onLyricOffsetChange: (Long) -> Unit,
    onLyricsChanged: (String?, String?, String?) -> Unit,
    onNavigateUp: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    if (song == null) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("当前没有播放歌曲", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }

    val lyricText = song.matchedLyric ?: song.originalLyric.orEmpty()
    val translationText = song.matchedTranslatedLyric ?: song.originalTranslatedLyric.orEmpty()
    val romanizedText = song.matchedRomanizedLyric ?: song.originalRomanizedLyric.orEmpty()
    val lines = remember(lyricText) { parseLyrics(lyricText) }
    val translations = remember(translationText) { parseLyrics(translationText) }
    val romanized = remember(romanizedText) { parseLyrics(romanizedText) }
    val translationMatches = remember(lines, translations) { matchTranslations(lines, translations) }
    val romanizedMatches = remember(lines, romanized) { matchTranslations(lines, romanized) }
    val adjustedPosition = (playbackInfo.positionMs + song.userLyricOffsetMs).coerceAtLeast(0L)
    var showRomanized by remember(song.id) { mutableStateOf(false) }
    var showLyricsEditor by remember(song.id) { mutableStateOf(false) }
    val currentLineIndex = remember(lines, adjustedPosition) {
        findCurrentLineIndex(lines, adjustedPosition)
    }
    val listState = rememberLazyListState()

    LaunchedEffect(currentLineIndex) {
        if (currentLineIndex >= 0) {
            listState.animateScrollToItem((currentLineIndex - 2).coerceAtLeast(0))
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        IconButton(
            onClick = onNavigateUp,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 12.dp, top = 8.dp)
        ) {
            Icon(
                Icons.Default.KeyboardArrowDown,
                contentDescription = "收起播放页",
                modifier = Modifier.size(28.dp)
            )
        }

        Row(modifier = Modifier.fillMaxSize().padding(24.dp)) {
        Column(
            modifier = Modifier.fillMaxHeight().weight(0.36f).padding(end = 28.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            RemoteCoverImage(
                coverUrl = song.displayCoverUrl(),
                contentDescription = "${song.customName ?: song.name} 的封面",
                modifier = Modifier.size(300.dp),
                shape = RoundedCornerShape(24.dp),
                placeholderSize = 120.dp
            )
            Spacer(Modifier.size(24.dp))
            Text(
                song.customName ?: song.name,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            Text(
                song.customArtist ?: song.artist,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.size(18.dp))
            // Android 版 WaveformSlider 波形进度条
            var seekPreviewFraction by remember(song.id) { mutableStateOf<Float?>(null) }
            val playedFraction = if (playbackInfo.durationMs > 0L) {
                (playbackInfo.positionMs.toFloat() / playbackInfo.durationMs).coerceIn(0f, 1f)
            } else 0f
            WaveformSlider(
                value = seekPreviewFraction ?: playedFraction,
                onValueChange = { fraction -> seekPreviewFraction = fraction },
                onValueChangeStarted = { fraction -> seekPreviewFraction = fraction },
                onValueChangeCanceled = { seekPreviewFraction = null },
                onValueChangeFinished = {
                    seekPreviewFraction?.let { fraction ->
                        if (playbackInfo.durationMs > 0L) {
                            onSeekTo((fraction * playbackInfo.durationMs).toLong())
                        }
                    }
                    seekPreviewFraction = null
                },
                isPlaying = playbackInfo.isPlaying,
                enabled = playbackInfo.durationMs > 0L,
                modifier = Modifier.fillMaxWidth(0.86f)
            )
            Row(
                modifier = Modifier.fillMaxWidth(0.86f),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    formatTime(
                        seekPreviewFraction?.let { (it * playbackInfo.durationMs).toLong() }
                            ?: playbackInfo.positionMs
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    formatTime(playbackInfo.durationMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.size(10.dp))
            // Android 版控制排：Shuffle / Previous / 主播放 / Next / Repeat
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(22.dp)
            ) {
                IconButton(onClick = onToggleShuffle, modifier = Modifier.size(46.dp)) {
                    Icon(
                        Icons.Outlined.Shuffle,
                        contentDescription = if (playbackInfo.shuffleEnabled) "关闭随机播放" else "开启随机播放",
                        tint = if (playbackInfo.shuffleEnabled) MaterialTheme.colorScheme.primary else LocalContentColor.current
                    )
                }
                IconButton(onClick = onPrevious, modifier = Modifier.size(46.dp)) {
                    Icon(Icons.Outlined.SkipPrevious, contentDescription = "上一首")
                }
                FilledIconButton(
                    onClick = onPlayPause,
                    modifier = Modifier.size(50.dp)
                ) {
                    PlaybackControlIndicator(
                        isPlaying = playbackInfo.isPlaying,
                        isPlaybackWaiting = playbackInfo.playWhenReady &&
                            (playbackInfo.playbackState == PlaybackState.STATE_PREPARING ||
                                playbackInfo.playbackState == PlaybackState.STATE_BUFFERING)
                    )
                }
                IconButton(onClick = onNext, modifier = Modifier.size(46.dp)) {
                    Icon(Icons.Outlined.SkipNext, contentDescription = "下一首")
                }
                IconButton(onClick = onCycleRepeatMode, modifier = Modifier.size(46.dp)) {
                    Icon(
                        if (playbackInfo.repeatMode == RepeatMode.ONE) Icons.Filled.RepeatOne else Icons.Outlined.Repeat,
                        contentDescription = when (playbackInfo.repeatMode) {
                            RepeatMode.ALL -> "列表循环"
                            RepeatMode.ONE -> "单曲循环"
                            else -> "顺序播放"
                        },
                        tint = if (playbackInfo.repeatMode == RepeatMode.OFF) LocalContentColor.current else MaterialTheme.colorScheme.primary
                    )
                }
            }
            Spacer(Modifier.size(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    if (playbackInfo.volume <= 0f) Icons.AutoMirrored.Filled.VolumeDown else Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = "音量",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = playbackInfo.volume.coerceIn(0f, 1f),
                    onValueChange = onVolumeChange,
                    modifier = Modifier.width(140.dp)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = if (isFavorite) "取消收藏" else "收藏",
                        tint = if (isFavorite) MaterialTheme.colorScheme.primary else LocalContentColor.current
                    )
                }
                IconButton(onClick = onDownload) {
                    Icon(Icons.Default.Download, contentDescription = "下载")
                }
                IconButton(onClick = onOpenQueue) {
                    Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = "打开播放队列")
                }
                IconButton(onClick = { showLyricsEditor = true }) {
                    Icon(Icons.Default.Edit, contentDescription = "编辑歌词")
                }
                IconButton(
                    onClick = { copyTextToClipboard(lyricText) },
                    enabled = lyricText.isNotBlank()
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "复制歌词")
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onLyricOffsetChange(song.userLyricOffsetMs - 500L) }) {
                    Icon(Icons.Default.Remove, contentDescription = "歌词提前 500 毫秒")
                }
                Text(
                    "歌词偏移 ${song.userLyricOffsetMs} ms",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                IconButton(onClick = { onLyricOffsetChange(song.userLyricOffsetMs + 500L) }) {
                    Icon(Icons.Default.Add, contentDescription = "歌词延后 500 毫秒")
                }
            }
            Spacer(Modifier.size(14.dp))
            FilledTonalButton(onClick = onOpenListenTogether) {
                Icon(Icons.Default.Headphones, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("一起听")
            }
        }

        VerticalDivider(modifier = Modifier.fillMaxHeight().width(1.dp))

        if (lines.isEmpty()) {
            Box(modifier = Modifier.weight(0.64f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                Text("暂无歌词", style = MaterialTheme.typography.titleLarge)
            }
        } else {
            if (romanized.isNotEmpty()) {
                FilterChip(
                    selected = showRomanized,
                    onClick = { showRomanized = !showRomanized },
                    label = { Text(if (showRomanized) "显示翻译" else "显示音译") },
                    modifier = Modifier.padding(start = 28.dp, bottom = 4.dp)
                )
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(0.64f).fillMaxHeight().padding(start = 28.dp),
                contentPadding = PaddingValues(vertical = 180.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp)
            ) {
                itemsIndexed(lines) { index, line ->
                    val isCurrent = index == currentLineIndex
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSeekTo(lyricSeekPosition(line.startTimeMs, song.userLyricOffsetMs))
                            }
                            .padding(vertical = 4.dp)
                    ) {
                        Text(
                            line.text,
                            style = if (isCurrent) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        (if (showRomanized) romanizedMatches[index] else translationMatches[index])?.let { translation ->
                            Text(
                                translation.text,
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (isCurrent) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (isCurrent) {
                            LinearProgressIndicator(
                                progress = { calculateLineProgress(line, adjustedPosition) },
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
    }

    if (showLyricsEditor) {
        LyricsEditorDialog(
            lyric = lyricText,
            translation = translationText,
            romanization = romanizedText,
            onDismiss = { showLyricsEditor = false },
            onSave = { lyric, translation, romanization ->
                onLyricsChanged(
                    lyric.trim().takeIf(String::isNotBlank),
                    translation.trim().takeIf(String::isNotBlank),
                    romanization.trim().takeIf(String::isNotBlank)
                )
                showLyricsEditor = false
            }
        )
    }
}

internal fun lyricSeekPosition(lineStartTimeMs: Long, userLyricOffsetMs: Long): Long =
    (lineStartTimeMs - userLyricOffsetMs).coerceAtLeast(0L)

@Composable
private fun LyricsEditorDialog(
    lyric: String,
    translation: String,
    romanization: String,
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> Unit
) {
    var lyricDraft by remember(lyric) { mutableStateOf(lyric) }
    var translationDraft by remember(translation) { mutableStateOf(translation) }
    var romanizationDraft by remember(romanization) { mutableStateOf(romanization) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑歌词") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = lyricDraft,
                    onValueChange = { lyricDraft = it },
                    label = { Text("原文歌词（LRC/YRC）") },
                    minLines = 5,
                    maxLines = 9,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = translationDraft,
                    onValueChange = { translationDraft = it },
                    label = { Text("翻译歌词") },
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = romanizationDraft,
                    onValueChange = { romanizationDraft = it },
                    label = { Text("音译歌词") },
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(lyricDraft, translationDraft, romanizationDraft) }) {
                Text("保存")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

private fun copyTextToClipboard(text: String) {
    runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) }
}

private fun formatTime(milliseconds: Long): String {
    val totalSeconds = milliseconds.coerceAtLeast(0L) / 1_000L
    return "%02d:%02d".format(totalSeconds / 60L, totalSeconds % 60L)
}

package moe.ouom.neriplayer.desktop.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.CircleShape
import moe.ouom.neriplayer.desktop.ui.component.RemoteCoverImage
import model.SongItem
import model.displayCoverUrl
import player.RepeatMode

@Composable
fun QueueScreen(
    songs: List<SongItem>,
    currentIndex: Int,
    shuffleEnabled: Boolean,
    repeatMode: Int,
    onPlaySong: (Int) -> Unit,
    onRemoveSong: (Int) -> Unit,
    onMoveSong: (Int, Int) -> Unit,
    onClearQueue: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeatMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 20.dp)) {
        Text("播放队列", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
        Text(
            "${songs.size} 首歌曲",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onToggleShuffle, enabled = songs.size > 1) {
                Icon(
                    Icons.Default.Shuffle,
                    contentDescription = if (shuffleEnabled) "关闭随机播放" else "开启随机播放",
                    tint = if (shuffleEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onCycleRepeatMode, enabled = songs.isNotEmpty()) {
                Icon(
                    if (repeatMode == RepeatMode.ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                    contentDescription = when (repeatMode) {
                        RepeatMode.ALL -> "列表循环"
                        RepeatMode.ONE -> "单曲循环"
                        else -> "顺序播放"
                    },
                    tint = if (repeatMode == RepeatMode.OFF) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary
                )
            }
            IconButton(onClick = onClearQueue, enabled = songs.isNotEmpty()) {
                Icon(Icons.Default.ClearAll, contentDescription = "清空队列")
            }
        }
        val itemKeys = stableSongListKeys(songs)
        LazyColumn(modifier = Modifier.fillMaxSize().padding(top = 16.dp)) {
            itemsIndexed(songs, key = { index, _ -> itemKeys[index] }) { index, song ->
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { onPlaySong(index) }.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.size(40.dp)) {
                        RemoteCoverImage(
                            coverUrl = song.displayCoverUrl(),
                            contentDescription = "${song.customName ?: song.name}封面",
                            modifier = Modifier.fillMaxSize(),
                            placeholderSize = 24.dp
                        )
                        if (index == currentIndex) {
                            Icon(
                                Icons.Default.Equalizer,
                                contentDescription = "正在播放",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(18.dp)
                                    .background(MaterialTheme.colorScheme.primaryContainer, CircleShape)
                                    .padding(2.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(song.customName ?: song.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            song.customArtist ?: song.artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { onMoveSong(index, index - 1) },
                        enabled = index > 0
                    ) {
                        Icon(Icons.Default.KeyboardArrowUp, contentDescription = "上移", modifier = Modifier.size(20.dp))
                    }
                    IconButton(
                        onClick = { onMoveSong(index, index + 1) },
                        enabled = index < songs.lastIndex
                    ) {
                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = "下移", modifier = Modifier.size(20.dp))
                    }
                    IconButton(onClick = { onRemoveSong(index) }) {
                        Icon(Icons.Default.Close, contentDescription = "从队列移除", modifier = Modifier.size(20.dp))
                    }
                }
                HorizontalDivider()
            }
        }
    }
}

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.desktop.ui.component.RemoteCoverImage
import model.SongItem
import model.displayCoverUrl
import model.playlistIdentityKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter

@Composable
fun LocalLibraryScreen(
    songs: List<SongItem>,
    playerReady: Boolean,
    onFilesSelected: (List<File>) -> Unit,
    onPlayAll: () -> Unit,
    onPlaySong: (Int) -> Unit,
    onFavorite: (SongItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()

    Column(modifier = modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 20.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("本地音乐", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    if (playerReady) "${songs.size} 首歌曲" else "播放器未就绪，请安装 64 位 VLC 3.x",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (playerReady) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (songs.isNotEmpty()) {
                    Button(onClick = onPlayAll, enabled = playerReady) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("播放全部")
                    }
                }
                Button(onClick = { onFilesSelected(selectAudioFiles()) }) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("打开音频")
                }
                Button(onClick = {
                    selectAudioDirectory()?.let { directory ->
                        scope.launch {
                            onFilesSelected(withContext(Dispatchers.IO) { scanAudioFiles(directory) })
                        }
                    }
                }) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("扫描文件夹")
                }
            }
        }

        Spacer(Modifier.size(20.dp))

        if (songs.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.MusicNote,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.size(16.dp))
                    Text("选择本地音频开始播放", style = MaterialTheme.typography.titleMedium)
                }
            }
        } else {
            val itemKeys = stableSongListKeys(songs)
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                itemsIndexed(
                    items = songs,
                    key = { index, _ -> itemKeys[index] }
                ) { index, song ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = playerReady) { onPlaySong(index) }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RemoteCoverImage(
                            coverUrl = song.displayCoverUrl(),
                            contentDescription = "${song.customName ?: song.name}封面",
                            modifier = Modifier.size(40.dp),
                            placeholderSize = 24.dp
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                song.customName ?: song.name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                song.customArtist ?: song.artist,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { onFavorite(song) }) {
                            Icon(Icons.Default.FavoriteBorder, contentDescription = "收藏")
                        }
                        IconButton(onClick = { onPlaySong(index) }, enabled = playerReady) {
                            Icon(Icons.Default.PlayArrow, contentDescription = "播放")
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

internal fun stableSongListKeys(songs: List<SongItem>): List<String> {
    val occurrences = mutableMapOf<String, Int>()
    return songs.map { song ->
        val identity = song.playlistIdentityKey()
        val occurrence = occurrences.getOrDefault(identity, 0)
        occurrences[identity] = occurrence + 1
        "$identity#$occurrence"
    }
}

fun File.toLocalSongItem(): SongItem {
    val baseName = nameWithoutExtension
    val nameParts = baseName.split(" - ", limit = 2)
    val artist = if (nameParts.size == 2) nameParts[0].trim() else "本地音乐"
    val title = if (nameParts.size == 2) nameParts[1].trim() else baseName
    val normalizedPath = absoluteFile.normalize().path
    val sidecarLyric = findSidecar("yrc", "lrc")?.readTextSafely()
    val sidecarTranslation = findNamedSidecar(
        "${nameWithoutExtension}.translated.lrc",
        "${nameWithoutExtension}.translation.lrc"
    )?.readTextSafely()
    val sidecarRomanization = findNamedSidecar(
        "${nameWithoutExtension}.romanized.lrc",
        "${nameWithoutExtension}.roma.lrc"
    )?.readTextSafely()
    val sidecarCover = findNamedSidecar(
        "${nameWithoutExtension}.png",
        "${nameWithoutExtension}.jpg",
        "${nameWithoutExtension}.jpeg",
        "${nameWithoutExtension}.webp",
        "cover.png",
        "cover.jpg",
        "folder.png",
        "folder.jpg"
    )?.toURI()?.toASCIIString()

    return SongItem(
        id = normalizedPath.lowercase().hashCode().toLong(),
        name = title,
        artist = artist,
        album = "本地音乐",
        albumId = 0L,
        durationMs = 0L,
        coverUrl = null,
        customCoverUrl = sidecarCover,
        originalLyric = sidecarLyric,
        originalTranslatedLyric = sidecarTranslation,
        originalRomanizedLyric = sidecarRomanization,
        mediaUri = toURI().toASCIIString(),
        localFileName = name,
        localFilePath = normalizedPath,
        sourceStableKey = "local:$normalizedPath"
    )
}

private val audioExtensions = setOf("mp3", "flac", "wav", "m4a", "aac", "ogg", "opus")

internal fun scanAudioFiles(directory: File): List<File> = directory
    .walkTopDown()
    .onFail { _, _ -> }
    .filter { file -> file.isFile && file.extension.lowercase() in audioExtensions }
    .sortedBy { it.absolutePath.lowercase() }
    .toList()

private fun File.findSidecar(vararg extensions: String): File? = extensions
    .asSequence()
    .map { extension -> File(parentFile, "$nameWithoutExtension.$extension") }
    .firstOrNull(File::isFile)

private fun File.findNamedSidecar(vararg names: String): File? = names
    .asSequence()
    .map { candidate -> File(parentFile, candidate) }
    .firstOrNull(File::isFile)

private fun File.readTextSafely(): String? = runCatching { readText() }
    .getOrNull()
    ?.takeIf { it.isNotBlank() }

private fun selectAudioFiles(): List<File> {
    val chooser = JFileChooser().apply {
        dialogTitle = "选择音频文件"
        isMultiSelectionEnabled = true
        fileFilter = FileNameExtensionFilter(
            "音频文件 (*.mp3, *.flac, *.wav, *.m4a, *.aac, *.ogg, *.opus)",
            "mp3", "flac", "wav", "m4a", "aac", "ogg", "opus"
        )
    }
    return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
        chooser.selectedFiles.filter(File::isFile)
    } else {
        emptyList()
    }
}

private fun selectAudioDirectory(): File? {
    val chooser = JFileChooser().apply {
        dialogTitle = "选择要扫描的音乐文件夹"
        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        isMultiSelectionEnabled = false
    }
    return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
        chooser.selectedFile?.takeIf(File::isDirectory)
    } else {
        null
    }
}

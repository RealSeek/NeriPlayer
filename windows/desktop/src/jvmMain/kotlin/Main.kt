package moe.ouom.neriplayer.desktop

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Notification
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.compose.ui.window.rememberTrayState
import moe.ouom.neriplayer.desktop.ui.MainWindow
import moe.ouom.neriplayer.desktop.system.WindowsMediaHotkeys
import moe.ouom.neriplayer.desktop.system.WindowsUrlProtocol
import player.DesktopPlayerManager
import player.PlaybackState
import player.PlayerEvent
import model.SongItem
import model.displayArtist
import model.displayName
import java.io.File
import java.awt.Font
import java.awt.GraphicsEnvironment
import java.awt.Menu
import java.awt.PopupMenu
import java.awt.SystemTray
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import listentogether.parseListenTogetherInvite

fun main(args: Array<String>) {
    WindowsUrlProtocol.registerCurrentExecutable()
    application {
    val playerManager = remember { DesktopPlayerManager() }
    val appIcon = painterResource("icon.svg")
    val currentSong by playerManager.currentSongFlow.collectAsState()
    val playbackInfo by playerManager.playbackInfoFlow.collectAsState()
    var windowVisible by remember { mutableStateOf(true) }
    var lastNotifiedSongKey by remember { mutableStateOf<String?>(null) }
    val windowState = rememberWindowState(width = 1200.dp, height = 800.dp)
    val trayState = rememberTrayState()
    val initialInvite = remember(args) {
        args.firstNotNullOfOrNull(::parseListenTogetherInvite)
            ?: readListenTogetherInviteFromClipboard()
    }

    LaunchedEffect(currentSong, playbackInfo.playbackState) {
        val song = currentSong ?: return@LaunchedEffect
        val key = song.sourceStableKey ?: "${song.id}:${song.albumId}:${song.localFilePath.orEmpty()}"
        if (playbackInfo.playbackState == PlaybackState.STATE_READY && key != lastNotifiedSongKey) {
            lastNotifiedSongKey = key
            trayState.sendNotification(
                Notification(
                    title = "正在播放",
                    message = "${song.displayName()} · ${song.displayArtist()}",
                    type = Notification.Type.Info
                )
            )
        }
    }

    LaunchedEffect(playerManager, trayState) {
        playerManager.eventFlow.collect { event ->
            val (title, message, type) = when (event) {
                is PlayerEvent.ShowError -> Triple("NeriPlayer 出错", event.message, Notification.Type.Error)
                is PlayerEvent.ShowInfo -> Triple("NeriPlayer", event.message, Notification.Type.Info)
            }
            trayState.sendNotification(Notification(title, message, type))
        }
    }

    DisposableEffect(playerManager) {
        val hotkeys = if (System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) {
            WindowsMediaHotkeys(
                onPlayPause = {
                    if (playerManager.isInitialized() && playerManager.currentSongFlow.value != null) {
                        playerManager.togglePlayPause()
                    }
                },
                onNext = {
                    if (playerManager.isInitialized()) playerManager.next()
                },
                onPrevious = {
                    if (playerManager.isInitialized()) playerManager.previous()
                }
            )
        } else {
            null
        }
        onDispose { hotkeys?.close() }
    }

    Tray(
        icon = appIcon,
        state = trayState,
        tooltip = trayTooltip(currentSong),
        onAction = { windowVisible = true },
        menu = {
            Item("显示窗口", onClick = { windowVisible = true })
            Separator()
            Item(
                text = if (playbackInfo.isPlaying) "暂停" else "播放",
                enabled = currentSong != null && playerManager.isInitialized(),
                onClick = playerManager::togglePlayPause
            )
            Item(
                text = "上一首",
                enabled = currentSong != null && playerManager.isInitialized(),
                onClick = playerManager::previous
            )
            Item(
                text = "下一首",
                enabled = currentSong != null && playerManager.isInitialized(),
                onClick = playerManager::next
            )
            Separator()
            Item("退出", onClick = ::exitApplication)
        }
    )

    LaunchedEffect(currentSong, playbackInfo.isPlaying) {
        repeat(4) {
            withFrameNanos { }
            if (applyWindowsTrayMenuFont()) return@LaunchedEffect
        }
    }

    Window(
        visible = windowVisible,
        onCloseRequest = { windowVisible = false },
        title = currentSong?.let { "${it.displayName()} - NeriPlayer" } ?: "NeriPlayer",
        state = windowState,
        icon = appIcon
    ) {
        MainWindow(
            playerManager = playerManager,
            initialFiles = args.map(::File).filter { it.isFile && it.extension.lowercase() in AUDIO_EXTENSIONS },
            initialInvite = initialInvite
        )
    }
}
}

private val AUDIO_EXTENSIONS = setOf("mp3", "flac", "wav", "m4a", "aac", "ogg", "opus")

internal fun trayTooltip(song: SongItem?): String = song?.let {
    "${it.displayName()} · ${it.displayArtist()}"
} ?: "NeriPlayer"

private fun readListenTogetherInviteFromClipboard() = runCatching {
    val clipboard = Toolkit.getDefaultToolkit().systemClipboard
    if (!clipboard.isDataFlavorAvailable(DataFlavor.stringFlavor)) return@runCatching null
    parseListenTogetherInvite(clipboard.getData(DataFlavor.stringFlavor) as? String)
}.getOrNull()

private fun applyWindowsTrayMenuFont(): Boolean {
    if (!System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) return false
    if (!SystemTray.isSupported()) return false
    val font = resolveWindowsTrayFont()
    val trayIcons = SystemTray.getSystemTray().trayIcons
    trayIcons.forEach { trayIcon ->
        trayIcon.popupMenu?.applyFontRecursively(font)
    }
    return trayIcons.any { it.popupMenu != null }
}

internal fun resolveWindowsTrayFont(): Font {
    val sample = "显示窗口播放暂停上一首下一首退出"
    val available = GraphicsEnvironment.getLocalGraphicsEnvironment()
        .availableFontFamilyNames
        .associateBy { it.lowercase() }
    val preferred = listOf(
        "Microsoft YaHei UI",
        "Microsoft YaHei",
        "SimSun",
        "NSimSun",
        "Dialog"
    )
    return preferred.asSequence()
        .mapNotNull { name -> available[name.lowercase()] }
        .map { family -> Font(family, Font.PLAIN, 13) }
        .firstOrNull { it.canDisplayUpTo(sample) < 0 }
        ?: Font(Font.DIALOG, Font.PLAIN, 13)
}

private fun PopupMenu.applyFontRecursively(font: Font) {
    this.font = font
    for (index in 0 until itemCount) {
        val item = getItem(index)
        item.font = font
        if (item is Menu) item.applyFontRecursively(font)
    }
}

private fun Menu.applyFontRecursively(font: Font) {
    this.font = font
    for (index in 0 until itemCount) {
        val item = getItem(index)
        item.font = font
        if (item is Menu) item.applyFontRecursively(font)
    }
}

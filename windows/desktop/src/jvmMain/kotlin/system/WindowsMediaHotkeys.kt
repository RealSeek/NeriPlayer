package moe.ouom.neriplayer.desktop.system

import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinDef.LPARAM
import com.sun.jna.platform.win32.WinDef.WPARAM
import com.sun.jna.platform.win32.WinUser
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities

class WindowsMediaHotkeys(
    private val onPlayPause: () -> Unit,
    private val onNext: () -> Unit,
    private val onPrevious: () -> Unit
) : AutoCloseable {
    private val ready = CountDownLatch(1)
    @Volatile
    private var threadId = 0

    private val messageThread = Thread(::runMessageLoop, "neriplayer-media-hotkeys").apply {
        isDaemon = true
        start()
    }

    private fun runMessageLoop() {
        val user32 = User32.INSTANCE
        val message = WinUser.MSG()
        user32.PeekMessage(message, null, 0, 0, 0)
        threadId = Kernel32.INSTANCE.GetCurrentThreadId()

        val registeredIds = listOfNotNull(
            HOTKEY_PLAY_PAUSE.takeIf {
                user32.RegisterHotKey(null, it, WinUser.MOD_NOREPEAT, VK_MEDIA_PLAY_PAUSE)
            },
            HOTKEY_NEXT.takeIf {
                user32.RegisterHotKey(null, it, WinUser.MOD_NOREPEAT, VK_MEDIA_NEXT_TRACK)
            },
            HOTKEY_PREVIOUS.takeIf {
                user32.RegisterHotKey(null, it, WinUser.MOD_NOREPEAT, VK_MEDIA_PREVIOUS_TRACK)
            }
        )
        ready.countDown()

        try {
            while (user32.GetMessage(message, null, 0, 0) > 0) {
                if (message.message == WinUser.WM_HOTKEY) {
                    val callback = when (message.wParam.toInt()) {
                        HOTKEY_PLAY_PAUSE -> onPlayPause
                        HOTKEY_NEXT -> onNext
                        HOTKEY_PREVIOUS -> onPrevious
                        else -> null
                    }
                    callback?.let { SwingUtilities.invokeLater(it) }
                }
                user32.TranslateMessage(message)
                user32.DispatchMessage(message)
            }
        } finally {
            registeredIds.forEach { user32.UnregisterHotKey(null, it) }
        }
    }

    override fun close() {
        ready.await(2, TimeUnit.SECONDS)
        val id = threadId
        if (id != 0) {
            User32.INSTANCE.PostThreadMessage(id, WinUser.WM_QUIT, WPARAM(0), LPARAM(0))
        }
        messageThread.join(2_000L)
    }

    companion object {
        private const val HOTKEY_PLAY_PAUSE = 0x4E01
        private const val HOTKEY_NEXT = 0x4E02
        private const val HOTKEY_PREVIOUS = 0x4E03
        private const val VK_MEDIA_NEXT_TRACK = 0xB0
        private const val VK_MEDIA_PREVIOUS_TRACK = 0xB1
        private const val VK_MEDIA_PLAY_PAUSE = 0xB3
    }
}

package moe.ouom.neriplayer.desktop.system

import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import java.nio.file.Path

object WindowsUrlProtocol {
    fun registerCurrentExecutable() {
        if (!System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) return
        val executable = ProcessHandle.current().info().command().orElse(null)
            ?.let(Path::of)
            ?.toAbsolutePath()
            ?.normalize()
            ?: return
        if (!executable.fileName.toString().endsWith(".exe", ignoreCase = true)) return
        if (executable.fileName.toString().startsWith("java", ignoreCase = true)) return

        runCatching {
            val root = "Software\\Classes\\neriplayer"
            val iconKey = "$root\\DefaultIcon"
            val commandKey = "$root\\shell\\open\\command"
            Advapi32Util.registryCreateKey(WinReg.HKEY_CURRENT_USER, root)
            Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, root, "", "URL:NeriPlayer Protocol")
            Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, root, "URL Protocol", "")
            Advapi32Util.registryCreateKey(WinReg.HKEY_CURRENT_USER, iconKey)
            Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, iconKey, "", executable.toString())
            Advapi32Util.registryCreateKey(WinReg.HKEY_CURRENT_USER, commandKey)
            Advapi32Util.registrySetStringValue(
                WinReg.HKEY_CURRENT_USER,
                commandKey,
                "",
                "\"$executable\" \"%1\""
            )
        }
    }
}

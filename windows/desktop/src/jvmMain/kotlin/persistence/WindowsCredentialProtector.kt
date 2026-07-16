package persistence

import com.sun.jna.platform.win32.Crypt32Util
import java.util.Base64

interface CredentialProtector {
    fun protect(plainText: String): String
    fun unprotect(protectedText: String): String
}

class WindowsCredentialProtector : CredentialProtector {
    override fun protect(plainText: String): String {
        val encrypted = Crypt32Util.cryptProtectData(plainText.encodeToByteArray())
        return Base64.getEncoder().encodeToString(encrypted)
    }

    override fun unprotect(protectedText: String): String {
        val encrypted = Base64.getDecoder().decode(protectedText)
        return Crypt32Util.cryptUnprotectData(encrypted).decodeToString()
    }
}

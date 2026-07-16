package api.youtube

import kotlinx.serialization.Serializable
import java.net.URI

@Serializable
data class YouTubeAuthCookie(
    val name: String,
    val value: String,
    val domain: String,
    val path: String = "/",
    val secure: Boolean = true,
    val httpOnly: Boolean = false,
    val expiresAtEpochSeconds: Long = 0L,
    val sameSite: String = ""
) {
    fun matches(uri: URI, nowEpochSeconds: Long = System.currentTimeMillis() / 1_000L): Boolean {
        if (name.isBlank() || value.isBlank()) return false
        if (expiresAtEpochSeconds > 0L && expiresAtEpochSeconds <= nowEpochSeconds) return false
        if (secure && !uri.scheme.equals("https", ignoreCase = true)) return false
        val host = uri.host.orEmpty().lowercase()
        val normalizedDomain = domain.trim().trimStart('.').lowercase()
        val domainMatches = if (domain.startsWith('.')) {
            host == normalizedDomain || host.endsWith(".$normalizedDomain")
        } else {
            host == normalizedDomain
        }
        if (!domainMatches) return false
        val requestPath = uri.path.orEmpty().ifBlank { "/" }
        val cookiePath = path.ifBlank { "/" }
        return requestPath == cookiePath || requestPath.startsWith(
            if (cookiePath.endsWith('/')) cookiePath else "$cookiePath/"
        )
    }
}

@Serializable
data class YouTubeAuthBundle(
    val schemaVersion: Int = CURRENT_AUTH_SCHEMA_VERSION,
    val cookies: List<YouTubeAuthCookie> = emptyList(),
    val cookieHeader: String = "",
    val authorization: String = "",
    val xGoogAuthUser: String = "",
    val origin: String = YOUTUBE_MUSIC_ORIGIN,
    val userAgent: String = YouTubeService.WEB_USER_AGENT,
    val sessionIndex: String = "",
    val delegatedSessionId: String = "",
    val userSessionId: String = "",
    val loggedIn: Boolean = false,
    val savedAt: Long = 0L
) {
    fun hasLoginCookies(): Boolean = cookies.any { cookie ->
        cookie.value.isNotBlank() && isImportantYouTubeLoginCookie(cookie.name)
    }

    fun hasLiveSessionSignal(): Boolean =
        loggedIn || delegatedSessionId.isNotBlank() || userSessionId.isNotBlank() || authorization.isNotBlank()

    fun isUsable(): Boolean = hasLoginCookies() && hasLiveSessionSignal()

    fun cookieHeaderFor(url: String): String {
        val uri = runCatching { URI(url) }.getOrNull() ?: return ""
        return cookies.asSequence()
            .filter { it.matches(uri) }
            .sortedByDescending { it.path.length }
            .joinToString("; ") { "${it.name}=${it.value}" }
    }

    fun legacyCookieMap(): Map<String, String> {
        val musicUri = URI(YOUTUBE_MUSIC_ORIGIN)
        return cookies.sortedWith(
            compareBy<YouTubeAuthCookie> { if (it.matches(musicUri)) 0 else 1 }
                .thenByDescending { it.path.length }
        ).associate { it.name to it.value }
    }

    fun sanitized(savedAt: Long = this.savedAt): YouTubeAuthBundle {
        val sanitizedCookies = cookies
            .filter { it.name.isNotBlank() && it.value.isNotBlank() && isPersistedYouTubeCookie(it.name) }
            .distinctBy { Triple(it.name, it.domain.lowercase(), it.path) }
        return copy(
            cookies = sanitizedCookies,
            cookieHeader = cookieHeader.takeIf { sanitizedCookies.isNotEmpty() }.orEmpty(),
            origin = origin.ifBlank { YOUTUBE_MUSIC_ORIGIN },
            userAgent = userAgent.ifBlank { YouTubeService.WEB_USER_AGENT },
            xGoogAuthUser = xGoogAuthUser.ifBlank { sessionIndex },
            savedAt = savedAt
        )
    }

    companion object {
        fun fromLegacyCookies(
            cookies: Map<String, String>,
            savedAt: Long = System.currentTimeMillis(),
            assumeLoggedIn: Boolean = true
        ): YouTubeAuthBundle {
            val scoped = cookies.mapNotNull { (name, value) ->
                if (name.isBlank() || value.isBlank()) null else YouTubeAuthCookie(
                    name = name,
                    value = value,
                    domain = ".youtube.com",
                    path = "/",
                    secure = true
                )
            }
            return YouTubeAuthBundle(
                cookies = scoped,
                loggedIn = assumeLoggedIn && scoped.any { isImportantYouTubeLoginCookie(it.name) },
                savedAt = savedAt
            ).sanitized(savedAt)
        }
    }
}

const val YOUTUBE_MUSIC_ORIGIN = "https://music.youtube.com"
const val CURRENT_AUTH_SCHEMA_VERSION = 1

internal fun isImportantYouTubeLoginCookie(name: String): Boolean =
    name in setOf("SAPISID", "APISID", "SSID", "SID", "LOGIN_INFO") ||
        name == "__Secure-1PAPISID" || name == "__Secure-3PAPISID" ||
        name == "__Secure-1PSID" || name == "__Secure-3PSID"

internal fun isPersistedYouTubeCookie(name: String): Boolean =
    name in setOf(
        "SID", "HSID", "SSID", "APISID", "SAPISID", "LSID", "LOGIN_INFO", "SIDCC",
        "PREF", "SOCS", "CONSENT", "GPS", "YSC", "VISITOR_INFO1_LIVE", "VISITOR_PRIVACY_METADATA"
    ) || name.startsWith("__Secure-1PSID") || name.startsWith("__Secure-3PSID") ||
        name.startsWith("__Secure-1PAPISID") || name.startsWith("__Secure-3PAPISID") ||
        name.startsWith("__Secure-ROLLOUT_")

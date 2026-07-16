package listentogether

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

fun String.normalizedListenTogetherBaseUrlOrNull(): String? {
    val candidate = trim().trimEnd('/').takeIf { it.isNotBlank() } ?: return null
    val parsed = runCatching { URI(candidate) }.getOrNull() ?: return null
    val scheme = parsed.scheme?.lowercase(Locale.ROOT) ?: return null
    if (scheme != "http" && scheme != "https") return null
    val authority = parsed.rawAuthority?.takeIf { it.isNotBlank() && parsed.userInfo == null } ?: return null
    if (parsed.rawQuery != null || parsed.rawFragment != null) return null
    val normalizedPath = parsed.normalize().rawPath
        ?.trimEnd('/')
        .orEmpty()
        .takeIf { it.isNotBlank() && it != "/" }
        .orEmpty()
    return buildString {
        append(scheme)
        append("://")
        append(authority)
        if (normalizedPath.isNotEmpty()) {
            if (!normalizedPath.startsWith('/')) append('/')
            append(normalizedPath)
        }
    }
}

fun resolveListenTogetherBaseUrl(value: String?): String =
    value?.normalizedListenTogetherBaseUrlOrNull() ?: DEFAULT_LISTEN_TOGETHER_BASE_URL

fun buildListenTogetherWebSocketUrl(baseUrl: String, roomId: String, token: String): String {
    val normalizedBaseUrl = resolveListenTogetherBaseUrl(baseUrl)
    val uri = URI(normalizedBaseUrl)
    val webSocketScheme = if (uri.scheme.equals("https", ignoreCase = true)) "wss" else "ws"
    return "$webSocketScheme://${uri.rawAuthority}${uri.rawPath.orEmpty()}" +
        "/api/rooms/${normalizeListenTogetherRoomId(roomId)}/ws?token=${encodeQueryValue(token)}"
}

fun buildListenTogetherInvite(
    roomId: String,
    inviter: String,
    baseUrl: String
): String {
    val normalizedRoomId = normalizeListenTogetherRoomId(roomId)
    require(validateListenTogetherRoomId(normalizedRoomId)) { "房间号必须为 6 位字母或数字" }
    val normalizedBaseUrl = resolveListenTogetherBaseUrl(baseUrl)
    return buildString {
        append("neriplayer://listen-together/join?roomId=")
        append(encodeQueryValue(normalizedRoomId))
        append("&inviter=")
        append(encodeQueryValue(inviter))
        append("&baseUrl=")
        append(encodeQueryValue(normalizedBaseUrl))
    }
}

fun parseListenTogetherInvite(value: String?): ListenTogetherInvite? {
    val candidate = value?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val uriText = INVITE_URI_PATTERN.find(candidate)?.value ?: candidate
    val uri = runCatching { URI(uriText) }.getOrNull() ?: return null
    if (!uri.scheme.equals("neriplayer", ignoreCase = true)) return null
    if (!uri.host.equals("listen-together", ignoreCase = true)) return null
    if (uri.path?.trim('/') != "join") return null
    val parameters = uri.rawQuery.orEmpty()
        .split('&')
        .mapNotNull { part ->
            val separator = part.indexOf('=')
            if (separator < 0) return@mapNotNull null
            decodeQueryValue(part.substring(0, separator)) to decodeQueryValue(part.substring(separator + 1))
        }
        .toMap()
    val roomId = normalizeListenTogetherRoomId(parameters["roomId"].orEmpty())
    if (!validateListenTogetherRoomId(roomId)) return null
    val baseUrl = parameters["baseUrl"]?.normalizedListenTogetherBaseUrlOrNull()
    return ListenTogetherInvite(
        roomId = roomId,
        inviter = parameters["inviter"]?.trim()?.takeIf { it.isNotBlank() }?.take(24),
        baseUrl = baseUrl
    )
}

private fun encodeQueryValue(value: String): String =
    URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20")

private fun decodeQueryValue(value: String): String = runCatching {
    URLDecoder.decode(value, StandardCharsets.UTF_8)
}.getOrDefault(value)

private val INVITE_URI_PATTERN = Regex("neriplayer://listen-together/join\\?[^\\s]+", RegexOption.IGNORE_CASE)

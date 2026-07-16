package sync

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

private const val DEFAULT_ANDROID_SYNC_REPOSITORY = "neriplayer-backup"
private const val ANDROID_BINARY_BACKUP_PATH = "backup.bin"
private const val ANDROID_JSON_BACKUP_PATH = "backup.json"

data class GitHubRepositoryConfiguration(
    val owner: String,
    val repository: String,
    val defaultBranch: String
)

suspend fun resolveGitHubRepository(
    token: String,
    preferredOwner: String = "",
    preferredRepository: String = "",
    httpClient: HttpClient? = null
): GitHubRepositoryConfiguration {
    require(token.isNotBlank()) { "GitHub Token 不能为空" }
    val ownsClient = httpClient == null
    val client = httpClient ?: defaultSyncHttpClient()
    return try {
        val login = client.get("https://api.github.com/user") { githubHeaders(token) }
            .let { response ->
                checkGitHubResponse(response.status, "GitHub Token 验证失败")
                Json.parseToJsonElement(response.bodyAsText()).jsonObject["login"]
                    ?.jsonPrimitive
                    ?.content
                    ?.takeIf(String::isNotBlank)
                    ?: error("GitHub 用户信息缺少 login")
            }

        if (preferredOwner.isNotBlank() && preferredRepository.isNotBlank()) {
            val preferred = loadRepository(client, token, preferredOwner, preferredRepository)
            if (preferred != null) return preferred
        }

        loadRepository(client, token, login, DEFAULT_ANDROID_SYNC_REPOSITORY)
            ?: createDefaultRepository(client, token, login)
    } finally {
        if (ownsClient) client.close()
    }
}

class AndroidGitHubSyncTransport(
    owner: String,
    repository: String,
    branch: String,
    token: String,
    httpClient: HttpClient? = null
) : FormatAwareRemoteSyncTransport {
    private val ownsClient = httpClient == null
    private val client = httpClient ?: defaultSyncHttpClient()
    private val binaryTransport = GitHubSyncTransport(
        owner = owner,
        repository = repository,
        remotePath = ANDROID_BINARY_BACKUP_PATH,
        branch = branch,
        token = token,
        httpClient = client
    )
    private val jsonTransport = GitHubSyncTransport(
        owner = owner,
        repository = repository,
        remotePath = ANDROID_JSON_BACKUP_PATH,
        branch = branch,
        token = token,
        httpClient = client
    )

    override var usesBinaryFormat: Boolean = true
        private set

    override suspend fun download(): RemoteSyncDocument? {
        binaryTransport.download()?.let {
            usesBinaryFormat = true
            return it
        }
        usesBinaryFormat = false
        return jsonTransport.download().also { document ->
            if (document == null) usesBinaryFormat = true
        }
    }

    override suspend fun upload(content: String, expectedRevision: String?): String? =
        if (usesBinaryFormat) {
            binaryTransport.upload(content, expectedRevision)
        } else {
            jsonTransport.upload(content, expectedRevision)
        }

    override fun close() {
        if (ownsClient) client.close()
    }
}

private suspend fun loadRepository(
    client: HttpClient,
    token: String,
    owner: String,
    repository: String
): GitHubRepositoryConfiguration? {
    val response = client.get("https://api.github.com/repos/$owner/$repository") { githubHeaders(token) }
    if (response.status == HttpStatusCode.NotFound) return null
    checkGitHubResponse(response.status, "GitHub 仓库检查失败")
    return parseRepository(response.bodyAsText())
}

private suspend fun createDefaultRepository(
    client: HttpClient,
    token: String,
    login: String
): GitHubRepositoryConfiguration {
    val payload = buildJsonObject {
        put("name", DEFAULT_ANDROID_SYNC_REPOSITORY)
        put("description", "NeriPlayer backup data")
        put("private", true)
        put("auto_init", true)
    }
    val response = client.post("https://api.github.com/user/repos") {
        githubHeaders(token)
        contentType(ContentType.Application.Json)
        setBody(payload.toString())
    }
    if (response.status == HttpStatusCode.UnprocessableEntity) {
        return loadRepository(client, token, login, DEFAULT_ANDROID_SYNC_REPOSITORY)
            ?: error("GitHub 仓库创建失败：仓库已存在但无法访问")
    }
    checkGitHubResponse(response.status, "GitHub 仓库创建失败")
    return parseRepository(response.bodyAsText())
}

private fun parseRepository(content: String): GitHubRepositoryConfiguration {
    val body = Json.parseToJsonElement(content).jsonObject
    val owner = body["owner"]?.jsonObject?.get("login")?.jsonPrimitive?.content
        ?: body["full_name"]?.jsonPrimitive?.content?.substringBefore('/')
        ?: error("GitHub 仓库信息缺少 owner")
    val repository = body["name"]?.jsonPrimitive?.content
        ?: body["full_name"]?.jsonPrimitive?.content?.substringAfter('/')
        ?: error("GitHub 仓库信息缺少 name")
    val defaultBranch = body["default_branch"]?.jsonPrimitive?.content
        ?.takeIf(String::isNotBlank)
        ?: "main"
    return GitHubRepositoryConfiguration(owner, repository, defaultBranch)
}

private fun io.ktor.client.request.HttpRequestBuilder.githubHeaders(token: String) {
    header(HttpHeaders.Authorization, "Bearer $token")
    header(HttpHeaders.Accept, "application/vnd.github+json")
    header("X-GitHub-Api-Version", "2022-11-28")
    header(HttpHeaders.UserAgent, "NeriPlayer-Windows")
}

private fun checkGitHubResponse(status: HttpStatusCode, action: String) {
    if (status == HttpStatusCode.Unauthorized) error("GitHub Token 无效或已过期")
    check(status.isSuccess()) { "$action HTTP ${status.value}" }
}

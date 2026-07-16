package sync

data class RemoteSyncDocument(
    val content: String,
    val revision: String?
)

class RemoteSyncConflictException(
    val statusCode: Int,
    message: String
) : IllegalStateException(message)

interface RemoteSyncTransport {
    suspend fun download(): RemoteSyncDocument?
    suspend fun upload(content: String, expectedRevision: String?): String?
    fun close()
}

package api.netease

import kotlinx.coroutines.runBlocking

fun main() = runBlocking {
    val service = NeteaseService()
    try {
        service.warmUpSession()
        val session = service.createQrLogin().getOrThrow()
        check(session.key.isNotBlank()) { "二维码 unikey 为空" }
        val check = service.checkQrLogin(session.key).getOrThrow()
        check(check.code in setOf(801, 802, 803)) { "二维码初始状态异常：${check.code}" }
        println("NETEASE_QR_SMOKE_OK code=${check.code}")
    } finally {
        service.close()
    }
}

package api.bili

import kotlinx.coroutines.runBlocking

fun main() = runBlocking {
    val service = BiliService()
    try {
        val session = service.createQrLogin().getOrThrow()
        check(session.key.isNotBlank() && session.qrContent.isNotBlank()) { "Bilibili 二维码内容为空" }
        val state = service.checkQrLogin(session.key).getOrThrow()
        check(state.code in setOf(86101, 86090, 86038, 0)) { "Bilibili 二维码状态异常：${state.code}" }
        println("Bilibili 二维码真实冒烟通过：state=${state.code} ${state.message}")
    } finally {
        service.close()
    }
}

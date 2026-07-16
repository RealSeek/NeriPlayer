package auth

import kotlinx.coroutines.runBlocking

fun main() = runBlocking {
    val result = YouTubeBrowserLogin().login(timeoutMillis = 8_000L)
    val failure = result.exceptionOrNull()
    check(failure is IllegalStateException && failure.message.orEmpty().contains("登录超时")) {
        "Chrome 登录调试链路异常：${failure?.message ?: "隔离会话意外取得登录 Cookie"}"
    }
    println("YouTube Chrome 登录调试链路真实冒烟通过")
}

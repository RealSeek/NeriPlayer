package api.bili

import kotlinx.coroutines.runBlocking

fun main() = runBlocking {
    val service = BiliService()
    try {
        val video = service.searchVideos("周杰伦").getOrThrow().firstOrNull()
            ?: error("Bilibili 搜索没有返回结果")
        val audio = service.resolveBestAudio(video).getOrThrow()
        check(audio.url.startsWith("http")) { "Bilibili 音频地址格式无效" }
        println("Bilibili 匿名接口冒烟成功：${video.bvid}，${audio.bitrateKbps} kbps")
    } finally {
        service.close()
    }
}

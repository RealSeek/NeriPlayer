package api.youtube

import kotlinx.coroutines.runBlocking

fun main(args: Array<String>) = runBlocking {
    val service = YouTubeService()
    try {
        val video = service.searchVideos("baby").getOrThrow().firstOrNull()
            ?: error("YouTube 搜索没有返回结果")
        println("YouTube 搜索冒烟成功：${video.videoId}，${video.title}，${video.uploader}")
        if (args.contains("search-only")) return@runBlocking
        val audio = service.resolveBestAudio(video.videoId).getOrThrow()
        check(audio.url.startsWith("http")) { "YouTube 音频地址格式无效" }
        println("YouTube 音频解析冒烟成功：${video.videoId}，${audio.bitrateKbps} kbps")
    } finally {
        service.close()
    }
}

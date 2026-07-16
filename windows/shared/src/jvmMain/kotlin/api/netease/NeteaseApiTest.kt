package api.netease

import io.ktor.client.*
import io.ktor.client.engine.okhttp.*
import kotlinx.coroutines.runBlocking

/*
 * NeriPlayer - A unified Android player for streaming music and videos from multiple online platforms.
 * Copyright (C) 2025-2025 NeriPlayer developers
 * https://github.com/cwuom/NeriPlayer
 *
 * This software is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 3 of the License, or
 * (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this software.
 * If not, see <https://www.gnu.org/licenses/>.
 */

/**
 * 网易云 API 测试示例
 */
fun main() = runBlocking {
    println("=".repeat(60))
    println("网易云音乐 API 测试")
    println("=".repeat(60))

    // 创建服务实例
    val service = NeteaseService()

    // 预热匿名会话（获取风控所需的匿名 cookie）
    service.warmUpSession()

    // 测试 1: 加密逻辑验证
    println("\n[测试 1] 加密逻辑验证")
    testEncryption()

    // 测试 2: 搜索歌曲
    println("\n[测试 2] 搜索歌曲")
    testSearch(service)

    println("\n" + "=".repeat(60))
    println("测试完成！")
    println("=".repeat(60))
}

private fun testEncryption() {
    try {
        // 测试 MD5
        val md5Result = NeteaseEncryption.md5Hex("test")
        println("✓ MD5 加密: $md5Result")

        // 测试随机密钥生成
        val randomKey = NeteaseEncryption.randomKey()
        println("✓ 随机密钥: $randomKey (长度=${randomKey.length})")

        // 测试 WEAPI 加密
        val weapiParams = mapOf("test" to "value")
        val weapiResult = NeteaseEncryption.weApiEncrypt(weapiParams)
        println("✓ WEAPI 加密: params=${weapiResult["params"]?.take(50)}...")
        println("  encSecKey=${weapiResult["encSecKey"]?.take(50)}...")

        // 测试 EAPI 加密
        val eapiResult = NeteaseEncryption.eApiEncrypt("/api/test", weapiParams)
        println("✓ EAPI 加密: params=${eapiResult["params"]?.take(50)}...")

        // 测试 Linux API 加密
        val linuxResult = NeteaseEncryption.linuxApiEncrypt(weapiParams)
        println("✓ Linux API 加密: eparams=${linuxResult["eparams"]?.take(50)}...")

        println("\n加密逻辑测试通过！✓")
    } catch (e: Exception) {
        println("✗ 加密测试失败: ${e.message}")
        e.printStackTrace()
    }
}

private suspend fun testSearch(service: NeteaseService) {
    try {
        println("正在搜索：周杰伦...")

        val result = service.searchSongs(
            keyword = "周杰伦",
            limit = 5
        )

        result.onSuccess { (songs, totalCount) ->
            println("✓ 搜索成功！共找到 $totalCount 首歌曲")
            println("\n前 5 首歌曲：")
            songs.forEachIndexed { index, song ->
                println("${index + 1}. ${song.name}")
                println("   歌手: ${song.ar.joinToString(", ") { it.name }}")
                println("   专辑: ${song.al?.name ?: "未知"}")
                println("   时长: ${song.dt / 1000}秒")
                println("   ID: ${song.id}")
                println()
            }
        }.onFailure { error ->
            println("✗ 搜索失败: ${error.message}")
            error.printStackTrace()
        }
    } catch (e: Exception) {
        println("✗ 搜索测试异常: ${e.message}")
        e.printStackTrace()
    }
}

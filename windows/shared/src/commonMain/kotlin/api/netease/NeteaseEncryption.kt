package api.netease

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import java.math.BigInteger
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.X509EncodedKeySpec
import java.util.*
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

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
 * 网易云音乐加密工具
 *
 * 实现 WEAPI、EAPI 和 LINUX API 的加密逻辑
 */
object NeteaseEncryption {
    private const val BASE62 = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
    private const val PRESET_KEY = "0CoJUm6Qyw8W8jud"
    private const val IV = "0102030405060708"
    private const val LINUX_KEY = "rFgB&h#%2?^eDg:Q"
    private const val EAPI_KEY = "e82ckenh8dichen8"
    private const val EAPI_FORMAT = "%s-36cd479b6b5-%s-36cd479b6b5-%s"
    private const val EAPI_SALT = "nobody%suse%smd5forencrypt"

    private const val PUBLIC_KEY_PEM = """
-----BEGIN PUBLIC KEY-----
MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQDgtQn2JZ34ZC28NWYpAUd98iZ37BUrX/aKzmFb
t7clFSs6sXqHauqKWqdtLkF2KexO40H1YTX8z2lSgBBOAxLsvaklV8k4cBFK9snQXE9/DDaFt6Rr7iVZ
MldczhC0JNgTz+SHXT6CBHuX3e9SdB1Ua44oncaTWz7OBGLbCiK45wIDAQAB
-----END PUBLIC KEY-----
"""

    private val secureRandom = SecureRandom()
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * 将 Map<String, Any> 转换为 JSON 字符串。
     *
     * kotlinx.serialization 无法直接序列化 Map<String, Any>（Any 无序列化器），
     * 因此手动把每个值包装成 JsonPrimitive 再构建 JsonObject。
     * 网易云 API 的参数值都是标量（String/数字/布尔），符合此处理。
     */
    private fun encodePayload(payload: Map<String, Any?>): String {
        val obj = JsonObject(
            payload.mapValues { (_, value) ->
                when (value) {
                    null -> JsonNull
                    is JsonElement -> value
                    is String -> JsonPrimitive(value)
                    is Number -> JsonPrimitive(value)
                    is Boolean -> JsonPrimitive(value)
                    else -> JsonPrimitive(value.toString())
                }
            }
        )
        return json.encodeToString(JsonElement.serializer(), obj)
    }

    /**
     * 生成随机密钥
     */
    fun randomKey(): String {
        return buildString {
            repeat(16) {
                append(BASE62[secureRandom.nextInt(BASE62.length)])
            }
        }
    }

    /**
     * MD5 哈希
     */
    fun md5Hex(data: String): String {
        val md = MessageDigest.getInstance("MD5")
        val digest = md.digest(data.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * WEAPI 加密
     * 用于大多数 POST 请求
     */
    fun weApiEncrypt(payload: Map<String, Any>): Map<String, String> {
        val jsonStr = encodePayload(payload)
        val secretKey = randomKey()

        // 第一次 AES 加密：使用预设密钥
        val enc1 = aesEncrypt(jsonStr, PRESET_KEY, IV, AesMode.CBC, EncryptFormat.BASE64)

        // 第二次 AES 加密：使用随机密钥
        val params = aesEncrypt(enc1, secretKey, IV, AesMode.CBC, EncryptFormat.BASE64)

        // RSA 加密随机密钥
        val encSecKey = rsaEncrypt(secretKey.reversed())

        return mapOf(
            "params" to params,
            "encSecKey" to encSecKey
        )
    }

    /**
     * EAPI 加密
     * 用于部分敏感接口
     */
    fun eApiEncrypt(url: String, payload: Map<String, Any>): Map<String, String> {
        val data = encodePayload(payload)
        val apiPath = url.replace("/eapi", "/api")

        val message = String.format(
            EAPI_FORMAT,
            apiPath,
            data,
            md5Hex(String.format(EAPI_SALT, apiPath, data))
        )

        val cipher = aesEncrypt(message, EAPI_KEY, "", AesMode.ECB, EncryptFormat.HEX)
            .uppercase(Locale.getDefault())

        return mapOf("params" to cipher)
    }

    /**
     * Linux API 加密
     * 用于部分旧版接口
     */
    fun linuxApiEncrypt(payload: Map<String, Any>): Map<String, String> {
        val jsonStr = encodePayload(payload)
        val cipher = aesEncrypt(jsonStr, LINUX_KEY, "", AesMode.ECB, EncryptFormat.HEX)
        return mapOf("eparams" to cipher)
    }

    /**
     * AES 加密模式
     */
    private enum class AesMode {
        CBC, ECB
    }

    /**
     * 加密输出格式
     */
    private enum class EncryptFormat {
        BASE64, HEX
    }

    /**
     * AES 加密核心实现
     */
    private fun aesEncrypt(
        text: String,
        key: String,
        ivStr: String,
        mode: AesMode,
        format: EncryptFormat
    ): String {
        val secretKey = SecretKeySpec(key.toByteArray(StandardCharsets.UTF_8), "AES")

        val cipher = when (mode) {
            AesMode.CBC -> {
                val ci = Cipher.getInstance("AES/CBC/PKCS5Padding")
                val ivSpec = IvParameterSpec(ivStr.toByteArray(StandardCharsets.UTF_8))
                ci.init(Cipher.ENCRYPT_MODE, secretKey, ivSpec)
                ci
            }
            AesMode.ECB -> {
                val ci = Cipher.getInstance("AES/ECB/PKCS5Padding")
                ci.init(Cipher.ENCRYPT_MODE, secretKey)
                ci
            }
        }

        val encrypted = cipher.doFinal(text.toByteArray(StandardCharsets.UTF_8))

        return when (format) {
            EncryptFormat.BASE64 -> Base64.getEncoder().encodeToString(encrypted)
            EncryptFormat.HEX -> encrypted.joinToString("") { "%02x".format(it) }
        }
    }

    /**
     * RSA 加密（无填充模式，与官方客户端保持一致）
     */
    private fun rsaEncrypt(text: String): String {
        return try {
            val cleanedKey = PUBLIC_KEY_PEM
                .replace("-----BEGIN PUBLIC KEY-----", "")
                .replace("-----END PUBLIC KEY-----", "")
                .replace("\\s".toRegex(), "")

            val keyBytes = Base64.getDecoder().decode(cleanedKey)
            val keySpec = X509EncodedKeySpec(keyBytes)
            val pubKey = KeyFactory.getInstance("RSA")
                .generatePublic(keySpec) as java.security.interfaces.RSAPublicKey

            val message = BigInteger(1, text.toByteArray(StandardCharsets.UTF_8))
            val result = message.modPow(pubKey.publicExponent, pubKey.modulus)

            val keySize = (pubKey.modulus.bitLength() + 7) / 8
            var bytes = result.toByteArray()

            // 确保输出长度与密钥长度一致
            if (bytes.size > keySize) {
                bytes = bytes.copyOfRange(bytes.size - keySize, bytes.size)
            } else if (bytes.size < keySize) {
                val padded = ByteArray(keySize)
                System.arraycopy(bytes, 0, padded, keySize - bytes.size, bytes.size)
                bytes = padded
            }

            bytes.joinToString("") { "%02x".format(it) }
        } catch (e: Exception) {
            throw RuntimeException("RSA 加密失败", e)
        }
    }

    /**
     * 生成匿名设备 ID
     */
    fun anonymous(deviceId: String): String {
        val xorKey = "3go8&$8*3*3h0k(2)2"
        val bytes = deviceId.toByteArray(StandardCharsets.UTF_8)
        val xorBytes = ByteArray(bytes.size) {
            (bytes[it].toInt() xor xorKey[it % xorKey.length].code).toByte()
        }

        val md5 = md5Hex(String(xorBytes, StandardCharsets.UTF_8))
        val encoded = Base64.getUrlEncoder().encodeToString(
            md5.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        )

        val content = "$deviceId $encoded"
        return Base64.getUrlEncoder().encodeToString(content.toByteArray(StandardCharsets.UTF_8))
    }

    /**
     * 生成 WNMC ID
     */
    fun generateWnmcId(): String {
        val letters = CharArray(6) {
            ('a'.code + secureRandom.nextInt(26)).toChar()
        }
        val timestamp = System.currentTimeMillis()
        return "${letters.joinToString("")}.$timestamp.01.0"
    }
}

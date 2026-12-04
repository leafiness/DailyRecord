package com.dailyrecord.app.data

import android.util.Base64
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random

/**
 * 本地轻量加密工具：AES-256/GCM，密钥由应用内固定盐 + 设备标识派生。
 * 用于日记正文等敏感字段的本地存储混淆，防止直接读库明文。
 * 注意：这是设备本地保护，不是跨设备密钥管理；换来换机导出的密文不可跨设备解密。
 */
object Crypto {
    private const val SALT = "dailyrecord.v2.local.key.2026"
    private const val TRANSFORM = "AES/GCM/NoPadding"
    private const val IV_LEN = 12
    private const val TAG_BITS = 128

    @Volatile
    private var cachedKey: SecretKeySpec? = null

    private fun key(deviceId: String): SecretKeySpec {
        cachedKey?.let { return it }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest((SALT + deviceId).toByteArray(Charsets.UTF_8))
        return SecretKeySpec(digest, "AES").also { cachedKey = it }
    }

    fun init(deviceId: String) { cachedKey = key(deviceId) }

    fun encrypt(plain: String, deviceId: String): String {
        if (plain.isEmpty()) return ""
        val iv = ByteArray(IV_LEN).also { Random.nextBytes(it) }
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, key(deviceId), GCMParameterSpec(TAG_BITS, iv))
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(iv + ct, Base64.NO_WRAP)
    }

    fun decrypt(cipherText: String, deviceId: String): String {
        if (cipherText.isEmpty()) return ""
        return try {
            val raw = Base64.decode(cipherText, Base64.NO_WRAP)
            val iv = raw.copyOfRange(0, IV_LEN)
            val ct = raw.copyOfRange(IV_LEN, raw.size)
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, key(deviceId), GCMParameterSpec(TAG_BITS, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        } catch (e: Exception) {
            "" // 解密失败静默降级，避免崩溃
        }
    }
}

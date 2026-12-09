package com.ksu.betawatch.data

import android.util.Base64
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 内置 Token（AES-256-GCM 加密存储）。
 * 注意：解密口令就在本文件里，只能算“混淆级”保护——能被反编译还原。
 * 请务必使用最小权限、可过期的 token，并定期轮换。
 */
object BuiltInToken {

    private const val PASS = "KSUBetaWatcher::builtin::2024::v1"
    private const val IV_B64 = "uxpRUF1fmlqul/du"
    private const val CT_B64 = "fOD3YRu5Iy2IZAVQOxfbV4R6VVvD386EZq6eNZresc+h1zlv9ytPPTGMedyLoeeUAf/fvJ34a4pUvLmGUOHx5YlG+f6yUpebhcNZxYXoNA3E2/R/lp9pQFVRQcLWacKGBtIrzVMWTCHPXFuD8g=="

    @Volatile
    private var cached: String? = null

    fun get(): String? {
        cached?.let { return it }
        return try {
            val key = MessageDigest.getInstance("SHA-256").digest(PASS.toByteArray(Charsets.UTF_8))
            val iv = Base64.decode(IV_B64, Base64.NO_WRAP)
            val ct = Base64.decode(CT_B64, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8).also { cached = it }
        } catch (e: Exception) {
            null
        }
    }
}

package com.example.crypto

import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object BridgeCrypto {
    private const val PREFIX = "e2ee:v1:"
    private const val KEY_CHECK_PLAINTEXT = "BRIDGELINE_E2EE_VERIFIED_V1"
    private const val PBKDF2_ITERATIONS = 100_000
    private const val KEY_LENGTH_BITS = 256
    private const val GCM_IV_BYTES = 12
    private const val GCM_TAG_BITS = 128

    private val secureRandom = SecureRandom()

    fun deriveKey(passphrase: String, userId: String): SecretKey {
        val salt = "BridgeLine-E2EE-v1:$userId".toByteArray(StandardCharsets.UTF_8)
        val spec = PBEKeySpec(
            passphrase.toCharArray(),
            salt,
            PBKDF2_ITERATIONS,
            KEY_LENGTH_BITS
        )
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val keyBytes = factory.generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(keyBytes, "AES")
    }

    fun encrypt(plaintext: String, key: SecretKey): String {
        val iv = ByteArray(GCM_IV_BYTES)
        secureRandom.nextBytes(iv)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val encrypted = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val ctB64 = Base64.encodeToString(encrypted, Base64.NO_WRAP)
        return "$PREFIX$ivB64:$ctB64"
    }

    fun decrypt(payload: String, key: SecretKey?): String? {
        if (payload.isBlank()) return ""
        if (!payload.startsWith(PREFIX)) return payload
        if (key == null) return null
        return try {
            val rest = payload.removePrefix(PREFIX)
            val separatorIndex = rest.indexOf(':')
            if (separatorIndex <= 0) return null
            val iv = Base64.decode(rest.substring(0, separatorIndex), Base64.NO_WRAP)
            val ct = Base64.decode(rest.substring(separatorIndex + 1), Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ct), StandardCharsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    fun decryptOrPlaceholder(payload: String, key: SecretKey?): String {
        return decrypt(payload, key) ?: "Encrypted message — unlock with passphrase"
    }

    fun createKeyCheckToken(key: SecretKey): String =
        encrypt(KEY_CHECK_PLAINTEXT, key)

    fun verifyKeyCheckToken(token: String, key: SecretKey): Boolean =
        decrypt(token, key) == KEY_CHECK_PLAINTEXT

    fun generateStrongPassphrase(): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"
        return (0 until 4).joinToString("-") {
            buildString(5) {
                repeat(5) {
                    append(alphabet[secureRandom.nextInt(alphabet.length)])
                }
            }
        }
    }
}

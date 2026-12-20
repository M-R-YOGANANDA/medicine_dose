package com.smartdosing.app.data.local.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Handles password hashing and optional Android Keystore AES-GCM credential protection.
 * Never logs or persists passwords in plain text.
 */
object SecureCredentialStore {

    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "SmartDosingDeviceSecretKey"
    private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_LENGTH_BITS = 128

    private val random = SecureRandom()

    data class PasswordHashRecord(
        val saltBase64: String,
        val hashBase64: String
    )

    fun hashPassword(passwordChars: CharArray): PasswordHashRecord {
        val salt = ByteArray(16)
        random.nextBytes(salt)
        val digest = computeSaltedSha256(salt, passwordChars)
        return PasswordHashRecord(
            saltBase64 = Base64.getEncoder().encodeToString(salt),
            hashBase64 = Base64.getEncoder().encodeToString(digest)
        )
    }

    fun verifyPassword(
        candidateChars: CharArray,
        saltBase64: String,
        expectedHashBase64: String
    ): Boolean {
        if (saltBase64.isBlank() || expectedHashBase64.isBlank() || candidateChars.isEmpty()) {
            return false
        }
        return try {
            val salt = Base64.getDecoder().decode(saltBase64)
            val expected = Base64.getDecoder().decode(expectedHashBase64)
            val actual = computeSaltedSha256(salt, candidateChars)
            MessageDigest.isEqual(expected, actual)
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    fun clearChars(chars: CharArray) {
        chars.fill('\u0000')
    }

    /**
     * Encrypts sensitive credential bytes (such as Wi-Fi PSK awaiting ESP8266 sync)
     * using Android Keystore AES-GCM when running on device.
     */
    fun encryptForPendingSync(secretChars: CharArray): String? {
        if (secretChars.isEmpty()) return null
        val bytes = charsToUtf8Bytes(secretChars)
        return try {
            val key = getOrCreateKeystoreSecretKey()
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val encrypted = cipher.doFinal(bytes)
            val packed = ByteBuffer.allocate(1 + iv.size + encrypted.size)
                .put(iv.size.toByte())
                .put(iv)
                .put(encrypted)
                .array()
            Base64.getEncoder().encodeToString(packed)
        } catch (_: Exception) {
            null
        } finally {
            bytes.fill(0)
        }
    }

    fun decryptPendingSync(encodedPayload: String?): CharArray? {
        if (encodedPayload.isNullOrBlank()) return null
        return try {
            val raw = Base64.getDecoder().decode(encodedPayload)
            val buffer = ByteBuffer.wrap(raw)
            val ivLen = buffer.get().toInt() and 0xFF
            val iv = ByteArray(ivLen)
            buffer.get(iv)
            val cipherText = ByteArray(buffer.remaining())
            buffer.get(cipherText)
            val key = getOrCreateKeystoreSecretKey()
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            val plainBytes = cipher.doFinal(cipherText)
            val charBuffer = StandardCharsets.UTF_8.decode(ByteBuffer.wrap(plainBytes))
            val result = CharArray(charBuffer.remaining())
            charBuffer.get(result)
            plainBytes.fill(0)
            result
        } catch (_: Exception) {
            null
        }
    }

    private fun computeSaltedSha256(salt: ByteArray, passwordChars: CharArray): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(salt)
        val pwdBytes = charsToUtf8Bytes(passwordChars)
        return try {
            digest.update(pwdBytes)
            // 10,000 stretching iterations for local password hash hardening
            var hash = digest.digest()
            repeat(10_000) {
                digest.reset()
                digest.update(salt)
                hash = digest.digest(hash)
            }
            hash
        } finally {
            pwdBytes.fill(0)
        }
    }

    private fun charsToUtf8Bytes(chars: CharArray): ByteArray {
        val byteBuffer = StandardCharsets.UTF_8.encode(CharBuffer.wrap(chars))
        val bytes = ByteArray(byteBuffer.remaining())
        byteBuffer.get(bytes)
        if (byteBuffer.hasArray()) {
            byteBuffer.array().fill(0)
        }
        return bytes
    }

    private fun getOrCreateKeystoreSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            KEYSTORE_PROVIDER
        )
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }
}

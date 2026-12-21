package com.forge.ai.data.local

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class KeyEncryptionException(message: String, cause: Throwable? = null) :
    IllegalStateException(message, cause)

class SecureKeyStore(
    private val alias: String = "forge_ai_nvidia_key_aes",
    private val keyProvider: (() -> SecretKey)? = null
) {

    private val transformation = "AES/GCM/NoPadding"
    private val prefix = "enc_v1:"

    private fun getOrCreateKey(): SecretKey {
        keyProvider?.let { return it() }
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = keyStore.getKey(alias, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    fun encrypt(plaintext: String): String {
        val clean = plaintext.trim()
        if (clean.isEmpty()) return ""
        return try {
            val cipher = Cipher.getInstance(transformation)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val encrypted = cipher.doFinal(clean.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(1 + iv.size + encrypted.size)
            combined[0] = iv.size.toByte()
            System.arraycopy(iv, 0, combined, 1, iv.size)
            System.arraycopy(encrypted, 0, combined, 1 + iv.size, encrypted.size)
            prefix + Base64.encodeToString(combined, Base64.NO_WRAP)
        } catch (err: Throwable) {
            throw KeyEncryptionException("Failed to encrypt secret with Android Keystore", err)
        }
    }

    fun decrypt(stored: String): String {
        if (stored.isBlank()) return ""
        if (!stored.startsWith(prefix)) return ""
        return runCatching {
            val raw = Base64.decode(stored.removePrefix(prefix), Base64.NO_WRAP)
            require(raw.isNotEmpty())
            val ivSize = raw[0].toInt() and 0xFF
            val iv = raw.copyOfRange(1, 1 + ivSize)
            val ciphertext = raw.copyOfRange(1 + ivSize, raw.size)
            val cipher = Cipher.getInstance(transformation)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrDefault("")
    }

    fun encryptLegacyValue(stored: String): String {
        if (stored.isBlank() || stored.startsWith(prefix)) return stored
        return encrypt(stored)
    }

    fun redactSecrets(value: String): String = SECRET_PATTERN.replace(value, "[REDACTED_SECRET]")

    companion object {
        private val SECRET_PATTERN = Regex(
            "(?i)(gsk_[A-Za-z0-9_-]{8,}|hf_[A-Za-z0-9_-]{8,}|nvapi-[A-Za-z0-9_-]{8,}|sk-or-v1-[A-Za-z0-9]{8,}|AIza[A-Za-z0-9_-]{10,}|Bearer\\s+[A-Za-z0-9._-]{8,})"
        )
    }
}

internal fun redactProviderError(raw: String): String = raw
    .replace(Regex("(?i)(?:Bearer\\s+)?(?:kado_(?:eu|er|ac|live)_|gsk_)[A-Za-z0-9_-]+"), "[redacted]")
    .replace(Regex("(?i)\\b[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\\b"), "")
    .replace(Regex("(?i)\\b(?:acct|account|org|user)[_-][A-Za-z0-9_-]{6,}\\b"), "")
    .replace(Regex("\\s{2,}"), " ")
    .trim(' ', '.', ':', ',', ';')

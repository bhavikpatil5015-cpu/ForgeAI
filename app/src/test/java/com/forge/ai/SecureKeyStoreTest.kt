package com.forge.ai

import com.forge.ai.data.local.KeyEncryptionException
import com.forge.ai.data.local.SecureKeyStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Test

class SecureKeyStoreTest {

    @Test
    fun `encrypt throws KeyEncryptionException and never returns raw plaintext when Keystore fails`() {
        val secret = "sk-or-v1-super-secret-api-key"
        val failingStore = SecureKeyStore(
            keyProvider = { throw IllegalStateException("Simulated AndroidKeyStore unavailable") }
        )

        try {
            val result = failingStore.encrypt(secret)
            fail("Expected KeyEncryptionException, got: $result")
        } catch (ex: KeyEncryptionException) {
            assertFalse(ex.message.orEmpty().contains(secret))
        }
    }

    @Test
    fun `encrypt returns empty for blank input and rejects plaintext legacy values`() {
        val failingStore = SecureKeyStore(
            keyProvider = { throw IllegalStateException("Simulated AndroidKeyStore unavailable") }
        )

        assertEquals("", failingStore.encrypt("   "))
        assertEquals("", failingStore.decrypt("   "))
        assertEquals("", failingStore.decrypt("  legacy-key  "))
    }

    @Test
    fun `never persists credentials in plaintext and redacts known provider keys`() {
        val store = SecureKeyStore(keyProvider = { throw IllegalStateException("unavailable") })
        assertEquals("", store.decrypt("nvapi-1234567890"))
        assertEquals("key=[REDACTED_SECRET]", store.redactSecrets("key=nvapi-1234567890"))
    }
}

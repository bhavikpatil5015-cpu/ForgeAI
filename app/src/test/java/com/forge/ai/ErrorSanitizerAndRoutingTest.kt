package com.forge.ai

import com.forge.ai.data.remote.NvidiaNimClient
import com.forge.ai.domain.model.NvidiaModelCatalog
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ErrorSanitizerAndRoutingTest {

    @Test
    fun `gemma-3-12b-it is excluded from NIM presets while nemotron lightning is preserved`() {
        val ids = NvidiaModelCatalog.presets.map { it.id }
        assertFalse(ids.contains("google/gemma-3-12b-it"))
        assertTrue(NvidiaModelCatalog.retiredModels.contains("google/gemma-3-12b-it"))
        assertTrue(ids.contains("nvidia/nemotron-3.5-lightning-30b-a3b"))
    }

    @Test
    fun `sanitizeProviderError strips internal UUIDs and account IDs`() {
        val raw = "404 Function 7a2f1c90-1234-4abc-9def-0123456789ab: Not found for account acct_99887766"
        val clean = NvidiaNimClient.sanitizeProviderError(raw)
        assertFalse(clean.contains("7a2f1c90-1234-4abc-9def-0123456789ab"))
        assertFalse(clean.contains("acct_99887766"))
        assertTrue(clean.contains("Not found"))
    }
}

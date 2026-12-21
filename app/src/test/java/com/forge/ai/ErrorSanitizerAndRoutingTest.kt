package com.forge.ai

import com.forge.ai.data.local.redactProviderError
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ErrorSanitizerAndRoutingTest {

    @Test
    fun `sanitizeProviderError strips internal UUIDs and account IDs`() {
        val raw = "404 Function 7a2f1c90-1234-4abc-9def-0123456789ab: Not found for account acct_99887766"
        val clean = redactProviderError(raw)
        assertFalse(clean.contains("7a2f1c90-1234-4abc-9def-0123456789ab"))
        assertFalse(clean.contains("acct_99887766"))
        assertTrue(clean.contains("Not found"))
    }
}

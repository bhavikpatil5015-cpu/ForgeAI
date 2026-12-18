package com.forge.ai

import com.forge.ai.data.remote.NvidiaNimClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException

class ConnectionTestResultTest {

    private val client = NvidiaNimClient()

    @Test
    fun `parses 200 success with latency`() {
        val res = client.parseConnectionResponse(200, "{}", 142L)
        assertTrue(res.isSuccess)
        assertEquals(200, res.statusCode)
        assertEquals("Connected • 200 • 142 ms", res.label)
    }

    @Test
    fun `parses 401 and 429 error responses cleanly`() {
        val authErr = client.parseConnectionResponse(401, "{\"error\":{\"message\":\"Bad API key\"}}", 88L)
        assertFalse(authErr.isSuccess)
        assertEquals(401, authErr.statusCode)
        assertTrue(authErr.label.startsWith("Failed • 401 • Bad API key"))

        val rateErr = client.parseConnectionResponse(429, "", 64L)
        assertFalse(rateErr.isSuccess)
        assertEquals(429, rateErr.statusCode)
        assertTrue(rateErr.label.contains("Rate limit exceeded"))
    }

    @Test
    fun `formats timeout exception cleanly`() {
        val timeout = client.formatConnectionException(SocketTimeoutException("timeout"), 15000L)
        assertFalse(timeout.isSuccess)
        assertNull(timeout.statusCode)
        assertEquals("Failed • Request timed out • 15000 ms", timeout.label)
    }
}

package com.forge.ai

import com.forge.ai.data.remote.ForgeIdeBridgeClient
import com.forge.ai.data.remote.ForgeIdeServerEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForgeIdeBridgeClientTest {

    @Test
    fun `toWebSocketUrl converts http and https cleanly`() {
        assertEquals(
            "ws://127.0.0.1:8787/ws/ide",
            ForgeIdeBridgeClient.toWebSocketUrl("http://127.0.0.1:8787")
        )
        assertEquals(
            "wss://ide.example.com/ws/ide",
            ForgeIdeBridgeClient.toWebSocketUrl("https://ide.example.com/")
        )
    }

    @Test
    fun `parseHealthAndProviders parses healthy bridge and configured providers`() {
        val res = ForgeIdeBridgeClient.parseHealthAndProviders(
            healthCode = 200,
            healthBody = """{"status":"ok","service":"forge-ide-control-plane"}""",
            providersBody = """{"providers":[{"name":"Gemini","model":"gemini-2.5-flash","configured":true},{"name":"Groq","model":"llama-3.3","configured":false}]}""",
            latencyMs = 18L
        )
        assertTrue(res.ok)
        assertEquals("Connected • 200 • 18 ms", res.label)
        assertEquals("Active: Gemini (gemini-2.5-flash)", res.providersSummary)
    }

    @Test
    fun `parseHealthAndProviders handles non-200 response`() {
        val res = ForgeIdeBridgeClient.parseHealthAndProviders(
            healthCode = 503,
            healthBody = "unavailable",
            providersBody = null,
            latencyMs = 42L
        )
        assertFalse(res.ok)
        assertEquals("Failed • HTTP 503 • 42 ms", res.label)
    }

    @Test
    fun `parseServerEvent parses phase, dag, diff_applied, rollback_ack, and verification_output`() {
        val phase = ForgeIdeBridgeClient.parseServerEvent(
            """{"type":"phase_changed","from":"IDLE","to":"PLANNING","reason":"Decomposing"}"""
        ) as ForgeIdeServerEvent.PhaseChanged
        assertEquals("PLANNING", phase.to)

        val dag = ForgeIdeBridgeClient.parseServerEvent(
            """{"type":"dag_created","dag":{"goal":"Test","nodes":[{"id":"n1","title":"Edit","assignedAgent":"coder","status":"pending","retries":0}]}}"""
        ) as ForgeIdeServerEvent.DagCreated
        assertEquals(1, dag.nodes.size)
        assertEquals("n1", dag.nodes[0].id)

        val applied = ForgeIdeBridgeClient.parseServerEvent(
            """{"type":"diff_applied","nodeId":"n1","filePath":"src/a.ts","checkpointId":"chk-1","changedFiles":["src/a.ts"],"canRollback":true}"""
        ) as ForgeIdeServerEvent.DiffApplied
        assertTrue(applied.canRollback)
        assertEquals("chk-1", applied.checkpointId)

        val rollback = ForgeIdeBridgeClient.parseServerEvent(
            """{"type":"rollback_ack","checkpointId":"chk-1","restoredFiles":["src/a.ts"],"canRollback":false}"""
        ) as ForgeIdeServerEvent.RollbackAck
        assertFalse(rollback.canRollback)
        assertEquals(listOf("src/a.ts"), rollback.restoredFiles)

        val verify = ForgeIdeBridgeClient.parseServerEvent(
            """{"type":"verification_output","stream":"stdout","text":"13/13 pass","done":true,"exitCode":0,"durationMs":1200,"passed":true}"""
        ) as ForgeIdeServerEvent.VerificationOutput
        assertTrue(verify.done)
        assertEquals(true, verify.passed)
        assertEquals(0, verify.exitCode)
    }
}

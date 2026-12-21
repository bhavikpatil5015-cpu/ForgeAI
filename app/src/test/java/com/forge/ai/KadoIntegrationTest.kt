package com.forge.ai

import com.forge.ai.data.remote.KadoAuthManager
import com.forge.ai.data.remote.KadoClient
import com.forge.ai.data.remote.KadoFailure
import com.forge.ai.domain.model.InferenceMessage
import com.forge.ai.data.remote.KadoOAuthPolicy
import com.forge.ai.domain.agent.AgentEvent
import com.forge.ai.domain.agent.UnifiedExecutionRuntime
import com.forge.ai.domain.model.ToolExecutionLog
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

class KadoIntegrationTest {
    @Test fun `unauthorized inference refreshes once and uses returned model`() = runTest {
        val tokens = mutableListOf<String?>()
        val client = KadoClient({ rejected ->
            tokens += rejected
            if (rejected == null) "kado_eu_old" else "kado_eu_new"
        }, OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals(KadoClient.INFERENCE_URL, request.url.toString())
            val accepted = request.header("Authorization") == "Bearer kado_eu_new"
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(if (accepted) 200 else 401).message("test")
                .body("""{"model":"reported","choices":[{"message":{"role":"assistant","content":"ok"}}]}""".toResponseBody())
                .build()
        }.build())
        val reply = client.chatComplete(listOf(InferenceMessage("user", "Hello")), null, 0.0)
        assertEquals("reported", reply.responseModel)
        assertEquals(listOf(null, "kado_eu_old"), tokens)
    }

    @Test fun `rate limit prevents additional requests during Retry-After`() = runTest {
        var requests = 0
        val client = KadoClient({ "kado_eu_test" }, OkHttpClient.Builder().addInterceptor { chain ->
            requests++
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(429).message("test").header("Retry-After", "90").body("".toResponseBody()).build()
        }.build())
        repeat(2) {
            val error = runCatching {
                client.chatComplete(listOf(InferenceMessage("user", "Hello")), null, 0.0)
            }.exceptionOrNull() as KadoFailure
            assertEquals(429, error.status)
            assertTrue(error.retryAfterMs in 1..90_000)
        }
        assertEquals(1, requests)
    }

    @Test fun `partial streaming text is emitted but a missing terminator fails`() = runTest {
        val client = KadoClient({ "kado_eu_test" }, OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("test")
                .body(("""data: {"model":"reported","choices":[{"delta":{"content":"partial"}}]}""" + "\n\n").toResponseBody())
                .build()
        }.build())
        val chunks = mutableListOf<String>()
        var model = ""
        val failure = runCatching {
            client.streamChat(listOf(InferenceMessage("user", "Hello")), 0.0, onModel = { model = it })
                .collect { chunks += it }
        }.exceptionOrNull()
        assertEquals(listOf("partial"), chunks)
        assertEquals("reported", model)
        assertTrue(failure is java.io.IOException)
    }
    @Test fun `provider failure never repeats a started tool action`() = runTest {
        var attempts = 0
        val events = UnifiedExecutionRuntime(retryLimit = 2).run("test", retryPredicate = { true }) {
            flow {
                attempts++
                emit(AgentEvent.ToolStarted(ToolExecutionLog(toolName = "write_file", argumentsJson = "{}")))
                throw java.io.IOException("429")
            }
        }.toList()
        assertEquals(1, attempts)
        assertTrue(events.any { it is AgentEvent.Error })
    }
    @Test fun `callback rejects wrong state duplicate parameters and expired code`() {
        val now = 10_000_000L
        val good = "com.forge.ai:/oauth/callback?code=kado_ac_example&state=secret"
        assertTrue(KadoOAuthPolicy.validCallback(good, "secret", now - 1000, now))
        assertFalse(KadoOAuthPolicy.validCallback(good, "other", now - 1000, now))
        assertFalse(KadoOAuthPolicy.validCallback(good + "&state=secret", "secret", now - 1000, now))
        assertFalse(KadoOAuthPolicy.validCallback(good, "secret", now - 301_000, now))
        assertFalse(KadoOAuthPolicy.validCallback("com.forge.ai://evil/oauth/callback?code=kado_ac_x&state=secret", "secret", now - 1000, now))
    }
    @Test fun `registered OAuth redirect and public client ID are fixed`() {
        assertEquals("app_igWTcpWwtfwJNg9rC_mlwg", KadoAuthManager.DEFAULT_CLIENT_ID)
        assertEquals("com.forge.ai:/oauth/callback", KadoAuthManager.REDIRECT_URI)
        assertTrue(KadoOAuthPolicy.validClientId("app_igWTcpWwtfwJNg9rC_mlwg"))
        assertFalse(KadoOAuthPolicy.validClientId("kado_live_secret"))
    }

    @Test fun `reported model is distinct from the requested alias and legacy labels`() {
        val response = kotlinx.serialization.json.Json.decodeFromString<com.forge.ai.domain.model.InferenceChatResponse>(
            """{"model":"reported-by-provider"}"""
        )
        val message = com.forge.ai.domain.model.ChatMessage(
            role = com.forge.ai.domain.model.MessageRole.ASSISTANT, content = "Answer", modelId = "legacy-label"
        )
        assertEquals(null, message.inferenceLabel)
        assertEquals("Kado · reported-by-provider",
            message.copy(inferenceProvider = "Kado", modelId = response.model.orEmpty()).inferenceLabel)
        assertEquals("Kado · Model not reported", message.copy(inferenceProvider = "Kado", modelId = "").inferenceLabel)
    }
}

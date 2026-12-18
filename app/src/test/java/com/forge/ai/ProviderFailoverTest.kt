package com.forge.ai

import com.forge.ai.data.local.WorkspaceRepository
import com.forge.ai.data.remote.NvidiaNimClient
import com.forge.ai.domain.agent.AgentEvent
import com.forge.ai.domain.agent.ForgeAgentEngine
import com.forge.ai.domain.model.ChatMessage
import com.forge.ai.domain.model.ForgeSettings
import com.forge.ai.domain.model.MessageRole
import com.forge.ai.domain.model.ProviderCatalog
import com.forge.ai.domain.tools.ToolRegistry
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class ProviderFailoverTest {

    @Test
    fun `provider catalog includes only openrouter and nvidia_nim providers`() {
        val ids = ProviderCatalog.presets.map { it.id }
        assertEquals(2, ids.size)
        assertTrue(ids.containsAll(listOf("openrouter", "nvidia_nim")))
    }

    @Test
    fun `assistant switches to backup provider when primary fails with 429`() = runTest {
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                if (url.contains("primary.local")) {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(429)
                        .message("Too Many Requests")
                        .body("{\"error\":{\"message\":\"rate limited\"}}".toResponseBody("application/json".toMediaType()))
                        .build()
                } else {
                    val sse = "data: {\"choices\":[{\"delta\":{\"content\":\"Backup OK\"}}]}\n\ndata: [DONE]\n\n"
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(sse.toResponseBody("text/event-stream".toMediaType()))
                        .build()
                }
            }
            .build()

        val tmpDir = Files.createTempDirectory("forge_test").toFile()
        val fakeContext = object : android.content.ContextWrapper(null) {
            override fun getFilesDir() = tmpDir
        }

        val engine = ForgeAgentEngine(
            nimClient = NvidiaNimClient(client),
            toolRegistry = ToolRegistry(WorkspaceRepository(fakeContext))
        )

        val settings = ForgeSettings(
            apiKey = "primary-key",
            baseUrl = "https://primary.local/v1",
            autoFailoverEnabled = true,
            failoverApiKey = "backup-key",
            failoverBaseUrl = "https://backup.local/v1",
            failoverModel = "llama-3.3-70b-versatile"
        )

        val events = engine.runAssistant(
            history = listOf(ChatMessage(role = MessageRole.USER, content = "hi")),
            settings = settings
        ).toList()

        assertTrue(events.any { it is AgentEvent.Status && it.text.contains("backup") })
        val content = events.filterIsInstance<AgentEvent.ContentDelta>().joinToString("") { it.text }
        assertEquals("Backup OK", content)
        tmpDir.deleteRecursively()
    }
}

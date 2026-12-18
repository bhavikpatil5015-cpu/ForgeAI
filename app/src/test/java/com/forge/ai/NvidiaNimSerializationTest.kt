package com.forge.ai

import com.forge.ai.domain.model.NimChatRequest
import com.forge.ai.domain.model.NimChatResponse
import com.forge.ai.domain.model.NimMessage
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NvidiaNimSerializationTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    @Test
    fun `serializes chat request with model and messages`() {
        val req = NimChatRequest(
            model = "meta/llama-3.3-70b-instruct",
            messages = listOf(
                NimMessage(role = "system", content = "Be helpful"),
                NimMessage(role = "user", content = "Hello")
            ),
            stream = true
        )
        val raw = json.encodeToString(req)
        assertTrue(raw.contains("meta/llama-3.3-70b-instruct"))
        assertTrue(raw.contains("\"stream\":true"))
    }

    @Test
    fun `deserializes tool call response from NVIDIA NIM`() {
        val payload = """
            {
              "id": "chatcmpl-123",
              "choices": [
                {
                  "index": 0,
                  "message": {
                    "role": "assistant",
                    "content": null,
                    "tool_calls": [
                      {
                        "id": "call_abc",
                        "type": "function",
                        "function": {
                          "name": "web_search",
                          "arguments": "{\"query\":\"nvidia nim\"}"
                        }
                      }
                    ]
                  },
                  "finish_reason": "tool_calls"
                }
              ]
            }
        """.trimIndent()

        val resp = json.decodeFromString<NimChatResponse>(payload)
        val msg = resp.choices.first().message
        assertNotNull(msg)
        val call = msg!!.toolCalls!!.first()
        assertEquals("call_abc", call.id)
        assertEquals("web_search", call.function.name)
        assertTrue(call.function.arguments.contains("nvidia nim"))
    }
}

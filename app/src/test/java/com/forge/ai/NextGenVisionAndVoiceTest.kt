package com.forge.ai

import com.forge.ai.data.remote.NvidiaNimClient
import com.forge.ai.domain.model.ChatMessage
import com.forge.ai.domain.model.MessageRole
import com.forge.ai.domain.model.NimChatRequest
import com.forge.ai.domain.model.NimMessage
import com.forge.ai.ui.screens.cleanTextForSpeech
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NextGenVisionAndVoiceTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `encodeChatRequestJson formats multimodal messages as OpenAI content array`() {
        val client = NvidiaNimClient()
        val req = NimChatRequest(
            model = "google/gemma-4-31b-it:free",
            messages = listOf(
                NimMessage(role = "system", content = "You are helpful."),
                NimMessage(
                    role = "user",
                    content = "What is in this screenshot?",
                    imageDataUris = listOf("data:image/jpeg;base64,AAAA")
                )
            )
        )

        val encoded = client.encodeChatRequestJson(req)
        val root = json.parseToJsonElement(encoded).jsonObject
        val msgs = root["messages"]!!.jsonArray

        // System message stays a plain string
        assertTrue(msgs[0].jsonObject["content"] is JsonPrimitive)
        assertEquals("You are helpful.", msgs[0].jsonObject["content"]!!.jsonPrimitive.content)

        // User message with image becomes a content array
        val contentArr = msgs[1].jsonObject["content"] as JsonArray
        assertEquals(2, contentArr.size)
        assertEquals("text", contentArr[0].jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("What is in this screenshot?", contentArr[0].jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals("image_url", contentArr[1].jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals(
            "data:image/jpeg;base64,AAAA",
            contentArr[1].jsonObject["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content
        )
    }

    @Test
    fun `ChatMessage preserves imageDataUris through JSON round-trip`() {
        val msg = ChatMessage(
            role = MessageRole.USER,
            content = "Check this UI",
            imageDataUris = listOf("data:image/jpeg;base64,XYZ")
        )
        val encoded = json.encodeToString(msg)
        val decoded = json.decodeFromString<ChatMessage>(encoded)
        assertEquals(listOf("data:image/jpeg;base64,XYZ"), decoded.imageDataUris)
    }

    @Test
    fun `cleanTextForSpeech strips thinking tags code blocks and markdown syntax`() {
        val raw = """
            <think>Internal reasoning here</think>
            **Hello!** Check [Kotlin Docs](https://kotlinlang.org) for details:
            ```kotlin
            println("hi")
            ```
            - Item one
        """.trimIndent()

        val cleaned = cleanTextForSpeech(raw)
        assertEquals("Hello! Check Kotlin Docs for details: code block - Item one", cleaned)
    }
}

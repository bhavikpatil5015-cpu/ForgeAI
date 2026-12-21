package com.forge.ai

import com.forge.ai.domain.model.ChatMessage
import com.forge.ai.domain.model.MessageRole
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

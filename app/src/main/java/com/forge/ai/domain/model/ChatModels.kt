package com.forge.ai.domain.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class ForgeMode {
    ASSISTANT,
    AGENT
}

@Serializable
enum class MessageRole {
    USER,
    ASSISTANT,
    SYSTEM
}

@Serializable
enum class ToolStatus {
    RUNNING,
    SUCCESS,
    ERROR
}

@Serializable
data class ToolExecutionLog(
    val id: String = UUID.randomUUID().toString(),
    val toolName: String,
    val argumentsJson: String,
    val output: String = "",
    val status: ToolStatus = ToolStatus.RUNNING,
    val durationMs: Long = 0L
)

@Serializable
data class ChatCitationSource(
    val index: Int,
    val title: String,
    val url: String,
    val domain: String,
    val snippet: String = ""
)

@Serializable
data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: MessageRole,
    val content: String,
    val mode: ForgeMode = ForgeMode.ASSISTANT,
    val modelId: String = "",
    val citations: List<ChatCitationSource> = emptyList(),
    val toolLogs: List<ToolExecutionLog> = emptyList(),
    val imageDataUris: List<String> = emptyList(),
    val isStreaming: Boolean = false,
    val isError: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis()
)

@Serializable
data class ChatSession(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "New Forge Chat",
    val mode: ForgeMode = ForgeMode.ASSISTANT,
    val messages: List<ChatMessage> = emptyList(),
    val isPinned: Boolean = false,
    val updatedAtMs: Long = System.currentTimeMillis()
)

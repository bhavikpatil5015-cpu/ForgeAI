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
    ERROR,
    BLOCKED,
    CANCELLED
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
    val timestampMs: Long = System.currentTimeMillis(),
    val inferenceProvider: String = "",
    val fallbackReason: String = "",
    val taskOnly:Boolean=false,
    val taskId:String="",
    val artifact:String="",
    val artifactName:String="",
    val cloudEligible: Boolean = false,
    val restoredFromCloud: Boolean = false
) {
    val inferenceLabel: String?
        get() = inferenceProvider.takeIf { it.isNotBlank() }?.let {
            "$it · ${modelId.ifBlank { "Model not reported" }}"
        }
}

@Serializable
data class ChatSession(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "New Forge Chat",
    val mode: ForgeMode = ForgeMode.ASSISTANT,
    val messages: List<ChatMessage> = emptyList(),
    val isPinned: Boolean = false,
    val developmentState: String = "idle",
    val updatedAtMs: Long = System.currentTimeMillis(),
    val experiences: List<com.forge.ai.domain.cortex.Experience> = emptyList(),
    val cloudOwner: String? = null,
    val hiddenFromHistory: Boolean = false,
    val pendingCloudTitle: String? = null
)

fun ChatSession.recoverInterrupted(): ChatSession {
    if (developmentState != "running" && messages.none { it.isStreaming }) return this
    return copy(
        developmentState = if (developmentState == "running") "paused" else developmentState,
        messages = messages.map { message ->
            if (!message.isStreaming) message else message.copy(
                isStreaming = false,
                isError = true,
                content = if (message.content.isBlank()) "Response interrupted." else message.content + "\n\nResponse interrupted.",
                toolLogs = message.toolLogs.map { log ->
                    if (log.status == ToolStatus.RUNNING) log.copy(
                        status = ToolStatus.CANCELLED,
                        output = "Interrupted before the outcome was confirmed."
                    ) else log
                }
            )
        }
    )
}

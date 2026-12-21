package com.forge.ai.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.JsonObject

@Serializable
data class InferenceMessage(
    val role: String,
    val content: String? = null,
    @SerialName("tool_calls") val toolCalls: List<InferenceToolCall>? = null,
    @SerialName("tool_call_id") val toolCallId: String? = null,
    val name: String? = null,
    @Transient val imageDataUris: List<String> = emptyList(),
    @Transient val responseModel: String = ""
)

@Serializable
data class InferenceToolDefinition(
    val type: String = "function",
    val function: InferenceFunctionSchema
)

@Serializable
data class InferenceFunctionSchema(
    val name: String,
    val description: String,
    val parameters: JsonObject
)

@Serializable
data class InferenceToolCall(
    val id: String,
    val type: String = "function",
    val function: InferenceFunctionCall
)

@Serializable
data class InferenceFunctionCall(
    val name: String,
    val arguments: String
)

@Serializable
data class InferenceChatResponse(
    val model: String? = null,
    val id: String? = null,
    val usage: JsonObject? = null,
    val choices: List<InferenceChoice> = emptyList(),
    val error: InferenceApiError? = null
)

@Serializable
data class InferenceChoice(
    val index: Int = 0,
    val message: InferenceMessage? = null,
    val delta: InferenceDelta? = null,
    @SerialName("finish_reason") val finishReason: String? = null
)

@Serializable
data class InferenceDelta(
    val role: String? = null,
    val content: String? = null,
    @SerialName("reasoning_content") val reasoningContent: String? = null
)

@Serializable
data class InferenceApiError(
    val message: String? = null,
    val detail: String? = null,
    val title: String? = null,
    val type: String? = null,
    val code: String? = null
)


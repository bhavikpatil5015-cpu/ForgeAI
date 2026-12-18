package com.forge.ai.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.JsonObject

data class AiProviderPreset(
    val id: String,
    val displayName: String,
    val baseUrl: String,
    val defaultModel: String,
    val freeTierNote: String,
    val recommendedModels: List<String> = listOf(defaultModel)
)

object ProviderCatalog {
    const val OPENROUTER_BASE_URL = "https://openrouter.ai/api/v1"
    const val NVIDIA_NIM_BASE_URL = "https://integrate.api.nvidia.com/v1"

    val presets = listOf(
        AiProviderPreset(
            id = "openrouter",
            displayName = "OpenRouter Free",
            baseUrl = OPENROUTER_BASE_URL,
            defaultModel = "openrouter/free",
            freeTierNote = "Free • No card • 20 RPM",
            recommendedModels = listOf(
                "openrouter/free",
                "recursive/flint-v1.1:free",
                "google/gemma-4-31b-it:free",
                "nvidia/nemotron-3-ultra-550b-a55b:free",
                "z-ai/glm-5.3:free"
            )
        ),
        AiProviderPreset(
            id = "nvidia_nim",
            displayName = "NVIDIA NIM",
            baseUrl = NVIDIA_NIM_BASE_URL,
            defaultModel = "moonshotai/kimi-k3.1-pro",
            freeTierNote = "Free tier • ~40 RPM",
            recommendedModels = listOf(
                "moonshotai/kimi-k3.1-pro",
                "qwen/qwen4-35b-a3b",
                "nvidia/nemotron-3.5-lightning-30b-a3b"
            )
        )
    )

    fun isSupportedBaseUrl(url: String): Boolean {
        val clean = url.trim().trimEnd('/')
        return clean == OPENROUTER_BASE_URL || clean == NVIDIA_NIM_BASE_URL
    }

    fun migrateProvider(
        baseUrl: String,
        model: String,
        isBackup: Boolean
    ): Pair<String, String> {
        val cleanUrl = baseUrl.trim().trimEnd('/')
        if (isSupportedBaseUrl(cleanUrl)) {
            val cleanModel = model.trim().ifBlank {
                presets.first { it.baseUrl == cleanUrl }.defaultModel
            }
            return cleanUrl to cleanModel
        }
        return if (isBackup) {
            NVIDIA_NIM_BASE_URL to "moonshotai/kimi-k3.1-pro"
        } else {
            OPENROUTER_BASE_URL to "openrouter/free"
        }
    }
}

data class NvidiaModelPreset(
    val id: String,
    val displayName: String,
    val badge: String,
    val supportsTools: Boolean = true
)

object NvidiaModelCatalog {
    val retiredModels = setOf(
        "google/gemma-3-12b-it",
        "meta/llama-3.3-70b-instruct",
        "nvidia/llama-3.1-nemotron-70b-instruct",
        "qwen/qwen2.5-72b-instruct",
        "mistralai/mistral-large-2-instruct",
        "deepseek-ai/deepseek-r1"
    )

    const val DEFAULT_MODEL_ID = "moonshotai/kimi-k3.1-pro"

    val presets = listOf(
        NvidiaModelPreset(
            id = "moonshotai/kimi-k3.1-pro",
            displayName = "Kimi K3.1 Pro",
            badge = "Tools • Thinking",
            supportsTools = true
        ),
        NvidiaModelPreset(
            id = "qwen/qwen4-35b-a3b",
            displayName = "Qwen 4 35B A3B",
            badge = "Tools • Fast",
            supportsTools = true
        ),
        NvidiaModelPreset(
            id = "nvidia/nemotron-3.5-super-vl-120b-a12b",
            displayName = "Nemotron 3.5 Super 120B",
            badge = "NVIDIA",
            supportsTools = true
        ),
        NvidiaModelPreset(
            id = "nvidia/nemotron-3.5-lightning-30b-a3b",
            displayName = "Nemotron 3.5 Lightning",
            badge = "NVIDIA • Fast",
            supportsTools = true
        ),
        NvidiaModelPreset(
            id = "z-ai/glm-5.3-flash",
            displayName = "GLM 5.3 Flash",
            badge = "Fast",
            supportsTools = true
        )
    )
}

@Serializable
data class NimChatRequest(
    val model: String,
    val messages: List<NimMessage>,
    val temperature: Double = 0.4,
    @SerialName("max_tokens") val maxTokens: Int = 2048,
    val stream: Boolean = false,
    val tools: List<NimToolDefinition>? = null,
    @SerialName("tool_choice") val toolChoice: String? = null
)

@Serializable
data class NimMessage(
    val role: String,
    val content: String? = null,
    @SerialName("tool_calls") val toolCalls: List<NimToolCall>? = null,
    @SerialName("tool_call_id") val toolCallId: String? = null,
    val name: String? = null,
    @Transient val imageDataUris: List<String> = emptyList()
)

@Serializable
data class NimToolDefinition(
    val type: String = "function",
    val function: NimFunctionSchema
)

@Serializable
data class NimFunctionSchema(
    val name: String,
    val description: String,
    val parameters: JsonObject
)

@Serializable
data class NimToolCall(
    val id: String,
    val type: String = "function",
    val function: NimFunctionCall
)

@Serializable
data class NimFunctionCall(
    val name: String,
    val arguments: String
)

@Serializable
data class NimChatResponse(
    val id: String? = null,
    val choices: List<NimChoice> = emptyList(),
    val error: NimApiError? = null
)

@Serializable
data class NimChoice(
    val index: Int = 0,
    val message: NimMessage? = null,
    val delta: NimDelta? = null,
    @SerialName("finish_reason") val finishReason: String? = null
)

@Serializable
data class NimDelta(
    val role: String? = null,
    val content: String? = null,
    @SerialName("reasoning_content") val reasoningContent: String? = null
)

@Serializable
data class NimApiError(
    val message: String? = null,
    val detail: String? = null,
    val title: String? = null,
    val type: String? = null,
    val code: String? = null
)

@Serializable
data class NimModelsListResponse(
    val data: List<NimRemoteModel> = emptyList()
)

@Serializable
data class NimRemoteModel(
    val id: String,
    @SerialName("owned_by") val ownedBy: String? = null,
    @SerialName("supports_tools") val supportsTools: Boolean? = null
)

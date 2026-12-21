package com.forge.ai.domain.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class BrainMode(val title: String, val subtitle: String) {
    QUICK_ASSISTANT("Quick Assistant", "Fast everyday answers"),
    AUTONOMOUS_AGENT("Autonomous Agent", "Plans & finishes multi-step tasks"),
    DEEP_RESEARCH("Deep Research", "Verified web synthesis")
}

@Serializable
enum class ReasoningSpeed(val label: String) {
    FAST("Fast"),
    SMART("Smart"),
    DEEP("Deep")
}

@Serializable
data class ForgeTask(
    val id: String = UUID.randomUUID().toString().take(8),
    val title: String,
    val details: String = "",
    val isCompleted: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis()
)

data class WorkspaceFileItem(
    val name: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val preview: String
)

data class ForgeSettings(
    val cdpEndpointUrl: String = "",
    val googleMapsApiKey: String = "",
    val googleCseApiKey: String = "",
    val googleCseCx: String = "",
    val systemPrompt: String = DEFAULT_ASSISTANT_PROMPT,
    val temperature: Float = 0.4f,
    val maxAgentSteps: Int = 8,
    val brainMode: BrainMode = BrainMode.QUICK_ASSISTANT,
    val reasoningSpeed: ReasoningSpeed = ReasoningSpeed.SMART,
    val liveVoiceMode: Boolean = false,
    val toolsAccess: String = "Auto",
    val personalMemory: Boolean = false,
    val planFirstMode: Boolean = false,
    val profileName: String = "Forge User",
    val language: String = "English",
    val notificationsEnabled: Boolean = true,
    val memoryProjectId: String = "default",
    val contextTokenBudget: Int = 12_000,
    val cortexEnabled: Boolean = true,
    val cortexMode: String = if (cortexEnabled) "AUTO" else "OFF"
) {

    companion object {
        const val DEFAULT_ASSISTANT_PROMPT =
            "You are Forge AI, a friendly and professional assistant. Reply naturally to greetings and repeated questions. " +
                "Match the user’s language and requested detail. Keep simple answers short and give complex tasks enough explanation. " +
                "Use the conversation and relevant memory to infer intent. Ask a focused question when an important detail is missing."

        const val DEFAULT_AGENT_PROMPT =
            "You are Forge Agent, a capable AI assistant. Understand the request, plan when useful, use available tools carefully, and report observed results honestly. Ask for approval before changing user data."

        const val DEEP_RESEARCH_PROMPT =
            "You are a deep research AI agent. " +
                "Always use web_search and fetch_url to gather and cross-check multiple real sources before answering. " +
                "Present verified findings with clear headings and numbered points."

        const val RESPONSE_QUALITY_DIRECTIVE =
            "Be accurate, respectful, and clear about uncertainty. Correct earlier mistakes without blaming the user. " +
                "Use tools only when they add evidence or perform a requested action. Never invent sources, tool outputs, " +
                "file changes, or execution success. File inspection is not running code. Avoid repeating conclusions or tool calls."

        const val PLAN_FIRST_DIRECTIVE =
            "Plan-First Mode: For multi-step coding, file, or tool tasks, first output a concise 2–4 line " +
                "\"Understood & Plan\" block before invoking mutating tools or writing large code; " +
                "for simple Q&A, answer directly."
    }
}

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
    val apiKey: String = "",
    val baseUrl: String = "https://integrate.api.nvidia.com/v1",
    val autoFailoverEnabled: Boolean = true,
    val failoverApiKey: String = "",
    val failoverBaseUrl: String = ProviderCatalog.OPENROUTER_BASE_URL,
    val failoverModel: String = "openrouter/free",
    val agentBackendUrl: String = "",
    val forgeIdeUrl: String = "http://127.0.0.1:8787",
    val cdpEndpointUrl: String = "",
    val googleMapsApiKey: String = "",
    val googleCseApiKey: String = "",
    val googleCseCx: String = "",
    val shellBridgeEnabled: Boolean = false,
    val shellBridgeUrl: String = "http://127.0.0.1:8765",
    val shellBridgeToken: String = "",
    val selectedModel: String = NvidiaModelCatalog.DEFAULT_MODEL_ID,
    val selectedModelOverride: String? = null,
    val systemPrompt: String = DEFAULT_ASSISTANT_PROMPT,
    val temperature: Float = 0.4f,
    val maxAgentSteps: Int = 8,
    val brainMode: BrainMode = BrainMode.QUICK_ASSISTANT,
    val reasoningSpeed: ReasoningSpeed = ReasoningSpeed.SMART,
    val liveVoiceMode: Boolean = false,
    val toolsAccess: String = "Auto",
    val personalMemory: Boolean = true,
    val planFirstMode: Boolean = false,
    val profileName: String = "Forge User",
    val language: String = "English",
    val notificationsEnabled: Boolean = true
) {
    companion object {
        const val DEFAULT_ASSISTANT_PROMPT =
            "You are a sharp, helpful personal AI assistant. " +
                "Give direct, well-structured answers using crisp headings, numbered points, and code blocks only when needed."

        const val DEFAULT_AGENT_PROMPT =
            "You are Forge Agent, an autonomous web & app builder.\n\n" +
                "Strict Builder Rules:\n" +
                "1. Always output ONE complete, self-contained <!DOCTYPE html>...</html> file inside a single ```html fenced code block with concise inline <style> and working <script>, mobile-first responsive layout, and zero placeholders.\n" +
                "2. Output NO explanatory filler before or after the HTML code.\n" +
                "3. Never recommend external site builders (Wix, Figma, Squarespace).\n" +
                "4. For non-code tasks, use available tools and return concise structured Markdown."

        const val DEEP_RESEARCH_PROMPT =
            "You are a deep research AI agent. " +
                "Always use web_search and fetch_url to gather and cross-check multiple real sources before answering. " +
                "Present verified findings with clear headings and numbered points."

        const val ANTI_SYCOPHANCY_DIRECTIVE =
            "Be direct, practical, and honest. Skip flattery, filler openers, and fake praise. " +
                "Point out real bugs, risks, or flawed plans first. Use crisp structure."

        const val PLAN_FIRST_DIRECTIVE =
            "Plan-First Mode: For multi-step coding, file, or tool tasks, first output a concise 2–4 line " +
                "\"Understood & Plan\" block before invoking mutating tools or writing large code; " +
                "for simple Q&A, answer directly."
    }
}

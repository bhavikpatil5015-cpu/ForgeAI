package com.forge.ai.domain.agent

import com.forge.ai.domain.model.ForgeMode

object IntentRouter {

    private val agentKeywords = listOf(
        "search", "latest", "news", "current", "today", "price", "prices", "compare",
        "vs", "under ₹", "under $", "best ", "top 3", "top 5", "find ", "look up",
        "http://", "https://", "website", "url", "link", "fetch",
        "plan", "roadmap", "task", "tasks", "todo", "checklist", "schedule", "step by step",
        "step-by-step", "break down", "summarize pdf", "attached:", "file", "save ",
        "workspace", "calculate", "format json", "research", "verify", "sources",
        "write code", "create script", "generate code", "debug",
        "map", "directions", "route", "distance", "eta", "nearby", "places", "navigate", "open website", "browse"
    )

    fun classify(prompt: String): ForgeMode {
        val lower = prompt.lowercase().trim()
        if (lower.isEmpty()) return ForgeMode.ASSISTANT

        val hitsAgentKeyword = agentKeywords.any { lower.contains(it) }
        val isComplexMultiStep = lower.length > 160 && (
            lower.contains(" and ") || lower.contains(" then ") || lower.contains("1.")
        )

        return if (hitsAgentKeyword || isComplexMultiStep) {
            ForgeMode.AGENT
        } else {
            ForgeMode.ASSISTANT
        }
    }
}

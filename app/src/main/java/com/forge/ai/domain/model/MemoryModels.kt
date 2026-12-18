package com.forge.ai.domain.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class MemoryItem(
    val id: String = UUID.randomUUID().toString(),
    val content: String,
    val updatedAtMs: Long = System.currentTimeMillis()
)

object MemoryPromptFormatter {
    fun formatForSystemPrompt(
        memories: List<MemoryItem>,
        enabled: Boolean,
        maxItems: Int = 15,
        maxChars: Int = 1200
    ): String {
        if (!enabled || memories.isEmpty()) return ""
        val sb = StringBuilder("[User Memory]\n")
        var count = 0
        for (item in memories) {
            if (count >= maxItems) break
            val clean = item.content.replace(Regex("\\s+"), " ").trim()
            if (clean.isEmpty()) continue
            val line = "- $clean\n"
            if (sb.length + line.length > maxChars) break
            sb.append(line)
            count++
        }
        return if (count == 0) "" else sb.toString().trimEnd()
    }
}

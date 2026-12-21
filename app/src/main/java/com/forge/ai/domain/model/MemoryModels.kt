package com.forge.ai.domain.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class MemoryItem(
    val id: String = UUID.randomUUID().toString(),
    val content: String,
    val projectId: String = "default",
    val updatedAtMs: Long = System.currentTimeMillis(),
    val cloudOwner: String? = null,
    val hiddenFromMemory: Boolean = false
)

object MemoryPromptFormatter {
    private val sensitive=Regex("""(?i)kado_eu_|ghp_|sk-[a-z0-9]{12}|bearer\s+|-----BEGIN .*PRIVATE KEY|(?:token|password|api[_ -]?key|secret|authorization|cookie)["']?\s*(?:[:=]|is\b)|<think>|hidden reasoning""")
    fun safe(text:String)=text.isNotBlank() && !sensitive.containsMatchIn(text)

    fun formatForSystemPrompt(
        memories: List<MemoryItem>,
        enabled: Boolean,
        maxItems: Int = 15,
        maxChars: Int = 1200,
        projectId: String? = null
    ): String {
        if (!enabled || memories.isEmpty()) return ""
        val sb = StringBuilder("[User Memory]\n")
        var count = 0
        for (item in memories.filter { projectId == null || it.projectId == projectId }) {
            if (count >= maxItems) break
            val clean = item.content.replace(Regex("\\s+"), " ").trim()
            if (!safe(clean)) continue
            val line = "- $clean\n"
            if (sb.length + line.length > maxChars) break
            sb.append(line)
            count++
        }
        return if (count == 0) "" else sb.toString().trimEnd()
    }
}

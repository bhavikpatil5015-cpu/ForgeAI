package com.forge.ai.domain.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class AgentProjectVersion(
    val version: Int,
    val title: String,
    val html: String,
    val timestampMs: Long = System.currentTimeMillis()
)

@Serializable
data class AgentProject(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "Untitled App",
    val versions: List<AgentProjectVersion> = emptyList(),
    val messages: List<ChatMessage> = emptyList(),
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    val latestVersion: AgentProjectVersion?
        get() = versions.lastOrNull()

    val canUndo: Boolean
        get() = versions.size > 1

    fun withNewVersion(title: String, html: String): AgentProject {
        val currentLatest = versions.lastOrNull()
        if (currentLatest != null && currentLatest.html == html) {
            return copy(title = title.ifBlank { this.title }, updatedAtMs = System.currentTimeMillis())
        }
        val nextVer = (currentLatest?.version ?: 0) + 1
        val newEntry = AgentProjectVersion(
            version = nextVer,
            title = title.ifBlank { this.title },
            html = html
        )
        return copy(
            title = title.ifBlank { this.title },
            versions = (versions + newEntry).takeLast(15),
            updatedAtMs = System.currentTimeMillis()
        )
    }

    fun undoLastVersion(): AgentProject {
        if (versions.size <= 1) return this
        val popped = versions.dropLast(1)
        return copy(
            title = popped.last().title,
            versions = popped,
            updatedAtMs = System.currentTimeMillis()
        )
    }
}

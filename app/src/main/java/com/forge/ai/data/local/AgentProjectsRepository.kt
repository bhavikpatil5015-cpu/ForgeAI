package com.forge.ai.data.local

import android.content.Context
import com.forge.ai.domain.model.AgentProject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class AgentProjectsRepository(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }
    private val storageFile: File
        get() = File(context.filesDir, "forge_agent_projects.json")

    private val _projects = MutableStateFlow<List<AgentProject>>(emptyList())
    val projects: StateFlow<List<AgentProject>> = _projects.asStateFlow()

    init {
        loadSync()
    }

    private fun loadSync() {
        runCatching {
            if (storageFile.exists()) {
                val raw = storageFile.readText(Charsets.UTF_8)
                if (raw.isNotBlank()) {
                    _projects.value = json.decodeFromString<List<AgentProject>>(raw)
                        .sortedByDescending { it.updatedAtMs }
                }
            }
        }
    }

    suspend fun upsertProject(project: AgentProject) = withContext(Dispatchers.IO) {
        val updated = (_projects.value.filterNot { it.id == project.id } + project)
            .sortedByDescending { it.updatedAtMs }
            .take(30)
        _projects.value = updated
        runCatching {
            storageFile.writeText(json.encodeToString(updated), Charsets.UTF_8)
        }
    }

    suspend fun deleteProject(projectId: String) = withContext(Dispatchers.IO) {
        val updated = _projects.value.filterNot { it.id == projectId }
        _projects.value = updated
        runCatching {
            storageFile.writeText(json.encodeToString(updated), Charsets.UTF_8)
        }
    }
}

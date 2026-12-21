package com.forge.ai.data.local

import android.content.Context
import com.forge.ai.domain.team.AgentStepStatus
import com.forge.ai.domain.team.ForgeTeamTask
import com.forge.ai.domain.team.TeamExecutionEvent
import com.forge.ai.domain.team.TeamTaskStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class ForgeTeamRepository(
    private val storageFile: File
) {
    constructor(context: Context) : this(File(context.filesDir, "forge_team_tasks.json"))

    private val writeMutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    private val _tasks = MutableStateFlow(loadAndRecover())
    val tasks: StateFlow<List<ForgeTeamTask>> = _tasks.asStateFlow()

    private fun loadAndRecover(): List<ForgeTeamTask> {
        if (!storageFile.exists()) return emptyList()
        val loaded = runCatching {
            val raw = storageFile.readText()
            if (raw.isBlank()) emptyList() else json.decodeFromString<List<ForgeTeamTask>>(raw)
        }.getOrDefault(emptyList())

        var recoveredAny = false
        val recovered = loaded.map { task ->
            if (task.finalStatus == TeamTaskStatus.RUNNING ||
                task.finalStatus == TeamTaskStatus.PLANNING ||
                task.finalStatus == TeamTaskStatus.WAITING_APPROVAL
            ) {
                recoveredAny = true
                val interruptedRole = task.activeAgent?.id
                val updatedSteps = task.stepStatuses.mapValues { (id, st) ->
                    if ((st == AgentStepStatus.RUNNING || st == AgentStepStatus.WAITING) && id == interruptedRole) AgentStepStatus.FAILED else st
                }
                val updatedResults = task.agentResults.mapValues { (id, result) ->
                    if (id == interruptedRole) result.copy(toolCalls = result.toolCalls.map { call ->
                        if (call.status == com.forge.ai.domain.model.ToolStatus.RUNNING) call.copy(
                            status = com.forge.ai.domain.model.ToolStatus.ERROR,
                            output = "Interrupted by app restart. Outcome is unknown, so this tool must not be replayed automatically."
                        ) else call
                    }) else result
                }
                task.copy(
                    finalStatus = TeamTaskStatus.FAILED,
                    stepStatuses = updatedSteps,
                    agentResults = updatedResults,
                    retryCount = task.retryCount.coerceAtLeast(0),
                    executionEvents = task.executionEvents + TeamExecutionEvent(
                        agentId = task.activeAgent?.id ?: "system",
                        message = "Interrupted by app restart. The next action must be reviewed before resuming, because an in-flight tool may have completed.",
                        isError = true
                    ),
                    updatedAtMs = System.currentTimeMillis()
                )
            } else {
                task
            }
        }
        if (recoveredAny) {
            persistSync(recovered)
        }
        return recovered
    }

    suspend fun upsertTask(task: ForgeTeamTask) = writeMutex.withLock {
        val current = _tasks.value.toMutableList()
        val idx = current.indexOfFirst { it.taskId == task.taskId }
        val updated = task.copy(updatedAtMs = System.currentTimeMillis())
        if (idx >= 0) {
            current[idx] = updated
        } else {
            current.add(0, updated)
        }
        val capped = current.take(25)
        _tasks.value = capped
        persist(capped)
    }

    fun getTask(taskId: String): ForgeTeamTask? = _tasks.value.firstOrNull { it.taskId == taskId }

    suspend fun deleteTask(taskId: String) = writeMutex.withLock {
        val updated = _tasks.value.filterNot { it.taskId == taskId }
        _tasks.value = updated
        persist(updated)
    }

    private suspend fun persist(list: List<ForgeTeamTask>) = withContext(Dispatchers.IO) {
        persistSync(list)
    }

    private fun persistSync(list: List<ForgeTeamTask>) {
        runCatching {
            storageFile.parentFile?.mkdirs()
            val tmp = File(storageFile.parentFile, "${storageFile.name}.tmp")
            tmp.writeText(json.encodeToString(list))
            tmp.renameTo(storageFile)
        }
    }
}

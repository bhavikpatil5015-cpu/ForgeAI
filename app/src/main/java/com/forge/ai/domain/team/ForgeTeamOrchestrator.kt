package com.forge.ai.domain.team

import com.forge.ai.data.local.ForgeTeamRepository
import com.forge.ai.domain.agent.SkillManager
import com.forge.ai.domain.model.ForgeSettings
import com.forge.ai.domain.model.McpServerConfig
import com.forge.ai.domain.model.McpToolSchema
import com.forge.ai.domain.model.MemoryItem
import com.forge.ai.domain.model.MemoryPromptFormatter
import com.forge.ai.domain.model.ToolExecutionLog
import com.forge.ai.domain.model.ToolStatus
import com.forge.ai.domain.tools.AgentTool
import com.forge.ai.domain.tools.ToolResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

class ForgeTeamOrchestrator(
    private val repository: ForgeTeamRepository,
    private val toolGuard: ForgeTeamToolGuard,
    private val skillManager: SkillManager? = null,

    private val agentExecutorOverride: (suspend (DevAgentRole, ForgeTeamTask, ForgeSettings) -> AgentResult)? = null,
) {
    private val _activeTask = MutableStateFlow<ForgeTeamTask?>(null)
    val activeTask: StateFlow<ForgeTeamTask?> = _activeTask.asStateFlow()

    private val _pendingApproval = MutableStateFlow<TeamApprovalRequest?>(null)
    val pendingApproval: StateFlow<TeamApprovalRequest?> = _pendingApproval.asStateFlow()

    private var approvalCallback: (suspend (TeamApprovalRequest) -> Boolean)? = null

    fun loadExistingTask(task: ForgeTeamTask) {
        _activeTask.value = task
    }

    suspend fun runTask(
        userRequest: String,
        settings: ForgeSettings,
        memories: List<MemoryItem> = emptyList(),
        baseLocalTools: List<AgentTool> = emptyList(),
        activeMcpServers: List<McpServerConfig> = emptyList(),
        discoveredMcpTools: Map<String, List<McpToolSchema>> = emptyMap(),
        mcpSessionIds: Map<String, String?> = emptyMap(),
        mcpTokenProvider: (McpServerConfig) -> String = { "" },
        agentModelOverrides: Map<String, String> = emptyMap(),
        maxRetries: Int = 2,
        parentTaskId: String? = null,
        executionMode: TeamExecutionMode = TeamExecutionMode.STANDARD,
        onApprovalRequired: suspend (TeamApprovalRequest) -> Boolean
    ): ForgeTeamTask {
        check(executionAvailable) { EXECUTION_DISABLED }
        approvalCallback = onApprovalRequired
        val cleanRequest = userRequest.trim()
        val initialType = classifyTaskType(cleanRequest)
        val initialPlan = buildExecutionPlan(initialType, executionMode).map { it.id }

        var task = ForgeTeamTask(
            userRequest = cleanRequest,
            parentTaskId = parentTaskId,
            projectContext = MemoryPromptFormatter.formatForSystemPrompt(memories, settings.personalMemory, projectId=settings.memoryProjectId),
            taskType = initialType,
            executionMode = executionMode,
            executionPlan = initialPlan,
            activeAgent = DevAgentRole.LEADER,
            stepStatuses = DevAgentRole.entries.associate { role ->
                role.id to if (role.id in initialPlan) AgentStepStatus.PENDING else AgentStepStatus.SKIPPED
            },
            maxRetries = maxRetries.coerceIn(0, 3),
            agentModelOverrides = agentModelOverrides,
            finalStatus = TeamTaskStatus.PLANNING
        )
        task = task.copy(executionEvents = listOf(TeamExecutionEvent(agentId = "system", message = "Understanding request")))
        return executeWorkflow(
            initialTask = task,
            settings = settings,
            baseLocalTools = baseLocalTools,
            activeMcpServers = activeMcpServers,
            discoveredMcpTools = discoveredMcpTools,
            mcpSessionIds = mcpSessionIds,
            mcpTokenProvider = mcpTokenProvider
        )
    }

    suspend fun resumeTask(
        taskId: String,
        settings: ForgeSettings,
        baseLocalTools: List<AgentTool> = emptyList(),
        activeMcpServers: List<McpServerConfig> = emptyList(),
        discoveredMcpTools: Map<String, List<McpToolSchema>> = emptyMap(),
        mcpSessionIds: Map<String, String?> = emptyMap(),
        mcpTokenProvider: (McpServerConfig) -> String = { "" },
        onApprovalRequired: suspend (TeamApprovalRequest) -> Boolean
    ): ForgeTeamTask? {
        check(executionAvailable) { EXECUTION_DISABLED }
        val existing = repository.getTask(taskId) ?: return null
        approvalCallback = onApprovalRequired
        val unsafeReplay = existing.agentResults.any { (id, result) ->
            existing.stepStatuses[id] != AgentStepStatus.COMPLETED && result.toolCalls.any {
                it.status in setOf(ToolStatus.SUCCESS, ToolStatus.CANCELLED)
            }
        }
        if (unsafeReplay || existing.agentResults.values.any { result -> result.toolCalls.any {
                it.status == ToolStatus.RUNNING || it.status == ToolStatus.ERROR && it.output.contains("Outcome is unknown")
            } }) {
            val blocked = existing.copy(finalStatus = TeamTaskStatus.FAILED,
                finalReport = "Interrupted tool outcome unknown. Review the workspace before starting another task.")
            updateAndPersist(blocked)
            return blocked
        }
        val resumed = existing.copy(finalStatus = TeamTaskStatus.RUNNING, finalReport = "",
            stepStatuses = existing.stepStatuses.mapValues { (_, status) ->
                if (status in listOf(AgentStepStatus.RUNNING, AgentStepStatus.WAITING)) AgentStepStatus.FAILED else status
            })
        return executeWorkflow(
            initialTask = resumed,
            settings = settings,
            baseLocalTools = baseLocalTools,
            activeMcpServers = activeMcpServers,
            discoveredMcpTools = discoveredMcpTools,
            mcpSessionIds = mcpSessionIds,
            mcpTokenProvider = mcpTokenProvider
        )
    }

    suspend fun rollbackTask(taskId: String): List<String> {
        val restored = toolGuard.rollbackTask(taskId)
        val existing = repository.getTask(taskId)
        if (existing != null) {
            val updated = existing.copy(
                executionEvents = existing.executionEvents + TeamExecutionEvent(
                    agentId = "system",
                    message = if (restored.isEmpty()) "No checkpointed files to roll back." else "Rollback: ${restored.joinToString("; ")}"
                )
            )
            updateAndPersist(updated)
        }
        return restored
    }

    private suspend fun executeWorkflow(
        initialTask: ForgeTeamTask,
        settings: ForgeSettings,
        baseLocalTools: List<AgentTool>,
        activeMcpServers: List<McpServerConfig>,
        discoveredMcpTools: Map<String, List<McpToolSchema>>,
        mcpSessionIds: Map<String, String?>,
        mcpTokenProvider: (McpServerConfig) -> String
    ): ForgeTeamTask {
        var task = initialTask
        try {
            updateAndPersist(task)
            task = task.copy(executionEvents = task.executionEvents + TeamExecutionEvent(agentId = "system", message = "Planning"))
            updateAndPersist(task)
            // 1. Leader: Classify & Plan
            if (task.stepStatuses[DevAgentRole.LEADER.id] != AgentStepStatus.COMPLETED) {
                task = runSingleAgentStep(
                    task = task,
                    role = DevAgentRole.LEADER,
                    phaseHint = "plan",
                    settings = settings,
                    baseLocalTools = baseLocalTools,
                    activeMcpServers = activeMcpServers,
                    discoveredMcpTools = discoveredMcpTools,
                    mcpSessionIds = mcpSessionIds,
                    mcpTokenProvider = mcpTokenProvider
                )
                val leaderType = task.agentResults[DevAgentRole.LEADER.id]?.artifacts?.get("task_type")
                    ?.let { runCatching { TeamTaskType.valueOf(it.uppercase()) }.getOrNull() }
                if (leaderType != null && leaderType != task.taskType) {
                    val refinedPlan = buildExecutionPlan(leaderType, task.executionMode).map { it.id }
                    val newStatuses = task.stepStatuses.toMutableMap()
                    DevAgentRole.entries.forEach { r ->
                        if (r != DevAgentRole.LEADER) {
                            newStatuses[r.id] = if (r.id in refinedPlan) AgentStepStatus.PENDING else AgentStepStatus.SKIPPED
                        }
                    }
                    task = task.copy(
                        taskType = leaderType,
                        executionPlan = refinedPlan,
                        stepStatuses = newStatuses
                    )
                    updateAndPersist(task)
                }
            }

            task = task.copy(finalStatus = TeamTaskStatus.RUNNING)
            updateAndPersist(task)

            // Avoid concurrent requests against the same free-tier quota.
            if (task.stepStatuses[DevAgentRole.ARCHITECT.id] in setOf(AgentStepStatus.PENDING, AgentStepStatus.FAILED)) {
                task = runSingleAgentStep(
                    task, DevAgentRole.ARCHITECT, "blueprint",
                    settings, baseLocalTools,
                    activeMcpServers, discoveredMcpTools, mcpSessionIds, mcpTokenProvider
                )
            }
            if (task.stepStatuses[DevAgentRole.UI_UX_DESIGNER.id] in setOf(AgentStepStatus.PENDING, AgentStepStatus.FAILED)) {
                task = runSingleAgentStep(
                    task, DevAgentRole.UI_UX_DESIGNER, "design",
                    settings, baseLocalTools,
                    activeMcpServers, discoveredMcpTools, mcpSessionIds, mcpTokenProvider
                )
            }

            // 3. Developer (serialized write step; skipped for RESEARCH_AUDIT)
            if (task.stepStatuses[DevAgentRole.DEVELOPER.id] in setOf(AgentStepStatus.PENDING, AgentStepStatus.FAILED)) {
                task = runSingleAgentStep(
                    task, DevAgentRole.DEVELOPER, "implement",
                    settings, baseLocalTools,
                    activeMcpServers, discoveredMcpTools, mcpSessionIds, mcpTokenProvider
                )
            }

            if (task.stepStatuses[DevAgentRole.TESTER.id] == AgentStepStatus.PENDING && agentExecutorOverride != null) {
                task = runSingleAgentStep(task, DevAgentRole.TESTER, "verify",
                    settings, baseLocalTools, activeMcpServers,
                    discoveredMcpTools, mcpSessionIds, mcpTokenProvider)
                if (task.stepStatuses[DevAgentRole.TESTER.id] == AgentStepStatus.FAILED) {
                    task = task.copy(retryCount = task.retryCount + 1)
                    updateAndPersist(task)
                    if (task.retryCount > task.maxRetries) {
                        task = task.copy(finalStatus = TeamTaskStatus.FAILED, activeAgent = null,
                            finalReport = "## Verification failed\n\n${task.agentResults[DevAgentRole.TESTER.id]?.summary.orEmpty()}")
                        updateAndPersist(task)
                        return task
                    }
                    task = runSingleAgentStep(task, DevAgentRole.DEBUGGER, "debug", settings,
                        baseLocalTools, activeMcpServers, discoveredMcpTools, mcpSessionIds, mcpTokenProvider)
                    task = task.copy(stepStatuses = task.stepStatuses + (DevAgentRole.TESTER.id to AgentStepStatus.PENDING))
                    updateAndPersist(task)
                    task = runSingleAgentStep(task, DevAgentRole.TESTER, "verify", settings,
                        baseLocalTools, activeMcpServers, discoveredMcpTools, mcpSessionIds, mcpTokenProvider)
                    if (task.stepStatuses[DevAgentRole.TESTER.id] == AgentStepStatus.FAILED) {
                        task = task.copy(finalStatus = TeamTaskStatus.FAILED, activeAgent = null,
                            finalReport = "## Verification failed after debugging\n\n${task.agentResults[DevAgentRole.TESTER.id]?.summary.orEmpty()}")
                        updateAndPersist(task)
                        return task
                    }
                }
            } else if (task.stepStatuses[DevAgentRole.TESTER.id] == AgentStepStatus.PENDING) {
                task = markAgentsRunning(task, listOf(DevAgentRole.TESTER))
                val verification = verifyWorkspace(task, baseLocalTools)
                val testResult = AgentResult(
                    agentId = DevAgentRole.TESTER.id,
                    status = if (verification.passed) AgentStepStatus.COMPLETED else AgentStepStatus.FAILED,
                    summary = verification.message,
                    errors = if (verification.passed) emptyList() else listOf(verification.message)
                )
                task = applyAgentResult(task, DevAgentRole.TESTER, testResult, emptyList())
                if (!verification.passed) {
                    task = task.copy(retryCount = task.retryCount + 1)
                    updateAndPersist(task)
                    if (task.retryCount > task.maxRetries) {
                        task = task.copy(finalStatus = TeamTaskStatus.FAILED, activeAgent = null,
                            finalReport = "## Verification failed\n\n${verification.message}")
                        updateAndPersist(task)
                        return task
                    }
                    task = runSingleAgentStep(task, DevAgentRole.DEBUGGER, "debug",
                        settings, baseLocalTools, activeMcpServers,
                        discoveredMcpTools, mcpSessionIds, mcpTokenProvider)
                    // The Tester below reruns the actual checks, rather than trusting Debugger claims.
                    val rerun = verifyWorkspace(task, baseLocalTools)
                    val rerunResult = AgentResult(DevAgentRole.TESTER.id,
                        if (rerun.passed) AgentStepStatus.COMPLETED else AgentStepStatus.FAILED,
                        rerun.message, errors = if (rerun.passed) emptyList() else listOf(rerun.message))
                    task = applyAgentResult(task, DevAgentRole.TESTER, rerunResult, emptyList())
                    if (!rerun.passed) {
                        task = task.copy(finalStatus = TeamTaskStatus.FAILED, activeAgent = null,
                            finalReport = "## Verification failed after debugging\n\n${rerun.message}")
                        updateAndPersist(task)
                        return task
                    }
                }
            }

            // 5. Code Reviewer (read-only quality & security review)
            if (task.stepStatuses[DevAgentRole.CODE_REVIEWER.id] in setOf(AgentStepStatus.PENDING, AgentStepStatus.FAILED)) {
                task = runSingleAgentStep(
                    task, DevAgentRole.CODE_REVIEWER, "review",
                    settings, baseLocalTools,
                    activeMcpServers, discoveredMcpTools, mcpSessionIds, mcpTokenProvider
                )
            }

            // 6. Leader Final Synthesis
            task = runSingleAgentStep(
                task, DevAgentRole.LEADER, "synthesize",
                settings, baseLocalTools,
                activeMcpServers, discoveredMcpTools, mcpSessionIds, mcpTokenProvider
            )
            val finalSummary = task.agentResults[DevAgentRole.LEADER.id]?.summary.orEmpty()
                .ifBlank { buildFallbackReport(task) }

            task = task.copy(
                activeAgent = null,
                finalStatus = TeamTaskStatus.COMPLETED,
                finalReport = finalSummary,
                executionEvents = task.executionEvents + TeamExecutionEvent(
                    agentId = DevAgentRole.LEADER.id,
                    message = "Forge Dev Team completed task."
                )
            )
            updateAndPersist(task)
            return task
        } catch (ce: CancellationException) {
            task = _activeTask.value ?: task
            val activeId = task.activeAgent?.id ?: "system"
            val updatedSteps = task.stepStatuses.mapValues { (_, st) ->
                if (st == AgentStepStatus.RUNNING || st == AgentStepStatus.WAITING) AgentStepStatus.FAILED else st
            }
            val cancelled = task.copy(
                activeAgent = null,
                stepStatuses = updatedSteps,
                finalStatus = TeamTaskStatus.CANCELLED,
                finalReport = "Task cancelled by user.",
                executionEvents = task.executionEvents + TeamExecutionEvent(
                    agentId = activeId,
                    message = "Task cancelled.",
                    isError = true
                )
            )
            withContext(NonCancellable) { updateAndPersist(cancelled) }
            throw ce
        } catch (err: Throwable) {
            task = _activeTask.value ?: task
            val activeId = task.activeAgent?.id ?: "system"
            val safeMsg = ForgeTeamToolGuard.scrubSecrets(err.message ?: "Orchestration failed")
            val updatedSteps = task.stepStatuses.mapValues { (_, st) ->
                if (st == AgentStepStatus.RUNNING || st == AgentStepStatus.WAITING) AgentStepStatus.FAILED else st
            }
            val failed = task.copy(
                activeAgent = null,
                stepStatuses = updatedSteps,
                finalStatus = TeamTaskStatus.FAILED,
                finalReport = "Team execution failed at $activeId: $safeMsg",
                executionEvents = task.executionEvents + TeamExecutionEvent(
                    agentId = activeId,
                    message = safeMsg,
                    isError = true
                )
            )
            updateAndPersist(failed)
            return failed
        } finally {
            _pendingApproval.value = null
            approvalCallback = null
        }
    }

    private suspend fun runSingleAgentStep(
        task: ForgeTeamTask,
        role: DevAgentRole,
        phaseHint: String,
        settings: ForgeSettings,
        baseLocalTools: List<AgentTool>,
        activeMcpServers: List<McpServerConfig>,
        discoveredMcpTools: Map<String, List<McpToolSchema>>,
        mcpSessionIds: Map<String, String?>,
        mcpTokenProvider: (McpServerConfig) -> String
    ): ForgeTeamTask {
        if (phaseHint != "synthesize" && task.agentResults[role.id]?.status == AgentStepStatus.COMPLETED && task.stepStatuses[role.id] == AgentStepStatus.COMPLETED) return task
        if (task.agentResults[role.id]?.toolCalls?.lastOrNull { it.status == ToolStatus.RUNNING } != null) {
            error("${role.title} has an unresolved in-flight tool. Review the recovered checkpoint before resuming.")
        }
        val running = markAgentsRunning(task, listOf(role))
        var attempt = 0
        while (true) {
            var toolStarted = false
            val diffs = mutableListOf<FileDiffEntry>()
            val logs = mutableListOf<ToolExecutionLog>()
            fun progress(message: String) {
                val current = _activeTask.value ?: running
                _activeTask.value = current.copy(executionEvents = current.executionEvents +
                    TeamExecutionEvent(agentId = role.id, message = message))
            }
            fun failure(message: String) = parseAgentResult(role.id, "", logs,
                ForgeTeamToolGuard.scrubSecrets(message))
            val result = try {
                withTimeoutOrNull(agentDeadlineMs(role, phaseHint, running)) {
                    executeSpecialist(
                        running, role, phaseHint, settings, baseLocalTools,
                        activeMcpServers, discoveredMcpTools, mcpSessionIds, mcpTokenProvider,
                        diffs, logs
                    ) { message ->
                        toolStarted = true
                        progress(message)
                    }
                } ?: failure("Timeout after ${AGENT_TIMEOUT_MS / 1000}s")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                failure(e.message ?: e.javaClass.simpleName)
            }
            if ((com.forge.ai.domain.cortex.FailureRecovery.retry(
                    com.forge.ai.domain.cortex.FailureRecovery.classify(result.summary), attempt, toolStarted || logs.isNotEmpty() || result.toolCalls.isNotEmpty())) &&
                !toolStarted && attempt < 2 && !Regex("401|403|429|quota|rate limit", RegexOption.IGNORE_CASE).containsMatchIn(result.summary) && result.nextAction == "abort" &&
                transientError.containsMatchIn(result.summary)) {
                val seconds = 2 shl attempt++
                progress("${result.summary} · Retrying in ${seconds}s")
                delay(seconds * 1000L)
                continue
            }
            val current = _activeTask.value ?: running
            val persistedLogs = (current.agentResults[role.id]?.toolCalls.orEmpty() + logs + result.toolCalls)
                .distinctBy { it.id }.takeLast(100)
            val updated = applyAgentResult(
                if (phaseHint == "plan") current.copy(planSummary = result.summary) else current,
                role, result.copy(toolCalls = persistedLogs), diffs
            )
            if (result.status == AgentStepStatus.FAILED && role != DevAgentRole.TESTER)
                error("${role.title}: ${result.summary}")
            return updated
        }
    }

    private suspend fun markAgentsRunning(task: ForgeTeamTask, roles: List<DevAgentRole>): ForgeTeamTask {
        val statuses = task.stepStatuses.toMutableMap()
        val events = task.executionEvents.toMutableList()
        roles.forEach { role ->
            statuses[role.id] = AgentStepStatus.RUNNING
            events += TeamExecutionEvent(agentId = role.id, message = "${role.title} started.")
        }
        val updated = task.copy(
            activeAgent = roles.firstOrNull(),
            stepStatuses = statuses,
            executionEvents = events
        )
        updateAndPersist(updated)
        return updated
    }

    private suspend fun applyAgentResult(
        task: ForgeTeamTask,
        role: DevAgentRole,
        result: AgentResult,
        newDiffs: List<FileDiffEntry>
    ): ForgeTeamTask {
        val statuses = task.stepStatuses.toMutableMap()
        statuses[role.id] = result.status
        val results = task.agentResults.toMutableMap()
        results[role.id] = result

        val mergedArtifacts = task.sharedArtifacts.toMutableMap()
        result.artifacts.forEach { (k, v) -> mergedArtifacts["${role.id}.$k"] = v }

        val mergedDiffs = (task.fileDiffs + newDiffs).associateBy { it.path }.values.toList()
        val mergedChangedFiles = (task.changedFiles + newDiffs.map { it.path } + if (agentExecutorOverride != null) result.proposedChanges else emptyList())
            .filter { it.isNotBlank() }
            .distinct()

        val updatedTestResults = if (role == DevAgentRole.TESTER) {
            task.testResults + result.summary
        } else {
            task.testResults
        }

        val updated = task.copy(
            stepStatuses = statuses,
            agentResults = results,
            sharedArtifacts = mergedArtifacts,
            changedFiles = mergedChangedFiles,
            fileDiffs = mergedDiffs,
            testResults = updatedTestResults,
            executionEvents = task.executionEvents + TeamExecutionEvent(
                    agentId = role.id,
                    message = (if (role == DevAgentRole.DEVELOPER || role == DevAgentRole.DEBUGGER) "Modifying files · " else if (role == DevAgentRole.TESTER) "Running tests · " else if (role == DevAgentRole.CODE_REVIEWER) "Reviewing changes · " else "${role.title} · ") + result.summary.take(140),
                isError = result.status == AgentStepStatus.FAILED
            )
        )
        updateAndPersist(updated)
        return updated
    }

    private suspend fun executeSpecialist(
        task: ForgeTeamTask,
        role: DevAgentRole,
        phaseHint: String,
        settings: ForgeSettings,
        baseLocalTools: List<AgentTool>,
        activeMcpServers: List<McpServerConfig>,
        discoveredMcpTools: Map<String, List<McpToolSchema>>,
        mcpSessionIds: Map<String, String?>,
        mcpTokenProvider: (McpServerConfig) -> String,
        recordedDiffs: MutableList<FileDiffEntry>,
        collectedLogs: MutableList<ToolExecutionLog>,
        onTool: suspend (String) -> Unit
    ): AgentResult {
        val matchedSkills = skillManager?.matchSkills(task.userRequest, maxSkills = 2).orEmpty()
        val skillsPrompt = SkillManager.formatForSystemPrompt(matchedSkills)
        val systemPrompt = buildSpecialistSystemPrompt(role, phaseHint, task, skillsPrompt)

        val dependencies = task.stepStatuses.filterValues { it == AgentStepStatus.COMPLETED }.keys
        val effectiveSettings = settings.copy(systemPrompt = systemPrompt + if (settings.cortexEnabled)
            "\nCompleted roles: ${dependencies.joinToString()}. Check prerequisites, report blocked dependencies and distinguish proposed work from verified results." else "")
        val executor = checkNotNull(agentExecutorOverride) { EXECUTION_DISABLED }
        return executor(role, task, effectiveSettings)
    }

    val executionAvailable: Boolean get() = agentExecutorOverride != null

    private fun wrapToolWithApprovalAndSecurity(
        taskId: String,
        role: DevAgentRole,
        delegate: AgentTool,
        executionAvailable: Boolean,
    ): AgentTool = object : AgentTool {
        override val name: String = delegate.name
        override val description: String = delegate.description
        override val parametersSchema: JsonObject = delegate.parametersSchema

        override suspend fun execute(args: JsonObject): ToolResult {
            if (!toolGuard.isToolAllowedForRole(role, delegate.name, executionAvailable)) {
                return ToolResult("Permission denied: ${role.title} is read-only and cannot invoke '${delegate.name}'.", isError = true)
            }
            if (delegate.name == "run_shell" && role == DevAgentRole.TESTER) {
                val cmd = args["command"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (!toolGuard.isTesterAllowedShellCommand(cmd)) {
                    return ToolResult("Permission denied: Tester can only run test/build/git-status commands.", isError = true)
                }
            }
            val approvalReq = toolGuard.requiresApproval(role, delegate.name, args)
                ?: if (delegate.name in setOf("write_file", "workspace_file_write", "workspace_file_delete")) {
                    TeamApprovalRequest(agentId = role.id, title = "Approve workspace change",
                        detail = ForgeTeamToolGuard.scrubSecrets(args.toString()),
                        target = args["path"]?.jsonPrimitive?.contentOrNull ?: args["filename"]?.jsonPrimitive?.contentOrNull ?: delegate.name)
                } else null
            if (approvalReq != null) {
                val approved = requestUserApproval(approvalReq)
                if (!approved) {
                    return ToolResult("User denied approval for '${approvalReq.target}'.", isError = true)
                }
            }
            val res = delegate.execute(args)
            return res.copy(output = ForgeTeamToolGuard.scrubSecrets(res.output))
        }
    }

    private suspend fun requestUserApproval(req: TeamApprovalRequest): Boolean {
        val current = _activeTask.value
        if (current != null) {
            updateAndPersist(
                current.copy(
                    finalStatus = TeamTaskStatus.WAITING_APPROVAL,
                    approvals = current.approvals + req,
                    executionEvents = current.executionEvents + TeamExecutionEvent(
                        agentId = req.agentId,
                        message = "Waiting for approval: ${req.title}"
                    )
                )
            )
        }
        _pendingApproval.value = req
        return try {
            approvalCallback?.invoke(req) ?: false
        } finally {
            _pendingApproval.value = null
            val after = _activeTask.value
            if (after != null && after.finalStatus == TeamTaskStatus.WAITING_APPROVAL) {
                updateAndPersist(after.copy(finalStatus = TeamTaskStatus.RUNNING))
            }
        }
    }

    private suspend fun updateAndPersist(task: ForgeTeamTask) {
        _activeTask.value = task
        repository.upsertTask(task)
    }

    private data class WorkspaceVerification(val passed: Boolean, val message: String)

    private suspend fun verifyWorkspace(task: ForgeTeamTask, tools: List<AgentTool>): WorkspaceVerification {
        if (task.changedFiles.isEmpty()) {
            val expectedChanges = task.executionPlan.any { it == DevAgentRole.DEVELOPER.id || it == DevAgentRole.DEBUGGER.id }
            return WorkspaceVerification(!expectedChanges,
                if (expectedChanges) "Verification failed. The implementation step produced no verifiable changed files." else "Verification skipped. This plan did not request code changes.")
        }
        val root = toolGuard.workspaceRoot.canonicalFile
        val verificationPaths = task.fileDiffs.map { it.path }.ifEmpty { task.changedFiles }
        val valid = verificationPaths.filter { path -> runCatching {
            val target = File(root, path).canonicalFile
            target.path.startsWith(root.path + File.separator) && target.isFile
        }.getOrDefault(false) }
        if (valid.isEmpty()) return WorkspaceVerification(false,
            "Verification failed. No changed file exists inside the configured workspace. Reported files: ${verificationPaths.joinToString()}")
        val candidates = when {
            File(root, "gradlew").isFile -> listOf("./gradlew testDebugUnitTest", "./gradlew assembleDebug")
            File(root, "gradle").isDirectory && (File(root, "settings.gradle").isFile || File(root, "settings.gradle.kts").isFile) ->
                listOf("gradle testDebugUnitTest", "gradle assembleDebug")
            File(root, "package.json").isFile && File(root, "pnpm-lock.yaml").isFile -> listOf("pnpm test -- --run")
            File(root, "package.json").isFile -> listOf("npm test -- --run")
            else -> emptyList()
        }
        if (candidates.isEmpty()) return WorkspaceVerification(false,
            "Build/test verification unavailable. Changed files were found (${valid.joinToString()}), but no supported project test command is configured.")
        val tool = tools.firstOrNull { it.name == "run_shell" } ?: return WorkspaceVerification(false,
            "Build/test verification unavailable. Linux execution is disabled; no commands were executed.")
        for (command in candidates) {
            val result = try {
                withTimeout(240_000L) {
                    tool.execute(kotlinx.serialization.json.buildJsonObject {
                        put("command", kotlinx.serialization.json.JsonPrimitive("cd \"$root\" && $command"))
                        put("timeout_sec", kotlinx.serialization.json.JsonPrimitive(240))
                    })
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { return WorkspaceVerification(false, "Could not execute $command: ${e.message ?: e.javaClass.simpleName}") }
            val output = ForgeTeamToolGuard.scrubSecrets(result.output).takeLast(3_000)
            if (result.isError || Regex("(?i)(BUILD FAILED|\\bFAILED\\b|tests? failed|\\berror:)").containsMatchIn(output))
                return WorkspaceVerification(false, "$command failed.\n$output")
            if (!Regex("(?i)(BUILD SUCCESSFUL|tests? passed|\\bpassed\\b)").containsMatchIn(output))
                return WorkspaceVerification(false, "$command returned without a verifiable success summary.\n$output")
        }
        return WorkspaceVerification(true, "Verified files ${valid.joinToString()}. Commands passed: ${candidates.joinToString()}")
    }

    private fun buildFallbackReport(task: ForgeTeamTask): String = buildString {
        appendLine("## Forge Dev Team Summary")
        task.executionPlan.forEach { id ->
            val res = task.agentResults[id] ?: return@forEach
            appendLine("- **$id** (${res.status.name.lowercase()}): ${res.summary}")
        }
        if (task.changedFiles.isNotEmpty()) {
            appendLine("\n**Changed Files:** ${task.changedFiles.joinToString(", ")}")
        }
    }.trim()

    companion object {
        const val EXECUTION_DISABLED = "Forge Dev Team execution is unavailable with Kado Managed Free. You can view task history and roll back changes."
        const val AGENT_TIMEOUT_MS = 120_000L
        fun agentDeadlineMs(role: DevAgentRole, phase: String, task: ForgeTeamTask): Long {
            val complexity = task.userRequest.length
            val base = when {
                role == DevAgentRole.ARCHITECT -> 180_000L
                role == DevAgentRole.DEVELOPER || role == DevAgentRole.DEBUGGER -> 210_000L
                role == DevAgentRole.TESTER -> 240_000L
                phase == "synthesize" -> 90_000L
                else -> AGENT_TIMEOUT_MS
            }
            return (base + (complexity / 500).coerceAtMost(120) * 1_000L).coerceAtMost(360_000L)
        }
        private val transientError = Regex(
            "408|429|5[0-9]{2}|rate.?limit|too many requests|overload|temporar|timeout|timed out|empty response|no choices|connection reset|unavailable",
            RegexOption.IGNORE_CASE
        )
        private val json = Json { ignoreUnknownKeys = true }

        fun classifyTaskType(userRequest: String): TeamTaskType {
            val lower = userRequest.lowercase()
            return when {
                listOf("audit", "review", "analyze", "explain", "research", "inspect", "find out")
                    .any { lower.contains(it) } &&
                    !listOf("fix", "implement", "build", "create", "add", "update", "refactor")
                        .any { lower.contains(it) } -> TeamTaskType.RESEARCH_AUDIT

                listOf("fix", "bug", "crash", "error", "stacktrace", "failing", "debug")
                    .any { lower.contains(it) } -> TeamTaskType.BUG_FIX

                listOf("ui", "ux", "screen", "layout", "theme", "design", "compose", "button", "website", "landing", "card")
                    .any { lower.contains(it) } -> TeamTaskType.FEATURE_UI

                else -> TeamTaskType.BACKEND_CODE
            }
        }

        fun buildExecutionPlan(taskType: TeamTaskType, mode: TeamExecutionMode = TeamExecutionMode.STANDARD): List<DevAgentRole> {
            val roles = when (taskType) {
            TeamTaskType.FEATURE_UI -> listOf(
                DevAgentRole.LEADER,
                DevAgentRole.ARCHITECT,
                DevAgentRole.UI_UX_DESIGNER,
                DevAgentRole.DEVELOPER,
                DevAgentRole.TESTER,
                DevAgentRole.CODE_REVIEWER
            )
            TeamTaskType.BACKEND_CODE, TeamTaskType.BUG_FIX -> listOf(
                DevAgentRole.LEADER,
                DevAgentRole.ARCHITECT,
                DevAgentRole.DEVELOPER,
                DevAgentRole.TESTER,
                DevAgentRole.CODE_REVIEWER
            )
            TeamTaskType.RESEARCH_AUDIT -> listOf(
                DevAgentRole.LEADER,
                DevAgentRole.ARCHITECT,
                DevAgentRole.CODE_REVIEWER
            )
            }
            val allowed = when (mode) {
                TeamExecutionMode.QUICK -> setOf(DevAgentRole.LEADER, DevAgentRole.DEVELOPER, DevAgentRole.TESTER)
                TeamExecutionMode.STANDARD -> setOf(DevAgentRole.LEADER, DevAgentRole.ARCHITECT, DevAgentRole.DEVELOPER,
                    DevAgentRole.TESTER, DevAgentRole.CODE_REVIEWER, DevAgentRole.UI_UX_DESIGNER)
                TeamExecutionMode.DEEP, TeamExecutionMode.AUTONOMOUS -> DevAgentRole.entries.toSet()
            }
            return roles.filter { it in allowed }
        }

        fun parseAgentResult(
            agentId: String,
            rawOutput: String,
            toolCalls: List<ToolExecutionLog> = emptyList(),
            errorText: String? = null
        ): AgentResult {
            if (!errorText.isNullOrBlank() || rawOutput.isBlank()) {
                val reason = ForgeTeamToolGuard.scrubSecrets(errorText?.takeIf { it.isNotBlank() } ?: "Empty response from model")
                return AgentResult(
                    agentId = agentId,
                    status = AgentStepStatus.FAILED,
                    summary = reason,
                    toolCalls = toolCalls,
                    errors = listOf(reason),
                    nextAction = "abort"
                )
            }

            val jsonBlock = extractJsonObject(rawOutput)
            if (jsonBlock != null && (rawOutput.trimStart().startsWith("{") ||
                    rawOutput.contains("```json", true) || jsonBlock.contains("\"status\"") ||
                    jsonBlock.contains("\"summary\""))) {
                val parsed = runCatching {
                    val obj = json.parseToJsonElement(jsonBlock).jsonObject
                    val statusStr = obj["status"]?.jsonPrimitive?.contentOrNull?.trim()?.uppercase()
                    require(statusStr != null || "summary" in obj) { "Missing status and summary" }
                    val status = when (statusStr) {
                        "FAILED", "FAIL", "ERROR", "REJECTED" -> AgentStepStatus.FAILED
                        null, "DONE", "COMPLETED", "SUCCESS", "OK", "PASSED", "APPROVED" -> AgentStepStatus.COMPLETED
                        else -> error("Unexpected agent status: $statusStr")
                    }
                    val summary = obj["summary"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                        .ifBlank { rawOutput.take(400) }
                    val artifacts = obj["artifacts"]?.let { el ->
                        runCatching {
                            el.jsonObject.mapValues { (_, v) -> (v as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull ?: v.toString() }
                        }.getOrDefault(emptyMap())
                    } ?: emptyMap()
                    val proposed = obj["proposed_changes"]?.let { el ->
                        runCatching { el.jsonArray.mapNotNull { it.jsonPrimitive.contentOrNull } }.getOrDefault(emptyList())
                    } ?: emptyList()
                    val errors = obj["errors"]?.let { el ->
                        runCatching { el.jsonArray.mapNotNull { it.jsonPrimitive.contentOrNull } }.getOrDefault(emptyList())
                    } ?: emptyList()
                    val nextAction = obj["next_action"]?.jsonPrimitive?.contentOrNull.orEmpty()

                    AgentResult(
                        agentId = agentId,
                        status = status,
                        summary = summary,
                        artifacts = artifacts,
                        proposedChanges = proposed,
                        toolCalls = toolCalls,
                        errors = errors,
                        nextAction = nextAction
                    )
                }.getOrElse { err ->
                    return parseAgentResult(agentId, "", toolCalls, "JSON parse error: ${err.message?.lineSequence()?.firstOrNull()}")
                }
                return parsed
            }

            if (rawOutput.trimStart().startsWith("{") || rawOutput.contains("```json", true))
                return parseAgentResult(agentId, "", toolCalls, "JSON parse error: incomplete object")
            val inferredFail = rawOutput.contains("TESTS_FAILED", ignoreCase = true) ||
                rawOutput.contains("BUILD FAILED", ignoreCase = true)
            return AgentResult(
                agentId = agentId,
                status = if (inferredFail) AgentStepStatus.FAILED else AgentStepStatus.COMPLETED,
                summary = rawOutput.trim(),
                toolCalls = toolCalls,
                errors = listOfNotNull(errorText)
            )
        }

        private fun extractJsonObject(text: String): String? {
            val fenced = Regex("```json\\s*(\\{[\\s\\S]*?\\})\\s*```", RegexOption.IGNORE_CASE).findAll(text).lastOrNull()
            if (fenced != null) return fenced.groupValues[1]
            val start = text.indexOf('{')
            val end = text.lastIndexOf('}')
            return if (start >= 0 && end > start) text.substring(start, end + 1) else null
        }

        private fun buildSpecialistSystemPrompt(
            role: DevAgentRole,
            phaseHint: String,
            task: ForgeTeamTask,
            skillsPrompt: String
        ): String = buildString {
            appendLine("You are ${role.title} (${role.shortRole}) on the Forge Dev Team.")
            appendLine("Be direct, accurate, and grounded in real tool output. Never fabricate file paths, diffs, or test results.")
            when (role) {
                DevAgentRole.LEADER -> if (phaseHint == "plan") {
                    appendLine("Classify the request into FEATURE_UI, BACKEND_CODE, BUG_FIX, or RESEARCH_AUDIT and outline a crisp plan. Put the classification in artifacts.task_type.")
                } else {
                    appendLine("Synthesize all specialist results, changed files, test outcomes, and code review findings into a clear Markdown final report in summary.")
                }
                DevAgentRole.ARCHITECT -> appendLine("Inspect workspace files (read-only), identify affected files, dependencies, risks, and produce a concise implementation blueprint.")
                DevAgentRole.UI_UX_DESIGNER -> appendLine("Define real Android Compose UI/UX layout, Obsidian Dark (#0B0D11) + Electric Amber (#FF7A18) tokens, and states. Never invent fake screens.")
                DevAgentRole.DEVELOPER -> appendLine("Implement the approved blueprint in actual workspace files using write_file. Keep changes minimal and clean.")
                DevAgentRole.TESTER -> appendLine("Verify implementation using read-only checks or allowed test/build commands. Report exact pass/fail evidence. Set status=FAILED if tests or build fail.")
                DevAgentRole.DEBUGGER -> appendLine("Analyze the failure/stacktrace from Tester, identify root cause, and apply a targeted fix in workspace files.")
                DevAgentRole.CODE_REVIEWER -> appendLine("Review architecture, security, regressions, and alignment with the user request. Flag real issues or approve.")
            }
            if (task.projectContext.isNotBlank()) {
                appendLine("\n[Project & User Context]\n${task.projectContext}")
            }
            if (skillsPrompt.isNotBlank()) {
                appendLine("\n$skillsPrompt")
            }
            appendLine(
                """
                Use status FAILED on failure. Return your response ending with a compact JSON block:
                ```json
                {
                  "status": "COMPLETED",
                  "summary": "concise factual summary",
                  "artifacts": {"key": "value"},
                  "proposed_changes": ["path/to/file"],
                  "errors": [],
                  "next_action": "proceed"
                }
                ```
                """.trimIndent()
            )
        }

        private fun buildSpecialistUserPrompt(
            role: DevAgentRole,
            phaseHint: String,
            task: ForgeTeamTask
        ): String = buildString {
            appendLine("User Request: ${task.userRequest}")
            appendLine("Task Type: ${task.taskType.name} | Phase: $phaseHint")
            if (task.agentResults.isNotEmpty()) {
                appendLine("\nPrevious Agent Handoffs:")
                task.agentResults.forEach { (id, res) ->
                    appendLine("- $id [${res.status}]: ${res.summary.take(500)}")
                }
            }
            if (task.changedFiles.isNotEmpty()) {
                appendLine("\nChanged Files: ${task.changedFiles.joinToString(", ")}")
            }
            if (task.testResults.isNotEmpty()) {
                appendLine("\nLatest Test Output: ${task.testResults.last().take(600)}")
            }
        }
    }
}

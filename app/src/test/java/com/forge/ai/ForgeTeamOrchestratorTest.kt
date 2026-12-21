package com.forge.ai

import com.forge.ai.data.local.ForgeTeamRepository
import com.forge.ai.data.remote.McpClient
import com.forge.ai.domain.model.ForgeSettings
import com.forge.ai.domain.team.AgentResult
import com.forge.ai.domain.team.AgentStepStatus
import com.forge.ai.domain.team.DevAgentRole
import com.forge.ai.domain.team.ForgeTeamOrchestrator
import com.forge.ai.domain.team.ForgeTeamTask
import com.forge.ai.domain.team.ForgeTeamToolGuard
import com.forge.ai.domain.team.TeamTaskStatus
import com.forge.ai.domain.team.TeamTaskType
import com.forge.ai.domain.tools.WorkspaceTools
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ForgeTeamOrchestratorTest {

    @Test
    fun `classifies tasks and selects specialists deterministically`() {
        val uiType = ForgeTeamOrchestrator.classifyTaskType("Design a new Compose screen layout and button")
        assertEquals(TeamTaskType.FEATURE_UI, uiType)
        assertTrue(DevAgentRole.UI_UX_DESIGNER in ForgeTeamOrchestrator.buildExecutionPlan(uiType))

        val backendType = ForgeTeamOrchestrator.classifyTaskType("Implement token bucket rate limiter")
        assertEquals(TeamTaskType.BACKEND_CODE, backendType)
        val backendPlan = ForgeTeamOrchestrator.buildExecutionPlan(backendType)
        assertFalse(DevAgentRole.UI_UX_DESIGNER in backendPlan)
        assertTrue(DevAgentRole.DEVELOPER in backendPlan)

        val auditType = ForgeTeamOrchestrator.classifyTaskType("Audit repository architecture and inspect security")
        assertEquals(TeamTaskType.RESEARCH_AUDIT, auditType)
        val auditPlan = ForgeTeamOrchestrator.buildExecutionPlan(auditType)
        assertFalse(DevAgentRole.DEVELOPER in auditPlan)
        assertFalse(DevAgentRole.TESTER in auditPlan)
    }

    @Test
    fun `execution modes select only task appropriate agents`() {
        val quick = ForgeTeamOrchestrator.buildExecutionPlan(TeamTaskType.BACKEND_CODE, com.forge.ai.domain.team.TeamExecutionMode.QUICK)
        assertEquals(listOf(DevAgentRole.LEADER, DevAgentRole.DEVELOPER, DevAgentRole.TESTER), quick)
        val uiQuick = ForgeTeamOrchestrator.buildExecutionPlan(TeamTaskType.FEATURE_UI, com.forge.ai.domain.team.TeamExecutionMode.QUICK)
        assertFalse(DevAgentRole.UI_UX_DESIGNER in uiQuick)
        val deepUi = ForgeTeamOrchestrator.buildExecutionPlan(TeamTaskType.FEATURE_UI, com.forge.ai.domain.team.TeamExecutionMode.DEEP)
        assertTrue(DevAgentRole.UI_UX_DESIGNER in deepUi)
        assertFalse(DevAgentRole.DEBUGGER in quick)
    }

    @Test
    fun `recovers via Debugger when Tester fails and completes after re-test`() = runTest {
        val tempDir = Files.createTempDirectory("forge_team_recover").toFile()
        try {
            val repo = ForgeTeamRepository(File(tempDir, "tasks.json"))
            val wsTools = WorkspaceTools(tempDir)
            val guard = ForgeTeamToolGuard(tempDir, wsTools)
            val sequence = mutableListOf<String>()
            var testerRuns = 0

            val orchestrator = ForgeTeamOrchestrator(
                repository = repo,
                toolGuard = guard,
                agentExecutorOverride = { role, task, _ ->
                    sequence += role.id
                    when (role) {
                        DevAgentRole.TESTER -> {
                            testerRuns++
                            if (testerRuns == 1) {
                                AgentResult(role.id, AgentStepStatus.FAILED, "Unit test failed: NPE at line 42")
                            } else {
                                AgentResult(role.id, AgentStepStatus.COMPLETED, "All 12 tests passed")
                            }
                        }
                        DevAgentRole.DEBUGGER -> {
                            assertTrue(task.testResults.last().contains("NPE"))
                            AgentResult(role.id, AgentStepStatus.COMPLETED, "Added null check", proposedChanges = listOf("App.kt"))
                        }
                        else -> AgentResult(role.id, AgentStepStatus.COMPLETED, "Done ${role.id}")
                    }
                }
            )

            val result = orchestrator.runTask(
                userRequest = "Implement parser",
                settings = ForgeSettings(),
                maxRetries = 2,
                onApprovalRequired = { true }
            )

            assertEquals(result.finalReport, TeamTaskStatus.COMPLETED, result.finalStatus)
            assertEquals(1, result.retryCount)
            assertEquals(
                listOf("leader", "architect", "developer", "tester", "debugger", "tester", "code_reviewer", "leader"),
                sequence
            )
            assertTrue(result.changedFiles.contains("App.kt"))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `respects bounded retry limit when Tester keeps failing`() = runTest {
        val tempDir = Files.createTempDirectory("forge_team_retry_cap").toFile()
        try {
            val repo = ForgeTeamRepository(File(tempDir, "tasks.json"))
            val guard = ForgeTeamToolGuard(tempDir, WorkspaceTools(tempDir))
            var debuggerCalls = 0

            val orchestrator = ForgeTeamOrchestrator(
                repository = repo,
                toolGuard = guard,
                agentExecutorOverride = { role, _, _ ->
                    when (role) {
                        DevAgentRole.TESTER -> AgentResult(role.id, AgentStepStatus.FAILED, "Still failing")
                        DevAgentRole.DEBUGGER -> {
                            debuggerCalls++
                            AgentResult(role.id, AgentStepStatus.COMPLETED, "Attempted fix")
                        }
                        else -> AgentResult(role.id, AgentStepStatus.COMPLETED, "OK")
                    }
                }
            )

            val result = orchestrator.runTask(
                userRequest = "Fix build error",
                settings = ForgeSettings(),
                maxRetries = 1,
                onApprovalRequired = { true }
            )

            assertEquals(TeamTaskStatus.FAILED, result.finalStatus)
            assertEquals(1, debuggerCalls)
            assertEquals(1, result.retryCount)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `persists state and recovers interrupted running tasks on restart`() = runTest {
        val tempDir = Files.createTempDirectory("forge_team_persist").toFile()
        try {
            val storageFile = File(tempDir, "tasks.json")
            val repo1 = ForgeTeamRepository(storageFile)
            repo1.upsertTask(
                ForgeTeamTask(
                    taskId = "task-123",
                    userRequest = "Build feature X",
                    finalStatus = TeamTaskStatus.RUNNING,
                    activeAgent = DevAgentRole.DEVELOPER,
                    stepStatuses = mapOf(
                        DevAgentRole.LEADER.id to AgentStepStatus.COMPLETED,
                        DevAgentRole.DEVELOPER.id to AgentStepStatus.RUNNING
                    )
                )
            )

            // Simulate app restart
            val repo2 = ForgeTeamRepository(storageFile)
            val recovered = repo2.getTask("task-123")
            assertNotNull(recovered)
            assertEquals(TeamTaskStatus.FAILED, recovered?.finalStatus)
            assertEquals(AgentStepStatus.FAILED, recovered?.stepStatuses?.get(DevAgentRole.DEVELOPER.id))
            assertTrue(recovered?.executionEvents?.any { it.message.contains("restart") } == true)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `restart preserves completed agent output and marks in flight tool ambiguous`() = runTest {
        val dir = Files.createTempDirectory("team_checkpoint_restore").toFile()
        try {
            val file = File(dir, "tasks.json")
            val repo = ForgeTeamRepository(file)
            val done = AgentResult(DevAgentRole.ARCHITECT.id, AgentStepStatus.COMPLETED, "saved plan")
            val inFlight = com.forge.ai.domain.model.ToolExecutionLog(
                id = "stable-op-1", toolName = "write_file", argumentsJson = "{}")
            repo.upsertTask(ForgeTeamTask(taskId = "restore-1", userRequest = "Build it",
                finalStatus = TeamTaskStatus.RUNNING, activeAgent = DevAgentRole.DEVELOPER,
                executionPlan = listOf("architect", "developer"),
                stepStatuses = mapOf("architect" to AgentStepStatus.COMPLETED, "developer" to AgentStepStatus.RUNNING),
                agentResults = mapOf("architect" to done, "developer" to AgentResult("developer", AgentStepStatus.RUNNING, "", toolCalls = listOf(inFlight)))))
            val restored = ForgeTeamRepository(file).getTask("restore-1")!!
            assertEquals("saved plan", restored.agentResults["architect"]?.summary)
            assertEquals(com.forge.ai.domain.model.ToolStatus.ERROR, restored.agentResults["developer"]?.toolCalls?.single()?.status)
            assertTrue(restored.agentResults["developer"]?.toolCalls?.single()?.output?.contains("Outcome is unknown") == true)
        } finally { dir.deleteRecursively() }
    }

    @Test
    fun `cancellation updates task status cleanly`() = runTest {
        val tempDir = Files.createTempDirectory("forge_team_cancel").toFile()
        try {
            val repo = ForgeTeamRepository(File(tempDir, "tasks.json"))
            val guard = ForgeTeamToolGuard(tempDir, WorkspaceTools(tempDir))
            val started = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()

            val orchestrator = ForgeTeamOrchestrator(
                repository = repo,
                toolGuard = guard,
                agentExecutorOverride = { role, _, _ ->
                    if (role == DevAgentRole.ARCHITECT) {
                        started.complete(Unit)
                        gate.await()
                    }
                    AgentResult(role.id, AgentStepStatus.COMPLETED, "OK")
                }
            )

            val job = launch {
                try {
                    orchestrator.runTask(
                        userRequest = "Implement feature",
                        settings = ForgeSettings(),
                        onApprovalRequired = { true }
                    )
                } catch (_: CancellationException) {
                }
            }

            started.await()
            job.cancel()
            job.join()

            val persisted = repo.tasks.value.firstOrNull()
            assertEquals(TeamTaskStatus.CANCELLED, persisted?.finalStatus)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `enforces read-only permissions checkpoint rollback and secret scrubbing`() {
        val tempDir = Files.createTempDirectory("forge_team_sec").toFile()
        try {
            val wsTools = WorkspaceTools(tempDir)
            val guard = ForgeTeamToolGuard(tempDir, wsTools)

            // Read-only roles cannot write
            assertFalse(guard.isToolAllowedForRole(DevAgentRole.LEADER, "write_file", true))
            assertFalse(guard.isToolAllowedForRole(DevAgentRole.ARCHITECT, "write_file", true))
            assertFalse(guard.isToolAllowedForRole(DevAgentRole.CODE_REVIEWER, "run_shell", true))
            assertTrue(guard.isToolAllowedForRole(DevAgentRole.DEVELOPER, "write_file", true))

            // Tester shell command restrictions
            assertTrue(guard.isTesterAllowedShellCommand("gradle testDebugUnitTest"))
            assertTrue(guard.isTesterAllowedShellCommand("git status"))
            assertFalse(guard.isTesterAllowedShellCommand("rm -rf /"))

            // Approval required before overwriting non-empty file
            val existing = File(tempDir, "Main.kt").apply { writeText("original content") }
            val approval = guard.requiresApproval(
                DevAgentRole.DEVELOPER,
                "write_file",
                buildJsonObject { put("path", "Main.kt") }
            )
            assertNotNull(approval)

            // Checkpoint & Rollback
            guard.checkpointBeforeWrite("t1", "Main.kt")
            existing.writeText("modified content")
            guard.recordAfterWrite("t1", "Main.kt")
            guard.checkpointBeforeWrite("t1", "NewFile.kt")
            val newFile = File(tempDir, "NewFile.kt").apply { writeText("new") }
            guard.recordAfterWrite("t1", "NewFile.kt")

            guard.rollbackTask("t1")
            assertEquals("original content", existing.readText())
            assertFalse(newFile.exists())

            // Secret scrubbing
            val leaked = "Authorization: Bearer sk-or-v1-abc1234567890 and nvapi-xyz987654321"
            val scrubbed = ForgeTeamToolGuard.scrubSecrets(leaked)
            assertFalse(scrubbed.contains("sk-or-v1-"))
            assertFalse(scrubbed.contains("nvapi-"))
        } finally {
            tempDir.deleteRecursively()
        }
    }
    @Test
    fun `preserves provider errors and handles nested and malformed responses`() {
        fun parse(text: String, error: String? = null) =
            ForgeTeamOrchestrator.parseAgentResult("architect", text, errorText = error)
        assertEquals("HTTP 429", parse("partial", "HTTP 429").summary)
        assertEquals(AgentStepStatus.FAILED, parse("  ").status)
        assertTrue(parse("{bad}").summary.contains("JSON parse"))
        val result = parse("""{"summary":"Plan","artifacts":{"steps":[1,2],"task_type":"FEATURE_UI"}}""")
        assertEquals("FEATURE_UI", result.artifacts["task_type"])
        assertEquals("[1,2]", result.artifacts["steps"])
    }

}

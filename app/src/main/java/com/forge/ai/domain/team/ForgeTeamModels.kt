package com.forge.ai.domain.team

import com.forge.ai.domain.model.ToolExecutionLog
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class DevAgentRole(
    val id: String,
    val title: String,
    val shortRole: String,
    val isWriteCapable: Boolean
) {
    LEADER("leader", "Team Leader", "Plan & Synthesis", false),
    ARCHITECT("architect", "Software Architect", "Blueprint & Risks", false),
    UI_UX_DESIGNER("ui_ux_designer", "UI/UX Designer", "Layout & Tokens", false),
    DEVELOPER("developer", "Developer", "Implementation", true),
    TESTER("tester", "Tester", "Tests & Build", false),
    DEBUGGER("debugger", "Debugger", "Root Cause & Fix", true),
    CODE_REVIEWER("code_reviewer", "Code Reviewer", "Quality & Security", false)
}

@Serializable
enum class TeamTaskStatus {
    PLANNING,
    RUNNING,
    WAITING_APPROVAL,
    COMPLETED,
    FAILED,
    CANCELLED
}

@Serializable
enum class AgentStepStatus {
    PENDING,
    RUNNING,
    WAITING,
    COMPLETED,
    FAILED,
    SKIPPED
}

@Serializable
enum class TeamTaskType {
    FEATURE_UI,
    BACKEND_CODE,
    BUG_FIX,
    RESEARCH_AUDIT
}

@Serializable
enum class TeamExecutionMode { QUICK, STANDARD, DEEP, AUTONOMOUS }

@Serializable
data class AgentResult(
    val agentId: String,
    val status: AgentStepStatus,
    val summary: String,
    val artifacts: Map<String, String> = emptyMap(),
    val proposedChanges: List<String> = emptyList(),
    val toolCalls: List<ToolExecutionLog> = emptyList(),
    val errors: List<String> = emptyList(),
    val nextAction: String = ""
)

@Serializable
data class TeamApprovalRequest(
    val id: String = UUID.randomUUID().toString().take(8),
    val agentId: String,
    val title: String,
    val detail: String,
    val target: String,
    val isDestructive: Boolean = true
)

@Serializable
data class FileDiffEntry(
    val path: String,
    val status: String, // "created", "modified", "deleted"
    val preview: String
)

@Serializable
data class TeamExecutionEvent(
    val timestampMs: Long = System.currentTimeMillis(),
    val agentId: String,
    val message: String,
    val isError: Boolean = false
)

@Serializable
data class ForgeTeamTask(
    val taskId: String = UUID.randomUUID().toString().take(10),
    val userRequest: String,
    val parentTaskId: String? = null,
    val planSummary: String = "",
    val projectContext: String = "",
    val taskType: TeamTaskType = TeamTaskType.BACKEND_CODE,
    val executionPlan: List<String> = emptyList(),
    val activeAgent: DevAgentRole? = DevAgentRole.LEADER,
    val stepStatuses: Map<String, AgentStepStatus> = emptyMap(),
    val agentResults: Map<String, AgentResult> = emptyMap(),
    val sharedArtifacts: Map<String, String> = emptyMap(),
    val changedFiles: List<String> = emptyList(),
    val fileDiffs: List<FileDiffEntry> = emptyList(),
    val testResults: List<String> = emptyList(),
    val approvals: List<TeamApprovalRequest> = emptyList(),
    val retryCount: Int = 0,
    val maxRetries: Int = 2,
    val executionEvents: List<TeamExecutionEvent> = emptyList(),
    val finalStatus: TeamTaskStatus = TeamTaskStatus.PLANNING,
    val finalReport: String = "",
    val agentModelOverrides: Map<String, String> = emptyMap(),
    val executionMode: TeamExecutionMode = TeamExecutionMode.STANDARD,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

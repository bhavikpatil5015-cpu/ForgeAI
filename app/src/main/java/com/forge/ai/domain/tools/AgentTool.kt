package com.forge.ai.domain.tools

import com.forge.ai.domain.model.InferenceFunctionSchema
import com.forge.ai.domain.model.InferenceToolDefinition
import kotlinx.serialization.json.JsonObject

data class ToolResult(
    val output: String,
    val isError: Boolean = false,
    val isBlocked: Boolean = false
)

enum class ToolRisk { READ_ONLY, NETWORK, WORKSPACE_WRITE, SENSITIVE, DESTRUCTIVE }

data class ToolAuditEntry(
    val toolName: String,
    val risk: ToolRisk,
    val allowed: Boolean,
    val detail: String,
    val timestampMs: Long = System.currentTimeMillis()
)

/** Shared authorization wrapper for tools passed to every local agent runtime. */
class CentralToolPermissionManager(
    private val toolsEnabled: () -> Boolean,
    private val approve: suspend (AgentTool, kotlinx.serialization.json.JsonObject, ToolRisk) -> Boolean = { _, _, risk -> risk == ToolRisk.READ_ONLY || risk == ToolRisk.NETWORK },
    private val audit: (ToolAuditEntry) -> Unit = {}
) {
    fun enforce(tool: AgentTool): AgentTool = object : AgentTool by tool {
        override suspend fun execute(args: kotlinx.serialization.json.JsonObject): ToolResult {
            val risk = riskOf(tool.name)
            if (!toolsEnabled()) {
                audit(ToolAuditEntry(tool.name, risk, false, "Tools are disabled"))
                return ToolResult("Tool use is disabled in Forge settings.", isError = true, isBlocked = true)
            }
            val permitted = approve(tool, args, risk)
            audit(ToolAuditEntry(tool.name, risk, permitted, if (permitted) "Authorized" else "Approval denied"))
            if (!permitted) return ToolResult("Approval required or denied for ${tool.name}.", isError = true, isBlocked = true)
            val result = try { tool.execute(args) } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                ToolResult("${error.javaClass.simpleName}: ${error.message.orEmpty().take(240)}", isError = true)
            }
            audit(ToolAuditEntry(tool.name, risk, permitted, if (result.isError) "Tool returned an error" else "Tool completed"))
            return result
        }
    }

    companion object {
        fun riskOf(name: String): ToolRisk = when {
            name in setOf("delete_file", "restore_file_version") -> ToolRisk.DESTRUCTIVE
            name in setOf("run_shell", "write_file", "rename_file", "move_file", "apply_patch", "create_project", "create_directory", "create_zip", "unzip_archive") -> ToolRisk.WORKSPACE_WRITE
            name.contains("secret", true) || name.contains("credential", true) -> ToolRisk.SENSITIVE
            name.startsWith("web_") || name == "fetch_url" || name.startsWith("browser_") -> ToolRisk.NETWORK
            name.contains("write", true) || name.contains("delete", true) || name.contains("task", true) -> ToolRisk.WORKSPACE_WRITE
            else -> ToolRisk.READ_ONLY
        }
    }
}

interface AgentTool {
    val name: String
    val description: String
    val parametersSchema: JsonObject

    fun toInferenceDefinition(): InferenceToolDefinition = InferenceToolDefinition(
        type = "function",
        function = InferenceFunctionSchema(
            name = name,
            description = description,
            parameters = parametersSchema
        )
    )

    suspend fun execute(args: JsonObject): ToolResult
}

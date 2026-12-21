package com.forge.ai.domain.tools

import com.forge.ai.browser.BrowserToolRegistry
import com.forge.ai.data.local.WorkspaceRepository
import com.forge.ai.domain.agent.SkillManager
import com.forge.ai.domain.model.InferenceToolDefinition
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

class ToolRegistry(
    workspaceRepository: WorkspaceRepository,
    skillManager: SkillManager? = null,
    browserToolRegistry: BrowserToolRegistry? = null,
    webTools: WebTools = WebTools(),
    toolsEnabled: () -> Boolean = { true }
) {

    private val permissionManager = CentralToolPermissionManager(toolsEnabled)

    private val json = Json { ignoreUnknownKeys = true }

    private val tools: Map<String, AgentTool> = buildList {
        addAll(webTools.asAgentTools())
        add(WorkspaceWriteTool(workspaceRepository))
        add(WorkspaceReadTool(workspaceRepository))
        add(WorkspaceListTool(workspaceRepository))
        add(WorkspaceDeleteTool(workspaceRepository))
        add(ManageTasksTool(workspaceRepository))
        add(UtilityRunnerTool())
        if (skillManager != null) {
            add(UseSkillTool(skillManager))
        }
        if (browserToolRegistry != null) {
            addAll(browserToolRegistry.tools())
        }
    }.map(permissionManager::enforce).associateBy { it.name }

    fun definitions(): List<InferenceToolDefinition> = tools.values.map { it.toInferenceDefinition() }

    suspend fun execute(toolName: String, argumentsJson: String): ToolResult {
        val tool = tools[toolName]
            ?: return ToolResult("Unknown tool '$toolName'.", isError = true)

        val argsObj = runCatching {
            if (argumentsJson.isBlank()) kotlinx.serialization.json.buildJsonObject {}
            else json.parseToJsonElement(argumentsJson).jsonObject
        }.getOrElse { err ->
            return ToolResult("Invalid JSON arguments for '$toolName': ${err.message}", isError = true)
        }

        return tool.execute(argsObj)
    }
}

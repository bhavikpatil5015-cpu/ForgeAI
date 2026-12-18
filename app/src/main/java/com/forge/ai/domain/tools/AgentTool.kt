package com.forge.ai.domain.tools

import com.forge.ai.domain.model.NimFunctionSchema
import com.forge.ai.domain.model.NimToolDefinition
import kotlinx.serialization.json.JsonObject

data class ToolResult(
    val output: String,
    val isError: Boolean = false
)

interface AgentTool {
    val name: String
    val description: String
    val parametersSchema: JsonObject

    fun toNimDefinition(): NimToolDefinition = NimToolDefinition(
        type = "function",
        function = NimFunctionSchema(
            name = name,
            description = description,
            parameters = parametersSchema
        )
    )

    suspend fun execute(args: JsonObject): ToolResult
}

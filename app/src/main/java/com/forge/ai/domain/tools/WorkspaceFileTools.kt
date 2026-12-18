package com.forge.ai.domain.tools

import com.forge.ai.data.local.WorkspaceRepository
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

class WorkspaceWriteTool(
    private val workspace: WorkspaceRepository
) : AgentTool {
    override val name: String = "workspace_file_write"
    override val description: String =
        "Create or overwrite a file in the local Forge Workspace (e.g., code, markdown, JSON, scripts)."

    override val parametersSchema: JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("filename") {
                put("type", "string")
                put("description", "File name such as notes.md or script.py")
            }
            putJsonObject("content") {
                put("type", "string")
                put("description", "Full text content to write")
            }
        }
        put("required", buildJsonArray {
            add(JsonPrimitive("filename"))
            add(JsonPrimitive("content"))
        })
    }

    override suspend fun execute(args: JsonObject): ToolResult {
        val filename = args["filename"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val content = args["content"]?.jsonPrimitive?.contentOrNull ?: ""
        return workspace.writeFile(filename, content).fold(
            onSuccess = { item ->
                ToolResult("Saved '${item.name}' (${item.sizeBytes} bytes) to Forge Workspace.")
            },
            onFailure = { err ->
                ToolResult("Write failed: ${err.message}", isError = true)
            }
        )
    }
}

class WorkspaceReadTool(
    private val workspace: WorkspaceRepository
) : AgentTool {
    override val name: String = "workspace_file_read"
    override val description: String =
        "Read the contents of a file from the local Forge Workspace."

    override val parametersSchema: JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("filename") {
                put("type", "string")
                put("description", "File name in Forge Workspace")
            }
        }
        put("required", buildJsonArray { add(JsonPrimitive("filename")) })
    }

    override suspend fun execute(args: JsonObject): ToolResult {
        val filename = args["filename"]?.jsonPrimitive?.contentOrNull.orEmpty()
        return workspace.readFile(filename).fold(
            onSuccess = { text ->
                val capped = if (text.length > 6000) text.take(6000) + "\n...[truncated]" else text
                ToolResult(capped)
            },
            onFailure = { err ->
                ToolResult("Read failed: ${err.message}", isError = true)
            }
        )
    }
}

class WorkspaceListTool(
    private val workspace: WorkspaceRepository
) : AgentTool {
    override val name: String = "workspace_file_list"
    override val description: String =
        "List all files currently stored in the local Forge Workspace."

    override val parametersSchema: JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {}
    }

    override suspend fun execute(args: JsonObject): ToolResult {
        workspace.refreshFiles()
        val files = workspace.files.value
        if (files.isEmpty()) return ToolResult("Forge Workspace is currently empty.")
        val listing = files.joinToString("\n") { "- ${it.name} (${it.sizeBytes} bytes)" }
        return ToolResult("Workspace files:\n$listing")
    }
}

class WorkspaceDeleteTool(
    private val workspace: WorkspaceRepository
) : AgentTool {
    override val name: String = "workspace_file_delete"
    override val description: String =
        "Delete a file from the local Forge Workspace."

    override val parametersSchema: JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("filename") {
                put("type", "string")
                put("description", "File name to delete from Forge Workspace")
            }
        }
        put("required", buildJsonArray { add(JsonPrimitive("filename")) })
    }

    override suspend fun execute(args: JsonObject): ToolResult {
        val filename = args["filename"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val deleted = workspace.deleteFile(filename)
        return if (deleted) ToolResult("Deleted '$filename' from Forge Workspace.")
        else ToolResult("File '$filename' not found.", isError = true)
    }
}

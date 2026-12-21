package com.forge.ai.domain.team

import com.forge.ai.domain.tools.AgentTool
import com.forge.ai.domain.tools.ShellSafetyGuard
import com.forge.ai.domain.tools.ShellSafetyTier
import com.forge.ai.domain.tools.ToolResult
import com.forge.ai.domain.tools.WorkspaceTools
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.security.MessageDigest

class ForgeTeamToolGuard(
    val workspaceRoot: File,
    private val workspaceTools: WorkspaceTools
) {
    private val checkpointsRoot = File(workspaceRoot, ".forge_checkpoints")
    private fun hash(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
    private fun recordedHash(taskId: String, rel: String): File {
        val key = MessageDigest.getInstance("SHA-256").digest(rel.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(File(checkpointsRoot, taskId), "after_hashes/$key")
    }

    fun allowedToolNamesFor(role: DevAgentRole, executionAvailable: Boolean): Set<String> = when (role) {
        DevAgentRole.LEADER,
        DevAgentRole.ARCHITECT,
        DevAgentRole.UI_UX_DESIGNER,
        DevAgentRole.CODE_REVIEWER -> READ_ONLY_TOOLS

        DevAgentRole.TESTER -> buildSet {
            addAll(READ_ONLY_TOOLS)
            if (executionAvailable) add("run_shell")
        }

        DevAgentRole.DEVELOPER,
        DevAgentRole.DEBUGGER -> buildSet {
            addAll(READ_ONLY_TOOLS)
            addAll(WRITE_TOOLS)
            addAll(DELETE_TOOLS)
            if (executionAvailable) add("run_shell")
        }
    }

    fun filterToolsForRole(
        role: DevAgentRole,
        allLocalTools: List<AgentTool>,
        executionAvailable: Boolean,
    ): List<AgentTool> {
        val hasShellTool = executionAvailable || allLocalTools.any { it.name == "run_shell" }
        val allowed = allowedToolNamesFor(role, hasShellTool) + if (role == DevAgentRole.DEVELOPER || role == DevAgentRole.DEBUGGER) DELETE_TOOLS else emptySet()
        return allLocalTools.filter { it.name in allowed }
    }

    fun isToolAllowedForRole(role: DevAgentRole, toolName: String, executionAvailable: Boolean): Boolean {
        return toolName in allowedToolNamesFor(role, executionAvailable) ||
            (toolName in DELETE_TOOLS && (role == DevAgentRole.DEVELOPER || role == DevAgentRole.DEBUGGER))
    }

    fun isTesterAllowedShellCommand(command: String): Boolean {
        val cmd = command.trim()
        if (cmd.isEmpty()) return false
        val safety = ShellSafetyGuard.classify(cmd)
        if (safety.tier == ShellSafetyTier.BLOCKED) return false
        val lower = cmd.lowercase()
        return lower.startsWith("gradle ") ||
            lower.startsWith("./gradlew ") ||
            lower.startsWith("pnpm test") ||
            lower.startsWith("npm test") ||
            lower.startsWith("pytest") ||
            lower.startsWith("git status") ||
            lower.startsWith("git diff") ||
            lower.startsWith("git log") ||
            safety.tier == ShellSafetyTier.SAFE_AUTO
    }

    fun requiresApproval(
        role: DevAgentRole,
        toolName: String,
        args: JsonObject
    ): TeamApprovalRequest? {
        if (toolName in setOf("write_file", "workspace_file_write", "workspace_file_delete")) {
            val relPath = (args["path"] ?: args["filename"])?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val target = runCatching { workspaceTools.resolveSafePath(relPath) }.getOrNull()
            if (target != null && target.exists() && target.isFile && target.length() > 0L) {
                return TeamApprovalRequest(
                    agentId = role.id,
                    title = "Overwrite existing file",
                    detail = "${role.title} wants to overwrite $relPath (${target.length()} bytes). A checkpoint will be saved for rollback.",
                    target = relPath,
                    isDestructive = true
                )
            }
        }
        if (toolName == "run_shell") {
            val cmd = args["command"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val safety = ShellSafetyGuard.classify(cmd)
            if (safety.tier == ShellSafetyTier.CONFIRM_REQUIRED) {
                return TeamApprovalRequest(
                    agentId = role.id,
                    title = "Run shell command",
                    detail = "${role.title} requests: $cmd (${safety.reason})",
                    target = cmd,
                    isDestructive = true
                )
            }
        }
        return null
    }

    fun checkpointBeforeWrite(taskId: String, relPath: String): FileDiffEntry? {
        val target = runCatching { workspaceTools.resolveSafePath(relPath) }.getOrNull() ?: return null
        val taskCpDir = File(checkpointsRoot, taskId)
        val markerFile = File(taskCpDir, "created_files.txt")
        val backupFile = File(taskCpDir, "files/${relPath.trimStart('/')}")

        if (target.exists() && target.isFile) {
            if (!backupFile.exists()) {
                backupFile.parentFile?.mkdirs()
                target.copyTo(backupFile, overwrite = false)
            }
            return FileDiffEntry(
                path = relPath,
                status = "modified",
                preview = "Modified $relPath"
            )
        } else {
            taskCpDir.mkdirs()
            val existing = if (markerFile.exists()) markerFile.readLines().toSet() else emptySet()
            if (relPath !in existing) {
                markerFile.appendText("$relPath\n")
            }
            return FileDiffEntry(
                path = relPath,
                status = "created",
                preview = "Created $relPath"
            )
        }
    }

    fun recordAfterWrite(taskId: String, relPath: String) {
        val target = workspaceTools.resolveSafePath(relPath)
        val marker = recordedHash(taskId, relPath)
        marker.parentFile?.mkdirs()
        marker.writeText(if (target.isFile) hash(target) else "DELETED")
    }

    fun buildUnifiedDiffPreview(relPath: String, beforeText: String?, afterText: String): String {
        val beforeLines = beforeText?.lines().orEmpty()
        val afterLines = afterText.lines()
        val header = "--- a/$relPath\n+++ b/$relPath"
        if (beforeText == null) {
            val added = afterLines.take(20).joinToString("\n") { "+ $it" }
            return "$header\n$added"
        }
        val removedSample = beforeLines.take(10).joinToString("\n") { "- $it" }
        val addedSample = afterLines.take(15).joinToString("\n") { "+ $it" }
        return "$header\n$removedSample\n$addedSample"
    }

    fun rollbackTask(taskId: String): List<String> {
        val taskCpDir = File(checkpointsRoot, taskId)
        if (!taskCpDir.exists()) return emptyList()
        val restored = mutableListOf<String>()

        val filesDir = File(taskCpDir, "files")
        if (filesDir.exists()) {
            val prefix = filesDir.canonicalPath + File.separator
            filesDir.walkTopDown().filter { it.isFile }.forEach { backup ->
                val rel = backup.canonicalPath.removePrefix(prefix)
                runCatching {
                    val target = workspaceTools.resolveSafePath(rel)
                    val expected = recordedHash(taskId, rel).takeIf { it.isFile }?.readText()
                    if (expected != null && ((expected == "DELETED" && !target.exists()) ||
                                (target.isFile && hash(target) == expected))) {
                        target.parentFile?.mkdirs()
                        backup.copyTo(target, overwrite = true)
                        restored += "Restored $rel"
                    } else restored += "Conflict: $rel changed; left untouched"
                }
            }
        }

        val markerFile = File(taskCpDir, "created_files.txt")
        if (markerFile.exists()) {
            markerFile.readLines().filter { it.isNotBlank() }.forEach { rel ->
                runCatching {
                    val target = workspaceTools.resolveSafePath(rel)
                    val expected = recordedHash(taskId, rel).takeIf { it.isFile }?.readText()
                    if (expected == "DELETED" && !target.exists()) {
                        restored += "Already removed $rel"
                    } else if (expected != null && target.isFile && hash(target) == expected && target.delete()) {
                        restored += "Removed $rel"
                    } else restored += "Conflict: $rel changed; left untouched"
                }
            }
        }
        return restored
    }

    fun wrapWriteTool(
        taskId: String,
        delegate: AgentTool,
        onDiffRecorded: (FileDiffEntry) -> Unit
    ): AgentTool = object : AgentTool {
        override val name: String = delegate.name
        override val description: String = delegate.description
        override val parametersSchema = delegate.parametersSchema

        override suspend fun execute(args: JsonObject): ToolResult {
            val relPath = args["path"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val target = runCatching { workspaceTools.resolveSafePath(relPath) }.getOrNull()
            val beforeText = if (target != null && target.exists() && target.isFile && target.length() < 64_000) {
                runCatching { target.readText() }.getOrNull()
            } else null

            val entry = checkpointBeforeWrite(taskId, relPath)
            val result = delegate.execute(args)
            if (!result.isError && entry != null) {
                if (target != null) recordAfterWrite(taskId, relPath)
                val afterText = args["content"]?.jsonPrimitive?.contentOrNull.orEmpty()
                onDiffRecorded(
                    entry.copy(preview = buildUnifiedDiffPreview(relPath, beforeText, afterText))
                )
            }
            return result
        }
    }

    companion object {
        val READ_ONLY_TOOLS = setOf(
            "list_files",
            "read_file",
            "search_in_files",
            "workspace_file_read",
            "workspace_file_list",
            "web_search",
            "fetch_url"
        )

        val DELETE_TOOLS = setOf("workspace_file_delete")

        val WRITE_TOOLS = setOf(
            "write_file",
            "workspace_file_write",
            "unzip_archive",
            "create_zip"
        )

        private val SECRET_REGEX = Regex(
            "(nvapi-[A-Za-z0-9_-]{8,}|sk-or-v1-[A-Za-z0-9]{8,}|AIza[A-Za-z0-9_-]{10,}|ghp_[A-Za-z0-9]{10,}|Bearer\\s+[A-Za-z0-9._-]{8,})",
            RegexOption.IGNORE_CASE
        )

        fun scrubSecrets(text: String): String =
            SECRET_REGEX.replace(text, "[REDACTED_SECRET]")
                .take(4000)
    }
}

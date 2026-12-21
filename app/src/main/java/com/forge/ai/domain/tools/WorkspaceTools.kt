package com.forge.ai.domain.tools

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class WorkspacePathEscapeException(message: String) : SecurityException(message)

class WorkspaceTools(
    private val workspaceRoot: File,
    private val repository: com.forge.ai.data.local.WorkspaceRepository? = null
) {
    private val nativeEditor by lazy { NativeEditingEngine(this, File(workspaceRoot.parentFile, "workspace_recovery")) }
    init {
        if (!workspaceRoot.exists()) {
            workspaceRoot.mkdirs()
        }
    }

    fun resolveSafePath(userPath: String): File {
        val cleaned = userPath.trim().replace('\\', '/')
        if (cleaned.contains('\u0000')) {
            throw WorkspacePathEscapeException("Null byte in workspace path")
        }
        val rel = cleaned.trimStart('/')
        val rootCanonical = workspaceRoot.canonicalFile
        val target = if (rel.isEmpty() || rel == ".") {
            rootCanonical
        } else {
            File(rootCanonical, rel).canonicalFile
        }
        val rootPrefix = rootCanonical.path + File.separator
        if (target.path != rootCanonical.path && !target.path.startsWith(rootPrefix)) {
            throw WorkspacePathEscapeException("Path '$userPath' escapes workspace root")
        }
        return target
    }

    fun unzipArchive(zipPath: String, targetDir: String? = null): ToolResult {
        return try {
            var zipFile = resolveSafePath(zipPath)
            if (!zipFile.exists() || !zipFile.isFile) {
                val fallback = resolveSafePath("uploads/${File(zipPath).name}")
                if (fallback.exists() && fallback.isFile) {
                    zipFile = fallback
                } else {
                    return ToolResult("Zip file not found at '$zipPath' or 'uploads/${File(zipPath).name}'.", isError = true)
                }
            }
            val destRoot = if (targetDir.isNullOrBlank()) {
                val baseName = zipFile.nameWithoutExtension.ifBlank { "extracted" }
                resolveSafePath("extracted/$baseName")
            } else {
                resolveSafePath(targetDir)
            }
            destRoot.mkdirs()

            val destCanonical = destRoot.canonicalFile
            val destPrefix = destCanonical.path + File.separator

            var entryCount = 0
            var totalBytes = 0L
            val extractedFiles = mutableListOf<String>()

            ZipInputStream(FileInputStream(zipFile)).use { zis ->
                val buffer = ByteArray(8192)
                while (true) {
                    val entry = zis.nextEntry ?: break
                    entryCount++
                    if (entryCount > MAX_ZIP_ENTRIES) {
                        return ToolResult("Zip aborted: exceeds $MAX_ZIP_ENTRIES entries limit", isError = true)
                    }

                    val entryName = entry.name.replace('\\', '/')
                    if (entryName.contains('\u0000') || entryName.startsWith("/") || entryName.split("/").any { it == ".." }) {
                        throw WorkspacePathEscapeException("Blocked Zip Slip entry: ${entry.name}")
                    }

                    val outFile = File(destCanonical, entryName).canonicalFile
                    if (outFile.path != destCanonical.path && !outFile.path.startsWith(destPrefix)) {
                        throw WorkspacePathEscapeException("Blocked Zip Slip entry: ${entry.name}")
                    }

                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        var entryBytes = 0L
                        if (!outFile.createNewFile()) return ToolResult("Archive conflict at $entryName. Existing file preserved.",true)
                        FileOutputStream(outFile).use { fos ->
                            while (true) {
                                val read = zis.read(buffer)
                                if (read <= 0) break
                                entryBytes += read
                                totalBytes += read
                                if (entryBytes > MAX_ENTRY_BYTES) {
                                    throw IllegalStateException("Entry '${entry.name}' ($entryBytes bytes) exceeds 50 MB per-file limit")
                                }
                                if (totalBytes > MAX_TOTAL_EXTRACTED_BYTES) {
                                    throw IllegalStateException("Total extracted size ($totalBytes bytes) exceeds 200 MB workspace limit")
                                }
                                fos.write(buffer, 0, read)
                            }
                        }
                        extractedFiles.add(outFile.relativeTo(workspaceRoot.canonicalFile).path)
                    }
                    zis.closeEntry()
                }
            }

            val preview = extractedFiles.take(30).joinToString("\n") { "- $it" }
            val extra = if (extractedFiles.size > 30) "\n...and ${extractedFiles.size - 30} more" else ""
            ToolResult("Extracted ${extractedFiles.size} file(s) ($totalBytes bytes):\n$preview$extra")
        } catch (e: WorkspacePathEscapeException) {
            ToolResult("Security blocked: ${e.message}", isError = true)
        } catch (e: Exception) {
            ToolResult("Unzip failed: ${e.message}", isError = true)
        }
    }

    fun listFiles(subPath: String? = null, maxDepth: Int = 3): ToolResult {
        return try {
            val root = resolveSafePath(subPath ?: ".")
            if (!root.exists()) return ToolResult("Directory not found: ${subPath ?: "."}", isError = true)
            val lines = mutableListOf<String>()
            val canonicalRoot = workspaceRoot.canonicalFile

            fun walk(dir: File, depth: Int) {
                if (depth > maxDepth || lines.size >= 200) return
                val children = dir.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name })) ?: return
                for (child in children) {
                    if (lines.size >= 200) break
                    if (java.nio.file.Files.isSymbolicLink(child.toPath()) || child.name.startsWith(".forge-")) continue
                    val rel = child.canonicalFile.relativeTo(canonicalRoot).path
                    if (child.isDirectory) {
                        lines.add("$rel/")
                        walk(child, depth + 1)
                    } else {
                        lines.add("$rel (${child.length()} B)")
                    }
                }
            }

            walk(root, 0)
            if (lines.isEmpty()) ToolResult("Workspace directory is empty.")
            else ToolResult(lines.joinToString("\n"))
        } catch (e: WorkspacePathEscapeException) {
            ToolResult("Security blocked: ${e.message}", isError = true)
        }
    }

    fun readFile(filePath: String, startLine: Int? = null, endLine: Int? = null): ToolResult {
        return try {
            val file = resolveSafePath(filePath)
            if (!file.exists() || !file.isFile) {
                return ToolResult("File not found: $filePath", isError = true)
            }
            if (file.length()>1024*1024) return ToolResult("File exceeds the 1 MiB text limit",true)
            val probe = ByteArray(1024)
            val probeLen = FileInputStream(file).use { it.read(probe) }
            if (probeLen > 0 && probe.take(probeLen).any { it == 0.toByte() }) {
                return ToolResult("Binary file detected ($filePath, ${file.length()} bytes). Use unzip_archive or list_files instead.", isError = true)
            }

            // The revision and displayed lines must describe the same read.
            val snapshot=file.readText(Charsets.UTF_8)
            val allLines = snapshot.reader().readLines()
            val from = ((startLine ?: 1) - 1).coerceIn(0, allLines.size)
            val to = (endLine ?: allLines.size).coerceIn(from, allLines.size)

            val sb = StringBuilder()
            for (idx in from until to) {
                val line = "${idx + 1}: ${allLines[idx]}\n"
                if (sb.length + line.length > 8000) {
                    sb.append("...[truncated at 8000 chars]")
                    break
                }
                sb.append(line)
            }
            ToolResult("Revision: ${NativeEditingEngine.revision(snapshot)}\n" + sb.toString().ifBlank { "(empty file)" })
        } catch (e: WorkspacePathEscapeException) {
            ToolResult("Security blocked: ${e.message}", isError = true)
        } catch (e: Exception) {
            ToolResult("Read failed: ${e.message}", isError = true)
        }
    }

    fun searchInFiles(query: String, subPath: String? = null, fileExt: String? = null): ToolResult {
        if (query.isBlank()) return ToolResult("Query must not be empty", isError = true)
        return try {
            val startDir = resolveSafePath(subPath ?: ".")
            if (!startDir.exists()) return ToolResult("Path not found: ${subPath ?: "."}", isError = true)

            val canonicalRoot = workspaceRoot.canonicalFile
            val matches = mutableListOf<String>()
            val extFilter = fileExt?.trim()?.trimStart('.')?.lowercase()

            startDir.walkTopDown()
                .maxDepth(6)
                .onEnter { !java.nio.file.Files.isSymbolicLink(it.toPath()) && !it.name.startsWith(".forge-") }
                .filter { it.isFile && !java.nio.file.Files.isSymbolicLink(it.toPath()) && !it.name.startsWith(".forge-") && it.length() <= 1024 * 1024 }
                .takeWhile { matches.size<50 }
                .forEach { file ->
                    if (matches.size >= 50) return@forEach
                    if (!extFilter.isNullOrEmpty() && file.extension.lowercase() != extFilter) return@forEach
                    val rel = file.canonicalFile.relativeTo(canonicalRoot).path
                    runCatching {
                        file.useLines(Charsets.UTF_8) { seq ->
                            seq.takeWhile { matches.size<50 }.forEachIndexed { idx, line ->
                                if (matches.size >= 50) return@forEachIndexed
                                if (line.contains(query, ignoreCase = true)) {
                                    matches.add("$rel:${idx + 1}: ${line.trim().take(140)}")
                                }
                            }
                        }
                    }
                }

            if (matches.isEmpty()) ToolResult("No matches found for '$query'.")
            else ToolResult(matches.joinToString("\n"))
        } catch (e: WorkspacePathEscapeException) {
            ToolResult("Security blocked: ${e.message}", isError = true)
        }
    }

    fun writeFile(filePath: String, content: String): ToolResult {
        return try {
            val target = resolveSafePath(filePath)
            target.parentFile?.mkdirs()
            target.writeText(content, Charsets.UTF_8)
            val rel = target.canonicalFile.relativeTo(workspaceRoot.canonicalFile).path
            ToolResult("Wrote '$rel' (${target.length()} bytes).")
        } catch (e: WorkspacePathEscapeException) {
            ToolResult("Security blocked: ${e.message}", isError = true)
        } catch (e: Exception) {
            ToolResult("Write failed: ${e.message}", isError = true)
        }
    }

    fun createZip(sourcePath: String, zipName: String): ToolResult {
        return try {
            val src = resolveSafePath(sourcePath)
            if (!src.exists()) return ToolResult("Source path not found: $sourcePath", isError = true)
            val cleanZipName = if (zipName.endsWith(".zip", true)) zipName else "$zipName.zip"
            val destZip = resolveSafePath("exports/${File(cleanZipName).name}")
            destZip.parentFile?.mkdirs()

            var count = 0
            if (!destZip.createNewFile()) return ToolResult("Archive already exists. Choose another name.",true)
            ZipOutputStream(FileOutputStream(destZip)).use { zos ->
                val base = if (src.isDirectory) src.canonicalFile else src.parentFile!!.canonicalFile
                src.walkTopDown().onEnter { !java.nio.file.Files.isSymbolicLink(it.toPath()) }
                    .filter { it.isFile && !java.nio.file.Files.isSymbolicLink(it.toPath()) && it.canonicalPath != destZip.canonicalPath }.forEach { f ->
                    val entryName = f.canonicalFile.relativeTo(base).path.replace('\\', '/')
                    zos.putNextEntry(ZipEntry(entryName))
                    FileInputStream(f).use { it.copyTo(zos) }
                    zos.closeEntry()
                    count++
                }
            }
            val rel = destZip.canonicalFile.relativeTo(workspaceRoot.canonicalFile).path
            ToolResult("Created '$rel' with $count file(s) (${destZip.length()} bytes).")
        } catch (e: WorkspacePathEscapeException) {
            ToolResult("Security blocked: ${e.message}", isError = true)
        } catch (e: Exception) {
            ToolResult("Create zip failed: ${e.message}", isError = true)
        }
    }

    fun asAgentTools(): List<AgentTool> = listOf(
        UnzipTool(),
        ListFilesTool(),
        ReadFileTool(),
        SearchFilesTool(),
        WriteFileTool(),
        CreateZipTool()
    ) + developmentTools()

    private inner class UnzipTool : AgentTool {
        override val name = "unzip_archive"
        override val description = "Extract a .zip archive inside the local Forge workspace (Zip Slip safe)."
        override val parametersSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("zip_path") { put("type", "string"); put("description", "Relative path to .zip, e.g. uploads/app.zip") }
                putJsonObject("target_dir") { put("type", "string"); put("description", "Optional target directory inside workspace") }
            }
            put("required", buildJsonArray { add(JsonPrimitive("zip_path")) })
        }
        override suspend fun execute(args: JsonObject): ToolResult =
            unzipArchive(
                args["zip_path"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                args["target_dir"]?.jsonPrimitive?.contentOrNull
            )
    }

    private inner class ListFilesTool : AgentTool {
        override val name = "list_files"
        override val description = "List files and directories inside the local Forge workspace."
        override val parametersSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("path") { put("type", "string"); put("description", "Optional relative directory") }
                putJsonObject("max_depth") { put("type", "integer"); put("description", "Max depth (default 3)") }
            }
        }
        override suspend fun execute(args: JsonObject): ToolResult =
            listFiles(
                args["path"]?.jsonPrimitive?.contentOrNull,
                args["max_depth"]?.jsonPrimitive?.intOrNull ?: 3
            )
    }

    private inner class ReadFileTool : AgentTool {
        override val name = "read_file"
        override val description = "Read UTF-8 text file with line numbers from the local Forge workspace."
        override val parametersSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("path") { put("type", "string"); put("description", "Relative file path") }
                putJsonObject("start_line") { put("type", "integer") }
                putJsonObject("end_line") { put("type", "integer") }
            }
            put("required", buildJsonArray { add(JsonPrimitive("path")) })
        }
        override suspend fun execute(args: JsonObject): ToolResult =
            readFile(
                args["path"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                args["start_line"]?.jsonPrimitive?.intOrNull,
                args["end_line"]?.jsonPrimitive?.intOrNull
            )
    }

    private inner class SearchFilesTool : AgentTool {
        override val name = "search_in_files"
        override val description = "Case-insensitive text search across workspace files returning file:line: snippet."
        override val parametersSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("query") { put("type", "string") }
                putJsonObject("path") { put("type", "string") }
                putJsonObject("file_ext") { put("type", "string") }
            }
            put("required", buildJsonArray { add(JsonPrimitive("query")) })
        }
        override suspend fun execute(args: JsonObject): ToolResult =
            searchInFiles(
                args["query"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                args["path"]?.jsonPrimitive?.contentOrNull,
                args["file_ext"]?.jsonPrimitive?.contentOrNull
            )
    }

    private inner class WriteFileTool : AgentTool {
        override val name = "write_file"
        override val description = "Create or overwrite a file inside the local Forge workspace."
        override val parametersSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("path") { put("type", "string") }
                putJsonObject("content") { put("type", "string") }
                putJsonObject("expected_revision") { put("type", "string"); put("description", "Revision from read_file; required when replacing an existing file") }
            }
            put("required", buildJsonArray { add(JsonPrimitive("path")); add(JsonPrimitive("content")) })
        }
        override suspend fun execute(args: JsonObject): ToolResult {
            val path = args["path"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val target = resolveSafePath(path)
            val expected = args["expected_revision"]?.jsonPrimitive?.contentOrNull
            if (target.length()>1024*1024) return ToolResult("File exceeds editor limit",true)
            if (repository==null && target.exists() && (expected.isNullOrBlank() || expected != NativeEditingEngine.revision(target.readText())))
                return ToolResult("Existing file requires its current revision from read_file; no overwrite occurred", true)
            return repository?.writeFile(path, args["content"]?.jsonPrimitive?.contentOrNull ?: "",expected.orEmpty())?.fold(
                onSuccess = { ToolResult("Wrote '${it.name}' (${it.sizeBytes} bytes).") },
                onFailure = { ToolResult("Write failed: ${it.message}", true) }
            ) ?: writeFile(path, args["content"]?.jsonPrimitive?.contentOrNull ?: "")
        }
    }

    private inner class CreateZipTool : AgentTool {
        override val name = "create_zip"
        override val description = "Create a .zip archive from a file or folder inside the local Forge workspace."
        override val parametersSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("source_path") { put("type", "string") }
                putJsonObject("zip_name") { put("type", "string") }
            }
            put("required", buildJsonArray { add(JsonPrimitive("source_path")); add(JsonPrimitive("zip_name")) })
        }
        override suspend fun execute(args: JsonObject): ToolResult =
            createZip(
                args["source_path"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                args["zip_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
            )
    }

    private fun developmentTools(): List<AgentTool> {
        fun stringArg(args: JsonObject, key: String) = args[key]?.jsonPrimitive?.contentOrNull.orEmpty()
        fun tool(toolName: String, toolDescription: String, required: List<String>, optional: List<String> = emptyList(), action: suspend (JsonObject) -> ToolResult): AgentTool = object : AgentTool {
            override val name = toolName
            override val description = toolDescription
            override val parametersSchema = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") { (required + optional).forEach { key -> putJsonObject(key) { put("type", "string") } } }
                put("required", buildJsonArray { required.forEach { add(JsonPrimitive(it)) } })
            }
            override suspend fun execute(args: JsonObject) = try { action(args) } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                ToolResult("$toolName failed: ${error.message}", true)
            }
        }
        return listOf(
            tool("create_project", "Create a named project folder in the Forge workspace.", listOf("name")) { args ->
                val ok = repository?.createProject(stringArg(args, "name")) == true
                ToolResult(if (ok) "Project created" else "Project could not be created", !ok)
            },
            tool("create_directory", "Create a directory in the shared workspace.", listOf("path")) { args ->
                val ok = repository?.createDirectory(stringArg(args, "path")) == true
                ToolResult(if (ok) "Directory created" else "Directory could not be created", !ok)
            },
            tool("rename_file", "Rename a workspace file without overwriting an existing destination.", listOf("from", "to")) { args ->
                val ok = repository?.renameFile(stringArg(args, "from"), stringArg(args, "to")) == true
                ToolResult(if (ok) "File renamed" else "Rename rejected", !ok)
            },
            tool("delete_file", "Delete one workspace file after user confirmation.", listOf("path")) { args ->
                val ok = repository?.deleteFile(stringArg(args, "path")) == true
                ToolResult(if (ok) "File deleted" else "Delete rejected", !ok)
            },
            tool("search_code", "Search relevant source files and return matching paths and lines.", listOf("query"), listOf("path", "file_ext")) { args ->
                searchInFiles(stringArg(args, "query"), stringArg(args, "path").ifBlank { null }, stringArg(args, "file_ext").ifBlank { null })
            },
            tool("get_project_structure", "Inspect a bounded project directory tree.", listOf("path")) { args ->
                listFiles(stringArg(args, "path"), 4)
            },
            tool("inspect_dependencies", "Read existing project dependency manifests only.", listOf("path")) { args ->
                val root = stringArg(args, "path").trimEnd('/')
                val manifests = listOf("package.json", "build.gradle.kts", "build.gradle", "settings.gradle.kts", "Cargo.toml", "go.mod", "pyproject.toml", "requirements.txt")
                val found = manifests.mapNotNull { manifest ->
                    val path = if (root.isBlank()) manifest else "$root/$manifest"
                    resolveSafePath(path).takeIf { it.isFile }?.let { "$path\n${it.readText().take(5000)}" }
                }
                ToolResult(found.joinToString("\n\n").ifBlank { "No supported dependency manifest found" }.take(12000))
            },
            tool("apply_patch", "Apply a unified diff to one file; requires its current SHA-256 revision.", listOf("path", "patch", "expected_revision")) { args ->
                val path = stringArg(args, "path")
                val change = nativeEditor.patch(path, stringArg(args, "patch"), stringArg(args, "expected_revision"))
                repository?.writeFile(path, change.after.orEmpty(),stringArg(args,"expected_revision"))?.fold(
                    onSuccess = { ToolResult("Patch applied to $path\n${change.diff}") },
                    onFailure = { ToolResult("Patch failed: ${it.message}", true) }
                ) ?: ToolResult("Shared repository unavailable", true)
            },
            tool("get_file_diff", "Compare a saved version with the current file; use version 'latest' for the most recent saved version.", listOf("path"), listOf("version")) { args ->
                val path = stringArg(args, "path")
                val repo = repository ?: return@tool ToolResult("Shared repository unavailable", true)
                val version = stringArg(args, "version").takeUnless { it.isBlank() || it == "latest" } ?: repo.fileVersions(path).firstOrNull().orEmpty()
                val old = repo.readVersion(path, version)
                    ?: return@tool ToolResult("Saved version not found", true)
                val now = repo.readFile(path).getOrElse { return@tool ToolResult("File not found", true) }
                ToolResult(NativeFileChange(path = path, before = FileSnapshot(path, old, NativeEditingEngine.revision(old), true), after = now).diff.take(12000))
            },
            tool("restore_file_version", "Restore a saved version after approval using current read_file revision.", listOf("path", "version","expected_revision")) { args ->
                val ok = repository?.restoreVersion(stringArg(args, "path"), stringArg(args, "version"),stringArg(args,"expected_revision")) == true
                ToolResult(if (ok) "Version restored" else "Restore rejected", !ok)
            }
        )
    }

    companion object {
        private const val MAX_ZIP_ENTRIES = 10_000
        private const val MAX_ENTRY_BYTES = 50L * 1024L * 1024L
        private const val MAX_TOTAL_EXTRACTED_BYTES = 200L * 1024L * 1024L
    }
}

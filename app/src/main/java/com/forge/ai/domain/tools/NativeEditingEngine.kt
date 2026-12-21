package com.forge.ai.domain.tools

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class FileSnapshot(val path: String, val text: String, val revision: String, val exists: Boolean)
data class NativeFileChange(
    val id: String = UUID.randomUUID().toString(), val path: String,
    val before: FileSnapshot, val after: String?, val destination: String? = null
) {
    val diff: String get() {
        val old = before.text.lines(); val new = after.orEmpty().lines()
        var prefix = 0
        while (prefix < minOf(old.size, new.size) && old[prefix] == new[prefix]) prefix++
        var suffix = 0
        while (suffix < minOf(old.size, new.size) - prefix && old[old.lastIndex - suffix] == new[new.lastIndex - suffix]) suffix++
        return buildString {
            appendLine("--- $path"); appendLine("+++ ${destination ?: path}")
            appendLine("@@ -${prefix + 1},${old.size - prefix - suffix} +${prefix + 1},${new.size - prefix - suffix} @@")
            old.subList(prefix, old.size - suffix).forEach { appendLine("-$it") }
            new.subList(prefix, new.size - suffix).forEach { appendLine("+$it") }
        }
    }
}
data class FileEditActivity(val path: String, val status: String, val diff: String = "")

/** Uses the existing workspace resolver. Every mutation is checked, journalled and verified. */
class NativeEditingEngine(private val workspace: WorkspaceTools, private val recoveryRoot: File) {
    private val lock = Any()
    private val reviewLock = Mutex()
    val pending = MutableStateFlow<NativeFileChange?>(null)
    val activity = MutableStateFlow<List<FileEditActivity>>(emptyList())
    private var answer: CompletableDeferred<Boolean>? = null
    private fun event(path: String, status: String, diff: String = "") {
        activity.value = (activity.value + FileEditActivity(path, status, diff)).takeLast(80)
    }
    fun snapshot(path: String): FileSnapshot = synchronized(lock) {
        val file = workspace.resolveSafePath(path)
        require(!file.isDirectory) { "Choose a file, not a directory" }
        require(file.length() <= 1024 * 1024) { "File exceeds 1 MiB editor limit" }
        val text = if (file.exists()) file.readText() else ""
        require(!text.contains('\u0000')) { "Binary files cannot be edited" }
        event(path, "Reading file")
        FileSnapshot(path, text, revision(text, file.exists()), file.exists())
    }
    fun propose(path: String, content: String?, expectedRevision: String?, createOnly: Boolean = false, destination: String? = null): NativeFileChange = synchronized(lock) {
        val before = snapshot(path)
        require(!createOnly || !before.exists) { "File already exists" }
        require(!before.exists || expectedRevision == before.revision) { "Conflict: read the current revision before editing" }
        require(content == null || content.toByteArray().size <= 1024 * 1024) { "Content exceeds 1 MiB" }
        destination?.let { require(!workspace.resolveSafePath(it).exists()) { "Rename destination exists" } }
        event(path, "Editing file")
        NativeFileChange(path = path, before = before, after = content, destination = destination)
    }
    fun edit(path: String, old: String, replacement: String, expectedRevision: String): NativeFileChange {
        require(old.isNotEmpty()) { "Target text must not be empty" }
        val source = snapshot(path)
        require(source.text.indexOf(old) >= 0 && source.text.indexOf(old) == source.text.lastIndexOf(old)) { "Target must match exactly once" }
        return propose(path, source.text.replaceRange(source.text.indexOf(old), source.text.indexOf(old) + old.length, replacement), expectedRevision)
    }
    fun patch(path: String, patch: String, expectedRevision: String): NativeFileChange {
        val source = snapshot(path)
        return propose(path, patchedText(source.text, patch), expectedRevision)
    }

    suspend fun review(change: NativeFileChange): ToolResult = reviewLock.withLock {
        val deferred = CompletableDeferred<Boolean>(); answer = deferred; pending.value = change
        try {
            if (!deferred.await()) ToolResult("Change rejected: ${change.path}; file unchanged", true)
            else runCatching { commit(change); ToolResult("File updated: ${change.destination ?: change.path}\nChanges verified by rereading content\n${change.diff}") }
                .getOrElse { ToolResult("Edit failed: ${it.message}", true) }
        } finally { pending.value = null; answer = null }
    }
    fun resolveReview(accept: Boolean) { answer?.complete(accept) }
    fun commit(change: NativeFileChange): FileSnapshot = synchronized(lock) {
        require(snapshot(change.path).revision == change.before.revision) { "Conflict: file changed while review was open" }
        val target = workspace.resolveSafePath(change.path)
        val destination = change.destination?.let(workspace::resolveSafePath)
        require(destination == null || !destination.exists()) { "Destination already exists" }
        recoveryRoot.mkdirs()
        val journal = File(recoveryRoot, change.id).apply { mkdirs() }
        File(journal, "path").writeText(change.path)
        File(journal, "existed").writeText(change.before.exists.toString())
        File(journal, "before").writeText(change.before.text)
        File(journal, "after").writeText(change.after.orEmpty())
        File(journal, "destination").writeText(change.destination.orEmpty())
        event(change.path, "Applying patch", change.diff)
        when {
            destination != null -> { destination.parentFile?.mkdirs(); Files.move(target.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE) }
            change.after == null -> { require(target.isFile && target.delete()) { "Deletion failed" } }
            else -> atomicWrite(target, change.after)
        }
        val result = snapshot(change.destination ?: change.path)
        require(result.text == change.after.orEmpty() && result.exists == (change.after != null)) { "Content verification failed; recovery journal: ${change.id}" }
        File(journal, "committed").writeText("true")
        event(result.path, "File updated", change.diff); event(result.path, "Changes verified", change.diff)
        result
    }
    fun recover(id: String): FileSnapshot = synchronized(lock) {
        require(Regex("[a-f0-9-]{36}").matches(id))
        val journal = File(recoveryRoot, id)
        require(File(journal, "committed").exists()) { "No completed change to recover" }
        val path = File(journal, "path").readText()
        val destination = File(journal, "destination").readText().ifBlank { null }
        val current = snapshot(destination ?: path)
        require(current.text == File(journal, "after").readText()) { "Conflict: changed since edit" }
        val existed = File(journal, "existed").readText().toBoolean()
        if (destination != null) {
            require(!workspace.resolveSafePath(path).exists()) { "Original path now exists" }
            Files.move(workspace.resolveSafePath(destination).toPath(), workspace.resolveSafePath(path).toPath(), StandardCopyOption.ATOMIC_MOVE)
        } else if (existed) atomicWrite(workspace.resolveSafePath(path), File(journal, "before").readText())
        else require(workspace.resolveSafePath(path).delete())
        File(journal, "committed").delete()
        event(path, "Change recovered")
        snapshot(path)
    }
    fun recoveryIds(): List<String> = recoveryRoot.listFiles().orEmpty().filter { File(it, "committed").exists() }.sortedByDescending { it.lastModified() }.map { it.name }
    private fun atomicWrite(target: File, content: String) {
        target.parentFile!!.mkdirs()
        val temporary = File.createTempFile(".forge-save-", ".tmp", target.parentFile)
        try {
            FileOutputStream(temporary).use { it.write(content.toByteArray()); it.fd.sync() }
            Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { temporary.delete() }
    }
    companion object {
        fun revision(text: String, exists: Boolean = true): String = MessageDigest.getInstance("SHA-256").digest((exists.toString() + text).toByteArray()).joinToString("") { "%02x".format(it) }
    }
}


internal fun patchedText(text: String, patch: String): String {
        val original = text.split('\n').toMutableList()
        val output = mutableListOf<String>(); var cursor = 0; var hunks = 0
        val lines = patch.trimEnd('\n').split('\n'); var i = 0
        val header = Regex("@@ -(\\d+)(?:,(\\d+))? \\+(\\d+)(?:,(\\d+))? @@.*")
        while (i < lines.size) {
            val line = lines[i++]
            if (line.startsWith("--- ") || line.startsWith("+++ ")) continue
            val match = header.matchEntire(line) ?: error("Expected a unified diff hunk")
            val start = (match.groupValues[1].toInt() - 1).coerceAtLeast(0)
            require(start >= cursor && start <= original.size) { "Invalid or overlapping hunk" }
            output += original.subList(cursor, start); cursor = start
            val oldCount = match.groupValues[2].ifEmpty { "1" }.toInt()
            val newCount = match.groupValues[4].ifEmpty { "1" }.toInt()
            var removed = 0; var added = 0
            while (i < lines.size && !lines[i].startsWith("@@ ")) {
                val item = lines[i++]
                require(item.isNotEmpty()) { "Diff lines need a prefix" }
                when (item[0]) {
                    ' ', '-' -> {
                        require(cursor < original.size && original[cursor] == item.drop(1)) { "Patch context conflict at line ${cursor + 1}" }
                        cursor++; removed++
                        if (item[0] == ' ') { output += item.drop(1); added++ }
                    }
                    '+' -> { output += item.drop(1); added++ }
                    else -> error("Unsupported patch line")
                }
            }
            require(removed == oldCount && added == newCount) { "Hunk line counts do not match" }
            hunks++
        }
        require(hunks > 0) { "Patch has no hunks" }
        output += original.subList(cursor, original.size)
        return output.joinToString("\n")
}

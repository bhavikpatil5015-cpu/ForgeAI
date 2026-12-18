package com.forge.ai.platform

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class AttachmentItem(
    val id: String = UUID.randomUUID().toString(),
    val uri: Uri,
    val name: String,
    val sizeBytes: Long,
    val mimeType: String,
    val textSnippet: String? = null,
    val workspaceRelPath: String? = null
) {
    val formattedSize: String
        get() = when {
            sizeBytes < 1024 -> "$sizeBytes B"
            sizeBytes < 1024 * 1024 -> "${sizeBytes / 1024} KB"
            else -> String.format("%.1f MB", sizeBytes / (1024.0 * 1024.0))
        }
}

object AttachmentHelper {

    private const val MAX_READ_BYTES = 120 * 1024 // 120 KB text snippet guardrail

    fun createCameraUri(context: Context): Uri {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        val photo = File(dir, "forge_${System.currentTimeMillis()}.jpg")
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photo)
    }

    suspend fun readAttachment(context: Context, uri: Uri): AttachmentItem = withContext(Dispatchers.IO) {
        var name = uri.lastPathSegment ?: "attachment"
        var size = 0L

        runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (cursor.moveToFirst()) {
                    if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
                    if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
                }
            }
        }

        val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
        val isTextLike = mime.startsWith("text/") ||
            mime.contains("json") ||
            mime.contains("xml") ||
            name.endsWith(".md", true) ||
            name.endsWith(".csv", true) ||
            name.endsWith(".txt", true) ||
            name.endsWith(".py", true) ||
            name.endsWith(".kt", true) ||
            name.endsWith(".js", true) ||
            name.endsWith(".ts", true) ||
            name.endsWith(".gradle", true) ||
            name.endsWith(".html", true) ||
            name.endsWith(".css", true)

        val snippet = if (isTextLike) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val buf = ByteArray(MAX_READ_BYTES)
                    val read = stream.read(buf)
                    if (read > 0) String(buf, 0, read, Charsets.UTF_8) else null
                }
            }.getOrNull()
        } else null

        AttachmentItem(
            uri = uri,
            name = name,
            sizeBytes = size,
            mimeType = mime,
            textSnippet = snippet
        )
    }

    suspend fun copyToWorkspaceUploads(context: Context, uri: Uri, rawName: String): File? = withContext(Dispatchers.IO) {
        val safeName = rawName.replace(Regex("[^a-zA-Z0-9._-]"), "_").trimStart('.')
            .ifBlank { "upload_${System.currentTimeMillis()}" }
        val uploadsDir = File(File(context.filesDir, "workspace"), "uploads").apply { mkdirs() }
        val dest = File(uploadsDir, safeName)
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { output ->
                    val buffer = ByteArray(8192)
                    var total = 0L
                    val maxBytes = 25L * 1024L * 1024L
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        total += read
                        if (total > maxBytes) error("Attachment exceeds 25 MB cap")
                        output.write(buffer, 0, read)
                    }
                }
            } ?: return@runCatching null
            dest
        }.getOrNull()
    }
}

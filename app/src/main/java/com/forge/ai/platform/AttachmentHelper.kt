package com.forge.ai.platform

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

data class AttachmentItem(
    val id: String = UUID.randomUUID().toString(),
    val uri: Uri,
    val name: String,
    val sizeBytes: Long,
    val mimeType: String,
    val textSnippet: String? = null,
    val workspaceRelPath: String? = null,
    val taskFile: File? = null,
    val imageDataUri: String? = null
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

        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull() ?: "application/octet-stream"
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

        val imageDataUri = if (mime.startsWith("image/")) {
            encodeImageToDataUri(context, uri)
        } else null

        AttachmentItem(
            uri = uri,
            name = name,
            sizeBytes = size,
            mimeType = mime,
            textSnippet = snippet,
            imageDataUri = imageDataUri
        )
    }

    suspend fun encodeImageToDataUri(
        context: Context,
        uri: Uri,
        maxDimPx: Int = 1280,
        quality: Int = 82
    ): String? = withContext(Dispatchers.IO) {
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

            var sampleSize = 1
            while (bounds.outWidth / sampleSize > maxDimPx * 2 ||
                bounds.outHeight / sampleSize > maxDimPx * 2
            ) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return@runCatching null

            val maxSide = maxOf(decoded.width, decoded.height)
            val scaled = if (maxSide > maxDimPx) {
                val scale = maxDimPx.toFloat() / maxSide.toFloat()
                val w = (decoded.width * scale).toInt().coerceAtLeast(1)
                val h = (decoded.height * scale).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(decoded, w, h, true).also {
                    if (it != decoded) decoded.recycle()
                }
            } else {
                decoded
            }

            val baos = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(40, 95), baos)
            scaled.recycle()
            val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
            "data:image/jpeg;base64,$b64"
        }.getOrNull()
    }

    suspend fun copyToWorkspaceUploads(context: Context, uri: Uri, rawName: String, task:Boolean=false): File? = withContext(Dispatchers.IO) {
        val safeName = rawName.replace(Regex("[^a-zA-Z0-9._-]"), "_").trimStart('.')
            .ifBlank { "upload_${System.currentTimeMillis()}" }
        if(safeName.length>200) return@withContext null
        val parent=if(task) File(context.cacheDir,"task-inputs") else File(context.filesDir,"workspace/uploads")
        val uploadsDir=File(parent,UUID.randomUUID().toString())
        if (!uploadsDir.mkdirs()) return@withContext null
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
        }.getOrNull().also { if(it==null) uploadsDir.deleteRecursively() }
    }
}

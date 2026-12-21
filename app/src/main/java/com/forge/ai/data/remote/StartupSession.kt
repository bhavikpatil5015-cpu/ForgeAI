package com.forge.ai.data.remote

import android.content.Context
import android.util.Log
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

internal sealed interface StartupSession {
    data object Checking : StartupSession
    data class Authenticated(val owner: String) : StartupSession
    data object Unauthenticated : StartupSession
    data class RecoverableError(val message: String) : StartupSession
}

internal fun sessionRoute(access: CloudAccess, id: String?, recovery: String?): StartupSession = when {
    access.offlineVerified && id != null && access.owner == id && recovery != id -> StartupSession.Authenticated(id)
    access.message != null -> StartupSession.RecoverableError(access.message)
    id == null || id == recovery -> StartupSession.Unauthenticated
    access.connected && access.owner == id -> StartupSession.Authenticated(id)
    else -> StartupSession.Checking
}

// One refresh at most, including the case where the refreshed access token is rejected.
internal suspend fun verifySession(
    due: Boolean,
    refresh: suspend () -> Unit,
    verify: suspend () -> ForgeCloudBackend.Result
): ForgeCloudBackend.Result {
    if (due) refresh()
    val first = verify()
    if (first.status != 401 || due) return first
    refresh()
    return verify()
}

internal suspend fun <T: Any> restoreWithin(timeout: Long, action: suspend () -> T): T? =
    try {
        withTimeoutOrNull(timeout) { action() }
    } catch (cancel: CancellationException) {
        currentCoroutineContext().ensureActive()
        null
    }

internal object StartupTrace {
    private const val TAG = "ForgeStartup"
    @Volatile private var phase = "application"
    @Volatile private var recording = false
    private lateinit var report: android.util.AtomicFile
    private val timer by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private val stop = Runnable { recording = false }

    private fun arm() {
        timer.removeCallbacks(stop)
        recording = true
        stage("application")
        timer.postDelayed(stop, 90_000)
    }

    fun pendingReport(): String? = try {
        report.openRead().bufferedReader().use { it.readText() }.takeIf { it.isNotBlank() }
    } catch (_: java.io.FileNotFoundException) {
        null
    } catch (_: java.io.IOException) {
        "Startup report could not be read."
    }

    fun retry(): Boolean {
        report.delete()
        if (pendingReport() != null) return false
        arm()
        return true
    }

    fun stage(name: String) {
        if (!recording) return
        phase = name
        Log.i(TAG, name)
    }

    fun describe(error: Throwable): String = buildString {
        val seen = mutableSetOf<Throwable>()
        var cause: Throwable? = error
        while (cause != null && seen.add(cause)) {
            if (isNotEmpty()) append("Caused by ")
            appendLine(cause.javaClass.name)
            cause.stackTrace.forEach { appendLine("  at $it") }
            cause = cause.cause
        }
    }

    fun failure(error: Throwable) {
        describe(error).lineSequence().forEach { Log.e(TAG, "$phase $it") }
    }

    private fun save(error: Throwable) {
        // Never persist exception messages, intent data, headers, or thread names.
        val bytes = ("$phase\n" + describe(error)).toByteArray()
        val output = report.startWrite()
        try {
            output.write(bytes)
            report.finishWrite(output)
        } catch (failure: Throwable) {
            report.failWrite(output)
            throw failure
        }
    }

    fun install(context: Context) {
        report = android.util.AtomicFile(File(context.noBackupFilesDir, "startup-crash.txt"))
        val previous = Thread.getDefaultUncaughtExceptionHandler() ?: return
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                if (recording) synchronized(this) {
                    if (recording) {
                        recording = false
                        runCatching { save(error) }
                    }
                }
            } finally {
                previous.uncaughtException(thread, error)
            }
        }
        // Preserve a pending report even if the recovery screen itself fails.
        if (pendingReport() == null) arm()
    }
}

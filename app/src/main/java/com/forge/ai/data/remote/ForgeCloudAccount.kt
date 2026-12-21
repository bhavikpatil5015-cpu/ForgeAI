package com.forge.ai.data.remote

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.AtomicFile
import com.forge.ai.data.local.SecureKeyStore
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.CodeVerifierCache
import io.github.jan.supabase.auth.FlowType
import io.github.jan.supabase.auth.SessionManager
import io.github.jan.supabase.auth.SignOutScope
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.user.UserSession
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.logging.LogLevel
import io.github.jan.supabase.postgrest.Postgrest
import io.ktor.client.engine.okhttp.OkHttp
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Duration.Companion.seconds

data class CloudIdentity(val id: String, val email: String)

internal fun decodeSavedSession(json: Json, raw: String?): UserSession? {
    if (raw == null) return null
    return try {
        json.decodeFromString<UserSession>(raw).takeIf {
            !it.user?.id.isNullOrBlank() && it.accessToken.isNotBlank() && it.refreshToken.isNotBlank()
        }
    } catch (_: IllegalArgumentException) {
        // Leave the encrypted original untouched until a successful login replaces it.
        null
    }
}

internal fun invalidRefresh(status: Int, code: String?) = status in 400..403 && code in setOf(
    "refresh_token_not_found", "refresh_token_already_used", "refresh_token_expired",
    "session_not_found", "session_expired", "user_banned", "user_not_found", "invalid_grant"
)

internal class CloudStorage(context: Context) : SessionManager, CodeVerifierCache {
    private val root = File(context.noBackupFilesDir, "forge-supabase").apply { mkdirs() }
    private val keys = SecureKeyStore(alias = "forge_supabase_aes")
    private val lock = Any()
    private val identityState = MutableStateFlow<CloudIdentity?>(null)
    val identity = identityState.asStateFlow()
    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun read(name: String): String? = synchronized(lock) {
        val file = AtomicFile(File(root, name))
        if (!file.baseFile.exists()) return@synchronized null
        val value = keys.decrypt(file.readFully().decodeToString())
        check((name != "recovery" && !name.startsWith("sync-")) || value.isNotBlank()) {
            "Unable to read encrypted account state"
        }
        value.ifBlank { null }
    }

    fun write(name: String, value: String?) = synchronized(lock) {
        val file = AtomicFile(File(root, name))
        if (value == null) {
            file.delete()
        } else {
            val encrypted = keys.encrypt(value).encodeToByteArray()
            val stream = file.startWrite()
            try {
                stream.write(encrypted)
                file.finishWrite(stream)
            } catch (failure: Exception) {
                file.failWrite(stream)
                throw failure
            }
        }
    }

    override suspend fun loadSession(): UserSession? = withContext(Dispatchers.IO) {
        val session = decodeSavedSession(json, read("session"))
        identityState.value = session?.user?.let { CloudIdentity(it.id, it.email.orEmpty()) }
        session
    }

    override suspend fun saveSession(session: UserSession) = withContext(Dispatchers.IO) {
        write("session", json.encodeToString(session))
        identityState.value = session.user?.let { CloudIdentity(it.id, it.email.orEmpty()) }
    }

    override suspend fun deleteSession() = withContext(Dispatchers.IO) {
        write("session", null)
        identityState.value = null
    }

    override suspend fun saveCodeVerifier(codeVerifier: String) = withContext(Dispatchers.IO) { write("verifier", codeVerifier) }
    override suspend fun loadCodeVerifier() = withContext(Dispatchers.IO) { read("verifier") }
    override suspend fun deleteCodeVerifier() = withContext(Dispatchers.IO) { write("verifier", null) }
}

@Serializable
internal data class VerifiedAccount(val owner: String, val checkedAt: Long) {
    fun allows(id: String, now: Long): Boolean = owner == id && now - checkedAt in 0 until OFFLINE_WINDOW

    companion object {
        const val OFFLINE_WINDOW = 7 * 24 * 60 * 60 * 1000L
    }
}

internal data class CloudAccess(val owner: String? = null, val connected: Boolean = false, val message: String? = null,
    val offlineVerified: Boolean = false)

@Serializable
private data class PendingEmail(val email: String, val path: String)

class ForgeCloudAccount(context: Context) {
    internal val storage = CloudStorage(context)
    private val endpoint = "https://lxshjrjetrietruutpam.supabase.co"
    private val publishableKey = "sb_publishable_7Qi0NF4kIDZJ33PVv8MMbw_ousR8IA3"
    internal val client by lazy {
        createSupabaseClient(supabaseUrl = endpoint, supabaseKey = publishableKey) {
            httpEngine = OkHttp.create()
            defaultLogLevel = LogLevel.NONE
            coroutineDispatcher = Dispatchers.IO
            requestTimeout = 20.seconds
            install(Auth) {
                flowType = FlowType.PKCE
                autoLoadFromStorage = false
                alwaysAutoRefresh = false
                enableLifecycleCallbacks = false
                sessionManager = storage
                codeVerifierCache = storage
            }
            install(Postgrest)
        }
    }
    private val auth get() = client.auth
    private val operations = Mutex()
    private val busyState = MutableStateFlow(false)
    private val noticeState = MutableStateFlow<String?>(null)
    private var loaded = false
    private val route = MutableStateFlow<StartupSession>(StartupSession.Checking)
    private val recoveryState = MutableStateFlow<String?>(null)
    val busy = busyState.asStateFlow()
    val notice = noticeState.asStateFlow()
    internal val startup = route.asStateFlow()
    val recovery = recoveryState.asStateFlow()
    val identity = storage.identity
    private val accessState = MutableStateFlow(CloudAccess())
    internal val access = accessState.asStateFlow()
    private val backend by lazy { ForgeCloudBackend() }
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val network = MutableStateFlow(false)
    private var retryUntil = 0L

    internal fun start(scope: CoroutineScope, online: Flow<Boolean>) {
        scope.launch {
            online.collect {
                network.value = it
                wake.trySend(Unit)
            }
        }
        scope.launch(Dispatchers.IO) {
            // Start on the monitor's first actual connectivity snapshot.
            wake.receive()
            while (true) {
                val delay = operations.withLock {
                    val next = try {
                        restoreWithin(40_000) {
                            restoreSession()
                            checkAccess(network.value)
                        }
                    } catch (failure: Exception) {
                        if (failure is CancellationException) throw failure
                        StartupTrace.failure(failure)
                        null
                    }
                    if (next == null) {
                        StartupTrace.stage("session.restore_failed")
                        accessState.value = CloudAccess(message = "Could not restore your session. Retry connection.")
                    }
                    publishRoute()
                    next ?: RETRY_DELAY
                }
                withTimeoutOrNull(delay) { wake.receive() }
            }
        }
    }

    private fun publishRoute() {
        val next = sessionRoute(access.value, identity.value?.id, recovery.value)
        if (next != route.value) StartupTrace.stage("auth." + next.javaClass.simpleName)
        route.value = next
    }

    internal fun clearNotice() { noticeState.value = null }

    internal fun retryConnection() { wake.trySend(Unit) }

    private fun clearVerification() {
        storage.write("verified", null)
        accessState.value = CloudAccess()
    }

    private fun fallback(message: String): Long {
        val id = identity.value?.id
        val grant = runCatching {
            storage.read("verified")?.let { storage.json.decodeFromString<VerifiedAccount>(it) }
        }.getOrNull()
        val now = System.currentTimeMillis()
        if (id != null && recovery.value != id && auth.currentUserOrNull()?.id == id &&
            grant != null && grant.allows(id, now)) {
            accessState.value = CloudAccess(id, message = message, offlineVerified = true)
            return minOf(RETRY_DELAY, VerifiedAccount.OFFLINE_WINDOW - (now - grant.checkedAt))
        }
        accessState.value = CloudAccess(message = message)
        return RETRY_DELAY
    }

    private suspend fun checkAccess(online: Boolean): Long {
        val session = auth.currentSessionOrNull()
        val user = session?.user
        if (user == null || recovery.value == user.id) {
            accessState.value = CloudAccess()
            return RETRY_DELAY
        }
        val owner = user.id
        if (user.emailConfirmedAt == null) {
            clearVerification()
            accessState.value = CloudAccess(message = "Verify your email, then sign in again.")
            return RETRY_DELAY
        }
        if (!online) return fallback("Forge Cloud is offline. Reconnect to verify your account.")
        val remaining = retryUntil - android.os.SystemClock.elapsedRealtime()
        if (remaining > 0) {
            return minOf(remaining, fallback("Forge Cloud is rate-limited. Retrying automatically."))
        }
        try {
            val result = verifySession(
                due = session.expiresAt.toEpochMilliseconds() - System.currentTimeMillis() <= REFRESH_MARGIN,
                refresh = {
                    StartupTrace.stage("session.refresh")
                    auth.refreshCurrentSession()
                },
                verify = {
                    StartupTrace.stage("session.verify")
                    check(auth.currentUserOrNull()?.id == owner && identity.value?.id == owner)
                    backend.verify(checkNotNull(auth.currentAccessTokenOrNull()))
                }
            )
            when (result.status) {
                200 -> {
                    val verified = VerifiedAccount(owner, System.currentTimeMillis())
                    storage.write("verified", storage.json.encodeToString(verified))
                    accessState.value = CloudAccess(owner, connected = true)
                    val expiresAt = checkNotNull(auth.currentSessionOrNull()).expiresAt.toEpochMilliseconds()
                    return (expiresAt - System.currentTimeMillis() - REFRESH_MARGIN)
                        .coerceIn(RETRY_DELAY, VERIFY_INTERVAL)
                }
                401 -> {
                    // A gateway rejection alone does not invalidate a Supabase refresh token.
                    clearVerification()
                    accessState.value = CloudAccess(message = "Forge Cloud rejected this session. Retry or sign in again.")
                    return VERIFY_INTERVAL
                }
                429 -> return rateLimited(result.retryAfterMillis)
                0, 408, in 500..599 -> {
                    val message = if (backend.health().status == 200) "Forge Cloud could not verify your account."
                        else "Forge Cloud is unavailable."
                    return fallback("$message Retrying automatically.")
                }
                else -> {
                    clearVerification()
                    accessState.value = CloudAccess(message = "Forge Cloud could not authorize this account.")
                    return VERIFY_INTERVAL
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: RestException) {
            StartupTrace.failure(failure)
            if (invalidRefresh(failure.statusCode, failure.error)) return expireSession()
            if (failure.statusCode == 429) return rateLimited(0)
            if (failure.statusCode in 400..499 && failure.statusCode != 408) {
                clearVerification()
                accessState.value = CloudAccess(message = "Session refresh failed. Retry or sign in again.")
                return VERIFY_INTERVAL
            }
            return fallback("Could not refresh your session. Retrying automatically.")
        } catch (failure: Exception) {
            StartupTrace.failure(failure)
            return fallback("Could not verify your session. Retrying automatically.")
        }
    }

    private fun rateLimited(requested: Long): Long {
        val now = android.os.SystemClock.elapsedRealtime()
        retryUntil = now + requested.coerceIn(RETRY_DELAY, 24 * 60 * 60_000L)
        return fallback("Forge Cloud is rate-limited. Retrying automatically.")
    }

    private suspend fun expireSession(): Long {
        clearVerification()
        auth.clearSession()
        noticeState.value = "Your session expired. Sign in to continue."
        return RETRY_DELAY
    }

    // Called only under operations, including cold-start email callbacks.
    private suspend fun restoreSession() {
        if (loaded) return
        StartupTrace.stage("session.storage")
        auth.awaitInitialization()
        recoveryState.value = storage.read("recovery")
        auth.loadFromStorage(autoRefresh = false)
        loaded = true
    }

    private val submitting = Mutex()
    private suspend fun submit(error: String, block: suspend () -> String?) {
        if (!submitting.tryLock()) return
        try {
            operation(error, block)
        } finally {
            submitting.unlock()
        }
    }

    internal suspend fun operation(error: String, block: suspend () -> String?) = withContext(Dispatchers.IO) {
        operations.withLock {
            busyState.value = true
            noticeState.value = null
            try {
                checkNotNull(restoreWithin(20_000) { restoreSession() })
                noticeState.value = block()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: RestException) {
                noticeState.value = when {
                    failure.statusCode == 429 -> "Too many requests. Wait before trying again."
                    failure.error == "email_not_confirmed" -> "Open the verification link in your email before signing in."
                    failure.error == "invalid_credentials" -> "Incorrect email or password."
                    failure.error == "email_address_invalid" -> "Enter a valid email address."
                    failure.error == "weak_password" -> "Choose a stronger password."
                    else -> error
                }
            } catch (_: Exception) {
                noticeState.value = error
            } finally {
                publishRoute()
                busyState.value = false
                retryConnection()
            }
        }
    }

    internal suspend fun <T> withAccount(owner: String, block: suspend () -> T): T =
        operations.withLock {
            auth.awaitInitialization()
            check(authenticatedUser() == owner && access.value.owner == owner && access.value.connected)
            val session = checkNotNull(auth.currentSessionOrNull())
            if (session.expiresAt.toEpochMilliseconds() - System.currentTimeMillis() <= REFRESH_MARGIN) {
                retryConnection()
                error("Waiting for session refresh")
            }
            block()
        }

    internal fun authenticatedUser(): String {
        val id = checkNotNull(identity.value?.id)
        check(auth.currentUserOrNull()?.id == id && recoveryState.value != id)
        return id
    }

    suspend fun login(email: String, password: String) = submit(
        "Sign-in failed. Check your connection, credentials, and email confirmation."
    ) {
        if (identity.value != null) return@submit null
        clearVerification()
        auth.signInWith(Email) {
            this.email = email.trim()
            this.password = password
        }
        clearPending()
        setRecovery(null)
        null
    }

    suspend fun requestEmail(email: String, password: String? = null) = submit(
        "Could not request an email. Check your connection and try again."
    ) {
        check(identity.value == null)
        val path = if (password == null) RECOVER else VERIFY
        val address = email.trim()
        storage.deleteCodeVerifier()
        storage.write("pending", storage.json.encodeToString(PendingEmail(address, path)))
        val redirect = "$SCHEME://$HOST$path"
        if (password == null) {
            auth.resetPasswordForEmail(address, redirectUrl = redirect)
            "If the address is registered, you’ll receive a reset link. Open it on this device."
        } else {
            clearVerification()
            auth.signUpWith(Email, redirectUrl = redirect) {
                this.email = address
                this.password = password
            }
            if (identity.value == null) "Check your email and open the verification link on this device." else {
                clearPending()
                null
            }
        }
    }

    suspend fun google(context: Context) = operation("Could not start Google sign-in. Check your connection and browser.") {
        check(identity.value == null)
        val request = okhttp3.Request.Builder().url("$endpoint/auth/v1/settings")
            .header("apikey", publishableKey).build()
        val enabled = googleSettings.newCall(request).execute().use { response ->
            check(response.isSuccessful)
            org.json.JSONObject(response.body.string()).getJSONObject("external").getBoolean("google")
        }
        if (!enabled) return@operation "Google sign-in is unavailable. Continue with email."
        storage.deleteCodeVerifier()
        val url = auth.getOAuthUrl(io.github.jan.supabase.auth.providers.Google, "$SCHEME://$HOST$GOOGLE")
        // Supabase writes the PKCE verifier asynchronously. Wait before leaving the app.
        checkNotNull(withTimeoutOrNull(5000L) {
            while (storage.loadCodeVerifier().isNullOrEmpty()) kotlinx.coroutines.delay(40)
        })
        storage.write("pending", storage.json.encodeToString(PendingEmail("", GOOGLE)))
        withContext(Dispatchers.Main) {
            androidx.browser.customtabs.CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(url))
        }
        null
    }

    private val googleSettings by lazy {
        okhttp3.OkHttpClient.Builder().callTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .followRedirects(false).followSslRedirects(false).build()
    }

    suspend fun completeCallback(intent: Intent) {
        val uri = intent.data ?: return
        if (intent.action != Intent.ACTION_VIEW || !validCallback(uri)) return
        operation(if (uri.path == GOOGLE) "Google sign-in could not be completed. Try again." else "The email link could not be completed. Reopen it online or request a new link.") {
            val pending = storage.read("pending")?.let { storage.json.decodeFromString<PendingEmail>(it) }
            check(identity.value == null && pending?.path == uri.path)
            val code = uri.getQueryParameters("code").singleOrNull()
            require(!code.isNullOrBlank() && code.length <= 512)
            val session = auth.exchangeCodeForSession(code, saveSession = false)
            val user = checkNotNull(session.user)
            if (uri.path == GOOGLE) {
                check(user.emailConfirmedAt != null && !user.email.isNullOrBlank())
            } else check(user.email.equals(pending?.email, ignoreCase = true))
            clearVerification()
            setRecovery(user.id.takeIf { uri.path == RECOVER })
            auth.importSession(session)
            clearPending()
            when (uri.path) { RECOVER -> "Choose a new password." ; VERIFY -> "Email verified." ; else -> null }
        }
    }

    suspend fun changePassword(password: String) = submit("Could not update your password. Check your connection and try again.") {
        val id = checkNotNull(recoveryState.value)
        check(auth.currentUserOrNull()?.id == id)
        val session = checkNotNull(auth.currentSessionOrNull())
        if (session.expiresAt.toEpochMilliseconds() - System.currentTimeMillis() <= REFRESH_MARGIN) {
            auth.refreshCurrentSession()
        }
        auth.updateUser { this.password = password }
        setRecovery(null)
        "Password updated."
    }

    suspend fun logout(online: Boolean) = operation("Could not clear the saved session. Try signing out again.") {
        clearVerification()
        val hasSession = auth.currentSessionOrNull() != null
        storage.deleteSession()
        publishRoute()
        val revoked = try {
            if (online && hasSession) {
                auth.signOut(SignOutScope.LOCAL)
                true
            } else false
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            false
        }
        auth.clearSession()
        clearPending()
        setRecovery(null)
        if (revoked) "Signed out." else "Signed out on this device. Server revocation could not be confirmed."
    }

    private suspend fun clearPending() {
        storage.deleteCodeVerifier()
        storage.write("pending", null)
    }

    private fun setRecovery(userId: String?) {
        storage.write("recovery", userId)
        recoveryState.value = userId
    }

    companion object {
        const val SCHEME = "com.forge.ai.supabase"
        private const val HOST = "auth"
        private const val VERIFY = "/verify"
        private const val GOOGLE = "/google"
        private const val RECOVER = "/recover"
        private const val REFRESH_MARGIN = 60_000L
        private const val RETRY_DELAY = 30_000L
        private const val VERIFY_INTERVAL = 15 * 60_000L
        private fun validCallback(uri: Uri): Boolean =
            uri.scheme == SCHEME && uri.encodedAuthority == HOST && uri.fragment == null &&
                uri.encodedPath in setOf(VERIFY, RECOVER, GOOGLE)
    }
}

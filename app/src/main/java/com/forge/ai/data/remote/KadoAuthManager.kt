package com.forge.ai.data.remote

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.forge.ai.data.local.SecureKeyStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom

class KadoAuthManager(context: Context, internal val client: OkHttpClient = OkHttpClient.Builder().retryOnConnectionFailure(false).followRedirects(false).build()) {
    companion object {
        const val DEFAULT_CLIENT_ID = "app_igWTcpWwtfwJNg9rC_mlwg"
        const val REDIRECT_URI = "com.forge.ai:/oauth/callback"
        private const val TOKEN_URL = "https://api.kado.so/oauth/token"
    }
    private val prefs = context.getSharedPreferences("kado_oauth", Context.MODE_PRIVATE)
    private val store = SecureKeyStore()
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private val _status = MutableStateFlow(when {
        !prefs.contains("refresh") -> "Not connected"
        prefs.getLong("expires", 0) > System.currentTimeMillis() -> "Connected"
        else -> "Restoring session"
    })
    val status = _status.asStateFlow()
    private val _clientId = MutableStateFlow(prefs.getString("client_id", DEFAULT_CLIENT_ID).orEmpty())
    val clientId = _clientId.asStateFlow()

    suspend fun restoreSession() {
        var retry = 2_000L
        while (prefs.contains("refresh")) {
            try {
                accessToken()
                return
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Exception) {
                if (prefs.getLong("expires", 0) <= System.currentTimeMillis() && prefs.contains("refresh")) {
                    _status.value = "Restoring session"
                }
                delay(retry)
                retry = (retry * 2).coerceAtMost(60_000L)
            }
        }
    }

    suspend fun saveClientId(value: String): Boolean = withContext(Dispatchers.IO) { mutex.withLock {
        val next = value.trim()
        if (!KadoOAuthPolicy.validClientId(next)) return@withLock false
        val previous = _clientId.value
        if (next == previous) return@withLock true
        val refresh = secret("refresh")
        check(prefs.edit().clear().putString("client_id", next).commit()) { "Could not save Kado Client ID" }
        _clientId.value = next
        _status.value = "Not connected"
        if (refresh.isNotEmpty()) try {
            execute(client.newCall(Request.Builder().url("https://api.kado.so/oauth/revoke")
                .post(FormBody.Builder().add("token", refresh).add("client_id", previous).build()).build())).close()
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel
        } catch (_: Exception) { /* Local credentials have been cleared. */ }
        true
    } }

    private suspend fun execute(call: Call): Response = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }
            override fun onResponse(call: Call, response: Response) {
                if (continuation.isActive) continuation.resume(response) { _, value, _ -> value.close() }
                else response.close()
            }
        })
    }

    private fun secret(name: String) = store.decrypt(prefs.getString(name, "").orEmpty())
    private fun saveSecret(name: String, value: String) {
        check(prefs.edit().putString(name, store.encrypt(value)).commit()) { "Could not save Kado credential" }
    }
    private fun random(): String = ByteArray(32).also { SecureRandom().nextBytes(it) }
        .let { Base64.encodeToString(it, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING) }

    fun beginLogin(): Uri {
        val verifier = random()
        val state = random()
        saveSecret("verifier", verifier)
        saveSecret("state", state)
        check(prefs.edit().putLong("started", System.currentTimeMillis()).commit())
        val challenge = Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        _status.value = "Waiting for Kado sign-in"
        return Uri.parse("https://kado.so/oauth/authorize").buildUpon()
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("client_id", _clientId.value)
            .appendQueryParameter("redirect_uri", REDIRECT_URI)
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("scope", "llm:inference")
            .appendQueryParameter("state", state).build()
    }

    suspend fun completeCallback(uri: Uri): Boolean = withContext(Dispatchers.IO) { mutex.withLock {
        try {
            val expected = secret("state")
            val verifier = secret("verifier")
            require(verifier.isNotEmpty() && KadoOAuthPolicy.validCallback(
                uri.toString(), expected, prefs.getLong("started", 0), System.currentTimeMillis()))
            val code = uri.getQueryParameter("code")?.takeIf { it.startsWith("kado_ac_") } ?: error("Missing Kado code")
            prefs.edit().remove("state").remove("verifier").remove("started").commit()
            val body = FormBody.Builder().add("grant_type", "authorization_code").add("client_id", _clientId.value)
                .add("code", code).add("redirect_uri", REDIRECT_URI).add("code_verifier", verifier).build()
            exchange(body)
            true
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel
        } catch (_: Exception) {
            _status.value = "Kado connection failed"
            false
        }
    } }

    suspend fun accessToken(rejected: String? = null): String = withContext(Dispatchers.IO) { mutex.withLock {
        val current = secret("access")
        if (current.startsWith("kado_eu_") && current != rejected &&
            System.currentTimeMillis() < prefs.getLong("expires", 0) - 60_000) return@withLock current
        val refresh = secret("refresh").takeIf { it.startsWith("kado_er_") } ?: run {
            if (_status.value != "Waiting for Kado sign-in") {
                _status.value = if (prefs.contains("refresh")) "Kado session expired" else "Not connected"
            }
            return@withLock ""
        }
        try {
            exchange(FormBody.Builder().add("grant_type", "refresh_token")
                .add("client_id", _clientId.value).add("refresh_token", refresh).build(),refresh)
            secret("access")
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel
        } catch (failure: KadoFailure) {
            if (failure.status !in setOf(400, 401, 403)) throw failure
            prefs.edit().remove("access").remove("refresh").remove("expires").commit()
            _status.value = "Kado session expired"
            ""
        }
    } }

    private suspend fun exchange(body: FormBody, previousRefresh:String = "") {
        execute(client.newCall(Request.Builder().url(TOKEN_URL).post(body).build())).use { response ->
            if (!response.isSuccessful) throw KadoFailure(response.code)
            val data = json.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
            val access = data["access_token"]?.jsonPrimitive?.content.orEmpty()
            val refresh = data["refresh_token"]?.jsonPrimitive?.content ?: previousRefresh
            val ttl = data["expires_in"]?.jsonPrimitive?.content?.toLongOrNull() ?: 3600L
            require(access.startsWith("kado_eu_") && refresh.startsWith("kado_er_"))
            check(prefs.edit()
                .putString("access", store.encrypt(access))
                .putString("refresh", store.encrypt(refresh))
                .putLong("expires", System.currentTimeMillis() + ttl * 1000).commit())
            _status.value = "Connected"
        }
    }

    suspend fun disconnect() = withContext(Dispatchers.IO) { mutex.withLock {
        val refresh = secret("refresh")
        prefs.edit().clear().putString("client_id", _clientId.value).commit()
        _status.value = "Not connected"
        if (refresh.isNotEmpty()) try {
            execute(client.newCall(Request.Builder().url("https://api.kado.so/oauth/revoke")
                .post(FormBody.Builder().add("token", refresh).add("client_id", _clientId.value).build()).build()))
                .close()
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel
        } catch (_: Exception) { /* Local credentials are already cleared. */ }
    } }
}

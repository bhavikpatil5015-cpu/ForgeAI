package com.forge.ai.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.forge.ai.domain.model.BrainMode
import com.forge.ai.domain.model.ForgeSettings
import com.forge.ai.domain.model.ReasoningSpeed
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val Context.forgeDataStore: DataStore<Preferences> by preferencesDataStore(name = "forge_settings")

class SettingsRepository(
    private val context: Context,
    private val secureKeyStore: SecureKeyStore = SecureKeyStore()
) {
    private val updateMutex = Mutex()

    private object Keys {
        val CORTEX_MODE = stringPreferencesKey("cortex_mode")
        val CORTEX = booleanPreferencesKey("cortex_enabled")
        val HF_RUNTIME_TOKEN = stringPreferencesKey("hf_runtime_read_token")
        val CDP_ENDPOINT_URL = stringPreferencesKey("cdp_endpoint_url")
        val GOOGLE_MAPS_KEY = stringPreferencesKey("google_maps_key")
        val GOOGLE_CSE_API_KEY = stringPreferencesKey("google_cse_api_key")
        val GOOGLE_CSE_CX = stringPreferencesKey("google_cse_cx")
        val SYSTEM_PROMPT = stringPreferencesKey("system_prompt")
        val TEMPERATURE = floatPreferencesKey("temperature")
        val MAX_AGENT_STEPS = intPreferencesKey("max_agent_steps")
        val BRAIN_MODE = stringPreferencesKey("brain_mode")
        val REASONING_SPEED = stringPreferencesKey("reasoning_speed")
        val LIVE_VOICE = booleanPreferencesKey("live_voice_mode")
        val TOOLS_ACCESS = stringPreferencesKey("tools_access")
        val PERSONAL_MEMORY = booleanPreferencesKey("personal_memory_opt_in")
        val PLAN_FIRST_MODE = booleanPreferencesKey("plan_first_mode")
        val PROFILE_NAME = stringPreferencesKey("profile_name")
        val LANGUAGE = stringPreferencesKey("language")
        val NOTIFICATIONS = booleanPreferencesKey("notifications_enabled")
        val MEMORY_PROJECT_ID = stringPreferencesKey("memory_project_id")
        val CONTEXT_TOKEN_BUDGET = intPreferencesKey("context_token_budget")
    }

    val settingsFlow: Flow<ForgeSettings> = context.forgeDataStore.data.map { prefs ->

        ForgeSettings(
            cdpEndpointUrl = prefs[Keys.CDP_ENDPOINT_URL]?.trim().orEmpty(),
            googleMapsApiKey = readCredential(prefs, Keys.GOOGLE_MAPS_KEY),
            googleCseApiKey = readCredential(prefs, Keys.GOOGLE_CSE_API_KEY),
            googleCseCx = prefs[Keys.GOOGLE_CSE_CX]?.trim().orEmpty(),
            systemPrompt = prefs[Keys.SYSTEM_PROMPT]?.ifBlank { null }
                ?: ForgeSettings.DEFAULT_ASSISTANT_PROMPT,
            temperature = prefs[Keys.TEMPERATURE] ?: 0.4f,
            maxAgentSteps = prefs[Keys.MAX_AGENT_STEPS] ?: 8,
            brainMode = prefs[Keys.BRAIN_MODE]?.let { runCatching { BrainMode.valueOf(it) }.getOrNull() }
                ?: BrainMode.QUICK_ASSISTANT,
            reasoningSpeed = prefs[Keys.REASONING_SPEED]?.let { runCatching { ReasoningSpeed.valueOf(it) }.getOrNull() }
                ?: ReasoningSpeed.SMART,
            liveVoiceMode = prefs[Keys.LIVE_VOICE] ?: false,
            cortexMode = if (prefs[Keys.CORTEX] == false) "OFF" else if (prefs[Keys.CORTEX_MODE]=="ON") "ON" else "AUTO",
            cortexEnabled = prefs[Keys.CORTEX] ?: true,
            toolsAccess = prefs[Keys.TOOLS_ACCESS] ?: "Auto",
            personalMemory = prefs[Keys.PERSONAL_MEMORY] ?: false,
            planFirstMode = prefs[Keys.PLAN_FIRST_MODE] ?: false,
            profileName = prefs[Keys.PROFILE_NAME] ?: "Forge User",
            language = prefs[Keys.LANGUAGE] ?: "English",
            notificationsEnabled = prefs[Keys.NOTIFICATIONS] ?: true,
            memoryProjectId = prefs[Keys.MEMORY_PROJECT_ID] ?: "default",
            contextTokenBudget = prefs[Keys.CONTEXT_TOKEN_BUDGET] ?: 12_000
        )
    }

    private fun readCredential(prefs: Preferences, key: androidx.datastore.preferences.core.Preferences.Key<String>): String {
        val stored = prefs[key]?.trim().orEmpty()
        if (stored.startsWith("enc_v1:")) return secureKeyStore.decrypt(stored)
        return ""
    }

    suspend fun getCurrentSettings(): ForgeSettings = settingsFlow.first()

    suspend fun updateSettings(transform: (ForgeSettings) -> ForgeSettings) = updateMutex.withLock {
        val current = getCurrentSettings()
        val updated = transform(current)
        context.forgeDataStore.edit { prefs ->
            prefs[Keys.CDP_ENDPOINT_URL] = updated.cdpEndpointUrl.trim()
            prefs[Keys.GOOGLE_MAPS_KEY] = secureKeyStore.encrypt(updated.googleMapsApiKey)
            prefs[Keys.GOOGLE_CSE_API_KEY] = secureKeyStore.encrypt(updated.googleCseApiKey.trim())
            prefs[Keys.GOOGLE_CSE_CX] = updated.googleCseCx.trim()
            prefs[Keys.SYSTEM_PROMPT] = updated.systemPrompt.trim()
            prefs[Keys.TEMPERATURE] = updated.temperature.coerceIn(0f, 1.5f)
            prefs[Keys.MAX_AGENT_STEPS] = updated.maxAgentSteps.coerceIn(1, 15)
            prefs[Keys.BRAIN_MODE] = updated.brainMode.name
            prefs[Keys.REASONING_SPEED] = updated.reasoningSpeed.name
            prefs[Keys.LIVE_VOICE] = updated.liveVoiceMode
            prefs[Keys.CORTEX_MODE] = updated.cortexMode
            prefs[Keys.CORTEX] = updated.cortexEnabled
            prefs[Keys.TOOLS_ACCESS] = updated.toolsAccess
            prefs[Keys.PERSONAL_MEMORY] = updated.personalMemory
            prefs[Keys.PLAN_FIRST_MODE] = updated.planFirstMode
            prefs[Keys.PROFILE_NAME] = updated.profileName.trim()
            prefs[Keys.LANGUAGE] = updated.language
            prefs[Keys.NOTIFICATIONS] = updated.notificationsEnabled
            prefs[Keys.MEMORY_PROJECT_ID] = updated.memoryProjectId.take(72)
            prefs[Keys.CONTEXT_TOKEN_BUDGET] = updated.contextTokenBudget.coerceIn(2_000, 64_000)
        }
    }

    /** Moves legacy plaintext values into encrypted preferences and clears unusable ciphertext. */
    suspend fun migrateCredentials() {
        context.forgeDataStore.edit { prefs ->
            listOf("groq_api_key", "groq_reasoning_effort", "openrouter_api_key", "openrouter_base_url", "api_key", "base_url", "primary_provider", "backup_provider", "nvidia_api_key", "nvidia_base_url", "auto_failover_enabled", "failover_api_key", "failover_base_url", "failover_model", "selected_model", "selected_model_override", "agent_backend_url", "shell_bridge_enabled", "shell_bridge_url", "shell_bridge_token").forEach { prefs.asMap().keys.filter { key -> key.name == it }.forEach { key -> prefs.remove(key) } }
            listOf(
                Keys.HF_RUNTIME_TOKEN, Keys.GOOGLE_MAPS_KEY,
                Keys.GOOGLE_CSE_API_KEY
            ).forEach { key ->
                val stored = prefs[key]?.trim().orEmpty()
                if (stored.isNotEmpty() && !stored.startsWith("enc_v1:")) {
                    prefs[key] = secureKeyStore.encryptLegacyValue(stored)
                }
            }
        }
    }

}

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
import com.forge.ai.BuildConfig
import com.forge.ai.domain.model.BrainMode
import com.forge.ai.domain.model.ForgeSettings
import com.forge.ai.domain.model.NvidiaModelCatalog
import com.forge.ai.domain.model.ProviderCatalog
import com.forge.ai.domain.model.ReasoningSpeed
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.forgeDataStore: DataStore<Preferences> by preferencesDataStore(name = "forge_settings")

class SettingsRepository(
    private val context: Context,
    private val secureKeyStore: SecureKeyStore = SecureKeyStore()
) {

    private object Keys {
        val API_KEY = stringPreferencesKey("nvidia_api_key")
        val BASE_URL = stringPreferencesKey("nvidia_base_url")
        val AUTO_FAILOVER = booleanPreferencesKey("auto_failover_enabled")
        val FAILOVER_API_KEY = stringPreferencesKey("failover_api_key")
        val FAILOVER_BASE_URL = stringPreferencesKey("failover_base_url")
        val FAILOVER_MODEL = stringPreferencesKey("failover_model")
        val AGENT_BACKEND_URL = stringPreferencesKey("agent_backend_url")
        val FORGE_IDE_URL = stringPreferencesKey("forge_ide_url")
        val CDP_ENDPOINT_URL = stringPreferencesKey("cdp_endpoint_url")
        val GOOGLE_MAPS_KEY = stringPreferencesKey("google_maps_key")
        val GOOGLE_CSE_API_KEY = stringPreferencesKey("google_cse_api_key")
        val GOOGLE_CSE_CX = stringPreferencesKey("google_cse_cx")
        val SHELL_BRIDGE_ENABLED = booleanPreferencesKey("shell_bridge_enabled")
        val SHELL_BRIDGE_URL = stringPreferencesKey("shell_bridge_url")
        val SHELL_BRIDGE_TOKEN = stringPreferencesKey("shell_bridge_token")
        val SELECTED_MODEL = stringPreferencesKey("selected_model")
        val SELECTED_MODEL_OVERRIDE = stringPreferencesKey("selected_model_override")
        val SYSTEM_PROMPT = stringPreferencesKey("system_prompt")
        val TEMPERATURE = floatPreferencesKey("temperature")
        val MAX_AGENT_STEPS = intPreferencesKey("max_agent_steps")
        val BRAIN_MODE = stringPreferencesKey("brain_mode")
        val REASONING_SPEED = stringPreferencesKey("reasoning_speed")
        val LIVE_VOICE = booleanPreferencesKey("live_voice_mode")
        val TOOLS_ACCESS = stringPreferencesKey("tools_access")
        val PERSONAL_MEMORY = booleanPreferencesKey("personal_memory")
        val PLAN_FIRST_MODE = booleanPreferencesKey("plan_first_mode")
        val PROFILE_NAME = stringPreferencesKey("profile_name")
        val LANGUAGE = stringPreferencesKey("language")
        val NOTIFICATIONS = booleanPreferencesKey("notifications_enabled")
    }

    val settingsFlow: Flow<ForgeSettings> = context.forgeDataStore.data.map { prefs ->
        val rawStoredKey = prefs[Keys.API_KEY]?.trim().orEmpty()
        val storedKey = secureKeyStore.decrypt(rawStoredKey)
        val envKey = BuildConfig.NVIDIA_API_KEY.trim()
        val effectiveKey = storedKey.ifEmpty {
            if (envKey == "nvapi-your-key-here") "" else envKey
        }

        val storedUrl = prefs[Keys.BASE_URL]?.trim().orEmpty()
        val rawUrl = storedUrl.ifEmpty {
            BuildConfig.NVIDIA_BASE_URL.ifBlank { ProviderCatalog.NVIDIA_NIM_BASE_URL }
        }
        val rawModel = prefs[Keys.SELECTED_MODEL]?.trim().orEmpty()
        val (effectiveUrl, migratedPrimaryModel) = com.forge.ai.domain.model.ProviderCatalog.migrateProvider(
            baseUrl = rawUrl,
            model = rawModel,
            isBackup = false
        )
        val effectiveModel = if (migratedPrimaryModel in NvidiaModelCatalog.retiredModels) {
            NvidiaModelCatalog.DEFAULT_MODEL_ID
        } else {
            migratedPrimaryModel
        }

        val rawBackupUrl = prefs[Keys.FAILOVER_BASE_URL]?.trim()?.trimEnd('/').orEmpty()
            .ifBlank {
                if (effectiveUrl == ProviderCatalog.OPENROUTER_BASE_URL) ProviderCatalog.NVIDIA_NIM_BASE_URL
                else ProviderCatalog.OPENROUTER_BASE_URL
            }
        val rawBackupModel = prefs[Keys.FAILOVER_MODEL]?.trim().orEmpty()
        val (effectiveBackupUrl, effectiveBackupModel) = com.forge.ai.domain.model.ProviderCatalog.migrateProvider(
            baseUrl = rawBackupUrl,
            model = rawBackupModel,
            isBackup = true
        )

        ForgeSettings(
            apiKey = effectiveKey,
            baseUrl = effectiveUrl.trimEnd('/'),
            autoFailoverEnabled = prefs[Keys.AUTO_FAILOVER] ?: true,
            failoverApiKey = secureKeyStore.decrypt(prefs[Keys.FAILOVER_API_KEY]?.trim().orEmpty()),
            failoverBaseUrl = effectiveBackupUrl,
            failoverModel = effectiveBackupModel,
            agentBackendUrl = prefs[Keys.AGENT_BACKEND_URL]?.trim()?.trimEnd('/').orEmpty(),
            forgeIdeUrl = prefs[Keys.FORGE_IDE_URL]?.trim()?.trimEnd('/')
                ?.ifBlank { null } ?: "http://127.0.0.1:8787",
            cdpEndpointUrl = prefs[Keys.CDP_ENDPOINT_URL]?.trim().orEmpty(),
            googleMapsApiKey = secureKeyStore.decrypt(prefs[Keys.GOOGLE_MAPS_KEY]?.trim().orEmpty()),
            googleCseApiKey = secureKeyStore.decrypt(prefs[Keys.GOOGLE_CSE_API_KEY]?.trim().orEmpty()),
            googleCseCx = prefs[Keys.GOOGLE_CSE_CX]?.trim().orEmpty(),
            shellBridgeEnabled = prefs[Keys.SHELL_BRIDGE_ENABLED] ?: false,
            shellBridgeUrl = prefs[Keys.SHELL_BRIDGE_URL]?.trim()?.trimEnd('/')
                ?.ifBlank { null } ?: "http://127.0.0.1:8765",
            shellBridgeToken = secureKeyStore.decrypt(prefs[Keys.SHELL_BRIDGE_TOKEN]?.trim().orEmpty()),
            selectedModel = effectiveModel,
            selectedModelOverride = prefs[Keys.SELECTED_MODEL_OVERRIDE]?.trim()?.ifBlank { null },
            systemPrompt = prefs[Keys.SYSTEM_PROMPT]?.ifBlank { null }
                ?: ForgeSettings.DEFAULT_ASSISTANT_PROMPT,
            temperature = prefs[Keys.TEMPERATURE] ?: 0.4f,
            maxAgentSteps = prefs[Keys.MAX_AGENT_STEPS] ?: 8,
            brainMode = prefs[Keys.BRAIN_MODE]?.let { runCatching { BrainMode.valueOf(it) }.getOrNull() }
                ?: BrainMode.QUICK_ASSISTANT,
            reasoningSpeed = prefs[Keys.REASONING_SPEED]?.let { runCatching { ReasoningSpeed.valueOf(it) }.getOrNull() }
                ?: ReasoningSpeed.SMART,
            liveVoiceMode = prefs[Keys.LIVE_VOICE] ?: false,
            toolsAccess = prefs[Keys.TOOLS_ACCESS] ?: "Auto",
            personalMemory = prefs[Keys.PERSONAL_MEMORY] ?: true,
            planFirstMode = prefs[Keys.PLAN_FIRST_MODE] ?: false,
            profileName = prefs[Keys.PROFILE_NAME] ?: "Forge User",
            language = prefs[Keys.LANGUAGE] ?: "English",
            notificationsEnabled = prefs[Keys.NOTIFICATIONS] ?: true
        )
    }

    suspend fun getCurrentSettings(): ForgeSettings = settingsFlow.first()

    suspend fun updateSettings(transform: (ForgeSettings) -> ForgeSettings) {
        val current = getCurrentSettings()
        val updated = transform(current)
        context.forgeDataStore.edit { prefs ->
            prefs[Keys.API_KEY] = secureKeyStore.encrypt(updated.apiKey)
            prefs[Keys.BASE_URL] = updated.baseUrl.trim().trimEnd('/')
            prefs[Keys.AUTO_FAILOVER] = updated.autoFailoverEnabled
            prefs[Keys.FAILOVER_API_KEY] = secureKeyStore.encrypt(updated.failoverApiKey)
            prefs[Keys.FAILOVER_BASE_URL] = updated.failoverBaseUrl.trim().trimEnd('/')
            prefs[Keys.FAILOVER_MODEL] = updated.failoverModel.trim()
            prefs[Keys.AGENT_BACKEND_URL] = updated.agentBackendUrl.trim().trimEnd('/')
            prefs[Keys.FORGE_IDE_URL] = updated.forgeIdeUrl.trim().trimEnd('/')
                .ifBlank { "http://127.0.0.1:8787" }
            prefs[Keys.CDP_ENDPOINT_URL] = updated.cdpEndpointUrl.trim()
            prefs[Keys.GOOGLE_MAPS_KEY] = secureKeyStore.encrypt(updated.googleMapsApiKey)
            prefs[Keys.GOOGLE_CSE_API_KEY] = secureKeyStore.encrypt(updated.googleCseApiKey.trim())
            prefs[Keys.GOOGLE_CSE_CX] = updated.googleCseCx.trim()
            prefs[Keys.SHELL_BRIDGE_ENABLED] = updated.shellBridgeEnabled
            prefs[Keys.SHELL_BRIDGE_URL] = updated.shellBridgeUrl.trim().trimEnd('/')
                .ifBlank { "http://127.0.0.1:8765" }
            prefs[Keys.SHELL_BRIDGE_TOKEN] = secureKeyStore.encrypt(updated.shellBridgeToken)
            prefs[Keys.SELECTED_MODEL] = updated.selectedModel.trim()
            if (updated.selectedModelOverride.isNullOrBlank()) {
                prefs.remove(Keys.SELECTED_MODEL_OVERRIDE)
            } else {
                prefs[Keys.SELECTED_MODEL_OVERRIDE] = updated.selectedModelOverride.trim()
            }
            prefs[Keys.SYSTEM_PROMPT] = updated.systemPrompt.trim()
            prefs[Keys.TEMPERATURE] = updated.temperature.coerceIn(0f, 1.5f)
            prefs[Keys.MAX_AGENT_STEPS] = updated.maxAgentSteps.coerceIn(1, 15)
            prefs[Keys.BRAIN_MODE] = updated.brainMode.name
            prefs[Keys.REASONING_SPEED] = updated.reasoningSpeed.name
            prefs[Keys.LIVE_VOICE] = updated.liveVoiceMode
            prefs[Keys.TOOLS_ACCESS] = updated.toolsAccess
            prefs[Keys.PERSONAL_MEMORY] = updated.personalMemory
            prefs[Keys.PLAN_FIRST_MODE] = updated.planFirstMode
            prefs[Keys.PROFILE_NAME] = updated.profileName.trim()
            prefs[Keys.LANGUAGE] = updated.language
            prefs[Keys.NOTIFICATIONS] = updated.notificationsEnabled
        }
    }

    suspend fun updateSelectedModel(modelId: String) {
        context.forgeDataStore.edit { prefs ->
            prefs[Keys.SELECTED_MODEL] = modelId.trim()
        }
    }

    suspend fun updateModelOverride(modelId: String?) {
        context.forgeDataStore.edit { prefs ->
            if (modelId.isNullOrBlank()) {
                prefs.remove(Keys.SELECTED_MODEL_OVERRIDE)
            } else {
                prefs[Keys.SELECTED_MODEL_OVERRIDE] = modelId.trim()
            }
        }
    }
}

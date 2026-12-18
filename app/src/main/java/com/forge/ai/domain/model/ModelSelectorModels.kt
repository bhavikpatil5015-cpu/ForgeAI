package com.forge.ai.domain.model

enum class ModelPillStatus {
    READY_GREEN,
    AUTO_AMBER,
    NEEDS_KEY_MUTED
}

data class SelectableModelOption(
    val id: String,
    val displayName: String,
    val providerName: String,
    val baseUrl: String,
    val freeTierTag: String,
    val isReady: Boolean,
    val isCustomSaved: Boolean = false
)

data class ResolvedModelTarget(
    val modelId: String,
    val displayName: String,
    val providerName: String,
    val baseUrl: String,
    val apiKey: String,
    val allowFailover: Boolean
)

object ModelSelectorResolver {

    fun buildOptions(
        settings: ForgeSettings,
        liveNimModels: List<NvidiaModelPreset>
    ): List<SelectableModelOption> {
        val primaryUrl = settings.baseUrl.trim().trimEnd('/')
        val backupUrl = settings.failoverBaseUrl.trim().trimEnd('/')
        val primaryHasKey = settings.apiKey.isNotBlank()
        val backupHasKey = settings.autoFailoverEnabled && settings.failoverApiKey.isNotBlank()

        fun isUrlReady(url: String): Boolean {
            val clean = url.trim().trimEnd('/')
            return (clean == primaryUrl && primaryHasKey) || (clean == backupUrl && backupHasKey)
        }

        val seen = linkedSetOf<String>()
        val result = mutableListOf<SelectableModelOption>()

        fun addOption(opt: SelectableModelOption) {
            val key = "${opt.baseUrl.trimEnd('/')}::${opt.id}"
            if (seen.add(key)) {
                result.add(opt)
            }
        }

        // 1. User's saved Primary custom model
        if (settings.selectedModel.isNotBlank()) {
            val matchedPreset = ProviderCatalog.presets.firstOrNull { it.baseUrl == primaryUrl }
            val matchedNim = liveNimModels.firstOrNull { it.id == settings.selectedModel }
            addOption(
                SelectableModelOption(
                    id = settings.selectedModel,
                    displayName = matchedNim?.displayName ?: settings.selectedModel.substringAfterLast('/'),
                    providerName = matchedPreset?.displayName ?: "Primary Provider",
                    baseUrl = primaryUrl,
                    freeTierTag = matchedPreset?.freeTierNote ?: "Configured Primary",
                    isReady = primaryHasKey,
                    isCustomSaved = true
                )
            )
        }

        // 2. User's saved Backup custom model
        if (settings.failoverModel.isNotBlank() && backupUrl.isNotBlank()) {
            val matchedPreset = ProviderCatalog.presets.firstOrNull { it.baseUrl == backupUrl }
            addOption(
                SelectableModelOption(
                    id = settings.failoverModel,
                    displayName = settings.failoverModel.substringAfterLast('/'),
                    providerName = matchedPreset?.displayName ?: "Backup Provider",
                    baseUrl = backupUrl,
                    freeTierTag = matchedPreset?.freeTierNote ?: "Configured Backup",
                    isReady = backupHasKey,
                    isCustomSaved = true
                )
            )
        }

        // 3. ProviderCatalog presets
        ProviderCatalog.presets.forEach { preset ->
            addOption(
                SelectableModelOption(
                    id = preset.defaultModel,
                    displayName = preset.defaultModel.substringAfterLast('/'),
                    providerName = preset.displayName,
                    baseUrl = preset.baseUrl,
                    freeTierTag = preset.freeTierNote,
                    isReady = isUrlReady(preset.baseUrl)
                )
            )
        }

        // 4. NVIDIA NIM catalog / live models
        val nimBase = "https://integrate.api.nvidia.com/v1"
        liveNimModels.forEach { nim ->
            addOption(
                SelectableModelOption(
                    id = nim.id,
                    displayName = nim.displayName,
                    providerName = "NVIDIA NIM",
                    baseUrl = nimBase,
                    freeTierTag = nim.badge,
                    isReady = isUrlReady(nimBase)
                )
            )
        }

        return result
    }

    fun resolveForRequest(
        settings: ForgeSettings,
        overrideModelId: String?,
        options: List<SelectableModelOption>
    ): ResolvedModelTarget {
        val primaryUrl = settings.baseUrl.trim().trimEnd('/')
        val backupUrl = settings.failoverBaseUrl.trim().trimEnd('/')

        if (!overrideModelId.isNullOrBlank()) {
            val chosen = options.firstOrNull { it.id == overrideModelId && it.isReady }
                ?: options.firstOrNull { it.id == overrideModelId }
            if (chosen != null && chosen.isReady) {
                val chosenUrl = chosen.baseUrl.trimEnd('/')
                val key = if (chosenUrl == primaryUrl && settings.apiKey.isNotBlank()) {
                    settings.apiKey
                } else if (chosenUrl == backupUrl && settings.failoverApiKey.isNotBlank()) {
                    settings.failoverApiKey
                } else {
                    settings.apiKey
                }
                return ResolvedModelTarget(
                    modelId = chosen.id,
                    displayName = chosen.displayName,
                    providerName = chosen.providerName,
                    baseUrl = chosenUrl,
                    apiKey = key,
                    allowFailover = chosenUrl == primaryUrl && settings.autoFailoverEnabled
                )
            }
        }

        return ResolvedModelTarget(
            modelId = settings.selectedModel,
            displayName = settings.selectedModel.substringAfterLast('/'),
            providerName = ProviderCatalog.presets.firstOrNull { it.baseUrl == primaryUrl }?.displayName ?: "Primary",
            baseUrl = primaryUrl,
            apiKey = settings.apiKey,
            allowFailover = settings.autoFailoverEnabled
        )
    }

    fun resolvePillState(
        settings: ForgeSettings,
        overrideModelId: String?,
        options: List<SelectableModelOption>
    ): Pair<String, ModelPillStatus> {
        val hasAnyKey = settings.apiKey.isNotBlank() ||
            (settings.autoFailoverEnabled && settings.failoverApiKey.isNotBlank())

        if (!hasAnyKey) {
            return "Add API Key" to ModelPillStatus.NEEDS_KEY_MUTED
        }

        if (overrideModelId.isNullOrBlank()) {
            return if (settings.autoFailoverEnabled) {
                "Auto (Failover)" to ModelPillStatus.AUTO_AMBER
            } else {
                val shortName = options.firstOrNull { it.id == settings.selectedModel }?.displayName
                    ?: settings.selectedModel.substringAfterLast('/')
                shortName to ModelPillStatus.READY_GREEN
            }
        }

        val chosen = options.firstOrNull { it.id == overrideModelId }
        return if (chosen != null && chosen.isReady) {
            chosen.displayName to ModelPillStatus.READY_GREEN
        } else {
            "Auto (Failover)" to ModelPillStatus.AUTO_AMBER
        }
    }
}

package com.forge.ai

import com.forge.ai.data.remote.NvidiaNimClient
import com.forge.ai.domain.model.ForgeSettings
import com.forge.ai.domain.model.ModelPillStatus
import com.forge.ai.domain.model.ModelSelectorResolver
import com.forge.ai.domain.model.NvidiaModelCatalog
import com.forge.ai.domain.model.ProviderCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelSelectorTest {

    @Test
    fun `ProviderCatalog contains only OpenRouter Free and NVIDIA NIM`() {
        assertEquals(2, ProviderCatalog.presets.size)
        assertEquals(listOf("openrouter", "nvidia_nim"), ProviderCatalog.presets.map { it.id })
        assertEquals("openrouter/free", ProviderCatalog.presets.first { it.id == "openrouter" }.defaultModel)
    }

    @Test
    fun `ProviderCatalog migrateProvider migrates removed providers cleanly`() {
        val (primaryUrl, primaryModel) = ProviderCatalog.migrateProvider(
            baseUrl = "https://api.groq.com/openai/v1",
            model = "llama-3.3-70b-versatile",
            isBackup = false
        )
        assertEquals(ProviderCatalog.OPENROUTER_BASE_URL, primaryUrl)
        assertEquals("openrouter/free", primaryModel)

        val (backupUrl, backupModel) = ProviderCatalog.migrateProvider(
            baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
            model = "gemini-2.5-flash",
            isBackup = true
        )
        assertEquals(ProviderCatalog.NVIDIA_NIM_BASE_URL, backupUrl)
        assertEquals("moonshotai/kimi-k3.1-pro", backupModel)
    }

    @Test
    fun `buildOptions marks only keyed providers as Ready`() {
        val settings = ForgeSettings(
            apiKey = "nvapi-test",
            baseUrl = ProviderCatalog.NVIDIA_NIM_BASE_URL,
            autoFailoverEnabled = true,
            failoverApiKey = "",
            failoverBaseUrl = ProviderCatalog.OPENROUTER_BASE_URL,
            failoverModel = "openrouter/free"
        )
        val options = ModelSelectorResolver.buildOptions(settings, NvidiaModelCatalog.presets)

        val nimOpt = options.first { it.baseUrl == ProviderCatalog.NVIDIA_NIM_BASE_URL }
        assertTrue(nimOpt.isReady)

        val orOpt = options.first { it.baseUrl == ProviderCatalog.OPENROUTER_BASE_URL }
        assertFalse(orOpt.isReady)
    }

    @Test
    fun `resolveForRequest handles Auto vs specific Backup model override`() {
        val settings = ForgeSettings(
            apiKey = "nvapi-primary",
            baseUrl = ProviderCatalog.NVIDIA_NIM_BASE_URL,
            selectedModel = "moonshotai/kimi-k3.1-pro",
            autoFailoverEnabled = true,
            failoverApiKey = "sk-or-backup",
            failoverBaseUrl = ProviderCatalog.OPENROUTER_BASE_URL,
            failoverModel = "openrouter/free"
        )
        val options = ModelSelectorResolver.buildOptions(settings, NvidiaModelCatalog.presets)

        val autoTarget = ModelSelectorResolver.resolveForRequest(settings, null, options)
        assertEquals("moonshotai/kimi-k3.1-pro", autoTarget.modelId)
        assertEquals("nvapi-primary", autoTarget.apiKey)
        assertTrue(autoTarget.allowFailover)

        val backupTarget = ModelSelectorResolver.resolveForRequest(settings, "openrouter/free", options)
        assertEquals("openrouter/free", backupTarget.modelId)
        assertEquals(ProviderCatalog.OPENROUTER_BASE_URL, backupTarget.baseUrl)
        assertEquals("sk-or-backup", backupTarget.apiKey)
        assertFalse(backupTarget.allowFailover)
    }

    @Test
    fun `resolveForRequest ignores unkeyed model override and resolvePillState reflects key status`() {
        val noKeySettings = ForgeSettings(apiKey = "", failoverApiKey = "")
        val noKeyOptions = ModelSelectorResolver.buildOptions(noKeySettings, NvidiaModelCatalog.presets)
        val (noKeyLabel, noKeyStatus) = ModelSelectorResolver.resolvePillState(noKeySettings, null, noKeyOptions)
        assertEquals("Add API Key", noKeyLabel)
        assertEquals(ModelPillStatus.NEEDS_KEY_MUTED, noKeyStatus)

        val keyedSettings = ForgeSettings(
            apiKey = "nvapi-primary",
            baseUrl = ProviderCatalog.NVIDIA_NIM_BASE_URL,
            selectedModel = "moonshotai/kimi-k3.1-pro",
            autoFailoverEnabled = true
        )
        val keyedOptions = ModelSelectorResolver.buildOptions(keyedSettings, NvidiaModelCatalog.presets)

        val fallback = ModelSelectorResolver.resolveForRequest(keyedSettings, "openrouter/free", keyedOptions)
        assertEquals("moonshotai/kimi-k3.1-pro", fallback.modelId)

        val (autoLabel, autoStatus) = ModelSelectorResolver.resolvePillState(keyedSettings, null, keyedOptions)
        assertEquals("Auto (Failover)", autoLabel)
        assertEquals(ModelPillStatus.AUTO_AMBER, autoStatus)
    }

    @Test
    fun `OpenRouter 429 test connection shows actionable hint`() {
        val client = NvidiaNimClient()
        val res = client.parseConnectionResponse(
            statusCode = 429,
            rawBody = "",
            latencyMs = 450L,
            baseUrl = ProviderCatalog.OPENROUTER_BASE_URL,
            model = "z-ai/glm-5.3:free"
        )
        assertFalse(res.isSuccess)
        assertTrue(res.label.contains("try openrouter/free or rely on NVIDIA NIM backup"))
    }
}

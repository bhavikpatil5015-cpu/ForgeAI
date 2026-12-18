package com.forge.ai.data.local

import android.content.Context
import com.forge.ai.domain.model.McpApprovalMode
import com.forge.ai.domain.model.McpServerConfig
import com.forge.ai.domain.tools.WebBrowserHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class McpServersRepository(
    context: Context,
    private val secureKeyStore: SecureKeyStore = SecureKeyStore()
) {
    private val file = File(context.filesDir, "forge_mcp_servers.json")
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = false
        encodeDefaults = true
    }

    private val _servers = MutableStateFlow<List<McpServerConfig>>(loadFromDisk())
    val servers: StateFlow<List<McpServerConfig>> = _servers.asStateFlow()

    private fun loadFromDisk(): List<McpServerConfig> {
        val defaults = defaultPresets()
        if (!file.exists()) return defaults
        return runCatching {
            val raw = file.readText()
            if (raw.isBlank()) return@runCatching defaults
            val saved = json.decodeFromString<List<McpServerConfig>>(raw)
            val savedById = saved.associateBy { it.id }
            val mergedBuiltIns = defaults.map { preset -> savedById[preset.id] ?: preset }
            val customs = saved.filter { !it.isBuiltIn && savedById.containsKey(it.id) }
            mergedBuiltIns + customs
        }.getOrDefault(defaults)
    }

    fun getDecryptedToken(config: McpServerConfig): String {
        if (config.encryptedToken.isBlank()) return ""
        return secureKeyStore.decrypt(config.encryptedToken)
    }

    suspend fun toggleServer(id: String, enabled: Boolean) {
        val updated = _servers.value.map {
            if (it.id == id) it.copy(enabled = enabled) else it
        }
        _servers.value = updated
        persist(updated)
    }

    suspend fun toggleApprovalMode(id: String) {
        val updated = _servers.value.map {
            if (it.id == id) {
                val next = if (it.approvalMode == McpApprovalMode.AUTO) {
                    McpApprovalMode.ASK_BEFORE_RUNNING
                } else {
                    McpApprovalMode.AUTO
                }
                it.copy(approvalMode = next)
            } else it
        }
        _servers.value = updated
        persist(updated)
    }

    suspend fun updateToken(id: String, rawToken: String) {
        val encrypted = if (rawToken.isBlank()) "" else secureKeyStore.encrypt(rawToken.trim())
        val updated = _servers.value.map {
            if (it.id == id) it.copy(encryptedToken = encrypted) else it
        }
        _servers.value = updated
        persist(updated)
    }

    suspend fun addCustomServer(name: String, url: String, rawToken: String): Result<McpServerConfig> {
        val cleanName = name.trim()
        val cleanUrl = url.trim().trimEnd('/')
        if (cleanName.isEmpty()) return Result.failure(IllegalArgumentException("Server name is required"))
        if (!WebBrowserHelper.isSafePublicHttpsUrl(cleanUrl)) {
            return Result.failure(IllegalArgumentException("URL must be a public https:// endpoint"))
        }
        val encrypted = if (rawToken.isBlank()) "" else secureKeyStore.encrypt(rawToken.trim())
        val hasAuth = rawToken.isNotBlank()
        val server = McpServerConfig(
            name = cleanName,
            url = cleanUrl,
            encryptedToken = encrypted,
            enabled = true,
            approvalMode = if (hasAuth) McpApprovalMode.ASK_BEFORE_RUNNING else McpApprovalMode.AUTO,
            requiresAuth = hasAuth,
            isBuiltIn = false
        )
        val updated = _servers.value + server
        _servers.value = updated
        persist(updated)
        return Result.success(server)
    }

    suspend fun deleteCustomServer(id: String) {
        val updated = _servers.value.filterNot { it.id == id && !it.isBuiltIn }
        _servers.value = updated
        persist(updated)
    }

    private suspend fun persist(list: List<McpServerConfig>) = withContext(Dispatchers.IO) {
        runCatching {
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(json.encodeToString(list))
            tmp.renameTo(file)
        }
    }

    companion object {
        fun defaultPresets(): List<McpServerConfig> = listOf(
            McpServerConfig(
                id = "deepwiki",
                name = "DeepWiki",
                url = "https://mcp.deepwiki.com/mcp",
                enabled = true,
                approvalMode = McpApprovalMode.AUTO,
                requiresAuth = false,
                isBuiltIn = true
            ),
            McpServerConfig(
                id = "tavily_mcp",
                name = "Tavily Search",
                url = "https://mcp.tavily.com/mcp",
                enabled = false,
                approvalMode = McpApprovalMode.AUTO,
                requiresAuth = true,
                isBuiltIn = true
            ),
            McpServerConfig(
                id = "exa_mcp",
                name = "Exa Search",
                url = "https://mcp.exa.ai/mcp",
                enabled = false,
                approvalMode = McpApprovalMode.AUTO,
                requiresAuth = true,
                isBuiltIn = true
            ),
            McpServerConfig(
                id = "fetch_web",
                name = "Fetch Web",
                url = "https://remote.mcpservers.org/fetch/mcp",
                enabled = false,
                approvalMode = McpApprovalMode.AUTO,
                requiresAuth = false,
                isBuiltIn = true
            ),
            McpServerConfig(
                id = "seq_thinking",
                name = "Sequential Thinking",
                url = "https://remote.mcpservers.org/sequentialthinking/mcp",
                enabled = false,
                approvalMode = McpApprovalMode.AUTO,
                requiresAuth = false,
                isBuiltIn = true
            ),
            McpServerConfig(
                id = "github_official",
                name = "GitHub Official",
                url = "https://api.githubcopilot.com/mcp/",
                enabled = false,
                approvalMode = McpApprovalMode.ASK_BEFORE_RUNNING,
                requiresAuth = true,
                isBuiltIn = true
            )
        )
    }
}

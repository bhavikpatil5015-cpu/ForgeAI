package com.forge.ai

import android.app.Application
import com.forge.ai.browser.BrowserSupervisor
import com.forge.ai.browser.BrowserToolRegistry
import com.forge.ai.browser.MapGeoService
import com.forge.ai.data.local.ChatHistoryRepository
import com.forge.ai.data.local.McpServersRepository
import com.forge.ai.data.local.MemoryRepository
import com.forge.ai.data.local.SettingsRepository
import com.forge.ai.data.local.WorkspaceRepository
import com.forge.ai.data.remote.AgentBackendClient
import com.forge.ai.data.remote.ForgeIdeBridgeClient
import com.forge.ai.data.remote.McpClient
import com.forge.ai.data.remote.NvidiaNimClient
import com.forge.ai.data.remote.TermuxShellBridge
import com.forge.ai.domain.agent.ForgeAgentEngine
import com.forge.ai.domain.agent.McpAgentLoop
import com.forge.ai.domain.agent.SkillManager
import com.forge.ai.domain.tools.LiveWebSearchEngine
import com.forge.ai.domain.tools.ToolRegistry
import com.forge.ai.domain.tools.WebBrowserHelper
import com.forge.ai.domain.tools.WorkspaceTools
import com.forge.ai.platform.NetworkMonitor
import java.io.File

class ForgeApplication : Application() {
    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var chatHistoryRepository: ChatHistoryRepository
        private set
    lateinit var memoryRepository: MemoryRepository
        private set
    lateinit var mcpServersRepository: McpServersRepository
        private set
    lateinit var networkMonitor: NetworkMonitor
        private set
    lateinit var webBrowserHelper: WebBrowserHelper
        private set
    lateinit var liveWebSearchEngine: LiveWebSearchEngine
        private set
    lateinit var workspaceRepository: WorkspaceRepository
        private set
    lateinit var skillManager: SkillManager
        private set
    lateinit var nimClient: NvidiaNimClient
        private set
    lateinit var mcpClient: McpClient
        private set
    lateinit var mcpAgentLoop: McpAgentLoop
        private set
    lateinit var workspaceTools: WorkspaceTools
        private set
    lateinit var termuxShellBridge: TermuxShellBridge
        private set
    lateinit var agentBackendClient: AgentBackendClient
        private set
    lateinit var forgeIdeBridgeClient: ForgeIdeBridgeClient
        private set
    lateinit var browserSupervisor: BrowserSupervisor
        private set
    lateinit var agentEngine: ForgeAgentEngine
        private set

    override fun onCreate() {
        super.onCreate()
        settingsRepository = SettingsRepository(this)
        chatHistoryRepository = ChatHistoryRepository(this)
        memoryRepository = MemoryRepository(this)
        mcpServersRepository = McpServersRepository(this)
        networkMonitor = NetworkMonitor(this)
        webBrowserHelper = WebBrowserHelper()
        liveWebSearchEngine = LiveWebSearchEngine()
        workspaceRepository = WorkspaceRepository(this)
        skillManager = SkillManager(File(filesDir, "workspace/skills"))
        nimClient = NvidiaNimClient()
        mcpClient = McpClient()
        mcpAgentLoop = McpAgentLoop(nimClient, mcpClient)
        workspaceTools = WorkspaceTools(File(filesDir, "workspace"))
        termuxShellBridge = TermuxShellBridge()
        agentBackendClient = AgentBackendClient()
        forgeIdeBridgeClient = ForgeIdeBridgeClient()
        browserSupervisor = BrowserSupervisor(this)
        val browserTools = BrowserToolRegistry(browserSupervisor, MapGeoService(), settingsRepository)
        val registry = ToolRegistry(workspaceRepository, skillManager, browserTools)
        agentEngine = ForgeAgentEngine(nimClient, registry)
    }
}

package com.forge.ai

import android.app.Application
import com.forge.ai.browser.BrowserSupervisor
import com.forge.ai.browser.BrowserToolRegistry
import com.forge.ai.browser.MapGeoService
import com.forge.ai.data.local.ChatHistoryRepository
import com.forge.ai.data.local.ForgeTeamRepository
import com.forge.ai.data.local.McpServersRepository
import com.forge.ai.data.local.MemoryRepository
import com.forge.ai.data.local.SettingsRepository
import com.forge.ai.data.local.WorkspaceRepository
import com.forge.ai.data.remote.ForgeCloudAccount
import com.forge.ai.data.remote.ForgeCloudSync
import com.forge.ai.data.remote.McpClient
import com.forge.ai.data.remote.KadoAuthManager
import com.forge.ai.data.remote.KadoClient
import com.forge.ai.domain.agent.ForgeAgentEngine
import com.forge.ai.domain.agent.McpAgentLoop
import com.forge.ai.domain.agent.SkillManager
import com.forge.ai.domain.agent.UnifiedExecutionRuntime
import com.forge.ai.domain.team.ForgeTeamOrchestrator
import com.forge.ai.domain.team.ForgeTeamToolGuard
import com.forge.ai.domain.tools.LiveWebSearchEngine
import com.forge.ai.domain.tools.ToolRegistry
import com.forge.ai.domain.tools.WebBrowserHelper
import com.forge.ai.domain.tools.WorkspaceTools
import com.forge.ai.platform.NetworkMonitor
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collectLatest

class ForgeApplication : Application() {
    internal val projects by lazy { com.forge.ai.workspace.Projects(this) }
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
    val cloudAccount by lazy { ForgeCloudAccount(this) }
    internal val cloudSync by lazy {
        ForgeCloudSync(cloudAccount, chatHistoryRepository, memoryRepository, settingsRepository, this)
    }

    internal fun handleCloudCallback(intent: android.content.Intent) {
        applicationScope.launch { cloudAccount.completeCallback(intent) }
    }

    lateinit var kadoAuth: KadoAuthManager
        private set
    lateinit var kadoClient: KadoClient
        private set
    lateinit var mcpClient: McpClient
        private set
    lateinit var mcpAgentLoop: McpAgentLoop
        private set
    lateinit var workspaceTools: WorkspaceTools
        private set
    lateinit var forgeTeamRepository: ForgeTeamRepository
        private set
    lateinit var forgeTeamToolGuard: ForgeTeamToolGuard
        private set
    lateinit var forgeTeamOrchestrator: ForgeTeamOrchestrator
        private set
    internal val applicationScope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.IO) }
    lateinit var browserSupervisor: BrowserSupervisor
        private set
    lateinit var taskCommands:com.forge.ai.domain.runtime.TaskCommands
        private set
    lateinit var agentEngine: ForgeAgentEngine
        private set

    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(base)
        com.forge.ai.data.remote.StartupTrace.install(this)
    }

    // Activity recreation and OAuth callbacks await the same dependency graph.
    internal val initialization by lazy {
        applicationScope.async(Dispatchers.Main.immediate) { initialize() }
    }

    // Only MainActivity's normal launch path may start repositories and cloud collectors.
    @androidx.annotation.MainThread
    private suspend fun initialize() {
        com.forge.ai.data.remote.StartupTrace.stage("application.dependencies")
        settingsRepository = SettingsRepository(this)
        applicationScope.launch {
            runCatching { settingsRepository.migrateCredentials() }
                .onFailure { com.forge.ai.data.remote.StartupTrace.failure(it) }
        }
        withContext(Dispatchers.IO) {
            val history = async { ChatHistoryRepository(this@ForgeApplication) }
            workspaceRepository = WorkspaceRepository(this@ForgeApplication)
            skillManager = SkillManager(File(filesDir, "workspace/skills"))
            memoryRepository = MemoryRepository(this@ForgeApplication)
            mcpServersRepository = McpServersRepository(this@ForgeApplication)
            forgeTeamRepository = ForgeTeamRepository(this@ForgeApplication)
            chatHistoryRepository = history.await()
        }
        networkMonitor = NetworkMonitor(this, applicationScope)
        webBrowserHelper = WebBrowserHelper()
        liveWebSearchEngine = LiveWebSearchEngine()
        kadoAuth = KadoAuthManager(this)
        kadoClient = KadoClient(kadoAuth)
        mcpClient = McpClient()
        val executionRuntime = UnifiedExecutionRuntime(globalToolsEnabled = {
            kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                settingsRepository.getCurrentSettings().toolsAccess != "Off"
            }
        })
        taskCommands=com.forge.ai.domain.runtime.TaskCommands(File(noBackupFilesDir,"tasks"),executionRuntime,
            com.forge.ai.domain.runtime.WorkerSettings(this)::get)
        mcpAgentLoop = McpAgentLoop(mcpClient, executionRuntime, kadoClient)
        workspaceTools = WorkspaceTools(File(filesDir, "workspace"), workspaceRepository)
        forgeTeamToolGuard = ForgeTeamToolGuard(File(filesDir, "workspace"), workspaceTools)
        forgeTeamOrchestrator = ForgeTeamOrchestrator(
            repository = forgeTeamRepository,
            toolGuard = forgeTeamToolGuard,
            skillManager = skillManager,

        )
        browserSupervisor = BrowserSupervisor(this,webBrowserHelper)
        agentEngine = ForgeAgentEngine(kadoClient, executionRuntime)

        // Launch collectors only after all application dependencies are available.
        com.forge.ai.data.remote.StartupTrace.stage("cloud.init")
        cloudAccount.start(applicationScope, networkMonitor.isOnlineFlow)
        cloudSync.start(applicationScope, networkMonitor.isOnlineFlow)
        applicationScope.launch {
            networkMonitor.isOnlineFlow.collectLatest { if (it) kadoAuth.restoreSession() }
        }
    }
}

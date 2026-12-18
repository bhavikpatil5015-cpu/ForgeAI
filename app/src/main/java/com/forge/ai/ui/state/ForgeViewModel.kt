package com.forge.ai.ui.state

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.forge.ai.ForgeApplication
import com.forge.ai.data.remote.BackendSseEvent
import com.forge.ai.data.remote.ConnectionTestResult
import com.forge.ai.data.remote.ForgeIdeHealthResult
import com.forge.ai.data.remote.ForgeIdeState
import com.forge.ai.domain.agent.AgentEvent
import com.forge.ai.domain.agent.AgentSkill
import com.forge.ai.domain.agent.IntentRouter
import com.forge.ai.domain.agent.SkillManager
import com.forge.ai.domain.model.BrainMode
import com.forge.ai.domain.model.ChatCitationSource
import com.forge.ai.domain.model.ChatHistoryHelper
import com.forge.ai.domain.model.ChatMessage
import com.forge.ai.domain.model.ChatSession
import com.forge.ai.domain.model.ForgeMode
import com.forge.ai.domain.model.ForgeSettings
import com.forge.ai.domain.model.McpPendingApproval
import com.forge.ai.domain.model.McpServerConfig
import com.forge.ai.domain.model.McpServerRuntimeStatus
import com.forge.ai.domain.model.McpToolSchema
import com.forge.ai.domain.model.MemoryItem
import com.forge.ai.domain.model.MemoryPromptFormatter
import com.forge.ai.domain.model.MessageRole
import com.forge.ai.domain.model.ModelSelectorResolver
import com.forge.ai.domain.model.NvidiaModelCatalog
import com.forge.ai.domain.model.NvidiaModelPreset
import com.forge.ai.domain.model.ReasoningSpeed
import com.forge.ai.domain.model.SelectableModelOption
import com.forge.ai.domain.model.ToolExecutionLog
import com.forge.ai.domain.model.ToolStatus
import com.forge.ai.domain.tools.LiveWebSearchEngine
import com.forge.ai.domain.tools.WebBrowserHelper
import com.forge.ai.domain.tools.WebPageSource
import com.forge.ai.domain.tools.WebTools
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ChatUiState(
    val currentSession: ChatSession = ChatSession(),
    val isGenerating: Boolean = false,
    val agentStatus: String? = null,
    val primaryTestResult: ConnectionTestResult? = null,
    val isTestingPrimary: Boolean = false,
    val backupTestResult: ConnectionTestResult? = null,
    val isTestingBackup: Boolean = false,
    val backendStatus: String? = null,
    val isTestingBackend: Boolean = false,
    val isAgentMode: Boolean = false,
    val webAccessEnabled: Boolean = false,
    val webSources: List<WebPageSource> = emptyList(),
    val webStatusText: String? = null,
    val forgeIdeTestResult: ForgeIdeHealthResult? = null,
    val isTestingForgeIde: Boolean = false,
    val shellBridgeTestResult: ConnectionTestResult? = null,
    val isTestingShellBridge: Boolean = false
)

class ForgeViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as ForgeApplication
    private val settingsRepo = app.settingsRepository
    private val historyRepo = app.chatHistoryRepository
    private val memoryRepo = app.memoryRepository
    private val mcpRepo = app.mcpServersRepository
    private val webHelper = app.webBrowserHelper
    private val liveSearch = app.liveWebSearchEngine
    private val workspaceRepo = app.workspaceRepository
    private val skillManager = app.skillManager
    private val nimClient = app.nimClient
    private val mcpClient = app.mcpClient
    private val mcpLoop = app.mcpAgentLoop
    private val workspaceTools = app.workspaceTools
    private val shellBridge = app.termuxShellBridge
    private val backendClient = app.agentBackendClient
    private val bridgeClient = app.forgeIdeBridgeClient
    private val browserSupervisor = app.browserSupervisor
    private val agentEngine = app.agentEngine

    val settings: StateFlow<ForgeSettings> = settingsRepo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, ForgeSettings())

    private val webTools = WebTools(
        googleCseApiKeyProvider = { settings.value.googleCseApiKey },
        googleCseCxProvider = { settings.value.googleCseCx }
    )

    val sessions: StateFlow<List<ChatSession>> = historyRepo.sessions
    val memories: StateFlow<List<MemoryItem>> = memoryRepo.memories
    val mcpServers: StateFlow<List<McpServerConfig>> = mcpRepo.servers
    private val _mcpStatuses = MutableStateFlow<Map<String, McpServerRuntimeStatus>>(emptyMap())
    val mcpStatuses: StateFlow<Map<String, McpServerRuntimeStatus>> = _mcpStatuses.asStateFlow()
    private val _mcpDiscoveredTools = MutableStateFlow<Map<String, List<McpToolSchema>>>(emptyMap())
    private val _pendingMcpApproval = MutableStateFlow<McpPendingApproval?>(null)
    val pendingMcpApproval: StateFlow<McpPendingApproval?> = _pendingMcpApproval.asStateFlow()
    private var mcpApprovalDeferred: CompletableDeferred<Boolean>? = null
    val isOnline: StateFlow<Boolean> = app.networkMonitor.isOnlineFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), app.networkMonitor.isCurrentlyOnline())
    val workspaceFiles = workspaceRepo.files
    val tasks = workspaceRepo.tasks
    val agentSkills: StateFlow<List<AgentSkill>> = skillManager.skills
    val activeWebView = browserSupervisor.activeWebView
    val pendingBrowserConfirmation = browserSupervisor.pendingConfirmation
    val forgeIdeState: StateFlow<ForgeIdeState> = bridgeClient.state

    private val _liveModels = MutableStateFlow(NvidiaModelCatalog.presets)
    val liveModels: StateFlow<List<NvidiaModelPreset>> = _liveModels.asStateFlow()

    val modelOptions: StateFlow<List<SelectableModelOption>> =
        combine(settings, _liveModels) { s, live ->
            ModelSelectorResolver.buildOptions(s, live)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    private var activeJob: Job? = null
    private var cachedChatSession = ChatSession(mode = ForgeMode.ASSISTANT)
    private var cachedAgentSession = ChatSession(mode = ForgeMode.AGENT)

    init {
        viewModelScope.launch {
            val latest = historyRepo.sessions.value.firstOrNull()
            if (latest != null) {
                _uiState.update { it.copy(currentSession = latest) }
            }
            refreshLiveModels()
            discoverEnabledMcpServers()
        }
    }

    private fun discoverEnabledMcpServers() {
        viewModelScope.launch {
            mcpServers.value.filter { it.enabled }.forEach { server ->
                launch { discoverMcpServerTools(server, force = false) }
            }
        }
    }

    private suspend fun discoverMcpServerTools(server: McpServerConfig, force: Boolean) {
        val existing = _mcpStatuses.value[server.id]
        val now = System.currentTimeMillis()
        if (!force && existing != null && existing.connected && now < existing.cachedUntilMs) {
            return
        }
        val token = mcpRepo.getDecryptedToken(server)
        val result = mcpClient.discoverTools(server.id, server.name, server.url, token)
        if (result.ok) {
            _mcpDiscoveredTools.update { it + (server.id to result.tools) }
            _mcpStatuses.update {
                it + (server.id to McpServerRuntimeStatus(
                    serverId = server.id,
                    connected = true,
                    toolCount = result.tools.size,
                    latencyMs = result.latencyMs,
                    sessionId = result.sessionId,
                    cachedUntilMs = System.currentTimeMillis() + result.ttlMs
                ))
            }
        } else {
            _mcpStatuses.update {
                it + (server.id to McpServerRuntimeStatus(
                    serverId = server.id,
                    connected = false,
                    latencyMs = result.latencyMs,
                    lastError = result.errorMessage
                ))
            }
        }
    }

    fun toggleMcpServer(id: String, enabled: Boolean) {
        viewModelScope.launch {
            mcpRepo.toggleServer(id, enabled)
            if (enabled) {
                mcpServers.value.firstOrNull { it.id == id }?.let { srv ->
                    discoverMcpServerTools(srv, force = false)
                }
            }
        }
    }

    fun toggleMcpApproval(id: String) {
        viewModelScope.launch { mcpRepo.toggleApprovalMode(id) }
    }

    fun updateMcpToken(id: String, token: String) {
        viewModelScope.launch {
            mcpRepo.updateToken(id, token)
            mcpServers.value.firstOrNull { it.id == id }?.takeIf { it.enabled }?.let { srv ->
                discoverMcpServerTools(srv, force = true)
            }
        }
    }

    fun refreshMcpServerTools(id: String) {
        viewModelScope.launch {
            mcpServers.value.firstOrNull { it.id == id }?.let { srv ->
                discoverMcpServerTools(srv, force = true)
            }
        }
    }

    fun addCustomMcpServer(name: String, url: String, token: String) {
        viewModelScope.launch {
            mcpRepo.addCustomServer(name, url, token).onSuccess { srv ->
                discoverMcpServerTools(srv, force = true)
            }
        }
    }

    fun deleteCustomMcpServer(id: String) {
        viewModelScope.launch {
            mcpRepo.deleteCustomServer(id)
            _mcpDiscoveredTools.update { it - id }
            _mcpStatuses.update { it - id }
        }
    }

    fun resolveMcpApproval(approved: Boolean) {
        mcpApprovalDeferred?.complete(approved)
        mcpApprovalDeferred = null
        _pendingMcpApproval.value = null
    }

    fun refreshLiveModels() {
        viewModelScope.launch {
            val s = settingsRepo.getCurrentSettings()
            if (s.apiKey.isBlank()) return@launch
            nimClient.fetchLiveModels(s.apiKey, s.baseUrl).onSuccess { fetched ->
                if (fetched.isNotEmpty()) {
                    _liveModels.value = fetched
                    if (fetched.none { it.id == s.selectedModel }) {
                        settingsRepo.updateSelectedModel(fetched.first().id)
                    }
                }
            }
        }
    }

    fun setMode(mode: ForgeMode) {
        _uiState.update { state ->
            state.copy(currentSession = state.currentSession.copy(mode = mode))
        }
    }

    fun setBrainMode(brainMode: BrainMode) {
        val forgeMode = if (brainMode == BrainMode.QUICK_ASSISTANT) ForgeMode.ASSISTANT else ForgeMode.AGENT
        setMode(forgeMode)
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(brainMode = brainMode) }
        }
    }

    fun setReasoningSpeed(speed: ReasoningSpeed) {
        viewModelScope.launch {
            val models = _liveModels.value
            val targetModel = when (speed) {
                ReasoningSpeed.FAST -> models.firstOrNull {
                    it.id.contains("flash", true) || it.id.contains("lightning", true)
                }?.id
                ReasoningSpeed.SMART -> models.firstOrNull {
                    it.id.contains("kimi", true) || it.id.contains("qwen", true)
                }?.id
                ReasoningSpeed.DEEP -> models.firstOrNull {
                    it.id.contains("120b", true) || it.id.contains("550b", true) || it.id.contains("kimi", true)
                }?.id
            }
            val targetSteps = when (speed) {
                ReasoningSpeed.FAST -> 4
                ReasoningSpeed.SMART -> 8
                ReasoningSpeed.DEEP -> 12
            }
            settingsRepo.updateSettings { current ->
                current.copy(
                    reasoningSpeed = speed,
                    selectedModel = targetModel ?: current.selectedModel,
                    maxAgentSteps = targetSteps
                )
            }
        }
    }

    fun setLiveVoiceMode(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(liveVoiceMode = enabled) }
        }
    }

    fun cycleToolsAccess() {
        viewModelScope.launch {
            settingsRepo.updateSettings { current ->
                val next = when (current.toolsAccess) {
                    "Auto" -> "Always"
                    "Always" -> "Off"
                    else -> "Auto"
                }
                current.copy(toolsAccess = next)
            }
        }
    }

    fun setPlanFirstMode(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.updateSettings { current ->
                current.copy(planFirstMode = enabled)
            }
        }
    }

    fun saveGoogleCseSettings(apiKey: String, cx: String) {
        viewModelScope.launch {
            settingsRepo.updateSettings { current ->
                current.copy(
                    googleCseApiKey = apiKey.trim(),
                    googleCseCx = cx.trim()
                )
            }
        }
    }

    fun toggleAgentSkill(skillId: String) {
        skillManager.toggleSkill(skillId)
    }

    fun updateProfileAndPreferences(
        profileName: String? = null,
        language: String? = null,
        personalMemory: Boolean? = null,
        notificationsEnabled: Boolean? = null
    ) {
        viewModelScope.launch {
            settingsRepo.updateSettings { current ->
                current.copy(
                    profileName = profileName ?: current.profileName,
                    language = language ?: current.language,
                    personalMemory = personalMemory ?: current.personalMemory,
                    notificationsEnabled = notificationsEnabled ?: current.notificationsEnabled
                )
            }
        }
    }

    fun startSpecialistAgent(title: String, prompt: String) {
        stopGeneration()
        _uiState.update {
            it.copy(
                currentSession = ChatSession(title = title, mode = ForgeMode.AGENT),
                isGenerating = false,
                agentStatus = null
            )
        }
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(brainMode = BrainMode.AUTONOMOUS_AGENT) }
        }
        sendMessage(prompt)
    }

    fun attachFileToWorkspace(filename: String, content: String) {
        viewModelScope.launch {
            workspaceRepo.writeFile(filename, content)
        }
    }

    fun selectModel(modelId: String) {
        viewModelScope.launch {
            settingsRepo.updateSelectedModel(modelId)
        }
    }

    fun selectModelOverride(modelId: String?) {
        viewModelScope.launch {
            settingsRepo.updateModelOverride(modelId)
        }
    }

    fun startNewChat() {
        stopGeneration()
        val isAgent = _uiState.value.isAgentMode
        val fresh = ChatSession(mode = if (isAgent) ForgeMode.AGENT else ForgeMode.ASSISTANT)
        if (isAgent) cachedAgentSession = fresh else cachedChatSession = fresh
        _uiState.update {
            it.copy(
                currentSession = fresh,
                isGenerating = false
            )
        }
    }

    fun loadSession(session: ChatSession) {
        stopGeneration()
        _uiState.update {
            it.copy(currentSession = session, isGenerating = false)
        }
    }

    fun deleteSession(sessionId: String) {
        viewModelScope.launch {
            historyRepo.deleteSession(sessionId)
            if (_uiState.value.currentSession.id == sessionId) {
                startNewChat()
            }
        }
    }

    fun stopGeneration() {
        activeJob?.cancel()
        activeJob = null
        _uiState.update { state ->
            val updatedMsgs = state.currentSession.messages.map { msg ->
                if (msg.isStreaming) msg.copy(isStreaming = false) else msg
            }
            state.copy(
                currentSession = state.currentSession.copy(messages = updatedMsgs),
                isGenerating = false,
                agentStatus = null
            )
        }
    }

    fun regenerateLastResponse() {
        if (_uiState.value.isGenerating) return
        val session = _uiState.value.currentSession
        val lastUserIdx = session.messages.indexOfLast { it.role == MessageRole.USER }
        if (lastUserIdx < 0) return

        val trimmedHistory = session.messages.take(lastUserIdx + 1)
        runGeneration(session.copy(messages = trimmedHistory), trimmedHistory)
    }

    fun sendMessage(rawText: String, imageDataUris: List<String> = emptyList()) {
        val text = rawText.trim().ifEmpty {
            if (imageDataUris.isNotEmpty()) "Analyze this image." else ""
        }
        if ((text.isEmpty() && imageDataUris.isEmpty()) || _uiState.value.isGenerating) return

        val session = _uiState.value.currentSession
        val autoMode = if (_uiState.value.isAgentMode) ForgeMode.AGENT else IntentRouter.classify(text)

        val userMsg = ChatMessage(
            role = MessageRole.USER,
            content = text,
            mode = autoMode,
            imageDataUris = imageDataUris
        )

        val newTitle = if (session.messages.isEmpty()) ChatHistoryHelper.generateShortTitle(text) else session.title
        val historyBeforeReply = session.messages + userMsg
        runGeneration(session.copy(title = newTitle, mode = autoMode), historyBeforeReply)
    }

    private fun runGeneration(
        baseSession: ChatSession,
        historyBeforeReply: List<ChatMessage>
    ) {
        val rawSettings = settings.value
        val target = ModelSelectorResolver.resolveForRequest(
            rawSettings,
            rawSettings.selectedModelOverride,
            modelOptions.value
        )
        val mode = baseSession.mode
        val basePrompt = if (mode == ForgeMode.AGENT && rawSettings.systemPrompt == ForgeSettings.DEFAULT_ASSISTANT_PROMPT) {
            ForgeSettings.DEFAULT_AGENT_PROMPT
        } else {
            rawSettings.systemPrompt
        }
        val memoryBlock = MemoryPromptFormatter.formatForSystemPrompt(
            memories = memories.value,
            enabled = rawSettings.personalMemory
        )
        val lastUserText = historyBeforeReply.lastOrNull { it.role == MessageRole.USER }?.content.orEmpty()
        val matchedSkillsBlock = SkillManager.formatForSystemPrompt(
            skillManager.matchSkills(lastUserText, maxSkills = 2)
        )
        val effectivePrompt = buildList {
            add(basePrompt)
            add(ForgeSettings.ANTI_SYCOPHANCY_DIRECTIVE)
            if (rawSettings.planFirstMode) add(ForgeSettings.PLAN_FIRST_DIRECTIVE)
            if (memoryBlock.isNotEmpty()) add(memoryBlock)
            if (matchedSkillsBlock.isNotEmpty()) add(matchedSkillsBlock)
        }.joinToString("\n\n")
        val currentSettings = rawSettings.copy(
            selectedModel = target.modelId,
            baseUrl = target.baseUrl,
            apiKey = target.apiKey,
            autoFailoverEnabled = target.allowFailover,
            systemPrompt = effectivePrompt
        )

        val assistantPlaceholder = ChatMessage(
            role = MessageRole.ASSISTANT,
            content = "",
            mode = mode,
            modelId = currentSettings.selectedModel,
            isStreaming = true
        )

        val updatedSession = baseSession.copy(
            messages = historyBeforeReply + assistantPlaceholder,
            updatedAtMs = System.currentTimeMillis()
        )

        _uiState.update {
            it.copy(
                currentSession = updatedSession,
                isGenerating = true,
                agentStatus = if (mode == ForgeMode.AGENT) "Starting Forge Agent..." else null
            )
        }

        activeJob = viewModelScope.launch {
            var effectiveHistory = historyBeforeReply

            // Smart URL Auto-Reader & Perplexity-Style Live Web Search
            val lastUserMsg = historyBeforeReply.lastOrNull { it.role == MessageRole.USER }
            val urlsInPrompt = if (lastUserMsg != null) WebBrowserHelper.extractUrlsFromPrompt(lastUserMsg.content) else emptyList()
            var attachedCitations: List<ChatCitationSource> = emptyList()

            if (urlsInPrompt.isNotEmpty() && lastUserMsg != null) {
                _uiState.update { it.copy(agentStatus = "Reading link...", webStatusText = "Reading link...") }
                val fetched = webHelper.fetchPages(urlsInPrompt)
                if (fetched.isNotEmpty()) {
                    val paired = fetched.mapIndexed { idx, src ->
                        ChatCitationSource(
                            index = idx + 1,
                            title = src.title,
                            url = src.url,
                            domain = LiveWebSearchEngine.extractDomain(src.url)
                        ) to src.readableText
                    }
                    attachedCitations = paired.map { it.first }
                    val webContext = LiveWebSearchEngine.buildCitationContext(paired)
                    effectiveHistory = historyBeforeReply.dropLast(1) + lastUserMsg.copy(
                        content = "${lastUserMsg.content}\n\n[Web Context]\n$webContext"
                    )
                    _uiState.update {
                        it.copy(
                            webSources = fetched,
                            webStatusText = "${fetched.size} source(s)"
                        )
                    }
                } else {
                    _uiState.update { it.copy(agentStatus = "Couldn't reach live web sources", webStatusText = null) }
                }
            } else if (_uiState.value.webAccessEnabled && lastUserMsg != null) {
                val research = liveSearch.searchAndRead(lastUserMsg.content, webHelper) { status ->
                    _uiState.update { it.copy(agentStatus = status, webStatusText = status) }
                }
                if (research.sources.isNotEmpty()) {
                    attachedCitations = research.sources
                    effectiveHistory = historyBeforeReply.dropLast(1) + lastUserMsg.copy(
                        content = "${lastUserMsg.content}\n\n[Web Context]\n${research.contextPrompt}"
                    )
                    _uiState.update {
                        it.copy(
                            webSources = research.sources.map { s -> WebPageSource(s.url, s.title, s.snippet) },
                            webStatusText = "${research.sources.size} sources"
                        )
                    }
                } else if (research.statusNote != null) {
                    _uiState.update { it.copy(agentStatus = research.statusNote, webStatusText = research.statusNote) }
                }
            }

            if (attachedCitations.isNotEmpty()) {
                _uiState.update { state ->
                    val msgs = state.currentSession.messages.map { m ->
                        if (m.id == assistantPlaceholder.id) m.copy(citations = attachedCitations) else m
                    }
                    state.copy(currentSession = state.currentSession.copy(messages = msgs))
                }
            }

            val backendUrl = currentSettings.agentBackendUrl.trim()
            if (backendUrl.isNotEmpty()) {
                val lastUserText = effectiveHistory.lastOrNull { it.role == MessageRole.USER }?.content.orEmpty()
                val priorHistory = effectiveHistory.dropLast(1)
                backendClient.streamChat(
                    backendUrl = backendUrl,
                    message = lastUserText,
                    history = priorHistory,
                    modelId = currentSettings.selectedModel,
                    baseUrl = currentSettings.baseUrl,
                    apiKey = currentSettings.apiKey
                ).collect { sse ->
                    _uiState.update { state ->
                        when (sse) {
                            is BackendSseEvent.Mode -> state.copy(
                                currentSession = state.currentSession.copy(mode = sse.mode),
                                agentStatus = if (sse.mode == ForgeMode.AGENT) "Thinking..." else null
                            )
                            is BackendSseEvent.Status -> state.copy(agentStatus = sse.label)
                            is BackendSseEvent.Step -> {
                                val msgs = state.currentSession.messages.toMutableList()
                                val idx = msgs.indexOfLast { it.id == assistantPlaceholder.id }
                                if (idx >= 0) {
                                    val cur = msgs[idx]
                                    val mappedStatus = when (sse.status) {
                                        "done" -> ToolStatus.SUCCESS
                                        "error" -> ToolStatus.ERROR
                                        else -> ToolStatus.RUNNING
                                    }
                                    val logs = cur.toolLogs.toMutableList()
                                    val existingIdx = logs.indexOfLast { it.toolName == sse.title }
                                    if (existingIdx >= 0) {
                                        logs[existingIdx] = logs[existingIdx].copy(status = mappedStatus)
                                    } else {
                                        logs.add(
                                            ToolExecutionLog(
                                                toolName = sse.title,
                                                argumentsJson = "",
                                                status = mappedStatus
                                            )
                                        )
                                    }
                                    msgs[idx] = cur.copy(toolLogs = logs)
                                }
                                state.copy(currentSession = state.currentSession.copy(messages = msgs))
                            }
                            is BackendSseEvent.Token -> {
                                val msgs = state.currentSession.messages.toMutableList()
                                val idx = msgs.indexOfLast { it.id == assistantPlaceholder.id }
                                if (idx >= 0) {
                                    val cur = msgs[idx]
                                    msgs[idx] = cur.copy(content = cur.content + sse.text)
                                }
                                state.copy(currentSession = state.currentSession.copy(messages = msgs))
                            }
                            is BackendSseEvent.Done -> state.copy(agentStatus = null)
                            is BackendSseEvent.Error -> {
                                val msgs = state.currentSession.messages.toMutableList()
                                val idx = msgs.indexOfLast { it.id == assistantPlaceholder.id }
                                if (idx >= 0) {
                                    val cur = msgs[idx]
                                    msgs[idx] = cur.copy(
                                        content = if (cur.content.isBlank()) sse.message else "${cur.content}\n\n${sse.message}",
                                        isStreaming = false,
                                        isError = true
                                    )
                                }
                                state.copy(
                                    currentSession = state.currentSession.copy(messages = msgs),
                                    agentStatus = null
                                )
                            }
                        }
                    }
                }
            } else {
                val activeMcpServers = mcpServers.value.filter { it.enabled }
                val hasMcpTools = activeMcpServers.any { _mcpDiscoveredTools.value[it.id]?.isNotEmpty() == true }
                val lastUserPrompt = historyBeforeReply.lastOrNull { it.role == MessageRole.USER }?.content.orEmpty()
                val webEnabledForTurn = _uiState.value.webAccessEnabled || WebTools.shouldAutoEnableWeb(lastUserPrompt)
                val localTools = if (webEnabledForTurn) {
                    workspaceTools.asAgentTools() + webTools.asAgentTools()
                } else {
                    workspaceTools.asAgentTools()
                }
                val useToolLoop = hasMcpTools || mode == ForgeMode.AGENT || currentSettings.shellBridgeEnabled || webEnabledForTurn

                val eventFlow = when {
                    useToolLoop -> mcpLoop.runWithMcpTools(
                        history = effectiveHistory,
                        settings = currentSettings,
                        activeServers = activeMcpServers,
                        discoveredTools = _mcpDiscoveredTools.value,
                        sessionIds = _mcpStatuses.value.mapValues { it.value.sessionId },
                        tokenProvider = { mcpRepo.getDecryptedToken(it) },
                        onRequestApproval = { req ->
                            val deferred = CompletableDeferred<Boolean>()
                            mcpApprovalDeferred = deferred
                            _pendingMcpApproval.value = req
                            deferred.await()
                        },
                        localTools = localTools,
                        shellBridge = shellBridge
                    )
                    else -> agentEngine.runAssistant(effectiveHistory, currentSettings)
                }

                eventFlow.collect { event ->
                    _uiState.update { state ->
                        if (event is AgentEvent.Status) {
                            return@update state.copy(agentStatus = event.text)
                        }
                        val msgs = state.currentSession.messages.toMutableList()
                        val idx = msgs.indexOfLast { it.id == assistantPlaceholder.id }
                        if (idx < 0) return@update state

                        val current = msgs[idx]
                        val updatedMsg = when (event) {
                            is AgentEvent.Status -> current
                            is AgentEvent.ModelSwitched -> current.copy(modelId = event.modelId)
                            is AgentEvent.ContentDelta -> current.copy(
                                content = current.content + event.text
                            )
                            is AgentEvent.FinalContent -> current.copy(
                                content = event.text,
                                isStreaming = false
                            )
                            is AgentEvent.ToolStarted -> current.copy(
                                toolLogs = current.toolLogs + event.log
                            )
                            is AgentEvent.ToolFinished -> {
                                val extracted = WebTools.extractCitationsFromToolResult(
                                    toolName = event.log.toolName,
                                    argumentsJson = event.log.argumentsJson,
                                    outputText = event.log.output
                                )
                                val mergedCitations = if (extracted.isNotEmpty()) {
                                    WebTools.deduplicateCitations(current.citations + extracted)
                                } else {
                                    current.citations
                                }
                                current.copy(
                                    toolLogs = current.toolLogs.map { log ->
                                        if (log.id == event.log.id) event.log else log
                                    },
                                    citations = mergedCitations
                                )
                            }
                            is AgentEvent.Error -> current.copy(
                                content = if (current.content.isBlank()) event.message
                                else "${current.content}\n\nError: ${event.message}",
                                isStreaming = false,
                                isError = true
                            )
                        }
                        msgs[idx] = updatedMsg
                        state.copy(
                            currentSession = state.currentSession.copy(
                                messages = msgs,
                                updatedAtMs = System.currentTimeMillis()
                            )
                        )
                    }
                }
            }

            _uiState.update { state ->
                val msgs = state.currentSession.messages.map { msg ->
                    if (msg.id == assistantPlaceholder.id) msg.copy(isStreaming = false) else msg
                }
                val finalized = state.currentSession.copy(
                    messages = msgs,
                    updatedAtMs = System.currentTimeMillis()
                )
                viewModelScope.launch { historyRepo.upsertSession(finalized) }
                state.copy(
                    currentSession = finalized,
                    isGenerating = false,
                    agentStatus = null
                )
            }
        }
    }

    fun saveSettings(
        apiKey: String,
        baseUrl: String,
        autoFailoverEnabled: Boolean,
        failoverApiKey: String,
        failoverBaseUrl: String,
        failoverModel: String,
        agentBackendUrl: String,
        forgeIdeUrl: String,
        cdpEndpointUrl: String,
        googleMapsApiKey: String,
        shellBridgeEnabled: Boolean,
        shellBridgeUrl: String,
        shellBridgeToken: String,
        selectedModel: String,
        systemPrompt: String,
        temperature: Float,
        maxAgentSteps: Int
    ) {
        viewModelScope.launch {
            settingsRepo.updateSettings {
                it.copy(
                    apiKey = apiKey,
                    baseUrl = baseUrl,
                    autoFailoverEnabled = autoFailoverEnabled,
                    failoverApiKey = failoverApiKey,
                    failoverBaseUrl = failoverBaseUrl,
                    failoverModel = failoverModel,
                    agentBackendUrl = agentBackendUrl,
                    forgeIdeUrl = forgeIdeUrl,
                    cdpEndpointUrl = cdpEndpointUrl,
                    googleMapsApiKey = googleMapsApiKey,
                    shellBridgeEnabled = shellBridgeEnabled,
                    shellBridgeUrl = shellBridgeUrl,
                    shellBridgeToken = shellBridgeToken,
                    selectedModel = selectedModel,
                    systemPrompt = systemPrompt,
                    temperature = temperature,
                    maxAgentSteps = maxAgentSteps
                )
            }
        }
    }

    fun testShellBridge(url: String, token: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingShellBridge = true, shellBridgeTestResult = null) }
            val res = shellBridge.testBridge(url, token)
            _uiState.update { it.copy(isTestingShellBridge = false, shellBridgeTestResult = res) }
        }
    }

    fun resolveBrowserConfirmation(approved: Boolean) {
        browserSupervisor.resolveConfirmation(approved)
    }

    override fun onCleared() {
        super.onCleared()
        bridgeClient.disconnectWebSocket()
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
            browserSupervisor.cleanup()
        }
    }

    fun toggleWebAccess() {
        _uiState.update { it.copy(webAccessEnabled = !it.webAccessEnabled) }
    }

    fun addMemory(content: String) {
        viewModelScope.launch { memoryRepo.addMemory(content) }
    }

    fun updateMemory(id: String, newContent: String) {
        viewModelScope.launch { memoryRepo.updateMemory(id, newContent) }
    }

    fun deleteMemory(id: String) {
        viewModelScope.launch { memoryRepo.deleteMemory(id) }
    }

    fun clearAllMemories() {
        viewModelScope.launch { memoryRepo.clearAll() }
    }

    fun togglePinSession(sessionId: String) {
        viewModelScope.launch {
            val target = historyRepo.sessions.value.firstOrNull { it.id == sessionId } ?: return@launch
            val updated = target.copy(isPinned = !target.isPinned)
            historyRepo.upsertSession(updated)
            if (_uiState.value.currentSession.id == sessionId) {
                _uiState.update { it.copy(currentSession = updated) }
            }
        }
    }

    fun renameSession(sessionId: String, newTitle: String) {
        val clean = newTitle.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            val target = historyRepo.sessions.value.firstOrNull { it.id == sessionId } ?: return@launch
            val updated = target.copy(title = clean)
            historyRepo.upsertSession(updated)
            if (_uiState.value.currentSession.id == sessionId) {
                _uiState.update { it.copy(currentSession = updated) }
            }
        }
    }

    fun restoreSession(session: ChatSession) {
        viewModelScope.launch {
            historyRepo.upsertSession(session)
        }
    }

    fun retryForgeIdeConnection() {
        bridgeClient.connectWebSocket(settings.value.forgeIdeUrl)
    }

    fun testForgeIdeBridge(url: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingForgeIde = true, forgeIdeTestResult = null) }
            val result = bridgeClient.testBridge(url)
            _uiState.update { it.copy(isTestingForgeIde = false, forgeIdeTestResult = result) }
        }
    }

    fun sendIdeClarification(requestId: String, answer: String) {
        bridgeClient.sendClarification(requestId, answer)
    }

    fun decideIdeDiff(nodeId: String, filePath: String, decision: String) {
        bridgeClient.sendDiffDecision(nodeId, filePath, decision)
    }

    fun rollbackIdeChange() {
        bridgeClient.sendRollback()
    }

    fun runIdeVerification(preset: String = "auto") {
        bridgeClient.runVerification(settings.value.forgeIdeUrl, preset)
    }

    fun cancelIdeVerification() {
        bridgeClient.cancelVerification()
    }

    fun cancelIdeTask() {
        bridgeClient.cancelTask()
    }

    fun testPrimaryConnection(apiKey: String, baseUrl: String, model: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingPrimary = true, primaryTestResult = null) }
            val result = nimClient.testConnectionDetailed(apiKey, baseUrl, model)
            _uiState.update {
                it.copy(isTestingPrimary = false, primaryTestResult = result)
            }
        }
    }

    fun testBackupConnection(apiKey: String, baseUrl: String, model: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingBackup = true, backupTestResult = null) }
            val result = nimClient.testConnectionDetailed(apiKey, baseUrl, model)
            _uiState.update {
                it.copy(isTestingBackup = false, backupTestResult = result)
            }
        }
    }

    fun testBackendHealth(backendUrl: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingBackend = true, backendStatus = null) }
            val result = backendClient.checkHealth(backendUrl)
            _uiState.update {
                it.copy(
                    isTestingBackend = false,
                    backendStatus = result.fold(
                        onSuccess = { msg -> "OK: $msg" },
                        onFailure = { err -> "Failed: ${err.message}" }
                    )
                )
            }
        }
    }

    fun clearConnectionStatus() {
        _uiState.update {
            it.copy(
                primaryTestResult = null,
                backupTestResult = null,
                backendStatus = null,
                forgeIdeTestResult = null
            )
        }
    }

    suspend fun readWorkspaceFile(name: String): String =
        workspaceRepo.readFile(name).getOrElse { "Error: ${it.message}" }

    fun deleteWorkspaceFile(name: String) {
        viewModelScope.launch { workspaceRepo.deleteFile(name) }
    }

    fun addTask(title: String, details: String = "") {
        if (title.isBlank()) return
        viewModelScope.launch { workspaceRepo.addTask(title, details) }
    }

    fun toggleTask(taskId: String) {
        viewModelScope.launch { workspaceRepo.toggleTask(taskId) }
    }

    fun deleteTask(taskId: String) {
        viewModelScope.launch { workspaceRepo.deleteTask(taskId) }
    }

    fun clearCompletedTasks() {
        viewModelScope.launch { workspaceRepo.clearCompletedTasks() }
    }
}

# Forge AI Phase 2.3

## Findings and changes

- The chat label defaulted to Connecting before a provider was known. Kado already had an application-scoped client, a mutex around token refresh, expiry checks, a bounded 401 retry and Retry-After handling. OAuth and inference now share a pool, omitted refresh tokens preserve the previous grant, and transport events distinguish new connections from reuse. Streaming accepts split JSON data and rejects incomplete events.
- The enabled flag ran advanced preparation for every turn. The disabled path could trigger research on ordinary prompts. AUTO now routes locally, OFF bypasses advanced evaluation, and ON runs advanced preparation. The chat chip cycles modes. Existing disabled preferences stay disabled. Explicit Agent work retains tool permissions and checkpointing in every mode.
- Startup and unrelated Agent requests could initiate discovery. Chat now discovers up to two expired MCP catalogs on explicit MCP requests, serializes discovery, checks expiry and filters tools before exposure and after approval. Web off excludes remote MCP from chat. Workspace selection includes combined directory, file, edit and archive requests. Ambiguous tool names and skill aliases fail closed.
- A rigid sentence grammar missed valid sales questions. Labeled rates, currency, number grouping, synonyms and discount follow-ups use BigDecimal. Required outcomes are ₹62.40 profit (2.6%) and ₹91.50 loss (3.8125%). Unsupported calculations can retain a model answer with an uncertainty note. Contradictory totals receive a clarification.
- Two exact-text gates rejected paraphrases. Conservative grammatical normalization now preserves ordered names, numbers and negations. Claims are checked individually against cited sources, including labeled dates. Missing topics, disabled Web, conflicting sources, unavailable results and search failures have distinct responses. Shared URLs retain public HTTPS, DNS and redirect checks. Metadata and bounded product search provide fallbacks.
- Navigation errors could report success. Disabled or detached elements now fail and typing invalidates prior observations. Reloading a checkpoint marks interrupted outcomes for review. Verified consecutive writes can reuse their recorded result. Dev Team replay protection now applies independently of Cortex.

## Modified source files and symbols

Paths relative to `app/src/main/java/com/forge/ai/`.

| File | Functions or declarations |
|---|---|
| MainActivity.kt | ForgeRootApp |
| ui/screens/ChatScreen.kt | ChatScreen |
| ui/state/ForgeViewModel.kt | init, cycleCortex, setCortex, setMode, discoverMcpServerTools, discoverLocked, teamTools, startTeamTask, resumeTeamTask, runGeneration. Removed startup discoverEnabledMcpServers |
| domain/model/AgentModels.kt | ForgeSettings |
| data/local/SettingsRepository.kt | Keys, settingsFlow, updateSettings |
| data/local/ChatHistoryRepository.kt | loadFromDisk, persist |
| data/local/WorkspaceRepository.kt | writeFile |
| data/remote/KadoAuthManager.kt | constructor, accessToken, exchange |
| data/remote/KadoClient.kt | constructor, connectStart, connectionAcquired, streamChat, withInferenceResponse |
| data/remote/McpClient.kt | discoverTools, postJsonRpc |
| domain/cortex/CortexEngine.kt | IntentAnalyzer.advanced, analyze |
| domain/cortex/ContextAnalyzer.kt | ReasoningBudget.allocate, ContextAnalyzer.memory, CortexDiagnostics.onTransport |
| domain/cortex/AdvancedTurn.kt | CortexEngine.advanced, AdvancedTurn.guard |
| domain/cortex/MathVerificationEngine.kt | saleTerms, calculate |
| domain/cortex/Verification.kt | EvidenceVerifier.inspect, canonical, check, ResponseValidator.conflicting, validate |
| domain/cortex/ToolSelector.kt | select, permitted |
| domain/agent/McpAgentLoop.kt | runWithMcpTools, buildToolDefinitions |
| domain/team/ForgeTeamOrchestrator.kt | resumeTask, runSingleAgentStep |
| domain/tools/WorkspaceTools.kt | WriteFileTool.execute |
| domain/tools/SkillTools.kt | UseSkillTool.execute |
| domain/tools/WebBrowserHelper.kt | extractUrlsFromPrompt, productQuery, extractReadableText |
| domain/tools/LiveWebSearchEngine.kt | searchAndRead, searchDuckDuckGo, searchWikipedia |
| browser/BrowserToolRegistry.kt | BrowserNavigateTool.execute |
| browser/DomBridgeScripts.kt | clickScript |
| browser/WebViewBrowserEngine.kt | type |

Added `app/src/test/java/com/forge/ai/Phase23Test.kt` covering routing, sale, claims, tools, links, interruptedCheckpoint and contradictionAndRecovery. Updated PHASE_2_3_BACKLOG.md and this report.

## Limits

Evidence matching covers selected constructions. It cannot establish general entailment, detect every conflict or guarantee freshness without reliable dates. Unsupported calculations and ambiguous instructions still depend on Kado. Products behind authentication or dynamic pages can remain unreadable. Browser isolation remains in place. Uncertain side effects require manual review. No shell, provider or execution runtime was added.

Live Kado, MCP OAuth, external search, product links, physical-device UI and process death, network latency, battery usage and deployed Dev Team execution are NOT TESTED.

## Validation

Focused offline run passed 50 tests before adding the restart test. No test expectations changed.

Full offline `:app:testDebugUnitTest` passed 108 tests, zero failures, errors or skips. The suite ran the existing benchmark once. Its CSV records 106/110 in the advanced column (still labeled 2.2), including a verified pass for case 95. The benchmark asserts row count separately from individual outcomes. Case 92 missed a contradiction and 102, 103 and 108 emitted an extra retry status. Subsequent changes check direct answers for contradictions and deliver reconnecting status through the transport callback. The 110-case benchmark was not repeated.

Targeted follow-up ran four tests. Routing, claims and retry boundaries passed. The new test exposed a one-call budget when real request accounting was simulated. Standard advanced direct turns now permit one transient retry before output or tool activity. The two affected tests passed on rerun, covering case 92 and the three recovery inputs. No full-suite or benchmark rerun after those fixes.

## APK

`/data/user/0/ai.antigem/files/home/projects/ForgeAI/app/build/outputs/apk/debug/app-debug.apk`

`gradle --offline :app:assembleDebug` succeeded in 48 seconds. Debug APK size 34,224,158 bytes.

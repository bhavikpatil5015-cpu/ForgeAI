package com.forge.ai.ui.screens

import android.app.Activity
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Menu
import androidx.compose.animation.animateContentSize
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Sell
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.layout.onSizeChanged
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.forge.ai.browser.BrowserConfirmationRequest
import com.forge.ai.domain.model.ForgeMode
import com.forge.ai.domain.model.ForgeSettings
import com.forge.ai.domain.model.McpPendingApproval
import com.forge.ai.domain.model.MessageRole
import com.forge.ai.platform.AttachmentHelper
import com.forge.ai.platform.AttachmentItem
import com.forge.ai.platform.ForgePermissionType
import com.forge.ai.platform.ForgeSpeechRecognizer
import com.forge.ai.platform.PermissionHelper
import com.forge.ai.platform.PermissionRationaleSheet
import com.forge.ai.platform.PermissionRationaleState
import com.forge.ai.domain.tools.WebPageSource
import com.forge.ai.ui.components.AttachmentSheet
import com.forge.ai.ui.components.ForgeSpark
import com.forge.ai.ui.components.LiveVoiceWaveform
import com.forge.ai.ui.components.MessageBubble
import com.forge.ai.ui.components.formatShortModelLabel
import com.forge.ai.ui.components.SafeInAppBrowserDialog
import com.forge.ai.ui.state.ChatUiState
import com.forge.ai.ui.theme.ForgeBlue
import com.forge.ai.ui.theme.ForgeBackground
import com.forge.ai.ui.theme.ForgeError
import com.forge.ai.ui.theme.ForgeHairline
import com.forge.ai.ui.theme.ForgeMotion
import com.forge.ai.ui.theme.ForgeSurface
import com.forge.ai.ui.theme.ForgeSurfaceVariant
import com.forge.ai.ui.theme.ForgeTextMuted
import com.forge.ai.ui.theme.ForgeTextPrimary
import com.forge.ai.ui.theme.ForgeTextSecondary
import com.forge.ai.ui.theme.ForgeWarning
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import com.forge.ai.ui.components.forgePress
import com.forge.ai.ui.theme.ForgeAppearance
import com.forge.ai.ui.theme.ForgeStar
import com.forge.ai.ui.theme.ForgeHorizon
import com.forge.ai.ui.theme.forgeBackdrop
import com.forge.ai.ui.theme.forgeGlass
import androidx.compose.foundation.layout.heightIn
import com.forge.ai.ui.components.ForgeRoundAction
import com.forge.ai.ui.components.ForgeDropdownMenu
import androidx.compose.foundation.border
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    uiState: ChatUiState,
    settings: ForgeSettings,
    kadoConnected: Boolean = false,
    onSetMode: (ForgeMode) -> Unit = {},
    isOnline: Boolean = true,
    activeWebView: WebView? = null,
    pendingConfirmation: BrowserConfirmationRequest? = null,
    onResolveConfirmation: (Boolean) -> Unit = {},
    pendingMcpApproval: McpPendingApproval? = null,
    onResolveMcpApproval: (String, Boolean) -> Unit = { _, _ -> },
    onChooseCortex: (String) -> Unit = {},
    onRenameChat: () -> Unit = {},
    onPinChat: () -> Unit = {},
    onCycleTools:()->Unit={},
    onToggleWebAccess: () -> Unit = {},
    onRememberMessage: (String) -> Unit = {},
    onOpenDrawer: () -> Unit,
    onSearchChats: () -> Unit = onOpenDrawer,
    onOpenSettings: () -> Unit,
    onConfigureApiKey: () -> Unit,
    onNewChat: () -> Unit,
    onSendMessage: (String, List<String>, List<java.io.File>) -> Unit,
    onToggleLiveVoiceMode: (Boolean) -> Unit = {},
    onRegenerate: () -> Unit,
    onStopGeneration: () -> Unit,
    onPauseDevelopment: () -> Unit = {},
    onResumeDevelopment: () -> Unit = {}
) {
    var inputText by rememberSaveable(uiState.currentSession.id) { mutableStateOf("") }
    val composerFocus = remember { FocusRequester() }
    fun startPrompt(prompt: String) {
        inputText = prompt
        composerFocus.requestFocus()
    }
    val attachments = remember(uiState.currentSession.id,uiState.isAgentMode) { mutableStateListOf<AttachmentItem>() }
    var showAttachSheet by remember { mutableStateOf(false) }
    var showBrowserPreview by remember { mutableStateOf(false) }
    var inspectWebSource by remember { mutableStateOf<WebPageSource?>(null) }
    var isListeningVoice by remember { mutableStateOf(false) }
    var voiceError by remember { mutableStateOf<String?>(null) }
    var speakingMessageId by remember { mutableStateOf<String?>(null) }
    var lastAutoSpokenId by remember { mutableStateOf<String?>(null) }
    var rationaleState by remember { mutableStateOf<PermissionRationaleState?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var pendingLocationPrompt by remember(uiState.currentSession.id) { mutableStateOf<String?>(null) }
    var pendingLocationImages by remember(uiState.currentSession.id) { mutableStateOf<List<String>>(emptyList()) }
    var pendingActivityExport by remember { mutableStateOf("") }

    val listState = androidx.compose.runtime.key(uiState.currentSession.id) { rememberLazyListState() }
    val snackbarHostState = remember { SnackbarHostState() }
    var conversationMenu by remember { mutableStateOf(false) }
    var modelMenu by remember { mutableStateOf(false) }

    var cortexMenu by remember { mutableStateOf(false) }
    var capabilityMenu by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    val activityExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val content = pendingActivityExport
        pendingActivityExport = ""
        if (uri != null) scope.launch {
            try {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    check(content.isNotEmpty())
                    checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use { it.write(content) }
                }
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (_: Exception) { snackbarHostState.showSnackbar("Could not export activity") }
        }
    }
    val messages = uiState.currentSession.messages
    val latestResponse = messages.lastOrNull { it.role == MessageRole.ASSISTANT }
    val mode = uiState.currentSession.mode
    val isHome = messages.isEmpty()
    val liveVoiceActive by rememberUpdatedState(settings.liveVoiceMode)
    val isGeneratingLatest by rememberUpdatedState(uiState.isGenerating)
    var autoResumeListenTrigger by remember { mutableStateOf(0) }

    // TextToSpeech with live play/stop tracking + Live Voice auto-resume
    var ttsReady by remember { mutableStateOf(false) }
    val tts = remember {
        var instance: TextToSpeech? = null
        instance = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                instance?.language = Locale.getDefault()
                instance?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        speakingMessageId = utteranceId
                    }
                    override fun onDone(utteranceId: String?) {
                        if (speakingMessageId == utteranceId) speakingMessageId = null
                        if (liveVoiceActive && !isGeneratingLatest) {
                            Handler(Looper.getMainLooper()).post {
                                autoResumeListenTrigger++
                            }
                        }
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        if (speakingMessageId == utteranceId) speakingMessageId = null
                    }
                })
                ttsReady = true
            }
        }
        instance
    }
    DisposableEffect(Unit) {
        onDispose {
            tts.stop()
            tts.shutdown()
        }
    }

    val dispatchPromptRef = remember { mutableStateOf<(String) -> Unit>({}) }
    val speechRecognizer = remember(uiState.currentSession.id) {
        ForgeSpeechRecognizer(
            context = context,
            onPartialResult = { partial ->
                if (speakingMessageId != null) {
                    tts.stop()
                    speakingMessageId = null
                }
                inputText = partial
                voiceError = null
            },
            onFinalResult = { finalTxt ->
                voiceError = null
                if (liveVoiceActive && finalTxt.isNotBlank() && !isGeneratingLatest) {
                    dispatchPromptRef.value(finalTxt)
                } else {
                    inputText = finalTxt
                }
            },
            onError = { err -> voiceError = err },
            onListeningChanged = { listening -> isListeningVoice = listening }
        )
    }
    DisposableEffect(speechRecognizer) {
        onDispose { speechRecognizer.stopListening() }
    }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        speechRecognizer.stopListening()
    }

    LaunchedEffect(autoResumeListenTrigger) {
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) && autoResumeListenTrigger > 0 && settings.liveVoiceMode && !uiState.isGenerating &&
            PermissionHelper.isGranted(context, ForgePermissionType.MICROPHONE)
        ) {
            speechRecognizer.startListening()
        }
    }

    val lastMsg = messages.lastOrNull()
    LaunchedEffect(lastMsg?.id, lastMsg?.isStreaming, settings.liveVoiceMode, ttsReady) {
        if (settings.liveVoiceMode && ttsReady && lastMsg != null &&
            lastMsg.role == MessageRole.ASSISTANT && !lastMsg.isStreaming &&
            !lastMsg.isError && lastMsg.content.isNotBlank() && lastMsg.id != lastAutoSpokenId
        ) {
            lastAutoSpokenId = lastMsg.id
            val cleanSpeech = cleanTextForSpeech(lastMsg.content)
            if (cleanSpeech.isNotBlank()) {
                speakingMessageId = lastMsg.id
                tts.speak(cleanSpeech, TextToSpeech.QUEUE_FLUSH, null, lastMsg.id)
            }
        }
    }

    // Real file / camera / media launchers
    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            scope.launch {
                attachments.add(AttachmentHelper.readAttachment(context, uri))
            }
        }
    }

    val mediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                attachments.add(AttachmentHelper.readAttachment(context, uri))
            }
        }
    }

    val docsPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                uris.take(4).forEach { uri ->
                    val item = AttachmentHelper.readAttachment(context, uri)
                    val copied = AttachmentHelper.copyToWorkspaceUploads(context, uri, item.name,uiState.isAgentMode)
                    if(copied==null) snackbarHostState.showSnackbar("Could not import file (25 MB limit)")
                    else attachments.add(if(uiState.isAgentMode) item.copy(taskFile=copied,textSnippet=null,imageDataUri=null)
                        else item.copy(workspaceRelPath="uploads/"+copied.parentFile!!.name+"/"+copied.name))
                }
            }
        }
    }

    // Contextual runtime permission launchers
    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results.values.any { it }) {
            speechRecognizer.startListening()
        } else {
            val permanent = !PermissionHelper.shouldShowRationale(activity, ForgePermissionType.MICROPHONE)
            rationaleState = PermissionRationaleState(ForgePermissionType.MICROPHONE, permanent)
        }
    }

    val cameraPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results.values.any { it }) {
            val uri = AttachmentHelper.createCameraUri(context)
            pendingCameraUri = uri
            takePictureLauncher.launch(uri)
        } else {
            val permanent = !PermissionHelper.shouldShowRationale(activity, ForgePermissionType.CAMERA)
            rationaleState = PermissionRationaleState(ForgePermissionType.CAMERA, permanent)
        }
    }

    val locationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val pending = pendingLocationPrompt
        val pendingImgs = pendingLocationImages
        pendingLocationPrompt = null
        pendingLocationImages = emptyList()
        if (results.values.any { it }) {
            if (!pending.isNullOrBlank() || pendingImgs.isNotEmpty()) {
                onSendMessage(pending.orEmpty(), pendingImgs, emptyList())
            }
        } else {
            val permanent = !PermissionHelper.shouldShowRationale(activity, ForgePermissionType.LOCATION)
            rationaleState = PermissionRationaleState(ForgePermissionType.LOCATION, permanent)
            if (!pending.isNullOrBlank() || pendingImgs.isNotEmpty()) {
                onSendMessage(pending.orEmpty(), pendingImgs, emptyList())
            }
        }
    }

    fun dispatchPrompt(raw: String) {
        val trimmed = raw.trim()
        if (isGeneratingLatest || pendingLocationPrompt != null || (trimmed.isEmpty() && attachments.isEmpty())) return

        if (speakingMessageId != null) {
            tts.stop()
            speakingMessageId = null
        }

        val staged=attachments.mapNotNull { it.taskFile }
        if(uiState.isAgentMode && (staged.isNotEmpty() || com.forge.ai.domain.runtime.TaskCommands.requested(trimmed))) {
            if(staged.size!=attachments.size || staged.size>4) {
                scope.launch { snackbarHostState.showSnackbar("Send up to four project documents separately from images.") }
                return
            }
            onSendMessage(raw.trimStart(),emptyList(),staged)
            attachments.clear()
            inputText=""
            return
        }
        val imageUris = attachments.mapNotNull { it.imageDataUri }
        val nonImageAttachments = attachments.filter { it.imageDataUri == null }
        val payload = buildString {
            nonImageAttachments.forEach { item ->
                val displayPath = item.workspaceRelPath ?: item.name
                appendLine("[Attached: $displayPath (${item.formattedSize})]")
                if (!item.textSnippet.isNullOrBlank()) {
                    appendLine(item.textSnippet.take(3500))
                }
            }
            if (trimmed.isNotEmpty()) append(trimmed)
        }.trim()

        attachments.clear()
        inputText = ""
        voiceError = null

        val needsLocation = listOf("nearby", "near me", "directions", "route", "distance")
            .any { trimmed.lowercase().contains(it) }
        if (needsLocation && !PermissionHelper.isGranted(context, ForgePermissionType.LOCATION)) {
            pendingLocationPrompt = payload
            pendingLocationImages = imageUris
            locationPermLauncher.launch(ForgePermissionType.LOCATION.permissions)
            return
        }
        onSendMessage(payload, imageUris,emptyList())
    }
    dispatchPromptRef.value = ::dispatchPrompt

    // A single tall reply can span several screens. Track distance, not just item indices.
    var headerPixels by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val headerPadding = with(LocalDensity.current) { maxOf(72.dp, headerPixels.toDp() + 8.dp) }
    val threshold=with(LocalDensity.current) { 64.dp.roundToPx() }
    var follow by rememberSaveable(uiState.currentSession.id) { mutableStateOf(true) }
    val lastIndex=messages.lastIndex
    val near by remember(listState,threshold) {
        derivedStateOf {
            val layout=listState.layoutInfo
            val tail=layout.visibleItemsInfo.lastOrNull()
            !listState.canScrollForward || (tail!=null && nearTail(tail.index,layout.totalItemsCount,
                tail.offset+tail.size-layout.viewportEndOffset,threshold))
        }
    }
    LaunchedEffect(listState,uiState.currentSession.id) {
        snapshotFlow { listState.isScrollInProgress to near }.collect { (scrolling,close) ->
            if(scrolling) follow=close
        }
    }
    LaunchedEffect(uiState.currentSession.id,lastIndex,uiState.isGenerating) {
        if(lastIndex>=0 && follow && !listState.isScrollInProgress) listState.requestScrollToItem(lastIndex+1)
    }
    LaunchedEffect(uiState.currentSession.id,uiState.isGenerating) {
        if(!uiState.isGenerating) return@LaunchedEffect
        snapshotFlow {
            val layout=listState.layoutInfo
            val tail=layout.visibleItemsInfo.lastOrNull()
            if(!follow || listState.isScrollInProgress || tail==null) 0
            else if(tail.index<layout.totalItemsCount-1) layout.totalItemsCount-1 else 0
        }.collect { end ->
            if(end>0 && follow && !listState.isScrollInProgress) listState.requestScrollToItem(end)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .forgeBackdrop()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Column(modifier = Modifier.align(Alignment.TopCenter).widthIn(max = 920.dp).fillMaxSize()) {
            uiState.storageError?.let { error ->
                Text(error, color = ForgeError, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
            }
            AnimatedVisibility(visible = !isOnline) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = ForgeWarning.copy(alpha = 0.14f),
                        border = BorderStroke(0.5.dp, ForgeWarning.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = "Offline • Check connection",
                            style = MaterialTheme.typography.labelSmall,
                            color = ForgeWarning,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            // Open Canvas Body
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()

            ) {
                if (isHome) {
                    ForgeHorizon(Modifier.fillMaxWidth().height(235.dp))
                    Column(
                        Modifier.fillMaxSize().padding(top = 64.dp).verticalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (ForgeAppearance.showWelcome) {
                            ForgeStar(Modifier.size(108.dp))
                            Text(
                                "How can I help you today?",
                                modifier = Modifier.widthIn(max = 270.dp),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            Spacer(Modifier.height(24.dp))
                        }
                        if (inputText.isBlank()) Row(Modifier.widthIn(max = 420.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            PromptChip(Icons.Outlined.Code, "Code", Modifier.weight(1f)) { startPrompt("Help me write code for ") }
                            PromptChip(Icons.Outlined.Layers, "Build", Modifier.weight(1f)) { startPrompt("Help me build ") }
                            PromptChip(Icons.Outlined.BarChart, "Analyze", Modifier.weight(1f)) { startPrompt("Help me analyze ") }
                            PromptChip(Icons.Outlined.Search, "Research", Modifier.weight(1f)) { startPrompt("Help me research ") }
                        }
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(start=16.dp,end=16.dp,top=headerPadding,bottom=10.dp),
                        verticalArrangement = Arrangement.spacedBy(if(ForgeAppearance.compact) 4.dp else 10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        val lastAssistantId = messages.lastOrNull { it.role == MessageRole.ASSISTANT }?.id
                        itemsIndexed(messages, key = { _, msg -> msg.id }, contentType = { _, msg -> msg.role }) { _, msg ->
                            if(msg.taskOnly && msg.role==MessageRole.ASSISTANT) com.forge.ai.ui.components.TaskBubble(msg,if(msg.isStreaming) uiState.agentStatus else null)
                            else MessageBubble(
                                message = msg,
                                isLastAssistantMessage = msg.id == lastAssistantId && !uiState.isGenerating,
                                agentStatusText = if(msg.isStreaming) uiState.agentStatus else null,
                                isSpeakingThisMessage = speakingMessageId == msg.id,
                                hasLiveBrowserPreview = activeWebView != null,
                                onOpenBrowserPreview = { showBrowserPreview = true },
                                onExportActivity = { content -> pendingActivityExport = content; activityExporter.launch("forge-activity.txt") },
                                onReadAloudToggle = if (ttsReady) { text ->
                                    if (speakingMessageId == msg.id) {
                                        tts.stop()
                                        speakingMessageId = null
                                    } else {
                                        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, msg.id)
                                    }
                                } else null,
                                onRegenerate = onRegenerate,
                                onConfigureApiKey = onConfigureApiKey,
                                onRememberMessage = { text ->
                                    onRememberMessage(text)
                                    scope.launch { snackbarHostState.showSnackbar("Saved to Memory") }
                                },
                                onOpenCitation = { cit ->
                                    inspectWebSource = WebPageSource(cit.url, cit.title, cit.snippet)
                                }
                            )
                        }
                        item(key="chat-tail") { Spacer(Modifier.height(1.dp)) }
                    }

                    androidx.compose.animation.AnimatedVisibility(
                        visible = !near,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 12.dp)
                            .wrapContentSize()
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = ForgeSurface,
                            border = BorderStroke(0.5.dp, ForgeHairline),
                            modifier = Modifier
                                .requiredSize(48.dp)
                                .clip(CircleShape)
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scope.launch {
                                        if (messages.isNotEmpty()) {
                                            if (com.forge.ai.ui.theme.ForgeMotion.isReducedMotion(context)) listState.scrollToItem(messages.size)
                                            else listState.animateScrollToItem(messages.size)
                                            follow=true
                                        }
                                    }
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.KeyboardArrowDown,
                                    contentDescription = "Scroll to bottom",
                                    tint = ForgeBlue,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
                val scrolled by remember(listState,isHome) { derivedStateOf { !isHome && listState.canScrollBackward } }
                val headerColor by androidx.compose.animation.animateColorAsState(
                    ForgeBackground.copy(alpha = if (scrolled) .96f else 0f), label = "Header")
                Row(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth().onSizeChanged { headerPixels = it.height }.background(headerColor)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ForgeRoundAction(Icons.Outlined.Menu, "Open sidebar", action = onOpenDrawer)
                    ForgeStar(Modifier.size(26.dp))
                    Column(Modifier.weight(1f).heightIn(min = 48.dp).clickable(enabled = !isHome) { modelMenu = true }.padding(start = 3.dp), verticalArrangement = Arrangement.Center) {
                        Text("Forge AI", maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        if (!isHome) Text(
                            uiState.currentSession.title.takeIf { it.isNotBlank() && it != "New chat" }
                                ?: latestResponse?.inferenceLabel?.let { formatShortModelLabel(it.substringAfter(" · ", it)) }
                                    ?.takeIf { it.isNotBlank() } ?: "Kado",
                            style = MaterialTheme.typography.labelSmall, color = ForgeTextMuted,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (isHome) ForgeRoundAction(Icons.Outlined.Search, "Search chats", action = onSearchChats)
                    ForgeRoundAction(Icons.Outlined.EditNote, "New chat", action = onNewChat)
                    if (!isHome) Box {
                        ForgeRoundAction(Icons.Outlined.MoreVert, "Conversation menu") { conversationMenu = true }
                        ForgeDropdownMenu(conversationMenu,{ conversationMenu=false }) {
                            DropdownMenuItem({ Text("Rename") },{ conversationMenu=false; onRenameChat() },enabled=!uiState.isGenerating)
                            DropdownMenuItem({ Text(if(uiState.currentSession.isPinned) "Unpin" else "Pin chat") },
                                { conversationMenu=false; onPinChat() },enabled=!uiState.isGenerating)
                            DropdownMenuItem({ Text("Settings") },{ conversationMenu=false; onOpenSettings() })
                        }
                    }
                }
            }

            if(pendingMcpApproval?.serverName=="Task approval") {
                if(uiState.isAgentMode && pendingMcpApproval.agentSessionId==uiState.currentSession.id)
                    com.forge.ai.ui.components.TaskApproval(pendingMcpApproval,onResolveMcpApproval)
            } else pendingMcpApproval?.let { req ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = ForgeSurface,
                    border = BorderStroke(0.8.dp, ForgeBlue.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "${req.serverName} • ${req.toolName}",
                            style = MaterialTheme.typography.labelLarge,
                            color = ForgeBlue,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (req.argumentsJson.isNotBlank()) {
                            Text(
                                text = if(req.serverName=="Workspace modification") req.argumentsJson else req.argumentsJson.take(160),
                                modifier = Modifier.heightIn(max=240.dp).verticalScroll(rememberScrollState()),
                                style = MaterialTheme.typography.bodySmall,
                                color = ForgeTextSecondary,
                                maxLines = if(req.serverName=="Workspace modification") Int.MAX_VALUE else 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ForgeBlue,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onResolveMcpApproval(pendingMcpApproval.requestId, true)
                                    }
                            ) {
                                Text(
                                    text = "Allow Once",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = ForgeBackground,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ForgeBackground,
                                border = BorderStroke(0.5.dp, ForgeHairline),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onResolveMcpApproval(pendingMcpApproval.requestId, false)
                                    }
                            ) {
                                Text(
                                    text = "Deny",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ForgeError,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Voice error whisper if offline / no match
            AnimatedVisibility(visible = voiceError != null) {
                Text(
                    text = voiceError.orEmpty(),
                    style = MaterialTheme.typography.labelMedium,
                    color = ForgeError,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 4.dp)
                )
            }

            // Horizontal Attachment Preview Strip
            AnimatedVisibility(visible = attachments.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    attachments.forEach { item ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = ForgeSurface,
                            border = BorderStroke(0.5.dp, ForgeHairline)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                com.forge.ai.ui.components.AttachmentPreview(item)
                                Spacer(Modifier.width(7.dp))
                                Column {
                                    Text(
                                        text = item.name,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ForgeTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.width(110.dp)
                                    )
                                    Text(
                                        text = item.textSnippet?.take(80)?.replace('\n',' ')?.ifBlank { null }
                                            ?: if(item.imageDataUri!=null || item.taskFile!=null) item.formattedSize else "File reference · ${item.formattedSize}",
                                        maxLines=1,overflow=TextOverflow.Ellipsis,modifier=Modifier.width(116.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ForgeTextMuted
                                    )
                                }
                                Spacer(Modifier.width(6.dp))
                                IconButton({attachments.remove(item)}) { Icon(Icons.Outlined.Close,"Remove ${item.name}",Modifier.size(18.dp)) }
                            }
                        }
                    }
                }
            }

            if (uiState.isAgentMode) {
                Box(Modifier.fillMaxWidth().padding(end = 12.dp), contentAlignment = Alignment.CenterEnd) {
                    if (uiState.isGenerating || uiState.developmentPaused) {
                        TextButton(onClick = if (uiState.developmentPaused) onResumeDevelopment else onPauseDevelopment) {
                            Text(if (uiState.developmentPaused) "Resume" else "Pause")
                        }
                    } else com.forge.ai.ui.components.TaskSettings { inputText = it }
                }
            }
            ChatComposerSurface {
                        Box(Modifier.fillMaxWidth().padding(start=16.dp,end=16.dp,top=14.dp,bottom=6.dp).heightIn(min=36.dp),
                            contentAlignment=Alignment.TopStart) {
                            if (inputText.isEmpty()) {
                                Text(
                                    text = if (isListeningVoice) "Listening..."
                                    else if (uiState.isAgentMode) "Describe a task…" else "Message Forge AI…",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (isListeningVoice) ForgeBlue else ForgeTextMuted
                                )
                            }
                            BasicTextField(
                                value = inputText,
                                onValueChange = { inputText = it },
                                textStyle = MaterialTheme.typography.bodyLarge.copy(color = ForgeTextPrimary),
                                cursorBrush = SolidColor(ForgeBlue),
                                maxLines = 5,
                                modifier = Modifier.fillMaxWidth().focusRequester(composerFocus)
                            )
                        }
                        val voiceAvailable=remember(speechRecognizer) { speechRecognizer.isAvailable() }
                        Row(Modifier.fillMaxWidth().padding(start=6.dp,end=8.dp,bottom=6.dp),verticalAlignment=Alignment.CenterVertically) {
                            Box {
                        IconButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                showAttachSheet = true
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Add,
                                contentDescription = "Attach",
                                tint = ForgeTextSecondary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                                AttachmentSheet(expanded=showAttachSheet,
            onDismiss = { showAttachSheet = false },
            onTakePhoto = {
                if (PermissionHelper.isGranted(context, ForgePermissionType.CAMERA)) {
                    val uri = AttachmentHelper.createCameraUri(context)
                    pendingCameraUri = uri
                    takePictureLauncher.launch(uri)
                } else {
                    cameraPermLauncher.launch(ForgePermissionType.CAMERA.permissions)
                }
            },
            onPickMedia = {
                mediaPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
                                    onPickDocuments={docsPickerLauncher.launch(arrayOf("text/*","application/json","application/xml"))},
                                    onPickFiles={docsPickerLauncher.launch(arrayOf("*/*"))})
                            }
                        Box {
                            val active=uiState.webAccessEnabled && settings.toolsAccess!="Off"
                            IconButton({capabilityMenu=true}) {
                                BadgedBox(badge={ if(active || settings.cortexMode!="AUTO") Badge(containerColor=ForgeBlue) }) {
                                    Icon(Icons.Outlined.Tune,"Capabilities · Cortex ${settings.cortexMode} · Web ${if(active) "on" else "off"} · Tools ${settings.toolsAccess}")
                                }
                            }
                            ForgeDropdownMenu(capabilityMenu,{capabilityMenu=false;cortexMenu=false}) {
                                listOf(ForgeMode.ASSISTANT to "Assistant", ForgeMode.AGENT to "Agent Mode").forEach { (value, label) ->
                                    DropdownMenuItem({ Text(label) }, {
                                        capabilityMenu = false
                                        onSetMode(value)
                                    }, enabled = !uiState.isGenerating,
                                        trailingIcon = { if (value == mode) Icon(Icons.Outlined.Check, null) })
                                }
                                HorizontalDivider()

                                if(cortexMenu) {
                                    DropdownMenuItem({Text("Forge Cortex")},{cortexMenu=false},leadingIcon={Icon(Icons.Outlined.ChevronLeft,"Back")})
                                    listOf("Auto","Off","On").forEach { name ->
                                        DropdownMenuItem({Text(name)},{onChooseCortex(name.uppercase());cortexMenu=false},
                                            trailingIcon={if(name.uppercase()==settings.cortexMode) Icon(Icons.Outlined.Check,null)})
                                    }
                                } else {
                                    DropdownMenuItem({Text("Cortex · "+settings.cortexMode.lowercase().replaceFirstChar { it.uppercase() })},
                                        {cortexMenu=true},leadingIcon={Icon(Icons.Outlined.Psychology,null)},trailingIcon={Icon(Icons.Outlined.ChevronRight,null)})
                                    DropdownMenuItem({Text("Web")},onToggleWebAccess,enabled=settings.toolsAccess!="Off" && !uiState.isGenerating,
                                        leadingIcon={Icon(Icons.Outlined.Language,null)},trailingIcon={Switch(active,null,enabled=settings.toolsAccess!="Off")})
                                    DropdownMenuItem({Text("Tools · "+settings.toolsAccess)},onCycleTools,enabled=!uiState.isGenerating,
                                        leadingIcon={Icon(Icons.Outlined.Security,null)},trailingIcon={Icon(Icons.Outlined.Sync,"Cycle tool access")})
                                    if(voiceAvailable && ttsReady) DropdownMenuItem({Text("Live voice")},{
                                        if(settings.liveVoiceMode) {tts.stop();speakingMessageId=null;speechRecognizer.stopListening()}
                                        onToggleLiveVoiceMode(!settings.liveVoiceMode)
                                    },leadingIcon={Icon(Icons.Outlined.Headphones,null)},trailingIcon={Switch(settings.liveVoiceMode,null)})
                                    if(uiState.webSources.isNotEmpty()) {
                                        HorizontalDivider()
                                        uiState.webSources.forEach { src ->
                                            DropdownMenuItem({Text(src.title,Modifier.widthIn(max=200.dp),maxLines=1,overflow=TextOverflow.Ellipsis)},
                                                {capabilityMenu=false;inspectWebSource=src})
                                        }
                                    }
                                }
                            }
                        }
                Box {
                    Row(
                        Modifier.heightIn(min = 48.dp).forgeGlass(CircleShape)
                            .forgePress { modelMenu = true }.padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ForgeStar(Modifier.size(17.dp))
                        Text("Kado",style=MaterialTheme.typography.labelLarge)
                        Icon(Icons.Outlined.ExpandMore,"Model options",Modifier.size(18.dp))
                    }
                }
                if (modelMenu) {
                    ModalBottomSheet(
                        onDismissRequest = { modelMenu = false },
                        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
                        containerColor = ForgeSurface
                    ) {
                        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Model", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                                IconButton({ modelMenu = false }) { Icon(Icons.Outlined.Close, "Close model panel") }
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(Modifier.fillMaxWidth().forgeGlass(RoundedCornerShape(18.dp)).padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                ForgeStar(Modifier.size(38.dp))
                                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                    Text("Kado", style = MaterialTheme.typography.titleMedium)
                                    Text(if (kadoConnected) "Default provider" else "Sign in required",
                                        style = MaterialTheme.typography.bodySmall, color = ForgeTextMuted)
                                }
                                if (!kadoConnected) {
                                    TextButton({ modelMenu = false; onConfigureApiKey() }) { Text("Connect") }
                                } else Icon(Icons.Outlined.Check, "Selected", tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
                            Spacer(Modifier.weight(1f))
                            if(voiceAvailable && !uiState.isGenerating && !isListeningVoice) {
                                IconButton(
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        if (speakingMessageId != null) {
                                            tts.stop()
                                            speakingMessageId = null
                                        }
                                        if (PermissionHelper.isGranted(context, ForgePermissionType.MICROPHONE)) {
                                            speechRecognizer.startListening()
                                        } else {
                                            micPermLauncher.launch(ForgePermissionType.MICROPHONE.permissions)
                                        }
                                    },
                                ) { Icon(Icons.Outlined.GraphicEq,"Voice input",tint=if(settings.liveVoiceMode) ForgeBlue else ForgeTextSecondary) }
                            }
                        if (isListeningVoice) {
                            LiveVoiceWaveform(modifier = Modifier.padding(end = 8.dp))
                        }

                        AnimatedContent(
                            targetState = when {
                                uiState.isGenerating -> 2
                                isListeningVoice -> 3
                                inputText.isNotBlank() || attachments.isNotEmpty() -> 1
                                else -> 0
                            },
                            transitionSpec = {
                                (fadeIn() + scaleIn(initialScale = 0.8f, animationSpec = spring(stiffness = Spring.StiffnessMedium)))
                                    .togetherWith(fadeOut() + scaleOut(targetScale = 0.8f))
                            },
                            label = "composer_action"
                        ) { state ->
                            when (state) {
                                2 -> FilledIconButton(
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onStopGeneration()
                                    },
                                    shape = CircleShape,
                                    colors = IconButtonDefaults.filledIconButtonColors(
                                        containerColor = ForgeSurfaceVariant,
                                        contentColor = ForgeTextPrimary
                                    ),
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Outlined.Stop, contentDescription = "Stop", modifier = Modifier.size(20.dp))
                                }
                                3 -> FilledIconButton(
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        speechRecognizer.stopListening()
                                    },
                                    shape = CircleShape,
                                    colors = IconButtonDefaults.filledIconButtonColors(
                                        containerColor = ForgeBlue,
                                        contentColor = Color(0xFF07192E)
                                    ),
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Outlined.Stop, contentDescription = "Stop voice", modifier = Modifier.size(20.dp))
                                }
                                1 -> FilledIconButton(
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        dispatchPrompt(inputText)
                                    },
                                    shape = CircleShape,
                                    colors = IconButtonDefaults.filledIconButtonColors(
                                        containerColor = ForgeBlue,
                                        contentColor = Color(0xFF07192E)
                                    ),
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Outlined.ArrowUpward, contentDescription = "Send", modifier = Modifier.size(20.dp))
                                }
                                else -> FilledIconButton({}, enabled = false, modifier = Modifier.size(48.dp),
                                    colors = IconButtonDefaults.filledIconButtonColors(
                                        disabledContainerColor = ForgeBlue.copy(alpha = .55f),
                                        disabledContentColor = Color.White
                                    )) {
                                    Icon(Icons.Outlined.ArrowUpward,"Send")
                                }
                            }
                        }
                    }
            }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 96.dp)
        )
    }

    inspectWebSource?.let { src ->
        SafeInAppBrowserDialog(
            url = src.url,
            title = src.title,
            onDismiss = { inspectWebSource = null }
        )
    }

    rationaleState?.let { state ->
        PermissionRationaleSheet(
            state = state,
            onDismiss = { rationaleState = null },
            onRetry = {
                rationaleState = null
                when (state.type) {
                    ForgePermissionType.MICROPHONE -> micPermLauncher.launch(state.type.permissions)
                    ForgePermissionType.CAMERA -> cameraPermLauncher.launch(state.type.permissions)
                    ForgePermissionType.LOCATION -> locationPermLauncher.launch(state.type.permissions)
                    ForgePermissionType.NOTIFICATIONS -> Unit
                }
            },
            onOpenSettings = {
                rationaleState = null
                PermissionHelper.openAppSettings(context)
            }
        )
    }

    if (pendingConfirmation != null) {
        AlertDialog(
            onDismissRequest = { onResolveConfirmation(false) },
            containerColor = ForgeSurface,
            title = { Text(pendingConfirmation.actionTitle, color = ForgeTextPrimary) },
            text = { Text(pendingConfirmation.details, color = ForgeTextSecondary) },
            dismissButton = {
                TextButton(onClick = { onResolveConfirmation(false) }) {
                    Text("Cancel", color = ForgeTextSecondary)
                }
            },
            confirmButton = {
                TextButton(onClick = { onResolveConfirmation(true) }) {
                    Text("Approve", color = ForgeBlue)
                }
            }
        )
    }

    if (showBrowserPreview && activeWebView != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showBrowserPreview = false },
            sheetState = sheetState,
            containerColor = ForgeSurface,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(520.dp)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "Live Browser View",
                    style = MaterialTheme.typography.titleMedium,
                    color = ForgeTextPrimary,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(0.5.dp, ForgeHairline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    androidx.compose.runtime.key(activeWebView) {
                        AndroidView(
                            factory = {
                                (activeWebView.parent as? ViewGroup)?.removeView(activeWebView)
                                activeWebView
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }
}

// A non-inline content boundary keeps the composer's register allocation
// separate from ChatScreen's launchers, state and conversation layout.
@Composable
private fun ChatComposerSurface(content: @Composable ColumnScope.() -> Unit) {
    Box(
        modifier = Modifier.fillMaxWidth().background(Color.Transparent)
            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().animateContentSize().forgeGlass(RoundedCornerShape(26.dp)),
            content = content
        )
    }
}

@Composable
private fun PromptChip(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier.forgeGlass(RoundedCornerShape(17.dp)).clickable(onClick = onClick)
            .heightIn(min = 72.dp).padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterVertically)
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
        Text(label, style = MaterialTheme.typography.labelSmall,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

internal fun nearTail(index:Int,total:Int,overflow:Int,threshold:Int):Boolean =
    index>=total-2 && overflow<=threshold

internal fun cleanTextForSpeech(raw: String): String = com.forge.ai.ui.components.stripThinkingTags(raw)
    .replace(Regex("```[\\s\\S]*?```"), " code block ")
    .replace(Regex("\\[([^\\]]+)]\\([^)]+\\)"), "$1")
    .replace(Regex("[`*_>#~]"), " ")
    .replace(Regex("\\s+"), " ")
    .trim()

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
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.forge.ai.ui.components.ForgeAmberSpark
import com.forge.ai.ui.components.LiveVoiceWaveform
import com.forge.ai.ui.components.MessageBubble
import com.forge.ai.ui.components.SafeInAppBrowserDialog
import com.forge.ai.ui.state.ChatUiState
import com.forge.ai.ui.theme.ElectricAmber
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
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.haze
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    uiState: ChatUiState,
    settings: ForgeSettings,
    isOnline: Boolean = true,
    activeWebView: WebView? = null,
    pendingConfirmation: BrowserConfirmationRequest? = null,
    onResolveConfirmation: (Boolean) -> Unit = {},
    pendingMcpApproval: McpPendingApproval? = null,
    onResolveMcpApproval: (Boolean) -> Unit = {},
    onToggleWebAccess: () -> Unit = {},
    onRememberMessage: (String) -> Unit = {},
    onOpenDrawer: () -> Unit,
    onOpenSettings: () -> Unit,
    onConfigureApiKey: () -> Unit,
    onNewChat: () -> Unit,
    onAttachFile: (filename: String, content: String) -> Unit,
    onSendMessage: (String, List<String>) -> Unit,
    onToggleLiveVoiceMode: (Boolean) -> Unit = {},
    onRegenerate: () -> Unit,
    onStopGeneration: () -> Unit
) {
    var inputText by rememberSaveable { mutableStateOf("") }
    val attachments = remember { mutableStateListOf<AttachmentItem>() }
    var showAttachSheet by remember { mutableStateOf(false) }
    var showBrowserPreview by remember { mutableStateOf(false) }
    var inspectWebSource by remember { mutableStateOf<WebPageSource?>(null) }
    var isListeningVoice by remember { mutableStateOf(false) }
    var voiceError by remember { mutableStateOf<String?>(null) }
    var speakingMessageId by remember { mutableStateOf<String?>(null) }
    var lastAutoSpokenId by remember { mutableStateOf<String?>(null) }
    var rationaleState by remember { mutableStateOf<PermissionRationaleState?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var pendingLocationPrompt by remember { mutableStateOf<String?>(null) }
    var pendingLocationImages by remember { mutableStateOf<List<String>>(emptyList()) }

    val listState = rememberLazyListState()
    val snackbarHostState = remember { SnackbarHostState() }
    val hazeState = remember { HazeState() }
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    val messages = uiState.currentSession.messages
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
    val speechRecognizer = remember {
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
    DisposableEffect(Unit) {
        onDispose { speechRecognizer.stopListening() }
    }

    LaunchedEffect(autoResumeListenTrigger) {
        if (autoResumeListenTrigger > 0 && settings.liveVoiceMode && !uiState.isGenerating &&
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
                    val copied = AttachmentHelper.copyToWorkspaceUploads(context, uri, item.name)
                    if (!item.textSnippet.isNullOrBlank()) {
                        onAttachFile(item.name, item.textSnippet)
                    }
                    attachments.add(
                        if (copied != null) item.copy(workspaceRelPath = "uploads/${copied.name}") else item
                    )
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
                onSendMessage(pending.orEmpty(), pendingImgs)
            }
        } else {
            val permanent = !PermissionHelper.shouldShowRationale(activity, ForgePermissionType.LOCATION)
            rationaleState = PermissionRationaleState(ForgePermissionType.LOCATION, permanent)
            if (!pending.isNullOrBlank() || pendingImgs.isNotEmpty()) {
                onSendMessage(pending.orEmpty(), pendingImgs)
            }
        }
    }

    fun dispatchPrompt(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() && attachments.isEmpty()) return

        if (speakingMessageId != null) {
            tts.stop()
            speakingMessageId = null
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
        onSendMessage(payload, imageUris)
    }
    dispatchPromptRef.value = ::dispatchPrompt

    val isNearBottom by remember {
        derivedStateOf {
            !listState.canScrollForward ||
                (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= (messages.lastIndex - 1).coerceAtLeast(0)
        }
    }

    LaunchedEffect(messages.size, messages.lastOrNull()?.content?.length) {
        if (messages.isNotEmpty() && isNearBottom && !listState.isScrollInProgress) {
            listState.scrollToItem(messages.lastIndex)
        }
    }

    // Subtle breathing top-edge ambient amber haze (respects reduced motion)
    val reducedMotion = remember { ForgeMotion.isReducedMotion(context) }
    val ambientAlpha = if (reducedMotion) 0.07f else {
        rememberInfiniteTransition(label = "top_haze").animateFloat(
            initialValue = 0.05f,
            targetValue = 0.08f,
            animationSpec = infiniteRepeatable(
                animation = tween(2600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "haze_alpha"
        ).value
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ForgeBackground)
            .navigationBarsPadding()
            .imePadding()
    ) {
        // Top-edge ambient amber haze (~220dp, max 8%)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            ElectricAmber.copy(alpha = ambientAlpha),
                            ElectricAmber.copy(alpha = 0.02f),
                            Color.Transparent
                        )
                    )
                )
        )

        Column(modifier = Modifier.fillMaxSize()) {
            // Minimal Gesture-First Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = onOpenDrawer,
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.DragHandle,
                        contentDescription = "Open Menu",
                        tint = ForgeTextPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(ElectricAmber)
                    )
                    Text(
                        text = "Forge AI",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = ForgeTextPrimary,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                IconButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onNewChat()
                    },
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.EditNote,
                        contentDescription = "New Chat",
                        tint = ForgeTextPrimary,
                        modifier = Modifier.size(21.dp)
                    )
                }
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

            if (settings.apiKey.isBlank() && settings.agentBackendUrl.isBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            Icons.Default.Key,
                            contentDescription = null,
                            tint = ForgeWarning,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "No API key configured",
                            style = MaterialTheme.typography.bodyMedium,
                            color = ForgeTextSecondary
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = ElectricAmber.copy(alpha = 0.14f),
                        border = BorderStroke(0.5.dp, ElectricAmber.copy(alpha = 0.5f)),
                        modifier = Modifier.clickable(onClick = onConfigureApiKey)
                    ) {
                        Text(
                            text = "Configure API Key",
                            style = MaterialTheme.typography.labelMedium,
                            color = ElectricAmber,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            // Open Canvas Body
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .haze(state = hazeState)
            ) {
                if (isHome) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            ForgeAmberSpark()
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = "Ready when you are.",
                                style = MaterialTheme.typography.headlineSmall,
                                color = ForgeTextPrimary
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        val lastAssistantId = messages.lastOrNull { it.role == MessageRole.ASSISTANT }?.id
                        itemsIndexed(messages, key = { _, msg -> msg.id }) { _, msg ->
                            MessageBubble(
                                message = msg,
                                isLastAssistantMessage = msg.id == lastAssistantId && !uiState.isGenerating,
                                agentStatusText = uiState.agentStatus,
                                isSpeakingThisMessage = speakingMessageId == msg.id,
                                hasLiveBrowserPreview = activeWebView != null,
                                onOpenBrowserPreview = { showBrowserPreview = true },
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
                    }

                    androidx.compose.animation.AnimatedVisibility(
                        visible = listState.canScrollForward,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 16.dp, bottom = 12.dp)
                            .wrapContentSize()
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = ForgeSurface,
                            border = BorderStroke(0.5.dp, ForgeHairline),
                            modifier = Modifier
                                .requiredSize(38.dp)
                                .clip(CircleShape)
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scope.launch {
                                        if (messages.isNotEmpty()) {
                                            listState.animateScrollToItem(messages.lastIndex)
                                        }
                                    }
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.KeyboardArrowDown,
                                    contentDescription = "Scroll to bottom",
                                    tint = ElectricAmber,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Home Prompt Strip
            AnimatedVisibility(visible = isHome, enter = fadeIn(), exit = fadeOut()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PromptChip(
                        icon = Icons.Default.Description,
                        label = "Summarize PDF",
                        onClick = { inputText = "Summarize the key takeaways from my document in 5 bullet points" }
                    )
                    PromptChip(
                        icon = Icons.Default.Sell,
                        label = "Compare prices",
                        onClick = { inputText = "Best smartphone under ₹25,000 right now? Compare top 3." }
                    )
                    PromptChip(
                        icon = Icons.AutoMirrored.Filled.Send,
                        label = "Draft reply",
                        onClick = { inputText = "Draft a crisp, polite reply accepting the project timeline" }
                    )
                    PromptChip(
                        icon = Icons.Default.AutoAwesome,
                        label = "Brainstorm ideas",
                        onClick = { inputText = "Brainstorm 5 creative weekend app ideas I can ship fast" }
                    )
                    Spacer(Modifier.width(12.dp))
                }
            }

            pendingMcpApproval?.let { req ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = ForgeSurface,
                    border = BorderStroke(0.8.dp, ElectricAmber.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "${req.serverName} • ${req.toolName}",
                            style = MaterialTheme.typography.labelLarge,
                            color = ElectricAmber,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (req.argumentsJson.isNotBlank()) {
                            Text(
                                text = req.argumentsJson.take(160),
                                style = MaterialTheme.typography.bodySmall,
                                color = ForgeTextSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ElectricAmber,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onResolveMcpApproval(true)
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
                                        onResolveMcpApproval(false)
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
                                Icon(
                                    imageVector = if (item.mimeType.startsWith("image/")) Icons.Default.Image else Icons.Default.Description,
                                    contentDescription = null,
                                    tint = ElectricAmber,
                                    modifier = Modifier.size(16.dp)
                                )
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
                                        text = item.formattedSize,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ForgeTextMuted
                                    )
                                }
                                Spacer(Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Remove attachment",
                                    tint = ForgeTextSecondary,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clickable { attachments.remove(item) }
                                )
                            }
                        }
                    }
                }
            }

            // Web Toggle & Cited Sources above Composer Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = if (uiState.webAccessEnabled) ElectricAmber.copy(alpha = 0.14f) else ForgeSurface,
                    border = BorderStroke(
                        0.5.dp,
                        if (uiState.webAccessEnabled) ElectricAmber.copy(alpha = 0.55f) else ForgeHairline
                    ),
                    modifier = Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .clickable {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleWebAccess()
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Language,
                            contentDescription = "Web Research",
                            tint = if (uiState.webAccessEnabled) ElectricAmber else ForgeTextSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Web",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (uiState.webAccessEnabled) ElectricAmber else ForgeTextSecondary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                if (settings.liveVoiceMode) {
                    val voiceStatusLabel = when {
                        isListeningVoice -> "Live Voice · Listening"
                        speakingMessageId != null -> "Live Voice · Speaking"
                        else -> "Live Voice · On"
                    }
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = ElectricAmber.copy(alpha = 0.14f),
                        border = BorderStroke(0.5.dp, ElectricAmber.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .clickable {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                tts.stop()
                                speakingMessageId = null
                                speechRecognizer.stopListening()
                                onToggleLiveVoiceMode(false)
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Mic,
                                contentDescription = "Turn off Live Voice",
                                tint = ElectricAmber,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = voiceStatusLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = ElectricAmber,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
                if (uiState.webSources.isNotEmpty()) {
                    uiState.webSources.forEach { src ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = ForgeSurface,
                            border = BorderStroke(0.5.dp, ForgeHairline),
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { inspectWebSource = src }
                        ) {
                            Text(
                                text = src.title,
                                style = MaterialTheme.typography.labelSmall,
                                color = ElectricAmber,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .widthIn(max = 150.dp)
                                    .padding(horizontal = 9.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            // Floating Liquid Glass Composer Pill
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Transparent)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = Color(0xFF161922),
                    border = BorderStroke(0.5.dp, Color(0x1AFFFFFF)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(28.dp))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 8.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                showAttachSheet = true
                            },
                            modifier = Modifier.size(44.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = "Attach",
                                tint = ForgeTextSecondary,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 4.dp, vertical = 8.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (inputText.isEmpty()) {
                                Text(
                                    text = if (isListeningVoice) "Listening..."
                                    else if (isHome) "Ask or give a task..." else "Ask a follow-up...",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (isListeningVoice) ElectricAmber else ForgeTextMuted
                                )
                            }
                            BasicTextField(
                                value = inputText,
                                onValueChange = { inputText = it },
                                textStyle = MaterialTheme.typography.bodyLarge.copy(color = ForgeTextPrimary),
                                cursorBrush = SolidColor(ElectricAmber),
                                maxLines = 5,
                                modifier = Modifier.fillMaxWidth()
                            )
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
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Icon(Icons.Default.Stop, contentDescription = "Stop", modifier = Modifier.size(20.dp))
                                }
                                3 -> FilledIconButton(
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        speechRecognizer.stopListening()
                                    },
                                    shape = CircleShape,
                                    colors = IconButtonDefaults.filledIconButtonColors(
                                        containerColor = ElectricAmber,
                                        contentColor = ForgeBackground
                                    ),
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Icon(Icons.Default.Stop, contentDescription = "Stop voice", modifier = Modifier.size(20.dp))
                                }
                                1 -> FilledIconButton(
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        dispatchPrompt(inputText)
                                    },
                                    shape = CircleShape,
                                    colors = IconButtonDefaults.filledIconButtonColors(
                                        containerColor = ElectricAmber,
                                        contentColor = ForgeBackground
                                    ),
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Icon(Icons.Default.ArrowUpward, contentDescription = "Send", modifier = Modifier.size(20.dp))
                                }
                                else -> FilledIconButton(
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
                                    shape = CircleShape,
                                    colors = IconButtonDefaults.filledIconButtonColors(
                                        containerColor = ForgeSurfaceVariant,
                                        contentColor = ForgeTextPrimary
                                    ),
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Icon(Icons.Default.GraphicEq, contentDescription = "Voice Input", modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }

                    androidx.compose.animation.AnimatedVisibility(
                        visible = listState.canScrollForward,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 16.dp, bottom = 12.dp)
                            .wrapContentSize()
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = ForgeSurface,
                            border = BorderStroke(0.5.dp, ForgeHairline),
                            modifier = Modifier
                                .requiredSize(38.dp)
                                .clip(CircleShape)
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scope.launch {
                                        if (messages.isNotEmpty()) {
                                            listState.animateScrollToItem(messages.lastIndex)
                                        }
                                    }
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.KeyboardArrowDown,
                                    contentDescription = "Scroll to bottom",
                                    tint = ElectricAmber,
                                    modifier = Modifier.size(20.dp)
                                )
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

    if (showAttachSheet) {
        AttachmentSheet(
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
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                )
            },
            onPickDocuments = {
                docsPickerLauncher.launch(
                    arrayOf(
                        "application/zip",
                        "application/x-zip-compressed",
                        "application/pdf",
                        "text/*",
                        "application/json",
                        "application/octet-stream"
                    )
                )
            }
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
                    Text("Approve", color = ElectricAmber)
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

@Composable
private fun AutoModeIndicator(mode: ForgeMode) {
    val isAgent = mode == ForgeMode.AGENT
    val pillOffset by animateDpAsState(
        targetValue = if (isAgent) 84.dp else 0.dp,
        animationSpec = ForgeMotion.springSnappy(),
        label = "auto_mode_slide"
    )
    val assistantColor by animateColorAsState(
        targetValue = if (!isAgent) ForgeTextPrimary else ForgeTextMuted,
        label = "assistant_fg"
    )
    val agentColor by animateColorAsState(
        targetValue = if (isAgent) ForgeTextPrimary else ForgeTextMuted,
        label = "agent_fg"
    )

    Box(
        modifier = Modifier
            .height(32.dp)
            .width(156.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = pillOffset)
                .width(if (isAgent) 72.dp else 84.dp)
                .height(28.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(ForgeSurface)
        )
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.width(84.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!isAgent) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(ElectricAmber)
                    )
                    Spacer(Modifier.width(5.dp))
                }
                Text(
                    text = "Assistant",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (!isAgent) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = assistantColor
                )
            }
            Row(
                modifier = Modifier.width(72.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isAgent) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(ElectricAmber)
                    )
                    Spacer(Modifier.width(5.dp))
                }
                Text(
                    text = "Agent",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (isAgent) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = agentColor
                )
            }
        }
    }
}

@Composable
private fun PromptChip(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = ForgeSurface.copy(alpha = 0.85f),
        border = BorderStroke(0.5.dp, ForgeHairline),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = ForgeTextSecondary,
                modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = ForgeTextPrimary
            )
        }
    }
}

internal fun cleanTextForSpeech(raw: String): String = raw
    .replace(Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE), " ")
    .replace(Regex("```[\\s\\S]*?```"), " code block ")
    .replace(Regex("\\[([^\\]]+)]\\([^)]+\\)"), "$1")
    .replace(Regex("[`*_>#~]"), " ")
    .replace(Regex("\\s+"), " ")
    .trim()

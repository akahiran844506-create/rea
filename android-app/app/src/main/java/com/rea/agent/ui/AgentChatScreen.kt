package com.rea.agent.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rea.agent.model.AttachmentKind
import com.rea.agent.model.ChatAttachmentRef
import com.rea.agent.model.ChatMessage
import com.rea.agent.model.MessageRole
import com.rea.agent.model.PendingToolApproval
import com.rea.agent.model.PreparedAttachment
import com.rea.agent.model.SearchSourceCitation
import com.rea.agent.model.ThinkingProgressSummary
import com.rea.agent.model.ThinkingStage
import com.rea.agent.model.ToolExecutionRecord
import com.rea.agent.model.ToolRiskLevel
import com.rea.agent.network.EndpointValidation
import com.rea.agent.network.UrlSecurityValidator
import com.rea.agent.voice.VoiceListenState
import com.rea.agent.voice.VoiceSpeakState

private val STARTER_PROMPTS = listOf(
    "Search live news on Kotlin Multiplatform and summarize",
    "Compare adaptive HLS vs MPEG-DASH for 4GB phones",
    "Find animation videos in my StreamTube catalog",
    "Summarize the attached image or document",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentChatScreen(
    viewModel: AgentChatViewModel,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val promptDraft by viewModel.composerDraft.collectAsStateWithLifecycle()
    val prefs = state.preferences
    val listState = rememberLazyListState()
    var showHistorySheet by remember { mutableStateOf(false) }
    var showAttachPickerSheet by remember { mutableStateOf(false) }
    var showFullHistoryInThread by remember(state.activeSessionId) { mutableStateOf(false) }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            viewModel.attachUri(context, uri)
        }
    }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.attachUri(context, uri)
        }
    }

    val speechActivityLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val text = matches?.firstOrNull().orEmpty().trim()
            if (text.isNotEmpty()) {
                viewModel.onVoiceTranscript(text)
            }
        }
    }

    val launchVoiceCapture = {
        if (viewModel.isInlineSpeechAvailable()) {
            viewModel.startVoiceListening()
        } else {
            runCatching {
                speechActivityLauncher.launch(viewModel.createVoiceRecognizerIntent())
            }
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            launchVoiceCapture()
        }
    }

    val displayLimit = (state.memoryBudget.maxChatContextMessages * 2).coerceAtLeast(16)
    val hiddenCount = (state.messages.size - displayLimit).coerceAtLeast(0)
    val displayedMessages = if (showFullHistoryInThread || hiddenCount == 0) {
        state.messages
    } else {
        state.messages.takeLast(displayLimit)
    }

    LaunchedEffect(displayedMessages.size, state.isStreaming, state.pendingToolApproval?.requestId) {
        if (displayedMessages.isNotEmpty()) {
            listState.scrollToItem(displayedMessages.lastIndex)
        }
    }

    if (showHistorySheet) {
        ChatHistorySheet(
            sessions = state.sessions,
            activeSessionId = state.activeSessionId,
            onSelectSession = viewModel::selectSession,
            onNewChat = viewModel::startNewChat,
            onRenameSession = viewModel::renameSession,
            onDeleteSession = viewModel::deleteSession,
            onClearAll = viewModel::clearAllHistory,
            onDismiss = { showHistorySheet = false },
        )
    }

    if (showAttachPickerSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAttachPickerSheet = false },
            containerColor = GrokColors.Surface,
            contentColor = GrokColors.TextPrimary,
        ) {
            Column(modifier = Modifier.padding(bottom = 24.dp)) {
                Text(
                    text = "Attach Context",
                    style = MaterialTheme.typography.titleMedium,
                    color = GrokColors.TextPrimary,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
                ListItem(
                    headlineContent = { Text("Image from Photos", color = GrokColors.TextPrimary) },
                    supportingContent = {
                        Text(
                            "Auto-resized to <= ${state.memoryBudget.maxAttachmentImageEdgePx}px for 4GB RAM",
                            color = GrokColors.TextSecondary,
                        )
                    },
                    leadingContent = {
                        Icon(Icons.Rounded.Image, contentDescription = null, tint = GrokColors.TextPrimary)
                    },
                    colors = ListItemDefaults.colors(containerColor = GrokColors.Surface),
                    modifier = Modifier.clickable {
                        showAttachPickerSheet = false
                        imagePickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                )
                ListItem(
                    headlineContent = { Text("Document or PDF", color = GrokColors.TextPrimary) },
                    supportingContent = {
                        Text(
                            "PDF (Gemini) or bounded UTF-8 text, CSV, JSON, code files",
                            color = GrokColors.TextSecondary,
                        )
                    },
                    leadingContent = {
                        Icon(Icons.AutoMirrored.Rounded.InsertDriveFile, contentDescription = null, tint = GrokColors.TextPrimary)
                    },
                    colors = ListItemDefaults.colors(containerColor = GrokColors.Surface),
                    modifier = Modifier.clickable {
                        showAttachPickerSheet = false
                        documentPickerLauncher.launch(
                            arrayOf("application/pdf", "text/*", "application/json", "image/*", "*/*"),
                        )
                    },
                )
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(GrokColors.Background),
    ) {
        ChatTopBar(
            modelLabel = "${prefs.selectedProvider.displayName} · ${prefs.effectiveModelId()}",
            sessionCount = state.sessions.size,
            hasConfiguredRoute = state.hasConfiguredRoute,
            onOpenHistory = { showHistorySheet = true },
            onNewChat = viewModel::startNewChat,
            onOpenSettings = onOpenSettings,
        )
        HorizontalDivider(color = GrokColors.Border)

        state.statusNotice?.let { notice ->
            DismissibleInfoBanner(
                text = notice,
                isError = false,
                onDismiss = viewModel::dismissNotice,
            )
        }

        val voiceListen = state.voiceListenState
        if (voiceListen is VoiceListenState.Error) {
            DismissibleInfoBanner(
                text = voiceListen.message,
                isError = true,
                onDismiss = viewModel::clearVoiceError,
            )
        } else if (voiceListen is VoiceListenState.Listening) {
            Surface(
                color = GrokColors.SurfaceElevated,
                border = BorderStroke(1.dp, GrokColors.Emerald.copy(alpha = 0.7f)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = null,
                        tint = GrokColors.Emerald,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = voiceListen.partialText.ifBlank { "Listening... speak now" },
                        style = MaterialTheme.typography.labelMedium,
                        color = GrokColors.TextPrimary,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(onClick = viewModel::stopVoiceListening) {
                        Text("Stop", color = GrokColors.Amber)
                    }
                }
            }
        }

        if (displayedMessages.isEmpty()) {
            ChatWelcomeEmptyState(
                hasConfiguredRoute = state.hasConfiguredRoute,
                onOpenSettings = onOpenSettings,
                onSelectPrompt = { starter ->
                    if (state.hasConfiguredRoute) {
                        viewModel.sendMessage(starter)
                    } else {
                        viewModel.updateDraft(starter)
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (hiddenCount > 0 && !showFullHistoryInThread) {
                    item(key = "load-older-messages") {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            TextButton(onClick = { showFullHistoryInThread = true }) {
                                Text(
                                    text = "Show $hiddenCount earlier message(s)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = GrokColors.TextSecondary,
                                )
                            }
                        }
                    }
                }

                items(displayedMessages, key = { it.id }) { message ->
                    if (message.role == MessageRole.USER) {
                        UserBubble(message = message)
                    } else {
                        val isSpeakingThis = (state.voiceSpeakState as? VoiceSpeakState.Speaking)?.messageId == message.id
                        AssistantBubble(
                            message = message,
                            isLastMessage = message.id == displayedMessages.lastOrNull()?.id,
                            canRetry = !state.isStreaming,
                            isSpeaking = isSpeakingThis,
                            onToggleSpeak = { viewModel.toggleMessageSpeak(message) },
                            onRetry = viewModel::retryLastTurn,
                            onOpenCitation = { citation ->
                                val check = UrlSecurityValidator.validateHttpsEndpoint(citation.url)
                                if (check is EndpointValidation.Valid) {
                                    runCatching { uriHandler.openUri(check.normalizedBaseUrl) }
                                }
                            },
                        )
                    }
                }
            }
        }

        state.pendingToolApproval?.let { approval ->
            ToolApprovalCard(
                approval = approval,
                onApprove = viewModel::approvePendingTool,
                onDeny = viewModel::denyPendingTool,
            )
        }

        HorizontalDivider(color = GrokColors.Border)

        ChatComposer(
            draft = promptDraft,
            onDraftChange = viewModel::updateDraft,
            pendingAttachments = state.pendingAttachments,
            onRemoveAttachment = viewModel::removePendingAttachment,
            onOpenAttachPicker = { showAttachPickerSheet = true },
            isListening = state.voiceListenState is VoiceListenState.Listening,
            onToggleMic = {
                if (state.voiceListenState is VoiceListenState.Listening) {
                    viewModel.stopVoiceListening()
                } else {
                    val hasMic = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO,
                    ) == PackageManager.PERMISSION_GRANTED
                    if (hasMic) {
                        launchVoiceCapture()
                    } else {
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }
            },
            isStreaming = state.isStreaming,
            hasConfiguredRoute = state.hasConfiguredRoute,
            thinkingEnabled = prefs.thinkingEnabled,
            thinkingDepthLabel = prefs.thinkingDepth.label,
            fallbackEnabled = prefs.fallbackEnabled,
            webSearchEnabled = prefs.webSearchEnabled,
            toolsEnabled = prefs.toolsEnabled,
            voiceAutoSpeakEnabled = prefs.voiceAutoSpeakEnabled,
            onToggleThinking = viewModel::toggleThinkingEnabled,
            onCycleDepth = viewModel::cycleThinkingDepth,
            onToggleFallback = viewModel::toggleFallbackEnabled,
            onToggleSearch = viewModel::toggleWebSearchEnabled,
            onToggleTools = viewModel::toggleToolsEnabled,
            onToggleAutoSpeak = viewModel::toggleVoiceAutoSpeak,
            onSend = { viewModel.sendMessage(promptDraft) },
            onStop = viewModel::stopGeneration,
            onOpenSettings = onOpenSettings,
        )
    }
}

@Composable
private fun DismissibleInfoBanner(
    text: String,
    isError: Boolean,
    onDismiss: () -> Unit,
) {
    Surface(
        color = GrokColors.SurfaceElevated,
        border = BorderStroke(1.dp, if (isError) GrokColors.Danger.copy(alpha = 0.7f) else GrokColors.Border),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        shape = RoundedCornerShape(10.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                color = GrokColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) {
                Text("OK", color = GrokColors.Accent)
            }
        }
    }
}

@Composable
private fun ToolApprovalCard(
    approval: PendingToolApproval,
    onApprove: () -> Unit,
    onDeny: () -> Unit,
) {
    val riskColor = if (approval.riskLevel == ToolRiskLevel.LOCAL_STATE_CHANGE) {
        GrokColors.Amber
    } else {
        GrokColors.Emerald
    }
    Surface(
        color = GrokColors.SurfaceElevated,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.5.dp, riskColor.copy(alpha = 0.8f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Build,
                        contentDescription = null,
                        tint = riskColor,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Approve Action: ${approval.humanTitle}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = GrokColors.TextPrimary,
                    )
                }
                Surface(
                    color = GrokColors.Background,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, riskColor.copy(alpha = 0.6f)),
                ) {
                    Text(
                        text = approval.riskLevel.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = riskColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = approval.humanSummary,
                style = MaterialTheme.typography.labelMedium,
                color = GrokColors.TextPrimary,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Surface(
                color = GrokColors.Background,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, GrokColors.Border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "${approval.toolName}(${approval.argumentsPreview})",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = GrokColors.TextSecondary,
                    modifier = Modifier.padding(8.dp),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                OutlinedButton(
                    onClick = onDeny,
                    border = BorderStroke(1.dp, GrokColors.Danger.copy(alpha = 0.7f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = GrokColors.Danger),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Deny")
                }
                Button(
                    onClick = onApprove,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GrokColors.Accent,
                        contentColor = GrokColors.AccentContent,
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Approve & Run")
                }
            }
        }
    }
}

@Composable
private fun ChatTopBar(
    modelLabel: String,
    sessionCount: Int,
    hasConfiguredRoute: Boolean,
    onOpenHistory: () -> Unit,
    onNewChat: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(GrokColors.Surface)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onOpenHistory) {
                Icon(
                    imageVector = Icons.Rounded.History,
                    contentDescription = "Chat history ($sessionCount)",
                    tint = GrokColors.TextPrimary,
                )
            }
            IconButton(onClick = onNewChat) {
                Icon(
                    imageVector = Icons.Rounded.AddComment,
                    contentDescription = "New chat",
                    tint = GrokColors.TextPrimary,
                )
            }
        }

        Surface(
            onClick = onOpenSettings,
            color = GrokColors.SurfaceElevated,
            shape = RoundedCornerShape(999.dp),
            border = BorderStroke(
                1.dp,
                if (hasConfiguredRoute) GrokColors.Border else GrokColors.Amber.copy(alpha = 0.7f),
            ),
            modifier = Modifier.weight(1f, fill = false),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (hasConfiguredRoute) GrokColors.Emerald else GrokColors.Amber),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = modelLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = GrokColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        IconButton(onClick = onOpenSettings) {
            Icon(
                imageVector = Icons.Rounded.Tune,
                contentDescription = "Model and API setup",
                tint = GrokColors.TextPrimary,
            )
        }
    }
}

@Composable
private fun ChatWelcomeEmptyState(
    hasConfiguredRoute: Boolean,
    onOpenSettings: () -> Unit,
    onSelectPrompt: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(GrokColors.SurfaceElevated),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = GrokColors.TextPrimary,
                modifier = Modifier.size(26.dp),
            )
        }
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = "REA Agent",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = GrokColors.TextPrimary,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Streaming AI · Voice · Web Citations · Docs & Vision · Approved Tools",
            style = MaterialTheme.typography.labelMedium,
            color = GrokColors.TextSecondary,
        )

        if (!hasConfiguredRoute) {
            Spacer(modifier = Modifier.height(18.dp))
            Surface(
                color = GrokColors.Surface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, GrokColors.Amber.copy(alpha = 0.65f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "Add a free API key to start chatting",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = GrokColors.TextPrimary,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Your key stays encrypted in Android Keystore via BYOK mode (Gemini, Groq, or OpenRouter).",
                        style = MaterialTheme.typography.labelMedium,
                        color = GrokColors.TextSecondary,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = onOpenSettings,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = GrokColors.Accent,
                            contentColor = GrokColors.AccentContent,
                        ),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("Open Model & API Setup")
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            STARTER_PROMPTS.forEach { prompt ->
                Surface(
                    onClick = { onSelectPrompt(prompt) },
                    color = GrokColors.Surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, GrokColors.Border),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = prompt,
                        style = MaterialTheme.typography.bodyMedium,
                        color = GrokColors.TextPrimary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UserBubble(message: ChatMessage) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (message.attachments.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                message.attachments.forEach { att ->
                    AttachmentChip(ref = att, onRemove = null)
                }
            }
        }
        Surface(
            color = GrokColors.SurfaceElevated,
            shape = RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp),
            border = BorderStroke(1.dp, GrokColors.Border),
            modifier = Modifier.widthIn(max = 310.dp),
        ) {
            Text(
                text = message.content,
                style = MaterialTheme.typography.bodyMedium,
                color = GrokColors.TextPrimary,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AssistantBubble(
    message: ChatMessage,
    isLastMessage: Boolean,
    canRetry: Boolean,
    isSpeaking: Boolean,
    onToggleSpeak: () -> Unit,
    onRetry: () -> Unit,
    onOpenCitation: (SearchSourceCitation) -> Unit,
) {
    val clipboard = LocalClipboardManager.current

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        message.thinkingSummary?.let { summary ->
            ThinkingProgressCard(
                summary = summary,
                isStreaming = message.isStreaming,
            )
        }

        if (message.toolExecutions.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                message.toolExecutions.forEach { record ->
                    ToolExecutionChip(record = record)
                }
            }
        }

        if (message.content.isNotEmpty()) {
            MarkdownMessageText(markdown = message.content)
        } else if (message.isStreaming) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(vertical = 4.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = GrokColors.Accent,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = message.thinkingSummary?.stage?.label ?: "Generating response...",
                    style = MaterialTheme.typography.labelMedium,
                    color = GrokColors.TextSecondary,
                )
            }
        }

        if (message.citations.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Public,
                        contentDescription = null,
                        tint = GrokColors.TextSecondary,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Sources (${message.citations.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = GrokColors.TextSecondary,
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    message.citations.forEachIndexed { idx, citation ->
                        Surface(
                            onClick = { onOpenCitation(citation) },
                            color = GrokColors.Surface,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, GrokColors.Border),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "[S${idx + 1}] ${citation.title}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = GrokColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 210.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = "Open link",
                                    tint = GrokColors.TextSecondary,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        val error = message.errorMessage
        if (!error.isNullOrBlank()) {
            Surface(
                color = GrokColors.Surface,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, GrokColors.Danger.copy(alpha = 0.65f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = GrokColors.Danger,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = error,
                        style = MaterialTheme.typography.labelMedium,
                        color = GrokColors.TextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        if (!message.isStreaming) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                val modelBadge = buildString {
                    append(message.modelId ?: "AI")
                    if (message.wasFallbackUsed) append(" · Fallback")
                }
                Text(
                    text = modelBadge,
                    style = MaterialTheme.typography.labelMedium,
                    color = GrokColors.TextSecondary,
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (message.content.isNotBlank()) {
                        IconButton(
                            onClick = onToggleSpeak,
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = if (isSpeaking) Icons.Rounded.StopCircle else Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = if (isSpeaking) "Stop speaking" else "Speak response",
                                tint = if (isSpeaking) GrokColors.Emerald else GrokColors.TextSecondary,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                        IconButton(
                            onClick = { clipboard.setText(AnnotatedString(message.content)) },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "Copy response",
                                tint = GrokColors.TextSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    if (isLastMessage && canRetry) {
                        IconButton(
                            onClick = onRetry,
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Regenerate response",
                                tint = GrokColors.TextSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AttachmentChip(
    ref: ChatAttachmentRef,
    onRemove: (() -> Unit)?,
) {
    val icon = when (ref.kind) {
        AttachmentKind.IMAGE -> Icons.Rounded.Image
        AttachmentKind.PDF -> Icons.Rounded.PictureAsPdf
        AttachmentKind.TEXT_DOCUMENT -> Icons.AutoMirrored.Rounded.InsertDriveFile
    }
    Surface(
        color = GrokColors.Surface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, GrokColors.Border),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = GrokColors.TextSecondary,
                modifier = Modifier.size(15.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = if (ref.previewLabel.isNotBlank()) "${ref.displayName} (${ref.previewLabel})" else ref.displayName,
                style = MaterialTheme.typography.labelSmall,
                color = GrokColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 180.dp),
            )
            if (onRemove != null) {
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Remove attachment",
                    tint = GrokColors.TextSecondary,
                    modifier = Modifier
                        .size(15.dp)
                        .clickable(onClick = onRemove),
                )
            }
        }
    }
}

@Composable
private fun ToolExecutionChip(record: ToolExecutionRecord) {
    val tint = when {
        !record.approved -> GrokColors.Amber
        record.succeeded -> GrokColors.Emerald
        else -> GrokColors.Danger
    }
    val icon = when {
        !record.approved -> Icons.Rounded.Block
        record.succeeded -> Icons.Rounded.CheckCircle
        else -> Icons.Rounded.WarningAmber
    }
    Surface(
        color = GrokColors.Surface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.55f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(14.dp),
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = record.summary,
                style = MaterialTheme.typography.labelSmall,
                color = GrokColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 260.dp),
            )
        }
    }
}

@Composable
private fun ThinkingProgressCard(
    summary: ThinkingProgressSummary,
    isStreaming: Boolean,
) {
    var expanded by remember { mutableStateOf(false) }
    val statusColor = when (summary.stage) {
        ThinkingStage.COMPLETED -> GrokColors.Emerald
        ThinkingStage.FAILED -> GrokColors.Danger
        ThinkingStage.FALLBACK, ThinkingStage.CANCELLED, ThinkingStage.WAITING_APPROVAL -> GrokColors.Amber
        else -> GrokColors.TextPrimary
    }
    val durationLabel = if (summary.elapsedMs >= 1_000L) {
        String.format(java.util.Locale.US, "%.1fs", summary.elapsedMs / 1000.0)
    } else {
        "${summary.elapsedMs}ms"
    }

    Surface(
        color = GrokColors.Surface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, GrokColors.Border),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = summary.notes.isNotEmpty()) { expanded = !expanded },
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    if (isStreaming) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            strokeWidth = 1.8.dp,
                            color = statusColor,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Psychology,
                            contentDescription = null,
                            tint = statusColor,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "${summary.stage.label} · $durationLabel",
                        style = MaterialTheme.typography.labelMedium,
                        color = GrokColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (summary.notes.isNotEmpty()) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Hide steps" else "Show steps",
                        tint = GrokColors.TextSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            if (expanded && summary.notes.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                summary.notes.forEach { step ->
                    Text(
                        text = "• $step",
                        style = MaterialTheme.typography.labelMedium,
                        color = GrokColors.TextSecondary,
                        modifier = Modifier.padding(vertical = 1.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatComposer(
    draft: String,
    onDraftChange: (String) -> Unit,
    pendingAttachments: List<PreparedAttachment>,
    onRemoveAttachment: (String) -> Unit,
    onOpenAttachPicker: () -> Unit,
    isListening: Boolean,
    onToggleMic: () -> Unit,
    isStreaming: Boolean,
    hasConfiguredRoute: Boolean,
    thinkingEnabled: Boolean,
    thinkingDepthLabel: String,
    fallbackEnabled: Boolean,
    webSearchEnabled: Boolean,
    toolsEnabled: Boolean,
    voiceAutoSpeakEnabled: Boolean,
    onToggleThinking: () -> Unit,
    onCycleDepth: () -> Unit,
    onToggleFallback: () -> Unit,
    onToggleSearch: () -> Unit,
    onToggleTools: () -> Unit,
    onToggleAutoSpeak: () -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(GrokColors.Surface)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        if (pendingAttachments.isNotEmpty()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 8.dp),
            ) {
                items(pendingAttachments, key = { it.ref.id }) { att ->
                    AttachmentChip(
                        ref = att.ref,
                        onRemove = { onRemoveAttachment(att.ref.id) },
                    )
                }
            }
        }

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(bottom = 8.dp),
        ) {
            item {
                ComposerControlPill(
                    label = if (webSearchEnabled) "Search: On" else "Search: Off",
                    active = webSearchEnabled,
                    onClick = onToggleSearch,
                )
            }
            item {
                ComposerControlPill(
                    label = if (toolsEnabled) "Tools: On" else "Tools: Off",
                    active = toolsEnabled,
                    onClick = onToggleTools,
                )
            }
            item {
                ComposerControlPill(
                    label = if (voiceAutoSpeakEnabled) "Speak: Auto" else "Speak: Manual",
                    active = voiceAutoSpeakEnabled,
                    onClick = onToggleAutoSpeak,
                )
            }
            item {
                ComposerControlPill(
                    label = if (thinkingEnabled) "Think: On" else "Think: Off",
                    active = thinkingEnabled,
                    onClick = onToggleThinking,
                )
            }
            if (thinkingEnabled) {
                item {
                    ComposerControlPill(
                        label = "Depth: $thinkingDepthLabel",
                        active = true,
                        onClick = onCycleDepth,
                    )
                }
            }
            item {
                ComposerControlPill(
                    label = if (fallbackEnabled) "Fallback: On" else "Fallback: Off",
                    active = fallbackEnabled,
                    onClick = onToggleFallback,
                )
            }
            if (!hasConfiguredRoute) {
                item {
                    ComposerControlPill(
                        label = "Set Key",
                        active = false,
                        onClick = onOpenSettings,
                    )
                }
            }
        }

        val canSendNow = draft.isNotBlank() || pendingAttachments.isNotEmpty()
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
        ) {
            IconButton(
                onClick = onOpenAttachPicker,
                enabled = !isStreaming,
                modifier = Modifier.size(44.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AttachFile,
                    contentDescription = "Attach image or document",
                    tint = GrokColors.TextPrimary,
                )
            }
            OutlinedTextField(
                value = draft,
                onValueChange = onDraftChange,
                placeholder = {
                    Text(
                        text = if (hasConfiguredRoute) "Ask, attach, or speak..." else "Configure key or type prompt...",
                        color = GrokColors.TextSecondary,
                    )
                },
                maxLines = 4,
                shape = RoundedCornerShape(18.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = GrokColors.Border,
                    unfocusedBorderColor = GrokColors.Border,
                    focusedContainerColor = GrokColors.Background,
                    unfocusedContainerColor = GrokColors.Background,
                    focusedTextColor = GrokColors.TextPrimary,
                    unfocusedTextColor = GrokColors.TextPrimary,
                    cursorColor = GrokColors.Accent,
                ),
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = onToggleMic,
                enabled = !isStreaming,
                modifier = Modifier.size(44.dp),
            ) {
                Icon(
                    imageVector = if (isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                    contentDescription = if (isListening) "Stop listening" else "Voice input",
                    tint = if (isListening) GrokColors.Emerald else GrokColors.TextPrimary,
                )
            }
            Surface(
                onClick = {
                    if (isStreaming) {
                        onStop()
                    } else if (!hasConfiguredRoute && !canSendNow) {
                        onOpenSettings()
                    } else if (canSendNow) {
                        onSend()
                    }
                },
                shape = CircleShape,
                color = when {
                    isStreaming -> GrokColors.Danger
                    canSendNow -> GrokColors.Accent
                    else -> GrokColors.SurfaceElevated
                },
                modifier = Modifier.size(46.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isStreaming) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.Send,
                        contentDescription = if (isStreaming) "Stop streaming" else "Send message",
                        tint = when {
                            isStreaming -> GrokColors.TextPrimary
                            canSendNow -> GrokColors.AccentContent
                            else -> GrokColors.TextSecondary
                        },
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ComposerControlPill(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        color = if (active) GrokColors.SurfaceElevated else GrokColors.Background,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(
            1.dp,
            if (active) GrokColors.TextPrimary.copy(alpha = 0.55f) else GrokColors.Border,
        ),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (active) GrokColors.TextPrimary else GrokColors.TextSecondary,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

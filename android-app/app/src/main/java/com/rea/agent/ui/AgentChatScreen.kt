package com.rea.agent.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rea.agent.model.ChatMessage
import com.rea.agent.model.MessageRole
import com.rea.agent.model.ThinkingProgressSummary
import com.rea.agent.model.ThinkingStage

private val STARTER_PROMPTS = listOf(
    "Explain adaptive HLS vs DASH streaming",
    "Summarize Kotlin coroutine cancellation best practices",
    "Compare Gemini Flash and Groq free rate limits",
    "Write a concise checklist for mobile security",
)

@Composable
fun AgentChatScreen(
    viewModel: AgentChatViewModel,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val prefs = state.preferences
    val listState = rememberLazyListState()
    var promptDraft by rememberSaveable { mutableStateOf("") }
    var showHistorySheet by remember { mutableStateOf(false) }
    var showFullHistoryInThread by remember(state.activeSessionId) { mutableStateOf(false) }

    val displayLimit = (state.memoryBudget.maxChatContextMessages * 2).coerceAtLeast(16)
    val hiddenCount = (state.messages.size - displayLimit).coerceAtLeast(0)
    val displayedMessages = if (showFullHistoryInThread || hiddenCount == 0) {
        state.messages
    } else {
        state.messages.takeLast(displayLimit)
    }

    LaunchedEffect(displayedMessages.size, state.isStreaming) {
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
            Surface(
                color = GrokColors.SurfaceElevated,
                border = BorderStroke(1.dp, GrokColors.Border),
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
                        text = notice,
                        style = MaterialTheme.typography.labelMedium,
                        color = GrokColors.TextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = viewModel::dismissNotice) {
                        Text("OK", color = GrokColors.Accent)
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
                        promptDraft = starter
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
                        AssistantBubble(
                            message = message,
                            isLastMessage = message.id == displayedMessages.lastOrNull()?.id,
                            canRetry = !state.isStreaming,
                            onRetry = viewModel::retryLastTurn,
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = GrokColors.Border)

        ChatComposer(
            draft = promptDraft,
            onDraftChange = { promptDraft = it },
            isStreaming = state.isStreaming,
            hasConfiguredRoute = state.hasConfiguredRoute,
            thinkingEnabled = prefs.thinkingEnabled,
            thinkingDepthLabel = prefs.thinkingDepth.label,
            fallbackEnabled = prefs.fallbackEnabled,
            onToggleThinking = viewModel::toggleThinkingEnabled,
            onCycleDepth = viewModel::cycleThinkingDepth,
            onToggleFallback = viewModel::toggleFallbackEnabled,
            onSend = {
                val outgoing = promptDraft
                promptDraft = ""
                viewModel.sendMessage(outgoing)
            },
            onStop = viewModel::stopGeneration,
            onOpenSettings = onOpenSettings,
        )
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
            text = "Streaming AI · Concise progress status · Automatic free-tier fallback",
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

@Composable
private fun UserBubble(message: ChatMessage) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
    ) {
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

@Composable
private fun AssistantBubble(
    message: ChatMessage,
    isLastMessage: Boolean,
    canRetry: Boolean,
    onRetry: () -> Unit,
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
private fun ThinkingProgressCard(
    summary: ThinkingProgressSummary,
    isStreaming: Boolean,
) {
    var expanded by remember { mutableStateOf(false) }
    val statusColor = when (summary.stage) {
        ThinkingStage.COMPLETED -> GrokColors.Emerald
        ThinkingStage.FAILED -> GrokColors.Danger
        ThinkingStage.FALLBACK, ThinkingStage.CANCELLED -> GrokColors.Amber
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
    isStreaming: Boolean,
    hasConfiguredRoute: Boolean,
    thinkingEnabled: Boolean,
    thinkingDepthLabel: String,
    fallbackEnabled: Boolean,
    onToggleThinking: () -> Unit,
    onCycleDepth: () -> Unit,
    onToggleFallback: () -> Unit,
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
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(bottom = 8.dp),
        ) {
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

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = onDraftChange,
                placeholder = {
                    Text(
                        text = if (hasConfiguredRoute) "Ask anything..." else "Configure key or type prompt...",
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
            Spacer(modifier = Modifier.width(8.dp))
            Surface(
                onClick = {
                    if (isStreaming) {
                        onStop()
                    } else if (!hasConfiguredRoute && draft.isBlank()) {
                        onOpenSettings()
                    } else if (draft.isNotBlank()) {
                        onSend()
                    }
                },
                shape = CircleShape,
                color = when {
                    isStreaming -> GrokColors.Danger
                    draft.isNotBlank() -> GrokColors.Accent
                    else -> GrokColors.SurfaceElevated
                },
                modifier = Modifier.size(48.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isStreaming) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.Send,
                        contentDescription = if (isStreaming) "Stop streaming" else "Send message",
                        tint = when {
                            isStreaming -> GrokColors.TextPrimary
                            draft.isNotBlank() -> GrokColors.AccentContent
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

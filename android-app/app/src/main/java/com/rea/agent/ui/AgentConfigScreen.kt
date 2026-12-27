package com.rea.agent.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rea.agent.model.AiProvider
import com.rea.agent.model.ConnectionMode
import com.rea.agent.model.FreeModelCatalog
import com.rea.agent.model.ProxyPlatform
import com.rea.agent.model.SearchProvider
import com.rea.agent.model.SecretSlot
import com.rea.agent.model.StoredSecretSummary
import com.rea.agent.model.ThinkingDepth
import com.rea.agent.network.ConnectionCheckResult
import com.rea.agent.network.EndpointValidation
import com.rea.agent.network.UrlSecurityValidator
import com.rea.performance.LowRamPreference
import com.rea.performance.RamTier

@Composable
fun AgentConfigScreen(
    viewModel: AgentConfigViewModel,
    modifier: Modifier = Modifier,
    onNavigateBack: (() -> Unit)? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val prefs = state.preferences
    val activeProvider = prefs.selectedProvider
    val activeSecretSlot = state.activeSecretSlot
    val storedMainSecret = state.secretSummaries[activeSecretSlot]
    val storedTavilySecret = state.secretSummaries[SecretSlot.SEARCH_TAVILY]

    var keyDraft by remember(activeSecretSlot) { mutableStateOf("") }
    var revealKey by remember(activeSecretSlot) { mutableStateOf(false) }
    var customModelDraft by remember(activeProvider, prefs.effectiveModelId()) {
        mutableStateOf(prefs.effectiveModelId())
    }
    var customBaseUrlDraft by remember(prefs.customProviderBaseUrl) {
        mutableStateOf(prefs.customProviderBaseUrl)
    }
    var proxyUrlDraft by remember(prefs.proxyBaseUrl) {
        mutableStateOf(prefs.proxyBaseUrl)
    }
    var tavilyKeyDraft by remember { mutableStateOf("") }
    var revealTavily by remember { mutableStateOf(false) }
    var customSearchUrlDraft by remember(prefs.customSearchUrl) {
        mutableStateOf(prefs.customSearchUrl)
    }
    var confirmWipeKeys by remember { mutableStateOf(false) }

    if (confirmWipeKeys) {
        AlertDialog(
            onDismissRequest = { confirmWipeKeys = false },
            containerColor = GrokColors.Surface,
            titleContentColor = GrokColors.TextPrimary,
            textContentColor = GrokColors.TextSecondary,
            title = { Text("Wipe all stored keys?") },
            text = {
                Text("This permanently erases all encrypted API keys and proxy tokens from Android Keystore storage on this phone.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.wipeAllSecrets()
                        confirmWipeKeys = false
                    },
                ) {
                    Text("Wipe Keys", color = GrokColors.Danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmWipeKeys = false }) {
                    Text("Cancel", color = GrokColors.TextPrimary)
                }
            },
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(GrokColors.Background),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            AgentHeaderCard(
                state = state,
                onNavigateBack = onNavigateBack,
            )
        }

        state.statusBanner?.let { banner ->
            item {
                StatusBanner(
                    message = banner,
                    isError = banner.contains("failed", ignoreCase = true) ||
                        banner.contains("empty", ignoreCase = true),
                    onDismiss = viewModel::dismissBanner,
                )
            }
        }

        item {
            GrokSectionCard(
                title = "Connection Mode",
                subtitle = "Free-first BYOK stays on-device; Proxy mode prepares Phase 5 serverless relay.",
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ConnectionMode.entries.forEach { mode ->
                        val selected = prefs.connectionMode == mode
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { viewModel.setConnectionMode(mode) },
                            color = if (selected) GrokColors.Accent else GrokColors.SurfaceElevated,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                1.dp,
                                if (selected) GrokColors.Accent else GrokColors.Border,
                            ),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = mode.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (selected) GrokColors.AccentContent else GrokColors.TextPrimary,
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = mode.subtitle,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) {
                                        GrokColors.AccentContent.copy(alpha = 0.78f)
                                    } else {
                                        GrokColors.TextSecondary
                                    },
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            GrokSectionCard(
                title = "AI Provider & Model",
                subtitle = activeProvider.freeTierSummary,
            ) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(AiProvider.entries) { provider ->
                        val selected = provider == activeProvider
                        FilterChip(
                            selected = selected,
                            onClick = { viewModel.selectProvider(provider) },
                            label = { Text(provider.displayName) },
                            colors = grokChipColors(),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                val presets = FreeModelCatalog.presetsFor(activeProvider)
                if (presets.isNotEmpty()) {
                    Text(
                        text = "Free-Tier Presets",
                        style = MaterialTheme.typography.labelMedium,
                        color = GrokColors.TextSecondary,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    presets.forEach { preset ->
                        val isSelected = prefs.effectiveModelId() == preset.id
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp)
                                .clickable {
                                    customModelDraft = preset.id
                                    viewModel.setModelForProvider(activeProvider, preset.id)
                                },
                            color = if (isSelected) GrokColors.SurfaceElevated else GrokColors.Background,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) GrokColors.TextPrimary else GrokColors.Border,
                            ),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = preset.displayName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = GrokColors.TextPrimary,
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        PillBadge(
                                            text = preset.badge,
                                            containerColor = GrokColors.SurfaceElevated,
                                            contentColor = GrokColors.Emerald,
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(2.dp))
                                    val caps = buildList {
                                        add(preset.contextLabel)
                                        if (preset.supportsVision) add("Vision/Docs")
                                        if (preset.supportsTools) add("Tools")
                                        if (preset.supportsThinking) add("Thinking")
                                    }.joinToString(" · ")
                                    Text(
                                        text = "${preset.id}  •  $caps",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = GrokColors.TextSecondary,
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "Selected model",
                                        tint = GrokColors.Emerald,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }

                OutlinedTextField(
                    value = customModelDraft,
                    onValueChange = { customModelDraft = it },
                    label = { Text("Active or Custom Model ID") },
                    singleLine = true,
                    colors = grokFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = {
                        TextButton(
                            onClick = { viewModel.setModelForProvider(activeProvider, customModelDraft) },
                        ) {
                            Text("Apply", color = GrokColors.Accent)
                        }
                    },
                )

                if (activeProvider.supportsCustomBaseUrl && prefs.connectionMode == ConnectionMode.BYOK) {
                    Spacer(modifier = Modifier.height(8.dp))
                    val customUrlValid = customBaseUrlDraft.isBlank() ||
                        UrlSecurityValidator.validateHttpsEndpoint(customBaseUrlDraft) is EndpointValidation.Valid
                    OutlinedTextField(
                        value = customBaseUrlDraft,
                        onValueChange = {
                            customBaseUrlDraft = it
                            viewModel.setCustomProviderBaseUrl(it)
                        },
                        label = { Text("HTTPS OpenAI Base URL") },
                        placeholder = { Text("https://api.example.com/v1") },
                        isError = !customUrlValid,
                        singleLine = true,
                        colors = grokFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                PrivacyNoticeRow(
                    notice = activeProvider.privacyNotice,
                    acknowledged = prefs.acknowledgedFreeTierPrivacy,
                    onToggle = viewModel::setAcknowledgedFreeTierPrivacy,
                )
            }
        }

        if (prefs.connectionMode == ConnectionMode.BYOK) {
            item {
                SecretVaultCard(
                    title = "${activeProvider.displayName} API Key (Keystore AES-256-GCM)",
                    subtitle = if (activeProvider.keySignupUrl.isNotBlank()) {
                        "Create a free personal key at ${activeProvider.keySignupUrl}"
                    } else {
                        "Encrypted on this device; never hardcoded or included in backups."
                    },
                    summary = storedMainSecret,
                    draftValue = keyDraft,
                    onDraftChange = { keyDraft = it },
                    revealValue = revealKey,
                    onToggleReveal = { revealKey = !revealKey },
                    placeholder = "Paste your API key",
                    onSave = {
                        viewModel.saveSecret(activeSecretSlot, keyDraft)
                        keyDraft = ""
                        revealKey = false
                    },
                    onDelete = { viewModel.deleteSecret(activeSecretSlot) },
                )
            }
        } else {
            item {
                GrokSectionCard(
                    title = "Cloudflare Worker & HTTPS Proxy",
                    subtitle = "Self-host the template under android-app/cloudflare-worker/ so upstream LLM keys stay in Worker secrets and never ship in the APK.",
                ) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(ProxyPlatform.entries) { platform ->
                            FilterChip(
                                selected = prefs.proxyPlatform == platform,
                                onClick = { viewModel.selectProxyPlatform(platform) },
                                label = { Text(platform.label) },
                                colors = grokChipColors(),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "${prefs.proxyPlatform.label}: ${prefs.proxyPlatform.freeTierSummary}",
                        style = MaterialTheme.typography.labelMedium,
                        color = GrokColors.TextSecondary,
                    )
                    if (prefs.proxyPlatform == ProxyPlatform.CLOUDFLARE_WORKER) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Surface(
                            color = GrokColors.Background,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, GrokColors.Border),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "Worker Secrets Required (android-app/cloudflare-worker):",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = GrokColors.TextPrimary,
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "npx wrangler secret put REA_CLIENT_TOKEN\n" +
                                        "npx wrangler secret put GEMINI_API_KEY\n" +
                                        "npx wrangler secret put GROQ_API_KEY\n" +
                                        "npx wrangler secret put OPENROUTER_API_KEY",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = GrokColors.TextSecondary,
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    val proxyValidation = if (proxyUrlDraft.isBlank()) {
                        null
                    } else {
                        UrlSecurityValidator.validateHttpsEndpoint(proxyUrlDraft)
                    }
                    OutlinedTextField(
                        value = proxyUrlDraft,
                        onValueChange = {
                            proxyUrlDraft = it
                            viewModel.setProxyBaseUrl(it)
                        },
                        label = { Text("Proxy HTTPS Base URL") },
                        placeholder = { Text(prefs.proxyPlatform.exampleUrl) },
                        isError = proxyValidation is EndpointValidation.Invalid,
                        supportingText = if (proxyValidation is EndpointValidation.Invalid) {
                            { Text(proxyValidation.reason, color = GrokColors.Danger) }
                        } else null,
                        singleLine = true,
                        colors = grokFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            item {
                SecretVaultCard(
                    title = "Proxy Client Token (Keystore)",
                    subtitle = "Matches REA_CLIENT_TOKEN in your Cloudflare Worker; stored AES-256-GCM encrypted in Android Keystore.",
                    summary = storedMainSecret,
                    draftValue = keyDraft,
                    onDraftChange = { keyDraft = it },
                    revealValue = revealKey,
                    onToggleReveal = { revealKey = !revealKey },
                    placeholder = "Enter proxy bearer token",
                    onSave = {
                        viewModel.saveSecret(SecretSlot.PROXY_CLIENT_TOKEN, keyDraft)
                        keyDraft = ""
                        revealKey = false
                    },
                    onDelete = { viewModel.deleteSecret(SecretSlot.PROXY_CLIENT_TOKEN) },
                )
            }
        }

        item {
            ConnectionTestCard(
                isChecking = state.isCheckingConnection,
                result = state.lastConnectionResult,
                onTestClick = viewModel::testConnection,
            )
        }

        item {
            GrokSectionCard(
                title = "Free-Tier Web Search",
                subtitle = "REA retrieves live web citations via your selected free provider without paid search add-ons.",
            ) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SearchProvider.entries) { search ->
                        FilterChip(
                            selected = prefs.searchProvider == search,
                            onClick = { viewModel.selectSearchProvider(search) },
                            label = { Text(search.displayName) },
                            colors = grokChipColors(),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = prefs.searchProvider.freeTierSummary,
                    style = MaterialTheme.typography.labelMedium,
                    color = GrokColors.TextSecondary,
                )
                if (prefs.searchProvider.requiresKey) {
                    Spacer(modifier = Modifier.height(8.dp))
                    InlineSecretRow(
                        summary = storedTavilySecret,
                        draftValue = tavilyKeyDraft,
                        onDraftChange = { tavilyKeyDraft = it },
                        revealValue = revealTavily,
                        onToggleReveal = { revealTavily = !revealTavily },
                        label = "Tavily Free Key",
                        onSave = {
                            viewModel.saveSecret(SecretSlot.SEARCH_TAVILY, tavilyKeyDraft)
                            tavilyKeyDraft = ""
                            revealTavily = false
                        },
                        onDelete = { viewModel.deleteSecret(SecretSlot.SEARCH_TAVILY) },
                    )
                }
                if (prefs.searchProvider.requiresCustomUrl) {
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = customSearchUrlDraft,
                        onValueChange = {
                            customSearchUrlDraft = it
                            viewModel.setCustomSearchUrl(it)
                        },
                        label = { Text("SearXNG HTTPS URL") },
                        placeholder = { Text("https://search.yourdomain.example") },
                        singleLine = true,
                        colors = grokFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        item {
            GrokSectionCard(
                title = "4GB RAM & Agent Runtime",
                subtitle = "Tune ExoPlayer buffers, Coil cache, and default reasoning behavior.",
            ) {
                val budget = state.memoryBudget
                Surface(
                    color = GrokColors.Background,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, GrokColors.Border),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Memory,
                            contentDescription = null,
                            tint = if (budget.tier == RamTier.CONSTRAINED_4GB) {
                                GrokColors.Emerald
                            } else {
                                GrokColors.TextPrimary
                            },
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "${budget.tier.label}" +
                                    if (budget.totalRamMb > 0) " (${budget.totalRamMb} MB RAM)" else "",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = GrokColors.TextPrimary,
                            )
                            Text(
                                text = "ExoPlayer cap: ${budget.exoBufferConfig.targetBufferBytes / (1024 * 1024)} MB · " +
                                    "Coil cache: ${(budget.coilMemoryCachePercent * 100).toInt()}% · " +
                                    "Chat window: ${budget.maxChatContextMessages} msgs",
                                style = MaterialTheme.typography.labelMedium,
                                color = GrokColors.TextSecondary,
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(LowRamPreference.entries) { pref ->
                        FilterChip(
                            selected = prefs.lowRamPreference == pref,
                            onClick = { viewModel.setLowRamPreference(pref) },
                            label = { Text(pref.label) },
                            colors = grokChipColors(),
                        )
                    }
                }
                HorizontalDivider(
                    color = GrokColors.Border,
                    modifier = Modifier.padding(vertical = 10.dp),
                )
                PreferenceSwitchRow(
                    title = "Thinking Progress Summary",
                    subtitle = "Show concise progress status (private reasoning is never exposed).",
                    checked = prefs.thinkingEnabled,
                    onCheckedChange = viewModel::setThinkingEnabled,
                )
                if (prefs.thinkingEnabled) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(bottom = 8.dp),
                    ) {
                        items(ThinkingDepth.entries) { depth ->
                            FilterChip(
                                selected = prefs.thinkingDepth == depth,
                                onClick = { viewModel.setThinkingDepth(depth) },
                                label = { Text("Thinking: ${depth.label}") },
                                colors = grokChipColors(),
                            )
                        }
                    }
                }
                PreferenceSwitchRow(
                    title = "Auto Provider Fallback",
                    subtitle = "Switch automatically to another keyed free provider on 429 or outage.",
                    checked = prefs.fallbackEnabled,
                    onCheckedChange = viewModel::setFallbackEnabled,
                )
                PreferenceSwitchRow(
                    title = "Enable Web Search by Default",
                    subtitle = "Allow live read-only web citations in agent turns.",
                    checked = prefs.webSearchEnabled,
                    onCheckedChange = viewModel::setWebSearchEnabled,
                )
                PreferenceSwitchRow(
                    title = "Enable Agent Action Tools",
                    subtitle = "Let REA propose web lookups, catalog queries, and approved playlist edits.",
                    checked = prefs.toolsEnabled,
                    onCheckedChange = viewModel::setToolsEnabled,
                )
                PreferenceSwitchRow(
                    title = "Auto-Speak Responses",
                    subtitle = "Read replies aloud with Android TextToSpeech.",
                    checked = prefs.voiceAutoSpeakEnabled,
                    onCheckedChange = viewModel::setVoiceAutoSpeakEnabled,
                )
            }
        }

        item {
            GrokSectionCard(
                title = "Vault Security",
                subtitle = "${state.secretSummaries.size} encrypted slot(s) stored in Android Keystore.",
            ) {
                OutlinedButton(
                    onClick = { confirmWipeKeys = true },
                    enabled = state.secretSummaries.isNotEmpty(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = GrokColors.Danger),
                    border = BorderStroke(1.dp, GrokColors.Border),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Wipe All Stored Keys")
                }
            }
        }
    }
}

@Composable
private fun AgentHeaderCard(
    state: AgentConfigUiState,
    onNavigateBack: (() -> Unit)? = null,
) {
    Surface(
        color = GrokColors.Surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, GrokColors.Border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    if (onNavigateBack != null) {
                        IconButton(onClick = onNavigateBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back to chat",
                                tint = GrokColors.TextPrimary,
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(GrokColors.SurfaceElevated),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = GrokColors.TextPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                    }
                    Column {
                        Text(
                            text = "Model & API Setup",
                            style = MaterialTheme.typography.titleLarge,
                            color = GrokColors.TextPrimary,
                        )
                        Text(
                            text = "Free-First BYOK · Keystore Vault",
                            style = MaterialTheme.typography.labelMedium,
                            color = GrokColors.TextSecondary,
                        )
                    }
                }
                PillBadge(
                    text = if (state.isReadyForChat) "Configured" else "Key Needed",
                    containerColor = GrokColors.SurfaceElevated,
                    contentColor = if (state.isReadyForChat) GrokColors.Emerald else GrokColors.Amber,
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Active route: ${state.preferences.connectionMode.label} · " +
                    "${state.preferences.selectedProvider.displayName} (${state.preferences.effectiveModelId()})",
                style = MaterialTheme.typography.bodyMedium,
                color = GrokColors.TextSecondary,
            )
        }
    }
}

@Composable
private fun GrokSectionCard(
    title: String,
    subtitle: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        color = GrokColors.Surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, GrokColors.Border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = GrokColors.TextPrimary,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = GrokColors.TextSecondary,
            )
            Spacer(modifier = Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun SecretVaultCard(
    title: String,
    subtitle: String,
    summary: StoredSecretSummary?,
    draftValue: String,
    onDraftChange: (String) -> Unit,
    revealValue: Boolean,
    onToggleReveal: () -> Unit,
    placeholder: String,
    onSave: () -> Unit,
    onDelete: () -> Unit,
) {
    GrokSectionCard(title = title, subtitle = subtitle) {
        InlineSecretRow(
            summary = summary,
            draftValue = draftValue,
            onDraftChange = onDraftChange,
            revealValue = revealValue,
            onToggleReveal = onToggleReveal,
            label = placeholder,
            onSave = onSave,
            onDelete = onDelete,
        )
    }
}

@Composable
private fun InlineSecretRow(
    summary: StoredSecretSummary?,
    draftValue: String,
    onDraftChange: (String) -> Unit,
    revealValue: Boolean,
    onToggleReveal: () -> Unit,
    label: String,
    onSave: () -> Unit,
    onDelete: () -> Unit,
) {
    if (summary != null) {
        Surface(
            color = GrokColors.Background,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(
                1.dp,
                if (summary.isCorrupted) GrokColors.Danger else GrokColors.Border,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = if (summary.isCorrupted) GrokColors.Danger else GrokColors.Emerald,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (summary.isCorrupted) {
                            "Corrupted key — please re-save"
                        } else {
                            "Encrypted: ${summary.maskedHint}"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = GrokColors.TextPrimary,
                    )
                }
                TextButton(onClick = onDelete) {
                    Text("Remove", color = GrokColors.Danger)
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
    }

    OutlinedTextField(
        value = draftValue,
        onValueChange = onDraftChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (revealValue) {
            VisualTransformation.None
        } else {
            PasswordVisualTransformation()
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Rounded.Key,
                contentDescription = null,
                tint = GrokColors.TextSecondary,
            )
        },
        trailingIcon = {
            IconButton(onClick = onToggleReveal) {
                Icon(
                    imageVector = if (revealValue) {
                        Icons.Rounded.VisibilityOff
                    } else {
                        Icons.Rounded.Visibility
                    },
                    contentDescription = if (revealValue) "Hide key" else "Show key",
                    tint = GrokColors.TextSecondary,
                )
            }
        },
        colors = grokFieldColors(),
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(modifier = Modifier.height(8.dp))
    Button(
        onClick = onSave,
        enabled = draftValue.isNotBlank(),
        colors = ButtonDefaults.buttonColors(
            containerColor = GrokColors.Accent,
            contentColor = GrokColors.AccentContent,
        ),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(if (summary == null) "Encrypt & Save" else "Replace Stored Key")
    }
}

@Composable
private fun ConnectionTestCard(
    isChecking: Boolean,
    result: ConnectionCheckResult?,
    onTestClick: () -> Unit,
) {
    GrokSectionCard(
        title = "Verify API Connectivity",
        subtitle = "Runs a lightweight read-only check without burning chat completion tokens.",
    ) {
        Button(
            onClick = onTestClick,
            enabled = !isChecking,
            colors = ButtonDefaults.buttonColors(
                containerColor = GrokColors.Accent,
                contentColor = GrokColors.AccentContent,
            ),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (isChecking) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = GrokColors.AccentContent,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Checking...")
            } else {
                Icon(
                    imageVector = Icons.Rounded.Public,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Test Connection")
            }
        }

        if (result != null) {
            Spacer(modifier = Modifier.height(10.dp))
            val (color, title, body) = when (result) {
                is ConnectionCheckResult.Success -> Triple(
                    GrokColors.Emerald,
                    "Connected: ${result.endpointLabel}",
                    result.detail,
                )
                is ConnectionCheckResult.InvalidConfiguration -> Triple(
                    GrokColors.Amber,
                    "Setup incomplete",
                    result.message,
                )
                is ConnectionCheckResult.Unauthorized -> Triple(
                    GrokColors.Danger,
                    "Unauthorized (${result.httpCode})",
                    result.detail,
                )
                is ConnectionCheckResult.RateLimited -> Triple(
                    GrokColors.Amber,
                    "Free tier rate limit (429)",
                    result.detail,
                )
                is ConnectionCheckResult.HttpFailure -> Triple(
                    GrokColors.Danger,
                    "HTTP ${result.httpCode}",
                    result.detail,
                )
                is ConnectionCheckResult.NetworkFailure -> Triple(
                    GrokColors.Danger,
                    "Network error",
                    result.detail,
                )
            }
            Surface(
                color = GrokColors.Background,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, color.copy(alpha = 0.65f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = color,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = body,
                        style = MaterialTheme.typography.labelMedium,
                        color = GrokColors.TextSecondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun PrivacyNoticeRow(
    notice: String,
    acknowledged: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Surface(
        color = GrokColors.Background,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, GrokColors.Border),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggle(!acknowledged) },
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = acknowledged,
                onCheckedChange = onToggle,
                colors = CheckboxDefaults.colors(
                    checkedColor = GrokColors.Accent,
                    checkmarkColor = GrokColors.AccentContent,
                    uncheckedColor = GrokColors.TextSecondary,
                ),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = notice,
                    style = MaterialTheme.typography.labelMedium,
                    color = GrokColors.TextSecondary,
                )
            }
        }
    }
}

@Composable
private fun PreferenceSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = GrokColors.TextPrimary,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = GrokColors.TextSecondary,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = GrokColors.AccentContent,
                checkedTrackColor = GrokColors.Accent,
                uncheckedThumbColor = GrokColors.TextSecondary,
                uncheckedTrackColor = GrokColors.SurfaceElevated,
            ),
        )
    }
}

@Composable
private fun StatusBanner(
    message: String,
    isError: Boolean,
    onDismiss: () -> Unit,
) {
    val accent = if (isError) GrokColors.Danger else GrokColors.Emerald
    Surface(
        color = GrokColors.SurfaceElevated,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = if (isError) Icons.Rounded.WarningAmber else Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.labelMedium,
                    color = GrokColors.TextPrimary,
                )
            }
            TextButton(onClick = onDismiss) {
                Text("OK", color = GrokColors.TextPrimary)
            }
        }
    }
}

@Composable
private fun PillBadge(
    text: String,
    containerColor: Color,
    contentColor: Color,
) {
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, GrokColors.Border),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun grokChipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = GrokColors.Accent,
    selectedLabelColor = GrokColors.AccentContent,
    containerColor = GrokColors.SurfaceElevated,
    labelColor = GrokColors.TextPrimary,
)

@Composable
private fun grokFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = GrokColors.Accent,
    unfocusedBorderColor = GrokColors.Border,
    focusedTextColor = GrokColors.TextPrimary,
    unfocusedTextColor = GrokColors.TextPrimary,
    focusedLabelColor = GrokColors.TextPrimary,
    unfocusedLabelColor = GrokColors.TextSecondary,
    cursorColor = GrokColors.Accent,
)

package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.model.AntigravityModel
import com.example.model.AuthState
import com.example.model.ChatMessage
import com.example.model.CodeBlock
import com.example.model.EngineStatus
import com.example.model.FileDiff
import com.example.model.LogLevel
import com.example.model.MessageRole
import com.example.model.WorkspaceInfo
import com.example.ui.theme.LocalAntigravityColors

/**
 * Stage 3: Ultra-Minimalist Main Workspace.
 * Distraction-free obsidian canvas (#09090B), streamlined single-row top bar,
 * clean chat/code/diff stream, and floating capsule bottom input bar.
 */
@Composable
fun MainScreen(
    viewModel: MainViewModel,
    onRequestPickWorkspace: () -> Unit,
    onRequestStartEngine: (forceReinstall: Boolean) -> Unit,
    onRequestGoogleSignIn: () -> Unit,
    onOpenDetectedOAuthUrl: (String) -> Unit,
    onOpenLogs: () -> Unit,
    onOpenSetup: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val engineStatus by viewModel.engineStatus.collectAsStateWithLifecycle()
    val authState by viewModel.authState.collectAsStateWithLifecycle()
    val logs by viewModel.terminalLogs.collectAsStateWithLifecycle()
    val pendingOAuthUrl by viewModel.pendingOAuthUrl.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    var showAccountDialog by remember { mutableStateOf(false) }

    val hasStderrLogs = remember(logs) { logs.any { it.level == LogLevel.STDERR } }

    LaunchedEffect(uiState.snackbarMessage) {
        val message = uiState.snackbarMessage
        if (!message.isNullOrBlank()) {
            snackbarHostState.showSnackbar(message)
            viewModel.clearSnackbar()
        }
    }

    LaunchedEffect(uiState.messages.size) {
        if (uiState.messages.isNotEmpty()) {
            listState.animateScrollToItem(uiState.messages.lastIndex)
        }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("main_workspace_screen"),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            MinimalWorkspaceTopBar(
                engineStatus = engineStatus,
                workspace = uiState.workspace,
                authState = authState,
                hasStderrLogs = hasStderrLogs,
                onToggleEngine = {
                    val active = engineStatus is EngineStatus.Ready ||
                        engineStatus is EngineStatus.Booting ||
                        engineStatus is EngineStatus.Bootstrapping
                    if (active) viewModel.stopEngine() else onRequestStartEngine(false)
                },
                onPickWorkspace = onRequestPickWorkspace,
                onAccountClick = { showAccountDialog = true },
                onOpenLogs = onOpenLogs
            )
        },
        bottomBar = {
            FloatingCapsuleInputBar(
                promptInput = uiState.promptInput,
                onPromptChange = viewModel::onPromptInputChange,
                isStreaming = uiState.isStreaming,
                isEngineReady = engineStatus is EngineStatus.Ready,
                models = uiState.models,
                selectedModel = uiState.selectedModel,
                onSelectModel = viewModel::selectModel,
                onSend = { viewModel.sendPrompt() },
                onStopStream = viewModel::cancelActiveStream
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp)
            ) {
                // Quiet slim progress bar only while bootstrapping
                if (engineStatus is EngineStatus.Bootstrapping) {
                    val boot = engineStatus as EngineStatus.Bootstrapping
                    LinearProgressIndicator(
                        progress = { boot.progress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp),
                        color = LocalAntigravityColors.current.accent,
                        trackColor = LocalAntigravityColors.current.hairline
                    )
                }

                // Minimal inline OAuth banner when server requests Chrome Custom Tabs sign-in
                AnimatedVisibility(visible = !pendingOAuthUrl.isNullOrBlank()) {
                    pendingOAuthUrl?.let { url ->
                        MinimalOAuthStrip(onSignIn = { onOpenDetectedOAuthUrl(url) })
                    }
                }

                if (uiState.messages.isEmpty()) {
                    MinimalEmptyChatCanvas(
                        engineStatus = engineStatus,
                        workspace = uiState.workspace,
                        onStartEngine = { onRequestStartEngine(false) },
                        onOpenLogs = onOpenLogs,
                        onStarterPromptClick = { prompt -> viewModel.sendPrompt(prompt) }
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp)
                    ) {
                        items(uiState.messages, key = { it.id }) { message ->
                            MinimalChatMessageItem(
                                message = message,
                                onApplyCode = viewModel::applyCodeBlock,
                                onApplyDiff = { diff -> viewModel.applyFileDiff(message.id, diff) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAccountDialog) {
        MinimalAccountDialog(
            authState = authState,
            engineStatus = engineStatus,
            onDismiss = { showAccountDialog = false },
            onSignInWithGoogle = {
                showAccountDialog = false
                onRequestGoogleSignIn()
            },
            onOpenSetupScreen = {
                showAccountDialog = false
                onOpenSetup()
            }
        )
    }
}

@Composable
private fun MinimalWorkspaceTopBar(
    engineStatus: EngineStatus,
    workspace: WorkspaceInfo?,
    authState: AuthState,
    hasStderrLogs: Boolean,
    onToggleEngine: () -> Unit,
    onPickWorkspace: () -> Unit,
    onAccountClick: () -> Unit,
    onOpenLogs: () -> Unit
) {
    val extColors = LocalAntigravityColors.current
    val pulseTransition = rememberInfiniteTransition(label = "top_status_dot")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glow_alpha"
    )

    val (dotColor, shouldPulse) = when (engineStatus) {
        is EngineStatus.Ready -> extColors.statusReady to false
        is EngineStatus.Booting, is EngineStatus.Bootstrapping -> extColors.statusBooting to true
        is EngineStatus.Error -> extColors.statusError to false
        is EngineStatus.Stopped -> extColors.statusStopped to false
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Left: tiny glowing engine status dot + compact selected folder pill
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onToggleEngine)
                        .testTag("engine_status_dot"),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .alpha(if (shouldPulse) pulseAlpha * 0.45f else 0.24f)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .alpha(if (shouldPulse) pulseAlpha else 1f)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, extColors.hairline),
                    modifier = Modifier
                        .heightIn(min = 36.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onPickWorkspace)
                        .testTag("workspace_picker_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FolderOpen,
                            contentDescription = stringResource(R.string.cd_workspace_picker),
                            tint = if (workspace != null) extColors.accent else extColors.textMuted,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = workspace?.displayName ?: stringResource(R.string.label_no_workspace),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (workspace != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Right: subtle account icon + small terminal logs icon button
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onAccountClick,
                    modifier = Modifier.testTag("google_account_button")
                ) {
                    Icon(
                        imageVector = if (authState is AuthState.SignedIn) {
                            Icons.Rounded.CheckCircle
                        } else {
                            Icons.Outlined.AccountCircle
                        },
                        contentDescription = stringResource(R.string.cd_google_account),
                        tint = if (authState is AuthState.SignedIn) {
                            extColors.statusReady
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(21.dp)
                    )
                }

                Box(contentAlignment = Alignment.TopEnd) {
                    IconButton(
                        onClick = onOpenLogs,
                        modifier = Modifier.testTag("open_logs_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Terminal,
                            contentDescription = stringResource(R.string.cd_open_logs),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    if (hasStderrLogs) {
                        Box(
                            modifier = Modifier
                                .padding(top = 12.dp, end = 12.dp)
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(extColors.statusError)
                        )
                    }
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = extColors.hairline)
    }
}

@Composable
private fun MinimalOAuthStrip(onSignIn: () -> Unit) {
    val extColors = LocalAntigravityColors.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, extColors.accent.copy(alpha = 0.35f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Google ID sign-in requested",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            TextButton(
                onClick = onSignIn,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("launch_oauth_custom_tab_button")
            ) {
                Text("Continue", color = extColors.accent)
            }
        }
    }
}

@Composable
private fun MinimalEmptyChatCanvas(
    engineStatus: EngineStatus,
    workspace: WorkspaceInfo?,
    onStartEngine: () -> Unit,
    onOpenLogs: () -> Unit,
    onStarterPromptClick: (String) -> Unit
) {
    val extColors = LocalAntigravityColors.current
    val primaryColor = MaterialTheme.colorScheme.primary

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
            modifier = Modifier.widthIn(max = 380.dp)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, extColors.hairline),
                modifier = Modifier.size(52.dp)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawMonochromeEmblem(
                        center = Offset(size.width / 2f, size.height / 2f),
                        emblemSize = size.minDimension * 0.48f,
                        color = primaryColor.copy(alpha = 0.9f)
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = workspace?.displayName ?: stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = when (engineStatus) {
                        is EngineStatus.Ready -> "Connected on 127.0.0.1:${engineStatus.port}"
                        is EngineStatus.Booting -> "Starting ARM64 engine…"
                        is EngineStatus.Bootstrapping -> engineStatus.stage
                        is EngineStatus.Error -> "Engine offline · tap terminal to inspect"
                        is EngineStatus.Stopped -> "Engine stopped"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = extColors.textMuted,
                    textAlign = TextAlign.Center
                )
            }

            if (engineStatus is EngineStatus.Stopped || engineStatus is EngineStatus.Error) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(50))
                            .clickable(onClick = onStartEngine)
                            .testTag("empty_start_engine_pill")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.label_start_engine),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }

                    if (engineStatus is EngineStatus.Error) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, extColors.hairline),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(50))
                                .clickable(onClick = onOpenLogs)
                                .testTag("empty_open_logs_pill")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "View Logs",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            if (engineStatus is EngineStatus.Ready) {
                Spacer(modifier = Modifier.height(6.dp))
                val suggestions = listOf(
                    "Summarize the project architecture",
                    "Inspect code for bugs and propose a diff",
                    "Add unit tests for the main module"
                )
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    suggestions.forEach { suggestion ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, extColors.hairline),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onStarterPromptClick(suggestion) }
                        ) {
                            Text(
                                text = suggestion,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MinimalChatMessageItem(
    message: ChatMessage,
    onApplyCode: (CodeBlock, String) -> Unit,
    onApplyDiff: (FileDiff) -> Unit
) {
    val isUser = message.role == MessageRole.USER
    val extColors = LocalAntigravityColors.current

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (isUser) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, extColors.hairline),
                modifier = Modifier.widthIn(max = 310.dp)
            ) {
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)
                )
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (message.isStreaming) {
                    Text(
                        text = "${message.modelId ?: "antigravity"} · streaming",
                        style = MaterialTheme.typography.labelSmall,
                        color = extColors.accent
                    )
                }

                if (message.text.isNotBlank()) {
                    Text(
                        text = message.text,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }

                message.codeBlocks.forEach { block ->
                    CodeBlockCard(
                        codeBlock = block,
                        onApplyCode = onApplyCode
                    )
                }

                message.fileDiffs.forEach { diff ->
                    FileDiffCard(
                        diff = diff,
                        onApplyDiff = { onApplyDiff(diff) }
                    )
                }
            }
        }
    }
}

/**
 * Floating Capsule Input Bar floating cleanly above the navigation bar and IME.
 * Houses a borderless prompt field, compact model selector chip, and circular send/stop action.
 */
@Composable
private fun FloatingCapsuleInputBar(
    promptInput: String,
    onPromptChange: (String) -> Unit,
    isStreaming: Boolean,
    isEngineReady: Boolean,
    models: List<AntigravityModel>,
    selectedModel: AntigravityModel,
    onSelectModel: (AntigravityModel) -> Unit,
    onSend: () -> Unit,
    onStopStream: () -> Unit
) {
    val extColors = LocalAntigravityColors.current
    var modelMenuExpanded by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(28.dp),
            border = BorderStroke(1.dp, extColors.hairline),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 680.dp)
                .testTag("floating_capsule_input")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Borderless minimalist prompt text field
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 10.dp)
                ) {
                    if (promptInput.isEmpty()) {
                        Text(
                            text = stringResource(R.string.label_prompt_hint),
                            style = MaterialTheme.typography.bodyLarge,
                            color = extColors.textMuted
                        )
                    }
                    BasicTextField(
                        value = promptInput,
                        onValueChange = onPromptChange,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(extColors.accent),
                        maxLines = 5,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { onSend() }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("prompt_input")
                    )
                }

                // Compact capsule action row: Model chip on left, circular Send/Stop on right
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, extColors.hairline),
                            modifier = Modifier
                                .heightIn(min = 36.dp)
                                .clip(RoundedCornerShape(50))
                                .clickable { modelMenuExpanded = true }
                                .testTag("model_selector_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = selectedModel.displayName.removePrefix("Antigravity "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = stringResource(R.string.cd_model_selector),
                                    tint = extColors.textMuted,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = modelMenuExpanded,
                            onDismissRequest = { modelMenuExpanded = false },
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            models.forEach { model ->
                                DropdownMenuItem(
                                    text = {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = model.displayName,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = model.badge,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = extColors.accent
                                            )
                                        }
                                    },
                                    onClick = {
                                        modelMenuExpanded = false
                                        onSelectModel(model)
                                    }
                                )
                            }
                        }
                    }

                    val canSend = promptInput.isNotBlank() && isEngineReady
                    FilledIconButton(
                        onClick = if (isStreaming) onStopStream else onSend,
                        enabled = isStreaming || canSend,
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = if (isStreaming) extColors.statusError else MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            disabledContentColor = extColors.textMuted
                        ),
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("send_prompt_button")
                    ) {
                        Icon(
                            imageVector = if (isStreaming) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = stringResource(
                                if (isStreaming) R.string.cd_stop_stream else R.string.cd_send_prompt
                            ),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MinimalAccountDialog(
    authState: AuthState,
    engineStatus: EngineStatus,
    onDismiss: () -> Unit,
    onSignInWithGoogle: () -> Unit,
    onOpenSetupScreen: () -> Unit
) {
    val extColors = LocalAntigravityColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = {
            Text(
                text = "Google Account",
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = when (authState) {
                        is AuthState.SignedIn -> "Signed in as ${authState.email}"
                        is AuthState.AwaitingBrowser -> "Waiting for Chrome Custom Tabs sign-in…"
                        is AuthState.Verifying -> authState.detail
                        is AuthState.AuthError -> authState.reason
                        is AuthState.SignedOut -> "Not signed in to Google ID."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = when (engineStatus) {
                        is EngineStatus.Ready -> "Local server active on 127.0.0.1:${engineStatus.port}"
                        else -> "Engine status: ${engineStatus.javaClass.simpleName}"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = extColors.textMuted
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onSignInWithGoogle,
                modifier = Modifier.testTag("dialog_google_signin_button")
            ) {
                Text(
                    text = if (authState is AuthState.SignedIn) "Re-authenticate" else "Continue with Google",
                    color = extColors.accent
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onOpenSetupScreen,
                modifier = Modifier.testTag("dialog_open_setup_button")
            ) {
                Text("Setup Screen", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}

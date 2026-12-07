package com.example.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.bootstrap.LinuxBootstrapper
import com.example.client.AntigravityLocalClient
import com.example.model.AntigravityModel
import com.example.model.AuthState
import com.example.model.BootstrapEnvironmentStatus
import com.example.model.ChatMessage
import com.example.model.CodeBlock
import com.example.model.EngineStatus
import com.example.model.FileDiff
import com.example.model.LogEntry
import com.example.model.LogLevel
import com.example.model.MessageRole
import com.example.model.ServerEvent
import com.example.model.WorkspaceInfo
import com.example.oauth.OAuthBridgeManager
import com.example.service.AntigravityEngineService
import com.example.service.EngineStateBus
import com.example.workspace.WorkspaceSafManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AppStage {
    SPLASH,
    ONBOARDING,
    MAIN
}

data class MainUiState(
    val appStage: AppStage = AppStage.SPLASH,
    val skippedLogin: Boolean = false,
    val environment: BootstrapEnvironmentStatus? = null,
    val workspace: WorkspaceInfo? = null,
    val models: List<AntigravityModel> = AntigravityLocalClient.DEFAULT_MODELS,
    val selectedModel: AntigravityModel = AntigravityLocalClient.DEFAULT_MODELS.first(),
    val messages: List<ChatMessage> = emptyList(),
    val promptInput: String = "",
    val isStreaming: Boolean = false,
    val snackbarMessage: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val MIN_SPLASH_DURATION_MS = 1_500L
        private const val MAX_SPLASH_FALLBACK_MS = 4_200L
    }

    private val appContext: Context = application.applicationContext
    private val bootstrapper = LinuxBootstrapper(appContext)
    private val workspaceSafManager = WorkspaceSafManager(appContext, bootstrapper)
    private val localClient = AntigravityLocalClient()
    private val oauthBridgeManager = OAuthBridgeManager(localClient)

    val engineStatus: StateFlow<EngineStatus> = EngineStateBus.engineStatus
    val authState: StateFlow<AuthState> = EngineStateBus.authState
    val terminalLogs: StateFlow<List<LogEntry>> = EngineStateBus.logs
    val pendingOAuthUrl: StateFlow<String?> = EngineStateBus.detectedOAuthUrl

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    val activePort: StateFlow<Int?> = EngineStateBus.activePort.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = null
    )

    private var activeStreamJob: Job? = null
    private var hasAutoBooted = false
    private var splashMinimumElapsed = false

    init {
        refreshEnvironmentAndWorkspace()
        observeEngineReadiness()
        observeAuthTransitions()
        coordinateSplashTransition()
    }

    private fun refreshEnvironmentAndWorkspace() {
        viewModelScope.launch {
            val env = bootstrapper.inspectEnvironment()
            val savedWorkspace = workspaceSafManager.restoreSavedWorkspace()
            _uiState.update {
                it.copy(
                    environment = env,
                    workspace = savedWorkspace
                )
            }
            EngineStateBus.appendLog(
                LogLevel.SYSTEM,
                "Init",
                "ABI=${env.primaryAbi} (arm64=${env.isArm64Device}) | rootfs=${env.rootfsReady} | proot=${env.prootReady} | server=${env.serverBinaryReady}"
            )
        }
    }

    /**
     * Ensures the Splash screen plays smoothly for at least MIN_SPLASH_DURATION_MS,
     * transitions immediately once EngineStatus.Ready arrives, or gracefully falls back
     * to Onboarding if boot takes longer or encounters an error.
     */
    private fun coordinateSplashTransition() {
        viewModelScope.launch {
            delay(MIN_SPLASH_DURATION_MS)
            splashMinimumElapsed = true
            evaluateSplashExit(forceFallback = false)

            // Graceful fallback window so users are never stuck on Splash during slow downloads
            delay(MAX_SPLASH_FALLBACK_MS - MIN_SPLASH_DURATION_MS)
            if (_uiState.value.appStage == AppStage.SPLASH) {
                evaluateSplashExit(forceFallback = true)
            }
        }
    }

    private fun evaluateSplashExit(forceFallback: Boolean) {
        if (_uiState.value.appStage != AppStage.SPLASH || !splashMinimumElapsed) return
        val status = engineStatus.value
        val canLeaveSplash = status is EngineStatus.Ready ||
            status is EngineStatus.Error ||
            forceFallback

        if (!canLeaveSplash) return

        val isSignedIn = authState.value is AuthState.SignedIn
        val hasWorkspace = _uiState.value.workspace != null
        val nextStage = if (isSignedIn && hasWorkspace) {
            AppStage.MAIN
        } else {
            AppStage.ONBOARDING
        }
        _uiState.update { it.copy(appStage = nextStage) }
    }

    private fun observeEngineReadiness() {
        viewModelScope.launch {
            engineStatus.collect { status ->
                when (status) {
                    is EngineStatus.Ready -> {
                        val env = bootstrapper.inspectEnvironment()
                        _uiState.update { it.copy(environment = env) }
                        syncModelsAndAuth(status.port)
                        evaluateSplashExit(forceFallback = false)
                    }
                    is EngineStatus.Error -> {
                        evaluateSplashExit(forceFallback = false)
                    }
                    else -> Unit
                }
            }
        }
    }

    private fun observeAuthTransitions() {
        viewModelScope.launch {
            authState.collect { state ->
                if (state is AuthState.SignedIn && _uiState.value.appStage == AppStage.ONBOARDING) {
                    // Auto-advance smoothly to Main Workspace upon Google Sign-In
                    _uiState.update { it.copy(appStage = AppStage.MAIN) }
                }
            }
        }
    }

    /**
     * Called once on app launch from MainActivity to auto-boot the background ARM64 engine
     * while SplashBootScreen is animating.
     */
    fun triggerInitialAutoBoot() {
        if (hasAutoBooted) return
        hasAutoBooted = true
        val current = engineStatus.value
        if (current is EngineStatus.Stopped) {
            startOrBootstrapEngine(forceReinstall = false)
        }
    }

    fun continueWithoutLogin() {
        _uiState.update {
            it.copy(
                skippedLogin = true,
                appStage = AppStage.MAIN
            )
        }
    }

    fun openOnboardingSetup() {
        _uiState.update { it.copy(appStage = AppStage.ONBOARDING) }
    }

    fun returnToMainFromOnboarding() {
        _uiState.update { it.copy(appStage = AppStage.MAIN) }
    }

    private suspend fun syncModelsAndAuth(port: Int) {
        val token = EngineStateBus.sessionToken.value ?: return
        localClient.fetchModels(port, token).onSuccess { serverModels ->
            _uiState.update { current ->
                val selected = serverModels.find { it.id == current.selectedModel.id }
                    ?: serverModels.first()
                current.copy(models = serverModels, selectedModel = selected)
            }
        }
        oauthBridgeManager.syncAuthStatusWithServer()
    }

    fun startOrBootstrapEngine(forceReinstall: Boolean = false) {
        val workspacePath = _uiState.value.workspace?.localMirrorPath
            ?: bootstrapper.workspaceMirrorDir.apply { mkdirs() }.absolutePath
        val intent = AntigravityEngineService.createStartIntent(
            context = appContext,
            workspaceMirrorPath = workspacePath,
            forceBootstrap = forceReinstall
        )
        ContextCompat.startForegroundService(appContext, intent)
    }

    fun stopEngine() {
        cancelActiveStream()
        val intent = AntigravityEngineService.createStopIntent(appContext)
        appContext.startService(intent)
    }

    fun onWorkspaceFolderSelected(treeUri: Uri) {
        viewModelScope.launch {
            workspaceSafManager.selectAndSyncWorkspace(treeUri).fold(
                onSuccess = { info ->
                    _uiState.update {
                        it.copy(
                            workspace = info,
                            snackbarMessage = "Workspace '${info.displayName}' mounted (${info.syncedFileCount} files)"
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(snackbarMessage = "Folder access error: ${err.message}")
                    }
                }
            )
        }
    }

    fun resyncWorkspace() {
        val current = _uiState.value.workspace ?: return
        viewModelScope.launch {
            workspaceSafManager.resyncWorkspace(current).fold(
                onSuccess = { updated ->
                    _uiState.update {
                        it.copy(
                            workspace = updated,
                            snackbarMessage = "Synced ${updated.syncedFileCount} files to /workspace"
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(snackbarMessage = "Resync failed: ${err.message}") }
                }
            )
        }
    }

    fun launchGoogleSignIn(activityContext: Context) {
        viewModelScope.launch {
            val result = oauthBridgeManager.initiateSignIn(activityContext)
            result.onFailure { err ->
                _uiState.update {
                    it.copy(snackbarMessage = err.message ?: "Unable to launch Google ID sign-in")
                }
            }
        }
    }

    fun openDetectedOAuthUrl(activityContext: Context, url: String) {
        val result = oauthBridgeManager.launchChromeCustomTab(activityContext, url)
        result.onFailure { err ->
            _uiState.update { it.copy(snackbarMessage = err.message) }
        }
    }

    fun handleOAuthCallbackIntent(intent: Intent?) {
        viewModelScope.launch {
            val handled = oauthBridgeManager.handleCallbackIntent(intent)
            if (handled) {
                val state = EngineStateBus.authState.value
                if (state is AuthState.SignedIn) {
                    _uiState.update {
                        it.copy(
                            appStage = AppStage.MAIN,
                            snackbarMessage = "Signed in as ${state.email}"
                        )
                    }
                }
            }
        }
    }

    fun onResumeSyncAuth() {
        if (engineStatus.value is EngineStatus.Ready) {
            viewModelScope.launch {
                val synced = oauthBridgeManager.syncAuthStatusWithServer()
                if (synced is AuthState.SignedIn && _uiState.value.appStage == AppStage.ONBOARDING) {
                    _uiState.update { it.copy(appStage = AppStage.MAIN) }
                }
            }
        }
    }

    fun selectModel(model: AntigravityModel) {
        _uiState.update { it.copy(selectedModel = model) }
        val port = EngineStateBus.activePort.value
        val token = EngineStateBus.sessionToken.value
        if (port != null && token != null) {
            viewModelScope.launch {
                localClient.selectModel(port, token, model.id).fold(
                    onSuccess = {
                        EngineStateBus.appendLog(LogLevel.SYSTEM, "Client", "Switched model -> ${model.id}")
                    },
                    onFailure = { err ->
                        EngineStateBus.appendLog(LogLevel.STDERR, "Client", "Model switch notice: ${err.message}")
                    }
                )
            }
        }
    }

    fun onPromptInputChange(value: String) {
        _uiState.update { it.copy(promptInput = value) }
    }

    fun sendPrompt(overrideText: String? = null) {
        val prompt = (overrideText ?: _uiState.value.promptInput).trim()
        if (prompt.isEmpty() || _uiState.value.isStreaming) return

        val readyStatus = engineStatus.value as? EngineStatus.Ready
        val sessionToken = EngineStateBus.sessionToken.value
        if (readyStatus == null || sessionToken.isNullOrBlank()) {
            _uiState.update {
                it.copy(snackbarMessage = "Start the Antigravity ARM64 engine before sending prompts.")
            }
            return
        }

        val model = _uiState.value.selectedModel
        val userMsg = ChatMessage(
            role = MessageRole.USER,
            text = prompt
        )
        val assistantMsg = ChatMessage(
            role = MessageRole.ASSISTANT,
            text = "",
            modelId = model.id,
            isStreaming = true
        )

        _uiState.update {
            it.copy(
                promptInput = if (overrideText == null) "" else it.promptInput,
                messages = it.messages + userMsg + assistantMsg,
                isStreaming = true
            )
        }

        val rawAccumulator = StringBuilder()
        val streamedDiffs = mutableListOf<FileDiff>()

        activeStreamJob = viewModelScope.launch {
            localClient.streamPrompt(
                port = readyStatus.port,
                sessionToken = sessionToken,
                prompt = prompt,
                modelId = model.id,
                workspaceGuestPath = "/workspace"
            ).collect { event ->
                when (event) {
                    is ServerEvent.TextDelta -> {
                        rawAccumulator.append(event.delta)
                        val parsed = localClient.parseAssistantContent(rawAccumulator.toString())
                        updateAssistantMessage(
                            messageId = assistantMsg.id,
                            text = parsed.prose,
                            codeBlocks = parsed.codeBlocks,
                            fileDiffs = (streamedDiffs + parsed.fileDiffs).distinctBy { it.filePath + it.lines.size },
                            isStreaming = true
                        )
                    }

                    is ServerEvent.DiffReceived -> {
                        streamedDiffs.add(event.diff)
                        val parsed = localClient.parseAssistantContent(rawAccumulator.toString())
                        updateAssistantMessage(
                            messageId = assistantMsg.id,
                            text = parsed.prose,
                            codeBlocks = parsed.codeBlocks,
                            fileDiffs = (streamedDiffs + parsed.fileDiffs).distinctBy { it.filePath + it.lines.size },
                            isStreaming = true
                        )
                    }

                    is ServerEvent.Completed -> {
                        val parsed = localClient.parseAssistantContent(rawAccumulator.toString())
                        updateAssistantMessage(
                            messageId = assistantMsg.id,
                            text = parsed.prose.ifBlank {
                                if (parsed.codeBlocks.isEmpty() && streamedDiffs.isEmpty()) {
                                    "Completed with empty response."
                                } else ""
                            },
                            codeBlocks = parsed.codeBlocks,
                            fileDiffs = (streamedDiffs + parsed.fileDiffs).distinctBy { it.filePath + it.lines.size },
                            isStreaming = false
                        )
                        _uiState.update { it.copy(isStreaming = false) }
                    }

                    is ServerEvent.Failed -> {
                        EngineStateBus.appendLog(LogLevel.STDERR, "Client", "Stream error: ${event.error}")
                        val errorText = if (rawAccumulator.isEmpty()) {
                            "Connection error: ${event.error}"
                        } else {
                            "${rawAccumulator}\n\n[Interrupted: ${event.error}]"
                        }
                        val parsed = localClient.parseAssistantContent(errorText)
                        updateAssistantMessage(
                            messageId = assistantMsg.id,
                            text = parsed.prose,
                            codeBlocks = parsed.codeBlocks,
                            fileDiffs = streamedDiffs + parsed.fileDiffs,
                            isStreaming = false
                        )
                        _uiState.update {
                            it.copy(
                                isStreaming = false,
                                snackbarMessage = event.error
                            )
                        }
                    }
                }
            }
        }
    }

    fun cancelActiveStream() {
        activeStreamJob?.cancel()
        activeStreamJob = null
        _uiState.update { state ->
            state.copy(
                isStreaming = false,
                messages = state.messages.map { msg ->
                    if (msg.isStreaming) msg.copy(isStreaming = false) else msg
                }
            )
        }
    }

    fun applyFileDiff(messageId: String, diff: FileDiff) {
        viewModelScope.launch {
            val result = workspaceSafManager.applyFileDiff(_uiState.value.workspace, diff)
            result.fold(
                onSuccess = { path ->
                    _uiState.update { state ->
                        state.copy(
                            messages = state.messages.map { msg ->
                                if (msg.id != messageId) msg
                                else msg.copy(
                                    fileDiffs = msg.fileDiffs.map { d ->
                                        if (d.id == diff.id) d.copy(isApplied = true) else d
                                    }
                                )
                            },
                            snackbarMessage = "Applied diff to $path"
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(snackbarMessage = "Apply failed: ${err.message}")
                    }
                }
            )
        }
    }

    fun applyCodeBlock(codeBlock: CodeBlock, targetRelativePath: String) {
        viewModelScope.launch {
            val result = workspaceSafManager.writeCodeToWorkspace(
                workspace = _uiState.value.workspace,
                relativePath = targetRelativePath,
                code = codeBlock.code
            )
            result.fold(
                onSuccess = { path ->
                    _uiState.update { it.copy(snackbarMessage = "Wrote snippet to $path") }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(snackbarMessage = "Write failed: ${err.message}") }
                }
            )
        }
    }

    fun clearLogs() {
        EngineStateBus.clearLogs()
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    private fun updateAssistantMessage(
        messageId: String,
        text: String,
        codeBlocks: List<CodeBlock>,
        fileDiffs: List<FileDiff>,
        isStreaming: Boolean
    ) {
        _uiState.update { state ->
            state.copy(
                messages = state.messages.map { msg ->
                    if (msg.id == messageId) {
                        msg.copy(
                            text = text,
                            codeBlocks = codeBlocks,
                            fileDiffs = fileDiffs,
                            isStreaming = isStreaming
                        )
                    } else msg
                }
            )
        }
    }
}

package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.AppStage
import com.example.ui.MainScreen
import com.example.ui.MainViewModel
import com.example.ui.OnboardingLoginScreen
import com.example.ui.SplashBootScreen
import com.example.ui.TerminalLogsSheet
import com.example.ui.theme.AntigravityTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private var pendingForceReinstall: Boolean = false

    private val workspaceTreePickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            viewModel.onWorkspaceFolderSelected(treeUri)
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        viewModel.startOrBootstrapEngine(forceReinstall = pendingForceReinstall)
        pendingForceReinstall = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        viewModel.handleOAuthCallbackIntent(intent)

        setContent {
            AntigravityTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                val engineStatus by viewModel.engineStatus.collectAsStateWithLifecycle()
                val authState by viewModel.authState.collectAsStateWithLifecycle()
                val logs by viewModel.terminalLogs.collectAsStateWithLifecycle()

                var showLogsSheet by remember { mutableStateOf(false) }

                // Auto-boot the embedded ARM64 engine cleanly while SplashBootScreen animates
                LaunchedEffect(Unit) {
                    viewModel.triggerInitialAutoBoot()
                }

                Crossfade(
                    targetState = uiState.appStage,
                    animationSpec = tween(durationMillis = 420),
                    label = "antigravity_stage_crossfade"
                ) { stage ->
                    when (stage) {
                        AppStage.SPLASH -> {
                            SplashBootScreen(engineStatus = engineStatus)
                        }

                        AppStage.ONBOARDING -> {
                            OnboardingLoginScreen(
                                engineStatus = engineStatus,
                                authState = authState,
                                workspace = uiState.workspace,
                                snackbarMessage = uiState.snackbarMessage,
                                canNavigateBackToMain = uiState.skippedLogin || uiState.messages.isNotEmpty(),
                                onContinueWithGoogle = {
                                    viewModel.launchGoogleSignIn(this@MainActivity)
                                },
                                onSelectWorkspace = {
                                    workspaceTreePickerLauncher.launch(null)
                                },
                                onContinueWithoutLogin = {
                                    viewModel.continueWithoutLogin()
                                },
                                onOpenLogs = {
                                    showLogsSheet = true
                                },
                                onNavigateBack = {
                                    viewModel.returnToMainFromOnboarding()
                                },
                                onClearSnackbar = viewModel::clearSnackbar
                            )
                        }

                        AppStage.MAIN -> {
                            MainScreen(
                                viewModel = viewModel,
                                onRequestPickWorkspace = {
                                    workspaceTreePickerLauncher.launch(null)
                                },
                                onRequestStartEngine = { forceReinstall ->
                                    startEngineWithNotificationCheck(forceReinstall)
                                },
                                onRequestGoogleSignIn = {
                                    viewModel.launchGoogleSignIn(this@MainActivity)
                                },
                                onOpenDetectedOAuthUrl = { url ->
                                    viewModel.openDetectedOAuthUrl(this@MainActivity, url)
                                },
                                onOpenLogs = {
                                    showLogsSheet = true
                                },
                                onOpenSetup = {
                                    viewModel.openOnboardingSetup()
                                }
                            )
                        }
                    }
                }

                if (showLogsSheet) {
                    TerminalLogsSheet(
                        logs = logs,
                        engineStatus = engineStatus,
                        onDismiss = { showLogsSheet = false },
                        onStartEngine = { startEngineWithNotificationCheck(false) },
                        onStopEngine = viewModel::stopEngine,
                        onRebootstrap = { startEngineWithNotificationCheck(true) },
                        onClearLogs = viewModel::clearLogs
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.handleOAuthCallbackIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        viewModel.onResumeSyncAuth()
    }

    private fun startEngineWithNotificationCheck(forceReinstall: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                pendingForceReinstall = forceReinstall
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        viewModel.startOrBootstrapEngine(forceReinstall = forceReinstall)
    }
}

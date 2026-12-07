package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AuthState
import com.example.model.EngineStatus
import com.example.model.WorkspaceInfo
import com.example.ui.theme.LocalAntigravityColors

/**
 * Stage 2: Dedicated Minimalist Login & Workspace Setup Screen.
 * Generous whitespace, pure white Google sign-in pill, hairline SAF folder picker pill,
 * automatic transition upon Google Sign-In, and subtle skip button for testing.
 */
@Composable
fun OnboardingLoginScreen(
    engineStatus: EngineStatus,
    authState: AuthState,
    workspace: WorkspaceInfo?,
    snackbarMessage: String?,
    canNavigateBackToMain: Boolean,
    onContinueWithGoogle: () -> Unit,
    onSelectWorkspace: () -> Unit,
    onContinueWithoutLogin: () -> Unit,
    onOpenLogs: () -> Unit,
    onNavigateBack: () -> Unit,
    onClearSnackbar: () -> Unit,
    modifier: Modifier = Modifier
) {
    val extColors = LocalAntigravityColors.current
    val primaryColor = MaterialTheme.colorScheme.primary
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(snackbarMessage) {
        if (!snackbarMessage.isNullOrBlank()) {
            snackbarHostState.showSnackbar(snackbarMessage)
            onClearSnackbar()
        }
    }

    if (canNavigateBackToMain) {
        BackHandler(onBack = onNavigateBack)
    }

    val isAuthBusy = authState is AuthState.AwaitingBrowser || authState is AuthState.Verifying

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 28.dp, vertical = 24.dp)
            .testTag("onboarding_login_screen"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 420.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Quiet top status whisper (only shows subtle dot + logs trigger)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val dotColor = when (engineStatus) {
                    is EngineStatus.Ready -> extColors.statusReady
                    is EngineStatus.Booting, is EngineStatus.Bootstrapping -> extColors.statusBooting
                    is EngineStatus.Error -> extColors.statusError
                    is EngineStatus.Stopped -> extColors.statusStopped
                }
                val engineLabel = when (engineStatus) {
                    is EngineStatus.Ready -> "Engine Ready"
                    is EngineStatus.Bootstrapping -> "Bootstrapping"
                    is EngineStatus.Booting -> "Booting"
                    is EngineStatus.Error -> "Engine Logs"
                    is EngineStatus.Stopped -> "Engine Offline"
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, extColors.hairline),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onOpenLogs)
                        .testTag("onboarding_logs_pill")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                        Text(
                            text = engineLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Icon(
                            imageVector = Icons.Rounded.Terminal,
                            contentDescription = stringResource(R.string.cd_open_logs),
                            tint = extColors.textMuted,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }

            // Center hero identity & primary setup pills
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, extColors.hairline),
                    modifier = Modifier.size(64.dp)
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawMonochromeEmblem(
                            center = Offset(size.width / 2f, size.height / 2f),
                            emblemSize = size.minDimension * 0.48f,
                            color = primaryColor
                        )
                    }
                }

                Spacer(modifier = Modifier.height(28.dp))

                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = stringResource(R.string.onboarding_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(44.dp))

                // Primary pill button: Continue with Google (Chrome Custom Tabs)
                Button(
                    onClick = onContinueWithGoogle,
                    enabled = !isAuthBusy,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        disabledContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                        disabledContentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .testTag("onboarding_google_button")
                ) {
                    if (isAuthBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = stringResource(R.string.onboarding_waiting_browser),
                            style = MaterialTheme.typography.labelLarge
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.AccountCircle,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = stringResource(R.string.onboarding_continue_google),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Secondary pill button: Select Workspace Folder (SAF OpenDocumentTree)
                OutlinedButton(
                    onClick = onSelectWorkspace,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (workspace != null) extColors.accent.copy(alpha = 0.45f) else extColors.hairline
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .testTag("onboarding_workspace_button")
                ) {
                    Icon(
                        imageVector = if (workspace != null) Icons.Rounded.Check else Icons.Outlined.FolderOpen,
                        contentDescription = null,
                        tint = if (workspace != null) extColors.accent else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = workspace?.let { "${it.displayName} · ${it.syncedFileCount} files" }
                            ?: stringResource(R.string.onboarding_select_workspace),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Subtle inline auth error whisper if OAuth returned an error
                AnimatedVisibility(visible = authState is AuthState.AuthError) {
                    if (authState is AuthState.AuthError) {
                        Text(
                            text = authState.reason,
                            style = MaterialTheme.typography.bodySmall,
                            color = extColors.statusError,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 14.dp)
                        )
                    }
                }
            }

            // Bottom subtle escape hatch for testing
            TextButton(
                onClick = onContinueWithoutLogin,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("onboarding_skip_button")
            ) {
                Text(
                    text = stringResource(R.string.onboarding_continue_without_login),
                    style = MaterialTheme.typography.bodySmall,
                    color = extColors.textMuted
                )
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}

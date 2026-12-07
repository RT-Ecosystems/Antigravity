package com.example.oauth

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent
import com.example.client.AntigravityLocalClient
import com.example.model.AuthState
import com.example.model.LogLevel
import com.example.service.EngineStateBus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Bridges Google ID OAuth between the embedded ARM64 Antigravity server and Android's
 * Chrome Custom Tabs so sign-in uses a real first-party browser session (avoiding WebView's
 * `403 disallowed_useragent` block) and hands the localhost callback token back to `127.0.0.1:<port>`.
 */
class OAuthBridgeManager(
    private val localClient: AntigravityLocalClient = AntigravityLocalClient()
) {

    companion object {
        private val ALLOWED_OAUTH_HOSTS = setOf(
            "accounts.google.com",
            "oauth2.googleapis.com",
            "antigravity.google.com",
            "signin.google.com"
        )

        private val URL_CANDIDATE_REGEX = Regex("https://[^\\s\"'<>()]+", RegexOption.IGNORE_CASE)

        /**
         * Inspects a stdout/stderr line from the local Antigravity Linux process for an
         * authentic Google OAuth URL. Validates HTTPS scheme, strict Google host allowlist,
         * and optional localhost redirect_uri targeting the active local server port.
         */
        fun extractValidOAuthUrl(logLine: String, activePort: Int?): String? {
            val matches = URL_CANDIDATE_REGEX.findAll(logLine)
            for (match in matches) {
                val candidate = match.value.trimEnd('.', ',', ';', ')', ']')
                if (isTrustedOAuthUrl(candidate, activePort)) {
                    return candidate
                }
            }
            return null
        }

        fun isTrustedOAuthUrl(url: String, activePort: Int?): Boolean {
            val parsed = runCatching { Uri.parse(url) }.getOrNull() ?: return false
            if (!"https".equals(parsed.scheme, ignoreCase = true)) return false
            val host = parsed.host?.lowercase() ?: return false
            if (host !in ALLOWED_OAUTH_HOSTS) return false

            val path = parsed.path?.lowercase().orEmpty()
            val looksLikeOAuth = path.contains("oauth") ||
                path.contains("auth") ||
                parsed.getQueryParameter("client_id") != null ||
                parsed.getQueryParameter("redirect_uri") != null
            if (!looksLikeOAuth) return false

            // If redirect_uri is present, enforce loopback or app custom-scheme callback only
            val redirectUriStr = parsed.getQueryParameter("redirect_uri")
            if (!redirectUriStr.isNullOrBlank()) {
                val redirect = runCatching { Uri.parse(redirectUriStr) }.getOrNull() ?: return false
                val redirectScheme = redirect.scheme?.lowercase()
                val redirectHost = redirect.host?.lowercase()
                val isLoopback = redirectScheme == "http" &&
                    (redirectHost == "127.0.0.1" || redirectHost == "localhost") &&
                    (activePort == null || redirect.port == activePort || redirect.port == -1)
                val isAppScheme = redirectScheme == "antigravity" && redirectHost == "oauth"
                if (!isLoopback && !isAppScheme) return false
            }
            return true
        }
    }

    /**
     * Launches the validated Google OAuth URL in Chrome Custom Tabs with obsidian dark branding.
     */
    fun launchChromeCustomTab(context: Context, authUrl: String): Result<Unit> = runCatching {
        val activePort = EngineStateBus.activePort.value
        require(isTrustedOAuthUrl(authUrl, activePort)) {
            "Blocked untrusted OAuth URL host or redirect target."
        }

        val darkParams = CustomTabColorSchemeParams.Builder()
            .setToolbarColor(Color.parseColor("#0B0E14"))
            .setSecondaryToolbarColor(Color.parseColor("#121721"))
            .setNavigationBarColor(Color.parseColor("#0B0E14"))
            .build()

        val customTabsIntent = CustomTabsIntent.Builder()
            .setDefaultColorSchemeParams(darkParams)
            .setColorScheme(CustomTabsIntent.COLOR_SCHEME_DARK)
            .setShowTitle(true)
            .setShareState(CustomTabsIntent.SHARE_STATE_OFF)
            .build()

        val preferredPackage = CustomTabsClient.getPackageName(
            context,
            listOf("com.android.chrome", "com.chrome.beta", "com.chrome.dev"),
            false
        )
        if (!preferredPackage.isNullOrBlank()) {
            customTabsIntent.intent.setPackage(preferredPackage)
        }

        EngineStateBus.appendLog(
            LogLevel.OAUTH,
            "CustomTabs",
            "Opening Google ID sign-in via ${preferredPackage ?: "default Custom Tabs provider"}"
        )
        EngineStateBus.updateAuthState(AuthState.AwaitingBrowser(authUrl))
        customTabsIntent.launchUrl(context, Uri.parse(authUrl))
    }.onFailure { err ->
        EngineStateBus.appendLog(
            LogLevel.STDERR,
            "OAuthBridge",
            "Failed to launch Chrome Custom Tabs: ${err.message}"
        )
        EngineStateBus.updateAuthState(
            AuthState.AuthError(err.message ?: "Chrome Custom Tabs unavailable")
        )
    }

    /**
     * Handles an incoming OAuth callback Intent (`antigravity://oauth/callback?...`) and relays
     * the authorization code & state securely over loopback HTTP to the running Linux Antigravity server.
     */
    suspend fun handleCallbackIntent(intent: Intent?): Boolean = withContext(Dispatchers.IO) {
        val data = intent?.data ?: return@withContext false
        if (!"antigravity".equals(data.scheme, ignoreCase = true) ||
            !"oauth".equals(data.host, ignoreCase = true)
        ) {
            return@withContext false
        }

        val port = EngineStateBus.activePort.value
        val sessionToken = EngineStateBus.sessionToken.value
        if (port == null || sessionToken.isNullOrBlank()) {
            EngineStateBus.updateAuthState(AuthState.AuthError("Engine stopped before OAuth callback completed"))
            return@withContext true
        }

        val errorParam = data.getQueryParameter("error")
        if (!errorParam.isNullOrBlank()) {
            EngineStateBus.appendLog(LogLevel.OAUTH, "OAuthBridge", "Google OAuth returned error: $errorParam")
            EngineStateBus.updateAuthState(AuthState.AuthError("Google sign-in cancelled ($errorParam)"))
            EngineStateBus.publishDetectedOAuthUrl(null)
            return@withContext true
        }

        val queryParams = data.queryParameterNames.associateWith { key ->
            data.getQueryParameter(key).orEmpty()
        }
        if (!queryParams.containsKey("code") && !queryParams.containsKey("token")) {
            EngineStateBus.updateAuthState(AuthState.AuthError("OAuth callback missing authorization code"))
            return@withContext true
        }

        EngineStateBus.updateAuthState(AuthState.Verifying("Relaying OAuth token to 127.0.0.1:$port…"))
        EngineStateBus.appendLog(
            LogLevel.OAUTH,
            "OAuthBridge",
            "Received OAuth callback -> forwarding to local Antigravity server on :$port"
        )

        val relayResult = localClient.forwardOAuthCallback(port, sessionToken, queryParams)
        if (relayResult.isFailure) {
            val msg = relayResult.exceptionOrNull()?.message ?: "Failed to deliver callback to local server"
            EngineStateBus.appendLog(LogLevel.STDERR, "OAuthBridge", msg)
            EngineStateBus.updateAuthState(AuthState.AuthError(msg))
            return@withContext true
        }

        EngineStateBus.publishDetectedOAuthUrl(null)
        pollAuthConfirmation(port, sessionToken)
        true
    }

    /**
     * When Chrome Custom Tabs redirects directly to `http://127.0.0.1:<port>/oauth/callback`,
     * the local Linux server receives the token directly; this refreshes Android's AuthState
     * upon returning to the foreground.
     */
    suspend fun syncAuthStatusWithServer(): AuthState = withContext(Dispatchers.IO) {
        val port = EngineStateBus.activePort.value ?: return@withContext AuthState.SignedOut
        val token = EngineStateBus.sessionToken.value ?: return@withContext AuthState.SignedOut

        val result = localClient.fetchAuthStatus(port, token)
        result.fold(
            onSuccess = { dto ->
                val state = when {
                    dto.authenticated -> AuthState.SignedIn(
                        email = dto.email ?: "Google Account",
                        displayName = dto.displayName
                    )
                    !dto.authUrl.isNullOrBlank() && isTrustedOAuthUrl(dto.authUrl, port) -> {
                        EngineStateBus.publishDetectedOAuthUrl(dto.authUrl)
                        AuthState.AwaitingBrowser(dto.authUrl)
                    }
                    else -> AuthState.SignedOut
                }
                EngineStateBus.updateAuthState(state)
                state
            },
            onFailure = {
                EngineStateBus.authState.value
            }
        )
    }

    /**
     * Initiates interactive Google ID sign-in by querying the local Antigravity server for
     * its OAuth authorization URL and immediately opening Chrome Custom Tabs.
     */
    suspend fun initiateSignIn(context: Context): Result<Unit> {
        val existingUrl = EngineStateBus.detectedOAuthUrl.value
        if (!existingUrl.isNullOrBlank()) {
            return withContext(Dispatchers.Main) { launchChromeCustomTab(context, existingUrl) }
        }

        val port = EngineStateBus.activePort.value
            ?: return Result.failure(IllegalStateException("Start the Antigravity ARM64 engine first."))
        val token = EngineStateBus.sessionToken.value
            ?: return Result.failure(IllegalStateException("No active engine session token."))

        EngineStateBus.updateAuthState(AuthState.Verifying("Requesting Google OAuth URL from :$port…"))
        val urlResult = withContext(Dispatchers.IO) {
            localClient.requestAuthUrl(port, token)
        }
        return urlResult.fold(
            onSuccess = { authUrl ->
                EngineStateBus.publishDetectedOAuthUrl(authUrl)
                withContext(Dispatchers.Main) { launchChromeCustomTab(context, authUrl) }
            },
            onFailure = { err ->
                val msg = err.message ?: "Local server did not return an OAuth URL"
                EngineStateBus.appendLog(LogLevel.STDERR, "OAuthBridge", msg)
                EngineStateBus.updateAuthState(AuthState.AuthError(msg))
                Result.failure(err)
            }
        )
    }

    private suspend fun pollAuthConfirmation(port: Int, sessionToken: String) {
        repeat(10) {
            val status = localClient.fetchAuthStatus(port, sessionToken).getOrNull()
            if (status?.authenticated == true) {
                val signedIn = AuthState.SignedIn(
                    email = status.email ?: "Google Account",
                    displayName = status.displayName
                )
                EngineStateBus.updateAuthState(signedIn)
                EngineStateBus.appendLog(
                    LogLevel.OAUTH,
                    "OAuthBridge",
                    "Google ID authenticated (${signedIn.email})"
                )
                return
            }
            delay(350L)
        }
        EngineStateBus.updateAuthState(
            AuthState.AuthError("Timed out verifying Google ID session with local server")
        )
    }
}

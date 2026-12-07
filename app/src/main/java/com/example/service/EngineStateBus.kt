package com.example.service

import com.example.model.AuthState
import com.example.model.EngineStatus
import com.example.model.LogEntry
import com.example.model.LogLevel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.security.SecureRandom

/**
 * Process-scoped state bus connecting AntigravityEngineService, LinuxBootstrapper,
 * OAuthBridgeManager, and MainViewModel via reactive StateFlows.
 */
object EngineStateBus {

    private const val MAX_LOG_LINES = 600

    private val _engineStatus = MutableStateFlow<EngineStatus>(EngineStatus.Stopped)
    val engineStatus: StateFlow<EngineStatus> = _engineStatus.asStateFlow()

    private val _activePort = MutableStateFlow<Int?>(null)
    val activePort: StateFlow<Int?> = _activePort.asStateFlow()

    private val _sessionToken = MutableStateFlow<String?>(null)
    val sessionToken: StateFlow<String?> = _sessionToken.asStateFlow()

    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    private val _authState = MutableStateFlow<AuthState>(AuthState.SignedOut)
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    private val _detectedOAuthUrl = MutableStateFlow<String?>(null)
    val detectedOAuthUrl: StateFlow<String?> = _detectedOAuthUrl.asStateFlow()

    private val sensitivePattern = Regex(
        pattern = "(code|token|access_token|id_token|refresh_token|authorization)=([^&\\s\"']+)",
        option = RegexOption.IGNORE_CASE
    )

    fun updateStatus(status: EngineStatus) {
        _engineStatus.value = status
        when (status) {
            is EngineStatus.Ready -> _activePort.value = status.port
            is EngineStatus.Booting -> _activePort.value = status.port
            is EngineStatus.Stopped, is EngineStatus.Error -> _activePort.value = null
            is EngineStatus.Bootstrapping -> Unit
        }
    }

    fun rotateSessionToken(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        val token = bytes.joinToString("") { "%02x".format(it) }
        _sessionToken.value = token
        return token
    }

    fun clearSessionToken() {
        _sessionToken.value = null
    }

    fun updateAuthState(state: AuthState) {
        _authState.value = state
    }

    fun publishDetectedOAuthUrl(url: String?) {
        _detectedOAuthUrl.value = url
    }

    fun appendLog(level: LogLevel, source: String, rawMessage: String) {
        val sanitized = redactSecrets(rawMessage)
        val entry = LogEntry(
            level = level,
            source = source,
            message = sanitized
        )
        _logs.update { current ->
            val updated = current + entry
            if (updated.size > MAX_LOG_LINES) {
                updated.drop(updated.size - MAX_LOG_LINES)
            } else {
                updated
            }
        }
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }

    private fun redactSecrets(input: String): String {
        val bearerRedacted = input.replace(
            Regex("Bearer\\s+[A-Za-z0-9._\\-]{8,}", RegexOption.IGNORE_CASE),
            "Bearer [REDACTED]"
        )
        return sensitivePattern.replace(bearerRedacted) { match ->
            "${match.groupValues[1]}=[REDACTED]"
        }
    }
}

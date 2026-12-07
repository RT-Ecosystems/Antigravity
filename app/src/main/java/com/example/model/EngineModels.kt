package com.example.model

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import java.util.UUID

sealed interface EngineStatus {
    data object Stopped : EngineStatus
    data class Bootstrapping(val stage: String, val progress: Float) : EngineStatus
    data class Booting(val port: Int, val detail: String = "Starting proot ARM64 runtime…") : EngineStatus
    data class Ready(val port: Int, val pid: Long? = null, val version: String = "ARM64") : EngineStatus
    data class Error(val message: String, val recoverable: Boolean = true) : EngineStatus
}

enum class LogLevel {
    SYSTEM,
    STDOUT,
    STDERR,
    OAUTH
}

data class LogEntry(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val level: LogLevel,
    val source: String,
    val message: String
)

sealed interface AuthState {
    data object SignedOut : AuthState
    data class AwaitingBrowser(val authUrl: String) : AuthState
    data class Verifying(val detail: String = "Completing Google ID handoff…") : AuthState
    data class SignedIn(val email: String, val displayName: String? = null) : AuthState
    data class AuthError(val reason: String) : AuthState
}

data class WorkspaceInfo(
    val treeUriString: String,
    val displayName: String,
    val localMirrorPath: String,
    val syncedFileCount: Int = 0,
    val lastSyncedAtMs: Long = 0L
)

data class AntigravityModel(
    val id: String,
    val displayName: String,
    val contextWindow: String,
    val badge: String
)

data class CodeBlock(
    val id: String = UUID.randomUUID().toString(),
    val language: String,
    val code: String,
    val suggestedFilePath: String? = null
)

enum class DiffLineType {
    CONTEXT,
    ADDED,
    REMOVED,
    HUNK_HEADER
}

data class DiffLine(
    val type: DiffLineType,
    val content: String,
    val oldLineNumber: Int? = null,
    val newLineNumber: Int? = null
)

data class FileDiff(
    val id: String = UUID.randomUUID().toString(),
    val filePath: String,
    val additions: Int,
    val deletions: Int,
    val lines: List<DiffLine>,
    val updatedFullContent: String? = null,
    val isApplied: Boolean = false
)

enum class MessageRole {
    USER,
    ASSISTANT,
    SYSTEM
}

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: MessageRole,
    val text: String,
    val codeBlocks: List<CodeBlock> = emptyList(),
    val fileDiffs: List<FileDiff> = emptyList(),
    val modelId: String? = null,
    val isStreaming: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis()
)

data class BootstrapEnvironmentStatus(
    val isArm64Device: Boolean,
    val primaryAbi: String,
    val rootfsReady: Boolean,
    val prootReady: Boolean,
    val serverBinaryReady: Boolean,
    val rootfsSha256Verified: Boolean,
    val prootSha256Verified: Boolean,
    val linuxEnvPath: String
) {
    val isFullyBootstrapped: Boolean
        get() = rootfsReady && prootReady && serverBinaryReady
}

sealed interface ServerEvent {
    data class TextDelta(val delta: String) : ServerEvent
    data class DiffReceived(val diff: FileDiff) : ServerEvent
    data class Completed(val finishReason: String = "stop") : ServerEvent
    data class Failed(val error: String) : ServerEvent
}

// Moshi wire DTOs for local 127.0.0.1 Antigravity server bridge

@JsonClass(generateAdapter = true)
data class HealthResponseDto(
    val status: String = "ok",
    val version: String? = null,
    val authenticated: Boolean = false,
    @Json(name = "user_email") val userEmail: String? = null
)

@JsonClass(generateAdapter = true)
data class AuthStatusResponseDto(
    val authenticated: Boolean = false,
    val email: String? = null,
    @Json(name = "display_name") val displayName: String? = null,
    @Json(name = "auth_url") val authUrl: String? = null
)

@JsonClass(generateAdapter = true)
data class ModelsResponseDto(
    val models: List<ModelDto> = emptyList(),
    @Json(name = "active_model") val activeModel: String? = null
)

@JsonClass(generateAdapter = true)
data class ModelDto(
    val id: String,
    @Json(name = "display_name") val displayName: String? = null,
    @Json(name = "context_window") val contextWindow: String? = null,
    val badge: String? = null
)

@JsonClass(generateAdapter = true)
data class PromptRequestDto(
    val prompt: String,
    val model: String,
    val workspace: String,
    val stream: Boolean = true
)

@JsonClass(generateAdapter = true)
data class SelectModelRequestDto(
    @Json(name = "model_id") val modelId: String
)

@JsonClass(generateAdapter = true)
data class StreamChunkDto(
    val type: String? = null,
    val delta: String? = null,
    val content: String? = null,
    val error: String? = null,
    @Json(name = "file_path") val filePath: String? = null,
    val patch: String? = null,
    @Json(name = "updated_content") val updatedContent: String? = null
)

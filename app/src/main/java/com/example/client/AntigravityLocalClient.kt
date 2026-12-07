package com.example.client

import com.example.model.AntigravityModel
import com.example.model.AuthStatusResponseDto
import com.example.model.CodeBlock
import com.example.model.DiffLine
import com.example.model.DiffLineType
import com.example.model.FileDiff
import com.example.model.HealthResponseDto
import com.example.model.ModelsResponseDto
import com.example.model.PromptRequestDto
import com.example.model.SelectModelRequestDto
import com.example.model.ServerEvent
import com.example.model.StreamChunkDto
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Local loopback HTTP/SSE client bridging the Android Compose UI to the Google Antigravity
 * Linux ARM64 server listening on `http://127.0.0.1:<port>`.
 */
class AntigravityLocalClient {

    companion object {
        private const val LOOPBACK_HOST = "127.0.0.1"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        val DEFAULT_MODELS = listOf(
            AntigravityModel(
                id = "antigravity-pro",
                displayName = "Antigravity Pro",
                contextWindow = "2M ctx",
                badge = "Default"
            ),
            AntigravityModel(
                id = "antigravity-flash",
                displayName = "Antigravity Flash",
                contextWindow = "1M ctx",
                badge = "Fast"
            ),
            AntigravityModel(
                id = "antigravity-think",
                displayName = "Antigravity Think",
                contextWindow = "1M ctx",
                badge = "Deep"
            )
        )
    }

    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS) // Unlimited for SSE token streaming
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val healthAdapter = moshi.adapter(HealthResponseDto::class.java)
    private val authAdapter = moshi.adapter(AuthStatusResponseDto::class.java)
    private val modelsAdapter = moshi.adapter(ModelsResponseDto::class.java)
    private val promptAdapter = moshi.adapter(PromptRequestDto::class.java)
    private val selectModelAdapter = moshi.adapter(SelectModelRequestDto::class.java)
    private val streamChunkAdapter = moshi.adapter(StreamChunkDto::class.java)

    private fun buildLoopbackUrl(port: Int, pathSegments: List<String>, queryParams: Map<String, String> = emptyMap()): HttpUrl {
        val builder = HttpUrl.Builder()
            .scheme("http")
            .host(LOOPBACK_HOST)
            .port(port)
        pathSegments.forEach { builder.addPathSegment(it) }
        queryParams.forEach { (k, v) -> builder.addQueryParameter(k, v) }
        return builder.build()
    }

    private fun Request.Builder.withSessionToken(token: String): Request.Builder =
        header("Authorization", "Bearer $token")
            .header("X-Antigravity-Client", "android-arm64")

    suspend fun checkHealth(port: Int, sessionToken: String): Result<HealthResponseDto> =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url(buildLoopbackUrl(port, listOf("health")))
                    .withSessionToken(sessionToken)
                    .get()
                    .build()

                okHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("Health check HTTP ${response.code}")
                    }
                    val body = response.body?.string().orEmpty()
                    if (body.isBlank()) HealthResponseDto() else healthAdapter.fromJson(body) ?: HealthResponseDto()
                }
            }
        }

    suspend fun fetchAuthStatus(port: Int, sessionToken: String): Result<AuthStatusResponseDto> =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url(buildLoopbackUrl(port, listOf("v1", "auth", "status")))
                    .withSessionToken(sessionToken)
                    .get()
                    .build()

                okHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("Auth status HTTP ${response.code}")
                    }
                    val body = response.body?.string().orEmpty()
                    authAdapter.fromJson(body) ?: AuthStatusResponseDto()
                }
            }
        }

    suspend fun requestAuthUrl(port: Int, sessionToken: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url(
                        buildLoopbackUrl(
                            port = port,
                            pathSegments = listOf("v1", "auth", "login"),
                            queryParams = mapOf("redirect_uri" to "http://127.0.0.1:$port/oauth/callback")
                        )
                    )
                    .withSessionToken(sessionToken)
                    .post("{}".toRequestBody(JSON_MEDIA_TYPE))
                    .build()

                okHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("OAuth init HTTP ${response.code}")
                    }
                    val body = response.body?.string().orEmpty()
                    val dto = authAdapter.fromJson(body)
                    dto?.authUrl?.takeIf { it.isNotBlank() }
                        ?: throw IOException("Antigravity server returned no auth_url")
                }
            }
        }

    suspend fun forwardOAuthCallback(
        port: Int,
        sessionToken: String,
        queryParams: Map<String, String>
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url(buildLoopbackUrl(port, listOf("oauth", "callback"), queryParams))
                .withSessionToken(sessionToken)
                .get()
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Local OAuth callback rejected (HTTP ${response.code})")
                }
            }
        }
    }

    suspend fun fetchModels(port: Int, sessionToken: String): Result<List<AntigravityModel>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url(buildLoopbackUrl(port, listOf("v1", "models")))
                    .withSessionToken(sessionToken)
                    .get()
                    .build()

                okHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("Models HTTP ${response.code}")
                    }
                    val body = response.body?.string().orEmpty()
                    val dto = modelsAdapter.fromJson(body)
                    dto?.models?.map { m ->
                        AntigravityModel(
                            id = m.id,
                            displayName = m.displayName ?: m.id,
                            contextWindow = m.contextWindow ?: "1M ctx",
                            badge = m.badge ?: "Local"
                        )
                    }?.takeIf { it.isNotEmpty() } ?: DEFAULT_MODELS
                }
            }
        }

    suspend fun selectModel(port: Int, sessionToken: String, modelId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = selectModelAdapter.toJson(SelectModelRequestDto(modelId))
                val request = Request.Builder()
                    .url(buildLoopbackUrl(port, listOf("v1", "models", "select")))
                    .withSessionToken(sessionToken)
                    .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                    .build()

                okHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("Model switch HTTP ${response.code}")
                    }
                }
            }
        }

    /**
     * Streams tokens and structured FileDiffs from `POST http://127.0.0.1:<port>/v1/chat/stream`
     * over Server-Sent Events (SSE) using OkHttp EventSource.
     */
    fun streamPrompt(
        port: Int,
        sessionToken: String,
        prompt: String,
        modelId: String,
        workspaceGuestPath: String = "/workspace"
    ): Flow<ServerEvent> = callbackFlow {
        val payload = promptAdapter.toJson(
            PromptRequestDto(
                prompt = prompt,
                model = modelId,
                workspace = workspaceGuestPath,
                stream = true
            )
        )

        val request = Request.Builder()
            .url(buildLoopbackUrl(port, listOf("v1", "chat", "stream")))
            .withSessionToken(sessionToken)
            .header("Accept", "text/event-stream")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val listener = object : EventSourceListener() {
            override fun onEvent(
                eventSource: EventSource,
                id: String?,
                type: String?,
                data: String
            ) {
                if (data == "[DONE]") {
                    trySend(ServerEvent.Completed())
                    close()
                    return
                }

                val parsed = runCatching { streamChunkAdapter.fromJson(data) }.getOrNull()
                if (parsed == null) {
                    if (data.isNotBlank()) {
                        trySend(ServerEvent.TextDelta(data))
                    }
                    return
                }

                when {
                    !parsed.error.isNullOrBlank() -> {
                        trySend(ServerEvent.Failed(parsed.error))
                        close()
                    }

                    parsed.type == "diff" || !parsed.patch.isNullOrBlank() -> {
                        val diff = parseUnifiedDiff(
                            rawPatch = parsed.patch.orEmpty(),
                            fallbackPath = parsed.filePath ?: "workspace/patch.diff",
                            updatedFullContent = parsed.updatedContent
                        )
                        trySend(ServerEvent.DiffReceived(diff))
                    }

                    parsed.type == "done" -> {
                        trySend(ServerEvent.Completed())
                        close()
                    }

                    else -> {
                        val delta = parsed.delta ?: parsed.content
                        if (!delta.isNullOrEmpty()) {
                            trySend(ServerEvent.TextDelta(delta))
                        }
                    }
                }
            }

            override fun onClosed(eventSource: EventSource) {
                trySend(ServerEvent.Completed())
                close()
            }

            override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {
                val msg = when {
                    response != null && !response.isSuccessful -> "Antigravity server HTTP ${response.code}"
                    t != null -> t.message ?: t.javaClass.simpleName
                    else -> "Local connection closed unexpectedly"
                }
                trySend(ServerEvent.Failed(msg))
                close()
            }
        }

        val eventSource = EventSources.createFactory(okHttpClient).newEventSource(request, listener)
        awaitClose {
            eventSource.cancel()
        }
    }

    /**
     * Parses Markdown fenced code blocks (` ```lang ` and ` ```diff `) from assistant text
     * into structured CodeBlocks and FileDiffs while keeping prose cleanly separated.
     */
    fun parseAssistantContent(rawText: String): ParsedAssistantContent {
        val codeBlocks = mutableListOf<CodeBlock>()
        val fileDiffs = mutableListOf<FileDiff>()
        val proseBuilder = StringBuilder()

        val fenceRegex = Regex("```([a-zA-Z0-9_+\\-.#/:]*)\\s*\\n([\\s\\S]*?)```")
        var lastEnd = 0

        for (match in fenceRegex.findAll(rawText)) {
            val before = rawText.substring(lastEnd, match.range.first)
            if (before.isNotBlank()) {
                proseBuilder.append(before.trim()).append("\n\n")
            }

            val header = match.groupValues[1].trim()
            val body = match.groupValues[2].trimEnd()

            val language = header.substringBefore(':').lowercase().ifBlank { "text" }
            val suggestedPath = header.substringAfter(':', "").takeIf { it.isNotBlank() }

            if (language == "diff" || language == "patch") {
                fileDiffs.add(parseUnifiedDiff(body, suggestedPath ?: extractDiffPath(body)))
            } else {
                codeBlocks.add(
                    CodeBlock(
                        language = language,
                        code = body,
                        suggestedFilePath = suggestedPath
                    )
                )
            }
            lastEnd = match.range.last + 1
        }

        if (lastEnd < rawText.length) {
            val tail = rawText.substring(lastEnd).trim()
            if (tail.isNotEmpty()) {
                proseBuilder.append(tail)
            }
        }

        return ParsedAssistantContent(
            prose = proseBuilder.toString().trim(),
            codeBlocks = codeBlocks,
            fileDiffs = fileDiffs
        )
    }

    fun parseUnifiedDiff(
        rawPatch: String,
        fallbackPath: String,
        updatedFullContent: String? = null
    ): FileDiff {
        val lines = mutableListOf<DiffLine>()
        var filePath = fallbackPath
        var additions = 0
        var deletions = 0
        var oldLine = 1
        var newLine = 1

        val hunkRegex = Regex("^@@ -(\\d+)(?:,\\d+)? \\+(\\d+)(?:,\\d+)? @@.*$")

        rawPatch.lines().forEach { line ->
            when {
                line.startsWith("+++ ") -> {
                    val candidate = line.removePrefix("+++ ").trim().removePrefix("b/")
                    if (candidate.isNotBlank() && candidate != "/dev/null") {
                        filePath = candidate
                    }
                }

                line.startsWith("--- ") -> Unit // Header line

                line.startsWith("@@") -> {
                    val match = hunkRegex.find(line)
                    if (match != null) {
                        oldLine = match.groupValues[1].toIntOrNull() ?: oldLine
                        newLine = match.groupValues[2].toIntOrNull() ?: newLine
                    }
                    lines.add(DiffLine(DiffLineType.HUNK_HEADER, line))
                }

                line.startsWith("+") -> {
                    additions++
                    lines.add(
                        DiffLine(
                            type = DiffLineType.ADDED,
                            content = line.removePrefix("+"),
                            newLineNumber = newLine++
                        )
                    )
                }

                line.startsWith("-") -> {
                    deletions++
                    lines.add(
                        DiffLine(
                            type = DiffLineType.REMOVED,
                            content = line.removePrefix("-"),
                            oldLineNumber = oldLine++
                        )
                    )
                }

                else -> {
                    lines.add(
                        DiffLine(
                            type = DiffLineType.CONTEXT,
                            content = line.removePrefix(" "),
                            oldLineNumber = oldLine++,
                            newLineNumber = newLine++
                        )
                    )
                }
            }
        }

        return FileDiff(
            filePath = filePath,
            additions = additions,
            deletions = deletions,
            lines = lines,
            updatedFullContent = updatedFullContent
        )
    }

    private fun extractDiffPath(patch: String): String {
        val plusLine = patch.lines().firstOrNull { it.startsWith("+++ ") }
        return plusLine?.removePrefix("+++ ")?.trim()?.removePrefix("b/")?.ifBlank { "patch.diff" }
            ?: "patch.diff"
    }
}

data class ParsedAssistantContent(
    val prose: String,
    val codeBlocks: List<CodeBlock>,
    val fileDiffs: List<FileDiff>
)

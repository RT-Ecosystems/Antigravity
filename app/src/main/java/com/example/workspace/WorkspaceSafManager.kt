package com.example.workspace

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.documentfile.provider.DocumentFile
import com.example.bootstrap.LinuxBootstrapper
import com.example.model.DiffLineType
import com.example.model.FileDiff
import com.example.model.LogLevel
import com.example.model.WorkspaceInfo
import com.example.service.EngineStateBus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

private val Context.workspaceDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "antigravity_workspace_prefs"
)

/**
 * Manages project folder access strictly via Android Storage Access Framework (OpenDocumentTree).
 * Never requires MANAGE_EXTERNAL_STORAGE. Mirrors the user's selected DocumentTree into
 * `filesDir/linux_env/workspace` so unrooted `proot` can bind-mount it at `/workspace`,
 * and safely writes approved FileDiffs back to the SAF tree and local mirror.
 */
class WorkspaceSafManager(
    private val context: Context,
    private val bootstrapper: LinuxBootstrapper
) {

    companion object {
        private val KEY_WORKSPACE_TREE_URI = stringPreferencesKey("workspace_tree_uri")
        private val KEY_WORKSPACE_DISPLAY_NAME = stringPreferencesKey("workspace_display_name")
        private const val MAX_MIRROR_FILES = 1500
        private const val MAX_SINGLE_FILE_BYTES = 10L * 1024L * 1024L // 10 MB per source file
        private val IGNORED_DIRS = setOf(".git", "node_modules", "build", ".gradle", "target", "__pycache__")
    }

    private val mirrorRoot: File
        get() = bootstrapper.workspaceMirrorDir.apply { mkdirs() }

    /**
     * Persists SAF read/write permissions for the selected folder URI and syncs its files
     * into `filesDir/linux_env/workspace`.
     */
    suspend fun selectAndSyncWorkspace(treeUri: Uri): Result<WorkspaceInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            try {
                context.contentResolver.takePersistableUriPermission(treeUri, takeFlags)
            } catch (_: SecurityException) {
                // Provider may only grant read-only or ephemeral permissions; continue gracefully
            }

            val rootDoc = DocumentFile.fromTreeUri(context, treeUri)
                ?: throw IOException("Selected folder URI is no longer accessible")

            val displayName = rootDoc.name?.takeIf { it.isNotBlank() } ?: "workspace"

            context.workspaceDataStore.edit { prefs ->
                prefs[KEY_WORKSPACE_TREE_URI] = treeUri.toString()
                prefs[KEY_WORKSPACE_DISPLAY_NAME] = displayName
            }

            val syncedCount = mirrorDocumentTreeToLocal(rootDoc, mirrorRoot)

            EngineStateBus.appendLog(
                LogLevel.SYSTEM,
                "SAF",
                "Bound workspace '$displayName' ($syncedCount files synced to ${mirrorRoot.absolutePath})"
            )

            WorkspaceInfo(
                treeUriString = treeUri.toString(),
                displayName = displayName,
                localMirrorPath = mirrorRoot.absolutePath,
                syncedFileCount = syncedCount,
                lastSyncedAtMs = System.currentTimeMillis()
            )
        }
    }

    /**
     * Restores previously persisted SAF workspace selection on app launch.
     */
    suspend fun restoreSavedWorkspace(): WorkspaceInfo? = withContext(Dispatchers.IO) {
        val prefs = context.workspaceDataStore.data.first()
        val uriStr = prefs[KEY_WORKSPACE_TREE_URI] ?: return@withContext null
        val savedName = prefs[KEY_WORKSPACE_DISPLAY_NAME] ?: "workspace"
        val uri = Uri.parse(uriStr)

        val hasPermission = context.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission
        }
        if (!hasPermission) {
            return@withContext null
        }

        val doc = DocumentFile.fromTreeUri(context, uri) ?: return@withContext null
        val localCount = countMirrorFiles(mirrorRoot)
        WorkspaceInfo(
            treeUriString = uriStr,
            displayName = doc.name ?: savedName,
            localMirrorPath = mirrorRoot.absolutePath,
            syncedFileCount = localCount,
            lastSyncedAtMs = System.currentTimeMillis()
        )
    }

    /**
     * Re-syncs the currently selected SAF folder into the local proot workspace mirror.
     */
    suspend fun resyncWorkspace(workspace: WorkspaceInfo): Result<WorkspaceInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val uri = Uri.parse(workspace.treeUriString)
            val rootDoc = DocumentFile.fromTreeUri(context, uri)
                ?: throw IOException("Workspace SAF folder unavailable; please re-select.")
            val count = mirrorDocumentTreeToLocal(rootDoc, mirrorRoot)
            workspace.copy(
                syncedFileCount = count,
                lastSyncedAtMs = System.currentTimeMillis()
            )
        }
    }

    /**
     * Applies a FileDiff (or code snippet with target path) safely to both the local proot mirror
     * and the user's SAF DocumentFile workspace, blocking any path traversal attempts.
     */
    suspend fun applyFileDiff(
        workspace: WorkspaceInfo?,
        diff: FileDiff
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val sanitizedRelPath = sanitizeRelativePath(diff.filePath)
            val localTarget = resolveSafeMirrorFile(sanitizedRelPath)

            val newContent = diff.updatedFullContent ?: reconstructPatchedContent(localTarget, diff)

            // 1. Write to local proot mirror so the Linux server sees changes immediately
            localTarget.parentFile?.mkdirs()
            localTarget.writeText(newContent)

            // 2. Write back to the user's actual SAF DocumentTree if selected
            if (workspace != null) {
                writeToSafDocumentTree(
                    treeUri = Uri.parse(workspace.treeUriString),
                    relativePath = sanitizedRelPath,
                    content = newContent
                )
            }

            EngineStateBus.appendLog(
                LogLevel.SYSTEM,
                "SAF",
                "Applied diff to $sanitizedRelPath (+${diff.additions}/-${diff.deletions})"
            )
            sanitizedRelPath
        }
    }

    /**
     * Writes raw code content directly to a target relative file path inside the workspace.
     */
    suspend fun writeCodeToWorkspace(
        workspace: WorkspaceInfo?,
        relativePath: String,
        code: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val sanitizedRelPath = sanitizeRelativePath(relativePath)
            val localTarget = resolveSafeMirrorFile(sanitizedRelPath)
            localTarget.parentFile?.mkdirs()
            localTarget.writeText(code)

            if (workspace != null) {
                writeToSafDocumentTree(
                    treeUri = Uri.parse(workspace.treeUriString),
                    relativePath = sanitizedRelPath,
                    content = code
                )
            }
            EngineStateBus.appendLog(
                LogLevel.SYSTEM,
                "SAF",
                "Wrote ${code.length} chars to $sanitizedRelPath"
            )
            sanitizedRelPath
        }
    }

    private fun writeToSafDocumentTree(
        treeUri: Uri,
        relativePath: String,
        content: String
    ) {
        val rootDoc = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IOException("Cannot access SAF root folder")

        val segments = relativePath.split('/').filter { it.isNotEmpty() }
        if (segments.isEmpty()) throw IllegalArgumentException("Empty target path")

        var currentDir = rootDoc
        for (i in 0 until segments.lastIndex) {
            val dirName = segments[i]
            val existing = currentDir.findFile(dirName)
            currentDir = when {
                existing != null && existing.isDirectory -> existing
                existing == null -> currentDir.createDirectory(dirName)
                    ?: throw IOException("Failed to create SAF directory: $dirName")
                else -> throw IOException("Path conflict: '$dirName' exists as a file")
            }
        }

        val fileName = segments.last()
        val targetDoc = currentDir.findFile(fileName)
            ?: currentDir.createFile(guessMimeType(fileName), fileName)
            ?: throw IOException("Failed to create SAF file: $fileName")

        context.contentResolver.openOutputStream(targetDoc.uri, "wt")?.use { out ->
            out.write(content.toByteArray(Charsets.UTF_8))
            out.flush()
        } ?: throw IOException("Unable to open SAF output stream for $relativePath")
    }

    private fun mirrorDocumentTreeToLocal(rootDoc: DocumentFile, destination: File): Int {
        if (destination.exists()) {
            destination.listFiles()?.forEach { it.deleteRecursively() }
        } else {
            destination.mkdirs()
        }

        val canonicalBase = destination.canonicalPath + File.separator
        var fileCount = 0

        fun copyRecursive(doc: DocumentFile, localDir: File) {
            if (fileCount >= MAX_MIRROR_FILES) return
            val children = doc.listFiles()
            for (child in children) {
                if (fileCount >= MAX_MIRROR_FILES) return
                val name = child.name ?: continue
                if (name.contains('/') || name.contains('\\') || name == "." || name == "..") continue
                if (child.isDirectory) {
                    if (name in IGNORED_DIRS) continue
                    val nextDir = File(localDir, name)
                    if (!nextDir.canonicalPath.startsWith(canonicalBase)) continue
                    nextDir.mkdirs()
                    copyRecursive(child, nextDir)
                } else if (child.isFile) {
                    if (child.length() > MAX_SINGLE_FILE_BYTES) continue
                    val targetFile = File(localDir, name)
                    if (!targetFile.canonicalPath.startsWith(canonicalBase)) continue
                    context.contentResolver.openInputStream(child.uri)?.use { input ->
                        FileOutputStream(targetFile).use { output ->
                            input.copyTo(output, bufferSize = 16 * 1024)
                        }
                    }
                    fileCount++
                }
            }
        }

        copyRecursive(rootDoc, destination)
        return fileCount
    }

    private fun countMirrorFiles(dir: File): Int {
        if (!dir.isDirectory) return 0
        var count = 0
        dir.walkTopDown().forEach { if (it.isFile) count++ }
        return count
    }

    private fun sanitizeRelativePath(rawPath: String): String {
        val cleaned = rawPath.trim()
            .removePrefix("/workspace/")
            .removePrefix("a/")
            .removePrefix("b/")
            .trimStart('/')
            .replace('\\', '/')
        if (cleaned.isEmpty() || cleaned.split('/').any { it == ".." || it == "." }) {
            throw SecurityException("Blocked invalid or traversing workspace path: $rawPath")
        }
        return cleaned
    }

    private fun resolveSafeMirrorFile(sanitizedRelPath: String): File {
        val canonicalBase = mirrorRoot.canonicalPath + File.separator
        val candidate = File(mirrorRoot, sanitizedRelPath)
        if (!candidate.canonicalPath.startsWith(canonicalBase)) {
            throw SecurityException("Blocked path escape outside workspace mirror: $sanitizedRelPath")
        }
        return candidate
    }

    private fun reconstructPatchedContent(existingFile: File, diff: FileDiff): String {
        val addedOrContext = diff.lines
            .filter { it.type == DiffLineType.CONTEXT || it.type == DiffLineType.ADDED }
            .map { it.content }

        if (!existingFile.isFile) {
            return addedOrContext.joinToString("\n")
        }

        val originalLines = existingFile.readLines().toMutableList()
        val removedLines = diff.lines
            .filter { it.type == DiffLineType.REMOVED }
            .map { it.content }

        if (removedLines.isEmpty()) {
            return (originalLines + diff.lines.filter { it.type == DiffLineType.ADDED }.map { it.content })
                .joinToString("\n")
        }

        // Apply line-level replacement when hunk matches existing file lines
        val firstRemovedIdx = originalLines.indexOfFirst { it == removedLines.first() }
        return if (firstRemovedIdx >= 0) {
            val before = originalLines.subList(0, firstRemovedIdx)
            val endRemoveIdx = (firstRemovedIdx + removedLines.size).coerceAtMost(originalLines.size)
            val after = originalLines.subList(endRemoveIdx, originalLines.size)
            val inserted = diff.lines
                .filter { it.type == DiffLineType.ADDED }
                .map { it.content }
            (before + inserted + after).joinToString("\n")
        } else {
            addedOrContext.joinToString("\n")
        }
    }

    private fun guessMimeType(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase()) {
        "kt", "kts", "java", "py", "ts", "tsx", "js", "jsx", "rs", "go", "c", "cpp", "h", "sh", "md", "yaml", "yml", "toml" -> "text/plain"
        "json" -> "application/json"
        "xml" -> "application/xml"
        "html" -> "text/html"
        else -> "application/octet-stream"
    }
}

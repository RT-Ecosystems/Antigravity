package com.example.bootstrap

import android.system.Os
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.zip.GZIPInputStream

/**
 * Pure-Kotlin POSIX USTAR/PAX .tar.gz extractor with strict path-traversal confinement
 * and symlink support via Android Os.symlink, keeping the APK free of external archive libs.
 */
object TarExtractor {

    private const val TAR_BLOCK_SIZE = 512
    private const val MAX_EXTRACTED_BYTES = 512L * 1024L * 1024L // 512 MB safety cap

    fun extractTarGz(
        archiveFile: File,
        destinationDir: File,
        onProgress: (extractedFiles: Int) -> Unit = {}
    ) {
        if (!destinationDir.exists() && !destinationDir.mkdirs()) {
            throw IOException("Unable to create extraction directory: ${destinationDir.absolutePath}")
        }
        val canonicalDestRoot = destinationDir.canonicalPath + File.separator

        var totalExtractedBytes = 0L
        var extractedFilesCount = 0

        FileInputStream(archiveFile).use { fis ->
            GZIPInputStream(BufferedInputStream(fis, 32 * 1024)).use { gis ->
                val header = ByteArray(TAR_BLOCK_SIZE)
                var paxPathOverride: String? = null
                var paxLinkOverride: String? = null

                while (true) {
                    val bytesRead = readFully(gis, header)
                    if (bytesRead < TAR_BLOCK_SIZE || isZeroBlock(header)) {
                        break
                    }

                    val rawName = parseString(header, 0, 100)
                    val prefix = parseString(header, 345, 155)
                    val combinedName = if (prefix.isNotEmpty()) "$prefix/$rawName" else rawName
                    val entryPath = (paxPathOverride ?: combinedName).trimStart('/')

                    val mode = parseOctal(header, 100, 8).toInt()
                    val size = parseOctal(header, 124, 12)
                    val typeFlag = header[156].toInt().toChar()
                    val linkName = paxLinkOverride ?: parseString(header, 157, 100)

                    paxPathOverride = null
                    paxLinkOverride = null

                    // Handle PAX extended headers ('x') and GNU longname ('L')
                    if (typeFlag == 'x' || typeFlag == 'g') {
                        val paxBytes = readEntryBytes(gis, size)
                        skipPadding(gis, size)
                        if (typeFlag == 'x') {
                            val paxMap = parsePaxRecords(paxBytes)
                            paxPathOverride = paxMap["path"]
                            paxLinkOverride = paxMap["linkpath"]
                        }
                        continue
                    }
                    if (typeFlag == 'L') {
                        val nameBytes = readEntryBytes(gis, size)
                        skipPadding(gis, size)
                        paxPathOverride = String(nameBytes, StandardCharsets.UTF_8).trimEnd('\u0000')
                        continue
                    }

                    if (entryPath.isEmpty() || entryPath == ".") {
                        skipEntryData(gis, size)
                        continue
                    }

                    val targetFile = resolveSafeTarget(destinationDir, canonicalDestRoot, entryPath)

                    when (typeFlag) {
                        '5' -> {
                            // Directory
                            if (!targetFile.exists() && !targetFile.mkdirs()) {
                                throw IOException("Failed to create directory: ${targetFile.path}")
                            }
                            applyPosixPermissions(targetFile, mode, isDir = true)
                            skipEntryData(gis, size)
                        }

                        '2' -> {
                            // Symbolic link (validate relative target does not escape rootfs)
                            targetFile.parentFile?.mkdirs()
                            if (targetFile.exists()) {
                                targetFile.delete()
                            }
                            validateSymlinkTarget(targetFile, linkName, canonicalDestRoot)
                            try {
                                Os.symlink(linkName, targetFile.absolutePath)
                            } catch (_: Throwable) {
                                // Some filesystems reject symlinks; proot --link2symlink handles runtime links
                            }
                            skipEntryData(gis, size)
                        }

                        '1' -> {
                            // Hard link
                            targetFile.parentFile?.mkdirs()
                            val linkTarget = resolveSafeTarget(
                                destinationDir,
                                canonicalDestRoot,
                                linkName.trimStart('/')
                            )
                            if (linkTarget.exists()) {
                                if (targetFile.exists()) targetFile.delete()
                                try {
                                    Os.link(linkTarget.absolutePath, targetFile.absolutePath)
                                } catch (_: Throwable) {
                                    linkTarget.copyTo(targetFile, overwrite = true)
                                }
                            }
                            skipEntryData(gis, size)
                        }

                        '0', '\u0000' -> {
                            // Regular file
                            totalExtractedBytes += size
                            if (totalExtractedBytes > MAX_EXTRACTED_BYTES) {
                                throw SecurityException("Archive exceeds safe extraction limit of 512 MB")
                            }
                            targetFile.parentFile?.mkdirs()
                            if (targetFile.exists()) {
                                targetFile.delete()
                            }
                            FileOutputStream(targetFile).use { fos ->
                                copyExact(gis, fos, size)
                            }
                            skipPadding(gis, size)
                            applyPosixPermissions(targetFile, mode, isDir = false)
                        }

                        else -> {
                            // Skip device nodes, FIFOs, or unsupported special tar records
                            skipEntryData(gis, size)
                        }
                    }

                    extractedFilesCount++
                    if (extractedFilesCount % 25 == 0) {
                        onProgress(extractedFilesCount)
                    }
                }
            }
        }
        onProgress(extractedFilesCount)
    }

    private fun resolveSafeTarget(
        destinationDir: File,
        canonicalDestRoot: String,
        entryPath: String
    ): File {
        val normalized = File(destinationDir, entryPath)
        val canonicalTarget = normalized.canonicalPath
        if (!canonicalTarget.startsWith(canonicalDestRoot)) {
            throw SecurityException("Blocked tar path traversal entry: $entryPath")
        }
        return normalized
    }

    private fun validateSymlinkTarget(
        symlinkFile: File,
        linkTarget: String,
        canonicalDestRoot: String
    ) {
        // Absolute symlinks inside a Linux rootfs (e.g. /bin/busybox) are resolved relative to rootfs by proot.
        if (linkTarget.startsWith("/")) return
        val parentDir = symlinkFile.parentFile ?: return
        val resolved = File(parentDir, linkTarget).canonicalPath
        if (!resolved.startsWith(canonicalDestRoot) && resolved + File.separator != canonicalDestRoot) {
            throw SecurityException("Blocked symlink escaping rootfs: $linkTarget")
        }
    }

    private fun applyPosixPermissions(file: File, mode: Int, isDir: Boolean) {
        file.setReadable(true, false)
        val ownerWritable = (mode and 0x80) != 0 || isDir
        file.setWritable(ownerWritable, true)
        val executable = (mode and 0x49) != 0 || isDir
        file.setExecutable(executable, false)
    }

    private fun parsePaxRecords(data: ByteArray): Map<String, String> {
        val result = mutableMapOf<String, String>()
        val text = String(data, StandardCharsets.UTF_8)
        var index = 0
        while (index < text.length) {
            val spaceIdx = text.indexOf(' ', index)
            if (spaceIdx == -1) break
            val length = text.substring(index, spaceIdx).toIntOrNull() ?: break
            val end = (index + length).coerceAtMost(text.length)
            val record = text.substring(spaceIdx + 1, end).trimEnd('\n')
            val eqIdx = record.indexOf('=')
            if (eqIdx > 0) {
                result[record.substring(0, eqIdx)] = record.substring(eqIdx + 1)
            }
            index += length
        }
        return result
    }

    private fun readFully(input: InputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val read = input.read(buffer, total, buffer.size - total)
            if (read == -1) break
            total += read
        }
        return total
    }

    private fun readEntryBytes(input: InputStream, size: Long): ByteArray {
        val safeSize = size.coerceAtMost(1024L * 1024L).toInt()
        val out = ByteArray(safeSize)
        var offset = 0
        while (offset < safeSize) {
            val read = input.read(out, offset, safeSize - offset)
            if (read == -1) break
            offset += read
        }
        return out
    }

    private fun copyExact(input: InputStream, output: FileOutputStream, size: Long) {
        val buffer = ByteArray(16 * 1024)
        var remaining = size
        while (remaining > 0) {
            val toRead = minOf(buffer.size.toLong(), remaining).toInt()
            val read = input.read(buffer, 0, toRead)
            if (read == -1) throw IOException("Unexpected EOF while extracting tar entry")
            output.write(buffer, 0, read)
            remaining -= read
        }
    }

    private fun skipEntryData(input: InputStream, size: Long) {
        val padding = (TAR_BLOCK_SIZE - (size % TAR_BLOCK_SIZE)) % TAR_BLOCK_SIZE
        skipExact(input, size + padding)
    }

    private fun skipPadding(input: InputStream, size: Long) {
        val padding = (TAR_BLOCK_SIZE - (size % TAR_BLOCK_SIZE)) % TAR_BLOCK_SIZE
        if (padding > 0) {
            skipExact(input, padding)
        }
    }

    private fun skipExact(input: InputStream, bytesToSkip: Long) {
        var remaining = bytesToSkip
        val discard = ByteArray(4096)
        while (remaining > 0) {
            val read = input.read(discard, 0, minOf(discard.size.toLong(), remaining).toInt())
            if (read == -1) break
            remaining -= read
        }
    }

    private fun isZeroBlock(block: ByteArray): Boolean = block.all { it.toInt() == 0 }

    private fun parseString(buffer: ByteArray, offset: Int, length: Int): String {
        var end = offset
        val max = offset + length
        while (end < max && buffer[end].toInt() != 0) {
            end++
        }
        return String(buffer, offset, end - offset, StandardCharsets.UTF_8).trim()
    }

    private fun parseOctal(buffer: ByteArray, offset: Int, length: Int): Long {
        val str = parseString(buffer, offset, length).trim()
        if (str.isEmpty()) return 0L
        return str.toLongOrNull(8) ?: 0L
    }
}

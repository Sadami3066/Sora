package io.github.sadami3066.sora.data.relay

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.UUID

data class DeviceFsRoot(
    val id: String,
    val label: String,
    val path: String,
    val kind: String,
)

interface DeviceFileSystemHandler {
    fun roots(): List<DeviceFsRoot>

    fun list(
        path: String? = null,
        query: String? = null,
        limit: Int = DEFAULT_LIMIT,
        scopeRoot: String? = null,
    ): Pair<String, List<RemoteFileEntryDto>>

    fun stat(path: String): RemoteFileEntryDto

    fun stat(
        path: String,
        includeSha256: Boolean,
        scopeRoot: String? = null,
    ): RemoteFileEntryDto = stat(path)

    fun readChunk(
        path: String,
        offset: Long,
        length: Int,
        scopeRoot: String? = null,
    ): RemoteFileChunkReadResult

    fun writeChunk(input: RemoteFileWriteChunkInput): RemoteFileWriteChunkResult

    fun cancelWrite(transferId: String): Boolean = false

    fun mkdir(path: String, scopeRoot: String? = null): Pair<String, Boolean>

    fun rename(from: String, to: String, scopeRoot: String? = null): Pair<String, String>

    fun delete(path: String, recursive: Boolean = false, scopeRoot: String? = null): Pair<Boolean, String>

    fun dispose() {}

    companion object {
        const val DEFAULT_LIMIT = 500
    }
}

class JvmDeviceFileSystemHandler(
    private val soraHomeDir: File,
    private val userHomeDir: File = File(System.getProperty("user.home") ?: soraHomeDir.absolutePath),
    private val clock: () -> Long = System::currentTimeMillis,
) : DeviceFileSystemHandler {
    private val uploads = LinkedHashMap<String, ActiveUpload>()

    private data class ActiveUpload(
        val id: String,
        val normalizedPath: String,
        val tmpFile: File,
        val targetFile: File,
        var written: Long,
        val overwrite: Boolean,
        val expectedBaseSha256: String?,
        val digest: MessageDigest,
        var updatedAt: Long,
    )

    override fun roots(): List<DeviceFsRoot> {
        val out = ArrayList<DeviceFsRoot>()
        val seen = HashSet<String>()
        fun addRoot(id: String, label: String, file: File, kind: String) {
            val normalized = runCatching {
                RelayFrames.validateAbsoluteDevicePath(file.absolutePath)
            }.getOrNull() ?: return
            if (seen.add(normalized)) {
                out += DeviceFsRoot(id = id, label = label, path = normalized, kind = kind)
            }
        }

        if (userHomeDir.exists()) {
            addRoot("home", userHomeDir.name.ifBlank { "Home" }, userHomeDir, "home")
        }
        addRoot("sora", "Sora", soraHomeDir, "sora")
        File.listRoots()?.forEachIndexed { idx, root ->
            val raw = root.absolutePath
            val kind = if (raw == "/" || raw == "\\") "root" else "drive"
            val label = raw.trimEnd('\\').ifEmpty { "/" }
            addRoot("fs-$idx", label, root, kind)
        }
        return out
    }

    override fun list(
        path: String?,
        query: String?,
        limit: Int,
        scopeRoot: String?,
    ): Pair<String, List<RemoteFileEntryDto>> {
        val cleanScope = normalizeAndValidateScopeRoot(scopeRoot)
        val resolvedTarget = if (path.isNullOrBlank()) {
            cleanScope?.let { RelayFrames.validateAbsoluteDevicePath(it) }
                ?: RelayFrames.validateAbsoluteDevicePath(
                    (if (userHomeDir.isDirectory) userHomeDir else soraHomeDir).absolutePath,
                )
        } else {
            RelayFrames.validateAbsoluteDevicePath(path)
        }
        val scopeCanon = assertInsideScopeRoot(resolvedTarget, cleanScope)
        val dirFile = toLocalFile(resolvedTarget)
        if (!dirFile.exists()) {
            throw RemoteFileException("not_found", "Directory not found: $resolvedTarget")
        }
        if (!dirFile.isDirectory) {
            throw RemoteFileException("bad_request", "Not a directory: $resolvedTarget")
        }
        val cleanQuery = query?.trim()?.lowercase().orEmpty()
        val effectiveLimit = limit.coerceIn(1, DeviceFileSystemHandler.DEFAULT_LIMIT)
        if (cleanQuery.isNotEmpty()) {
            return resolvedTarget to searchEntries(dirFile, cleanQuery, effectiveLimit, scopeCanon)
        }
        val children = dirFile.listFiles()
            ?: throw RemoteFileException("permission_denied", "Cannot read directory")
        val entries = children.asSequence()
            .filter { file ->
                val name = file.name
                name != ".DS_Store" && !isReservedFileTempName(name)
            }
            .filter { file ->
                if (scopeCanon == null) {
                    true
                } else {
                    val canon = runCatching { file.canonicalFile }.getOrNull()
                    canon != null && isInsideOrEqualCanonicalDir(scopeCanon, canon)
                }
            }
            .mapNotNull { file -> toEntry(file) }
            .sortedWith(compareBy<RemoteFileEntryDto> { if (it.type == "directory") 0 else 1 }.thenBy { it.name.lowercase() })
            .take(effectiveLimit)
            .toList()
        return resolvedTarget to entries
    }

    override fun stat(path: String): RemoteFileEntryDto = stat(path, includeSha256 = false, scopeRoot = null)

    override fun stat(path: String, includeSha256: Boolean, scopeRoot: String?): RemoteFileEntryDto {
        val safePath = RelayFrames.validateAbsoluteDevicePath(path)
        assertNotReservedTemp(safePath)
        assertInsideScopeRoot(safePath, normalizeAndValidateScopeRoot(scopeRoot))
        val target = toLocalFile(safePath)
        if (!target.exists() && !Files.isSymbolicLink(target.toPath())) {
            throw RemoteFileException("not_found", "Path not found: $safePath")
        }
        val entry = toEntry(target)
            ?: throw RemoteFileException("bad_request", "Unsupported path entry: $safePath")
        if (!includeSha256 || entry.type != "file" || entry.size > RelayFrames.MAX_FILE_TRANSFER_BYTES) return entry
        return entry.copy(sha256 = computeFileSha256OrNull(target))
    }

    override fun readChunk(path: String, offset: Long, length: Int, scopeRoot: String?): RemoteFileChunkReadResult {
        val safePath = RelayFrames.validateAbsoluteDevicePath(path)
        assertNotReservedTemp(safePath)
        assertInsideScopeRoot(safePath, normalizeAndValidateScopeRoot(scopeRoot))
        if (offset < 0L) {
            throw RemoteFileException("bad_request", "offset must be a non-negative integer")
        }
        if (length < 1 || length > RelayFrames.MAX_FILE_CHUNK_BYTES) {
            val code = if (length > RelayFrames.MAX_FILE_CHUNK_BYTES) "payload_too_large" else "bad_request"
            throw RemoteFileException(code, "length must be between 1 and ${RelayFrames.MAX_FILE_CHUNK_BYTES}")
        }
        return readFileChunkFromFile(toLocalFile(safePath), safePath, offset, length)
    }

    @Synchronized
    override fun writeChunk(input: RemoteFileWriteChunkInput): RemoteFileWriteChunkResult {
        pruneStaleUploadsLocked()
        val safePath = RelayFrames.validateAbsoluteDevicePath(input.path)
        assertNotReservedTemp(safePath)
        assertInsideScopeRoot(safePath, normalizeAndValidateScopeRoot(input.scopeRoot))
        if (input.offset < 0L) {
            throw RemoteFileException("bad_request", "offset must be a non-negative integer")
        }
        val chunk = decodeBase64FileChunk(input.data, input.eof)
        if (chunk.size > RelayFrames.MAX_FILE_CHUNK_BYTES) {
            throw RemoteFileException("payload_too_large", "chunk exceeds maximum byte size")
        }

        val upload = if (input.offset == 0L) {
            val targetFile = toLocalFile(safePath)
            val parentDir = targetFile.parentFile
                ?: throw RemoteFileException("bad_request", "Cannot write to filesystem root")
            if (!parentDir.exists() && !parentDir.mkdirs()) {
                throw RemoteFileException("permission_denied", "Cannot create parent directory")
            }
            if (targetFile.isDirectory) {
                throw RemoteFileException("bad_request", "Target path is a directory")
            }
            val existsNow = targetFile.exists() || Files.isSymbolicLink(targetFile.toPath())
            val effectiveOverwrite = if (input.createOnly == true) false else (input.overwrite != false)
            val normalizedBaseSha = input.expectedBaseSha256?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
            if (!effectiveOverwrite && existsNow) {
                val actualSha = computeFileSha256OrNull(targetFile)
                val actualMtime = if (targetFile.exists()) targetFile.lastModified() else 0L
                throw RemoteFileException(
                    "already_exists",
                    encodeConflictMessage("exists", actualSha, actualMtime, "File already exists: $safePath"),
                )
            }
            if (normalizedBaseSha != null) {
                if (!existsNow || !targetFile.isFile) {
                    throw RemoteFileException(
                        "conflict",
                        encodeConflictMessage("missing", null, 0L, "Target file no longer exists: $safePath"),
                    )
                }
                if (targetFile.length() > RelayFrames.MAX_FILE_TRANSFER_BYTES) {
                    throw RemoteFileException("payload_too_large", "Target file exceeds maximum transfer size")
                }
                val actualSha = computeFileSha256(targetFile)
                val actualMtime = targetFile.lastModified()
                if (actualSha != normalizedBaseSha) {
                    throw RemoteFileException(
                        "conflict",
                        encodeConflictMessage(
                            "mismatch",
                            actualSha,
                            actualMtime,
                            "Remote file was modified (sha256=$actualSha, modifiedAt=$actualMtime)",
                        ),
                    )
                }
            }
            val transferId = input.transferId?.trim()?.takeIf { it.isNotEmpty() } ?: UUID.randomUUID().toString()
            val existing = uploads[transferId]
            val existingBytes = if (existing != null) {
                if (existing.normalizedPath != safePath) {
                    throw RemoteFileException("conflict", "transferId is already in use for another file")
                }
                existing.written
            } else {
                0L
            }
            if (existing == null && uploads.size >= DEVICE_MAX_CONCURRENT_UPLOADS) {
                throw RemoteFileException("payload_too_large", "Too many concurrent uploads in progress")
            }
            val totalBuffered = uploads.values.sumOf { it.written } - existingBytes
            if (totalBuffered + chunk.size > DEVICE_MAX_TOTAL_UPLOAD_BYTES) {
                throw RemoteFileException("payload_too_large", "Active upload buffer limit exceeded")
            }
            if (existing != null) {
                cleanupUpload(existing)
                uploads.remove(transferId)
            }
            val safeToken = uploadTempToken(transferId)
            val tmpFile = File(parentDir, "$DEVICE_UPLOAD_TMP_PREFIX$safeToken$DEVICE_UPLOAD_TMP_SUFFIX")
            FileOutputStream(tmpFile, false).close()
            ActiveUpload(
                id = transferId,
                normalizedPath = safePath,
                tmpFile = tmpFile,
                targetFile = targetFile,
                written = 0L,
                overwrite = effectiveOverwrite,
                expectedBaseSha256 = normalizedBaseSha,
                digest = MessageDigest.getInstance("SHA-256"),
                updatedAt = clock(),
            ).also { uploads[transferId] = it }
        } else {
            val transferId = input.transferId?.trim().orEmpty()
            if (transferId.isEmpty()) {
                throw RemoteFileException("bad_request", "transferId is required for non-zero offset")
            }
            val existing = uploads[transferId]
            if (existing == null || existing.normalizedPath != safePath) {
                throw RemoteFileException("not_found", "Upload session not found: $transferId")
            }
            if (input.offset != existing.written) {
                throw RemoteFileException("conflict", "Unexpected chunk offset ${input.offset}; expected ${existing.written}")
            }
            existing
        }

        if (upload.written + chunk.size > RelayFrames.MAX_FILE_TRANSFER_BYTES ||
            uploads.values.sumOf { it.written } + chunk.size > DEVICE_MAX_TOTAL_UPLOAD_BYTES
        ) {
            uploads.remove(upload.id)
            cleanupUpload(upload)
            throw RemoteFileException("payload_too_large", "file exceeds maximum transfer size")
        }

        try {
            if (chunk.isNotEmpty()) {
                FileOutputStream(upload.tmpFile, true).use { output -> output.write(chunk) }
                upload.digest.update(chunk)
                upload.written += chunk.size
            }
            upload.updatedAt = clock()
        } catch (failure: Exception) {
            uploads.remove(upload.id)
            cleanupUpload(upload)
            throw failure
        }

        if (!input.eof) {
            return RemoteFileWriteChunkResult(upload.id, upload.written, false)
        }

        uploads.remove(upload.id)
        val sha256 = upload.digest.digest().joinToString("") { "%02x".format(it) }
        val expected = input.expectedSha256?.trim()?.lowercase()
        if (!expected.isNullOrEmpty() && sha256 != expected) {
            cleanupUpload(upload)
            throw RemoteFileException("bad_request", "Uploaded file SHA-256 verification failed")
        }
        val existsFinal = upload.targetFile.exists() || Files.isSymbolicLink(upload.targetFile.toPath())
        if (!upload.overwrite && existsFinal) {
            val actualSha = computeFileSha256OrNull(upload.targetFile)
            val actualMtime = if (upload.targetFile.exists()) upload.targetFile.lastModified() else 0L
            cleanupUpload(upload)
            throw RemoteFileException(
                "already_exists",
                encodeConflictMessage("exists", actualSha, actualMtime, "File already exists: $safePath"),
            )
        }
        val expectedBase = upload.expectedBaseSha256
        if (expectedBase != null) {
            if (!existsFinal || !upload.targetFile.isFile) {
                cleanupUpload(upload)
                throw RemoteFileException(
                    "conflict",
                    encodeConflictMessage("missing", null, 0L, "Target file no longer exists: $safePath"),
                )
            }
            if (upload.targetFile.length() > RelayFrames.MAX_FILE_TRANSFER_BYTES) {
                cleanupUpload(upload)
                throw RemoteFileException("payload_too_large", "Target file exceeds maximum transfer size")
            }
            val actualSha = computeFileSha256(upload.targetFile)
            val actualMtime = upload.targetFile.lastModified()
            if (actualSha != expectedBase) {
                cleanupUpload(upload)
                throw RemoteFileException(
                    "conflict",
                    encodeConflictMessage(
                        "mismatch",
                        actualSha,
                        actualMtime,
                        "Remote file was modified during upload (sha256=$actualSha, modifiedAt=$actualMtime)",
                    ),
                )
            }
        }
        try {
            moveReplacingFile(upload.tmpFile, upload.targetFile)
        } catch (failure: Exception) {
            cleanupUpload(upload)
            throw failure
        }
        return RemoteFileWriteChunkResult(
            transferId = upload.id,
            written = upload.written,
            eof = true,
            size = upload.written,
            sha256 = sha256,
            modifiedAt = upload.targetFile.lastModified(),
        )
    }

    @Synchronized
    override fun cancelWrite(transferId: String): Boolean {
        val cleanId = transferId.trim()
        if (cleanId.isEmpty()) return false
        val removed = uploads.remove(cleanId) ?: return false
        cleanupUpload(removed)
        return true
    }

    override fun mkdir(path: String, scopeRoot: String?): Pair<String, Boolean> {
        val safePath = RelayFrames.validateAbsoluteDevicePath(path)
        assertNotReservedTemp(safePath)
        assertInsideScopeRoot(safePath, normalizeAndValidateScopeRoot(scopeRoot))
        val target = toLocalFile(safePath)
        if (target.exists()) {
            if (target.isDirectory) return safePath to false
            throw RemoteFileException("already_exists", "A file already exists at $safePath")
        }
        if (!target.mkdirs()) {
            throw RemoteFileException("permission_denied", "Cannot create directory: $safePath")
        }
        return safePath to true
    }

    override fun rename(from: String, to: String, scopeRoot: String?): Pair<String, String> {
        val safeFrom = RelayFrames.validateAbsoluteDevicePath(from)
        val safeTo = RelayFrames.validateAbsoluteDevicePath(to)
        assertNotReservedTemp(safeFrom)
        assertNotReservedTemp(safeTo)
        val cleanScope = normalizeAndValidateScopeRoot(scopeRoot)
        assertInsideScopeRoot(safeFrom, cleanScope)
        assertInsideScopeRoot(safeTo, cleanScope)
        assertNotProtectedPath(safeFrom, allowSymlinkLeaf = false)
        val src = toLocalFile(safeFrom)
        if (!src.exists() && !Files.isSymbolicLink(src.toPath())) {
            throw RemoteFileException("not_found", "Source not found: $safeFrom")
        }
        val dst = toLocalFile(safeTo)
        if (dst.exists() || Files.isSymbolicLink(dst.toPath())) {
            throw RemoteFileException("already_exists", "Destination already exists: $safeTo")
        }
        dst.parentFile?.mkdirs()
        if (!src.renameTo(dst)) {
            throw RemoteFileException("permission_denied", "Cannot rename $safeFrom to $safeTo")
        }
        return safeFrom to safeTo
    }

    override fun delete(path: String, recursive: Boolean, scopeRoot: String?): Pair<Boolean, String> {
        val safePath = RelayFrames.validateAbsoluteDevicePath(path)
        assertNotReservedTemp(safePath)
        assertInsideScopeRoot(safePath, normalizeAndValidateScopeRoot(scopeRoot))
        assertNotProtectedPath(safePath, allowSymlinkLeaf = true)
        val target = toLocalFile(safePath)
        if (!target.exists() && !Files.isSymbolicLink(target.toPath())) {
            throw RemoteFileException("not_found", "Path not found: $safePath")
        }
        val deleted = if (Files.isSymbolicLink(target.toPath())) {
            Files.deleteIfExists(target.toPath())
        } else if (target.isDirectory) {
            if (!recursive && target.list()?.isNotEmpty() == true) {
                throw RemoteFileException("conflict", "Directory is not empty: $safePath")
            }
            deletePathTreeNoFollow(target)
        } else {
            target.delete()
        }
        if (!deleted) {
            throw RemoteFileException("permission_denied", "Cannot delete $safePath")
        }
        return true to safePath
    }

    @Synchronized
    override fun dispose() {
        val active = uploads.values.toList()
        uploads.clear()
        active.forEach(::cleanupUpload)
    }

    private fun toLocalFile(normalizedPath: String): File = File(normalizedPath)

    private fun toEntry(file: File): RemoteFileEntryDto? {
        val isDir = file.isDirectory
        if (!isDir && !file.isFile) return null
        val normalized = runCatching {
            RelayFrames.validateAbsoluteDevicePath(file.absolutePath)
        }.getOrNull() ?: return null
        val name = file.name.ifBlank { normalized }
        return RemoteFileEntryDto(
            name = name,
            path = normalized,
            type = if (isDir) "directory" else "file",
            size = if (isDir) 0L else file.length(),
            modifiedAt = file.lastModified(),
            mimeType = if (isDir) null else guessFileMimeType(name),
        )
    }

    private fun searchEntries(
        startDir: File,
        needle: String,
        limit: Int,
        scopeCanon: File?,
    ): List<RemoteFileEntryDto> {
        val results = ArrayList<RemoteFileEntryDto>()
        val queue = ArrayDeque<File>()
        val visitedRealDirs = HashSet<String>()
        runCatching { startDir.canonicalPath }.getOrNull()?.let { visitedRealDirs.add(it) }
        queue.addLast(startDir)
        var scannedDirs = 0
        while (queue.isNotEmpty() && results.size < limit && scannedDirs < 350) {
            val current = queue.removeFirst()
            scannedDirs += 1
            val children = current.listFiles() ?: continue
            for (child in children) {
                val name = child.name
                if (name in SKIP_SEARCH_DIRS || name == ".DS_Store" || isReservedFileTempName(name)) continue
                val norm = runCatching { RelayFrames.validateAbsoluteDevicePath(child.absolutePath) }.getOrNull() ?: continue
                if (norm in SKIP_SEARCH_ABS_PATHS) continue
                val canon = runCatching { child.canonicalFile }.getOrNull() ?: continue
                if (scopeCanon != null && !isInsideOrEqualCanonicalDir(scopeCanon, canon)) continue
                if (child.isDirectory && !Files.isSymbolicLink(child.toPath())) {
                    if (visitedRealDirs.add(canon.path)) {
                        queue.addLast(child)
                    }
                } else if (child.isFile && name.lowercase().contains(needle)) {
                    results += RemoteFileEntryDto(
                        name = name,
                        path = norm,
                        type = "file",
                        size = child.length(),
                        modifiedAt = child.lastModified(),
                        mimeType = guessFileMimeType(name),
                    )
                    if (results.size >= limit) break
                }
            }
        }
        return results
    }

    private fun normalizeAndValidateScopeRoot(scopeRoot: String?): String? {
        val raw = scopeRoot?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return try {
            RelayFrames.validateAbsoluteDevicePath(raw)
        } catch (err: IllegalArgumentException) {
            throw RemoteFileException("bad_request", err.message ?: "Invalid scopeRoot")
        }
    }

    private fun assertInsideScopeRoot(normalizedTarget: String, cleanScopeRoot: String?): File? {
        if (cleanScopeRoot == null) return null
        val scopeCanon = resolveCanonicalWithAncestor(toLocalFile(cleanScopeRoot))
            ?: throw RemoteFileException("permission_denied", "Cannot resolve permitted scope root")
        val targetCanon = resolveCanonicalWithAncestor(toLocalFile(normalizedTarget))
            ?: throw RemoteFileException("permission_denied", "Cannot resolve target path within scope root")
        if (!isInsideOrEqualCanonicalDir(scopeCanon, targetCanon)) {
            throw RemoteFileException("permission_denied", "Path escapes permitted directory scope: $normalizedTarget")
        }
        return scopeCanon
    }

    private fun assertNotProtectedPath(normalizedPath: String, allowSymlinkLeaf: Boolean) {
        if (normalizedPath == "/" || normalizedPath.matches(Regex("^[A-Z]:/$"))) {
            throw RemoteFileException("permission_denied", "Cannot modify filesystem root")
        }
        val protectedDirs = listOfNotNull(
            runCatching { RelayFrames.validateAbsoluteDevicePath(userHomeDir.absolutePath) }.getOrNull(),
            runCatching { RelayFrames.validateAbsoluteDevicePath(soraHomeDir.absolutePath) }.getOrNull(),
        )
        if (normalizedPath in protectedDirs) {
            throw RemoteFileException("permission_denied", "Cannot modify protected home directory: $normalizedPath")
        }
        val target = toLocalFile(normalizedPath)
        if (allowSymlinkLeaf && Files.isSymbolicLink(target.toPath())) {
            return
        }
        val targetCanon = resolveCanonicalWithAncestor(target) ?: return
        val protectedCanons = listOfNotNull(
            resolveCanonicalWithAncestor(userHomeDir),
            resolveCanonicalWithAncestor(soraHomeDir),
        )
        if (protectedCanons.any { it.path == targetCanon.path }) {
            throw RemoteFileException("permission_denied", "Cannot modify protected home directory: $normalizedPath")
        }
    }

    private fun assertNotReservedTemp(normalizedPath: String) {
        if (normalizedPath.split('/').any(::isReservedFileTempName)) {
            throw RemoteFileException("permission_denied", "Reserved temporary upload name is not accessible")
        }
    }

    private fun pruneStaleUploadsLocked() {
        val cutoff = clock() - DEVICE_UPLOAD_STALE_MS
        val stale = uploads.entries.filter { it.value.updatedAt < cutoff }.toList()
        for ((key, entry) in stale) {
            uploads.remove(key)
            cleanupUpload(entry)
        }
    }

    private fun cleanupUpload(upload: ActiveUpload) {
        runCatching { upload.tmpFile.delete() }
    }

    private companion object {
        val SKIP_SEARCH_DIRS = setOf(".git", "node_modules", ".gradle", ".kotlin", "build", "dist", ".next", "target", "__pycache__")
        val SKIP_SEARCH_ABS_PATHS = setOf("/proc", "/sys", "/dev")
    }
}

package io.github.sadami3066.sora.remote

import io.github.sadami3066.sora.data.relay.RemoteCallCodes
import io.github.sadami3066.sora.data.relay.RemoteCallOutcome
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

data class RemoteFileItem(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val size: Long,
    val modifiedAt: Long,
    val mimeType: String? = null,
    val sha256: String? = null,
)

data class RemoteFileUploadResult(
    val written: Long,
    val sha256: String?,
    val modifiedAt: Long?,
)

data class RemoteFileListing(
    val path: String,
    val entries: List<RemoteFileItem>,
)

data class RemoteFsRoot(
    val id: String,
    val label: String,
    val path: String,
    val kind: String,
)

data class RemoteFileTransferProgress(
    val transferred: Long,
    val total: Long,
)

sealed interface RemoteFileResult<out T> {
    data class Ok<T>(val value: T) : RemoteFileResult<T>
    data class Error(val code: String, val message: String) : RemoteFileResult<Nothing>
}

class RemoteFileClient(
    private val transport: RemoteAgentTransport,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    suspend fun list(
        deviceId: String,
        botId: String,
        path: String = "",
        query: String? = null,
        limit: Int = DEFAULT_LIMIT,
    ): RemoteFileResult<RemoteFileListing> {
        val params = buildJsonObject {
            put("botId", botId)
            put("path", path)
            query?.trim()?.takeIf { it.isNotEmpty() }?.let { put("query", it) }
            put("limit", limit)
        }
        return listInternal(deviceId, CAP_WORKSPACE_FILES, "file.list", params)
    }

    suspend fun stat(
        deviceId: String,
        botId: String,
        path: String,
        includeSha256: Boolean = false,
    ): RemoteFileResult<RemoteFileItem> {
        val params = buildJsonObject {
            put("botId", botId)
            put("path", path)
            if (includeSha256) put("includeSha256", true)
        }
        return statInternal(deviceId, CAP_WORKSPACE_FILES, "file.stat", params)
    }

    suspend fun downloadToStream(
        deviceId: String,
        botId: String,
        remotePath: String,
        outputStream: OutputStream,
        maxBytes: Long = MAX_TRANSFER_BYTES,
        verifySha256: Boolean = false,
        onProgress: (RemoteFileTransferProgress) -> Unit = {},
    ): RemoteFileResult<Long> = downloadChunked(
        deviceId = deviceId,
        capability = CAP_WORKSPACE_FILES,
        method = "file.read_chunk",
        statMethod = "file.stat",
        botId = botId,
        scopeRoot = null,
        remotePath = remotePath,
        outputStream = outputStream,
        maxBytes = maxBytes,
        verifySha256 = verifySha256,
        onProgress = onProgress,
    )

    suspend fun downloadToCacheFile(
        deviceId: String,
        botId: String,
        remotePath: String,
        cacheDir: File,
        onProgress: (RemoteFileTransferProgress) -> Unit = {},
    ): RemoteFileResult<File> = downloadToCacheFileInternal(
        cacheKey = "$deviceId:$botId:$remotePath",
        remotePath = remotePath,
        cacheDir = cacheDir,
    ) { out ->
        downloadToStream(deviceId, botId, remotePath, out, verifySha256 = true, onProgress = onProgress)
    }

    suspend fun uploadFromStream(
        deviceId: String,
        botId: String,
        remotePath: String,
        inputStream: InputStream,
        totalBytes: Long? = null,
        overwrite: Boolean = true,
        onProgress: (RemoteFileTransferProgress) -> Unit = {},
    ): RemoteFileResult<Long> = when (
        val res = uploadChunked(
            deviceId = deviceId,
            capability = CAP_WORKSPACE_FILES,
            method = "file.write_chunk",
            cancelMethod = "file.write_cancel",
            botId = botId,
            scopeRoot = null,
            remotePath = remotePath,
            inputStream = inputStream,
            totalBytes = totalBytes,
            overwrite = overwrite,
            expectedBaseSha256 = null,
            createOnly = false,
            onProgress = onProgress,
        )
    ) {
        is RemoteFileResult.Ok -> RemoteFileResult.Ok(res.value.written)
        is RemoteFileResult.Error -> res
    }

    suspend fun mkdir(deviceId: String, botId: String, path: String): RemoteFileResult<String> =
        mkdirInternal(
            deviceId = deviceId,
            capability = CAP_WORKSPACE_FILES,
            method = "file.mkdir",
            params = buildJsonObject {
                put("botId", botId)
                put("path", path)
            },
            fallbackPath = path,
        )

    suspend fun rename(
        deviceId: String,
        botId: String,
        from: String,
        to: String,
    ): RemoteFileResult<Pair<String, String>> = renameInternal(
        deviceId = deviceId,
        capability = CAP_WORKSPACE_FILES,
        method = "file.rename",
        params = buildJsonObject {
            put("botId", botId)
            put("from", from)
            put("to", to)
        },
        from = from,
        to = to,
    )

    suspend fun delete(
        deviceId: String,
        botId: String,
        path: String,
        recursive: Boolean = false,
    ): RemoteFileResult<Boolean> = deleteInternal(
        deviceId = deviceId,
        capability = CAP_WORKSPACE_FILES,
        method = "file.delete",
        params = buildJsonObject {
            put("botId", botId)
            put("path", path)
            if (recursive) put("recursive", true)
        },
    )

    // --- Device-level cross-device filesystem operations (`device-fs`) ---

    suspend fun deviceRoots(deviceId: String): RemoteFileResult<List<RemoteFsRoot>> {
        checkReady(deviceId, CAP_DEVICE_FS)?.let { return it }
        return when (val outcome = transport.callWithOutcome(deviceId, "fs.roots", buildJsonObject { })) {
            is RemoteCallOutcome.Ok -> {
                val array = outcome.result?.get("roots") as? JsonArray ?: JsonArray(emptyList())
                val roots = array.mapNotNull { parseRoot(it as? JsonObject) }
                RemoteFileResult.Ok(roots)
            }
            is RemoteCallOutcome.Failed -> RemoteFileResult.Error(outcome.error.code, outcome.error.message)
        }
    }

    suspend fun listDevice(
        deviceId: String,
        path: String? = null,
        query: String? = null,
        limit: Int = DEFAULT_LIMIT,
        scopeRoot: String? = null,
    ): RemoteFileResult<RemoteFileListing> {
        val params = buildJsonObject {
            path?.trim()?.takeIf { it.isNotEmpty() }?.let { put("path", it) }
            query?.trim()?.takeIf { it.isNotEmpty() }?.let { put("query", it) }
            put("limit", limit)
            scopeRoot?.trim()?.takeIf { it.isNotEmpty() }?.let { put("scopeRoot", it) }
        }
        return listInternal(deviceId, CAP_DEVICE_FS, "fs.list", params)
    }

    suspend fun statDevice(
        deviceId: String,
        path: String,
        includeSha256: Boolean = false,
        scopeRoot: String? = null,
    ): RemoteFileResult<RemoteFileItem> =
        statInternal(
            deviceId = deviceId,
            capability = CAP_DEVICE_FS,
            method = "fs.stat",
            params = buildJsonObject {
                put("path", path)
                if (includeSha256) put("includeSha256", true)
                scopeRoot?.trim()?.takeIf { it.isNotEmpty() }?.let { put("scopeRoot", it) }
            },
        )

    suspend fun downloadDeviceToStream(
        deviceId: String,
        remotePath: String,
        outputStream: OutputStream,
        maxBytes: Long = MAX_TRANSFER_BYTES,
        verifySha256: Boolean = false,
        scopeRoot: String? = null,
        onProgress: (RemoteFileTransferProgress) -> Unit = {},
    ): RemoteFileResult<Long> = downloadChunked(
        deviceId = deviceId,
        capability = CAP_DEVICE_FS,
        method = "fs.read_chunk",
        statMethod = "fs.stat",
        botId = null,
        scopeRoot = scopeRoot,
        remotePath = remotePath,
        outputStream = outputStream,
        maxBytes = maxBytes,
        verifySha256 = verifySha256,
        onProgress = onProgress,
    )

    suspend fun readDeviceBytes(
        deviceId: String,
        remotePath: String,
        maxBytes: Long = MAX_TRANSFER_BYTES,
        scopeRoot: String? = null,
    ): RemoteFileResult<ByteArray> {
        val out = ByteArrayOutputStream()
        return when (
            val res = downloadDeviceToStream(
                deviceId = deviceId,
                remotePath = remotePath,
                outputStream = out,
                maxBytes = maxBytes,
                verifySha256 = true,
                scopeRoot = scopeRoot,
            )
        ) {
            is RemoteFileResult.Ok -> RemoteFileResult.Ok(out.toByteArray())
            is RemoteFileResult.Error -> res
        }
    }

    suspend fun downloadDeviceToCacheFile(
        deviceId: String,
        remotePath: String,
        cacheDir: File,
        scopeRoot: String? = null,
        onProgress: (RemoteFileTransferProgress) -> Unit = {},
    ): RemoteFileResult<File> = downloadToCacheFileInternal(
        cacheKey = "fs:$deviceId:$remotePath",
        remotePath = remotePath,
        cacheDir = cacheDir,
    ) { out ->
        downloadDeviceToStream(
            deviceId = deviceId,
            remotePath = remotePath,
            outputStream = out,
            verifySha256 = true,
            scopeRoot = scopeRoot,
            onProgress = onProgress,
        )
    }

    suspend fun uploadDeviceFromStream(
        deviceId: String,
        remotePath: String,
        inputStream: InputStream,
        totalBytes: Long? = null,
        overwrite: Boolean = true,
        scopeRoot: String? = null,
        onProgress: (RemoteFileTransferProgress) -> Unit = {},
    ): RemoteFileResult<Long> = when (
        val res = uploadDeviceWithLock(
            deviceId = deviceId,
            remotePath = remotePath,
            inputStream = inputStream,
            totalBytes = totalBytes,
            overwrite = overwrite,
            expectedBaseSha256 = null,
            createOnly = false,
            scopeRoot = scopeRoot,
            onProgress = onProgress,
        )
    ) {
        is RemoteFileResult.Ok -> RemoteFileResult.Ok(res.value.written)
        is RemoteFileResult.Error -> res
    }

    suspend fun uploadDeviceWithLock(
        deviceId: String,
        remotePath: String,
        inputStream: InputStream,
        totalBytes: Long? = null,
        overwrite: Boolean = true,
        expectedBaseSha256: String? = null,
        createOnly: Boolean = false,
        scopeRoot: String? = null,
        onProgress: (RemoteFileTransferProgress) -> Unit = {},
    ): RemoteFileResult<RemoteFileUploadResult> = uploadChunked(
        deviceId = deviceId,
        capability = CAP_DEVICE_FS,
        method = "fs.write_chunk",
        cancelMethod = "fs.write_cancel",
        botId = null,
        scopeRoot = scopeRoot,
        remotePath = remotePath,
        inputStream = inputStream,
        totalBytes = totalBytes,
        overwrite = overwrite,
        expectedBaseSha256 = expectedBaseSha256,
        createOnly = createOnly,
        onProgress = onProgress,
    )

    suspend fun mkdirDevice(
        deviceId: String,
        path: String,
        scopeRoot: String? = null,
    ): RemoteFileResult<String> =
        mkdirInternal(
            deviceId = deviceId,
            capability = CAP_DEVICE_FS,
            method = "fs.mkdir",
            params = buildJsonObject {
                put("path", path)
                scopeRoot?.trim()?.takeIf { it.isNotEmpty() }?.let { put("scopeRoot", it) }
            },
            fallbackPath = path,
        )

    suspend fun renameDevice(
        deviceId: String,
        from: String,
        to: String,
        scopeRoot: String? = null,
    ): RemoteFileResult<Pair<String, String>> = renameInternal(
        deviceId = deviceId,
        capability = CAP_DEVICE_FS,
        method = "fs.rename",
        params = buildJsonObject {
            put("from", from)
            put("to", to)
            scopeRoot?.trim()?.takeIf { it.isNotEmpty() }?.let { put("scopeRoot", it) }
        },
        from = from,
        to = to,
    )

    suspend fun deleteDevice(
        deviceId: String,
        path: String,
        recursive: Boolean = false,
        scopeRoot: String? = null,
    ): RemoteFileResult<Boolean> = deleteInternal(
        deviceId = deviceId,
        capability = CAP_DEVICE_FS,
        method = "fs.delete",
        params = buildJsonObject {
            put("path", path)
            if (recursive) put("recursive", true)
            scopeRoot?.trim()?.takeIf { it.isNotEmpty() }?.let { put("scopeRoot", it) }
        },
    )

    // --- Shared implementations ---

    private suspend fun listInternal(
        deviceId: String,
        capability: String,
        method: String,
        params: JsonObject,
    ): RemoteFileResult<RemoteFileListing> {
        checkReady(deviceId, capability)?.let { return it }
        return when (val outcome = transport.callWithOutcome(deviceId, method, params)) {
            is RemoteCallOutcome.Ok -> {
                val json = outcome.result
                val resolvedPath = (json?.get("path") as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull.orEmpty()
                val array = json?.get("entries") as? JsonArray ?: JsonArray(emptyList())
                val entries = array.mapNotNull { parseEntry(it as? JsonObject) }
                RemoteFileResult.Ok(RemoteFileListing(resolvedPath, entries))
            }
            is RemoteCallOutcome.Failed -> RemoteFileResult.Error(outcome.error.code, outcome.error.message)
        }
    }

    private suspend fun statInternal(
        deviceId: String,
        capability: String,
        method: String,
        params: JsonObject,
    ): RemoteFileResult<RemoteFileItem> {
        checkReady(deviceId, capability)?.let { return it }
        return when (val outcome = transport.callWithOutcome(deviceId, method, params)) {
            is RemoteCallOutcome.Ok -> {
                val item = parseEntry(outcome.result?.get("entry") as? JsonObject)
                    ?: return RemoteFileResult.Error("bad_response", "invalid file entry")
                RemoteFileResult.Ok(item)
            }
            is RemoteCallOutcome.Failed -> RemoteFileResult.Error(outcome.error.code, outcome.error.message)
        }
    }

    private suspend fun downloadChunked(
        deviceId: String,
        capability: String,
        method: String,
        statMethod: String?,
        botId: String?,
        scopeRoot: String?,
        remotePath: String,
        outputStream: OutputStream,
        maxBytes: Long,
        verifySha256: Boolean,
        onProgress: (RemoteFileTransferProgress) -> Unit,
    ): RemoteFileResult<Long> {
        checkReady(deviceId, capability)?.let { return it }
        var expectedSha: String? = null
        var knownSize: Long? = null
        if (verifySha256 && statMethod != null) {
            val statParams = buildJsonObject {
                if (botId != null) put("botId", botId)
                put("path", remotePath)
                put("includeSha256", true)
                scopeRoot?.trim()?.takeIf { it.isNotEmpty() }?.let { put("scopeRoot", it) }
            }
            when (val st = statInternal(deviceId, capability, statMethod, statParams)) {
                is RemoteFileResult.Ok -> {
                    expectedSha = st.value.sha256?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
                    knownSize = st.value.size
                    if (knownSize > maxBytes) {
                        return RemoteFileResult.Error("payload_too_large", "Remote file exceeds maximum transfer size ($knownSize > $maxBytes)")
                    }
                    if (expectedSha == null) {
                        return RemoteFileResult.Error("checksum_unavailable", "Remote file SHA-256 checksum is unavailable")
                    }
                }
                is RemoteFileResult.Error -> return st
            }
        }
        val digest = if (expectedSha != null) MessageDigest.getInstance("SHA-256") else null
        if (knownSize == 0L) {
            if (expectedSha != null && digest != null) {
                val emptySha = digest.digest().joinToString("") { "%02x".format(it) }
                if (emptySha != expectedSha) {
                    return RemoteFileResult.Error("checksum_mismatch", "Downloaded file SHA-256 verification failed")
                }
            }
            onProgress(RemoteFileTransferProgress(0L, 0L))
            return RemoteFileResult.Ok(0L)
        }

        suspend fun fetchSingleChunk(reqOffset: Long, reqLength: Int): RemoteFileResult<Triple<ByteArray, Long, Boolean>> {
            val params = buildJsonObject {
                if (botId != null) put("botId", botId)
                put("path", remotePath)
                put("offset", reqOffset)
                put("length", reqLength)
                scopeRoot?.trim()?.takeIf { it.isNotEmpty() }?.let { put("scopeRoot", it) }
            }
            return when (val outcome = transport.callWithOutcome(deviceId, method, params, TRANSFER_TIMEOUT_MS)) {
                is RemoteCallOutcome.Failed -> RemoteFileResult.Error(outcome.error.code, outcome.error.message)
                is RemoteCallOutcome.Ok -> {
                    val result = outcome.result ?: return RemoteFileResult.Error("bad_response", "empty chunk response")
                    val dataB64 = (result["data"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                    val eof = result["eof"]?.jsonPrimitive?.booleanOrNull == true
                    val reportedSize = result["size"]?.jsonPrimitive?.longOrNull ?: 0L
                    val bytes = try {
                        if (dataB64.isEmpty()) ByteArray(0) else Base64.getDecoder().decode(dataB64)
                    } catch (_: IllegalArgumentException) {
                        return RemoteFileResult.Error("bad_response", "invalid base64 chunk")
                    }
                    RemoteFileResult.Ok(Triple(bytes, reportedSize, eof))
                }
            }
        }

        suspend fun consumeChunk(
            bytes: ByteArray,
            reportedSize: Long,
            eof: Boolean,
            currentOffset: Long,
            currentTotal: Long,
        ): Pair<Long, Long> {
            val nextTotal = if (reportedSize > 0L) reportedSize else currentTotal
            var updatedOffset = currentOffset
            if (bytes.isNotEmpty()) {
                val allowed = (maxBytes - updatedOffset).coerceAtMost(bytes.size.toLong()).toInt()
                if (allowed > 0) {
                    withContext(ioDispatcher) {
                        outputStream.write(bytes, 0, allowed)
                    }
                    digest?.update(bytes, 0, allowed)
                    updatedOffset += allowed
                }
            }
            onProgress(RemoteFileTransferProgress(updatedOffset, nextTotal))
            return updatedOffset to nextTotal
        }

        var offset = 0L
        var totalSize = knownSize ?: 0L
        if (knownSize == null && offset < maxBytes) {
            coroutineContext.ensureActive()
            val firstLen = (maxBytes - offset).coerceAtMost(CHUNK_BYTES.toLong()).toInt().coerceAtLeast(1)
            when (val first = fetchSingleChunk(0L, firstLen)) {
                is RemoteFileResult.Error -> return first
                is RemoteFileResult.Ok -> {
                    val (bytes, reportedSize, eof) = first.value
                    val (nextOff, nextTotal) = consumeChunk(bytes, reportedSize, eof, offset, totalSize)
                    offset = nextOff
                    totalSize = nextTotal
                    if (eof || offset >= maxBytes) {
                        if (expectedSha != null && digest != null) {
                            val computed = digest.digest().joinToString("") { "%02x".format(it) }
                            if (computed != expectedSha) {
                                return RemoteFileResult.Error("checksum_mismatch", "Downloaded file SHA-256 verification failed")
                            }
                        }
                        return RemoteFileResult.Ok(offset)
                    }
                    if (bytes.isEmpty()) {
                        return RemoteFileResult.Error("bad_response", "unexpected empty chunk before eof")
                    }
                }
            }
        }

        while (offset < maxBytes) {
            coroutineContext.ensureActive()
            if (totalSize > 0L && offset < minOf(totalSize, maxBytes)) {
                val targetEnd = minOf(totalSize, maxBytes)
                val planned = buildList {
                    var cursor = offset
                    repeat(DOWNLOAD_PIPELINE_DEPTH) {
                        if (cursor < targetEnd) {
                            val reqLen = (targetEnd - cursor).coerceAtMost(CHUNK_BYTES.toLong()).toInt().coerceAtLeast(1)
                            add(cursor to reqLen)
                            cursor += reqLen.toLong()
                        }
                    }
                }
                val batchResults = coroutineScope {
                    planned.map { (reqOffset, reqLen) ->
                        async { reqLen to fetchSingleChunk(reqOffset, reqLen) }
                    }.awaitAll()
                }
                var reachedEnd = false
                for ((reqLen, res) in batchResults) {
                    when (res) {
                        is RemoteFileResult.Error -> return res
                        is RemoteFileResult.Ok -> {
                            val (bytes, reportedSize, eof) = res.value
                            val (nextOff, nextTotal) = consumeChunk(bytes, reportedSize, eof, offset, totalSize)
                            offset = nextOff
                            totalSize = nextTotal
                            if (eof || offset >= maxBytes) {
                                reachedEnd = true
                                break
                            }
                            if (bytes.isEmpty()) {
                                return RemoteFileResult.Error("bad_response", "unexpected empty chunk before eof")
                            }
                            if (bytes.size < reqLen) {
                                // Short chunk mid-pipeline: discard trailing speculative chunks and resume from actual offset.
                                break
                            }
                        }
                    }
                }
                if (reachedEnd) break
            } else {
                val remaining = (maxBytes - offset).coerceAtMost(CHUNK_BYTES.toLong()).toInt().coerceAtLeast(1)
                when (val single = fetchSingleChunk(offset, remaining)) {
                    is RemoteFileResult.Error -> return single
                    is RemoteFileResult.Ok -> {
                        val (bytes, reportedSize, eof) = single.value
                        val (nextOff, nextTotal) = consumeChunk(bytes, reportedSize, eof, offset, totalSize)
                        offset = nextOff
                        totalSize = nextTotal
                        if (eof || offset >= maxBytes) break
                        if (bytes.isEmpty()) {
                            return RemoteFileResult.Error("bad_response", "unexpected empty chunk before eof")
                        }
                    }
                }
            }
        }

        if (expectedSha != null && digest != null) {
            val computed = digest.digest().joinToString("") { "%02x".format(it) }
            if (computed != expectedSha) {
                return RemoteFileResult.Error("checksum_mismatch", "Downloaded file SHA-256 verification failed")
            }
        }
        return RemoteFileResult.Ok(offset)
    }

    fun cachedDeviceFile(deviceId: String, remotePath: String, cacheDir: File): File? =
        cachedFileByKey("fs:$deviceId:$remotePath", remotePath, cacheDir)

    fun cachedWorkspaceFile(deviceId: String, botId: String, remotePath: String, cacheDir: File): File? =
        cachedFileByKey("$deviceId:$botId:$remotePath", remotePath, cacheDir)

    private fun cachedFileByKey(cacheKey: String, remotePath: String, cacheDir: File): File? {
        val target = cacheTargetFile(cacheKey, remotePath, cacheDir)
        return target.takeIf { it.isFile && it.length() > 0L }
    }

    private fun cacheTargetFile(cacheKey: String, remotePath: String, cacheDir: File): File {
        val keyBytes = MessageDigest.getInstance("SHA-256")
            .digest(cacheKey.toByteArray(Charsets.UTF_8))
        val folderKey = keyBytes.take(8).joinToString("") { "%02x".format(it) }
        val sanitized = remotePath.replace('\\', '/').substringAfterLast('/').replace(Regex("[^A-Za-z0-9._-]"), "_")
        val fileName = if (sanitized.isEmpty() || sanitized == "." || sanitized == "..") "file.bin" else sanitized
        val bucketDir = File(cacheDir, folderKey)
        return File(bucketDir, fileName)
    }

    private suspend fun downloadToCacheFileInternal(
        cacheKey: String,
        remotePath: String,
        cacheDir: File,
        downloader: suspend (OutputStream) -> RemoteFileResult<Long>,
    ): RemoteFileResult<File> {
        val target = cacheTargetFile(cacheKey, remotePath, cacheDir)
        val tmp = withContext(ioDispatcher) {
            val bucketDir = target.parentFile?.apply { mkdirs() } ?: cacheDir.apply { mkdirs() }
            File(bucketDir, ".tmp-${UUID.randomUUID()}.part")
        }
        try {
            val outcome = withContext(ioDispatcher) {
                tmp.outputStream().use { out -> downloader(out) }
            }
            return when (outcome) {
                is RemoteFileResult.Error -> {
                    withContext(ioDispatcher + NonCancellable) { tmp.delete() }
                    outcome
                }
                is RemoteFileResult.Ok -> {
                    withContext(ioDispatcher) {
                        if (target.exists()) target.delete()
                        if (!tmp.renameTo(target)) {
                            tmp.copyTo(target, overwrite = true)
                            tmp.delete()
                        }
                    }
                    RemoteFileResult.Ok(target)
                }
            }
        } catch (cancelled: CancellationException) {
            withContext(ioDispatcher + NonCancellable) { tmp.delete() }
            throw cancelled
        } catch (failure: Exception) {
            withContext(ioDispatcher + NonCancellable) { tmp.delete() }
            return RemoteFileResult.Error("io_error", failure.message ?: "download failed")
        }
    }

    private suspend fun uploadChunked(
        deviceId: String,
        capability: String,
        method: String,
        cancelMethod: String,
        botId: String?,
        scopeRoot: String?,
        remotePath: String,
        inputStream: InputStream,
        totalBytes: Long?,
        overwrite: Boolean,
        expectedBaseSha256: String?,
        createOnly: Boolean,
        onProgress: (RemoteFileTransferProgress) -> Unit,
    ): RemoteFileResult<RemoteFileUploadResult> {
        checkReady(deviceId, capability)?.let { return it }
        if (totalBytes != null && totalBytes > MAX_TRANSFER_BYTES) {
            return RemoteFileResult.Error("payload_too_large", "file exceeds 50 MB limit")
        }
        val transferId = "ul-${UUID.randomUUID()}"
        val digest = MessageDigest.getInstance("SHA-256")
        val firstBuf = readExactOrEof(inputStream, CHUNK_BYTES)
        if (firstBuf.isEmpty()) {
            val sha = digest.digest().joinToString("") { "%02x".format(it) }
            val params = buildJsonObject {
                if (botId != null) put("botId", botId)
                put("path", remotePath)
                put("transferId", transferId)
                put("offset", 0L)
                put("data", "")
                put("eof", true)
                put("overwrite", overwrite)
                if (createOnly) put("createOnly", true)
                expectedBaseSha256?.let { put("expectedBaseSha256", it) }
                put("expectedSha256", sha)
                scopeRoot?.trim()?.takeIf { it.isNotEmpty() }?.let { put("scopeRoot", it) }
            }
            return when (val outcome = transport.callWithOutcome(deviceId, method, params, TRANSFER_TIMEOUT_MS)) {
                is RemoteCallOutcome.Ok -> {
                    val mtime = outcome.result?.get("modifiedAt")?.jsonPrimitive?.longOrNull
                    onProgress(RemoteFileTransferProgress(0L, totalBytes ?: 0L))
                    RemoteFileResult.Ok(RemoteFileUploadResult(0L, sha, mtime))
                }
                is RemoteCallOutcome.Failed -> RemoteFileResult.Error(outcome.error.code, outcome.error.message)
            }
        }

        var current = firstBuf
        var offset = 0L
        var remoteSessionStarted = false
        try {
            while (true) {
                coroutineContext.ensureActive()
                if (offset + current.size > MAX_TRANSFER_BYTES) {
                    if (remoteSessionStarted) {
                        cancelUploadQuietly(deviceId, cancelMethod, botId, transferId)
                    }
                    return RemoteFileResult.Error("payload_too_large", "file exceeds 50 MB limit")
                }
                val next = readExactOrEof(inputStream, CHUNK_BYTES)
                val eof = next.isEmpty()
                digest.update(current)
                val expectedSha = if (eof) digest.digest().joinToString("") { "%02x".format(it) } else null
                val params = buildJsonObject {
                    if (botId != null) put("botId", botId)
                    put("path", remotePath)
                    put("transferId", transferId)
                    put("offset", offset)
                    put("data", Base64.getEncoder().encodeToString(current))
                    put("eof", eof)
                    if (offset == 0L) {
                        put("overwrite", overwrite)
                        if (createOnly) put("createOnly", true)
                        expectedBaseSha256?.let { put("expectedBaseSha256", it) }
                    }
                    expectedSha?.let { put("expectedSha256", it) }
                    scopeRoot?.trim()?.takeIf { it.isNotEmpty() }?.let { put("scopeRoot", it) }
                }
                when (val outcome = transport.callWithOutcome(deviceId, method, params, TRANSFER_TIMEOUT_MS)) {
                    is RemoteCallOutcome.Failed -> {
                        if (remoteSessionStarted) {
                            cancelUploadQuietly(deviceId, cancelMethod, botId, transferId)
                        }
                        return RemoteFileResult.Error(outcome.error.code, outcome.error.message)
                    }
                    is RemoteCallOutcome.Ok -> {
                        if (!eof) remoteSessionStarted = true
                        offset += current.size
                        onProgress(RemoteFileTransferProgress(offset, totalBytes ?: offset))
                        if (eof) {
                            val resultSha = outcome.result.stringOrNull("sha256") ?: expectedSha
                            val resultMtime = outcome.result?.get("modifiedAt")?.jsonPrimitive?.longOrNull
                            return RemoteFileResult.Ok(RemoteFileUploadResult(offset, resultSha, resultMtime))
                        }
                        current = next
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            if (remoteSessionStarted) {
                withContext(NonCancellable) {
                    cancelUploadQuietly(deviceId, cancelMethod, botId, transferId)
                }
            }
            throw cancelled
        }
    }

    private suspend fun cancelUploadQuietly(
        deviceId: String,
        cancelMethod: String,
        botId: String?,
        transferId: String,
    ) {
        val params = buildJsonObject {
            if (botId != null) put("botId", botId)
            put("transferId", transferId)
        }
        runCatching { transport.callWithOutcome(deviceId, cancelMethod, params, 5_000L) }
    }

    private suspend fun mkdirInternal(
        deviceId: String,
        capability: String,
        method: String,
        params: JsonObject,
        fallbackPath: String,
    ): RemoteFileResult<String> {
        checkReady(deviceId, capability)?.let { return it }
        return when (val outcome = transport.callWithOutcome(deviceId, method, params)) {
            is RemoteCallOutcome.Ok -> {
                val createdPath = outcome.result.stringOrNull("path") ?: fallbackPath
                RemoteFileResult.Ok(createdPath)
            }
            is RemoteCallOutcome.Failed -> RemoteFileResult.Error(outcome.error.code, outcome.error.message)
        }
    }

    private suspend fun renameInternal(
        deviceId: String,
        capability: String,
        method: String,
        params: JsonObject,
        from: String,
        to: String,
    ): RemoteFileResult<Pair<String, String>> {
        checkReady(deviceId, capability)?.let { return it }
        return when (val outcome = transport.callWithOutcome(deviceId, method, params)) {
            is RemoteCallOutcome.Ok -> RemoteFileResult.Ok(
                (outcome.result.stringOrNull("from") ?: from) to (outcome.result.stringOrNull("to") ?: to),
            )
            is RemoteCallOutcome.Failed -> RemoteFileResult.Error(outcome.error.code, outcome.error.message)
        }
    }

    private suspend fun deleteInternal(
        deviceId: String,
        capability: String,
        method: String,
        params: JsonObject,
    ): RemoteFileResult<Boolean> {
        checkReady(deviceId, capability)?.let { return it }
        return when (val outcome = transport.callWithOutcome(deviceId, method, params)) {
            is RemoteCallOutcome.Ok -> RemoteFileResult.Ok(true)
            is RemoteCallOutcome.Failed -> RemoteFileResult.Error(outcome.error.code, outcome.error.message)
        }
    }

    private fun checkReady(deviceId: String, capability: String): RemoteFileResult.Error? {
        if (deviceId !in transport.onlineDevices.value) {
            return RemoteFileResult.Error(RemoteCallCodes.NOT_CONNECTED, "device is offline")
        }
        if (!transport.supportsPeerCapability(deviceId, capability)) {
            return RemoteFileResult.Error(RemoteBotAdminClient.CAPABILITY_UNAVAILABLE, "peer upgrade required")
        }
        return null
    }

    private suspend fun readExactOrEof(input: InputStream, maxBytes: Int): ByteArray = withContext(ioDispatcher) {
        val buf = ByteArray(maxBytes)
        var filled = 0
        while (filled < maxBytes) {
            val read = input.read(buf, filled, maxBytes - filled)
            if (read <= 0) break
            filled += read
        }
        if (filled == maxBytes) buf else buf.copyOf(filled)
    }

    private fun parseEntry(json: JsonObject?): RemoteFileItem? {
        val obj = json ?: return null
        val name = obj.stringOrNull("name") ?: return null
        val path = obj.stringOrNull("path") ?: return null
        val type = obj.stringOrNull("type") ?: return null
        if (type != "file" && type != "directory") return null
        return RemoteFileItem(
            name = name,
            path = path,
            isDirectory = type == "directory",
            size = obj["size"]?.jsonPrimitive?.longOrNull ?: 0L,
            modifiedAt = obj["modifiedAt"]?.jsonPrimitive?.longOrNull ?: 0L,
            mimeType = obj.stringOrNull("mimeType"),
            sha256 = obj.stringOrNull("sha256"),
        )
    }

    private fun parseRoot(json: JsonObject?): RemoteFsRoot? {
        val obj = json ?: return null
        val id = obj.stringOrNull("id") ?: return null
        val label = obj.stringOrNull("label") ?: return null
        val path = obj.stringOrNull("path") ?: return null
        val kind = obj.stringOrNull("kind") ?: "root"
        return RemoteFsRoot(id = id, label = label, path = path, kind = kind)
    }

    private fun JsonObject?.stringOrNull(key: String): String? =
        (this?.get(key) as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotEmpty() }

    companion object {
        const val CAP_WORKSPACE_FILES = "workspace-files"
        const val CAP_DEVICE_FS = "device-fs"
        const val CHUNK_BYTES = 256 * 1024
        const val MAX_TRANSFER_BYTES = 50L * 1024L * 1024L
        const val DEFAULT_LIMIT = 500
        const val DOWNLOAD_PIPELINE_DEPTH = 4
        private const val TRANSFER_TIMEOUT_MS = 30_000L
    }
}

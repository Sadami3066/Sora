package io.github.sadami3066.sora.data

import io.github.sadami3066.sora.runtime.host.HostCapabilities
import io.github.sadami3066.sora.runtime.host.HostEnvironment
import io.github.sadami3066.sora.runtime.host.HostEnvironmentProvider
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.Buffer
import okio.FileMetadata
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.buffer

class HostFiles(
    private val hostEnvironment: () -> HostEnvironmentProvider,
    private val stagingRoot: File,
) {
    fun available(): Boolean = runCatching { fileSystem() }.isSuccess

    fun environment(): HostEnvironment? = runCatching { hostEnvironment().current() }.getOrNull()

    fun capabilities(): HostCapabilities = environment()?.capabilities ?: HostCapabilities()

    fun canonical(file: File): File? = runCatching {
        File(fileSystem().canonicalize(file.absolutePath.toPath()).toString())
    }.getOrNull()

    fun metadata(file: File): FileMetadata? =
        runCatching { fileSystem().metadataOrNull(file.absolutePath.toPath()) }.getOrNull()

    fun isFile(file: File): Boolean = metadata(file)?.isRegularFile == true

    fun isDirectory(file: File): Boolean = metadata(file)?.isDirectory == true

    fun length(file: File): Long = metadata(file)?.size ?: 0L

    fun list(directory: File): List<File>? = runCatching {
        fileSystem().list(directory.absolutePath.toPath()).map { File(it.toString()) }
    }.getOrNull()

    fun openStream(file: File): InputStream? = runCatching {
        val source = fileSystem().source(file.absolutePath.toPath()).buffer()
        object : InputStream() {
            override fun read(): Int {
                val byte = ByteArray(1)
                val count = source.read(byte, 0, 1)
                return if (count == -1) -1 else byte[0].toInt() and 0xFF
            }

            override fun read(bytes: ByteArray, offset: Int, length: Int): Int =
                source.read(bytes, offset, length)

            override fun close() {
                source.close()
            }
        }
    }.getOrNull()

    fun readRange(file: File, offset: Long, length: Int): ByteArray? {
        if (offset < 0L || length < 0) return null
        if (length == 0) return ByteArray(0)
        if (file.isFile && file.canRead()) {
            val fast = runCatching {
                RandomAccessFile(file, "r").use { raf ->
                    val size = raf.length()
                    if (offset >= size) return@use ByteArray(0)
                    val toRead = minOf(length.toLong(), size - offset).toInt()
                    raf.seek(offset)
                    val buf = ByteArray(toRead)
                    var readTotal = 0
                    while (readTotal < toRead) {
                        val count = raf.read(buf, readTotal, toRead - readTotal)
                        if (count <= 0) break
                        readTotal += count
                    }
                    if (readTotal == toRead) buf else buf.copyOf(readTotal)
                }
            }.getOrNull()
            if (fast != null) return fast
        }
        if (capabilities().isRoot) {
            val rootBytes = readRangeViaRootDd(file, offset, length)
            if (rootBytes != null) return rootBytes
        }
        return runCatching {
            openStream(file)?.use { stream ->
                var skipped = 0L
                while (skipped < offset) {
                    val s = stream.skip(offset - skipped)
                    if (s <= 0) {
                        if (stream.read() < 0) return@use ByteArray(0)
                        skipped += 1
                    } else {
                        skipped += s
                    }
                }
                val buf = ByteArray(length)
                var readTotal = 0
                while (readTotal < length) {
                    val count = stream.read(buf, readTotal, length - readTotal)
                    if (count <= 0) break
                    readTotal += count
                }
                if (readTotal == length) buf else buf.copyOf(readTotal)
            }
        }.getOrNull()
    }

    fun sha256(file: File): String? = runCatching {
        openStream(file)?.use { stream ->
            val digest = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = stream.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }
    }.getOrNull()

    private fun readRangeViaRootDd(file: File, offset: Long, length: Int): ByteArray? = runCatching {
        val blockSize = 4096L
        val skipBlocks = offset / blockSize
        val intraOffset = (offset % blockSize).toInt()
        val blocksToRead = ((intraOffset.toLong() + length.toLong() + blockSize - 1L) / blockSize).coerceAtLeast(1L)
        val cmd = "dd if=${shellQuote(file.absolutePath)} bs=$blockSize skip=$skipBlocks count=$blocksToRead 2>/dev/null"
        var proc: Process? = null
        for (bin in ROOT_SU_BINARIES) {
            proc = runCatching { ProcessBuilder(bin, "-c", cmd).start() }.getOrNull()
            if (proc != null) break
        }
        val process = proc ?: return@runCatching null
        val bytes = process.inputStream.use { it.readBytes() }
        val finished = process.waitFor(ROOT_DD_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            return@runCatching null
        }
        if (process.exitValue() != 0 && bytes.isEmpty()) return@runCatching null
        if (intraOffset >= bytes.size) return@runCatching ByteArray(0)
        val end = minOf(bytes.size, intraOffset + length)
        bytes.copyOfRange(intraOffset, end)
    }.getOrNull()

    fun readText(file: File, limitBytes: Int = 256 * 1024): TextFileContent? {
        val limit = limitBytes.coerceAtLeast(1)
        return openStream(file)?.use { input ->
            val buffer = ByteArray(limit + 1)
            var total = 0
            while (total < buffer.size) {
                val read = input.read(buffer, total, buffer.size - total)
                if (read < 0) break
                total += read
            }
            val truncated = total > limit
            val size = if (truncated) limit else total
            for (index in 0 until size) {
                if (buffer[index] == 0.toByte()) return null
            }
            TextFileContent(String(buffer, 0, size, Charsets.UTF_8), truncated)
        }
    }

    fun exceedsStageLimit(size: Long): Boolean = size > STAGE_MAX_BYTES

    suspend fun exportToSharedStorage(file: File, name: String): File? = withContext(Dispatchers.IO) {
        if (!capabilities().isRoot) return@withContext null
        val executor = runCatching { environment()?.system }.getOrNull() ?: return@withContext null
        if (!isFile(file)) return@withContext null
        val token = UUID.randomUUID().toString().replace("-", "").take(8)
        val target = exportTarget(SHARED_EXPORT_DIRECTORY, token, name)
        val copied = runCatching {
            executor.run(exportCopyCommand(file, target), EXPORT_TIMEOUT_SECONDS, null)
        }.getOrNull()
        if (copied?.exitCode != 0 || !isFile(target)) return@withContext null
        runCatching {
            executor.run(exportPruneCommand(SHARED_EXPORT_DIRECTORY), EXPORT_PRUNE_TIMEOUT_SECONDS, null)
        }
        target
    }

    fun write(target: File, input: InputStream, limitBytes: Long): Boolean {
        val parent = target.parentFile ?: return false
        ensureDirectories(parent)
        val tmpTarget = File(parent, ".sora-write-${UUID.randomUUID().toString().replace("-", "").take(10)}.tmp")
        val copied = try {
            val wroteTmp = runCatching {
                fileSystem().sink(tmpTarget.absolutePath.toPath()).buffer().use { sink ->
                    val chunk = ByteArray(DEFAULT_BUFFER_SIZE)
                    var total = 0L
                    while (true) {
                        val read = input.read(chunk)
                        if (read < 0) break
                        total += read
                        if (total > limitBytes) throw IOException("attachment too large")
                        sink.write(chunk, 0, read)
                    }
                    true
                }
            }.getOrDefault(false)
            if (!wroteTmp) {
                false
            } else {
                rename(tmpTarget, target) || run {
                    delete(target)
                    rename(tmpTarget, target)
                }
            }
        } finally {
            delete(tmpTarget)
        }
        return copied
    }

    fun stage(file: File, name: String): File? {
        if (!isFile(file)) return null
        if (length(file) > STAGE_MAX_BYTES) return null
        stagingRoot.mkdirs()
        pruneStaging()
        val directory = File(stagingRoot, UUID.randomUUID().toString().replace("-", "").take(8))
        directory.mkdirs()
        val target = File(directory, sanitizeAttachmentName(name))
        val staged = runCatching {
            fileSystem().source(file.absolutePath.toPath()).buffer().use { source ->
                FileSystem.SYSTEM.sink(target.absolutePath.toPath()).buffer().use { sink ->
                    val buffer = Buffer()
                    var total = 0L
                    while (true) {
                        val read = source.read(buffer, STAGE_CHUNK)
                        if (read == -1L) break
                        total += read
                        sink.write(buffer, read)
                        if (total > STAGE_MAX_BYTES) throw IOException("attachment too large")
                    }
                    true
                }
            }
        }.getOrDefault(false)
        if (!staged) delete(target)
        return target.takeIf { staged }
    }

    fun delete(file: File): Boolean = runCatching { fileSystem().delete(file.absolutePath.toPath()) }.isSuccess

    fun mkdir(directory: File): Boolean {
        ensureDirectories(directory)
        return isDirectory(directory)
    }

    fun rename(source: File, target: File): Boolean = runCatching {
        target.parentFile?.let(::ensureDirectories)
        fileSystem().atomicMove(source.absolutePath.toPath(), target.absolutePath.toPath())
        true
    }.getOrDefault(false)

    private fun fileSystem(): FileSystem = hostEnvironment().current().files

    private fun ensureDirectories(directory: File) {
        val missing = ArrayDeque<File>()
        var current: File? = directory
        while (current != null && !isDirectory(current)) {
            missing.addFirst(current)
            current = current.parentFile
        }
        missing.forEach { runCatching { fileSystem().createDirectory(it.absolutePath.toPath()) } }
    }

    private fun pruneStaging() {
        val cutoff = System.currentTimeMillis() - STAGE_MAX_AGE_MS
        stagingRoot.listFiles()?.forEach { child ->
            if (child.lastModified() < cutoff) runCatching { child.deleteRecursively() }
        }
    }

    private companion object {
        const val STAGE_CHUNK = 64L * 1024L
        const val STAGE_MAX_BYTES = 2L * 1024L * 1024L * 1024L
        const val STAGE_MAX_AGE_MS = 60L * 60L * 1000L
        const val EXPORT_TIMEOUT_SECONDS = 1800L
        const val EXPORT_PRUNE_TIMEOUT_SECONDS = 120L
        const val ROOT_DD_TIMEOUT_SECONDS = 30L
        val ROOT_SU_BINARIES = listOf("su", "/system/bin/su", "/system/xbin/su", "/sbin/su", "/debug_ramdisk/su")
    }
}

internal const val SHARED_EXPORT_DIRECTORY = "/storage/emulated/0/Download/Sora"
internal const val EXPORT_MAX_AGE_MINUTES = 24L * 60L

internal fun exportTarget(root: String, token: String, name: String): File =
    File(File(root, token), sanitizeAttachmentName(name))

internal fun exportCopyCommand(source: File, target: File): String =
    "mkdir -p " + shellQuote(target.parentFile?.absolutePath.orEmpty()) +
        " && cp -f " + shellQuote(source.absolutePath) + " " + shellQuote(target.absolutePath)

internal fun exportPruneCommand(root: String): String =
    "find " + shellQuote(root) + " -mindepth 1 -maxdepth 1 -mmin +" + EXPORT_MAX_AGE_MINUTES +
        " -exec rm -rf {} +"

internal fun shellQuote(value: String): String =
    "'" + value.replace("'", "'\\''") + "'"

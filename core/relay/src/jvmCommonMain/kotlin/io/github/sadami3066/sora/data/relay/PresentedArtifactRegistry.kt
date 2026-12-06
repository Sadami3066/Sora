package io.github.sadami3066.sora.data.relay

import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.Base64

data class ArtifactFileStat(
    val isRegularFile: Boolean,
    val size: Long,
    val lastModified: Long,
)

interface ArtifactFileAccessor {
    fun canonicalPath(file: File): String?
    fun stat(file: File): ArtifactFileStat?
    fun readRange(file: File, offset: Long, length: Int): ByteArray?
}

object JvmArtifactFileAccessor : ArtifactFileAccessor {
    override fun canonicalPath(file: File): String? =
        runCatching { file.canonicalFile.path }.getOrNull()

    override fun stat(file: File): ArtifactFileStat? {
        if (!file.isFile || !file.canRead()) return null
        return ArtifactFileStat(
            isRegularFile = true,
            size = file.length(),
            lastModified = file.lastModified(),
        )
    }

    override fun readRange(file: File, offset: Long, length: Int): ByteArray? = runCatching {
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(offset)
            val data = ByteArray(length)
            var readTotal = 0
            while (readTotal < length) {
                val n = raf.read(data, readTotal, length - readTotal)
                if (n < 0) break
                readTotal += n
            }
            if (readTotal == length) data else data.copyOf(readTotal)
        }
    }.getOrNull()
}

internal data class RegisteredPresentedArtifact(
    val artifactId: String,
    val size: Long,
    val mime: String?,
    val name: String,
)

data class PresentedArtifactSnapshot(
    val name: String,
    val mime: String?,
    val bytes: ByteArray,
)

internal sealed interface ArtifactChunkOutcome {
    data class Ok(
        val dataBase64: String,
        val size: Long,
        val eof: Boolean,
        val mime: String?,
        val name: String,
    ) : ArtifactChunkOutcome

    data class Error(
        val code: String,
        val message: String,
    ) : ArtifactChunkOutcome
}

internal class PresentedArtifactRegistry(
    private val maxEntries: Int = MAX_ENTRIES,
    private val maxFileBytes: Long = MAX_FILE_BYTES,
    private val maxChunkBytes: Int = MAX_CHUNK_BYTES,
    private val fileAccessor: ArtifactFileAccessor = JvmArtifactFileAccessor,
) {
    private data class ArtifactKey(
        val botId: String,
        val artifactId: String,
    )

    private data class Entry(
        val file: File,
        val size: Long,
        val lastModified: Long,
        val mime: String?,
        val name: String,
    )

    private val lock = Any()
    private val entries = object : LinkedHashMap<ArtifactKey, Entry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<ArtifactKey, Entry>?): Boolean =
            size > maxEntries
    }

    fun register(
        botId: String,
        file: File,
        mime: String?,
        name: String?,
    ): RegisteredPresentedArtifact? {
        if (botId.isBlank()) return null
        val canonicalPath = fileAccessor.canonicalPath(file) ?: return null
        val canonical = File(canonicalPath)
        val stat = fileAccessor.stat(canonical) ?: return null
        if (!stat.isRegularFile) return null
        val size = stat.size
        if (size < 0L || size > maxFileBytes) return null
        val modified = stat.lastModified
        val resolvedName = name?.trim()?.takeIf { it.isNotEmpty() } ?: canonical.name.ifBlank { "artifact" }
        val resolvedMime = mime?.trim()?.takeIf { it.isNotEmpty() }
        val artifactId = artifactIdFor(botId, canonical.path, size, modified)
        synchronized(lock) {
            entries[ArtifactKey(botId, artifactId)] = Entry(
                file = canonical,
                size = size,
                lastModified = modified,
                mime = resolvedMime,
                name = resolvedName,
            )
        }
        return RegisteredPresentedArtifact(
            artifactId = artifactId,
            size = size,
            mime = resolvedMime,
            name = resolvedName,
        )
    }

    fun readChunk(
        botId: String,
        artifactId: String,
        offset: Long,
        length: Int,
    ): ArtifactChunkOutcome {
        if (offset < 0L) {
            return ArtifactChunkOutcome.Error("bad_request", "offset must be non-negative")
        }
        if (length < 1) {
            return ArtifactChunkOutcome.Error("bad_request", "length must be positive")
        }
        if (length > maxChunkBytes) {
            return ArtifactChunkOutcome.Error("payload_too_large", "chunk length exceeds $maxChunkBytes bytes")
        }
        val key = ArtifactKey(botId, artifactId)
        val entry = synchronized(lock) { entries[key] }
            ?: return ArtifactChunkOutcome.Error("not_found", "artifact $artifactId was not found")
        val current = fileAccessor.stat(entry.file)
        if (current == null ||
            !current.isRegularFile ||
            current.size != entry.size ||
            current.lastModified != entry.lastModified
        ) {
            synchronized(lock) { entries.remove(key) }
            return ArtifactChunkOutcome.Error("not_found", "artifact $artifactId is no longer available")
        }
        val clampedOffset = minOf(offset, entry.size)
        val available = (entry.size - clampedOffset).toInt().coerceAtMost(length)
        val buffer = if (available <= 0) {
            ByteArray(0)
        } else {
            fileAccessor.readRange(entry.file, clampedOffset, available)
                ?: return ArtifactChunkOutcome.Error("not_found", "artifact $artifactId could not be read")
        }
        val encoded = Base64.getEncoder().encodeToString(buffer)
        val eof = clampedOffset + buffer.size >= entry.size
        return ArtifactChunkOutcome.Ok(
            dataBase64 = encoded,
            size = entry.size,
            eof = eof,
            mime = entry.mime,
            name = entry.name,
        )
    }

    fun readFull(botId: String, artifactId: String): PresentedArtifactSnapshot? {
        val key = ArtifactKey(botId, artifactId)
        val entry = synchronized(lock) { entries[key] } ?: return null
        val current = fileAccessor.stat(entry.file)
        if (current == null ||
            !current.isRegularFile ||
            current.size != entry.size ||
            current.lastModified != entry.lastModified ||
            current.size > maxFileBytes
        ) {
            synchronized(lock) { entries.remove(key) }
            return null
        }
        val sizeInt = entry.size.toInt()
        val bytes = if (sizeInt == 0) {
            ByteArray(0)
        } else {
            fileAccessor.readRange(entry.file, 0L, sizeInt) ?: return null
        }
        return PresentedArtifactSnapshot(
            name = entry.name,
            mime = entry.mime,
            bytes = bytes,
        )
    }

    fun clear() {
        synchronized(lock) { entries.clear() }
    }

    private fun artifactIdFor(
        botId: String,
        path: String,
        size: Long,
        lastModified: Long,
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$botId:$path:$size:$lastModified".toByteArray(Charsets.UTF_8))
        val hex = StringBuilder(digest.size * 2)
        for (b in digest) {
            hex.append(Character.forDigit((b.toInt() ushr 4) and 0xF, 16))
            hex.append(Character.forDigit(b.toInt() and 0xF, 16))
        }
        return hex.substring(0, 32)
    }

    private companion object {
        private const val MAX_ENTRIES = 512
        private const val MAX_FILE_BYTES = 50L * 1024L * 1024L
        private const val MAX_CHUNK_BYTES = RelayFrames.MAX_FILE_CHUNK_BYTES
    }
}

internal object PresentedFileSafety {
    private val WIN_ABS_REGEX = Regex("^[A-Za-z]:[/\\\\].*")
    private val BLOCKED_SEGMENTS = setOf(".git", ".ssh", ".gnupg", ".aws", ".kube")
    private val BLOCKED_EXACT_NAMES = setOf(
        "auth.json",
        "relay.json",
        "relay.db",
        "relay.db-wal",
        "relay.db-shm",
        "secrets.json",
        "credentials.json",
        "id_rsa",
        "id_ed25519",
        "id_dsa",
        "id_ecdsa",
        ".env",
        ".netrc",
        ".npmrc",
        ".pypirc",
    )
    private val BLOCKED_EXTS = setOf(".pem", ".key", ".p12", ".pfx", ".jks", ".keystore")

    fun resolveSafePresentedFile(rawPath: String, cwd: String?): File? {
        val clean = if (rawPath.startsWith("file:", ignoreCase = true)) {
            val uri = runCatching { java.net.URI(rawPath) }.getOrNull() ?: return null
            if (!uri.scheme.equals("file", ignoreCase = true)) return null
            val authority = uri.authority
            if (!authority.isNullOrEmpty() && !authority.equals("localhost", ignoreCase = true)) return null
            uri.path?.takeIf { it.isNotBlank() } ?: return null
        } else {
            rawPath.trim()
        }
        if (clean.isEmpty() || '\u0000' in clean) return null
        if (clean.replace('\\', '/').split('/').any { it == ".." }) return null

        val isWinAbs = WIN_ABS_REGEX.matches(clean) || clean.startsWith("\\\\")
        val candidate = when {
            clean.startsWith("/workspace/") && !cwd.isNullOrBlank() ->
                File(cwd, clean.removePrefix("/workspace/"))
            clean.startsWith("/") || isWinAbs || File(clean).isAbsolute -> File(clean)
            !cwd.isNullOrBlank() -> File(cwd, clean.removePrefix("workspace/"))
            else -> return null
        }
        val targetCanon = resolveCanonicalWithAncestor(candidate) ?: return null
        if (!isSafeCanonicalFile(targetCanon)) return null
        return targetCanon
    }

    fun isSafeCanonicalFile(canon: File): Boolean {
        val norm = canon.path.replace('\\', '/').lowercase(java.util.Locale.US)
        if ('\u0000' in norm) return false
        val segments = norm.split('/').filter { it.isNotEmpty() }
        if (segments.any { it in BLOCKED_SEGMENTS || it == ".." }) return false
        val name = canon.name.lowercase(java.util.Locale.US)
        if (name in BLOCKED_EXACT_NAMES) return false
        if (name.startsWith(".env.") || name.contains("credentials")) return false
        if (BLOCKED_EXTS.any { name.endsWith(it) }) return false
        return true
    }
}

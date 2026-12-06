package io.github.sadami3066.sora.runtime

import java.io.File
import java.io.RandomAccessFile
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Shared JSONL history operations used for single-session turn rewind (truncating before a
 * 0-based user turn) and summarizing archived JSONL session files.
 */
object SessionJsonlHistoryOps {
    internal const val SORA_DISPATCH_PREFIX = "[From Sora]"
    internal const val GROUP_DISPATCH_PREFIX = "[Group Message]"
    internal const val BOT_UPDATE_PREFIX = "[Bot update]"

    internal fun stripDispatchPrefix(trimmedStart: String): String = when {
        trimmedStart.startsWith(SORA_DISPATCH_PREFIX) ->
            trimmedStart.removePrefix(SORA_DISPATCH_PREFIX).trimStart('\n', '\r', ' ')
        trimmedStart.startsWith(GROUP_DISPATCH_PREFIX) -> {
            val nl = trimmedStart.indexOf('\n')
            if (nl >= 0) trimmedStart.substring(nl + 1).trimStart('\n', '\r', ' ')
            else trimmedStart.removePrefix(GROUP_DISPATCH_PREFIX).trimStart()
        }
        else -> trimmedStart
    }
    const val MAX_PREVIEW_CHARS = 120
    private const val PREVIEW_TAIL_BYTES = 24 * 1024L
    private val WHITESPACE_RE = Regex("\\s+")
    private val lineJson = Json { ignoreUnknownKeys = true }

    data class ArchiveDigest(
        val messageCount: Int,
        val preview: String,
    )

    private fun parseLineObject(line: String): JsonObject? =
        runCatching { lineJson.parseToJsonElement(line).jsonObject }.getOrNull()

    private fun collectOmittedEntryIds(parsed: List<JsonObject?>): Set<String> {
        val omitted = HashSet<String>()
        for (obj in parsed) {
            if (obj == null) continue
            if ((obj["type"] as? JsonPrimitive)?.contentOrNull != "context_edit") continue
            val replacement = obj["replacement"]
            if (replacement == null || replacement is JsonNull) {
                val targetId = (obj["targetId"] as? JsonPrimitive)?.contentOrNull
                if (!targetId.isNullOrBlank()) {
                    omitted.add(targetId)
                }
            }
        }
        return omitted
    }

    private fun extractUserMessageText(msg: JsonObject): String {
        val content = msg["content"] ?: return ""
        return when (content) {
            is JsonPrimitive -> content.contentOrNull.orEmpty()
            is JsonArray -> content.mapNotNull { block ->
                val bObj = block as? JsonObject ?: return@mapNotNull null
                if ((bObj["type"] as? JsonPrimitive)?.contentOrNull == "text") {
                    (bObj["text"] as? JsonPrimitive)?.contentOrNull
                } else {
                    null
                }
            }.joinToString("\n")
            else -> ""
        }
    }

    private fun isVisibleUserMessage(obj: JsonObject?, omittedEntryIds: Set<String>): Boolean {
        if (obj == null) return false
        if ((obj["type"] as? JsonPrimitive)?.contentOrNull != "message") return false
        val entryId = (obj["id"] as? JsonPrimitive)?.contentOrNull
        if (entryId != null && entryId in omittedEntryIds) return false
        val msg = obj["message"] as? JsonObject ?: return false
        if ((msg["role"] as? JsonPrimitive)?.contentOrNull != "user") return false
        val content = msg["content"] ?: return false
        val text = extractUserMessageText(msg)
        if (text.trimStart().startsWith(BOT_UPDATE_PREFIX)) return false
        val hasBlocks = (content as? JsonArray)?.isNotEmpty() == true
        return text.isNotBlank() || hasBlocks
    }

    fun isUserMessageEntry(line: String): Boolean =
        isVisibleUserMessage(parseLineObject(line), emptySet())

    fun hasUserTurnAtIndex(file: File, targetTurnIndex: Int): Boolean {
        if (!file.isFile || targetTurnIndex < 0) return false
        val lines = file.readLines(Charsets.UTF_8).filter { it.isNotBlank() }
        val parsed = lines.map(::parseLineObject)
        val omitted = collectOmittedEntryIds(parsed)
        var seenUsers = 0
        for (obj in parsed) {
            if (isVisibleUserMessage(obj, omitted)) {
                if (seenUsers == targetTurnIndex) return true
                seenUsers++
            }
        }
        return false
    }

    fun normalizePreviewText(raw: String, maxChars: Int = MAX_PREVIEW_CHARS): String {
        val clean = stripDispatchPrefix(raw.trim())
            .trim()
            .replace(WHITESPACE_RE, " ")
        if (clean.isEmpty()) return ""
        return if (clean.length <= maxChars) clean else clean.take(maxChars - 1).trimEnd() + "…"
    }

    private fun extractMessageTextForPreview(msg: JsonObject): String {
        val content = msg["content"] ?: return ""
        return when (content) {
            is JsonPrimitive -> content.contentOrNull.orEmpty()
            is JsonArray -> content.mapNotNull { block ->
                val bObj = block as? JsonObject ?: return@mapNotNull null
                if ((bObj["type"] as? JsonPrimitive)?.contentOrNull == "text") {
                    (bObj["text"] as? JsonPrimitive)?.contentOrNull
                } else {
                    null
                }
            }.joinToString(" ")
            else -> ""
        }
    }

    private fun parseEntryTimestampMs(obj: JsonObject, msg: JsonObject, fallbackMs: Long): Long {
        fun parsePrimitive(elem: kotlinx.serialization.json.JsonElement?): Long? {
            val prim = elem as? JsonPrimitive ?: return null
            val asLong = prim.contentOrNull?.toLongOrNull()
            if (asLong != null && asLong > 0L) return asLong
            val raw = prim.contentOrNull?.trim().orEmpty()
            if (raw.isEmpty()) return null
            return runCatching { Instant.parse(raw).toEpochMilli() }.getOrNull()?.takeIf { it > 0L }
        }
        return parsePrimitive(msg["timestamp"])
            ?: parsePrimitive(obj["timestamp"])
            ?: fallbackMs
    }

    /**
     * Reads only the tail of [file] (at most 24 KB) to return the newest user/assistant text snippet.
     */
    fun readLastMessagePreview(file: File): BotMessagePreview? {
        if (!file.isFile) return null
        val fileLen = runCatching { file.length() }.getOrDefault(0L)
        if (fileLen <= 0L) return null
        val fallbackTs = runCatching { file.lastModified() }.getOrDefault(0L)
        val tailText = runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val start = maxOf(0L, fileLen - PREVIEW_TAIL_BYTES)
                raf.seek(start)
                val size = (fileLen - start).toInt()
                val buf = ByteArray(size)
                raf.readFully(buf)
                val raw = String(buf, Charsets.UTF_8)
                if (start > 0L) {
                    val nl = raw.indexOf('\n')
                    if (nl >= 0 && nl + 1 < raw.length) raw.substring(nl + 1) else ""
                } else {
                    raw
                }
            }
        }.getOrDefault("")
        if (tailText.isEmpty()) return null
        val lines = tailText.lineSequence().filter { it.isNotBlank() }.toList()
        if (lines.isEmpty()) return null
        val parsed = lines.map(::parseLineObject)
        val omitted = collectOmittedEntryIds(parsed)
        for (i in parsed.indices.reversed()) {
            val obj = parsed[i] ?: continue
            if ((obj["type"] as? JsonPrimitive)?.contentOrNull != "message") continue
            val entryId = (obj["id"] as? JsonPrimitive)?.contentOrNull
            if (entryId != null && entryId in omitted) continue
            val msg = obj["message"] as? JsonObject ?: continue
            val role = (msg["role"] as? JsonPrimitive)?.contentOrNull ?: continue
            if (role != "user" && role != "assistant") continue
            val rawText = extractMessageTextForPreview(msg)
            if (role == "user" && rawText.trimStart().startsWith(BOT_UPDATE_PREFIX)) continue
            val clean = normalizePreviewText(rawText)
            if (clean.isEmpty()) continue
            val ts = parseEntryTimestampMs(obj, msg, fallbackTs)
            return BotMessagePreview(text = clean, timestamp = ts)
        }
        return null
    }

    fun summarizeArchiveFile(file: File): ArchiveDigest {
        if (!file.isFile) return ArchiveDigest(0, "")
        val lines = runCatching { file.readLines(Charsets.UTF_8) }.getOrDefault(emptyList())
        if (lines.isEmpty()) return ArchiveDigest(0, "")
        val parsed = lines.asSequence().filter { it.isNotBlank() }.map(::parseLineObject).toList()
        val omitted = collectOmittedEntryIds(parsed)
        var count = 0
        var preview = ""
        for (obj in parsed) {
            if (obj == null) continue
            if ((obj["type"] as? JsonPrimitive)?.contentOrNull != "message") continue
            val entryId = (obj["id"] as? JsonPrimitive)?.contentOrNull
            if (entryId != null && entryId in omitted) continue
            val msg = obj["message"] as? JsonObject ?: continue
            val role = (msg["role"] as? JsonPrimitive)?.contentOrNull
            if (role == "user") {
                val rawText = extractUserMessageText(msg).trim()
                if (rawText.startsWith(BOT_UPDATE_PREFIX)) continue
                count++
                if (preview.isEmpty()) {
                    val clean = stripDispatchPrefix(rawText)
                        .trim()
                        .replace(Regex("\\s+"), " ")
                    if (clean.isNotEmpty()) {
                        preview = if (clean.length <= 64) clean else clean.take(64) + "…"
                    }
                }
            } else if (role == "assistant") {
                count++
            }
        }
        return ArchiveDigest(messageCount = count, preview = preview)
    }

    /**
     * Atomically truncates [file] right before the 0-based user message at [targetTurnIndex].
     * Writes a reversible `<name>.pre-rewind.bak` sibling backup before swapping.
     * Returns `true` when [targetTurnIndex] existed and the file was updated.
     */
    fun truncateBeforeUserTurn(file: File, targetTurnIndex: Int): Boolean {
        if (!file.isFile || targetTurnIndex < 0) return false
        val lines = file.readLines(Charsets.UTF_8).filter { it.isNotBlank() }
        if (lines.isEmpty()) return false
        val parsed = lines.map(::parseLineObject)
        val omitted = collectOmittedEntryIds(parsed)
        var seenUsers = 0
        var foundTarget = false
        val kept = ArrayList<String>(lines.size)
        for (i in lines.indices) {
            if (isVisibleUserMessage(parsed[i], omitted)) {
                if (seenUsers >= targetTurnIndex) {
                    foundTarget = true
                    break
                }
                seenUsers++
            }
            kept.add(lines[i])
        }
        if (!foundTarget) return false
        runCatching {
            val bak = File(file.parentFile, "${file.name}.pre-rewind.bak")
            Files.copy(file.toPath(), bak.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        val parent = file.parentFile ?: return false
        val tmp = Files.createTempFile(parent.toPath(), ".truncate.", ".tmp")
        try {
            val payload = if (kept.isEmpty()) "" else kept.joinToString("\n") + "\n"
            tmp.toFile().writeText(payload, Charsets.UTF_8)
            try {
                Files.move(
                    tmp,
                    file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tmp, file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            runCatching { Files.deleteIfExists(tmp) }
        }
        return true
    }
}

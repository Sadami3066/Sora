package io.github.sadami3066.sora.runtime

import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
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
    internal const val BOT_UPDATE_PREFIX = "[Bot update]"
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
                    val clean = rawText
                        .removePrefix(SORA_DISPATCH_PREFIX)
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

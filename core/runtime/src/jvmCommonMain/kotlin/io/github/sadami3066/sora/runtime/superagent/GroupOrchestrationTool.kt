package io.github.sadami3066.sora.runtime.superagent

import io.github.sadami3066.sora.runtime.BotBlueprint
import io.github.sadami3066.sora.runtime.ProjectGroup
import io.github.sadami3066.sora.runtime.SuperRuntime
import io.github.sadami3066.sora.sdk.coding.tools.CodingTool
import io.github.sadami3066.sora.sdk.coding.tools.textResult
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

private const val GROUP_ACTION_LIST = "list"
private const val GROUP_ACTION_SEND = "send"
private const val GROUP_ACTION_INSPECT = "inspect"
private const val GROUP_ACTION_STOP = "stop"

private const val DEFAULT_GROUP_INSPECT_TAIL = 10
private const val MAX_GROUP_INSPECT_TAIL = 30
private const val MAX_GROUP_TEXT_PREVIEW = 320

private val GROUP_TIME_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())

private val GROUP_ACTION_ENUM = buildJsonArray {
    add(JsonPrimitive(GROUP_ACTION_LIST))
    add(JsonPrimitive(GROUP_ACTION_SEND))
    add(JsonPrimitive(GROUP_ACTION_INSPECT))
    add(JsonPrimitive(GROUP_ACTION_STOP))
}

private val groupToolParameters: JsonObject = buildJsonObject {
    put("type", "object")
    putJsonObject("properties") {
        putJsonObject("action") {
            put("type", "string")
            put("enum", GROUP_ACTION_ENUM)
            put("description", "list, send, inspect, or stop")
        }
        putJsonObject("group") {
            put("type", "string")
            put("description", "Target team (group) id or display name from <available_groups>")
        }
        putJsonObject("message") {
            put("type", "string")
            put("description", "Task or message to post to the team (action=send)")
        }
        putJsonObject("mentions") {
            put("type", "array")
            putJsonObject("items") { put("type", "string") }
            put("description", "Optional subset of member bot refs/names/ids to address on send; omit to broadcast to all members")
        }
        putJsonObject("attachments") {
            put("type", "array")
            putJsonObject("items") { put("type", "string") }
            put("description", "Optional local file paths or bot-artifact:// URIs to attach on send")
        }
        putJsonObject("tail") {
            put("type", "integer")
            put("minimum", 1)
            put("maximum", MAX_GROUP_INSPECT_TAIL)
            put("default", DEFAULT_GROUP_INSPECT_TAIL)
            put("description", "How many recent group messages to return on inspect (default 10)")
        }
    }
    put("required", buildJsonArray { add(JsonPrimitive("action")) })
    put("additionalProperties", false)
}

fun groupOrchestrationTool(
    gateway: GroupSuperGateway,
    blueprintsProvider: () -> List<BotBlueprint> = { emptyList() },
    selfDeviceIdProvider: () -> String = { SuperRuntime.DEFAULT_LOCAL_DEVICE_ID },
): CodingTool = CodingTool(
    name = "group",
    description =
        "Coordinate multi-bot teams (groups) listed in <available_groups>: list teams, send tasks (broadcast or @mentions), inspect recent messages & replies, or stop running turns.",
    parameters = groupToolParameters,
    label = "Team dispatch",
    execute = { _, arguments, signal, _ ->
        signal?.throwIfAborted()
        val action = arguments.requiredGroupString("action").lowercase(Locale.ROOT)
        when (action) {
            GROUP_ACTION_LIST -> {
                val query = arguments.optionalGroupString("group")
                val all = gateway.currentGroups()
                val groups = if (query == null) {
                    all
                } else {
                    listOfNotNull(findGroupByQuery(all, query))
                }
                textResult(formatGroupList(groups, blueprintsProvider(), selfDeviceIdProvider()))
            }

            GROUP_ACTION_SEND -> {
                val groupQuery = arguments.requiredGroupString("group")
                val message = arguments.optionalGroupString("message").orEmpty()
                val attachments = arguments.optionalGroupStringList("attachments")
                if (message.isEmpty() && attachments.isEmpty()) {
                    throw IllegalArgumentException("send requires a non-empty 'message' or 'attachments'")
                }
                val groups = gateway.currentGroups()
                val group = findGroupByQuery(groups, groupQuery)
                    ?: throw IllegalArgumentException("Team '$groupQuery' was not found.")
                if (!group.enabledInSuper) {
                    throw IllegalStateException(
                        "Team '${group.name}' (${group.id}) is disabled for Sora dispatch. Enable it in Sora Team or Team Settings.",
                    )
                }
                if (group.memberBotRefs.isEmpty()) {
                    throw IllegalStateException("Team '${group.name}' (${group.id}) has no member bots.")
                }
                val mentions = arguments.optionalGroupStringList("mentions")
                val result = gateway.sendToGroup(
                    groupQuery = group.id,
                    message = message,
                    mentionBotQueries = mentions,
                    attachmentPaths = attachments,
                )
                val targetDesc = if (result.isBroadcast) {
                    "broadcast to all ${result.targetBotRefs.size} members"
                } else {
                    "targeted ${result.targetBotRefs.joinToString(", ")}"
                }
                textResult(
                    "Dispatched to team '${result.group.name}' (${result.group.id}) | messageId=${result.messageId} | $targetDesc. " +
                        "Replies arrive asynchronously; use group(action=inspect, group=\"${result.group.id}\") to read team progress and outputs.",
                )
            }

            GROUP_ACTION_INSPECT -> {
                val groupQuery = arguments.requiredGroupString("group")
                val tail = (arguments.groupIntArg("tail") ?: DEFAULT_GROUP_INSPECT_TAIL)
                    .coerceIn(1, MAX_GROUP_INSPECT_TAIL)
                val result = gateway.inspectGroup(groupQuery, tail)
                textResult(formatGroupInspect(result))
            }

            GROUP_ACTION_STOP -> {
                val groupQuery = arguments.requiredGroupString("group")
                val stopped = gateway.stopGroup(groupQuery)
                textResult("Stopped $stopped active/queued turn(s) in team '$groupQuery'.")
            }

            else -> throw IllegalArgumentException("Unsupported action '$action' for group tool")
        }
    },
)

private fun formatGroupList(
    groups: List<ProjectGroup>,
    blueprints: List<BotBlueprint>,
    selfDeviceId: String,
): String {
    val enabled = groups.filter { it.enabledInSuper }
    if (enabled.isEmpty()) {
        val disabledCount = groups.count { !it.enabledInSuper }
        return if (disabledCount > 0) {
            "No teams are enabled for Sora dispatch ($disabledCount disabled in Sora Team)."
        } else {
            "No teams exist yet."
        }
    }
    val botsByRef = blueprints.associateBy { it.ref }
    return buildString {
        append("Enabled Teams (${enabled.size}):\n")
        enabled.forEach { grp ->
            append("\n- ").append(grp.name).append(" | id=").append(grp.id)
            grp.workingDir?.let { wd ->
                append(" | cwd=").append(wd.path).append(" (device=").append(wd.deviceId).append(")")
            }
            if (grp.projectBrief.isNotBlank()) {
                append("\n  brief: ").append(grp.projectBrief.trim().take(240))
            }
            append("\n  members (${grp.memberBotRefs.size}): ")
            if (grp.memberBotRefs.isEmpty()) {
                append("none")
            } else {
                append(
                    grp.memberBotRefs.joinToString("; ") { ref ->
                        val canonical = SuperRuntime.toCanonicalBotRef(ref, selfDeviceId)
                        val bp = botsByRef[ref] ?: botsByRef[canonical]
                        if (bp != null) {
                            "${bp.name} [$ref, ${if (bp.online) "online" else "offline"}${if (bp.busy) ", busy" else ""}]"
                        } else {
                            ref
                        }
                    },
                )
            }
        }
    }.trimEnd()
}

private fun formatGroupInspect(result: GroupSuperInspectResult): String = buildString {
    val grp = result.group
    append("Team: ").append(grp.name).append(" (").append(grp.id).append(")")
    append(" | enabled=").append(if (grp.enabledInSuper) "yes" else "no")
    grp.workingDir?.let { wd ->
        append(" | cwd=").append(wd.path).append(" (").append(wd.deviceId).append(")")
    }
    append('\n')
    if (result.recentMessages.isEmpty()) {
        append("\n(No messages in this team yet.)")
        return@buildString
    }
    append("\nRecent messages (${result.recentMessages.size}):\n")
    result.recentMessages.forEach { msg ->
        val ts = if (msg.createdAt > 0L) " [${GROUP_TIME_FORMATTER.format(Instant.ofEpochMilli(msg.createdAt))}]" else ""
        val scopeLabel = if (msg.isBroadcast) "broadcast" else msg.targetBotRefs.joinToString(",")
        append("\n[user$ts | $scopeLabel] ").append(msg.text.trim().take(MAX_GROUP_TEXT_PREVIEW)).append('\n')
        msg.replies.forEach { reply ->
            val rStatus = reply.status.wireValue()
            val body = reply.text.trim().take(MAX_GROUP_TEXT_PREVIEW)
            append("  - ").append(reply.botName).append(" (").append(reply.botRef).append(") [").append(rStatus).append(']')
            if (body.isNotEmpty()) {
                append(": ").append(body)
            } else if (!reply.error.isNullOrBlank()) {
                append(": error=").append(reply.error?.take(180))
            }
            append('\n')
        }
    }
}.trimEnd()

private fun JsonObject.requiredGroupString(name: String): String =
    optionalGroupString(name) ?: throw IllegalArgumentException("Missing required argument: $name")

private fun JsonObject.optionalGroupString(name: String): String? =
    (this[name] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

private fun JsonObject.groupIntArg(name: String): Int? =
    (this[name] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()

private fun JsonObject.optionalGroupStringList(name: String): List<String> =
    (this[name] as? JsonArray).orEmpty()
        .mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }

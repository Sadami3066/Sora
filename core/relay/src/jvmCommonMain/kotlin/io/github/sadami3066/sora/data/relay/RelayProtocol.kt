package io.github.sadami3066.sora.data.relay

import io.github.sadami3066.sora.runtime.GroupFeedPage
import io.github.sadami3066.sora.runtime.GroupMessage
import io.github.sadami3066.sora.runtime.GroupReply
import io.github.sadami3066.sora.runtime.GroupStore
import io.github.sadami3066.sora.runtime.GroupWorkingDir
import io.github.sadami3066.sora.runtime.ProjectGroup
import java.net.URLEncoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

internal object RelayProtocol {
    fun enrollRequest(
        deviceName: String,
        platform: String,
        appVersion: String,
        pairCode: String?,
        loginSecret: String?,
        installId: String = "sora-install-default",
    ): String = buildJsonObject {
        put("deviceName", deviceName)
        put("platform", platform)
        put("appVersion", appVersion)
        put("installId", installId)
        if (!pairCode.isNullOrBlank()) put("pairCode", pairCode)
        if (!loginSecret.isNullOrBlank()) put("loginSecret", loginSecret)
    }.toString()

    fun renameDeviceRequest(name: String): String = buildJsonObject {
        put("name", name)
    }.toString()

    fun setSuperHostRequest(targetDeviceId: String, expectedEpoch: Long?): String = buildJsonObject {
        put("targetDeviceId", targetDeviceId)
        if (expectedEpoch != null && expectedEpoch >= 1L) put("expectedEpoch", expectedEpoch)
    }.toString()

    fun superHostUrl(origin: String): String =
        origin.trimEnd('/') + "/v1/super/host"

    fun superSnapshotUrl(origin: String): String =
        origin.trimEnd('/') + "/v1/super/snapshot"

    fun profileUrl(origin: String): String =
        origin.trimEnd('/') + "/v1/profile"

    fun updateUserProfileRequest(
        nickname: String?,
        avatarDataUrl: String?,
        clearAvatar: Boolean,
        updatedAt: Long?,
    ): String = buildJsonObject {
        if (nickname != null) put("nickname", nickname.trim().take(64))
        when {
            clearAvatar -> put("avatarDataUrl", "")
            avatarDataUrl != null -> put("avatarDataUrl", avatarDataUrl)
        }
        if (updatedAt != null && updatedAt > 0L) put("updatedAt", updatedAt)
    }.toString()

    fun parseUserProfileResponse(body: String): RelayUserProfile? {
        val json = parseObject(body) ?: return null
        return RelayFrames.parseUserProfile(json["profile"])
    }

    fun parseSuperHostResponse(body: String): RelaySuperHostInfo? {
        val json = parseObject(body) ?: return null
        return RelayFrames.parseSuperHostInfo(json["superHost"])
    }

    fun parseSuperSnapshotPushResponse(body: String): RelaySuperSnapshotResult? {
        val json = parseObject(body) ?: return null
        val epoch = json["epoch"]?.jsonPrimitive?.longOrNull ?: return null
        val revision = json["revision"]?.jsonPrimitive?.longOrNull ?: return null
        val updatedAt = json["updatedAt"]?.jsonPrimitive?.longOrNull ?: 0L
        val sha = json.string("sha256").orEmpty()
        return RelaySuperSnapshotResult(epoch = epoch, revision = revision, updatedAt = updatedAt, sha256 = sha)
    }

    fun memoryPushUrl(origin: String): String =
        origin.trimEnd('/') + "/v3/memory/push"

    fun memoryPullUrl(origin: String, since: Long, limit: Int): String =
        origin.trimEnd('/') + "/v3/memory/pull?since=${since.coerceAtLeast(0L)}&limit=${limit.coerceAtLeast(1)}"

    fun memoryConsolidationLeaseUrl(origin: String, leaseId: String? = null): String {
        val base = origin.trimEnd('/') + "/v3/memory/consolidation-lease"
        val cleanLease = leaseId?.trim()?.takeIf { it.isNotEmpty() } ?: return base
        return "$base?leaseId=${URLEncoder.encode(cleanLease, "UTF-8")}"
    }

    fun parseEnrollment(body: String): RelayEnrollment? {
        val json = parseObject(body) ?: return null
        val deviceId = json.string("deviceId") ?: return null
        val token = json.string("token") ?: return null
        val accountId = json.string("accountId") ?: return null
        return RelayEnrollment(
            deviceId = deviceId,
            token = token,
            accountId = accountId,
            entries = parseEntries(json["entries"]),
            fingerprint = RelayPairingLink.normalizeFingerprint(json.string("fingerprint")),
        )
    }

    fun parsePairCode(body: String): RelayPairCode? {
        val json = parseObject(body) ?: return null
        val code = json.string("code") ?: return null
        val expiresAt = json["expiresAt"]?.jsonPrimitive?.longOrNull ?: return null
        return RelayPairCode(
            code = code,
            expiresAt = expiresAt,
            entries = parseEntries(json["entries"]),
            fingerprint = RelayPairingLink.normalizeFingerprint(json.string("fingerprint")),
        )
    }

    fun parseErrorCode(body: String): String? {
        val json = parseObject(body) ?: return null
        return json.string("code")
    }

    fun parseErrorMessage(body: String): String? {
        val json = parseObject(body) ?: return null
        return json.string("message") ?: json.string("code")
    }

    private fun parseEntries(element: JsonElement?): List<RelayEntry> {
        if (element !is JsonArray) return emptyList()
        return element.mapNotNull { entry ->
            if (entry !is JsonObject) return@mapNotNull null
            val origin = entry.string("origin") ?: return@mapNotNull null
            val kind = when (entry.string("kind")) {
                "lan" -> RelayEntryKind.Lan
                "public" -> RelayEntryKind.Public
                else -> null
            } ?: return@mapNotNull null
            RelayEntry(kind = kind, origin = origin)
        }
    }

    private fun parseObject(body: String): JsonObject? {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return null
        return runCatching { Json.parseToJsonElement(trimmed).jsonObject }.getOrNull()
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotEmpty() }

    private fun encodePathSegment(raw: String): String =
        URLEncoder.encode(raw, "UTF-8").replace("+", "%20")

    fun groupsUrl(origin: String): String =
        origin.trimEnd('/') + "/v1/groups"

    fun groupUrl(origin: String, groupId: String): String =
        origin.trimEnd('/') + "/v1/groups/${encodePathSegment(groupId)}"

    fun groupMembersUrl(origin: String, groupId: String): String =
        groupUrl(origin, groupId) + "/members"

    fun groupMemberUrl(origin: String, groupId: String, botRef: String): String =
        groupMembersUrl(origin, groupId) + "/${encodePathSegment(botRef)}"

    fun groupMessagesUrl(origin: String, groupId: String, limit: Int? = null, beforeSeq: Long? = null): String {
        val base = groupUrl(origin, groupId) + "/messages"
        val params = buildList {
            if (limit != null) add("limit=${limit.coerceIn(1, 100)}")
            if (beforeSeq != null) add("before=$beforeSeq")
        }
        return if (params.isEmpty()) base else "$base?${params.joinToString("&")}"
    }

    fun groupReplyUrl(origin: String, groupId: String, messageId: String, botRef: String): String =
        groupUrl(origin, groupId) + "/messages/${encodePathSegment(messageId)}/replies/${encodePathSegment(botRef)}"

    fun createGroupRequest(
        id: String?,
        name: String,
        projectBrief: String,
        workingDir: GroupWorkingDir?,
        memberBotRefs: List<String>,
        enabledInSuper: Boolean = true,
    ): String = buildJsonObject {
        id?.trim()?.takeIf { it.isNotEmpty() }?.let { put("id", it) }
        put("name", name)
        put("projectBrief", projectBrief)
        if (workingDir != null) {
            put(
                "workingDir",
                buildJsonObject {
                    put("deviceId", workingDir.deviceId)
                    put("path", workingDir.path)
                },
            )
        }
        put("memberBotRefs", buildJsonArray { memberBotRefs.forEach { add(JsonPrimitive(it)) } })
        put("enabledInSuper", enabledInSuper)
    }.toString()

    fun updateGroupRequest(
        name: String?,
        projectBrief: String?,
        workingDir: GroupWorkingDir?,
        clearWorkingDir: Boolean,
        enabledInSuper: Boolean? = null,
    ): String = buildJsonObject {
        if (name != null) put("name", name)
        if (projectBrief != null) put("projectBrief", projectBrief)
        if (enabledInSuper != null) put("enabledInSuper", enabledInSuper)
        when {
            clearWorkingDir -> put("workingDir", JsonNull)
            workingDir != null -> put(
                "workingDir",
                buildJsonObject {
                    put("deviceId", workingDir.deviceId)
                    put("path", workingDir.path)
                },
            )
        }
    }.toString()

    fun inviteGroupMembersRequest(botRefs: List<String>): String = buildJsonObject {
        put("botRefs", buildJsonArray { botRefs.forEach { add(JsonPrimitive(it)) } })
    }.toString()

    fun createGroupMessageRequest(message: GroupMessage): String = buildJsonObject {
        if (message.id.isNotBlank()) put("id", message.id)
        put("text", message.text)
        put("images", buildJsonArray {
            message.images.forEach { img ->
                add(
                    buildJsonObject {
                        put("data", img.data)
                        put("mimeType", img.mimeType)
                        img.name?.let { put("name", it) }
                    },
                )
            }
        })
        if (message.attachments.isNotEmpty()) {
            put("attachments", buildJsonArray {
                message.attachments.forEach { att ->
                    add(
                        buildJsonObject {
                            put("id", att.id)
                            put("name", att.name)
                            put("mimeType", att.mimeType)
                            put("size", att.size)
                            put("sha256", att.sha256)
                            put("sourceDeviceId", att.sourceDeviceId)
                            put("sourcePath", att.sourcePath)
                            put("kind", att.kind)
                            if (att.stagedDevices.isNotEmpty()) {
                                put("stagedDevices", buildJsonObject {
                                    att.stagedDevices.forEach { (k, v) -> put(k, v) }
                                })
                            }
                        },
                    )
                }
            })
        }
        put("targetBotRefs", buildJsonArray { message.targetBotRefs.forEach { add(JsonPrimitive(it)) } })
        put("isBroadcast", message.isBroadcast)
        put("initialReplies", buildJsonArray {
            message.replies.forEach { r ->
                add(
                    buildJsonObject {
                        put("botRef", r.botRef)
                        put("botName", r.botName)
                        put("botAvatar", r.botAvatar?.let(::JsonPrimitive) ?: JsonNull)
                        put("deviceId", r.deviceId)
                        put("status", r.status.wireValue())
                        put("error", r.error?.let(::JsonPrimitive) ?: JsonNull)
                    },
                )
            }
        })
    }.toString()

    fun upsertGroupReplyRequest(reply: GroupReply): String = buildJsonObject {
        put("botName", reply.botName)
        put("botAvatar", reply.botAvatar?.let(::JsonPrimitive) ?: JsonNull)
        put("deviceId", reply.deviceId)
        put("sessionId", reply.sessionId?.let(::JsonPrimitive) ?: JsonNull)
        put("runId", reply.runId?.let(::JsonPrimitive) ?: JsonNull)
        put("status", reply.status.wireValue())
        put("text", reply.text)
        put("cards", buildJsonArray { reply.cards.forEach { add(it) } })
        put(
            "pendingQuestion",
            reply.pendingQuestion?.let {
                Json.encodeToJsonElement(io.github.sadami3066.sora.runtime.GroupReplyQuestion.serializer(), it)
            } ?: JsonNull,
        )
        put("error", reply.error?.let(::JsonPrimitive) ?: JsonNull)
        if (reply.updatedAt > 0L) put("updatedAt", reply.updatedAt)
        put("attempt", reply.attempt)
        put("revision", reply.revision)
        put("stage", reply.stage?.let(::JsonPrimitive) ?: JsonNull)
    }.toString()

    fun parseGroupListResponse(body: String): List<ProjectGroup>? {
        val json = parseObject(body) ?: return null
        val arr = json["groups"] as? JsonArray ?: return null
        return RelayFrames.parseGroupsArray(arr)
    }

    fun parseGroupMutationResponse(body: String): RelayGroupMutationResult? {
        val json = parseObject(body) ?: return null
        val grpObj = json["group"] as? JsonObject ?: return null
        val grp = GroupStore.decodeGroup(grpObj) ?: return null
        val groups = (json["groups"] as? JsonArray)?.let(RelayFrames::parseGroupsArray)
        return RelayGroupMutationResult(group = grp, groups = groups)
    }

    fun parseGroupFeedPageResponse(body: String): GroupFeedPage? {
        val json = parseObject(body) ?: return null
        val arr = json["messages"] as? JsonArray ?: return null
        val msgs = arr.mapNotNull { el -> (el as? JsonObject)?.let(GroupStore::decodeMessage) }
        val hasMore = json["hasMore"]?.jsonPrimitive?.booleanOrNull ?: false
        val nextBefore = json["nextBefore"]?.jsonPrimitive?.longOrNull
        return GroupFeedPage(messages = msgs, hasMore = hasMore, nextBefore = nextBefore)
    }

    fun parseGroupMessageResponse(body: String): GroupMessage? {
        val json = parseObject(body) ?: return null
        val obj = json["message"] as? JsonObject ?: return null
        return GroupStore.decodeMessage(obj)
    }

    fun parseGroupReplyResponse(body: String): GroupReply? {
        val json = parseObject(body) ?: return null
        val obj = json["reply"] as? JsonObject ?: return null
        return GroupStore.decodeReply(obj)
    }
}

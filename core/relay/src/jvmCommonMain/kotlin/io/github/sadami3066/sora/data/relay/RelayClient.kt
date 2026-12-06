package io.github.sadami3066.sora.data.relay

import io.github.sadami3066.sora.runtime.GroupFeedPage
import io.github.sadami3066.sora.runtime.GroupMessage
import io.github.sadami3066.sora.runtime.GroupReply
import io.github.sadami3066.sora.runtime.GroupWorkingDir
import io.github.sadami3066.sora.runtime.ProjectGroup
import java.io.IOException
import javax.net.ssl.SSLException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class RelayClient(
    private val platform: String = "android",
    private val appVersion: String = "",
) : RelayEnroller, RelaySuperHostApi, RelayProfileApi, RelayGroupsApi {
    override suspend fun fetchCa(origin: String): String? = withContext(Dispatchers.IO) {
        val secure = origin.startsWith("https://")
        val capture = if (secure) CaptureTrustManager() else null
        val client = if (capture != null) {
            RelayTls.capturingClient(capture, remote = true)
        } else {
            RelayTls.client(pin = null, remote = true, bootstrap = true)
        }
        val request = Request.Builder().url("$origin/v1/ca").get().build()
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw RelayException(RelayFailure.BadResponse)
                val pem = response.body.string().takeIf { it.isNotBlank() }
                if (capture != null && pem != null) {
                    val ca = RelayTls.decodeBytes(pem.toByteArray(Charsets.UTF_8))
                        ?: throw RelayException(RelayFailure.BadResponse)
                    if (!RelayTls.verifies(ca, capture.chain)) {
                        throw RelayException(RelayFailure.FingerprintMismatch)
                    }
                }
                pem
            }
        } catch (error: RelayException) {
            throw error
        } catch (error: SSLException) {
            throw RelayException(RelayFailure.CertificateRejected, cause = error)
        } catch (error: IOException) {
            throw RelayException(RelayFailure.Unreachable, cause = error)
        } finally {
            if (capture != null) {
                runCatching { client.dispatcher.executorService.shutdown() }
                runCatching { client.connectionPool.evictAll() }
            }
        }
    }

    override suspend fun enroll(
        origin: String,
        caPem: String?,
        deviceName: String,
        pairCode: String?,
        loginSecret: String?,
        installId: String,
    ): RelayEnrollment = withContext(Dispatchers.IO) {
        val client = RelayTls.pinnedClientForPem(caPem, remote = true)
        val body = RelayProtocol
            .enrollRequest(deviceName, platform, appVersion, pairCode, loginSecret, installId)
            .toRequestBody(JSON)
        val request = Request.Builder().url("$origin/v1/pair/enroll").post(body).build()
        try {
            client.newCall(request).execute().use { response ->
                val text = response.body.string()
                when {
                    response.isSuccessful -> RelayProtocol.parseEnrollment(text)
                        ?: throw RelayException(RelayFailure.BadResponse)
                    response.code == 401 || response.code == 403 -> throw RelayException(RelayFailure.Unauthorized)
                    else -> throw RelayException(RelayFailure.BadResponse)
                }
            }
        } catch (error: RelayException) {
            throw error
        } catch (error: SSLException) {
            throw RelayException(RelayFailure.CertificateRejected, cause = error)
        } catch (error: IOException) {
            throw RelayException(RelayFailure.Unreachable, cause = error)
        }
    }

    override suspend fun createPairCode(account: RelayAccount, token: String): RelayPairCode =
        withContext(Dispatchers.IO) {
            val client = RelayTls.pinnedClientForPem(account.caPem, remote = true)
            val request = Request.Builder()
                .url("${account.origin}/v1/pair/code")
                .header("authorization", "Bearer $token")
                .post("{}".toRequestBody(JSON))
                .build()
            try {
                client.newCall(request).execute().use { response ->
                    val text = response.body.string()
                    when {
                        response.isSuccessful -> RelayProtocol.parsePairCode(text)
                            ?: throw RelayException(RelayFailure.BadResponse)
                        response.code == 401 || response.code == 403 -> throw RelayException(RelayFailure.Unauthorized)
                        else -> throw RelayException(RelayFailure.BadResponse)
                    }
                }
            } catch (error: RelayException) {
                throw error
            } catch (error: SSLException) {
                throw RelayException(RelayFailure.CertificateRejected, cause = error)
            } catch (error: IOException) {
                throw RelayException(RelayFailure.Unreachable, cause = error)
            }
        }

    override suspend fun revokeDevice(account: RelayAccount, token: String, deviceId: String) =
        withContext(Dispatchers.IO) {
            val client = RelayTls.pinnedClientForPem(account.caPem, remote = true)
            val url = account.origin.toHttpUrlOrNull()
                ?.newBuilder()
                ?.addPathSegment("v1")
                ?.addPathSegment("devices")
                ?.addPathSegment(deviceId)
                ?.build()
                ?: throw RelayException(RelayFailure.BadResponse)
            val request = Request.Builder()
                .url(url)
                .header("authorization", "Bearer $token")
                .delete()
                .build()
            try {
                client.newCall(request).execute().use { response ->
                    when {
                        response.isSuccessful -> Unit
                        response.code == 401 || response.code == 403 ->
                            throw RelayException(RelayFailure.Unauthorized, httpStatus = response.code)
                        else -> throw RelayException(
                            RelayFailure.BadResponse,
                            "revoke failed (${response.code})",
                            httpStatus = response.code,
                        )
                    }
                }
            } catch (error: RelayException) {
                throw error
            } catch (error: SSLException) {
                throw RelayException(RelayFailure.CertificateRejected, cause = error)
            } catch (error: IOException) {
                throw RelayException(RelayFailure.Unreachable, cause = error)
            }
        }

    override suspend fun renameDevice(
        account: RelayAccount,
        token: String,
        deviceId: String,
        name: String,
    ) = withContext(Dispatchers.IO) {
        val client = RelayTls.pinnedClientForPem(account.caPem, remote = true)
        val url = account.origin.toHttpUrlOrNull()
            ?.newBuilder()
            ?.addPathSegment("v1")
            ?.addPathSegment("devices")
            ?.addPathSegment(deviceId)
            ?.build()
            ?: throw RelayException(RelayFailure.BadResponse)
        val body = RelayProtocol.renameDeviceRequest(name).toRequestBody(JSON)
        val request = Request.Builder()
            .url(url)
            .header("authorization", "Bearer $token")
            .patch(body)
            .build()
        try {
            client.newCall(request).execute().use { response ->
                when {
                    response.isSuccessful -> Unit
                    response.code == 401 || response.code == 403 -> throw RelayException(RelayFailure.Unauthorized)
                    else -> throw RelayException(RelayFailure.BadResponse, httpStatus = response.code)
                }
            }
        } catch (error: RelayException) {
            throw error
        } catch (error: SSLException) {
            throw RelayException(RelayFailure.CertificateRejected, cause = error)
        } catch (error: IOException) {
            throw RelayException(RelayFailure.Unreachable, cause = error)
        }
    }

    override suspend fun fetchSuperHost(account: RelayAccount, token: String): RelaySuperHostInfo? =
        withContext(Dispatchers.IO) {
            val client = RelayTls.pinnedClientForPem(account.caPem, remote = true)
            val request = Request.Builder()
                .url(RelayProtocol.superHostUrl(account.origin))
                .header("authorization", "Bearer $token")
                .get()
                .build()
            try {
                client.newCall(request).execute().use { response ->
                    val text = response.body.string()
                    when {
                        response.isSuccessful -> RelayProtocol.parseSuperHostResponse(text)
                        response.code == 404 -> null
                        response.code == 401 || response.code == 403 -> throw RelayException(RelayFailure.Unauthorized)
                        else -> throw RelayException(RelayFailure.BadResponse, RelayProtocol.parseErrorMessage(text) ?: "bad response")
                    }
                }
            } catch (error: RelayException) {
                throw error
            } catch (error: SSLException) {
                throw RelayException(RelayFailure.CertificateRejected, cause = error)
            } catch (error: IOException) {
                throw RelayException(RelayFailure.Unreachable, cause = error)
            }
        }

    override suspend fun setSuperHost(
        account: RelayAccount,
        token: String,
        targetDeviceId: String,
        expectedEpoch: Long?,
    ): RelaySuperHostInfo = withContext(Dispatchers.IO) {
        val client = RelayTls.pinnedClientForPem(account.caPem, remote = true)
        val body = RelayProtocol.setSuperHostRequest(targetDeviceId, expectedEpoch).toRequestBody(JSON)
        val request = Request.Builder()
            .url(RelayProtocol.superHostUrl(account.origin))
            .header("authorization", "Bearer $token")
            .put(body)
            .build()
        try {
            client.newCall(request).execute().use { response ->
                val text = response.body.string()
                when {
                    response.isSuccessful -> RelayProtocol.parseSuperHostResponse(text)
                        ?: throw RelayException(RelayFailure.BadResponse)
                    response.code == 401 || response.code == 403 -> throw RelayException(RelayFailure.Unauthorized)
                    response.code == 409 || response.code == 400 || response.code == 404 -> {
                        val code = RelayProtocol.parseErrorCode(text) ?: "conflict"
                        val msg = RelayProtocol.parseErrorMessage(text) ?: "Failed to switch Super host"
                        throw RelaySuperHostConflictException(code, msg)
                    }
                    else -> throw RelayException(RelayFailure.BadResponse, RelayProtocol.parseErrorMessage(text) ?: "bad response")
                }
            }
        } catch (error: RelaySuperHostConflictException) {
            throw error
        } catch (error: RelayException) {
            throw error
        } catch (error: SSLException) {
            throw RelayException(RelayFailure.CertificateRejected, cause = error)
        } catch (error: IOException) {
            throw RelayException(RelayFailure.Unreachable, cause = error)
        }
    }

    override suspend fun pushSuperSnapshot(
        account: RelayAccount,
        token: String,
        epoch: Long,
        gzipBytes: ByteArray,
    ): RelaySuperSnapshotResult = withContext(Dispatchers.IO) {
        val client = RelayTls.pinnedClientForPem(account.caPem, remote = true)
        val request = Request.Builder()
            .url(RelayProtocol.superSnapshotUrl(account.origin))
            .header("authorization", "Bearer $token")
            .header("x-super-epoch", epoch.toString())
            .post(gzipBytes.toRequestBody(GZIP))
            .build()
        try {
            client.newCall(request).execute().use { response ->
                val text = response.body.string()
                when {
                    response.isSuccessful -> RelayProtocol.parseSuperSnapshotPushResponse(text)
                        ?: throw RelayException(RelayFailure.BadResponse)
                    response.code == 401 || response.code == 403 -> throw RelayException(RelayFailure.Unauthorized)
                    response.code == 409 -> {
                        val code = RelayProtocol.parseErrorCode(text) ?: "conflict"
                        val msg = RelayProtocol.parseErrorMessage(text) ?: "Stale Super host epoch"
                        throw RelaySuperHostConflictException(code, msg)
                    }
                    else -> throw RelayException(RelayFailure.BadResponse, RelayProtocol.parseErrorMessage(text) ?: "bad response")
                }
            }
        } catch (error: RelaySuperHostConflictException) {
            throw error
        } catch (error: RelayException) {
            throw error
        } catch (error: SSLException) {
            throw RelayException(RelayFailure.CertificateRejected, cause = error)
        } catch (error: IOException) {
            throw RelayException(RelayFailure.Unreachable, cause = error)
        }
    }

    override suspend fun pullSuperSnapshot(
        account: RelayAccount,
        token: String,
    ): RelaySuperSnapshotDownload? = withContext(Dispatchers.IO) {
        val client = RelayTls.pinnedClientForPem(account.caPem, remote = true)
        val request = Request.Builder()
            .url(RelayProtocol.superSnapshotUrl(account.origin))
            .header("authorization", "Bearer $token")
            .get()
            .build()
        try {
            client.newCall(request).execute().use { response ->
                when {
                    response.code == 204 || response.code == 404 -> null
                    response.isSuccessful -> {
                        val contentLength = response.body.contentLength()
                        if (contentLength > MAX_SUPER_SNAPSHOT_BYTES) {
                            throw RelayException(RelayFailure.BadResponse, "snapshot exceeds 32 MiB limit")
                        }
                        val bytes = response.body.byteStream().use { stream ->
                            val out = java.io.ByteArrayOutputStream()
                            val buf = ByteArray(16 * 1024)
                            var total = 0L
                            while (true) {
                                val read = stream.read(buf)
                                if (read < 0) break
                                total += read
                                if (total > MAX_SUPER_SNAPSHOT_BYTES) {
                                    throw RelayException(RelayFailure.BadResponse, "snapshot exceeds 32 MiB limit")
                                }
                                out.write(buf, 0, read)
                            }
                            out.toByteArray()
                        }
                        if (bytes.isEmpty()) return@withContext null
                        RelaySuperSnapshotDownload(
                            epoch = response.header("x-super-epoch")?.toLongOrNull() ?: 1L,
                            revision = response.header("x-super-revision")?.toLongOrNull() ?: 0L,
                            updatedAt = response.header("x-super-updated-at")?.toLongOrNull() ?: 0L,
                            hostDeviceId = response.header("x-super-host-device-id").orEmpty(),
                            sha256 = response.header("x-super-sha256").orEmpty(),
                            payloadGzip = bytes,
                        )
                    }
                    response.code == 401 || response.code == 403 -> throw RelayException(RelayFailure.Unauthorized)
                    else -> throw RelayException(RelayFailure.BadResponse)
                }
            }
        } catch (error: RelayException) {
            throw error
        } catch (error: SSLException) {
            throw RelayException(RelayFailure.CertificateRejected, cause = error)
        } catch (error: IOException) {
            throw RelayException(RelayFailure.Unreachable, cause = error)
        }
    }

    override fun fingerprintOf(caPem: String): String? {
        val certificate = RelayTls.decodeBytes(caPem.toByteArray(Charsets.UTF_8)) ?: return null
        return RelayPairingLink.normalizeFingerprint(RelayTls.sha256Hex(certificate))
    }

    override suspend fun fetchUserProfile(account: RelayAccount, token: String): RelayUserProfile? =
        withContext(Dispatchers.IO) {
            val client = RelayTls.pinnedClientForPem(account.caPem, remote = true)
            val request = Request.Builder()
                .url(RelayProtocol.profileUrl(account.origin))
                .header("authorization", "Bearer $token")
                .get()
                .build()
            try {
                client.newCall(request).execute().use { response ->
                    val text = response.body.string()
                    when {
                        response.isSuccessful -> RelayProtocol.parseUserProfileResponse(text)
                        response.code == 404 -> null
                        response.code == 401 || response.code == 403 -> throw RelayException(RelayFailure.Unauthorized)
                        else -> throw RelayException(
                            RelayFailure.BadResponse,
                            RelayProtocol.parseErrorMessage(text) ?: "bad response",
                        )
                    }
                }
            } catch (error: RelayException) {
                throw error
            } catch (error: SSLException) {
                throw RelayException(RelayFailure.CertificateRejected, cause = error)
            } catch (error: IOException) {
                throw RelayException(RelayFailure.Unreachable, cause = error)
            }
        }

    override suspend fun updateUserProfile(
        account: RelayAccount,
        token: String,
        nickname: String?,
        avatarDataUrl: String?,
        clearAvatar: Boolean,
        updatedAt: Long?,
    ): RelayUserProfile = withContext(Dispatchers.IO) {
        val client = RelayTls.pinnedClientForPem(account.caPem, remote = true)
        val body = RelayProtocol
            .updateUserProfileRequest(nickname, avatarDataUrl, clearAvatar, updatedAt)
            .toRequestBody(JSON)
        val request = Request.Builder()
            .url(RelayProtocol.profileUrl(account.origin))
            .header("authorization", "Bearer $token")
            .put(body)
            .build()
        try {
            client.newCall(request).execute().use { response ->
                val text = response.body.string()
                when {
                    response.isSuccessful -> RelayProtocol.parseUserProfileResponse(text)
                        ?: throw RelayException(RelayFailure.BadResponse)
                    response.code == 401 || response.code == 403 -> throw RelayException(RelayFailure.Unauthorized)
                    else -> throw RelayException(
                        RelayFailure.BadResponse,
                        RelayProtocol.parseErrorMessage(text) ?: "bad response",
                    )
                }
            }
        } catch (error: RelayException) {
            throw error
        } catch (error: SSLException) {
            throw RelayException(RelayFailure.CertificateRejected, cause = error)
        } catch (error: IOException) {
            throw RelayException(RelayFailure.Unreachable, cause = error)
        }
    }

    override suspend fun listGroups(account: RelayAccount, token: String): List<ProjectGroup> =
        executeAuthed(account, token, Request.Builder().url(RelayProtocol.groupsUrl(account.origin)).get()) { text ->
            RelayProtocol.parseGroupListResponse(text)
                ?: throw RelayException(RelayFailure.BadResponse)
        }

    override suspend fun createGroup(
        account: RelayAccount,
        token: String,
        id: String?,
        name: String,
        projectBrief: String,
        workingDir: GroupWorkingDir?,
        memberBotRefs: List<String>,
        enabledInSuper: Boolean,
    ): RelayGroupMutationResult {
        val body = RelayProtocol.createGroupRequest(id, name, projectBrief, workingDir, memberBotRefs, enabledInSuper).toRequestBody(JSON)
        return executeAuthed(account, token, Request.Builder().url(RelayProtocol.groupsUrl(account.origin)).post(body)) { text ->
            RelayProtocol.parseGroupMutationResponse(text)
                ?: throw RelayException(RelayFailure.BadResponse)
        }
    }

    override suspend fun updateGroup(
        account: RelayAccount,
        token: String,
        groupId: String,
        name: String?,
        projectBrief: String?,
        workingDir: GroupWorkingDir?,
        clearWorkingDir: Boolean,
        enabledInSuper: Boolean?,
    ): RelayGroupMutationResult {
        val body = RelayProtocol.updateGroupRequest(name, projectBrief, workingDir, clearWorkingDir, enabledInSuper).toRequestBody(JSON)
        return executeAuthed(account, token, Request.Builder().url(RelayProtocol.groupUrl(account.origin, groupId)).patch(body)) { text ->
            RelayProtocol.parseGroupMutationResponse(text)
                ?: throw RelayException(RelayFailure.BadResponse)
        }
    }

    override suspend fun deleteGroup(
        account: RelayAccount,
        token: String,
        groupId: String,
    ): List<ProjectGroup> =
        executeAuthed(account, token, Request.Builder().url(RelayProtocol.groupUrl(account.origin, groupId)).delete()) { text ->
            RelayProtocol.parseGroupListResponse(text)
                ?: throw RelayException(RelayFailure.BadResponse)
        }

    override suspend fun inviteGroupMembers(
        account: RelayAccount,
        token: String,
        groupId: String,
        botRefs: List<String>,
    ): RelayGroupMutationResult {
        val body = RelayProtocol.inviteGroupMembersRequest(botRefs).toRequestBody(JSON)
        return executeAuthed(account, token, Request.Builder().url(RelayProtocol.groupMembersUrl(account.origin, groupId)).post(body)) { text ->
            RelayProtocol.parseGroupMutationResponse(text)
                ?: throw RelayException(RelayFailure.BadResponse)
        }
    }

    override suspend fun kickGroupMember(
        account: RelayAccount,
        token: String,
        groupId: String,
        botRef: String,
    ): RelayGroupMutationResult =
        executeAuthed(account, token, Request.Builder().url(RelayProtocol.groupMemberUrl(account.origin, groupId, botRef)).delete()) { text ->
            RelayProtocol.parseGroupMutationResponse(text)
                ?: throw RelayException(RelayFailure.BadResponse)
        }

    override suspend fun listGroupMessages(
        account: RelayAccount,
        token: String,
        groupId: String,
        limit: Int,
        beforeSeq: Long?,
    ): GroupFeedPage =
        executeAuthed(account, token, Request.Builder().url(RelayProtocol.groupMessagesUrl(account.origin, groupId, limit, beforeSeq)).get()) { text ->
            RelayProtocol.parseGroupFeedPageResponse(text)
                ?: throw RelayException(RelayFailure.BadResponse)
        }

    override suspend fun createGroupMessage(
        account: RelayAccount,
        token: String,
        groupId: String,
        message: GroupMessage,
    ): GroupMessage {
        val body = RelayProtocol.createGroupMessageRequest(message).toRequestBody(JSON)
        return executeAuthed(account, token, Request.Builder().url(RelayProtocol.groupMessagesUrl(account.origin, groupId)).post(body)) { text ->
            RelayProtocol.parseGroupMessageResponse(text)
                ?: throw RelayException(RelayFailure.BadResponse)
        }
    }

    override suspend fun upsertGroupReply(
        account: RelayAccount,
        token: String,
        reply: GroupReply,
    ): GroupReply {
        val body = RelayProtocol.upsertGroupReplyRequest(reply).toRequestBody(JSON)
        return executeAuthed(
            account,
            token,
            Request.Builder().url(RelayProtocol.groupReplyUrl(account.origin, reply.groupId, reply.messageId, reply.botRef)).put(body),
        ) { text ->
            RelayProtocol.parseGroupReplyResponse(text)
                ?: throw RelayException(RelayFailure.BadResponse)
        }
    }

    private suspend fun <T> executeAuthed(
        account: RelayAccount,
        token: String,
        builder: Request.Builder,
        parse: (String) -> T,
    ): T = withContext(Dispatchers.IO) {
        val client = RelayTls.pinnedClientForPem(account.caPem, remote = true)
        val request = builder.header("authorization", "Bearer $token").build()
        try {
            client.newCall(request).execute().use { response ->
                val text = response.body.string()
                when {
                    response.isSuccessful -> parse(text)
                    response.code == 401 || response.code == 403 ->
                        throw RelayException(RelayFailure.Unauthorized, httpStatus = response.code)
                    else -> throw RelayException(
                        RelayFailure.BadResponse,
                        RelayProtocol.parseErrorMessage(text) ?: "bad response (${response.code})",
                        httpStatus = response.code,
                    )
                }
            }
        } catch (error: RelayException) {
            throw error
        } catch (error: SSLException) {
            throw RelayException(RelayFailure.CertificateRejected, cause = error)
        } catch (error: IOException) {
            throw RelayException(RelayFailure.Unreachable, cause = error)
        }
    }

    companion object {
        private const val MAX_SUPER_SNAPSHOT_BYTES = 32L * 1024 * 1024
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val GZIP = "application/gzip".toMediaType()
    }
}

package io.github.sadami3066.sora.data.relay

import io.github.sadami3066.sora.runtime.GroupFeedPage
import io.github.sadami3066.sora.runtime.GroupMessage
import io.github.sadami3066.sora.runtime.GroupReply
import io.github.sadami3066.sora.runtime.GroupWorkingDir
import io.github.sadami3066.sora.runtime.ProjectGroup
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

interface RelayAccountStore {
    val account: Flow<RelayAccount?>

    suspend fun read(): RelayAccount?

    suspend fun token(): String?

    suspend fun readOrCreateInstallId(): String = DEFAULT_INSTALL_ID

    suspend fun save(account: RelayAccount, token: String)

    suspend fun clear()

    companion object {
        private const val DEFAULT_INSTALL_ID = "sora-install-default"
    }
}

interface RelayEnroller {
    suspend fun fetchCa(origin: String): String?

    suspend fun enroll(
        origin: String,
        caPem: String?,
        deviceName: String,
        pairCode: String?,
        loginSecret: String?,
        installId: String = "sora-install-default",
    ): RelayEnrollment

    suspend fun createPairCode(account: RelayAccount, token: String): RelayPairCode

    suspend fun revokeDevice(account: RelayAccount, token: String, deviceId: String)

    suspend fun renameDevice(account: RelayAccount, token: String, deviceId: String, name: String) {}

    fun fingerprintOf(caPem: String): String?
}

interface RelaySuperHostApi {
    suspend fun fetchSuperHost(account: RelayAccount, token: String): RelaySuperHostInfo?
    suspend fun setSuperHost(
        account: RelayAccount,
        token: String,
        targetDeviceId: String,
        expectedEpoch: Long?,
    ): RelaySuperHostInfo
    suspend fun pushSuperSnapshot(
        account: RelayAccount,
        token: String,
        epoch: Long,
        gzipBytes: ByteArray,
    ): RelaySuperSnapshotResult
    suspend fun pullSuperSnapshot(
        account: RelayAccount,
        token: String,
    ): RelaySuperSnapshotDownload?
}

interface RelayProfileApi {
    suspend fun fetchUserProfile(account: RelayAccount, token: String): RelayUserProfile?

    suspend fun updateUserProfile(
        account: RelayAccount,
        token: String,
        nickname: String? = null,
        avatarDataUrl: String? = null,
        clearAvatar: Boolean = false,
        updatedAt: Long? = null,
    ): RelayUserProfile
}

data class RelayGroupMutationResult(
    val group: ProjectGroup,
    val groups: List<ProjectGroup>?,
)

data class GroupPromptRemoteResult(
    val sessionId: String,
    val queued: Boolean,
    val runId: String? = null,
)

sealed interface GroupRelayPushEvent {
    data class RelayOnline(val groups: List<ProjectGroup>?) : GroupRelayPushEvent
    data class GroupsSynced(val groups: List<ProjectGroup>) : GroupRelayPushEvent
    data class MessageChanged(val groupId: String, val message: GroupMessage) : GroupRelayPushEvent
    data class ReplyChanged(
        val groupId: String,
        val messageId: String,
        val reply: GroupReply,
    ) : GroupRelayPushEvent
}

interface RelayGroupsApi {
    suspend fun listGroups(account: RelayAccount, token: String): List<ProjectGroup>

    suspend fun createGroup(
        account: RelayAccount,
        token: String,
        id: String? = null,
        name: String,
        projectBrief: String = "",
        workingDir: GroupWorkingDir? = null,
        memberBotRefs: List<String> = emptyList(),
        enabledInSuper: Boolean = true,
    ): RelayGroupMutationResult

    suspend fun updateGroup(
        account: RelayAccount,
        token: String,
        groupId: String,
        name: String? = null,
        projectBrief: String? = null,
        workingDir: GroupWorkingDir? = null,
        clearWorkingDir: Boolean = false,
        enabledInSuper: Boolean? = null,
    ): RelayGroupMutationResult

    suspend fun deleteGroup(
        account: RelayAccount,
        token: String,
        groupId: String,
    ): List<ProjectGroup>

    suspend fun inviteGroupMembers(
        account: RelayAccount,
        token: String,
        groupId: String,
        botRefs: List<String>,
    ): RelayGroupMutationResult

    suspend fun kickGroupMember(
        account: RelayAccount,
        token: String,
        groupId: String,
        botRef: String,
    ): RelayGroupMutationResult

    suspend fun listGroupMessages(
        account: RelayAccount,
        token: String,
        groupId: String,
        limit: Int = 40,
        beforeSeq: Long? = null,
    ): GroupFeedPage

    suspend fun createGroupMessage(
        account: RelayAccount,
        token: String,
        groupId: String,
        message: GroupMessage,
    ): GroupMessage

    suspend fun upsertGroupReply(
        account: RelayAccount,
        token: String,
        reply: GroupReply,
    ): GroupReply
}

interface GroupRelayGateway {
    val relayGroups: StateFlow<List<ProjectGroup>>
    val relayGroupPushEvents: SharedFlow<GroupRelayPushEvent>

    fun isRelayGroupsOnline(): Boolean

    suspend fun fetchGroupsRemote(): List<ProjectGroup>?
    suspend fun createGroupRemote(
        id: String? = null,
        name: String,
        projectBrief: String = "",
        workingDir: GroupWorkingDir? = null,
        memberBotRefs: List<String> = emptyList(),
        enabledInSuper: Boolean = true,
    ): RelayGroupMutationResult?

    suspend fun updateGroupRemote(
        groupId: String,
        name: String? = null,
        projectBrief: String? = null,
        workingDir: GroupWorkingDir? = null,
        clearWorkingDir: Boolean = false,
        enabledInSuper: Boolean? = null,
    ): RelayGroupMutationResult?

    suspend fun deleteGroupRemote(groupId: String): List<ProjectGroup>?
    suspend fun inviteGroupMembersRemote(groupId: String, botRefs: List<String>): RelayGroupMutationResult?
    suspend fun kickGroupMemberRemote(groupId: String, botRef: String): RelayGroupMutationResult?
    suspend fun listGroupMessagesRemote(groupId: String, limit: Int = 40, beforeSeq: Long? = null): GroupFeedPage?
    suspend fun createGroupMessageRemote(groupId: String, message: GroupMessage): GroupMessage?
    suspend fun upsertGroupReplyRemote(reply: GroupReply): GroupReply?
}

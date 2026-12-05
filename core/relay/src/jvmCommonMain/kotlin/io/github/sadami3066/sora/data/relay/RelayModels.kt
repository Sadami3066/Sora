package io.github.sadami3066.sora.data.relay

enum class RelayEntryKind {
    Lan,
    Public,
}

data class RelayEntry(
    val kind: RelayEntryKind,
    val origin: String,
)

data class RelayEnrollment(
    val deviceId: String,
    val token: String,
    val accountId: String,
    val entries: List<RelayEntry>,
    val fingerprint: String?,
)

data class RelayPairCode(
    val code: String,
    val expiresAt: Long,
    val entries: List<RelayEntry>,
    val fingerprint: String?,
)

data class RelayAccount(
    val origin: String,
    val fingerprint: String?,
    val caPem: String?,
    val deviceId: String,
    val deviceName: String,
    val accountId: String,
    val enrolledAt: Long,
)

enum class RelayFailure {
    Unreachable,
    CertificateRejected,
    FingerprintMismatch,
    Unauthorized,
    BadResponse,
}

class RelayException(
    val failure: RelayFailure,
    message: String = failure.name,
    cause: Throwable? = null,
    val httpStatus: Int? = null,
) : Exception(message, cause)

data class RelaySuperHostInfo(
    val deviceId: String,
    val epoch: Long,
    val updatedAt: Long,
    val updatedBy: String? = null,
    val snapshotRevision: Long? = null,
    val snapshotUpdatedAt: Long? = null,
)

data class RelaySuperHostChangedEvent(
    val superHost: RelaySuperHostInfo?,
    val reason: String,
)

data class RelaySuperSnapshotResult(
    val epoch: Long,
    val revision: Long,
    val updatedAt: Long,
    val sha256: String,
)

data class RelaySuperSnapshotDownload(
    val epoch: Long,
    val revision: Long,
    val updatedAt: Long,
    val hostDeviceId: String,
    val sha256: String,
    val payloadGzip: ByteArray,
)

class RelaySuperHostConflictException(
    val code: String,
    message: String,
) : Exception(message)

data class RelayUserProfile(
    val nickname: String,
    val avatarDataUrl: String? = null,
    val updatedAt: Long = 0L,
)

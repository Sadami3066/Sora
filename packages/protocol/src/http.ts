import type {
  DeviceInfo,
  DevicePlatform,
  ErrorCode,
  GroupAttachmentMetaWire,
  GroupMessageWire,
  GroupRecordWire,
  GroupReplyStatusWire,
  GroupReplyWire,
  GroupWorkingDirWire,
  SuperHostInfo,
  UserProfileDto,
} from './frames.ts'

export interface HealthResponse {
  ok: boolean
  version: string
  protocolVersion: number
  fingerprint: string | null
  capabilities?: string[]
}

export interface EnrollRequest {
  pairCode?: string
  loginSecret?: string
  deviceName: string
  platform: DevicePlatform
  installId: string
  appVersion?: string
}

export interface EnrollResponse {
  deviceId: string
  token: string
  accountId: string
  entries: PairEntry[]
  fingerprint: string | null
}

export interface PairEntry {
  kind: 'lan' | 'public'
  origin: string
}

export interface PairCodeResponse {
  code: string
  expiresAt: number
  entries: PairEntry[]
  fingerprint: string | null
}

export interface DeviceListResponse {
  devices: DeviceInfo[]
}

export interface RevokeResponse {
  revoked: string
}

export interface RenameDeviceRequest {
  name: string
}

export interface RenameDeviceResponse {
  deviceId: string
  name: string
}

export interface ApiErrorBody {
  code: ErrorCode
  message: string
  details?: unknown
}

export interface SuperHostResponse {
  superHost: SuperHostInfo | null
}

export interface SetSuperHostRequest {
  targetDeviceId: string
  expectedEpoch?: number
}

export interface SuperSnapshotPushResponse {
  epoch: number
  revision: number
  updatedAt: number
  sha256: string
}

export interface UserProfileResponse {
  profile: UserProfileDto | null
}

export interface UpdateUserProfileRequest {
  nickname?: string
  avatarDataUrl?: string | null
  updatedAt?: number
}

export interface GroupListResponse {
  groups: GroupRecordWire[]
}

export interface GroupResponse {
  group: GroupRecordWire
  groups?: GroupRecordWire[]
}

export interface DeleteGroupResponse {
  deleted: string
  groups: GroupRecordWire[]
}

export interface CreateGroupRequest {
  id?: string
  name: string
  projectBrief?: string
  workingDir?: GroupWorkingDirWire | null
  memberBotRefs?: string[]
  enabledInSuper?: boolean
}

export interface UpdateGroupRequest {
  name?: string
  projectBrief?: string
  workingDir?: GroupWorkingDirWire | null
  enabledInSuper?: boolean
}

export interface InviteGroupMembersRequest {
  botRefs: string[]
}

export interface GroupFeedPageResponse {
  messages: GroupMessageWire[]
  hasMore: boolean
  nextBefore: number | null
}

export interface CreateGroupMessageRequest {
  id?: string
  text: string
  images?: unknown[]
  attachments?: GroupAttachmentMetaWire[]
  targetBotRefs: string[]
  isBroadcast: boolean
  initialReplies: Array<{
    botRef: string
    botName: string
    botAvatar?: string | null
    deviceId: string
    status: GroupReplyStatusWire
    error?: string | null
  }>
}

export interface GroupMessageResponse {
  message: GroupMessageWire
}

export interface UpsertGroupReplyRequest {
  botName: string
  botAvatar?: string | null
  deviceId: string
  sessionId?: string | null
  runId?: string | null
  status: GroupReplyStatusWire
  text: string
  cards?: unknown[]
  pendingQuestion?: unknown | null
  error?: string | null
  updatedAt?: number
  attempt?: number
  revision?: number
  stage?: string | null
}

export interface GroupReplyResponse {
  reply: GroupReplyWire
}

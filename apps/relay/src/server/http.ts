import { createHash } from 'node:crypto'
import { createServer, type IncomingMessage, type Server, type ServerResponse } from 'node:http'
import { createServer as createHttpsServer } from 'node:https'
import { readFileSync } from 'node:fs'
import { PROTOCOL_VERSION, RELAY_CAPABILITIES } from '@sora/protocol'
import type {
  ApiErrorBody,
  BotInfo,
  CreateGroupMessageRequest,
  CreateGroupRequest,
  DeleteGroupResponse,
  DeviceInfo,
  DeviceListResponse,
  DevicePlatform,
  DeviceRemovedReason,
  EnrollRequest,
  EnrollResponse,
  ErrorCode,
  GroupFeedPageResponse,
  GroupListResponse,
  GroupMessageResponse,
  GroupMessageWire,
  GroupRecordWire,
  GroupReplyResponse,
  GroupReplyWire,
  GroupResponse,
  HealthResponse,
  InviteGroupMembersRequest,
  MemoryConsolidationLeaseReleaseResponse,
  MemoryConsolidationLeaseResponse,
  MemoryV3PullResponse,
  MemoryV3PushRequest,
  PairCodeResponse,
  PairEntry,
  RenameDeviceResponse,
  RevokeResponse,
  SetSuperHostRequest,
  SuperHostChangeReason,
  SuperHostInfo,
  SuperHostResponse,
  SuperSnapshotPushResponse,
  UpdateGroupRequest,
  UpdateUserProfileRequest,
  UpsertGroupReplyRequest,
  UserProfileDto,
  UserProfileResponse,
} from '@sora/protocol'
import type { RelayConfig } from './config.ts'
import { newDeviceId, newPairCode, randomToken, sha256, verifySecret } from './auth.ts'
import { GroupStoreError, type DeviceRecord, type RelayStore } from './store.ts'
import { MemoryRequestError, type MemoryStore } from './memory.ts'

export interface EnrollRateLimitOptions {
  maxFailures?: number
  windowMs?: number
}

export interface RelayServerOptions {
  config: RelayConfig
  store: RelayStore
  fingerprint: string | null
  entries: PairEntry[]
  caPem?: string | null
  memory?: MemoryStore | null
  onMemoryChanged?: (version: number, sourceDeviceId?: string) => void
  onSuperHostChanged?: (superHost: SuperHostInfo | null, reason: SuperHostChangeReason) => void
  onProfileChanged?: (profile: UserProfileDto) => void
  onGroupsChanged?: (groups: GroupRecordWire[]) => void
  onGroupMessageChanged?: (groupId: string, message: GroupMessageWire, excludeDeviceId?: string) => void
  onGroupReplyChanged?: (groupId: string, messageId: string, reply: GroupReplyWire, excludeDeviceId?: string) => void
  onDeviceRevoked?: (deviceId: string, reason: DeviceRemovedReason, replacedByDeviceId?: string) => void
  onDeviceRenamed?: (deviceId: string, name: string) => void
  enrollRateLimit?: EnrollRateLimitOptions
  now?: () => number
  online?: (deviceId: string) => boolean
  botsOf?: (deviceId: string) => BotInfo[]
  capabilitiesOf?: (deviceId: string) => string[] | undefined
}

export interface RelayServer {
  server: Server
  listen(): Promise<{ host: string; port: number }>
  close(): Promise<void>
}

const PAIR_CODE_TTL_MS = 10 * 60 * 1000
const BODY_LIMIT = 64 * 1024
const GROUP_META_BODY_LIMIT = 256 * 1024
const GROUP_MESSAGE_BODY_LIMIT = 4 * 1024 * 1024
const GROUP_REPLY_BODY_LIMIT = 2 * 1024 * 1024
const MEMORY_BODY_LIMIT = 4 * 1024 * 1024
const SUPER_SNAPSHOT_BODY_LIMIT = 8 * 1024 * 1024
const ENROLL_BODY_TIMEOUT_MS = 15_000
const DEFAULT_ENROLL_MAX_FAILURES = 10
const DEFAULT_ENROLL_WINDOW_MS = 15 * 60 * 1000
const MAX_FAILURE_KEYS = 4_096
const MAX_DEVICE_NAME_LENGTH = 128
const INSTALL_ID_PATTERN = /^[A-Za-z0-9._-]{8,128}$/
const PROFILE_AVATAR_DATA_URL_PATTERN = /^data:image\/(?:png|jpe?g|webp|gif);base64,[A-Za-z0-9+/=]+$/i
const DEFAULT_CONSOLIDATION_LEASE_TTL_MS = 10 * 60 * 1000
const MIN_CONSOLIDATION_LEASE_TTL_MS = 30 * 1000
const MAX_CONSOLIDATION_LEASE_TTL_MS = 30 * 60 * 1000

export function createRelayServer(options: RelayServerOptions): RelayServer {
  const now = options.now ?? (() => Date.now())
  const rateLimiter = new FailureRateLimiter(
    options.enrollRateLimit?.maxFailures ?? DEFAULT_ENROLL_MAX_FAILURES,
    options.enrollRateLimit?.windowMs ?? DEFAULT_ENROLL_WINDOW_MS,
  )
  const listener = (request: IncomingMessage, response: ServerResponse): void => {
    void handle(options, now, rateLimiter, request, response)
  }
  const server = createListener(options.config, listener)

  return {
    server,
    listen() {
      return new Promise((resolve, reject) => {
        server.once('error', reject)
        server.listen(options.config.port, options.config.host, () => {
          server.removeListener('error', reject)
          const address = server.address()
          if (address === null || typeof address === 'string') {
            resolve({ host: options.config.host, port: options.config.port })
            return
          }
          resolve({ host: address.address, port: address.port })
        })
      })
    },
    close() {
      return new Promise((resolve, reject) => {
        server.close((error) => (error ? reject(error) : resolve()))
      })
    },
  }
}

function createListener(config: RelayConfig, listener: (request: IncomingMessage, response: ServerResponse) => void): Server {
  if (config.certPath && config.keyPath) {
    const secure = createHttpsServer(
      { cert: readFileSync(config.certPath), key: readFileSync(config.keyPath) },
      listener,
    )
    return secure as unknown as Server
  }
  return createServer(listener)
}

async function handle(
  options: RelayServerOptions,
  now: () => number,
  rateLimiter: FailureRateLimiter,
  request: IncomingMessage,
  response: ServerResponse,
): Promise<void> {
  try {
    let url: URL
    try {
      url = new URL(request.url ?? '/', 'http://relay.local')
    } catch {
      throw new HttpError(400, 'bad_request', 'malformed request url')
    }
    const method = request.method ?? 'GET'

    if (method === 'GET' && url.pathname === '/v1/health') {
      const body: HealthResponse = {
        ok: true,
        version: options.config.version,
        protocolVersion: PROTOCOL_VERSION,
        fingerprint: options.fingerprint,
        capabilities: [...RELAY_CAPABILITIES],
      }
      sendJson(response, 200, body)
      return
    }

    if (method === 'GET' && url.pathname === '/v1/ca') {
      if (!options.caPem) {
        sendError(response, 404, 'not_found', 'no certificate authority configured')
        return
      }
      response.writeHead(200, {
        'content-type': 'application/x-pem-file; charset=utf-8',
        'content-length': Buffer.byteLength(options.caPem),
      })
      response.end(options.caPem)
      return
    }

    if (method === 'POST' && url.pathname === '/v3/memory/push') {
      const device = authenticate(options, now(), request, response)
      if (!device || response.writableEnded) return
      const memory = requireMemory(options)
      const body = await readJson(request, MEMORY_BODY_LIMIT)
      const currentDevice = options.store.deviceByTokenHash(device.tokenHash)
      if (!currentDevice || currentDevice.revoked) {
        throw new HttpError(401, 'unauthorized', 'unknown or revoked device')
      }
      if (typeof body !== 'object' || body === null) throw new HttpError(400, 'bad_request', 'body must be an object')
      const writeNow = now()
      options.store.touchDevice(currentDevice.id, writeNow)
      const result = memory.push(currentDevice.id, body as MemoryV3PushRequest, writeNow)
      if (result.changed) options.onMemoryChanged?.(result.response.serverSeq, currentDevice.id)
      sendJson(response, 200, result.response)
      return
    }

    if (method === 'GET' && url.pathname === '/v3/memory/pull') {
      const device = authenticate(options, now(), request, response)
      if (!device || response.writableEnded) return
      const memory = requireMemory(options)
      const rawSince = url.searchParams.get('since')
      const rawLimit = url.searchParams.get('limit')
      const since = rawSince !== null ? Number.parseInt(rawSince, 10) : 0
      const limit = rawLimit !== null ? Number.parseInt(rawLimit, 10) : 200
      if ((rawSince !== null && (!Number.isSafeInteger(since) || since < 0)) || (rawLimit !== null && (!Number.isSafeInteger(limit) || limit <= 0))) {
        throw new HttpError(400, 'bad_request', 'invalid since or limit')
      }
      const body: MemoryV3PullResponse = memory.pull(since, limit)
      sendJson(response, 200, body)
      return
    }

    if (method === 'POST' && url.pathname === '/v3/memory/consolidation-lease') {
      const device = authenticate(options, now(), request, response)
      if (!device || response.writableEnded) return
      const memory = requireMemory(options)
      const body = await readJson(request, BODY_LIMIT)
      const currentDevice = requireActiveDevice(options, device.tokenHash)
      const currentNow = now()
      options.store.touchDevice(currentDevice.id, currentNow)
      if (body !== null && (typeof body !== 'object' || Array.isArray(body))) {
        throw new HttpError(400, 'bad_request', 'body must be an object')
      }
      const requestedTtl = (body as { ttlMs?: unknown } | null)?.ttlMs
      let ttlMs = DEFAULT_CONSOLIDATION_LEASE_TTL_MS
      if (requestedTtl !== undefined) {
        if (typeof requestedTtl !== 'number' || !Number.isFinite(requestedTtl) || requestedTtl <= 0) {
          throw new HttpError(400, 'bad_request', 'ttlMs must be a positive number')
        }
        ttlMs = Math.min(
          MAX_CONSOLIDATION_LEASE_TTL_MS,
          Math.max(MIN_CONSOLIDATION_LEASE_TTL_MS, Math.round(requestedTtl)),
        )
      }
      const requestedMinInterval = (body as { minIntervalMs?: unknown } | null)?.minIntervalMs
      let minIntervalMs = 0
      if (requestedMinInterval !== undefined) {
        if (typeof requestedMinInterval !== 'number' || !Number.isFinite(requestedMinInterval) || requestedMinInterval < 0) {
          throw new HttpError(400, 'bad_request', 'minIntervalMs must be a non-negative number')
        }
        minIntervalMs = Math.round(requestedMinInterval)
      }
      const lastConsolidationAt = memory.lastConsolidationAt()
      const lease = options.store.acquireLease(
        'consolidation',
        currentDevice.id,
        randomToken(),
        currentNow,
        ttlMs,
        minIntervalMs,
        lastConsolidationAt,
      )
      const result: MemoryConsolidationLeaseResponse = {
        ...lease,
        lastConsolidationAt,
        serverSeq: memory.version(),
      }
      sendJson(response, 200, result)
      return
    }

    if (method === 'DELETE' && url.pathname === '/v3/memory/consolidation-lease') {
      const device = authenticate(options, now(), request, response)
      if (!device || response.writableEnded) return
      requireMemory(options)
      const leaseId = url.searchParams.get('leaseId')?.trim() || undefined
      const released = options.store.releaseLease('consolidation', device.id, leaseId)
      const result: MemoryConsolidationLeaseReleaseResponse = { released }
      sendJson(response, 200, result)
      return
    }

    if (method === 'POST' && url.pathname === '/v1/pair/enroll') {
      const body = await enroll(options, now, rateLimiter, request)
      sendJson(response, 200, body)
      return
    }

    if (method === 'POST' && url.pathname === '/v1/pair/code') {
      authenticate(options, now(), request, response)
      if (response.writableEnded) return
      const code = newPairCode()
      const { expiresAt } = options.store.createPairCode(code, now(), PAIR_CODE_TTL_MS)
      const body: PairCodeResponse = {
        code,
        expiresAt,
        entries: options.entries,
        fingerprint: options.fingerprint,
      }
      sendJson(response, 200, body)
      return
    }

    if (method === 'GET' && url.pathname === '/v1/profile') {
      authenticate(options, now(), request, response)
      if (response.writableEnded) return
      const body: UserProfileResponse = { profile: options.store.getUserProfile() }
      sendJson(response, 200, body)
      return
    }

    if (method === 'PUT' && url.pathname === '/v1/profile') {
      const device = authenticate(options, now(), request, response)
      if (!device || response.writableEnded) return
      const payload = await readJson(request, 128 * 1024)
      const currentDevice = requireActiveDevice(options, device.tokenHash)
      const currentNow = now()
      options.store.touchDevice(currentDevice.id, currentNow)
      if (typeof payload !== 'object' || payload === null || Array.isArray(payload)) {
        throw new HttpError(400, 'bad_request', 'body must be an object')
      }
      const req = payload as Partial<UpdateUserProfileRequest>
      let nickname: string | undefined
      if (req.nickname !== undefined) {
        if (typeof req.nickname !== 'string') {
          throw new HttpError(400, 'bad_request', 'nickname must be a string')
        }
        nickname = req.nickname.trim().slice(0, 64)
        if (nickname === '') {
          throw new HttpError(400, 'bad_request', 'nickname must not be empty')
        }
      }
      let avatarDataUrl: string | null | undefined
      if (req.avatarDataUrl !== undefined) {
        if (req.avatarDataUrl === null || req.avatarDataUrl === '') {
          avatarDataUrl = null
        } else if (typeof req.avatarDataUrl === 'string') {
          const clean = req.avatarDataUrl.trim()
          if (!PROFILE_AVATAR_DATA_URL_PATTERN.test(clean) || clean.length > 65_536) {
            throw new HttpError(400, 'bad_request', 'avatarDataUrl must be a bounded PNG/JPEG/WEBP/GIF data URL')
          }
          avatarDataUrl = clean
        } else {
          throw new HttpError(400, 'bad_request', 'avatarDataUrl must be a string or null')
        }
      }
      if (nickname === undefined && avatarDataUrl === undefined) {
        throw new HttpError(400, 'bad_request', 'nickname or avatarDataUrl is required')
      }
      const updatedAt =
        typeof req.updatedAt === 'number' && Number.isFinite(req.updatedAt) && req.updatedAt > 0
          ? Math.floor(req.updatedAt)
          : undefined
      const result = options.store.putUserProfile({ nickname, avatarDataUrl, updatedAt }, currentNow)
      if (result.updated) {
        options.onProfileChanged?.(result.profile)
      }
      const body: UserProfileResponse = { profile: result.profile }
      sendJson(response, 200, body)
      return
    }

    if (method === 'GET' && url.pathname === '/v1/devices') {
      authenticate(options, now(), request, response)
      if (response.writableEnded) return
      const body: DeviceListResponse = {
        devices: options.store
          .listDevices()
          .filter((device) => !device.revoked)
          .map((device) => toDeviceInfo(device, options)),
      }
      sendJson(response, 200, body)
      return
    }

    if (method === 'DELETE' && url.pathname.startsWith('/v1/devices/')) {
      authenticate(options, now(), request, response)
      if (response.writableEnded) return
      let id: string
      try {
        id = decodeURIComponent(url.pathname.slice('/v1/devices/'.length))
      } catch {
        throw new HttpError(400, 'bad_request', 'malformed device id')
      }
      if (id === '' || id.includes('/') || id.includes('\\') || id === '.' || id === '..') {
        throw new HttpError(400, 'bad_request', 'invalid device id')
      }
      const eligibleFallbackIds = computeEligibleFallbackIds(options, new Set([id]))
      const revokeResult = options.store.revokeDevice(id, now(), eligibleFallbackIds)
      if (revokeResult.status === 'not_found') {
        throw new HttpError(404, 'not_found', `unknown device: ${id}`)
      }
      if (revokeResult.status === 'revoked') {
        emitRevokeSideEffects(options, id, 'revoked', undefined, revokeResult)
      }
      const body: RevokeResponse = { revoked: id }
      sendJson(response, 200, body)
      return
    }

    if (method === 'GET' && url.pathname === '/v1/super/host') {
      authenticate(options, now(), request, response)
      if (response.writableEnded) return
      const body: SuperHostResponse = { superHost: options.store.superHost() }
      sendJson(response, 200, body)
      return
    }

    if (method === 'PUT' && url.pathname === '/v1/super/host') {
      const caller = authenticate(options, now(), request, response)
      if (!caller || response.writableEnded) return
      const payload = await readJson(request, BODY_LIMIT)
      const currentCaller = requireActiveDevice(options, caller.tokenHash)
      const currentNow = now()
      options.store.touchDevice(currentCaller.id, currentNow)
      if (typeof payload !== 'object' || payload === null || Array.isArray(payload)) {
        throw new HttpError(400, 'bad_request', 'body must be an object')
      }
      const req = payload as Partial<SetSuperHostRequest>
      const targetDeviceId = typeof req.targetDeviceId === 'string' ? req.targetDeviceId.trim() : ''
      if (targetDeviceId === '' || targetDeviceId.length > 128) {
        throw new HttpError(400, 'bad_request', 'targetDeviceId is required')
      }
      let expectedEpoch: number | undefined
      if (req.expectedEpoch !== undefined && req.expectedEpoch !== null) {
        if (typeof req.expectedEpoch !== 'number' || !Number.isInteger(req.expectedEpoch) || req.expectedEpoch < 1) {
          throw new HttpError(400, 'bad_request', 'expectedEpoch must be a positive integer')
        }
        expectedEpoch = req.expectedEpoch
      }
      const targetDevice = options.store.listDevices().find((entry) => entry.id === targetDeviceId && !entry.revoked)
      if (!targetDevice) {
        throw new HttpError(404, 'not_found', `unknown device: ${targetDeviceId}`)
      }
      if (options.online && !options.online(targetDeviceId)) {
        throw new HttpError(409, 'device_offline', `target device ${targetDeviceId} must be online`)
      }
      const targetCaps = options.capabilitiesOf?.(targetDeviceId)
      if (targetCaps !== undefined && !targetCaps.includes('super-host')) {
        throw new HttpError(400, 'bad_request', `target device ${targetDeviceId} does not support super-host`)
      }
      const result = options.store.setSuperHost(targetDeviceId, expectedEpoch, currentCaller.id, currentNow)
      if (!result.ok) {
        throw new HttpError(result.code === 'not_found' ? 404 : 409, result.code, result.message)
      }
      if (result.changed) {
        options.onSuperHostChanged?.(result.superHost, 'switch')
      }
      const body: SuperHostResponse = { superHost: result.superHost }
      sendJson(response, 200, body)
      return
    }

    if (method === 'POST' && url.pathname === '/v1/super/snapshot') {
      const caller = authenticate(options, now(), request, response)
      if (!caller || response.writableEnded) return
      const rawEpoch = request.headers['x-super-epoch']
      const epochStr = Array.isArray(rawEpoch) ? rawEpoch[0] : rawEpoch
      const epoch = epochStr && /^\d+$/.test(epochStr) ? Number.parseInt(epochStr, 10) : Number.NaN
      if (!Number.isSafeInteger(epoch) || epoch < 1) {
        throw new HttpError(400, 'bad_request', 'X-Super-Epoch header must be a positive integer')
      }
      const buf = await readRawBuffer(request, SUPER_SNAPSHOT_BODY_LIMIT)
      const currentCaller = requireActiveDevice(options, caller.tokenHash)
      const currentNow = now()
      options.store.touchDevice(currentCaller.id, currentNow)
      if (buf.byteLength === 0) {
        throw new HttpError(400, 'bad_request', 'snapshot body must not be empty')
      }
      const digest = createHash('sha256').update(buf).digest('hex')
      const saved = options.store.saveSuperSnapshot(currentCaller.id, epoch, buf, digest, currentNow)
      if (!saved.ok) {
        throw new HttpError(409, saved.code, saved.message)
      }
      const body: SuperSnapshotPushResponse = {
        epoch: saved.epoch,
        revision: saved.revision,
        updatedAt: saved.updatedAt,
        sha256: saved.sha256,
      }
      sendJson(response, 200, body)
      return
    }

    if (method === 'GET' && url.pathname === '/v1/super/snapshot') {
      authenticate(options, now(), request, response)
      if (response.writableEnded) return
      const snap = options.store.getSuperSnapshot()
      if (!snap) {
        response.writeHead(204)
        response.end()
        return
      }
      response.writeHead(200, {
        'content-type': 'application/gzip',
        'content-length': snap.payloadGzip.byteLength,
        'x-super-epoch': String(snap.epoch),
        'x-super-revision': String(snap.revision),
        'x-super-updated-at': String(snap.updatedAt),
        'x-super-host-device-id': snap.hostDeviceId,
        'x-super-sha256': snap.sha256,
      })
      response.end(snap.payloadGzip)
      return
    }

    if (method === 'PATCH' && url.pathname.startsWith('/v1/devices/')) {
      const device = authenticate(options, now(), request, response)
      if (!device || response.writableEnded) return
      let id: string
      try {
        id = decodeURIComponent(url.pathname.slice('/v1/devices/'.length))
      } catch {
        throw new HttpError(400, 'bad_request', 'malformed device id')
      }
      if (id === '' || id.includes('/') || id.includes('\\') || id === '.' || id === '..') {
        throw new HttpError(400, 'bad_request', 'invalid device id')
      }
      const payload = await readJson(request, BODY_LIMIT)
      const currentDevice = requireActiveDevice(options, device.tokenHash)
      const currentNow = now()
      options.store.touchDevice(currentDevice.id, currentNow)
      if (typeof payload !== 'object' || payload === null || Array.isArray(payload)) {
        throw new HttpError(400, 'bad_request', 'body must be an object')
      }
      const rawName = (payload as { name?: unknown }).name
      const cleanName = typeof rawName === 'string' ? sanitizeDeviceName(rawName) : ''
      if (cleanName === '') {
        throw new HttpError(400, 'bad_request', 'name must be a non-empty string up to 128 chars')
      }
      const updated = options.store.renameDevice(id, cleanName, currentNow)
      if (!updated) throw new HttpError(404, 'not_found', `unknown device: ${id}`)
      options.onDeviceRenamed?.(id, updated.name)
      const body: RenameDeviceResponse = { deviceId: id, name: updated.name }
      sendJson(response, 200, body)
      return
    }

    if (url.pathname === '/v1/groups' || url.pathname.startsWith('/v1/groups/')) {
      const handled = await handleGroupRoutes(options, now, request, response, url, method)
      if (handled) return
    }

    sendError(response, 404, 'not_found', `no route for ${method} ${url.pathname}`)
  } catch (error) {
    if (response.headersSent || response.writableEnded || response.destroyed) return
    if (error instanceof HttpError || error instanceof GroupStoreError) {
      sendError(
        response,
        error.status,
        error.code,
        error.message,
        error instanceof HttpError ? error.closeConnection : false,
      )
      return
    }
    if (error instanceof MemoryRequestError) {
      sendError(response, 400, 'bad_request', error.message)
      return
    }
    console.error('relay request failed', error)
    sendError(response, 500, 'internal', 'request failed')
  }
}

async function enroll(
  options: RelayServerOptions,
  nowFn: () => number,
  rateLimiter: FailureRateLimiter,
  request: IncomingMessage,
): Promise<EnrollResponse> {
  const ip = clientIp(request)
  if (rateLimiter.isLimited(ip, nowFn())) {
    throw new HttpError(429, 'rate_limited', 'too many failed enrollment attempts')
  }
  const body = await readJson(request, BODY_LIMIT, ENROLL_BODY_TIMEOUT_MS)
  const checkNow = nowFn()
  if (rateLimiter.isLimited(ip, checkNow)) {
    throw new HttpError(429, 'rate_limited', 'too many failed enrollment attempts')
  }
  if (typeof body !== 'object' || body === null) throw new HttpError(400, 'bad_request', 'body must be an object')
  const payload = body as Partial<EnrollRequest>
  const deviceName = typeof payload.deviceName === 'string' ? sanitizeDeviceName(payload.deviceName) : ''
  if (deviceName === '') {
    throw new HttpError(400, 'bad_request', 'deviceName is required')
  }
  if (!isPlatform(payload.platform)) throw new HttpError(400, 'bad_request', 'platform is required')
  const installId = typeof payload.installId === 'string' ? payload.installId.trim() : ''
  if (!INSTALL_ID_PATTERN.test(installId)) {
    throw new HttpError(400, 'bad_request', 'installId must match ^[A-Za-z0-9._-]{8,128}$')
  }

  const account = options.store.account()
  if (!account) throw new HttpError(500, 'internal', 'account is not initialized')

  const currentNow = nowFn()
  let pairCode: string | undefined
  if (typeof payload.loginSecret === 'string' && payload.loginSecret !== '') {
    if (!verifySecret(payload.loginSecret, account.secretHash)) {
      rateLimiter.recordFailure(ip, currentNow)
      throw new HttpError(401, 'unauthorized', 'invalid login secret')
    }
  } else if (typeof payload.pairCode === 'string' && payload.pairCode.trim() !== '') {
    pairCode = payload.pairCode.trim().toUpperCase()
  } else {
    throw new HttpError(400, 'bad_request', 'loginSecret or pairCode is required')
  }

  const deviceId = newDeviceId()
  const token = randomToken()
  const sameInstallIds = new Set(
    options.store
      .listDevices()
      .filter((d) => !d.revoked && d.installId === installId)
      .map((d) => d.id),
  )
  const eligibleFallbackIds = computeEligibleFallbackIds(options, sameInstallIds)
  const enrollResult = options.store.enrollDevice({
    id: deviceId,
    name: deviceName,
    platform: payload.platform,
    installId,
    tokenHash: sha256(token),
    now: currentNow,
    pairCode,
    eligibleFallbackIds,
  })
  if (!enrollResult.ok) {
    rateLimiter.recordFailure(ip, currentNow)
    throw new HttpError(401, 'unauthorized', 'invalid or expired pair code')
  }

  for (const oldId of enrollResult.replacedDeviceIds) {
    safeCallback(() => options.onDeviceRevoked?.(oldId, 'replaced', deviceId))
  }
  if (enrollResult.updatedGroups.length > 0) {
    safeCallback(() => options.onGroupsChanged?.(options.store.listGroups()))
  }
  for (const updated of enrollResult.updatedReplies) {
    safeCallback(() => options.onGroupReplyChanged?.(updated.groupId, updated.messageId, updated.reply))
  }
  if (enrollResult.superHostChanged) {
    safeCallback(() => options.onSuperHostChanged?.(enrollResult.nextSuperHost, 'failover_revoke'))
  }

  return {
    deviceId,
    token,
    accountId: account.id,
    entries: options.entries,
    fingerprint: options.fingerprint,
  }
}

function safeCallback(fn: () => void): void {
  try {
    fn()
  } catch (error) {
    console.error('relay broadcast callback failed', error)
  }
}

function computeEligibleFallbackIds(
  options: RelayServerOptions,
  excludedDeviceIds: ReadonlySet<string>,
): Set<string> | undefined {
  if (options.online && options.capabilitiesOf) {
    return new Set(
      options.store
        .listDevices()
        .filter(
          (d) =>
            !d.revoked &&
            !excludedDeviceIds.has(d.id) &&
            options.online!(d.id) &&
            Boolean(options.capabilitiesOf!(d.id)?.includes('super-host')),
        )
        .map((d) => d.id),
    )
  }
  if (options.online) {
    return new Set(
      options.store
        .listDevices()
        .filter((d) => !d.revoked && !excludedDeviceIds.has(d.id) && options.online!(d.id))
        .map((d) => d.id),
    )
  }
  return undefined
}

function emitRevokeSideEffects(
  options: RelayServerOptions,
  revokedDeviceId: string,
  reason: DeviceRemovedReason,
  replacedByDeviceId: string | undefined,
  result: {
    updatedGroups: GroupRecordWire[]
    updatedReplies: Array<{ groupId: string; messageId: string; reply: GroupReplyWire }>
    superHostChanged: boolean
    nextSuperHost: SuperHostInfo | null
  },
): void {
  safeCallback(() => options.onDeviceRevoked?.(revokedDeviceId, reason, replacedByDeviceId))
  if (result.updatedGroups.length > 0) {
    safeCallback(() => options.onGroupsChanged?.(options.store.listGroups()))
  }
  for (const updated of result.updatedReplies) {
    safeCallback(() => options.onGroupReplyChanged?.(updated.groupId, updated.messageId, updated.reply))
  }
  if (result.superHostChanged) {
    safeCallback(() => options.onSuperHostChanged?.(result.nextSuperHost, 'failover_revoke'))
  }
}

function requireActiveDevice(options: RelayServerOptions, tokenHash: string): DeviceRecord {
  const current = options.store.deviceByTokenHash(tokenHash)
  if (!current || current.revoked) {
    throw new HttpError(401, 'unauthorized', 'unknown or revoked device')
  }
  return current
}

function sanitizeDeviceName(raw: string): string {
  return raw
    .replace(/[\x00-\x1f\x7f]/g, ' ')
    .replaceAll('-->', '-- >')
    .replace(/\s+/g, ' ')
    .trim()
    .slice(0, MAX_DEVICE_NAME_LENGTH)
}

function authenticate(
  options: RelayServerOptions,
  now: number,
  request: IncomingMessage,
  response: ServerResponse,
): DeviceRecord | null {
  const header = request.headers.authorization
  if (typeof header !== 'string' || !header.startsWith('Bearer ')) {
    sendError(response, 401, 'unauthorized', 'missing bearer token')
    return null
  }
  const token = header.slice('Bearer '.length).trim()
  if (token === '') {
    sendError(response, 401, 'unauthorized', 'missing bearer token')
    return null
  }
  const device = options.store.deviceByTokenHash(sha256(token))
  if (!device || device.revoked) {
    sendError(response, 401, 'unauthorized', 'unknown or revoked device')
    return null
  }
  options.store.touchDevice(device.id, now)
  return device
}

function requireMemory(options: RelayServerOptions): MemoryStore {
  if (!options.memory) throw new HttpError(404, 'not_found', 'memory is not configured')
  return options.memory
}

function toDeviceInfo(device: DeviceRecord, options: RelayServerOptions): DeviceInfo {
  const capabilities = options.capabilitiesOf?.(device.id)
  const info: DeviceInfo = {
    deviceId: device.id,
    name: device.name,
    platform: device.platform as DevicePlatform,
    online: options.online?.(device.id) ?? false,
    lastSeen: device.lastSeen,
    bots: options.botsOf?.(device.id) ?? [],
  }
  if (capabilities) info.capabilities = capabilities
  return info
}

function readRawBuffer(request: IncomingMessage, limit: number, timeoutMs = 30_000): Promise<Buffer> {
  return new Promise((resolve, reject) => {
    const chunks: Buffer[] = []
    let size = 0
    let settled = false
    const timer =
      timeoutMs > 0
        ? setTimeout(() => {
            if (settled) return
            settled = true
            request.pause()
            reject(new HttpError(408, 'bad_request', 'request body timeout', true))
          }, timeoutMs)
        : null
    timer?.unref?.()

    const cleanup = (): void => {
      if (timer) clearTimeout(timer)
    }

    request.on('data', (chunk: Buffer) => {
      if (settled) return
      size += chunk.length
      if (size > limit) {
        settled = true
        cleanup()
        request.pause()
        reject(new HttpError(413, 'payload_too_large', 'snapshot exceeds maximum size', true))
        return
      }
      chunks.push(chunk)
    })
    request.on('end', () => {
      if (settled) return
      settled = true
      cleanup()
      resolve(Buffer.concat(chunks))
    })
    request.on('error', (error) => {
      if (settled) return
      settled = true
      cleanup()
      reject(error)
    })
  })
}

function readJson(request: IncomingMessage, limit = BODY_LIMIT, timeoutMs = 30_000): Promise<unknown> {
  return new Promise((resolve, reject) => {
    const chunks: Buffer[] = []
    let size = 0
    let settled = false
    const timer =
      timeoutMs > 0
        ? setTimeout(() => {
            if (settled) return
            settled = true
            request.pause()
            reject(new HttpError(408, 'bad_request', 'request body timeout', true))
          }, timeoutMs)
        : null
    timer?.unref?.()

    const cleanup = (): void => {
      if (timer) clearTimeout(timer)
    }

    request.on('data', (chunk: Buffer) => {
      if (settled) return
      size += chunk.length
      if (size > limit) {
        settled = true
        cleanup()
        request.pause()
        reject(new HttpError(413, 'payload_too_large', 'body too large', true))
        return
      }
      chunks.push(chunk)
    })
    request.on('end', () => {
      if (settled) return
      settled = true
      cleanup()
      if (chunks.length === 0) {
        resolve(null)
        return
      }
      try {
        resolve(JSON.parse(Buffer.concat(chunks).toString('utf8')))
      } catch {
        reject(new HttpError(400, 'bad_request', 'body is not valid JSON'))
      }
    })
    request.on('error', (error) => {
      if (settled) return
      settled = true
      cleanup()
      reject(error)
    })
  })
}

function isPlatform(value: unknown): value is DevicePlatform {
  return value === 'android' || value === 'desktop' || value === 'cli' || value === 'unknown'
}

function sendJson(response: ServerResponse, status: number, body: unknown, closeConnection = false): void {
  if (response.headersSent || response.writableEnded || response.destroyed) return
  const payload = JSON.stringify(body)
  const headers: Record<string, string | number> = {
    'content-type': 'application/json; charset=utf-8',
    'content-length': Buffer.byteLength(payload),
  }
  if (closeConnection) headers.connection = 'close'
  response.writeHead(status, headers)
  response.end(payload, () => {
    if (closeConnection) response.socket?.destroy()
  })
}

function sendError(
  response: ServerResponse,
  status: number,
  code: ErrorCode,
  message: string,
  closeConnection = false,
): void {
  const body: ApiErrorBody = { code, message }
  sendJson(response, status, body, closeConnection)
}

class HttpError extends Error {
  readonly status: number
  readonly code: ErrorCode
  readonly closeConnection: boolean

  constructor(status: number, code: ErrorCode, message: string, closeConnection = false) {
    super(message)
    this.status = status
    this.code = code
    this.closeConnection = closeConnection
  }
}

function clientIp(request: IncomingMessage): string {
  const remote = request.socket.remoteAddress ?? 'unknown'
  return remote.startsWith('::ffff:') ? remote.slice('::ffff:'.length) : remote
}

class FailureRateLimiter {
  private readonly maxFailures: number
  private readonly windowMs: number
  private readonly failures = new Map<string, number[]>()

  constructor(maxFailures: number, windowMs: number) {
    this.maxFailures = maxFailures
    this.windowMs = windowMs
  }

  isLimited(key: string, now: number): boolean {
    return this.prune(key, now).length >= this.maxFailures
  }

  recordFailure(key: string, now: number): void {
    const timestamps = this.prune(key, now)
    timestamps.push(now)
    this.failures.delete(key)
    this.failures.set(key, timestamps)
    if (this.failures.size > MAX_FAILURE_KEYS) {
      for (const entryKey of [...this.failures.keys()]) {
        if (this.failures.size <= MAX_FAILURE_KEYS) break
        this.prune(entryKey, now)
      }
      while (this.failures.size > MAX_FAILURE_KEYS) {
        const oldestKey = this.failures.keys().next().value
        if (oldestKey === undefined) break
        this.failures.delete(oldestKey)
      }
    }
  }

  private prune(key: string, now: number): number[] {
    const existing = this.failures.get(key)
    if (!existing) return []
    const cutoff = now - this.windowMs
    const recent = existing.filter((timestamp) => timestamp > cutoff)
    if (recent.length === 0) this.failures.delete(key)
    else if (recent.length !== existing.length) this.failures.set(key, recent)
    return recent
  }
}

function decodeGroupSegment(raw: string, label: string, allowColon = false): string {
  let decoded: string
  try {
    decoded = decodeURIComponent(raw).trim()
  } catch {
    throw new HttpError(400, 'bad_request', `malformed ${label}`)
  }
  if (!decoded || decoded.includes('/') || decoded.includes('\\') || decoded === '.' || decoded === '..') {
    throw new HttpError(400, 'bad_request', `invalid ${label}`)
  }
  if (!allowColon && decoded.length > 128) {
    throw new HttpError(400, 'bad_request', `invalid ${label}`)
  }
  return decoded
}

async function handleGroupRoutes(
  options: RelayServerOptions,
  now: () => number,
  request: IncomingMessage,
  response: ServerResponse,
  url: URL,
  method: string,
): Promise<boolean> {
  const currentNow = now()
  const device = authenticate(options, currentNow, request, response)
  if (!device || response.writableEnded) return true

  if (url.pathname === '/v1/groups' && method === 'GET') {
    const body: GroupListResponse = { groups: options.store.listGroups() }
    sendJson(response, 200, body)
    return true
  }

  if (url.pathname === '/v1/groups' && method === 'POST') {
    const payload = await readJson(request, GROUP_META_BODY_LIMIT)
    const activeDevice = requireActiveDevice(options, device.tokenHash)
    const writeNow = now()
    options.store.touchDevice(activeDevice.id, writeNow)
    if (typeof payload !== 'object' || payload === null || Array.isArray(payload)) {
      throw new HttpError(400, 'bad_request', 'body must be an object')
    }
    const req = payload as Partial<CreateGroupRequest>
    if (typeof req.name !== 'string') {
      throw new HttpError(400, 'bad_request', 'name is required')
    }
    const group = options.store.createGroup(
      {
        id: typeof req.id === 'string' ? req.id : undefined,
        name: req.name,
        projectBrief: typeof req.projectBrief === 'string' ? req.projectBrief : undefined,
        workingDir: req.workingDir,
        memberBotRefs: Array.isArray(req.memberBotRefs) ? req.memberBotRefs : undefined,
        enabledInSuper: req.enabledInSuper,
      },
      writeNow,
    )
    const groups = options.store.listGroups()
    options.onGroupsChanged?.(groups)
    const body: GroupResponse = { group, groups }
    sendJson(response, 201, body)
    return true
  }

  if (!url.pathname.startsWith('/v1/groups/')) return false
  const parts = url.pathname.slice('/v1/groups/'.length).split('/')

  if (parts.length === 1) {
    const groupId = decodeGroupSegment(parts[0]!, 'group id')
    if (method === 'GET') {
      const group = options.store.getGroup(groupId)
      if (!group) throw new HttpError(404, 'not_found', `group not found: ${groupId}`)
      const body: GroupResponse = { group }
      sendJson(response, 200, body)
      return true
    }
    if (method === 'PATCH') {
      const payload = await readJson(request, GROUP_META_BODY_LIMIT)
      const activeDevice = requireActiveDevice(options, device.tokenHash)
      const writeNow = now()
      options.store.touchDevice(activeDevice.id, writeNow)
      if (typeof payload !== 'object' || payload === null || Array.isArray(payload)) {
        throw new HttpError(400, 'bad_request', 'body must be an object')
      }
      const req = payload as UpdateGroupRequest
      const group = options.store.updateGroup(groupId, req, writeNow)
      const groups = options.store.listGroups()
      options.onGroupsChanged?.(groups)
      const body: GroupResponse = { group, groups }
      sendJson(response, 200, body)
      return true
    }
    if (method === 'DELETE') {
      const deleted = options.store.deleteGroup(groupId, currentNow)
      if (!deleted) throw new HttpError(404, 'not_found', `group not found: ${groupId}`)
      const groups = options.store.listGroups()
      options.onGroupsChanged?.(groups)
      const body: DeleteGroupResponse = { deleted: groupId, groups }
      sendJson(response, 200, body)
      return true
    }
    return false
  }

  if (parts.length === 2 && parts[1] === 'members' && method === 'POST') {
    const groupId = decodeGroupSegment(parts[0]!, 'group id')
    const payload = await readJson(request, BODY_LIMIT)
    const activeDevice = requireActiveDevice(options, device.tokenHash)
    const writeNow = now()
    options.store.touchDevice(activeDevice.id, writeNow)
    if (typeof payload !== 'object' || payload === null || Array.isArray(payload)) {
      throw new HttpError(400, 'bad_request', 'body must be an object')
    }
    const req = payload as Partial<InviteGroupMembersRequest>
    if (!Array.isArray(req.botRefs)) {
      throw new HttpError(400, 'bad_request', 'botRefs array is required')
    }
    const group = options.store.inviteGroupMembers(groupId, req.botRefs, writeNow)
    const groups = options.store.listGroups()
    options.onGroupsChanged?.(groups)
    const body: GroupResponse = { group, groups }
    sendJson(response, 200, body)
    return true
  }

  if (parts.length === 3 && parts[1] === 'members' && method === 'DELETE') {
    const groupId = decodeGroupSegment(parts[0]!, 'group id')
    const botRef = decodeGroupSegment(parts[2]!, 'botRef', true)
    const group = options.store.kickGroupMember(groupId, botRef, currentNow)
    const groups = options.store.listGroups()
    options.onGroupsChanged?.(groups)
    const body: GroupResponse = { group, groups }
    sendJson(response, 200, body)
    return true
  }

  if (parts.length === 2 && parts[1] === 'messages') {
    const groupId = decodeGroupSegment(parts[0]!, 'group id')
    if (method === 'GET') {
      const limitRaw = url.searchParams.get('limit')
      const beforeRaw = url.searchParams.get('before')
      const limit = limitRaw ? (/^\d+$/.test(limitRaw) ? Number.parseInt(limitRaw, 10) : Number.NaN) : 40
      const before = beforeRaw ? (/^-?\d+$/.test(beforeRaw) ? Number.parseInt(beforeRaw, 10) : Number.NaN) : null
      if (limitRaw && (!Number.isSafeInteger(limit) || limit < 1)) {
        throw new HttpError(400, 'bad_request', 'invalid limit parameter')
      }
      if (beforeRaw && (before === null || !Number.isSafeInteger(before))) {
        throw new HttpError(400, 'bad_request', 'invalid before parameter')
      }
      const page: GroupFeedPageResponse = options.store.listGroupMessages(groupId, limit, before)
      sendJson(response, 200, page)
      return true
    }
    if (method === 'POST') {
      const payload = await readJson(request, GROUP_MESSAGE_BODY_LIMIT)
      const activeDevice = requireActiveDevice(options, device.tokenHash)
      const writeNow = now()
      options.store.touchDevice(activeDevice.id, writeNow)
      if (typeof payload !== 'object' || payload === null || Array.isArray(payload)) {
        throw new HttpError(400, 'bad_request', 'body must be an object')
      }
      const req = payload as Partial<CreateGroupMessageRequest>
      if (typeof req.text !== 'string') {
        throw new HttpError(400, 'bad_request', 'text is required')
      }
      const result = options.store.createGroupMessage(
        groupId,
        {
          id: typeof req.id === 'string' ? req.id : undefined,
          senderDeviceId: activeDevice.id,
          text: req.text,
          images: Array.isArray(req.images) ? req.images : [],
          attachments: Array.isArray(req.attachments) ? req.attachments : [],
          targetBotRefs: Array.isArray(req.targetBotRefs) ? req.targetBotRefs : [],
          isBroadcast: Boolean(req.isBroadcast),
          initialReplies: Array.isArray(req.initialReplies) ? req.initialReplies : [],
        },
        writeNow,
      )
      if (result.created) {
        options.onGroupMessageChanged?.(groupId, result.message, activeDevice.id)
      }
      const body: GroupMessageResponse = { message: result.message }
      sendJson(response, 201, body)
      return true
    }
    return false
  }

  if (parts.length === 5 && parts[1] === 'messages' && parts[3] === 'replies' && method === 'PUT') {
    const groupId = decodeGroupSegment(parts[0]!, 'group id')
    const messageId = decodeGroupSegment(parts[2]!, 'message id')
    const botRef = decodeGroupSegment(parts[4]!, 'botRef', true)
    const payload = await readJson(request, GROUP_REPLY_BODY_LIMIT)
    const activeDevice = requireActiveDevice(options, device.tokenHash)
    const writeNow = now()
    options.store.touchDevice(activeDevice.id, writeNow)
    if (typeof payload !== 'object' || payload === null || Array.isArray(payload)) {
      throw new HttpError(400, 'bad_request', 'body must be an object')
    }
    const req = payload as Partial<UpsertGroupReplyRequest>
    if (typeof req.botName !== 'string' || typeof req.deviceId !== 'string' || typeof req.status !== 'string') {
      throw new HttpError(400, 'bad_request', 'botName, deviceId, and status are required')
    }
    const result = options.store.upsertGroupReply(
      groupId,
      messageId,
      botRef,
      {
        botName: req.botName,
        botAvatar: req.botAvatar,
        deviceId: req.deviceId,
        sessionId: req.sessionId,
        runId: req.runId,
        status: req.status,
        text: typeof req.text === 'string' ? req.text : '',
        cards: Array.isArray(req.cards) ? req.cards : [],
        pendingQuestion: req.pendingQuestion,
        error: req.error,
        updatedAt: req.updatedAt,
        attempt: req.attempt,
        revision: req.revision,
        stage: req.stage,
      },
      writeNow,
    )
    if (result.changed) {
      options.onGroupReplyChanged?.(groupId, messageId, result.reply, activeDevice.id)
    }
    const body: GroupReplyResponse = { reply: result.reply }
    sendJson(response, 200, body)
    return true
  }

  return false
}

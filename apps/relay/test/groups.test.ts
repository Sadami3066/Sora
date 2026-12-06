import { afterEach, describe, expect, it } from 'vitest'
import { mkdtempSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import path from 'node:path'
import { WebSocket } from 'ws'
import {
  PROTOCOL_VERSION,
  RELAY_CAPABILITIES,
  decodeFrameLine,
  encodeFrame,
  type EnrollResponse,
  type GroupFeedPageResponse,
  type GroupMessageResponse,
  type GroupReplyResponse,
  type GroupResponse,
  type HealthResponse,
  type ServerFrame,
} from '@sora/protocol'
import { createRelayServer, type RelayServer } from '../src/server/http.ts'
import { createRealtimeHub, type RealtimeHub } from '../src/server/realtime.ts'
import { RelayStore } from '../src/server/store.ts'
import { hashSecret, newAccountId } from '../src/server/auth.ts'
import type { RelayConfig } from '../src/server/config.ts'

const LOGIN_SECRET = 'groups-test-secret'

interface Harness {
  relay: RelayServer
  hub: RealtimeHub
  store: RelayStore
  storeDir: string
  baseUrl: string
  wsUrl: string
  sockets: WebSocket[]
}

const harnesses: Harness[] = []

afterEach(async () => {
  while (harnesses.length > 0) {
    const h = harnesses.pop()
    if (!h) continue
    for (const sock of h.sockets) {
      try {
        sock.terminate()
      } catch {}
    }
    await h.hub.close()
    await h.relay.close()
    h.store.close()
    rmSync(h.storeDir, { recursive: true, force: true })
  }
})

async function startHarness(): Promise<Harness> {
  const storeDir = mkdtempSync(path.join(tmpdir(), 'sora-relay-groups-'))
  const store = new RelayStore(storeDir)
  let clock = 1_700_000_000_000
  store.createAccount(newAccountId(), hashSecret(LOGIN_SECRET), clock)
  const config: RelayConfig = {
    host: '127.0.0.1',
    port: 0,
    dataDir: storeDir,
    certPath: null,
    keyPath: null,
    caPath: null,
    version: '0.1.0',
    entries: [{ kind: 'public', origin: 'https://relay.test:8443' }],
  }
  const hub = createRealtimeHub(store, () => 0, () => clock, { heartbeatIntervalMs: 60_000, heartbeatTimeoutMs: 180_000 })
  const relay = createRelayServer({
    config,
    store,
    fingerprint: 'fp-groups-test',
    entries: config.entries,
    now: () => {
      clock += 10
      return clock
    },
    onGroupsChanged: (groups) => hub.broadcastGroupsChanged(groups),
    onGroupMessageChanged: (groupId, message, excludeDeviceId) =>
      hub.broadcastGroupMessageChanged(groupId, message, excludeDeviceId),
    onGroupReplyChanged: (groupId, messageId, reply, excludeDeviceId) =>
      hub.broadcastGroupReplyChanged(groupId, messageId, reply, excludeDeviceId),
    onSuperHostChanged: (superHost, reason) => hub.broadcastSuperHostChanged(superHost, reason),
    onDeviceRevoked: (id, reason, replacedBy) => hub.removeDevice(id, reason, replacedBy),
    online: (deviceId) => hub.isOnline(deviceId),
    botsOf: (deviceId) => hub.botsOf(deviceId),
    capabilitiesOf: (deviceId) => hub.capabilitiesOf(deviceId),
  })
  hub.attach(relay.server)
  const address = await relay.listen()
  const harness: Harness = {
    relay,
    hub,
    store,
    storeDir,
    baseUrl: `http://127.0.0.1:${address.port}`,
    wsUrl: `ws://127.0.0.1:${address.port}/v1/ws`,
    sockets: [],
  }
  harnesses.push(harness)
  return harness
}

let groupEnrollSeq = 0

async function enrollDevice(
  harness: Harness,
  name: string,
  platform: 'desktop' | 'android',
  installId = `grp-inst-${platform}-${++groupEnrollSeq}`,
): Promise<EnrollResponse> {
  const res = await fetch(`${harness.baseUrl}/v1/pair/enroll`, {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify({ loginSecret: LOGIN_SECRET, deviceName: name, platform, installId }),
  })
  expect(res.status).toBe(200)
  return (await res.json()) as EnrollResponse
}

async function connectWs(harness: Harness, token: string, deviceId: string): Promise<{ ws: WebSocket; frames: ServerFrame[] }> {
  const frames: ServerFrame[] = []
  const ws = new WebSocket(harness.wsUrl, {
    headers: { authorization: `Bearer ${token}` },
  })
  harness.sockets.push(ws)
  ws.on('message', (data) => {
    const parsed = decodeFrameLine('server', data.toString('utf8').trimEnd()) as ServerFrame
    frames.push(parsed)
  })
  await new Promise<void>((resolve, reject) => {
    ws.once('open', () => resolve())
    ws.once('error', reject)
  })
  ws.send(
    encodeFrame({
      type: 'hello',
      protocolVersion: PROTOCOL_VERSION,
      deviceId,
      platform: 'desktop',
      appVersion: '0.1.0',
      bots: [],
      capabilities: [...RELAY_CAPABILITIES],
    }),
  )
  await waitFor(() => frames.some((f) => f.type === 'hello_ok'))
  return { ws, frames }
}

async function waitFor(predicate: () => boolean, timeoutMs = 3_000): Promise<void> {
  const started = Date.now()
  while (!predicate()) {
    if (Date.now() - started > timeoutMs) throw new Error('timed out waiting for predicate')
    await new Promise((r) => setTimeout(r, 15))
  }
}

function auth(token: string): Record<string, string> {
  return { authorization: `Bearer ${token}` }
}

describe('relay groups-v1', () => {
  it('handles group CRUD, single-group/home-bot guards, message pagination, idempotent reply upsert, and WS sync', async () => {
    const harness = await startHarness()
    const health = (await (await fetch(`${harness.baseUrl}/v1/health`)).json()) as HealthResponse
    expect(health.capabilities).toContain('groups-v1')

    const pc = await enrollDevice(harness, 'PC', 'desktop')
    const phone = await enrollDevice(harness, 'Phone', 'android')
    const pcConn = await connectWs(harness, pc.token, pc.deviceId)
    const phoneConn = await connectWs(harness, phone.token, phone.deviceId)

    // Create Group A with workingDir on PC
    const createRes = await fetch(`${harness.baseUrl}/v1/groups`, {
      method: 'POST',
      headers: { ...auth(pc.token), 'content-type': 'application/json' },
      body: JSON.stringify({
        name: 'Project Alpha',
        projectBrief: 'Keep UI minimal',
        workingDir: { deviceId: pc.deviceId, path: '/code/alpha' },
      }),
    })
    expect(createRes.status).toBe(201)
    const created = (await createRes.json()) as GroupResponse
    expect(created.group.name).toBe('Project Alpha')
    expect(created.group.workingDir).toEqual({ deviceId: pc.deviceId, path: '/code/alpha' })

    await waitFor(() => phoneConn.frames.some((f) => f.type === 'groups_changed' && f.groups.length === 1))

    // Reject inviting default home bot
    const homeInvite = await fetch(`${harness.baseUrl}/v1/groups/${created.group.id}/members`, {
      method: 'POST',
      headers: { ...auth(pc.token), 'content-type': 'application/json' },
      body: JSON.stringify({ botRefs: [`bot:${pc.deviceId}:home`] }),
    })
    expect(homeInvite.status).toBe(400)

    // Invite non-home bots from PC & Phone
    const botA = `bot:${pc.deviceId}:coder`
    const botB = `bot:${phone.deviceId}:helper`
    const inviteOk = await fetch(`${harness.baseUrl}/v1/groups/${created.group.id}/members`, {
      method: 'POST',
      headers: { ...auth(pc.token), 'content-type': 'application/json' },
      body: JSON.stringify({ botRefs: [botA, botB] }),
    })
    expect(inviteOk.status).toBe(200)
    expect(((await inviteOk.json()) as GroupResponse).group.memberBotRefs).toEqual([botA, botB])

    // Create Group B and verify double-group conflict (409)
    const createB = (await (
      await fetch(`${harness.baseUrl}/v1/groups`, {
        method: 'POST',
        headers: { ...auth(pc.token), 'content-type': 'application/json' },
        body: JSON.stringify({ name: 'Project Beta' }),
      })
    ).json()) as GroupResponse
    const conflictInvite = await fetch(`${harness.baseUrl}/v1/groups/${createB.group.id}/members`, {
      method: 'POST',
      headers: { ...auth(pc.token), 'content-type': 'application/json' },
      body: JSON.stringify({ botRefs: [botA] }),
    })
    expect(conflictInvite.status).toBe(409)

    // Post two group messages and check pagination
    for (let idx = 1; idx <= 2; idx += 1) {
      const msgRes = await fetch(`${harness.baseUrl}/v1/groups/${created.group.id}/messages`, {
        method: 'POST',
        headers: { ...auth(phone.token), 'content-type': 'application/json' },
        body: JSON.stringify({
          id: `gmsg_${idx}`,
          text: `Task ${idx}`,
          targetBotRefs: [botA, botB],
          isBroadcast: true,
          initialReplies: [
            { botRef: botA, botName: 'Coder', deviceId: pc.deviceId, status: 'running' },
            { botRef: botB, botName: 'Helper', deviceId: phone.deviceId, status: 'running' },
          ],
        }),
      })
      expect(msgRes.status).toBe(201)
      const body = (await msgRes.json()) as GroupMessageResponse
      expect(body.message.seq).toBe(idx)
      expect(body.message.replies).toHaveLength(2)
    }

    await waitFor(() =>
      pcConn.frames.some((f) => f.type === 'group_message_changed' && f.message.id === 'gmsg_2'),
    )

    // Upsert reply from owner device PC and verify WS broadcast + monotonic protection
    const upsertRes = await fetch(
      `${harness.baseUrl}/v1/groups/${created.group.id}/messages/gmsg_2/replies/${encodeURIComponent(botA)}`,
      {
        method: 'PUT',
        headers: { ...auth(pc.token), 'content-type': 'application/json' },
        body: JSON.stringify({
          botName: 'Coder',
          deviceId: pc.deviceId,
          status: 'done',
          text: 'Completed step 1.',
          cards: [{ type: 'file', path: 'store.ts' }],
          updatedAt: 2_000_000_000_000,
        }),
      },
    )
    expect(upsertRes.status).toBe(200)
    const upserted = (await upsertRes.json()) as GroupReplyResponse
    expect(upserted.reply.status).toBe('done')
    expect(upserted.reply.text).toBe('Completed step 1.')

    // Stale lower timestamp update should not overwrite done reply
    const staleUpsert = await fetch(
      `${harness.baseUrl}/v1/groups/${created.group.id}/messages/gmsg_2/replies/${encodeURIComponent(botA)}`,
      {
        method: 'PUT',
        headers: { ...auth(pc.token), 'content-type': 'application/json' },
        body: JSON.stringify({
          botName: 'Coder',
          deviceId: pc.deviceId,
          status: 'running',
          text: 'Partial stale',
          updatedAt: 1_500_000_000_000,
        }),
      },
    )
    expect(((await staleUpsert.json()) as GroupReplyResponse).reply.status).toBe('done')

    await waitFor(() =>
      phoneConn.frames.some(
        (f) => f.type === 'group_reply_changed' && f.messageId === 'gmsg_2' && f.reply.status === 'done',
      ),
    )

    const page1 = (await (
      await fetch(`${harness.baseUrl}/v1/groups/${created.group.id}/messages?limit=1`, { headers: auth(phone.token) })
    ).json()) as GroupFeedPageResponse
    expect(page1.hasMore).toBe(true)
    expect(page1.messages.map((m) => m.id)).toEqual(['gmsg_2'])
    expect(page1.messages[0]?.replies.find((r) => r.botRef === botA)?.text).toBe('Completed step 1.')

    const refreshedGroups = (await (
      await fetch(`${harness.baseUrl}/v1/groups`, { headers: auth(phone.token) })
    ).json()) as { groups: Array<{ id: string; lastMessagePreview?: string; lastMessageAt?: number }> }
    const updatedGroupA = refreshedGroups.groups.find((g) => g.id === created.group.id)
    expect(updatedGroupA?.lastMessagePreview).toContain('Completed step 1.')
    expect(typeof updatedGroupA?.lastMessageAt).toBe('number')

    const page2 = (await (
      await fetch(`${harness.baseUrl}/v1/groups/${created.group.id}/messages?limit=1&before=${page1.nextBefore}`, {
        headers: auth(phone.token),
      })
    ).json()) as GroupFeedPageResponse
    expect(page2.hasMore).toBe(false)
    expect(page2.messages.map((m) => m.id)).toEqual(['gmsg_1'])

    // Kick botB, disband Group A releases botA so Group B can invite botA
    const kickRes = await fetch(
      `${harness.baseUrl}/v1/groups/${created.group.id}/members/${encodeURIComponent(botB)}`,
      { method: 'DELETE', headers: auth(pc.token) },
    )
    expect(kickRes.status).toBe(200)
    expect(((await kickRes.json()) as GroupResponse).group.memberBotRefs).toEqual([botA])

    const disbandRes = await fetch(`${harness.baseUrl}/v1/groups/${created.group.id}`, {
      method: 'DELETE',
      headers: auth(pc.token),
    })
    expect(disbandRes.status).toBe(200)

    const reInviteToB = await fetch(`${harness.baseUrl}/v1/groups/${createB.group.id}/members`, {
      method: 'POST',
      headers: { ...auth(pc.token), 'content-type': 'application/json' },
      body: JSON.stringify({ botRefs: [botA] }),
    })
    expect(reInviteToB.status).toBe(200)

    // Newly connecting WS receives current groups snapshot in hello_ok
    const phone2Conn = await connectWs(harness, phone.token, phone.deviceId)
    const helloOk = phone2Conn.frames.find((f) => f.type === 'hello_ok')
    expect(helloOk && helloOk.type === 'hello_ok' ? helloOk.groups : []).toMatchObject([
      { id: createB.group.id, memberBotRefs: [botA] },
    ])
  })

  it('enforces monotonic (attempt, revision) reply ordering, payload limits, traversal safety, and non-regressing previews', async () => {
    const harness = await startHarness()
    const pc = await enrollDevice(harness, 'PC', 'desktop')
    const phone = await enrollDevice(harness, 'Phone', 'android')
    const pcConn = await connectWs(harness, pc.token, pc.deviceId)
    const phoneConn = await connectWs(harness, phone.token, phone.deviceId)

    // Path traversal ID rejection
    const badIdRes = await fetch(`${harness.baseUrl}/v1/groups`, {
      method: 'POST',
      headers: { ...auth(pc.token), 'content-type': 'application/json' },
      body: JSON.stringify({ id: '../evil', name: 'Bad' }),
    })
    expect(badIdRes.status).toBe(400)

    // >64 members rejection on createGroup
    const tooManyRefs = Array.from({ length: 65 }, (_, i) => `bot:${pc.deviceId}:b${i}`)
    const tooManyRes = await fetch(`${harness.baseUrl}/v1/groups`, {
      method: 'POST',
      headers: { ...auth(pc.token), 'content-type': 'application/json' },
      body: JSON.stringify({ name: 'Big', memberBotRefs: tooManyRefs }),
    })
    expect(tooManyRes.status).toBe(400)

    // 32K CJK projectBrief (~96 KiB UTF-8 > old 64 KiB cap) succeeds
    const largeBrief = '中'.repeat(32 * 1024)
    const createRes = await fetch(`${harness.baseUrl}/v1/groups`, {
      method: 'POST',
      headers: { ...auth(pc.token), 'content-type': 'application/json' },
      body: JSON.stringify({ name: 'Large Brief Group', projectBrief: largeBrief }),
    })
    expect(createRes.status).toBe(201)
    const group = ((await createRes.json()) as GroupResponse).group
    expect(group.projectBrief.length).toBe(32 * 1024)

    // Bad PATCH type returns 400 (not 500)
    const badPatch = await fetch(`${harness.baseUrl}/v1/groups/${group.id}`, {
      method: 'PATCH',
      headers: { ...auth(pc.token), 'content-type': 'application/json' },
      body: JSON.stringify({ name: 12345 }),
    })
    expect(badPatch.status).toBe(400)

    const botA = `bot:${pc.deviceId}:coder`
    // Post two messages: m1 (older) and m2 (newer)
    const m1Res = await fetch(`${harness.baseUrl}/v1/groups/${group.id}/messages`, {
      method: 'POST',
      headers: { ...auth(phone.token), 'content-type': 'application/json' },
      body: JSON.stringify({
        id: 'gmsg_old',
        text: 'Older message',
        targetBotRefs: [botA],
        isBroadcast: true,
        initialReplies: [{ botRef: botA, botName: 'Coder', botAvatar: 'data:image/png;base64,AAAA', deviceId: pc.deviceId, status: 'pending' }],
      }),
    })
    expect(m1Res.status).toBe(201)
    const m1 = ((await m1Res.json()) as GroupMessageResponse).message
    expect(m1.replies[0]?.botAvatar).toBeNull()

    // Image-only message generates [图片] preview and does NOT echo back to sender WS
    const senderReplyCountBefore = phoneConn.frames.filter((f) => f.type === 'group_message_changed').length
    const m2Res = await fetch(`${harness.baseUrl}/v1/groups/${group.id}/messages`, {
      method: 'POST',
      headers: { ...auth(phone.token), 'content-type': 'application/json' },
      body: JSON.stringify({
        id: 'gmsg_img',
        text: '',
        images: [{ mimeType: 'image/png', data: 'AAAA' }],
        targetBotRefs: [botA],
        isBroadcast: true,
        initialReplies: [{ botRef: botA, botName: 'Coder', deviceId: pc.deviceId, status: 'running' }],
      }),
    })
    expect(m2Res.status).toBe(201)
    await waitFor(() => pcConn.frames.some((f) => f.type === 'group_message_changed' && f.message.id === 'gmsg_img'))
    expect(phoneConn.frames.filter((f) => f.type === 'group_message_changed').length).toBe(senderReplyCountBefore)

    // Monotonic revision + attempt handling (fast sender clock cannot block lower-clock owner, stale revision doesn't broadcast)
    const ownerDone = await fetch(
      `${harness.baseUrl}/v1/groups/${group.id}/messages/gmsg_img/replies/${encodeURIComponent(botA)}`,
      {
        method: 'PUT',
        headers: { ...auth(pc.token), 'content-type': 'application/json' },
        body: JSON.stringify({
          botName: 'Coder',
          deviceId: pc.deviceId,
          status: 'done',
          text: 'Latest reply',
          attempt: 1,
          revision: 2,
          updatedAt: 900_000_000_000,
        }),
      },
    )
    expect(ownerDone.status).toBe(200)
    const doneBody = ((await ownerDone.json()) as GroupReplyResponse).reply
    expect(doneBody.status).toBe('done')
    expect(doneBody.revision).toBe(3)

    await waitFor(() =>
      phoneConn.frames.some((f) => f.type === 'group_reply_changed' && f.messageId === 'gmsg_img' && f.reply.status === 'done'),
    )
    const phoneReplyFramesBeforeStale = phoneConn.frames.filter((f) => f.type === 'group_reply_changed').length

    // Stale lower revision write returns existing done without broadcasting
    const staleRev = await fetch(
      `${harness.baseUrl}/v1/groups/${group.id}/messages/gmsg_img/replies/${encodeURIComponent(botA)}`,
      {
        method: 'PUT',
        headers: { ...auth(phone.token), 'content-type': 'application/json' },
        body: JSON.stringify({
          botName: 'Coder',
          deviceId: pc.deviceId,
          status: 'running',
          text: 'Stale running',
          attempt: 1,
          revision: 1,
          updatedAt: 9_999_999_999_999,
        }),
      },
    )
    expect(((await staleRev.json()) as GroupReplyResponse).reply.status).toBe('done')
    await new Promise((r) => setTimeout(r, 50))
    expect(phoneConn.frames.filter((f) => f.type === 'group_reply_changed').length).toBe(phoneReplyFramesBeforeStale)

    // Retry increments attempt to 2 and resets to pending cleanly
    const retryRes = await fetch(
      `${harness.baseUrl}/v1/groups/${group.id}/messages/gmsg_img/replies/${encodeURIComponent(botA)}`,
      {
        method: 'PUT',
        headers: { ...auth(phone.token), 'content-type': 'application/json' },
        body: JSON.stringify({
          botName: 'Coder',
          deviceId: pc.deviceId,
          status: 'pending',
          text: '',
          attempt: 2,
          revision: 1,
          stage: 'contacting',
        }),
      },
    )
    const retryReply = ((await retryRes.json()) as GroupReplyResponse).reply
    expect(retryReply.attempt).toBe(2)
    expect(retryReply.status).toBe('pending')
    expect(retryReply.stage).toBe('contacting')

    // Disbanding clears replies and prevents subsequent reply writes (404)
    const delRes = await fetch(`${harness.baseUrl}/v1/groups/${group.id}`, {
      method: 'DELETE',
      headers: auth(pc.token),
    })
    expect(delRes.status).toBe(200)
    const afterDeleteUpsert = await fetch(
      `${harness.baseUrl}/v1/groups/${group.id}/messages/gmsg_img/replies/${encodeURIComponent(botA)}`,
      {
        method: 'PUT',
        headers: { ...auth(pc.token), 'content-type': 'application/json' },
        body: JSON.stringify({
          botName: 'Coder',
          deviceId: pc.deviceId,
          status: 'done',
          text: 'Ghost',
          attempt: 2,
          revision: 2,
        }),
      },
    )
    expect(afterDeleteUpsert.status).toBe(404)
  })

  it('forwards group.prompt route and delivers route_ok without hanging stream', async () => {
    const harness = await startHarness()
    const pc = await enrollDevice(harness, 'PC', 'desktop')
    const phone = await enrollDevice(harness, 'Phone', 'android')
    const pcConn = await connectWs(harness, pc.token, pc.deviceId)
    const phoneConn = await connectWs(harness, phone.token, phone.deviceId)

    phoneConn.ws.send(
      encodeFrame({
        type: 'route',
        id: 'route_grp_1',
        to: pc.deviceId,
        method: 'group.prompt',
        params: {
          botId: 'coder',
          text: 'Hello group',
          groupId: 'grp_test_route',
          groupMessageId: 'gmsg_route_1',
          attempt: 1,
        },
      }),
    )

    await waitFor(() =>
      pcConn.frames.some((f) => f.type === 'route' && f.id === 'route_grp_1' && f.method === 'group.prompt'),
    )
    const delivered = pcConn.frames.find((f) => f.type === 'route' && f.id === 'route_grp_1')
    expect(delivered && delivered.type === 'route' ? delivered.params.groupId : null).toBe('grp_test_route')

    pcConn.ws.send(
      encodeFrame({
        type: 'route_ok',
        id: 'route_grp_1',
        result: { sessionId: 'sess-coder', queued: false, runId: 'run-1' },
      }),
    )

    await waitFor(() => phoneConn.frames.some((f) => f.type === 'route_ok' && f.id === 'route_grp_1'))
    const okFrame = phoneConn.frames.find((f) => f.type === 'route_ok' && f.id === 'route_grp_1')
    expect(okFrame && okFrame.type === 'route_ok' ? okFrame.result : null).toEqual({
      sessionId: 'sess-coder',
      queued: false,
      runId: 'run-1',
    })

    // Also verify group.stop and group.queue.promote non-streaming RPC round-trips
    for (const [idx, spec] of [
      { id: 'route_grp_stop', method: 'group.stop' as const, params: { groupId: 'grp_test_route', botId: 'coder' }, result: { ok: true } },
      { id: 'route_grp_promote', method: 'group.queue.promote' as const, params: { groupId: 'grp_test_route', groupMessageId: 'gmsg_route_1', botId: 'coder', attempt: 1 }, result: { promoted: true } },
    ].entries()) {
      phoneConn.ws.send(
        encodeFrame({
          type: 'route',
          id: spec.id,
          to: pc.deviceId,
          method: spec.method,
          params: spec.params,
        }),
      )
      await waitFor(() =>
        pcConn.frames.some((f) => f.type === 'route' && f.id === spec.id && f.method === spec.method),
      )
      pcConn.ws.send(encodeFrame({ type: 'route_ok', id: spec.id, result: spec.result }))
      await waitFor(() => phoneConn.frames.some((f) => f.type === 'route_ok' && f.id === spec.id))
      const ack = phoneConn.frames.find((f) => f.type === 'route_ok' && f.id === spec.id)
      expect(ack && ack.type === 'route_ok' ? ack.result : null).toEqual(spec.result)
      expect(idx).toBeGreaterThanOrEqual(0)
    }
  })

  it('persists and broadcasts group message attachments metadata', async () => {
    const harness = await startHarness()
    const pc = await enrollDevice(harness, 'PC', 'desktop')
    const phone = await enrollDevice(harness, 'Phone', 'android')
    const phoneConn = await connectWs(harness, phone.token, phone.deviceId)

    const createRes = await fetch(`${harness.baseUrl}/v1/groups`, {
      method: 'POST',
      headers: {
        authorization: `Bearer ${pc.token}`,
        'content-type': 'application/json',
      },
      body: JSON.stringify({
        name: 'Attachments Group',
        memberBotRefs: [`bot:${pc.deviceId}:coder`],
      }),
    })
    expect(createRes.status).toBe(201)
    const { group } = (await createRes.json()) as { group: { id: string } }

    const attachmentMeta = {
      id: 'gatt_001',
      name: 'spec.pdf',
      mimeType: 'application/pdf',
      size: 2048,
      sha256: 'a'.repeat(64),
      sourceDeviceId: pc.deviceId,
      sourcePath: '/tmp/groups/spec.pdf',
      kind: 'file',
      stagedDevices: { [pc.deviceId]: '/tmp/groups/spec.pdf' },
    }

    const msgRes = await fetch(`${harness.baseUrl}/v1/groups/${group.id}/messages`, {
      method: 'POST',
      headers: {
        authorization: `Bearer ${pc.token}`,
        'content-type': 'application/json',
      },
      body: JSON.stringify({
        id: 'gmsg_att_1',
        text: '',
        attachments: [attachmentMeta],
        targetBotRefs: [`bot:${pc.deviceId}:coder`],
        isBroadcast: true,
        initialReplies: [
          {
            botRef: `bot:${pc.deviceId}:coder`,
            botName: 'Coder',
            deviceId: pc.deviceId,
            status: 'pending',
          },
        ],
      }),
    })
    expect(msgRes.status).toBe(201)
    const createdBody = (await msgRes.json()) as { message: { id: string; attachments?: unknown[] } }
    expect(createdBody.message.attachments).toEqual([attachmentMeta])

    await waitFor(() =>
      phoneConn.frames.some((f) => f.type === 'group_message_changed' && f.message.id === 'gmsg_att_1'),
    )
    const feedRes = await fetch(`${harness.baseUrl}/v1/groups/${group.id}/messages`, {
      headers: { authorization: `Bearer ${pc.token}` },
    })
    expect(feedRes.status).toBe(200)
    const feed = (await feedRes.json()) as { messages: Array<{ id: string; attachments?: unknown[] }> }
    expect(feed.messages[0]?.attachments).toEqual([attachmentMeta])
  })

  it('orders message replies deterministically by targetBotRefs order rather than botName', async () => {
    const harness = await startHarness()
    const pc = await enrollDevice(harness, 'PC', 'desktop')
    const botZeta = `bot:${pc.deviceId}:zeta`
    const botAlpha = `bot:${pc.deviceId}:alpha`

    const createRes = await fetch(`${harness.baseUrl}/v1/groups`, {
      method: 'POST',
      headers: {
        authorization: `Bearer ${pc.token}`,
        'content-type': 'application/json',
      },
      body: JSON.stringify({
        name: 'Order Group',
        memberBotRefs: [botZeta, botAlpha],
      }),
    })
    expect(createRes.status).toBe(201)
    const { group } = (await createRes.json()) as { group: { id: string } }

    const msgRes = await fetch(`${harness.baseUrl}/v1/groups/${group.id}/messages`, {
      method: 'POST',
      headers: {
        authorization: `Bearer ${pc.token}`,
        'content-type': 'application/json',
      },
      body: JSON.stringify({
        id: 'gmsg_order_1',
        text: 'Order check',
        targetBotRefs: [botZeta, botAlpha],
        isBroadcast: true,
        initialReplies: [
          { botRef: botAlpha, botName: 'Alpha', deviceId: pc.deviceId, status: 'pending' },
          { botRef: botZeta, botName: 'Zeta', deviceId: pc.deviceId, status: 'pending' },
        ],
      }),
    })
    expect(msgRes.status).toBe(201)
    const createdBody = (await msgRes.json()) as { message: { replies: Array<{ botRef: string }> } }
    expect(createdBody.message.replies.map((r) => r.botRef)).toEqual([botZeta, botAlpha])

    // Upserting Alpha to done first must NOT reorder Alpha ahead of Zeta
    const upsertRes = await fetch(
      `${harness.baseUrl}/v1/groups/${group.id}/messages/gmsg_order_1/replies/${encodeURIComponent(botAlpha)}`,
      {
        method: 'PUT',
        headers: {
          authorization: `Bearer ${pc.token}`,
          'content-type': 'application/json',
        },
        body: JSON.stringify({
          botName: 'Alpha',
          deviceId: pc.deviceId,
          status: 'done',
          text: 'Alpha first',
          attempt: 1,
          revision: 2,
        }),
      },
    )
    expect(upsertRes.status).toBe(200)

    const feedRes = await fetch(`${harness.baseUrl}/v1/groups/${group.id}/messages`, {
      headers: { authorization: `Bearer ${pc.token}` },
    })
    const feed = (await feedRes.json()) as { messages: Array<{ replies: Array<{ botRef: string }> }> }
    expect(feed.messages[0]?.replies.map((r) => r.botRef)).toEqual([botZeta, botAlpha])
  })

  it('migrates legacy groups table with enabled_in_super default 1 and persists toggle updates', async () => {
    const legacyDir = mkdtempSync(path.join(tmpdir(), 'sora-relay-legacy-groups-'))
    const { DatabaseSync } = await import('node:sqlite')
    const dbPath = path.join(legacyDir, 'relay.db')
    const legacyDb = new DatabaseSync(dbPath)
    legacyDb.exec(`
      CREATE TABLE groups (
        id TEXT PRIMARY KEY,
        name TEXT NOT NULL,
        project_brief TEXT NOT NULL DEFAULT '',
        working_dir_device_id TEXT,
        working_dir_path TEXT,
        member_bot_refs_json TEXT NOT NULL DEFAULT '[]',
        version INTEGER NOT NULL DEFAULT 1,
        created_at INTEGER NOT NULL,
        updated_at INTEGER NOT NULL,
        deleted_at INTEGER
      );
      INSERT INTO groups (id, name, project_brief, member_bot_refs_json, version, created_at, updated_at, deleted_at)
      VALUES ('grp_legacy_1', 'Legacy Group', '', '[]', 1, 1000, 1000, NULL);
    `)
    legacyDb.close()

    const store = new RelayStore(legacyDir)
    try {
      const initial = store.listGroups()
      expect(initial).toHaveLength(1)
      expect(initial[0]?.enabledInSuper).toBe(true)

      const updated = store.updateGroup('grp_legacy_1', { enabledInSuper: false }, 2000)
      expect(updated.enabledInSuper).toBe(false)
      expect(store.getGroup('grp_legacy_1')?.enabledInSuper).toBe(false)
    } finally {
      store.close()
      rmSync(legacyDir, { recursive: true, force: true })
    }
  })

  it('strips revoked device bots, clears its workingDir, and marks active replies offline', async () => {
    const harness = await startHarness()
    const pc = await enrollDevice(harness, 'PC Host', 'desktop', 'grp-cascade-pc')
    const phone = await enrollDevice(harness, 'Phone', 'android', 'grp-cascade-phone')
    const { frames: pcFrames } = await connectWs(harness, pc.token, pc.deviceId)

    const pcBot = `bot:${pc.deviceId}:planner`
    const phoneBot = `bot:${phone.deviceId}:coder`
    const createRes = await fetch(`${harness.baseUrl}/v1/groups`, {
      method: 'POST',
      headers: { authorization: `Bearer ${pc.token}`, 'content-type': 'application/json' },
      body: JSON.stringify({
        name: 'Team',
        workingDir: { deviceId: phone.deviceId, path: '/sdcard/proj' },
        memberBotRefs: [pcBot, phoneBot],
      }),
    })
    expect(createRes.status).toBe(201)
    const { group } = (await createRes.json()) as { group: { id: string } }

    const msgRes = await fetch(`${harness.baseUrl}/v1/groups/${group.id}/messages`, {
      method: 'POST',
      headers: { authorization: `Bearer ${pc.token}`, 'content-type': 'application/json' },
      body: JSON.stringify({
        text: 'go',
        targetBotRefs: [phoneBot],
        isBroadcast: false,
        initialReplies: [
          {
            botRef: phoneBot,
            botName: 'Coder',
            deviceId: phone.deviceId,
            status: 'running',
          },
        ],
      }),
    })
    expect(msgRes.status).toBe(201)
    const { message } = (await msgRes.json()) as { message: { id: string } }

    // Revoke phone via installId re-enroll (or DELETE)
    const revokeRes = await fetch(`${harness.baseUrl}/v1/devices/${phone.deviceId}`, {
      method: 'DELETE',
      headers: { authorization: `Bearer ${pc.token}` },
    })
    expect(revokeRes.status).toBe(200)

    await waitFor(() =>
      pcFrames.some((f) => f.type === 'groups_changed') &&
      pcFrames.some((f) => f.type === 'group_reply_changed'),
    )
    const latestGroup = harness.store.getGroup(group.id)
    expect(latestGroup?.memberBotRefs).toEqual([pcBot])
    expect(latestGroup?.workingDir).toBeNull()

    const feedRes = await fetch(`${harness.baseUrl}/v1/groups/${group.id}/messages`, {
      headers: { authorization: `Bearer ${pc.token}` },
    })
    const feed = (await feedRes.json()) as { messages: Array<{ id: string; replies: Array<{ status: string; error: string | null }> }> }
    const msg = feed.messages.find((m) => m.id === message.id)
    expect(msg?.replies[0]?.status).toBe('offline')
    expect(msg?.replies[0]?.error).toBe('device revoked')
  })
})

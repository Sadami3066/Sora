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
    onGroupMessageChanged: (groupId, message) => hub.broadcastGroupMessageChanged(groupId, message),
    onGroupReplyChanged: (groupId, messageId, reply) => hub.broadcastGroupReplyChanged(groupId, messageId, reply),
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

async function enrollDevice(harness: Harness, name: string, platform: 'desktop' | 'android'): Promise<EnrollResponse> {
  const res = await fetch(`${harness.baseUrl}/v1/pair/enroll`, {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify({ loginSecret: LOGIN_SECRET, deviceName: name, platform }),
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
})

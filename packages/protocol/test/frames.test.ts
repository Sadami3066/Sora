import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { describe, expect, it } from 'vitest'
import {
  MAX_FILE_CHUNK_BYTES,
  MAX_FILE_TRANSFER_BYTES,
  PROTOCOL_VERSION,
  ProtocolError,
  RELAY_CAPABILITIES,
  RouteValidationError,
  UnknownRouteMethodError,
  decodeFrameLine,
  encodeFrame,
  parseClientFrame,
  parseServerFrame,
  validateAbsoluteDevicePath,
  validateRelativeWorkspacePath,
  type ClientFrame,
  type RemoteSessionSummary,
  type ServerFrame,
} from '../src/index.ts'

const vectorDir = fileURLToPath(new URL('../vectors/', import.meta.url))

function readVector(name: string): unknown {
  return JSON.parse(readFileSync(vectorDir + name, 'utf8'))
}

describe('protocol vectors', () => {
  it('parses the client hello vector', () => {
    const frame = parseClientFrame(readVector('client-hello.json'))
    expect(frame.type).toBe('hello')
    expect(frame).toMatchObject({ protocolVersion: PROTOCOL_VERSION, deviceId: 'dev-phone' })
  })

  it('parses the client route vector', () => {
    const frame = parseClientFrame(readVector('client-route.json'))
    expect(frame).toMatchObject({ type: 'route', id: 'req-1', to: 'dev-desktop', method: 'bot.prompt' })
  })

  it('parses the server route event vector', () => {
    const frame = parseServerFrame(readVector('server-route-event.json'))
    expect(frame).toMatchObject({ type: 'route_event', id: 'req-1', seq: 3 })
    if (frame.type !== 'route_event') throw new Error('unexpected frame')
    expect(frame.event).toMatchObject({ type: 'message_update' })
  })

  it('parses the server hello_ok vector', () => {
    const frame = parseServerFrame(readVector('server-hello-ok.json'))
    expect(frame).toMatchObject({ type: 'hello_ok', accountId: 'acct-main', memoryVersion: 12 })
    if (frame.type !== 'hello_ok') throw new Error('unexpected frame')
    expect(frame.devices).toHaveLength(2)
    expect(frame.devices[1]?.online).toBe(false)
  })

  it('round-trips every frame through encode/decode', () => {
    const frames: Array<ClientFrame | ServerFrame> = [
      parseClientFrame(readVector('client-hello.json')),
      parseClientFrame(readVector('client-route.json')),
      parseServerFrame(readVector('server-route-event.json')),
      parseServerFrame(readVector('server-hello-ok.json')),
      parseServerFrame(readVector('server-presence.json')),
    ]
    for (const frame of frames) {
      const line = encodeFrame(frame).trimEnd()
      const direction = frame.type === 'hello' || frame.type === 'route' || frame.type === 'ping' ? 'client' : 'server'
      expect(decodeFrameLine(direction, line)).toEqual(frame)
    }
  })
})

describe('protocol validation', () => {
  it('rejects a protocol version mismatch', () => {
    const frame = readVector('client-hello.json') as Record<string, unknown>
    expect(() => parseClientFrame({ ...frame, protocolVersion: PROTOCOL_VERSION + 1 })).toThrow(ProtocolError)
  })

  it('rejects unknown frame types', () => {
    expect(() => parseClientFrame({ type: 'nope' })).toThrow(ProtocolError)
    expect(() => parseServerFrame({ type: 'route' })).toThrow(ProtocolError)
  })

  it('rejects malformed events', () => {
    expect(() => parseServerFrame({ type: 'route_event', id: 'x', seq: 1, event: { type: 'message_update' } })).toThrow(
      ProtocolError,
    )
    expect(() =>
      parseServerFrame({ type: 'route_event', id: 'x', seq: 1, event: { type: 'tool_call', callId: 'c1' } }),
    ).toThrow(ProtocolError)
  })

  it('rejects unknown route methods and error codes', () => {
    expect(() =>
      parseClientFrame({ type: 'route', id: 'x', to: 'y', method: 'bot.explode', params: {} }),
    ).toThrow(ProtocolError)
    expect(() => parseClientFrame({ type: 'route_error', id: 'x', code: 'nope', message: 'm' })).toThrow(ProtocolError)
  })

  it('throws on non-JSON lines', () => {
    expect(() => decodeFrameLine('client', '{oops')).toThrow(ProtocolError)
  })

  it('round-trips optional bot avatars and validates image headers safely', () => {
    const avatar = 'data:image/jpeg;base64,/9j/4AAQ'
    const helloFrame = parseClientFrame({
      ...(readVector('client-hello.json') as Record<string, unknown>),
      bots: [{ id: 'pi', name: 'PI', avatar }],
    })
    expect(helloFrame).toMatchObject({ type: 'hello', bots: [{ id: 'pi', name: 'PI', avatar }] })
    expect(decodeFrameLine('client', encodeFrame(helloFrame).trimEnd())).toEqual(helloFrame)

    const presenceFrame = parseServerFrame({
      type: 'presence',
      deviceId: 'dev-phone',
      online: true,
      lastSeen: 123,
      bots: [
        { id: 'pi', name: 'PI', avatar },
        { id: 'other', name: 'Other', avatar: 'data:image/gif;base64,R0lGOD==' },
      ],
    })
    expect(presenceFrame).toMatchObject({
      bots: [{ id: 'pi', name: 'PI', avatar }, { id: 'other', name: 'Other' }],
    })

    expect(() =>
      parseClientFrame({
        ...(readVector('client-hello.json') as Record<string, unknown>),
        bots: [{ id: 'pi', name: 'PI', avatar: 'https://example.com/a.png' }],
      }),
    ).toThrow(ProtocolError)

    expect(() =>
      parseClientFrame({
        ...(readVector('client-hello.json') as Record<string, unknown>),
        bots: [{ id: 'pi', name: 'PI', avatar: 'data:image/jpeg;base64,AAECAw==' }],
      }),
    ).toThrow(ProtocolError)

    expect(() =>
      parseClientFrame({
        ...(readVector('client-hello.json') as Record<string, unknown>),
        bots: [{ id: 'pi', name: 'PI', avatar: `data:image/jpeg;base64,${'A'.repeat(70_000)}` }],
      }),
    ).toThrow(ProtocolError)
  })

  it('accepts bot.archives and bot.history route frames', () => {
    const archivesRoute = parseClientFrame({
      type: 'route',
      id: 'req-s',
      to: 'dev-phone',
      method: 'bot.archives',
      params: { botId: 'pi' },
    })
    expect(archivesRoute).toMatchObject({ method: 'bot.archives' })

    const historyRoute = parseClientFrame({
      type: 'route',
      id: 'req-h',
      to: 'dev-phone',
      method: 'bot.history',
      params: { botId: 'pi', sessionId: 'sess-1' },
    })
    expect(historyRoute).toMatchObject({ method: 'bot.history' })
  })

  it('normalizes image/jpg, supports image/gif, and throws RouteValidationError on invalid route images', () => {
    const gifData = 'R0lGODdhAQABAIAAAP///////ywAAAAAAQABAAACAkQBADs='
    const jpgData = '/9j/4AAQ'
    const parsed = parseClientFrame({
      type: 'route',
      id: 'req-img',
      to: 'dev-phone',
      method: 'bot.prompt',
      params: {
        botId: 'pi',
        text: 'look',
        images: [
          { data: jpgData, mimeType: 'image/jpg', name: '  photo.jpg  ' },
          { data: gifData, mimeType: 'image/gif' },
        ],
      },
    })
    expect(parsed).toMatchObject({
      type: 'route',
      params: {
        images: [
          { data: jpgData, mimeType: 'image/jpeg', name: 'photo.jpg' },
          { data: gifData, mimeType: 'image/gif' },
        ],
      },
    })

    expect(() =>
      parseClientFrame({
        type: 'route',
        id: 'req-bad-img',
        to: 'dev-phone',
        method: 'bot.prompt',
        params: {
          botId: 'pi',
          text: 'look',
          images: [{ data: 'AAECAw==', mimeType: 'image/png' }],
        },
      }),
    ).toThrow(/image format/i)
  })

  it('validates structured approval_request questions, resolved events, user_message events, and busy sessions', () => {
    const summary: RemoteSessionSummary = {
      id: 'sess-1',
      title: 'Test',
      updatedAt: 1000,
      busy: true,
    }
    expect(summary.busy).toBe(true)

    const questionEvent = parseClientFrame({
      type: 'route_event',
      id: 'r-q',
      seq: 1,
      event: {
        type: 'approval_request',
        approvalId: 'ask:tc-1',
        kind: 'question',
        toolCallId: 'tc-1',
        summary: 'Which option?',
        title: 'Pick one',
        questions: [
          {
            id: 'q1',
            header: 'Choice',
            question: 'Which option?',
            multiSelect: false,
            options: [
              { label: 'Alpha', description: 'First choice' },
              { label: 'Beta' },
            ],
          },
        ],
      },
    })
    expect(questionEvent).toMatchObject({ type: 'route_event', id: 'r-q', seq: 1 })

    const resolvedEvent = parseServerFrame({
      type: 'route_event',
      id: 'r-q',
      seq: 2,
      event: {
        type: 'approval_request',
        approvalId: 'ask:tc-1',
        kind: 'resolved',
        summary: 'resolved',
        resolved: true,
      },
    })
    expect(resolvedEvent).toMatchObject({ type: 'route_event', id: 'r-q', seq: 2 })

    const userMessageEvent = parseServerFrame({
      type: 'route_event',
      id: 'r-q',
      seq: 3,
      event: {
        type: 'user_message',
        text: 'hello from phone',
        images: [{ data: '/9j/4AAQ', mimeType: 'IMAGE/JPG', name: '  pic.jpg  ', extra: true }],
      },
    })
    expect(userMessageEvent).toEqual({
      type: 'route_event',
      id: 'r-q',
      seq: 3,
      event: {
        type: 'user_message',
        text: 'hello from phone',
        images: [{ data: '/9j/4AAQ', mimeType: 'image/jpeg', name: 'pic.jpg' }],
      },
    })

    const imageOnlyUserMessage = parseClientFrame({
      type: 'route_event',
      id: 'r-img-only',
      seq: 3,
      event: {
        type: 'user_message',
        text: '   ',
        images: [{ data: '/9j/4AAQ', mimeType: 'image/jpeg' }],
      },
    })
    expect(imageOnlyUserMessage).toMatchObject({ type: 'route_event', id: 'r-img-only' })

    const approvalRoute = parseClientFrame({
      type: 'route',
      id: 'r-app',
      to: 'dev-2',
      method: 'bot.approval',
      params: {
        approvalId: 'ask:tc-1',
        answers: [{ id: 'q1', selected: ['Alpha'] }],
      },
    })
    expect(approvalRoute).toMatchObject({ type: 'route', id: 'r-app', method: 'bot.approval' })

    expect(() =>
      parseClientFrame({
        type: 'route',
        id: 'r-app-bad',
        to: 'dev-2',
        method: 'bot.approval',
        params: { approvalId: 'ask:tc-1', answers: [{ id: 123 }] },
      }),
    ).toThrow(ProtocolError)

    expect(() =>
      parseClientFrame({
        type: 'route_event',
        id: 'r-empty-user',
        seq: 4,
        event: { type: 'user_message', text: '   ' },
      }),
    ).toThrow(ProtocolError)

    expect(() =>
      parseClientFrame({
        type: 'route_event',
        id: 'r-empty-q',
        seq: 4,
        event: {
          type: 'approval_request',
          approvalId: 'ask:tc-2',
          kind: 'question',
          summary: 'Empty questions',
          questions: [],
        },
      }),
    ).toThrow(ProtocolError)

    expect(() =>
      parseClientFrame({
        type: 'route_event',
        id: 'r-dup-q',
        seq: 4,
        event: {
          type: 'approval_request',
          approvalId: 'ask:tc-2',
          kind: 'question',
          summary: 'Dup',
          questions: [
            { id: 'q1', question: 'One' },
            { id: 'q1', question: 'Two' },
          ],
        },
      }),
    ).toThrow(ProtocolError)

    expect(() =>
      parseClientFrame({
        type: 'route_event',
        id: 'r-bad',
        seq: 4,
        event: {
          type: 'approval_request',
          approvalId: 'ask:tc-2',
          kind: 'question',
          summary: 'Bad',
          questions: [{ id: 'q1', question: 123 }],
        },
      }),
    ).toThrow(ProtocolError)

    expect(() =>
      parseClientFrame({
        type: 'route_event',
        id: 'r-bad-user',
        seq: 5,
        event: {
          type: 'user_message',
          text: 'hi',
          images: [{ data: 'AAECAw==', mimeType: 'image/png' }],
        },
      }),
    ).toThrow(ProtocolError)

    const startWithUser = parseServerFrame({
      type: 'route_event',
      id: 'r-start',
      seq: 6,
      event: {
        type: 'agent_start',
        runId: 'run-1',
        sessionId: 'sess-1',
        originRouteId: 'r-origin',
        userMessage: {
          text: 'from desktop',
          images: [{ data: '/9j/4AAQ', mimeType: 'IMAGE/JPG', name: '  img.jpg  ' }],
        },
      },
    })
    expect(startWithUser).toEqual({
      type: 'route_event',
      id: 'r-start',
      seq: 6,
      event: {
        type: 'agent_start',
        runId: 'run-1',
        sessionId: 'sess-1',
        originRouteId: 'r-origin',
        userMessage: {
          text: 'from desktop',
          images: [{ data: '/9j/4AAQ', mimeType: 'image/jpeg', name: 'img.jpg' }],
        },
      },
    })

    const queueWithUser = parseServerFrame({
      type: 'route_event',
      id: 'r-queue',
      seq: 7,
      event: {
        type: 'queue_update',
        steering: [],
        followUp: ['follow up'],
        sessionId: 'sess-1',
        userMessage: {
          text: 'follow up',
          images: [{ data: '/9j/4AAQ', mimeType: 'image/jpeg' }],
        },
      },
    })
    expect(queueWithUser).toMatchObject({
      type: 'route_event',
      id: 'r-queue',
      seq: 7,
      event: {
        type: 'queue_update',
        sessionId: 'sess-1',
        userMessage: { text: 'follow up' },
      },
    })

    expect(() =>
      parseClientFrame({
        type: 'route_event',
        id: 'r-bad-start',
        seq: 8,
        event: {
          type: 'agent_start',
          userMessage: { text: '   ' },
        },
      }),
    ).toThrow(ProtocolError)
  })

  it('validates bot manage, single-session bot routes, workspace file routes, relative paths, and sync_event frames', () => {
    expect(RELAY_CAPABILITIES).toContain('bot-manage')
    expect(RELAY_CAPABILITIES).toContain('workspace-files')
    expect(RELAY_CAPABILITIES).toContain('sync-events')
    expect(RELAY_CAPABILITIES).not.toContain('bot-sessions')
    expect(RELAY_CAPABILITIES).not.toContain('session-manage')
    expect(RELAY_CAPABILITIES).not.toContain('session-controls')
    expect(RELAY_CAPABILITIES).not.toContain('super-worker')

    expect(validateRelativeWorkspacePath('', true)).toBe('')
    expect(validateRelativeWorkspacePath('src//app/main.ts', false)).toBe('src/app/main.ts')
    for (const invalid of ['', '/etc/passwd', '../secret', 'a/../b', './a', 'a\\b', 'C:foo', 'a\u0000b']) {
      expect(() => validateRelativeWorkspacePath(invalid, false)).toThrow(ProtocolError)
    }

    const botCreate = parseClientFrame({
      type: 'route',
      id: 'r-bc',
      to: 'dev-phone-2',
      method: 'bot.create',
      params: { name: 'Researcher', avatar: 'data:image/jpeg;base64,/9j/4AAQ', intro: 'Notes', enabledInSuper: false },
    })
    expect(botCreate).toMatchObject({ method: 'bot.create', params: { name: 'Researcher', enabledInSuper: false } })

    const botCreateWithCwd = parseClientFrame({
      type: 'route',
      id: 'r-bc-cwd',
      to: 'dev-phone-2',
      method: 'bot.create',
      params: { name: 'Custom', cwd: '/tmp/work' },
    })
    expect(botCreateWithCwd).toMatchObject({ method: 'bot.create', params: { name: 'Custom', cwd: '/tmp/work' } })

    const botUpdateWithCwd = parseClientFrame({
      type: 'route',
      id: 'r-bu-cwd',
      to: 'dev-phone-2',
      method: 'bot.update',
      params: { botId: 'custom', cwd: '/tmp/next' },
    })
    expect(botUpdateWithCwd).toMatchObject({ method: 'bot.update', params: { botId: 'custom', cwd: '/tmp/next' } })

    const botUpdateClearCwd = parseClientFrame({
      type: 'route',
      id: 'r-bu-clear',
      to: 'dev-phone-2',
      method: 'bot.update',
      params: { botId: 'custom', cwd: '' },
    })
    expect(botUpdateClearCwd).toMatchObject({ method: 'bot.update', params: { botId: 'custom', cwd: null } })

    expect(() =>
      parseClientFrame({
        type: 'route',
        id: 'r-bc-bad-cwd',
        to: 'dev-phone-2',
        method: 'bot.create',
        params: { name: 'Bad', cwd: 'relative/work' },
      }),
    ).toThrow(RouteValidationError)

    expect(() =>
      parseClientFrame({
        type: 'route',
        id: 'r-bu-trav-cwd',
        to: 'dev-phone-2',
        method: 'bot.update',
        params: { botId: 'custom', cwd: '/tmp/../etc' },
      }),
    ).toThrow(RouteValidationError)

    expect(() =>
      parseClientFrame({
        type: 'route',
        id: 'r-bc-bad-avatar',
        to: 'dev-desktop',
        method: 'bot.create',
        params: { name: 'Bad', avatar: 'https://example.com/x.png' },
      }),
    ).toThrow(RouteValidationError)

    const archiveReset = parseClientFrame({
      type: 'route',
      id: 'r-ar',
      to: 'dev-desktop',
      method: 'bot.archive_reset',
      params: { botId: 'pi' },
    })
    expect(archiveReset).toMatchObject({ method: 'bot.archive_reset' })

    const fileList = parseClientFrame({
      type: 'route',
      id: 'r-fl',
      to: 'dev-desktop',
      method: 'file.list',
      params: { botId: 'pi', path: 'docs//notes' },
    })
    expect(fileList).toMatchObject({ params: { botId: 'pi', path: 'docs/notes' } })

    const writeChunk = parseClientFrame({
      type: 'route',
      id: 'r-fw',
      to: 'dev-desktop',
      method: 'file.write_chunk',
      params: {
        botId: 'pi',
        path: 'out/hello.txt',
        transferId: 't-1',
        offset: 0,
        data: Buffer.from('hello world').toString('base64'),
        eof: true,
        expectedSha256: 'b94d27b9934d3e08a52e52d7da7dabfac484efe37a5380ee9088f7ace2efcde9',
      },
    })
    expect(writeChunk).toMatchObject({ method: 'file.write_chunk', params: { path: 'out/hello.txt' } })

    try {
      parseClientFrame({
        type: 'route',
        id: 'r-fw-big',
        to: 'dev-desktop',
        method: 'file.write_chunk',
        params: {
          botId: 'pi',
          path: 'out/big.bin',
          offset: 0,
          data: Buffer.alloc(MAX_FILE_CHUNK_BYTES + 1, 65).toString('base64'),
          eof: false,
        },
      })
      throw new Error('expected validation error')
    } catch (error) {
      expect(error).toBeInstanceOf(RouteValidationError)
      expect((error as RouteValidationError).code).toBe('payload_too_large')
    }

    try {
      parseClientFrame({
        type: 'route',
        id: 'r-fw-max-offset',
        to: 'dev-desktop',
        method: 'file.write_chunk',
        params: {
          botId: 'pi',
          path: 'out/big.bin',
          offset: MAX_FILE_TRANSFER_BYTES,
          data: Buffer.from('a').toString('base64'),
          eof: true,
        },
      })
      throw new Error('expected offset validation error')
    } catch (error) {
      expect(error).toBeInstanceOf(RouteValidationError)
      expect((error as RouteValidationError).code).toBe('payload_too_large')
    }

    const clientSync = parseClientFrame({
      type: 'sync_event',
      kind: 'sessions_changed',
      botId: 'pi',
      sessionId: 's1',
      busy: false,
      ts: 1234,
    })
    expect(clientSync).toMatchObject({ type: 'sync_event', kind: 'sessions_changed', botId: 'pi', ts: 1234 })

    const serverSync = parseServerFrame({
      type: 'sync_event',
      deviceId: 'dev-desktop',
      kind: 'bot_activity',
      botId: 'pi',
      busy: true,
      pendingApprovals: 1,
      ts: 5678,
    })
    expect(serverSync).toMatchObject({ type: 'sync_event', deviceId: 'dev-desktop', busy: true, pendingApprovals: 1 })
    expect(() =>
      parseServerFrame({
        type: 'sync_event',
        kind: 'bot_activity',
        botId: 'pi',
        ts: 5678,
      }),
    ).toThrow(ProtocolError)

    const setModel = parseClientFrame({
      type: 'route',
      id: 'r-sm-ctrl',
      to: 'dev-desktop',
      method: 'bot.set_model',
      params: { botId: 'pi', sessionId: 's1', provider: 'anthropic', modelId: 'claude-sonnet', thinkingLevel: 'high' },
    })
    expect(setModel).toMatchObject({ method: 'bot.set_model', params: { provider: 'anthropic', thinkingLevel: 'high' } })

    expect(() =>
      parseClientFrame({
        type: 'route',
        id: 'r-set-thinking-bad',
        to: 'dev-desktop',
        method: 'bot.set_thinking',
        params: { botId: 'pi', thinkingLevel: '   ' },
      }),
    ).toThrow(RouteValidationError)

    const compactFrame = parseClientFrame({
      type: 'route',
      id: 'r-cmp',
      to: 'dev-desktop',
      method: 'bot.compact',
      params: { botId: 'pi', customInstructions: 'focus on decisions' },
    })
    expect(compactFrame).toMatchObject({ method: 'bot.compact' })

    expect(RELAY_CAPABILITIES).not.toContain('workspace-git')
    expect(RELAY_CAPABILITIES).not.toContain('session-fork')
    for (const removedMethod of [
      'workspace.git_status',
      'session.fork_messages',
      'session.fork',
      'bot.sessions',
      'session.create',
      'session.rename',
      'session.delete',
      'session.update_meta',
      'session.compact',
      'session.retry',
      'worker.list',
      'worker.start',
      'worker.approval',
      'super.worker.snapshot',
      'super.worker.subscribe',
      'super.worker.question',
    ]) {
      expect(() =>
        parseClientFrame({
          type: 'route',
          id: `r-removed-${removedMethod}`,
          to: 'dev-phone-2',
          method: removedMethod,
          params: { botId: 'home' },
        }),
      ).toThrow(UnknownRouteMethodError)
    }

    try {
      parseClientFrame({
        type: 'route',
        id: 'r-inst-big',
        to: 'dev-desktop',
        method: 'bot.instructions.set',
        params: { botId: 'pi', content: 'a'.repeat(65537) },
      })
      throw new Error('expected instructions validation error')
    } catch (error) {
      expect(error).toBeInstanceOf(RouteValidationError)
      expect((error as RouteValidationError).code).toBe('payload_too_large')
    }

    const modelSync = parseServerFrame({
      type: 'sync_event',
      deviceId: 'dev-desktop',
      kind: 'model_changed',
      botId: 'pi',
      sessionId: 's1',
      provider: 'openai',
      modelId: 'gpt-5',
      thinkingLevel: 'xhigh',
      ts: 9999,
    })
    expect(modelSync).toMatchObject({
      type: 'sync_event',
      kind: 'model_changed',
      provider: 'openai',
      modelId: 'gpt-5',
      thinkingLevel: 'xhigh',
    })

    expect(RELAY_CAPABILITIES).toContain('bot-capabilities')
    expect(RELAY_CAPABILITIES).toContain('present-artifacts')
    expect(RELAY_CAPABILITIES).toContain('memory-v3')
    expect(RELAY_CAPABILITIES).not.toContain('memory-v2')

    const capGet = parseClientFrame({
      type: 'route',
      id: 'r-cap-get',
      to: 'dev-phone-2',
      method: 'bot.capabilities.get',
      params: { botId: 'home' },
    })
    expect(capGet).toMatchObject({ method: 'bot.capabilities.get', params: { botId: 'home' } })

    const capSet = parseClientFrame({
      type: 'route',
      id: 'r-cap-set',
      to: 'dev-phone-2',
      method: 'bot.capabilities.set',
      params: {
        botId: 'home',
        policy: {
          allCapabilities: true,
          skills: ['weather'],
          plugins: ['amap'],
          mcpServers: [],
          screenTools: true,
          miniappTools: false,
          memoryScope: 'WORK_ONLY',
          memoryDispatch: true,
        },
      },
    })
    expect(capSet).toMatchObject({ method: 'bot.capabilities.set' })

    const capSetReset = parseClientFrame({
      type: 'route',
      id: 'r-cap-reset',
      to: 'dev-phone-2',
      method: 'bot.capabilities.set',
      params: {
        botId: 'home',
        policy: {
          memoryScope: null,
          memoryDispatch: null,
        },
      },
    })
    expect(capSetReset).toMatchObject({ method: 'bot.capabilities.set' })

    expect(() =>
      parseClientFrame({
        type: 'route',
        id: 'r-cap-bad-scope',
        to: 'dev-phone-2',
        method: 'bot.capabilities.set',
        params: { botId: 'home', policy: { memoryScope: 'ONLY_ME' } },
      }),
    ).toThrow(RouteValidationError)

    expect(() =>
      parseClientFrame({
        type: 'route',
        id: 'r-cap-bad-dispatch',
        to: 'dev-phone-2',
        method: 'bot.capabilities.set',
        params: { botId: 'home', policy: { memoryDispatch: 'yes' } },
      }),
    ).toThrow(RouteValidationError)

    expect(() =>
      parseClientFrame({
        type: 'route',
        id: 'r-cap-bad',
        to: 'dev-phone-2',
        method: 'bot.capabilities.set',
        params: { botId: 'home', policy: 'invalid' },
      }),
    ).toThrow(RouteValidationError)

    const capSync = parseServerFrame({
      type: 'sync_event',
      deviceId: 'dev-phone-2',
      kind: 'capabilities_changed',
      botId: 'home',
      ts: 10001,
    })
    expect(capSync).toMatchObject({ type: 'sync_event', kind: 'capabilities_changed', botId: 'home' })

    const artifactRead = parseClientFrame({
      type: 'route',
      id: 'r-art-1',
      to: 'dev-phone-2',
      method: 'artifact.read_chunk',
      params: { botId: 'home', artifactId: 'art_abc123', offset: 0, length: 65536 },
    })
    expect(artifactRead).toMatchObject({ method: 'artifact.read_chunk', params: { artifactId: 'art_abc123' } })

    expect(() =>
      parseClientFrame({
        type: 'route',
        id: 'r-art-bad-id',
        to: 'dev-phone-2',
        method: 'artifact.read_chunk',
        params: { botId: 'home', artifactId: '../secret', offset: 0, length: 64 },
      }),
    ).toThrow(RouteValidationError)

    try {
      parseClientFrame({
        type: 'route',
        id: 'r-art-too-big',
        to: 'dev-phone-2',
        method: 'artifact.read_chunk',
        params: { botId: 'home', artifactId: 'art_1', offset: 0, length: MAX_FILE_CHUNK_BYTES + 1 },
      })
      throw new Error('expected artifact chunk size error')
    } catch (error) {
      expect(error).toBeInstanceOf(RouteValidationError)
      expect((error as RouteValidationError).code).toBe('payload_too_large')
    }
  })

  it('supports rich BotInfo metadata, direct bot.dispatch, single-session routes, and super.bot.* route validation', () => {
    expect(RELAY_CAPABILITIES).not.toContain('super-worker')

    const richHello = parseClientFrame({
      ...(readVector('client-hello.json') as Record<string, unknown>),
      bots: [
        {
          id: 'coder',
          name: 'Coder',
          intro: '  Fixes bugs and runs tests  ',
          enabledInSuper: true,
          busy: false,
          capabilities: {
            skills: ['git-workflow', 'kotlin'],
            plugins: ['mail'],
            mcpServers: ['github'],
            screenTools: false,
            miniappTools: true,
            memoryScope: 'work_only',
            memoryDispatch: false,
          },
        },
        { id: 'pi', name: 'PI' },
      ],
    })
    expect(richHello).toMatchObject({
      type: 'hello',
      bots: [
        {
          id: 'coder',
          name: 'Coder',
          intro: 'Fixes bugs and runs tests',
          enabledInSuper: true,
          busy: false,
          capabilities: {
            skills: ['git-workflow', 'kotlin'],
            plugins: ['mail'],
            mcpServers: ['github'],
            screenTools: false,
            miniappTools: true,
            memoryScope: 'WORK_ONLY',
            memoryDispatch: false,
          },
        },
        { id: 'pi', name: 'PI' },
      ],
    })
    expect(decodeFrameLine('client', encodeFrame(richHello).trimEnd())).toEqual(richHello)

    expect(() =>
      parseClientFrame({
        ...(readVector('client-hello.json') as Record<string, unknown>),
        bots: [
          {
            id: 'pi',
            name: 'PI',
            capabilities: { skills: [], plugins: [], mcpServers: [], memoryScope: 'INVALID' },
          },
        ],
      }),
    ).toThrow(ProtocolError)

    const promptWithModel = parseClientFrame({
      type: 'route',
      id: 'p-model-1',
      to: 'dev-phone-2',
      method: 'bot.prompt',
      params: {
        botId: 'home',
        text: 'Hello',
        provider: 'deepseek',
        modelId: 'deepseek-chat',
        thinkingLevel: 'medium',
      },
    })
    expect(promptWithModel).toMatchObject({
      type: 'route',
      method: 'bot.prompt',
      params: { provider: 'deepseek', modelId: 'deepseek-chat', thinkingLevel: 'medium' },
    })

    expect(() =>
      parseClientFrame({
        type: 'route',
        id: 'p-model-partial',
        to: 'dev-phone-2',
        method: 'bot.prompt',
        params: { botId: 'home', text: 'Hello', provider: 'deepseek' },
      }),
    ).toThrow(RouteValidationError)

    expect(() =>
      parseClientFrame({
        ...(readVector('client-hello.json') as Record<string, unknown>),
        bots: [{ id: 'pi', name: 'PI', intro: 123 }],
      }),
    ).toThrow(ProtocolError)

    const validDirectRoutes = [
      {
        id: 'd-dispatch',
        method: 'bot.dispatch',
        params: { botId: 'home', dispatchId: 'dsp-1', text: 'Check train tickets' },
      },
      { id: 'd-abort', method: 'bot.abort', params: { botId: 'home', cancelQueuedDispatches: true } },
      { id: 'd-history', method: 'bot.history', params: { botId: 'home', tail: 30 } },
      { id: 'd-archives', method: 'bot.archives', params: { botId: 'home' } },
      { id: 'd-archive-reset', method: 'bot.archive_reset', params: { botId: 'home' } },
      { id: 'd-archive-history', method: 'bot.archive_history', params: { botId: 'home', archiveId: 'arch-1' } },
      { id: 'd-rewind', method: 'bot.rewind', params: { botId: 'home', beforeUserTurnIndex: 2 } },
      { id: 'd-compact', method: 'bot.compact', params: { botId: 'home' } },
      { id: 'd-retry', method: 'bot.retry', params: { botId: 'home' } },
      { id: 'd-approval-dismiss', method: 'bot.approval', params: { approvalId: 'ask:1', dismissed: true } },
      { id: 'sb-stop', method: 'super.bot.stop', params: { botRef: 'dev-phone-2:home' } },
      { id: 'sb-inspect', method: 'super.bot.inspect', params: { botRef: 'home', tail: 25 } },
      {
        id: 'sb-question',
        method: 'super.bot.question',
        params: { botRef: 'home', requestId: 'req-1', answers: [{ id: 'q1', selected: ['Yes'] }] },
      },
      {
        id: 'sb-question-dismiss',
        method: 'super.bot.question',
        params: { botRef: 'home', requestId: 'req-1', dismissed: true },
      },
    ]
    for (const route of validDirectRoutes) {
      const parsed = parseClientFrame({ type: 'route', to: 'dev-phone-2', ...route })
      expect(parsed).toMatchObject({ type: 'route', method: route.method })
    }

    const validImageDispatch = parseClientFrame({
      type: 'route',
      id: 'd-dispatch-img',
      to: 'dev-phone-2',
      method: 'bot.dispatch',
      params: {
        botId: 'home',
        dispatchId: 'dsp-img',
        text: '',
        images: [{ data: 'iVBORw0KGgo=', mimeType: 'image/png' }],
      },
    })
    expect(validImageDispatch).toMatchObject({ type: 'route', method: 'bot.dispatch' })

    expect(() =>
      parseClientFrame({
        type: 'route',
        id: 'd-dispatch-empty',
        to: 'dev-phone-2',
        method: 'bot.dispatch',
        params: { botId: 'home', dispatchId: 'dsp-empty', text: '   ' },
      }),
    ).toThrow(RouteValidationError)

    expect(() =>
      parseClientFrame({
        type: 'route',
        id: 'd-rewind-neg',
        to: 'dev-phone-2',
        method: 'bot.rewind',
        params: { botId: 'home', beforeUserTurnIndex: -1 },
      }),
    ).toThrow(RouteValidationError)

    expect(() =>
      parseClientFrame({
        type: 'route',
        id: 'sb-inspect-bad-tail',
        to: 'dev-phone-2',
        method: 'super.bot.inspect',
        params: { botRef: 'home', tail: 500 },
      }),
    ).toThrow(RouteValidationError)

    expect(() =>
      parseClientFrame({
        type: 'route',
        id: 'sb-question-empty',
        to: 'dev-phone-2',
        method: 'super.bot.question',
        params: { botRef: 'home', requestId: 'req-1' },
      }),
    ).toThrow(RouteValidationError)

    const dispatchEvent = parseServerFrame({
      type: 'route_event',
      id: 'd-dispatch',
      seq: 1,
      event: {
        type: 'dispatch_event',
        dispatchId: 'dsp-1',
        kind: 'started',
        payload: { status: 'running' },
      },
    })
    expect(dispatchEvent).toMatchObject({
      type: 'route_event',
      event: { type: 'dispatch_event', dispatchId: 'dsp-1', kind: 'started' },
    })
  })

  it('validates plugin_custom_message and lifecycle route events for remote worker cards', () => {
    const parsed = parseServerFrame({
      type: 'route_event',
      id: 'w-custom-1',
      seq: 3,
      event: {
        type: 'plugin_custom_message',
        customType: 'todo_list',
        payload: '{"items":[]}',
        text: 'Todo updated',
        display: true,
      },
    })
    expect(parsed).toMatchObject({
      type: 'route_event',
      id: 'w-custom-1',
      seq: 3,
      event: {
        type: 'plugin_custom_message',
        customType: 'todo_list',
      },
    })

    for (const type of ['compaction_start', 'compaction_end', 'retry_start', 'retry_end'] as const) {
      const lifecycle = parseServerFrame({
        type: 'route_event',
        id: 'w-life-1',
        seq: 4,
        event: { type },
      })
      expect(lifecycle).toMatchObject({ type: 'route_event', event: { type } })
    }
  })

  it('rejects path traversal in super.upload_attachment transferId', () => {
    expect(() =>
      parseClientFrame({
        type: 'route',
        id: 'u-bad-1',
        to: 'dev-host',
        method: 'super.upload_attachment',
        params: {
          transferId: '../../escape',
          name: 'note.txt',
          offset: 0,
          eof: true,
          data: 'aGVsbG8=',
        },
      }),
    ).toThrow(RouteValidationError)

    const valid = parseClientFrame({
      type: 'route',
      id: 'u-ok-1',
      to: 'dev-host',
      method: 'super.upload_attachment',
      params: {
        transferId: 'xfer_2026-ok_1',
        name: 'note.txt',
        offset: 0,
        eof: true,
        data: 'aGVsbG8=',
      },
    })
    expect(valid).toMatchObject({ type: 'route', method: 'super.upload_attachment' })
  })

  it('validates hello_ok.profile, profile_changed, and mesh-v2 Super control route methods', () => {
    const profile = {
      nickname: 'Alice',
      avatarDataUrl: 'data:image/png;base64,iVBORw0KGgo=',
      updatedAt: 1_700_000_000_123,
    }
    const hello = parseServerFrame({
      type: 'hello_ok',
      accountId: 'acct-1',
      devices: [],
      memoryVersion: 1,
      capabilities: [...RELAY_CAPABILITIES],
      profile,
    })
    expect(hello).toMatchObject({ type: 'hello_ok', profile })

    const changed = parseServerFrame({
      type: 'profile_changed',
      profile: { nickname: 'Bob', avatarDataUrl: null, updatedAt: 1_700_000_000_999 },
    })
    expect(changed).toMatchObject({
      type: 'profile_changed',
      profile: { nickname: 'Bob', avatarDataUrl: null, updatedAt: 1_700_000_000_999 },
    })
    expect(decodeFrameLine('server', encodeFrame(changed).trimEnd())).toEqual(changed)

    for (const [method, params] of [
      ['super.timers.list', {}],
      ['super.timers.save', { timer: { name: 'Daily', prompt: 'hi' } }],
      ['super.timers.delete', { id: 'tmr-1' }],
      ['super.timers.toggle', { id: 'tmr-1', enabled: false }],
      ['super.timers.run_now', { id: 'tmr-1' }],
      ['super.cancel_handover', { expectedEpoch: 2 }],
    ] as const) {
      const route = parseClientFrame({
        type: 'route',
        id: `rt-${method}`,
        to: 'dev-host',
        method,
        params,
      })
      expect(route).toMatchObject({ type: 'route', method })
    }

    const patchRoute = parseClientFrame({
      type: 'route',
      id: 'rt-super-settings-patch',
      to: 'dev-host',
      method: 'super.settings.set',
      params: { patch: { stallTimeoutMs: 600000 } },
    })
    expect(patchRoute).toMatchObject({ type: 'route', method: 'super.settings.set' })
  })

  it('preserves browserTools and disabledBaseTools in BotInfo capabilities and bot.capabilities.set', () => {
    const hello = parseClientFrame({
      ...(readVector('client-hello.json') as Record<string, unknown>),
      bots: [
        {
          id: 'desktop-bot',
          name: 'Desktop Bot',
          capabilities: {
            skills: ['git'],
            plugins: [],
            mcpServers: ['github'],
            screenTools: false,
            miniappTools: false,
            browserTools: true,
            memoryScope: 'personal',
            memoryDispatch: true,
            disabledBaseTools: ['bash', 'job', 'web_fetch'],
          },
        },
      ],
    })
    expect(hello).toMatchObject({
      type: 'hello',
      bots: [
        {
          id: 'desktop-bot',
          capabilities: {
            browserTools: true,
            disabledBaseTools: ['bash', 'job', 'web_fetch'],
          },
        },
      ],
    })
    expect(decodeFrameLine('client', encodeFrame(hello).trimEnd())).toEqual(hello)

    const capSet = parseClientFrame({
      type: 'route',
      id: 'rt-cap-set-1',
      to: 'dev-desktop-1',
      method: 'bot.capabilities.set',
      params: {
        botId: 'desktop-bot',
        policy: {
          allCapabilities: true,
          browserTools: false,
          disabledBaseTools: ['goal', 'timer'],
        },
      },
    })
    expect(capSet).toMatchObject({
      type: 'route',
      method: 'bot.capabilities.set',
      params: {
        botId: 'desktop-bot',
        policy: {
          browserTools: false,
          disabledBaseTools: ['goal', 'timer'],
        },
      },
    })

    expect(() =>
      parseClientFrame({
        type: 'route',
        id: 'rt-cap-set-bad',
        to: 'dev-desktop-1',
        method: 'bot.capabilities.set',
        params: {
          botId: 'desktop-bot',
          policy: {
            disabledBaseTools: 'bash',
          },
        },
      }),
    ).toThrow(RouteValidationError)

    expect(() =>
      parseClientFrame({
        type: 'route',
        id: 'rt-cap-set-bad-browser',
        to: 'dev-desktop-1',
        method: 'bot.capabilities.set',
        params: {
          botId: 'desktop-bot',
          policy: {
            browserTools: 'yes',
          },
        },
      }),
    ).toThrow(RouteValidationError)
  })

  it('validates bot-timers capability and bot.timers.* route methods', () => {
    expect(RELAY_CAPABILITIES).toContain('bot-timers')

    const validRoutes = [
      { id: 'rt-bt-list', method: 'bot.timers.list', params: {} },
      {
        id: 'rt-bt-save',
        method: 'bot.timers.save',
        params: {
          id: 'tmr-1',
          timer: {
            name: 'Daily Brief',
            prompt: 'Check inbox',
            triggerType: 'daily',
            time: '09:00',
            targetBotId: 'home',
            enabled: true,
          },
        },
      },
      { id: 'rt-bt-toggle', method: 'bot.timers.toggle', params: { id: 'tmr-1', enabled: false } },
      { id: 'rt-bt-delete', method: 'bot.timers.delete', params: { id: 'tmr-1' } },
      { id: 'rt-bt-run', method: 'bot.timers.run_now', params: { id: 'tmr-1' } },
    ] as const

    for (const item of validRoutes) {
      const route = parseClientFrame({
        type: 'route',
        id: item.id,
        to: 'dev-desktop-1',
        method: item.method,
        params: item.params,
      })
      expect(route).toMatchObject({ type: 'route', method: item.method })
    }

    for (const bad of [
      { method: 'bot.timers.save', params: { timer: 'not-object' } },
      { method: 'bot.timers.save', params: { id: '', timer: {} } },
      { method: 'bot.timers.toggle', params: { id: 'tmr-1', enabled: 'yes' } },
      { method: 'bot.timers.delete', params: {} },
      { method: 'bot.timers.run_now', params: { id: '  ' } },
    ] as const) {
      expect(() =>
        parseClientFrame({
          type: 'route',
          id: `rt-bad-${bad.method}`,
          to: 'dev-desktop-1',
          method: bad.method,
          params: bad.params,
        }),
      ).toThrow(RouteValidationError)
    }
  })

  it('encodes and parses groups-v1 frames and bot route group tags', () => {
    const sampleGroup = {
      id: 'grp_alpha',
      name: 'Sora Project',
      projectBrief: 'Build minimalist Group mode',
      workingDir: { deviceId: 'dev-pc', path: '/workspace/Sora' },
      memberBotRefs: ['bot:dev-pc:coder', 'bot:dev-phone:helper'],
      version: 2,
      createdAt: 1_700_000_000_000,
      updatedAt: 1_700_000_001_000,
      lastMessagePreview: 'Coder: Implemented store and routes.',
      lastMessageAt: 1_700_000_002_000,
    }
    const sampleReply = {
      messageId: 'gmsg_1',
      groupId: 'grp_alpha',
      botRef: 'bot:dev-pc:coder',
      botName: 'Coder',
      botAvatar: null,
      deviceId: 'dev-pc',
      sessionId: 'sess-1',
      runId: 'run-1',
      status: 'done' as const,
      text: 'Implemented store and routes.',
      cards: [{ type: 'file', path: 'store.ts' }],
      pendingQuestion: null,
      error: null,
      updatedAt: 1_700_000_002_000,
    }
    const sampleMessage = {
      id: 'gmsg_1',
      groupId: 'grp_alpha',
      seq: 1,
      senderDeviceId: 'dev-phone',
      text: 'Ship Step 1',
      images: [],
      targetBotRefs: ['bot:dev-pc:coder'],
      isBroadcast: false,
      createdAt: 1_700_000_001_500,
      replies: [sampleReply],
    }

    const hello = parseServerFrame({
      type: 'hello_ok',
      accountId: 'acc-1',
      devices: [],
      memoryVersion: 0,
      capabilities: ['groups-v1'],
      groups: [sampleGroup],
    })
    expect(hello).toMatchObject({ type: 'hello_ok', groups: [sampleGroup] })

    const groupsChanged = parseServerFrame({ type: 'groups_changed', groups: [sampleGroup] })
    expect(decodeFrameLine('server', encodeFrame(groupsChanged).trimEnd())).toEqual(groupsChanged)

    const msgChanged = parseServerFrame({
      type: 'group_message_changed',
      groupId: 'grp_alpha',
      message: sampleMessage,
    })
    expect(decodeFrameLine('server', encodeFrame(msgChanged).trimEnd())).toEqual(msgChanged)

    const replyChanged = parseServerFrame({
      type: 'group_reply_changed',
      groupId: 'grp_alpha',
      messageId: 'gmsg_1',
      reply: sampleReply,
    })
    expect(decodeFrameLine('server', encodeFrame(replyChanged).trimEnd())).toEqual(replyChanged)

    const promptRoute = parseClientFrame({
      type: 'route',
      id: 'rt-grp-prompt',
      to: 'dev-pc',
      method: 'bot.prompt',
      params: { botId: 'coder', text: 'hi', groupId: 'grp_alpha', groupMessageId: 'gmsg_1' },
    })
    expect(promptRoute).toMatchObject({
      type: 'route',
      method: 'bot.prompt',
      params: { groupId: 'grp_alpha', groupMessageId: 'gmsg_1' },
    })

    const groupPromptRoute = parseClientFrame({
      type: 'route',
      id: 'rt-group-prompt',
      to: 'dev-pc',
      method: 'group.prompt',
      params: {
        botId: 'coder',
        text: 'hi group',
        groupId: 'grp_alpha',
        groupMessageId: 'gmsg_1',
        attempt: 2,
        mode: 'steer',
      },
    })
    expect(groupPromptRoute).toMatchObject({
      type: 'route',
      method: 'group.prompt',
      params: { botId: 'coder', groupId: 'grp_alpha', groupMessageId: 'gmsg_1', attempt: 2, mode: 'steer' },
    })

    const groupStopRoute = parseClientFrame({
      type: 'route',
      id: 'rt-group-stop',
      to: 'dev-pc',
      method: 'group.stop',
      params: { groupId: 'grp_alpha', botId: 'coder', messageId: 'gmsg_1', cancelQueued: true },
    })
    expect(groupStopRoute).toMatchObject({
      type: 'route',
      method: 'group.stop',
      params: { groupId: 'grp_alpha', botId: 'coder', messageId: 'gmsg_1', cancelQueued: true },
    })

    for (const method of ['group.queue.cancel', 'group.queue.promote'] as const) {
      const parsedQueue = parseClientFrame({
        type: 'route',
        id: `rt-${method}`,
        to: 'dev-pc',
        method,
        params: { groupId: 'grp_alpha', groupMessageId: 'gmsg_1', botId: 'coder', attempt: 1 },
      })
      expect(parsedQueue).toMatchObject({
        type: 'route',
        method,
        params: { groupId: 'grp_alpha', groupMessageId: 'gmsg_1', botId: 'coder', attempt: 1 },
      })
    }

    expect(() =>
      parseClientFrame({
        type: 'route',
        id: 'rt-group-bad-mode',
        to: 'dev-pc',
        method: 'group.prompt',
        params: { botId: 'coder', text: 'hi', groupId: 'grp_alpha', groupMessageId: 'gmsg_1', mode: 'invalid' },
      }),
    ).toThrow(ProtocolError)

    const followUpRoute = parseClientFrame({
      type: 'route',
      id: 'rt-grp-follow',
      to: 'dev-pc',
      method: 'bot.follow_up',
      params: { botId: 'coder', text: 'next', groupId: 'grp_alpha', groupMessageId: 'gmsg_2' },
    })
    expect(followUpRoute).toMatchObject({
      type: 'route',
      method: 'bot.follow_up',
      params: { groupId: 'grp_alpha', groupMessageId: 'gmsg_2' },
    })
  })

  it('validates device-fs capability, absolute paths, and fs.* route methods', () => {
    expect(RELAY_CAPABILITIES).toContain('device-fs')

    expect(validateAbsoluteDevicePath('/')).toBe('/')
    expect(validateAbsoluteDevicePath('/home/alice/project/')).toBe('/home/alice/project')
    expect(validateAbsoluteDevicePath('C:\\Users\\Alice\\Docs')).toBe('C:/Users/Alice/Docs')
    expect(validateAbsoluteDevicePath('d:')).toBe('D:/')

    for (const invalidPath of ['relative/path', '', '  ', '/home/../etc', 'C:/Users/../Admin', '/bad\u0000path', '/' + 'a'.repeat(4096)]) {
      expect(() => validateAbsoluteDevicePath(invalidPath)).toThrow(ProtocolError)
    }

    const validFsRoutes = [
      { id: 'fs-roots', method: 'fs.roots', params: {} },
      { id: 'fs-list-root', method: 'fs.list', params: { path: '/workspace', query: 'foo', limit: 100 } },
      { id: 'fs-stat', method: 'fs.stat', params: { path: 'C:\\workspace\\a.txt', includeSha256: true } },
      { id: 'fs-read', method: 'fs.read_chunk', params: { path: '/workspace/a.txt', offset: 0, length: 1024 } },
      {
        id: 'fs-write',
        method: 'fs.write_chunk',
        params: {
          path: '/workspace/b.txt',
          offset: 0,
          data: 'SGVsbG8=',
          eof: true,
          expectedBaseSha256: 'a'.repeat(64),
          createOnly: false,
        },
      },
      { id: 'fs-write-cancel', method: 'fs.write_cancel', params: { transferId: 'ul-1' } },
      { id: 'file-write-cancel', method: 'file.write_cancel', params: { botId: 'coder', transferId: 'ul-2' } },
      { id: 'fs-mkdir', method: 'fs.mkdir', params: { path: '/workspace/sub' } },
      { id: 'fs-rename', method: 'fs.rename', params: { from: '/workspace/a.txt', to: '/workspace/b.txt' } },
      { id: 'fs-delete', method: 'fs.delete', params: { path: '/workspace/b.txt', recursive: false } },
    ] as const

    for (const item of validFsRoutes) {
      const route = parseClientFrame({
        type: 'route',
        id: item.id,
        to: 'dev-desktop-1',
        method: item.method,
        params: item.params,
      })
      expect(route).toMatchObject({ type: 'route', method: item.method })
    }

    for (const bad of [
      { method: 'fs.list', params: { path: 'relative/path' } },
      { method: 'fs.stat', params: { path: '/a/../b' } },
      { method: 'fs.read_chunk', params: { path: '/a.txt', offset: -1, length: 10 } },
      { method: 'fs.mkdir', params: {} },
      { method: 'fs.rename', params: { from: '/a', to: 'b' } },
      { method: 'fs.delete', params: { path: '/a', recursive: 'yes' } },
      { method: 'fs.write_cancel', params: {} },
      { method: 'file.write_cancel', params: { transferId: 'ul-1' } },
      { method: 'fs.stat', params: { path: '/a.txt', includeSha256: 'yes' } },
      {
        method: 'fs.write_chunk',
        params: { path: '/a.txt', offset: 0, data: 'SGVsbG8=', eof: true, expectedBaseSha256: 'not-hex' },
      },
    ] as const) {
      expect(() =>
        parseClientFrame({
          type: 'route',
          id: `bad-${bad.method}`,
          to: 'dev-desktop-1',
          method: bad.method,
          params: bad.params,
        }),
      ).toThrow(RouteValidationError)
    }

    const msgWithAtt = parseServerFrame({
      type: 'group_message_changed',
      groupId: 'grp_alpha',
      message: {
        id: 'gmsg_att_1',
        groupId: 'grp_alpha',
        seq: 1,
        senderDeviceId: 'dev-1',
        text: 'See attached spec',
        targetBotRefs: ['bot:dev-1:coder'],
        isBroadcast: false,
        createdAt: 1000,
        replies: [],
        attachments: [
          {
            id: 'att-1',
            name: 'spec.pdf',
            mimeType: 'application/pdf',
            size: 2048,
            sha256: 'b'.repeat(64),
            sourceDeviceId: 'dev-1',
            sourcePath: '/tmp/spec.pdf',
            kind: 'other',
            stagedDevices: { 'dev-2': '/home/u/.sora/group-attachments/grp_alpha/att-1_spec.pdf' },
          },
        ],
      },
    })
    expect(msgWithAtt).toMatchObject({
      type: 'group_message_changed',
      message: {
        id: 'gmsg_att_1',
        attachments: [{ id: 'att-1', name: 'spec.pdf', sha256: 'b'.repeat(64) }],
      },
    })

    const groupsChangedDefault = parseServerFrame({
      type: 'groups_changed',
      groups: [
        {
          id: 'grp_default',
          name: 'Default Team',
          projectBrief: '',
          memberBotRefs: [],
          version: 1,
          createdAt: 1000,
          updatedAt: 1000,
        },
      ],
    })
    expect(groupsChangedDefault).toMatchObject({
      type: 'groups_changed',
      groups: [{ id: 'grp_default', enabledInSuper: true }],
    })

    const groupsChangedDisabled = parseServerFrame({
      type: 'groups_changed',
      groups: [
        {
          id: 'grp_disabled',
          name: 'Muted Team',
          projectBrief: '',
          memberBotRefs: [],
          enabledInSuper: false,
          version: 2,
          createdAt: 1000,
          updatedAt: 2000,
        },
      ],
    })
    expect(groupsChangedDisabled).toMatchObject({
      type: 'groups_changed',
      groups: [{ id: 'grp_disabled', enabledInSuper: false }],
    })

    expect(() =>
      parseServerFrame({
        type: 'groups_changed',
        groups: [
          {
            id: 'grp_bad',
            name: 'Bad Team',
            projectBrief: '',
            memberBotRefs: [],
            enabledInSuper: 'yes',
            version: 1,
            createdAt: 1000,
            updatedAt: 1000,
          },
        ],
      }),
    ).toThrow(ProtocolError)
  })

  it('round-trips device_removed, PresenceFrame.platform, and rejects SVG profile avatars', () => {
    expect(PROTOCOL_VERSION).toBe(2)

    const removed = parseServerFrame({
      type: 'device_removed',
      deviceId: 'dev-old',
      reason: 'replaced',
      replacedByDeviceId: 'dev-new',
    })
    expect(removed).toEqual({
      type: 'device_removed',
      deviceId: 'dev-old',
      reason: 'replaced',
      replacedByDeviceId: 'dev-new',
    })
    expect(decodeFrameLine('server', encodeFrame(removed).trimEnd())).toEqual(removed)

    expect(() =>
      parseServerFrame({
        type: 'device_removed',
        deviceId: 'dev-old',
        reason: 'other',
      }),
    ).toThrow(ProtocolError)

    const presenceWithPlatform = parseServerFrame({
      type: 'presence',
      deviceId: 'dev-phone',
      platform: 'android',
      online: true,
      lastSeen: 1000,
    })
    expect(presenceWithPlatform).toMatchObject({ type: 'presence', platform: 'android' })

    expect(() =>
      parseServerFrame({
        type: 'profile_changed',
        profile: {
          nickname: 'Sora',
          avatarDataUrl: 'data:image/svg+xml;base64,PHN2Zz48L3N2Zz4=',
          updatedAt: 1000,
        },
      }),
    ).toThrow(ProtocolError)
  })

  it('validates remote-terminal capability, terminal.* routes, and terminal_event frames', () => {
    expect(RELAY_CAPABILITIES).toContain('remote-terminal')

    const openRoute = parseClientFrame({
      type: 'route',
      id: 'term-open-1',
      to: 'dev-desktop',
      method: 'terminal.open',
      params: { botId: 'home', cwd: 'C:\\Users\\demo\\proj', fresh: true, cols: 120, rows: 40 },
    })
    expect(openRoute).toMatchObject({
      type: 'route',
      method: 'terminal.open',
      params: { botId: 'home', cwd: 'C:/Users/demo/proj', fresh: true, cols: 120, rows: 40 },
    })

    const subRoute = parseClientFrame({
      type: 'route',
      id: 'term-sub-1',
      to: 'dev-desktop',
      method: 'terminal.subscribe',
      params: { terminalId: 'term-1', includeHistory: true },
    })
    expect(subRoute).toMatchObject({ type: 'route', method: 'terminal.subscribe' })

    const inputRoute = parseClientFrame({
      type: 'route',
      id: 'term-in-1',
      to: 'dev-desktop',
      method: 'terminal.input',
      params: { terminalId: 'term-1', data: 'ls -la\n' },
    })
    expect(inputRoute).toMatchObject({ type: 'route', method: 'terminal.input' })

    expect(() =>
      parseClientFrame({
        type: 'route',
        id: 'term-resize-bad',
        to: 'dev-desktop',
        method: 'terminal.resize',
        params: { terminalId: 'term-1', cols: 0, rows: 24 },
      }),
    ).toThrow(RouteValidationError)

    expect(() =>
      parseClientFrame({
        type: 'route',
        id: 'term-in-big',
        to: 'dev-desktop',
        method: 'terminal.input',
        params: { terminalId: 'term-1', data: 'x'.repeat(65 * 1024) },
      }),
    ).toThrow(RouteValidationError)

    const chunkEvt = parseServerFrame({
      type: 'route_event',
      id: 'term-sub-1',
      seq: 1,
      event: { type: 'terminal_event', terminalId: 'term-1', kind: 'chunk', data: 'hello\r\n' },
    })
    expect(chunkEvt).toMatchObject({
      type: 'route_event',
      event: { type: 'terminal_event', terminalId: 'term-1', kind: 'chunk', data: 'hello\r\n' },
    })

    const exitEvt = parseServerFrame({
      type: 'route_event',
      id: 'term-sub-1',
      seq: 2,
      event: { type: 'terminal_event', terminalId: 'term-1', kind: 'exit', exitCode: 0 },
    })
    expect(exitEvt).toMatchObject({
      type: 'route_event',
      event: { type: 'terminal_event', terminalId: 'term-1', kind: 'exit', exitCode: 0 },
    })

    expect(() =>
      parseServerFrame({
        type: 'route_event',
        id: 'term-sub-1',
        seq: 3,
        event: { type: 'terminal_event', terminalId: 'term-1', kind: 'bogus' },
      }),
    ).toThrow(ProtocolError)
  })
})

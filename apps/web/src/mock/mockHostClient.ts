import { HostClient } from "../api/hostClient";
import type {
  HostAgentDocDto,
  HostBotDto,
  HostBotModelsResponse,
  HostBotPolicyDto,
  HostCheckpointDto,
  HostCompactResponse,
  HostCustomModelDto,
  HostCustomProviderDto,
  HostDoctorReportDto,
  HostGitDiffResponse,
  HostGitSummaryResponse,
  HostGoalDto,
  HostHealthDto,
  HostInboxItemDto,
  HostInstalledSkillDto,
  HostJobSnapshotDto,
  HostMarketCatalogResponse,
  HostMcpServerDto,
  HostMemoryFullSnapshotResponse,
  HostMemoryPreferencesDto,
  HostPendingQuestionDto,
  HostPendingToolApprovalDto,
  HostProviderDto,
  HostRelayDeviceDto,
  HostRelayStatusDto,
  HostSaveTimerRequest,
  HostSessionDetailDto,
  HostSessionSummaryDto,
  HostSettingsDto,
  HostSkillContentResponse,
  HostSlashCommandDto,
  HostSseEvent,
  HostStagedAttachmentDto,
  HostStatusDto,
  HostSuperHostResponseDto,
  HostSuperSettingsDto,
  HostSuperStateResponse,
  HostSuperTeamBotDto,
  HostSwitchSuperHostResponse,
  HostTimerDto,
  HostUpsertMcpRequest,
  HostWebSearchProviderDto,
  HostWorkerDetailDto,
  HostWorkspaceFileListResponse,
  HostWorkspaceFileReadResponse,
  HostWorktreeDto,
  PermissionMode,
  QuestionAnswerInput,
  ToolApprovalDecision,
} from "../api/types";
import { createMockDataBundle, MOCK_PHONE_DEVICE_ID, MOCK_SELF_DEVICE_ID, type MockDataBundle } from "./mockFixtures";

type EventListener = (ev: HostSseEvent) => void;

const okHealth = (): HostHealthDto => ({ ok: true, version: "2.0.3-preview" });

function clone<T>(v: T): T {
  return JSON.parse(JSON.stringify(v)) as T;
}

export class MockHostClient extends HostClient {
  private data: MockDataBundle;
  private listeners = new Set<EventListener>();
  private streamTimers = new Map<string, ReturnType<typeof setTimeout>[]>();
  private nextId = 1000;

  constructor() {
    super({ baseUrl: "http://mock.local", token: "mock-preview-token" });
    this.data = createMockDataBundle();
  }

  private emit(ev: HostSseEvent): void {
    for (const listener of this.listeners) {
      listener(ev);
    }
  }

  private clearStreamTimers(key: string): void {
    const timers = this.streamTimers.get(key);
    if (timers) {
      for (const t of timers) clearTimeout(t);
      this.streamTimers.delete(key);
    }
  }

  setSimulatedHostOffline(offline: boolean): void {
    if (offline) {
      const phone = this.data.relayDevices.find((d) => d.deviceId === MOCK_PHONE_DEVICE_ID);
      if (phone) phone.online = false;
      this.data.superHost.status = {
        mode: "remote_offline",
        hostDeviceId: MOCK_PHONE_DEVICE_ID,
        hostDeviceName: "phone",
        hostPlatform: "android",
        epoch: this.data.superHost.status.epoch + 1,
        hostOnline: false,
        lastSyncedAt: Date.now() - 180_000,
      };
      this.data.relayStatus.superHostDeviceId = MOCK_PHONE_DEVICE_ID;
      for (const c of this.data.superHost.candidates) {
        c.isCurrentHost = c.deviceId === MOCK_PHONE_DEVICE_ID;
        if (c.deviceId === MOCK_PHONE_DEVICE_ID) c.online = false;
      }
      for (const d of this.data.relayDevices) {
        d.isSuperHost = d.deviceId === MOCK_PHONE_DEVICE_ID;
      }
    } else {
      const phone = this.data.relayDevices.find((d) => d.deviceId === MOCK_PHONE_DEVICE_ID);
      if (phone) phone.online = true;
      this.data.superHost.status = {
        mode: "local_host",
        hostDeviceId: MOCK_SELF_DEVICE_ID,
        hostDeviceName: "Studio",
        hostPlatform: "linux",
        epoch: this.data.superHost.status.epoch + 1,
        hostOnline: true,
        lastSyncedAt: Date.now(),
      };
      this.data.relayStatus.superHostDeviceId = MOCK_SELF_DEVICE_ID;
      for (const c of this.data.superHost.candidates) {
        c.isCurrentHost = c.deviceId === MOCK_SELF_DEVICE_ID;
        if (c.deviceId === MOCK_PHONE_DEVICE_ID) c.online = true;
      }
      for (const d of this.data.relayDevices) {
        d.isSuperHost = d.deviceId === MOCK_SELF_DEVICE_ID;
      }
    }
    this.data.superState.hostStatus = clone(this.data.superHost.status);
    this.emit({ type: "super_host_changed" });
    this.emit({ type: "devices_changed" });
  }

  triggerSampleStream(sessionId: string): void {
    const detail = this.data.sessionDetails[sessionId];
    if (!detail) return;
    this.simulateAssistantReply(
      sessionId,
      "这是一段实时流式排版预览。\n\n你可以观察三套风格在**流式输出中**的输入框反馈、行距节奏和代码块渲染：\n\n```ts\nexport const designCheck = {\n  pills: \"minimal\",\n  hierarchy: \"whitespace + weight\",\n  contrast: \">= 4.5:1\",\n};\n```\n\n切换右上角或 `Alt+D` 风格条，样式会立即热更新。",
    );
  }

  private simulateAssistantReply(sessionId: string, fullText: string): void {
    const detail = this.data.sessionDetails[sessionId];
    if (!detail) return;
    this.clearStreamTimers(sessionId);

    const runId = `mock-run-${++this.nextId}`;
    const startedAt = Date.now();
    detail.busy = true;
    const summary = Object.values(this.data.sessionsByBot)
      .flat()
      .find((s) => s.id === sessionId);
    if (summary) summary.busy = true;

    this.emit({ type: "run_started", sessionId, runId });
    this.emit({ type: "activity_changed", sessionId, runId, activity: "正在整理回复…" });

    const timers: ReturnType<typeof setTimeout>[] = [];
    const chunks = fullText.match(/.{1,18}/gs) ?? [fullText];

    timers.push(
      setTimeout(() => {
        this.emit({
          type: "reasoning_delta",
          sessionId,
          runId,
          text: "检查上下文与当前页面布局层次，组织简明回答。",
        });
      }, 120),
    );

    chunks.forEach((chunk, idx) => {
      timers.push(
        setTimeout(() => {
          this.emit({ type: "text_delta", sessionId, runId, text: chunk });
        }, 280 + idx * 55),
      );
    });

    const finishDelay = 340 + chunks.length * 55;
    timers.push(
      setTimeout(() => {
        detail.busy = false;
        if (summary) {
          summary.busy = false;
          summary.updatedAt = Date.now();
        }
        detail.messages.push({
          id: ++this.nextId,
          role: "assistant",
          text: fullText,
          streaming: false,
          status: "done",
          startedAt,
          finishedAt: Date.now(),
          runId,
          retrying: false,
          steps: [
            {
              kind: "thinking",
              id: ++this.nextId,
              text: "检查上下文与当前页面布局层次，组织简明回答。",
            },
          ],
        });
        this.emit({ type: "run_finished", sessionId, runId, status: "done" });
        this.streamTimers.delete(sessionId);
      }, finishDelay),
    );

    this.streamTimers.set(sessionId, timers);
  }

  override subscribeEvents(
    onEvent: (event: HostSseEvent) => void,
    onStateChange?: (connected: boolean) => void,
  ): () => void {
    this.listeners.add(onEvent);
    const readyTimer = setTimeout(() => {
      onStateChange?.(true);
      onEvent({ type: "ready" });
    }, 10);
    return () => {
      clearTimeout(readyTimer);
      this.listeners.delete(onEvent);
      for (const key of this.streamTimers.keys()) {
        this.clearStreamTimers(key);
      }
    };
  }

  override async getHealth(): Promise<HostHealthDto> {
    return okHealth();
  }

  override async getStatus(): Promise<HostStatusDto> {
    return {
      version: "2.0.3-preview",
      homeDir: this.data.settings.homeDir,
      pid: 4200,
      port: 1420,
      relayState: this.data.relayStatus.state,
      relayOrigin: this.data.relayStatus.origin,
      relayDeviceId: this.data.relayStatus.deviceId,
      relayDeviceName: this.data.relayStatus.deviceName,
      botsCount: this.data.bots.length,
      busySessionsCount: 0,
      mcpServersCount: this.data.mcpServers.length,
      memoryEntities: this.data.memory.overview.entityCount,
      memoryEvents: this.data.memory.overview.activeEvents,
      activeTimersCount: this.data.timers.filter((t) => t.enabled).length,
    };
  }

  override async listBots(): Promise<HostBotDto[]> {
    return clone(this.data.bots);
  }

  override async createBot(body: {
    dir?: string;
    name?: string;
    intro?: string;
    avatar?: string;
    targetDeviceId?: string;
  }): Promise<HostBotDto> {
    const id = `mock-bot-${++this.nextId}`;
    const created: HostBotDto = {
      id,
      name: body.name?.trim() || "新 Bot",
      cwd: body.dir?.trim() || "/home/sora/workspace",
      isHome: false,
      avatar: body.avatar || null,
      intro: body.intro?.trim() || "",
      defaultModel: "anthropic/claude-sonnet-4-5",
      defaultThinkingLevel: "MEDIUM",
      permissionMode: "workspace_auto",
      isRemote: false,
      online: true,
      deviceId: MOCK_SELF_DEVICE_ID,
      deviceName: this.data.settings.deviceName,
    };
    this.data.bots.push(created);
    this.data.sessionsByBot[id] = [];
    return clone(created);
  }

  override async updateBot(
    botId: string,
    body: {
      name?: string;
      intro?: string;
      clearIntro?: boolean;
      avatar?: string;
      clearAvatar?: boolean;
      defaultModel?: string;
      defaultThinkingLevel?: string;
    },
  ): Promise<HostBotDto> {
    const bot = this.data.bots.find((b) => b.id === botId);
    if (!bot) throw new Error("Bot not found");
    if (body.name) bot.name = body.name;
    if (body.clearIntro) bot.intro = "";
    else if (body.intro !== undefined) bot.intro = body.intro;
    if (body.clearAvatar) bot.avatar = null;
    else if (body.avatar !== undefined) bot.avatar = body.avatar;
    if (body.defaultModel !== undefined) bot.defaultModel = body.defaultModel;
    if (body.defaultThinkingLevel !== undefined) bot.defaultThinkingLevel = body.defaultThinkingLevel;
    return clone(bot);
  }

  override async deleteBot(botId: string): Promise<HostHealthDto> {
    this.data.bots = this.data.bots.filter((b) => b.id !== botId);
    delete this.data.sessionsByBot[botId];
    return okHealth();
  }

  override async getBotAgentsDoc(): Promise<HostAgentDocDto> {
    return { exists: true, fileName: "AGENTS.md", content: "# Bot 规则\n\n保持回答简洁准确。", isOverride: false };
  }

  override async saveBotAgentsDoc(_botId: string, content: string): Promise<HostAgentDocDto> {
    return { exists: true, fileName: "AGENTS.md", content, isOverride: true };
  }

  override async deleteBotAgentsDoc(): Promise<HostHealthDto> {
    return okHealth();
  }

  override async getBotPolicy(botId: string): Promise<HostBotPolicyDto> {
    const bot = this.data.bots.find((b) => b.id === botId);
    const isPhone = Boolean(bot?.isRemote && bot?.deviceName?.toLowerCase().includes("phone"));
    const isDesktop = !isPhone;
    return {
      allCapabilities: true,
      skills: [],
      plugins: [],
      mcpServers: [],
      availableSkills: this.data.skills.map((s) => s.name),
      availablePlugins: isPhone
        ? [
            { id: "notes", name: "Notes" },
            { id: "weather", name: "Weather" },
          ]
        : [],
      availableMcpServers: this.data.mcpServers.map((m) => m.name),
      screenTools: isPhone,
      screenToolsSupported: isPhone,
      screenToolsReady: isPhone,
      miniappTools: isPhone,
      miniappToolsSupported: isPhone,
      browserTools: isDesktop,
      browserToolsSupported: isDesktop,
      browserToolsReady: isDesktop,
      memoryScope: "personal",
      memoryDispatch: true,
      superEnabled: true,
    };
  }

  override async updateBotPolicy(
    botId: string,
    body: {
      allCapabilities?: boolean;
      skills?: string[];
      plugins?: string[];
      mcpServers?: string[];
      screenTools?: boolean;
      miniappTools?: boolean;
      browserTools?: boolean;
      memoryScope?: string;
      memoryDispatch?: boolean;
      superEnabled?: boolean;
    },
  ): Promise<HostBotPolicyDto> {
    const base = await this.getBotPolicy(botId);
    return {
      ...base,
      ...(body.allCapabilities !== undefined ? { allCapabilities: body.allCapabilities } : {}),
      ...(body.skills !== undefined ? { skills: body.skills } : {}),
      ...(body.plugins !== undefined ? { plugins: body.plugins } : {}),
      ...(body.mcpServers !== undefined ? { mcpServers: body.mcpServers } : {}),
      ...(body.screenTools !== undefined ? { screenTools: body.screenTools } : {}),
      ...(body.miniappTools !== undefined ? { miniappTools: body.miniappTools } : {}),
      ...(body.browserTools !== undefined ? { browserTools: body.browserTools } : {}),
      ...(body.memoryScope !== undefined ? { memoryScope: body.memoryScope } : {}),
      ...(body.memoryDispatch !== undefined ? { memoryDispatch: body.memoryDispatch } : {}),
      ...(body.superEnabled !== undefined ? { superEnabled: body.superEnabled } : {}),
    };
  }

  override async setBotPermission(botId: string, mode: PermissionMode): Promise<HostHealthDto> {
    const bot = this.data.bots.find((b) => b.id === botId);
    if (bot) bot.permissionMode = mode;
    return okHealth();
  }

  override async getBotCommands(botId: string): Promise<HostSlashCommandDto[]> {
    return clone(this.data.commandsByBot[botId] ?? []);
  }

  override async getBotModels(): Promise<HostBotModelsResponse> {
    return {
      providers: clone(this.data.providers),
      currentProviderId: this.data.settings.defaultProvider,
      currentModelId: this.data.settings.defaultModel,
      currentThinkingLevel: this.data.settings.defaultThinkingLevel,
    };
  }

  override async listSessions(botId: string): Promise<HostSessionSummaryDto[]> {
    return clone(this.data.sessionsByBot[botId] ?? []);
  }

  override async listArchivedSessions(): Promise<HostSessionSummaryDto[]> {
    return [];
  }

  override async createSession(botId: string): Promise<{ sessionId: string; cwd: string }> {
    const bot = this.data.bots.find((b) => b.id === botId) ?? this.data.bots[0];
    const sessionId = `mock-sess-${++this.nextId}`;
    const cwd = bot?.cwd || "/home/sora";
    const summary: HostSessionSummaryDto = {
      id: sessionId,
      title: "新对话",
      updatedAt: Date.now(),
      filePath: `/mock/${sessionId}.jsonl`,
      cwd,
      pinned: false,
      archived: false,
      memoryExcluded: false,
      busy: false,
    };
    if (!this.data.sessionsByBot[botId]) this.data.sessionsByBot[botId] = [];
    this.data.sessionsByBot[botId].unshift(summary);
    this.data.sessionDetails[sessionId] = {
      sessionId,
      title: summary.title,
      cwd,
      busy: false,
      model: {
        providerId: this.data.settings.defaultProvider,
        modelId: this.data.settings.defaultModel,
        thinkingLevel: this.data.settings.defaultThinkingLevel,
      },
      usage: null,
      messages: [],
      queuedInputs: [],
    };
    return { sessionId, cwd };
  }

  override async getSession(sessionId: string): Promise<HostSessionDetailDto> {
    const detail = this.data.sessionDetails[sessionId];
    if (!detail) {
      return {
        sessionId,
        title: "",
        cwd: "/home/sora",
        busy: false,
        usage: null,
        messages: [],
        queuedInputs: [],
      };
    }
    return clone(detail);
  }

  override async updateSession(
    sessionId: string,
    patch: { title?: string; pinned?: boolean; archived?: boolean; memoryExcluded?: boolean },
  ): Promise<HostHealthDto> {
    for (const list of Object.values(this.data.sessionsByBot)) {
      const target = list.find((s) => s.id === sessionId);
      if (target) {
        if (patch.title !== undefined) target.title = patch.title;
        if (patch.pinned !== undefined) target.pinned = patch.pinned;
        if (patch.archived !== undefined) target.archived = patch.archived;
        if (patch.memoryExcluded !== undefined) target.memoryExcluded = patch.memoryExcluded;
      }
    }
    if (this.data.sessionDetails[sessionId] && patch.title !== undefined) {
      this.data.sessionDetails[sessionId].title = patch.title;
    }
    return okHealth();
  }

  override async deleteSession(sessionId: string): Promise<HostHealthDto> {
    for (const [botId, list] of Object.entries(this.data.sessionsByBot)) {
      this.data.sessionsByBot[botId] = list.filter((s) => s.id !== sessionId);
    }
    delete this.data.sessionDetails[sessionId];
    return okHealth();
  }

  override async exportSessionJsonl(sessionId: string): Promise<string> {
    return JSON.stringify(this.data.sessionDetails[sessionId] ?? {}, null, 2);
  }

  override async sendPrompt(
    sessionId: string,
    body: { text: string },
  ): Promise<HostHealthDto> {
    const detail = this.data.sessionDetails[sessionId];
    if (detail) {
      const trimmed = body.text.trim();
      detail.messages.push({
        id: ++this.nextId,
        role: "user",
        text: trimmed,
        streaming: false,
        status: "done",
        startedAt: Date.now(),
        finishedAt: Date.now(),
        runId: `u-${++this.nextId}`,
        retrying: false,
        steps: [],
      });
      if (!detail.title || detail.title === "新对话") {
        detail.title = trimmed.slice(0, 20);
        for (const list of Object.values(this.data.sessionsByBot)) {
          const s = list.find((item) => item.id === sessionId);
          if (s) s.title = detail.title;
        }
      }
      this.simulateAssistantReply(
        sessionId,
        `已收到「${trimmed.slice(0, 32)}」。当前处于零后端实时预览模式，你可以一边测试对话流排版，一边用 \`Alt+D\` 在 **A 原生极简**、**B 阅读手账**、**C 硬核工具** 之间即时切换对比。`,
      );
    }
    return okHealth();
  }

  override async abortSession(sessionId: string): Promise<HostHealthDto> {
    this.clearStreamTimers(sessionId);
    const detail = this.data.sessionDetails[sessionId];
    if (detail) detail.busy = false;
    this.emit({ type: "run_finished", sessionId, runId: "stopped", status: "stopped" });
    return okHealth();
  }

  override async compactSession(): Promise<HostCompactResponse> {
    return { ok: true, status: "compacted", tokensBefore: 28_400, tokensAfter: 8_100 };
  }

  override async setSessionModel(
    sessionId: string,
    providerId: string,
    modelId: string,
    thinkingLevel: string,
  ): Promise<HostHealthDto> {
    const detail = this.data.sessionDetails[sessionId];
    if (detail) {
      detail.model = { providerId, modelId, thinkingLevel };
    }
    return okHealth();
  }

  override async listQuestions(): Promise<HostPendingQuestionDto[]> {
    return [];
  }

  override async listApprovals(): Promise<HostPendingToolApprovalDto[]> {
    return [];
  }

  override async resolveApproval(
    _approvalId: string,
    _decision: ToolApprovalDecision,
  ): Promise<HostHealthDto> {
    this.emit({ type: "approvals_changed" });
    this.emit({ type: "super_state_changed" });
    return okHealth();
  }

  override async getSettings(): Promise<HostSettingsDto> {
    return clone(this.data.settings);
  }

  override async patchSettings(patch: Record<string, unknown>): Promise<HostSettingsDto> {
    if (patch.clearUserAvatar) {
      this.data.settings.userAvatar = "";
    }
    const { clearUserAvatar: _ignored, ...rest } = patch;
    Object.assign(this.data.settings, rest);
    return clone(this.data.settings);
  }

  override async listProviders(): Promise<HostProviderDto[]> {
    return clone(this.data.providers);
  }

  override async saveProviderKey(providerId: string, apiKey: string): Promise<HostHealthDto> {
    const p = this.data.providers.find((x) => x.id === providerId);
    if (p) {
      p.configured = true;
      p.keyHint = `${apiKey.slice(0, 4)}•••${apiKey.slice(-4)}`;
    }
    return okHealth();
  }

  override async clearProviderKey(providerId: string): Promise<HostHealthDto> {
    const p = this.data.providers.find((x) => x.id === providerId);
    if (p) {
      p.configured = false;
      p.keyHint = null;
    }
    return okHealth();
  }

  override async listCustomProviders(): Promise<HostCustomProviderDto[]> {
    return [];
  }

  override async saveCustomProvider(body: {
    id?: string;
    name: string;
    api: string;
    baseUrl: string;
    apiKey: string;
    models: HostCustomModelDto[];
  }): Promise<HostCustomProviderDto> {
    return {
      id: body.id || `custom-${++this.nextId}`,
      name: body.name,
      api: body.api,
      baseUrl: body.baseUrl,
      keyHint: body.apiKey ? "sk-•••" : null,
      models: body.models,
    };
  }

  override async listWebSearchProviders(): Promise<HostWebSearchProviderDto[]> {
    return clone(this.data.webSearchProviders);
  }

  override async saveWebSearchKey(providerId: string, apiKey: string): Promise<HostHealthDto> {
    const sp = this.data.webSearchProviders.find((x) => x.id === providerId);
    if (sp) {
      sp.configured = true;
      sp.keyHint = `${apiKey.slice(0, 4)}•••`;
    }
    return okHealth();
  }

  override async deleteWebSearchKey(providerId: string): Promise<HostHealthDto> {
    const sp = this.data.webSearchProviders.find((x) => x.id === providerId);
    if (sp) {
      sp.configured = false;
      sp.keyHint = null;
    }
    return okHealth();
  }

  override async getRelayStatus(): Promise<HostRelayStatusDto> {
    return clone(this.data.relayStatus);
  }

  override async generatePairCode(): Promise<{ link: string; expiresAt?: number | null }> {
    return {
      link: "sora://pair?origin=https%3A%2F%2Frelay.sora.space&code=DEMO-8492",
      expiresAt: Date.now() + 300_000,
    };
  }

  override async listRelayDevices(): Promise<HostRelayDeviceDto[]> {
    return clone(this.data.relayDevices);
  }

  override async renameRelayDevice(deviceId: string, name: string): Promise<HostHealthDto> {
    const dev = this.data.relayDevices.find((d) => d.deviceId === deviceId);
    if (dev) dev.name = name;
    if (this.data.relayStatus.deviceId === deviceId) {
      this.data.relayStatus.deviceName = name;
      this.data.settings.deviceName = name;
    }
    for (const c of this.data.superHost.candidates) {
      if (c.deviceId === deviceId) c.name = name;
    }
    if (this.data.superHost.status.hostDeviceId === deviceId) {
      this.data.superHost.status.hostDeviceName = name;
      if (this.data.superState.hostStatus) {
        this.data.superState.hostStatus.hostDeviceName = name;
      }
    }
    this.emit({ type: "devices_changed" });
    return okHealth();
  }

  override async revokeRelayDevice(deviceId: string): Promise<HostHealthDto> {
    this.data.relayDevices = this.data.relayDevices.filter((d) => d.deviceId !== deviceId);
    this.data.superHost.candidates = this.data.superHost.candidates.filter((c) => c.deviceId !== deviceId);
    this.emit({ type: "devices_changed" });
    return okHealth();
  }

  override async setRelayAllowRemote(allowRemote: boolean): Promise<HostRelayStatusDto> {
    this.data.relayStatus.allowRemote = allowRemote;
    return clone(this.data.relayStatus);
  }

  override async getSuperState(): Promise<HostSuperStateResponse> {
    return clone(this.data.superState);
  }

  override async getSuperHost(): Promise<HostSuperHostResponseDto> {
    return clone(this.data.superHost);
  }

  override async switchSuperHost(targetDeviceId: string): Promise<HostSwitchSuperHostResponse> {
    const target = this.data.superHost.candidates.find((c) => c.deviceId === targetDeviceId);
    if (!target) return { ok: false, error: "Device not found" };
    const nextEpoch = this.data.superHost.status.epoch + 1;
    this.data.superHost.status = {
      mode: target.isSelf ? "local_host" : "remote_client",
      hostDeviceId: target.deviceId,
      hostDeviceName: target.name,
      hostPlatform: target.platform,
      epoch: nextEpoch,
      hostOnline: target.online,
      lastSyncedAt: Date.now(),
    };
    this.data.relayStatus.superHostDeviceId = target.deviceId;
    for (const c of this.data.superHost.candidates) {
      c.isCurrentHost = c.deviceId === target.deviceId;
    }
    for (const d of this.data.relayDevices) {
      d.isSuperHost = d.deviceId === target.deviceId;
    }
    this.data.superState.hostStatus = clone(this.data.superHost.status);
    this.emit({ type: "super_host_changed" });
    return { ok: true, hostDeviceId: target.deviceId, epoch: nextEpoch };
  }

  override async retrySuperHost(): Promise<HostSuperHostResponseDto> {
    return clone(this.data.superHost);
  }

  override async dismissSuperHostNotice(): Promise<HostHealthDto> {
    this.data.superHost.status.notice = null;
    if (this.data.superState.hostStatus) this.data.superState.hostStatus.notice = null;
    return okHealth();
  }

  override async getSuperModels(): Promise<HostProviderDto[]> {
    return clone(this.data.providers);
  }

  override async setSuperModel(
    providerId: string,
    modelId: string,
    thinkingLevel: string,
  ): Promise<HostHealthDto> {
    this.data.superState.providerId = providerId;
    this.data.superState.modelId = modelId;
    this.data.superState.thinkingLevel = thinkingLevel;
    return okHealth();
  }

  override async compactSuper(): Promise<HostCompactResponse> {
    return { ok: true, status: "compacted", tokensBefore: 16_800, tokensAfter: 5_200 };
  }

  override async resetSuper(): Promise<HostHealthDto> {
    this.data.superState.messages = [];
    this.emit({ type: "super_state_changed" });
    return okHealth();
  }

  override async sendSuperPrompt(body: { text: string }): Promise<HostHealthDto> {
    const trimmed = body.text.trim();
    this.data.superState.messages.push({
      id: ++this.nextId,
      role: "user",
      text: trimmed,
      streaming: false,
      status: "done",
      startedAt: Date.now(),
      finishedAt: Date.now(),
      runId: `su-${++this.nextId}`,
      retrying: false,
      steps: [],
    });
    const runId = `sr-${++this.nextId}`;
    this.emit({ type: "super_run_started", runId });
    const reply = `已收到调度指令「${trimmed.slice(0, 28)}」，已按当前团队配置协调 Studio 与 phone 节点执行。`;
    setTimeout(() => {
      this.emit({ type: "super_text_delta", runId, text: reply });
    }, 180);
    setTimeout(() => {
      this.data.superState.messages.push({
        id: ++this.nextId,
        role: "assistant",
        text: reply,
        streaming: false,
        status: "done",
        startedAt: Date.now(),
        finishedAt: Date.now(),
        runId,
        retrying: false,
        steps: [],
      });
      this.emit({ type: "super_run_finished", runId, status: "done" });
    }, 480);
    return okHealth();
  }

  override async stageSuperAttachment(body: {
    name: string;
    mimeType: string;
  }): Promise<HostStagedAttachmentDto> {
    return {
      id: `att-${++this.nextId}`,
      name: body.name,
      mime: body.mimeType,
      size: 1024,
      path: `/tmp/${body.name}`,
      relativePath: body.name,
      kind: "other",
    };
  }

  override async abortSuper(): Promise<HostHealthDto> {
    this.emit({ type: "super_run_finished", runId: "aborted", status: "stopped" });
    return okHealth();
  }

  override async answerSuperQuestion(
    _requestId: string,
    _answers: QuestionAnswerInput[],
  ): Promise<HostHealthDto> {
    return okHealth();
  }

  override async dismissSuperQuestion(): Promise<HostHealthDto> {
    return okHealth();
  }

  override async getSuperTeam(): Promise<HostSuperTeamBotDto[]> {
    return clone(this.data.superTeam);
  }

  override async setSuperTeamBot(botRef: string, enabled: boolean): Promise<HostSuperTeamBotDto[]> {
    const member = this.data.superTeam.find((m) => m.ref === botRef);
    if (member) member.enabledInSuper = enabled;
    return clone(this.data.superTeam);
  }

  override async getSuperSettings(): Promise<HostSuperSettingsDto> {
    return clone(this.data.superSettings);
  }

  override async updateSuperSettings(
    patch: Partial<HostSuperSettingsDto>,
  ): Promise<HostSuperSettingsDto> {
    Object.assign(this.data.superSettings, patch);
    return clone(this.data.superSettings);
  }

  override async getSuperAgentsDoc(): Promise<HostAgentDocDto> {
    return {
      exists: Boolean(this.data.superAgentsDoc),
      fileName: "SUPER_AGENTS.md",
      content: this.data.superAgentsDoc,
      isOverride: true,
    };
  }

  override async saveSuperAgentsDoc(content: string): Promise<HostAgentDocDto> {
    this.data.superAgentsDoc = content;
    return this.getSuperAgentsDoc();
  }

  override async deleteSuperAgentsDoc(): Promise<HostHealthDto> {
    this.data.superAgentsDoc = "";
    return okHealth();
  }

  override async getSuperWorker(workerId: string): Promise<HostWorkerDetailDto> {
    const detail = this.data.workerDetails[workerId];
    if (!detail) throw new Error("Worker not found");
    return clone(detail);
  }

  override streamSuperWorker(
    workerId: string,
    handlers: { onSnapshot: (detail: HostWorkerDetailDto) => void },
  ): () => void {
    const detail = this.data.workerDetails[workerId];
    const timer = setTimeout(() => {
      if (detail) handlers.onSnapshot(clone(detail));
    }, 10);
    return () => clearTimeout(timer);
  }

  override async deleteSuperWorker(workerId: string): Promise<HostHealthDto> {
    this.data.superState.workers = this.data.superState.workers.filter((w) => w.workerId !== workerId);
    delete this.data.workerDetails[workerId];
    this.emit({ type: "super_state_changed" });
    return okHealth();
  }

  override async getMemorySnapshot(): Promise<HostMemoryFullSnapshotResponse> {
    return clone(this.data.memory);
  }

  override async updateMemoryPreferences(
    patch: Partial<HostMemoryPreferencesDto>,
  ): Promise<HostMemoryPreferencesDto> {
    Object.assign(this.data.memory.preferences, patch);
    return clone(this.data.memory.preferences);
  }

  override async consolidateMemory(): Promise<HostHealthDto> {
    return okHealth();
  }

  override async syncMemoryNow(): Promise<HostHealthDto> {
    return okHealth();
  }

  override async exportMemoryMarkdown(): Promise<string> {
    return "# Sora Memory Export\n\n- 界面与产品偏好\n";
  }

  override async listSkills(): Promise<HostInstalledSkillDto[]> {
    return clone(this.data.skills);
  }

  override async getSkillContent(id: string): Promise<HostSkillContentResponse> {
    const sk = this.data.skills.find((s) => s.id === id);
    return {
      id,
      content: `# ${sk?.name ?? id}\n\n${sk?.description ?? ""}\n`,
    };
  }

  override async toggleSkill(name: string, enabled: boolean): Promise<HostHealthDto> {
    const sk = this.data.skills.find((s) => s.name === name);
    if (sk) sk.enabled = enabled;
    return okHealth();
  }

  override async deleteSkill(id: string): Promise<HostHealthDto> {
    this.data.skills = this.data.skills.filter((s) => s.id !== id);
    return okHealth();
  }

  override async listMcpServers(): Promise<HostMcpServerDto[]> {
    return clone(this.data.mcpServers);
  }

  override async upsertMcpServer(name: string, body: HostUpsertMcpRequest): Promise<HostHealthDto> {
    const existing = this.data.mcpServers.find((m) => m.name === name);
    const target = body.transport === "http" ? body.url || "" : `${body.command || ""} ${(body.args ?? []).join(" ")}`.trim();
    if (existing) {
      Object.assign(existing, body, { target });
    } else {
      this.data.mcpServers.push({
        name,
        transport: body.transport,
        target,
        enabled: body.enabled ?? true,
        url: body.url,
        command: body.command,
        args: body.args,
        probeState: "READY",
        toolCount: 4,
      });
    }
    return okHealth();
  }

  override async toggleMcpServer(name: string, enabled: boolean): Promise<HostHealthDto> {
    const srv = this.data.mcpServers.find((m) => m.name === name);
    if (srv) srv.enabled = enabled;
    return okHealth();
  }

  override async deleteMcpServer(name: string): Promise<HostHealthDto> {
    this.data.mcpServers = this.data.mcpServers.filter((m) => m.name !== name);
    return okHealth();
  }

  override async probeAllMcpServers(): Promise<HostMcpServerDto[]> {
    return clone(this.data.mcpServers);
  }

  override async probeMcpServer(name: string): Promise<HostMcpServerDto> {
    const srv = this.data.mcpServers.find((m) => m.name === name);
    if (!srv) throw new Error("Server not found");
    return clone(srv);
  }

  override async listTimers(): Promise<HostTimerDto[]> {
    return clone(this.data.timers);
  }

  override async createTimer(body: HostSaveTimerRequest): Promise<HostTimerDto> {
    const created: HostTimerDto = {
      id: `timer-${++this.nextId}`,
      name: body.name,
      prompt: body.prompt,
      triggerType: body.triggerType,
      date: body.date ?? null,
      time: body.time ?? null,
      days: body.days ?? [],
      cronExpression: body.cronExpression ?? null,
      enabled: body.enabled ?? true,
      sessionId: body.sessionId ?? "mock-sess-design-review",
      cwd: "/workspace/sora",
      nextRunAt: Date.now() + 3_600_000,
    };
    this.data.timers.push(created);
    return clone(created);
  }

  override async updateTimer(id: string, body: HostSaveTimerRequest): Promise<HostTimerDto> {
    const target = this.data.timers.find((t) => t.id === id);
    if (!target) throw new Error("Timer not found");
    Object.assign(target, body);
    return clone(target);
  }

  override async toggleTimer(id: string, enabled: boolean): Promise<HostTimerDto> {
    const target = this.data.timers.find((t) => t.id === id);
    if (!target) throw new Error("Timer not found");
    target.enabled = enabled;
    return clone(target);
  }

  override async runTimerNow(): Promise<HostHealthDto> {
    return okHealth();
  }

  override async deleteTimer(id: string): Promise<HostHealthDto> {
    this.data.timers = this.data.timers.filter((t) => t.id !== id);
    return okHealth();
  }

  override async listInbox(): Promise<HostInboxItemDto[]> {
    return [];
  }

  override async getSessionGoal(): Promise<{ goal?: HostGoalDto | null }> {
    return { goal: null };
  }

  override async listSessionJobs(): Promise<HostJobSnapshotDto[]> {
    return [];
  }

  override async listBotFiles(botId: string, relPath = ""): Promise<HostWorkspaceFileListResponse> {
    return {
      botId,
      root: "/workspace/sora",
      path: relPath,
      entries: [
        { name: "apps", path: "apps", isDirectory: true, sizeBytes: 0, modifiedAt: Date.now() - 300_000 },
        { name: "packages", path: "packages", isDirectory: true, sizeBytes: 0, modifiedAt: Date.now() - 900_000 },
        { name: "README.md", path: "README.md", isDirectory: false, sizeBytes: 2480, modifiedAt: Date.now() - 120_000 },
      ],
    };
  }

  override async readBotFile(botId: string, relPath: string): Promise<HostWorkspaceFileReadResponse> {
    return {
      botId,
      path: relPath,
      content: `# ${relPath}\n\n零后端预览模式示例文件内容。\n`,
      sizeBytes: 64,
      truncated: false,
      isBinary: false,
      mtimeMs: Date.now(),
    };
  }

  override async getGitSummary(): Promise<HostGitSummaryResponse> {
    return {
      isGitRepo: true,
      branch: "ui/redesign-preview",
      totalAdditions: 142,
      totalDeletions: 86,
      files: [
        {
          path: "apps/web/src/styles/app.css",
          indexStatus: "M",
          workTreeStatus: "M",
          staged: false,
          additions: 94,
          deletions: 21,
        },
        {
          path: "apps/web/src/features/settings/RelaySettings.tsx",
          indexStatus: "M",
          workTreeStatus: "M",
          staged: false,
          additions: 48,
          deletions: 65,
        },
      ],
    };
  }

  override async getGitDiff(): Promise<HostGitDiffResponse> {
    return {
      path: "apps/web/src/styles/app.css",
      diff: "@@ -1,3 +1,4 @@\n+/* 3 visual style previews: native / editorial / workbench */\n :root {\n",
      truncated: false,
    };
  }

  override async listWorktrees(): Promise<HostWorktreeDto[]> {
    return [];
  }

  override async listCheckpoints(): Promise<HostCheckpointDto[]> {
    return [];
  }

  override async runDoctor(): Promise<HostDoctorReportDto> {
    return clone(this.data.doctor);
  }

  override async listMarketEntries(): Promise<HostMarketCatalogResponse> {
    return { entries: [], source: "mock", fetchedAt: Date.now(), stale: false };
  }
}

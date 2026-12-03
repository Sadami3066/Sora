import type {
  HostArchivedSessionDetailDto,
  HostArchivedSessionSummaryDto,
  HostBotDispatchDto,
  HostBotDto,
  HostDoctorReportDto,
  HostInstalledSkillDto,
  HostMcpServerDto,
  HostMemoryFullSnapshotResponse,
  HostProviderDto,
  HostRelayDeviceDto,
  HostRelayStatusDto,
  HostSessionDetailDto,
  HostSettingsDto,
  HostSlashCommandDto,
  HostSuperHostResponseDto,
  HostSuperSettingsDto,
  HostSuperStateResponse,
  HostSuperTeamBotDto,
  HostTimerDto,
  HostWebSearchProviderDto,
} from "../api/types";

const NOW = Date.now();
const MIN = 60_000;
const HOUR = 60 * MIN;

const ANON_AVATAR_SVG =
  "data:image/svg+xml;utf8," +
  encodeURIComponent(
    `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64"><defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1"><stop offset="0%" stop-color="#f9a8d4"/><stop offset="100%" stop-color="#f472b6"/></linearGradient></defs><rect width="64" height="64" rx="32" fill="url(#g)"/><circle cx="32" cy="26" r="11" fill="#fff5f7"/><path d="M16 54c3-11 10-16 16-16s13 5 16 16" fill="#fff5f7"/></svg>`,
  );

export const MOCK_SELF_DEVICE_ID = "dev-studio-pc";
export const MOCK_PHONE_DEVICE_ID = "dev-phone-main";
export const MOCK_ROOT_DEVICE_ID = "dev-root-lab";
export const MOCK_MAC_DEVICE_ID = "dev-macbook-air";

export interface MockDataBundle {
  settings: HostSettingsDto;
  providers: HostProviderDto[];
  webSearchProviders: HostWebSearchProviderDto[];
  relayStatus: HostRelayStatusDto;
  relayDevices: HostRelayDeviceDto[];
  bots: HostBotDto[];
  commandsByBot: Record<string, HostSlashCommandDto[]>;
  botSessions: Record<string, HostSessionDetailDto>;
  botArchives: Record<string, HostArchivedSessionSummaryDto[]>;
  archiveDetails: Record<string, HostArchivedSessionDetailDto>;
  superState: HostSuperStateResponse;
  superHost: HostSuperHostResponseDto;
  superTeam: HostSuperTeamBotDto[];
  superSettings: HostSuperSettingsDto;
  superAgentsDoc: string;
  skills: HostInstalledSkillDto[];
  mcpServers: HostMcpServerDto[];
  memory: HostMemoryFullSnapshotResponse;
  timers: HostTimerDto[];
  doctor: HostDoctorReportDto;
}

export function createMockDataBundle(): MockDataBundle {
  const providers: HostProviderDto[] = [
    {
      id: "anthropic",
      name: "Anthropic",
      supportsApiKey: true,
      hasOAuth: false,
      configured: true,
      keyHint: "sk-ant-•••89f2",
      models: [
        {
          id: "claude-sonnet-4-5",
          displayName: "Claude Sonnet 4.5",
          thinkingLevels: ["OFF", "MINIMAL", "LOW", "MEDIUM", "HIGH", "XHIGH", "MAX"],
        },
        {
          id: "claude-opus-4-1",
          displayName: "Claude Opus 4.1",
          thinkingLevels: ["OFF", "MINIMAL", "LOW", "MEDIUM", "HIGH", "XHIGH", "MAX"],
        },
      ],
    },
    {
      id: "openai",
      name: "OpenAI",
      supportsApiKey: true,
      hasOAuth: true,
      configured: true,
      keyHint: "sk-proj-•••21a4",
      models: [
        {
          id: "gpt-5.2",
          displayName: "GPT-5.2",
          thinkingLevels: ["OFF", "MINIMAL", "LOW", "MEDIUM", "HIGH", "XHIGH", "MAX"],
        },
        {
          id: "gpt-4.1-mini",
          displayName: "GPT-4.1 Mini",
          thinkingLevels: ["OFF", "LOW"],
        },
      ],
    },
    {
      id: "google",
      name: "Google Gemini",
      supportsApiKey: true,
      hasOAuth: false,
      configured: true,
      keyHint: "AIza•••c01e",
      models: [
        {
          id: "gemini-2.5-pro",
          displayName: "Gemini 2.5 Pro",
          thinkingLevels: ["OFF", "LOW", "MEDIUM", "HIGH"],
        },
      ],
    },
    {
      id: "deepseek",
      name: "DeepSeek",
      supportsApiKey: true,
      hasOAuth: false,
      configured: false,
      models: [
        {
          id: "deepseek-reasoner",
          displayName: "DeepSeek R1",
          thinkingLevels: ["OFF", "HIGH"],
        },
      ],
    },
  ];

  const relayDevices: HostRelayDeviceDto[] = [
    {
      deviceId: MOCK_SELF_DEVICE_ID,
      name: "Studio",
      platform: "linux",
      online: true,
      lastSeen: NOW - 8_000,
      botCount: 2,
      capabilities: ["desktop", "super_host", "super_worker"],
      isSelf: true,
      isSuperHost: true,
    },
    {
      deviceId: MOCK_PHONE_DEVICE_ID,
      name: "phone",
      platform: "android",
      online: true,
      lastSeen: NOW - 24_000,
      botCount: 1,
      capabilities: ["android", "screen", "super_host", "super_worker"],
      isSelf: false,
      isSuperHost: false,
    },
    {
      deviceId: MOCK_ROOT_DEVICE_ID,
      name: "root",
      platform: "android",
      online: true,
      lastSeen: NOW - 45_000,
      botCount: 2,
      capabilities: ["android", "root", "screen", "super_host", "super_worker"],
      isSelf: false,
      isSuperHost: false,
    },
    {
      deviceId: MOCK_MAC_DEVICE_ID,
      name: "MacBook Air",
      platform: "darwin",
      online: false,
      lastSeen: NOW - 5 * HOUR,
      botCount: 1,
      capabilities: ["desktop", "super_host", "super_worker"],
      isSelf: false,
      isSuperHost: false,
    },
  ];

  const bots: HostBotDto[] = [
    {
      id: "home",
      name: "Orbit Bot",
      cwd: "/home/sora/.sora/bots/home/workspace",
      isHome: true,
      intro: "主力开发与日常协作 Bot",
      defaultModel: "anthropic/claude-sonnet-4-5",
      defaultThinkingLevel: "MEDIUM",
      isRemote: false,
      online: true,
      deviceId: MOCK_SELF_DEVICE_ID,
      deviceName: "Studio",
    },
    {
      id: "bot-arch",
      name: "前端架构师",
      cwd: "/home/sora/.sora/bots/bot-arch/workspace",
      isHome: false,
      intro: "专注桌面端信息架构、排印层次与无障碍审查",
      defaultModel: "openai/gpt-5.2",
      defaultThinkingLevel: "HIGH",
      isRemote: false,
      online: true,
      deviceId: MOCK_SELF_DEVICE_ID,
      deviceName: "Studio",
    },
    {
      id: `remote:${MOCK_PHONE_DEVICE_ID}:bot-anon`,
      name: "千早爱音",
      cwd: "/storage/emulated/0/Sora",
      isHome: false,
      avatar: ANON_AVATAR_SVG,
      intro: "主力手机上的日常与日程 Bot",
      defaultModel: "anthropic/claude-sonnet-4-5",
      defaultThinkingLevel: "LOW",
      isRemote: true,
      deviceId: MOCK_PHONE_DEVICE_ID,
      deviceName: "phone",
      remoteBotId: "bot-anon",
      online: true,
      capabilities: ["android", "screen"],
    },
    {
      id: `remote:${MOCK_ROOT_DEVICE_ID}:bot-nailong`,
      name: "奶隆",
      cwd: "/data/local/tmp/sora",
      isHome: false,
      intro: "拥有 root 权限的系统自动化 Bot",
      defaultModel: "google/gemini-2.5-pro",
      defaultThinkingLevel: "MEDIUM",
      isRemote: true,
      deviceId: MOCK_ROOT_DEVICE_ID,
      deviceName: "root",
      remoteBotId: "bot-nailong",
      online: true,
      capabilities: ["android", "root", "screen"],
    },
    {
      id: `remote:${MOCK_ROOT_DEVICE_ID}:bot-naiwa`,
      name: "奶蛙",
      cwd: "/data/local/tmp/sora/wechat",
      isHome: false,
      intro: "专门负责微信聊天记录检索与归档",
      defaultModel: "google/gemini-2.5-pro",
      defaultThinkingLevel: "OFF",
      isRemote: true,
      deviceId: MOCK_ROOT_DEVICE_ID,
      deviceName: "root",
      remoteBotId: "bot-naiwa",
      online: true,
      capabilities: ["android", "root"],
    },
  ];

  const richSessionId = "mock-sess-design-review";
  const archSessionId = "mock-sess-type-scale";
  const phoneSessionId = "mock-sess-phone-notes";

  const botArchives: Record<string, HostArchivedSessionSummaryDto[]> = {
    home: [
      {
        archiveId: "arch-home-1",
        botId: "home",
        archivedAt: NOW - 48 * MIN,
        messageCount: 2,
        preview: "确认当前 Super 主设备切换状态与多节点同步",
      },
    ],
  };

  const archiveDetails: Record<string, HostArchivedSessionDetailDto> = {
    "arch-home-1": {
      archiveId: "arch-home-1",
      botId: "home",
      messages: [
        {
          id: 1,
          role: "user",
          text: "确认一下当前 Super 主设备和多端节点状态。",
          streaming: false,
          status: "done",
          startedAt: NOW - 50 * MIN,
          finishedAt: NOW - 50 * MIN,
          runId: "run-q-1",
          retrying: false,
          steps: [],
        },
        {
          id: 2,
          role: "assistant",
          text: "当前 Super 主设备是 **Studio**（本机），`phone` 和 `root` 均在线并作为协作节点就绪。如需随时把主设备切到手机，打开「设备与互联」直接点击切换即可。",
          streaming: false,
          status: "done",
          startedAt: NOW - 49 * MIN,
          finishedAt: NOW - 48 * MIN,
          runId: "run-q-2",
          retrying: false,
          steps: [],
        },
      ],
    },
  };

  const botSessions: Record<string, HostSessionDetailDto> = {
    home: {
      sessionId: richSessionId,
      botId: "home",
      title: "桌面端去 AI 味视觉方案对比",
      cwd: "/home/sora/.sora/bots/home/workspace",
      busy: false,
      model: {
        providerId: "anthropic",
        modelId: "claude-sonnet-4-5",
        thinkingLevel: "MEDIUM",
      },
      usage: {
        contextTokens: 28_400,
        contextWindow: 200_000,
        inputTokens: 19_200,
        outputTokens: 9_200,
        cacheReadTokens: 14_500,
        cacheWriteTokens: 1_800,
        cost: 0.042,
        compactionTriggerPercent: 75,
      },
      queuedInputs: [],
      messages: [
        {
          id: 1,
          role: "user",
          text: "帮我检查一下现在桌面端为什么总感觉有一股“AI 套壳味”，具体哪些组件噪音最大？",
          streaming: false,
          status: "done",
          startedAt: NOW - 12 * MIN,
          finishedAt: NOW - 12 * MIN,
          runId: "run-u-1",
          retrying: false,
          steps: [],
        },
        {
          id: 2,
          role: "assistant",
          text: `扫描 \`apps/web/src/features\` 后，核心噪音集中在三个层面：

### 视觉噪音分布

| 问题类型 | 出现频次 | 主要集中页面 | 优化方向 |
| --- | --- | --- | --- |
| 彩色胶囊与圆角徽标 | 91 处 | 设备互联、团队列表、顶栏状态 | 改为 6px 状态圆点 + 静默行内文字 |
| 冗余解释性副标题 | 42 处 | 常规设置、外观设置、管理页头 | 默认移除，仅必要项收进 \`?\` 悬浮说明 |
| 三层嵌套卡片边框 | 18 处 | 主画布、设备与设置分区 | 展平为单层 hairline 分割与留白层级 |

### 关键样式收口示例

\`\`\`css
/* 用清晰分割与留白建立层级，替代多层卡片嵌套 */
[data-ui-style="native"] .pi-section-panel {
  background: transparent;
  border: none;
  border-radius: 0;
  padding: 0;
}
\`\`\`

建议先保留三套风格并排切换（**A 原生极简** / **B 阅读手账** / **C 硬核工具**），在真实页面里点一遍聊天、Super 与设置后再敲定最终版本。`,
          streaming: false,
          status: "done",
          startedAt: NOW - 11 * MIN,
          finishedAt: NOW - 10.5 * MIN,
          runId: "run-a-1",
          retrying: false,
          steps: [
            {
              kind: "thinking",
              id: 101,
              text: "先统计 features 目录下的 Badge、rounded-full 和设置页副标题数量，定位视觉拥挤的源头。",
            },
            {
              kind: "tool",
              id: 102,
              tool: {
                id: 102,
                callId: "call-1",
                name: "grep_search",
                arguments: { path: "apps/web/src/features", pattern: "<Badge|rounded-full" },
                status: "done",
                output: "Matched 91 <Badge> and 97 rounded-full usages across 28 files.",
                startedAt: NOW - 11 * MIN,
                durationMs: 148,
              },
            },
          ],
        },
        {
          id: 3,
          role: "user",
          text: "好，按 A / B / C 三套风格都接上，另外在 C 风格里把设置做成居中浮动偏好弹窗，我想直接对比下全画布和弹窗的手感。",
          streaming: false,
          status: "done",
          startedAt: NOW - 5 * MIN,
          finishedAt: NOW - 5 * MIN,
          runId: "run-u-2",
          retrying: false,
          steps: [],
        },
        {
          id: 4,
          role: "assistant",
          text: "已经全部接入实时切换。你可以随时按 `Alt+D` 打开右下角演示条，直接切换 **A 原生极简**、**B 阅读手账**、**C 硬核工具** 以及浅色/深色模式。\n\n- 在 **A / B** 下，设置与设备保留在画布内，但彻底去掉卡片套娃和冗余小字。\n- 在 **C** 下，设置与设备会以居中紧凑偏好弹窗呈现，背后保留当前对话上下文，按 `Esc` 立即返回。\n- 打开「指认元素」后点击任意组件，即可复制组件标识发给我做定点微调。",
          streaming: false,
          status: "done",
          startedAt: NOW - 4.5 * MIN,
          finishedAt: NOW - 4 * MIN,
          runId: "run-a-2",
          retrying: false,
          steps: [],
        },
      ],
    },
    "bot-arch": {
      sessionId: archSessionId,
      botId: "bot-arch",
      title: "排版行高与无边框层次审阅",
      cwd: "/home/sora/.sora/bots/bot-arch/workspace",
      busy: false,
      model: {
        providerId: "openai",
        modelId: "gpt-5.2",
        thinkingLevel: "HIGH",
      },
      usage: null,
      queuedInputs: [],
      messages: [
        {
          id: 1,
          role: "user",
          text: "检查一下正文行宽和标题换行规则。",
          streaming: false,
          status: "done",
          startedAt: NOW - 2 * HOUR,
          finishedAt: NOW - 2 * HOUR,
          runId: "run-arch-1",
          retrying: false,
          steps: [],
        },
        {
          id: 2,
          role: "assistant",
          text: "正文行宽建议控制在 `65ch–72ch`，行高采用无单位值 `1.6–1.7`；页面主标题使用 `text-wrap: balance`，正文段落使用 `text-wrap: pretty`，避免孤词折行。",
          streaming: false,
          status: "done",
          startedAt: NOW - 119 * MIN,
          finishedAt: NOW - 118 * MIN,
          runId: "run-arch-2",
          retrying: false,
          steps: [],
        },
      ],
    },
    [`remote:${MOCK_PHONE_DEVICE_ID}:bot-anon`]: {
      sessionId: phoneSessionId,
      botId: `remote:${MOCK_PHONE_DEVICE_ID}:bot-anon`,
      title: "今晚会议要点与待办整理",
      cwd: "/storage/emulated/0/Sora",
      busy: false,
      model: {
        providerId: "anthropic",
        modelId: "claude-sonnet-4-5",
        thinkingLevel: "LOW",
      },
      usage: null,
      queuedInputs: [],
      messages: [
        {
          id: 1,
          role: "user",
          text: "帮我把今天下午拍的白板照片转成 3 条行动项。",
          streaming: false,
          status: "done",
          startedAt: NOW - 20 * MIN,
          finishedAt: NOW - 20 * MIN,
          runId: "run-p-1",
          retrying: false,
          steps: [],
        },
        {
          id: 2,
          role: "assistant",
          text: "已整理好 3 条行动项：\n1. 完成桌面端三套视觉语言的实时切换原型。\n2. 裁掉设置页多余的副标题和胶囊标签。\n3. 确认手机端与电脑端的设备身份展示一致。",
          streaming: false,
          status: "done",
          startedAt: NOW - 19 * MIN,
          finishedAt: NOW - 19 * MIN,
          runId: "run-p-2",
          retrying: false,
          steps: [],
        },
      ],
    },
  };

  const superTeam: HostSuperTeamBotDto[] = [
    {
      ref: "home",
      botId: "home",
      name: "Orbit Bot",
      avatar: null,
      intro: "主力开发与日常协作 Bot",
      deviceId: MOCK_SELF_DEVICE_ID,
      deviceName: "Studio",
      isRemote: false,
      isLocalDevice: true,
      online: true,
      enabledInSuper: true,
      busy: false,
      skills: ["modern-web-guidance", "code-review"],
      plugins: [],
      mcpServers: ["github", "filesystem"],
      screenTools: false,
      miniappTools: false,
      browserTools: true,
      memoryScope: "SHARED",
    },
    {
      ref: "bot-arch",
      botId: "bot-arch",
      name: "前端架构师",
      avatar: null,
      intro: "专注桌面端信息架构与无障碍审查",
      deviceId: MOCK_SELF_DEVICE_ID,
      deviceName: "Studio",
      isRemote: false,
      isLocalDevice: true,
      online: true,
      enabledInSuper: true,
      busy: true,
      skills: ["modern-web-guidance"],
      plugins: [],
      mcpServers: ["filesystem"],
      screenTools: false,
      miniappTools: false,
      browserTools: true,
      memoryScope: "SHARED",
    },
    {
      ref: `remote:${MOCK_PHONE_DEVICE_ID}:bot-anon`,
      botId: "bot-anon",
      name: "千早爱音",
      avatar: ANON_AVATAR_SVG,
      intro: "主力手机上的日常与日程 Bot",
      deviceId: MOCK_PHONE_DEVICE_ID,
      deviceName: "phone",
      isRemote: true,
      isLocalDevice: false,
      online: true,
      enabledInSuper: true,
      busy: true,
      skills: ["calendar", "notes", "screen"],
      plugins: ["notes", "weather"],
      mcpServers: ["notion"],
      screenTools: true,
      miniappTools: true,
      browserTools: false,
      memoryScope: "SHARED",
    },
    {
      ref: `remote:${MOCK_ROOT_DEVICE_ID}:bot-nailong`,
      botId: "bot-nailong",
      name: "奶隆",
      avatar: null,
      intro: "拥有 root 权限的系统自动化 Bot",
      deviceId: MOCK_ROOT_DEVICE_ID,
      deviceName: "root",
      isRemote: true,
      isLocalDevice: false,
      online: true,
      enabledInSuper: true,
      busy: false,
      skills: ["android-shell", "screen", "diagnostics"],
      plugins: [],
      mcpServers: [],
      screenTools: true,
      miniappTools: false,
      browserTools: false,
      memoryScope: "SHARED",
    },
    {
      ref: `remote:${MOCK_ROOT_DEVICE_ID}:bot-naiwa`,
      botId: "bot-naiwa",
      name: "奶蛙",
      avatar: null,
      intro: "专门负责微信聊天记录检索与归档",
      deviceId: MOCK_ROOT_DEVICE_ID,
      deviceName: "root",
      isRemote: true,
      isLocalDevice: false,
      online: true,
      enabledInSuper: false,
      busy: false,
      skills: ["wechat-archive"],
      plugins: [],
      mcpServers: [],
      screenTools: false,
      miniappTools: false,
      browserTools: false,
      memoryScope: "PRIVATE",
    },
  ];

  const activeDispatches: HostBotDispatchDto[] = [
    {
      dispatchId: "disp-ui-audit",
      botRef: "bot-arch",
      botId: "bot-arch",
      botName: "前端架构师",
      deviceId: MOCK_SELF_DEVICE_ID,
      deviceName: "Studio",
      isRemote: false,
      isLocalDevice: true,
      status: "running",
      promptPreview: "审查桌面端胶囊与间距一致性",
      activeStepText: "正在检查页面排版与行内元信息层次…",
      startedAt: NOW - 8 * MIN,
      updatedAt: NOW - 12_000,
      lastProgressAt: NOW - 12_000,
      linkOffline: false,
    },
    {
      dispatchId: "disp-phone-capture",
      botRef: `remote:${MOCK_PHONE_DEVICE_ID}:bot-anon`,
      botId: "bot-anon",
      botName: "千早爱音",
      botAvatar: ANON_AVATAR_SVG,
      deviceId: MOCK_PHONE_DEVICE_ID,
      deviceName: "phone",
      isRemote: true,
      isLocalDevice: false,
      status: "running",
      promptPreview: "同步手机端相册最新设计草图",
      activeStepText: "正在检索最近 24 小时截图列表",
      startedAt: NOW - 15 * MIN,
      updatedAt: NOW - 2 * MIN,
      lastProgressAt: NOW - 2 * MIN,
      linkOffline: false,
    },
  ];

  const superHost: HostSuperHostResponseDto = {
    status: {
      mode: "local_host",
      hostDeviceId: MOCK_SELF_DEVICE_ID,
      hostDeviceName: "Studio",
      hostPlatform: "linux",
      epoch: 4,
      hostOnline: true,
      lastSyncedAt: NOW - 6_000,
    },
    candidates: relayDevices.map((d) => ({
      deviceId: d.deviceId,
      name: d.name,
      platform: d.platform,
      online: d.online,
      supportsSuperHost: true,
      isSelf: d.isSelf,
      isCurrentHost: Boolean(d.isSuperHost),
      lastSeen: d.lastSeen,
    })),
  };

  const superState: HostSuperStateResponse = {
    busy: false,
    ready: true,
    providerId: "anthropic",
    modelId: "claude-sonnet-4-5",
    modelLabel: "Claude Sonnet 4.5",
    thinkingLevel: "MEDIUM",
    thinkingLevels: ["OFF", "LOW", "MEDIUM", "HIGH"],
    usage: {
      contextTokens: 16_800,
      contextWindow: 200_000,
      inputTokens: 12_400,
      outputTokens: 4_400,
      cacheReadTokens: 8_200,
      cacheWriteTokens: 900,
      cost: 0.026,
      compactionTriggerPercent: 75,
    },
    archivedCount: 2,
    activeToolText: null,
    error: null,
    pendingQuestion: null,
    hostStatus: superHost.status,
    activeDispatches,
    pendingBotQuestions: [],
    messages: [
      {
        id: 1,
        role: "user",
        text: "让前端架构师先盘点桌面端需要去胶囊的页面，同时让手机上的千早爱音把我下午存的 3 张参考图传过来。",
        streaming: false,
        status: "done",
        startedAt: NOW - 16 * MIN,
        finishedAt: NOW - 16 * MIN,
        runId: "s-run-1",
        retrying: false,
        steps: [],
      },
      {
        id: 2,
        role: "assistant",
        text: "已分派两项协作任务：\n\n1. **前端架构师**（Studio）正在扫描设置与主界面的胶囊和副标题占用，稍后汇总清单。\n2. **千早爱音**（phone）已定位到 3 张设计截图，正在等待你确认相册读取授权。",
        streaming: false,
        status: "done",
        startedAt: NOW - 15 * MIN,
        finishedAt: NOW - 14.5 * MIN,
        runId: "s-run-2",
        retrying: false,
        steps: [],
      },
    ],
  };

  return {
    settings: {
      deviceName: "Studio",
      defaultProvider: "anthropic",
      defaultModel: "claude-sonnet-4-5",
      defaultThinkingLevel: "MEDIUM",
      compactionTriggerPercent: 75,
      servePort: 1421,
      language: "zh-CN",
      sendKey: "enter",
      sendWhileRunning: "steer",
      chatFontScale: 100,
      processDetail: "detailed",
      autoRetry: true,
      backgroundJobWake: true,
      userNickname: "Studio",
      userAvatar: "",
      customSystemInstruction: "回答直接给结论，避免多余寒暄与套话。",
      osName: "Linux",
      arch: "x86_64",
      shellName: "bash",
      homeDir: "/home/sora",
    },
    providers,
    webSearchProviders: [
      { id: "tavily", name: "Tavily Search", configured: true, keyHint: "tvly-•••4a1d" },
      { id: "brave", name: "Brave Search", configured: false, keyHint: null },
    ],
    relayStatus: {
      enrolled: true,
      state: "connected",
      origin: "https://relay.sora.space",
      deviceId: MOCK_SELF_DEVICE_ID,
      deviceName: "Studio",
      allowRemote: true,
      superHostDeviceId: MOCK_SELF_DEVICE_ID,
    },
    relayDevices,
    bots,
    commandsByBot: {
      home: [
        { name: "compact", description: "整理当前对话上下文", source: "builtin" },
        { name: "review", description: "审查当前改动", source: "skill" },
      ],
      "bot-arch": [
        { name: "compact", description: "整理当前对话上下文", source: "builtin" },
      ],
    },
    botSessions,
    botArchives,
    archiveDetails,
    superState,
    superHost,
    superTeam,
    superSettings: {
      stallTimeoutMinutes: 10,
      questionTimeoutMinutes: 30,
      coalesceWindowMs: 1500,
      receiptMaxChars: 4000,
    },
    superAgentsDoc:
      "# Orbit Orch 协作规则\n\n- 涉及代码改动与编译优先委派给 Studio 本机 Bot。\n- 涉及手机端应用或截屏操作委派给 phone / root 设备。\n",
    skills: [
      {
        id: "skill-modern-web",
        name: "modern-web-guidance",
        description: "现代浏览器布局、排版、色彩对比度与交互规范审查",
        enabled: true,
        installedAt: NOW - 3 * 24 * HOUR,
        source: "market",
        removable: true,
      },
      {
        id: "skill-code-review",
        name: "code-review",
        description: "聚焦边界条件、并发状态与回归风险的代码审查流程",
        enabled: true,
        installedAt: NOW - 7 * 24 * HOUR,
        source: "builtin",
        removable: false,
      },
      {
        id: "skill-release-notes",
        name: "release-notes",
        description: "按变更日志自动整理面向用户的版本更新说明",
        enabled: false,
        installedAt: NOW - 14 * 24 * HOUR,
        source: "local",
        removable: true,
      },
    ],
    mcpServers: [
      {
        name: "github",
        transport: "http",
        target: "https://api.githubcopilot.com/mcp",
        url: "https://api.githubcopilot.com/mcp",
        enabled: true,
        hasAuthToken: true,
        probeState: "READY",
        toolCount: 14,
      },
      {
        name: "filesystem",
        transport: "stdio",
        target: "npx -y @modelcontextprotocol/server-filesystem .",
        command: "npx",
        args: ["-y", "@modelcontextprotocol/server-filesystem", "."],
        enabled: true,
        probeState: "READY",
        toolCount: 9,
      },
    ],
    memory: {
      overview: {
        activeBlocks: 2,
        archivedBlocks: 0,
        activeEvents: 2,
        entityCount: 3,
        relationCount: 2,
        pendingProposals: 0,
        pendingDispatchJobs: 0,
        lastConsolidationAt: NOW - 3 * HOUR,
      },
      blocks: [
        {
          id: "mem-b1",
          slug: "design-preferences",
          title: "界面与产品偏好",
          purpose: "记录审美与交互决策标准",
          content: "偏好克制、无套娃、无胶囊堆砌的原生桌面端体验；说明文案精简，不用开发术语。",
          domain: "WORK",
          pinned: true,
          owner: "USER",
          status: "ACTIVE",
          updatedAt: NOW - 25 * MIN,
        },
        {
          id: "mem-b2",
          slug: "devices-topology",
          title: "多端设备分工",
          purpose: "常用设备与角色",
          content: "Studio 为主力 Linux 开发机；phone 为日常主力安卓机；root 为自动化测试机。",
          domain: "PERSONAL",
          pinned: false,
          owner: "USER",
          status: "ACTIVE",
          updatedAt: NOW - 2 * HOUR,
        },
      ],
      proposals: [],
      entities: [
        {
          id: "ent-1",
          canonicalName: "Orbit",
          entityType: "PROJECT",
          aliases: ["Orbit"],
          summary: "跨端个人智能 Bot 工作台",
          domain: "WORK",
          pinned: true,
          updatedAt: NOW - HOUR,
        },
        {
          id: "ent-2",
          canonicalName: "Studio",
          entityType: "DEVICE",
          aliases: ["主力机"],
          summary: "Linux 桌面开发主机",
          domain: "WORK",
          pinned: false,
          updatedAt: NOW - 2 * HOUR,
        },
        {
          id: "ent-3",
          canonicalName: "千早爱音",
          entityType: "AGENT",
          aliases: [],
          summary: "主力手机 Bot",
          domain: "PERSONAL",
          pinned: false,
          updatedAt: NOW - 3 * HOUR,
        },
      ],
      relations: [
        {
          id: "rel-1",
          fromEntityId: "ent-2",
          fromEntityName: "Studio",
          relationType: "hosts",
          toEntityId: "ent-1",
          toEntityName: "Orbit",
          label: "主设备",
          isActive: true,
        },
      ],
      events: [
        {
          id: "ev-1",
          eventKind: "PREFERENCE",
          content: "桌面端改版需要同时演示原生极简、阅读手账和硬核工具三套方向。",
          tags: ["ui", "desktop"],
          entityNames: ["Orbit"],
          domain: "WORK",
          importance: 5,
          pinned: true,
          eventTime: NOW - 20 * MIN,
          createdAt: NOW - 20 * MIN,
          status: "ACTIVE",
          epistemicTier: "CONFIRMED",
        },
        {
          id: "ev-2",
          eventKind: "FACT",
          content: "多端统一接入同一个全局 Orbit Orch，不再按设备割裂。",
          tags: ["architecture"],
          entityNames: ["Orbit"],
          domain: "WORK",
          importance: 5,
          pinned: false,
          eventTime: NOW - 6 * HOUR,
          createdAt: NOW - 6 * HOUR,
          status: "ACTIVE",
          epistemicTier: "CONFIRMED",
        },
      ],
      auditLog: [
        {
          id: "aud-1",
          actor: "USER",
          actionType: "UPDATE_BLOCK",
          targetTable: "blocks",
          targetId: "mem-b1",
          summaryUserText: "更新了「界面与产品偏好」",
          createdAt: NOW - 25 * MIN,
          canRevert: true,
        },
      ],
      preferences: {
        mode: "AUTO",
        hotIdleDebounceSeconds: 60,
        coldConsolidationHours: 12,
        injectionMaxChars: 16000,
        guidance: "",
      },
      consolidating: false,
      syncStatus: {
        status: "SYNCED",
        lastSyncedAt: NOW - 10 * MIN,
      },
    },
    timers: [
      {
        id: "timer-1",
        name: "晨间代码与日程简报",
        prompt: "汇总昨日未完成任务和今日会议安排",
        triggerType: "daily",
        time: "09:00",
        days: [1, 2, 3, 4, 5],
        enabled: true,
        targetBotId: "home",
        nextRunAt: NOW + 11 * HOUR,
        lastDeliveredAt: NOW - 13 * HOUR,
      },
      {
        id: "timer-2",
        name: "每周依赖与安全检查",
        prompt: "检查前端与服务端依赖版本是否有安全更新",
        triggerType: "weekly",
        time: "10:30",
        days: [1],
        enabled: false,
        targetBotId: "bot-arch",
        nextRunAt: NOW + 3 * 24 * HOUR,
      },
    ],
    doctor: {
      version: "2.0.3-preview",
      homeDir: "/home/sora/.sora",
      os: "Linux x86_64",
      checks: [
        { category: "Host", name: "本地预览模式", status: "PASS", summary: "零后端模拟引擎运行正常" },
        { category: "Relay", name: "跨端互联", status: "PASS", summary: "3 台设备在线 · 1 台离线" },
        { category: "Models", name: "模型配置", status: "PASS", summary: "已配置 3 个模型服务商" },
      ],
    },
  };
}

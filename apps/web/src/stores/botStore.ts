import { create } from "zustand";
import type { HostClient } from "../api/hostClient";
import type {
  HostAgentDocDto,
  HostBotDto,
  HostBotPolicyDto,
  HostProviderDto,
  HostSlashCommandDto,
} from "../api/types";

export interface RemoteBotModelState {
  currentProviderId?: string | null;
  currentModelId?: string | null;
  currentThinkingLevel?: string | null;
  loading: boolean;
  error: string | null;
}

export interface BotStoreState {
  bots: HostBotDto[];
  commandsByBot: Record<string, HostSlashCommandDto[]>;
  remoteProvidersByBot: Record<string, HostProviderDto[]>;
  remoteModelStateByBot: Record<string, RemoteBotModelState>;

  setBots: (bots: HostBotDto[]) => void;
  clearBotPreview: (botId: string) => void;
  refreshBots: (client: HostClient) => Promise<HostBotDto[]>;
  loadBotCommands: (client: HostClient, botId: string) => Promise<void>;
  loadRemoteBotModels: (client: HostClient, botId: string, sessionId?: string) => Promise<void>;
  setRemoteModelSelection: (
    botId: string,
    providerId?: string | null,
    modelId?: string | null,
    thinkingLevel?: string | null,
  ) => void;
  createBot: (
    client: HostClient,
    input: {
      name?: string;
      intro?: string;
      avatar?: string;
      targetDeviceId?: string;
      model?: string;
      thinkingLevel?: string;
      enabledInSuper?: boolean;
      customCwd?: string;
    },
  ) => Promise<HostBotDto>;
  updateBotProfile: (
    client: HostClient,
    botId: string,
    patch: {
      name?: string;
      intro?: string;
      clearIntro?: boolean;
      avatar?: string;
      clearAvatar?: boolean;
      defaultModel?: string;
      defaultThinkingLevel?: string;
      updateDefaultModel?: boolean;
      enabledInSuper?: boolean;
      customCwd?: string | null;
      clearCustomCwd?: boolean;
    },
  ) => Promise<void>;
  deleteBot: (client: HostClient, botId: string) => Promise<void>;
  loadBotDetails: (
    client: HostClient,
    botId: string,
  ) => Promise<{ doc: HostAgentDocDto; policy: HostBotPolicyDto }>;
  saveAgentsDoc: (client: HostClient, botId: string, content: string) => Promise<HostAgentDocDto>;
  updateBotPolicy: (
    client: HostClient,
    botId: string,
    patch: {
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
      disabledBaseTools?: string[];
    },
  ) => Promise<HostBotPolicyDto>;
  reset: () => void;
}

function pruneBotRecord<T>(map: Record<string, T>, validIds: Set<string>): Record<string, T> {
  const next: Record<string, T> = {};
  for (const [k, v] of Object.entries(map)) {
    if (validIds.has(k)) next[k] = v;
  }
  return next;
}

export const useBotStore = create<BotStoreState>((set, get) => ({
  bots: [],
  commandsByBot: {},
  remoteProvidersByBot: {},
  remoteModelStateByBot: {},

  setBots: (bots) =>
    set((s) => {
      const validIds = new Set(bots.map((b) => b.id));
      return {
        bots,
        commandsByBot: pruneBotRecord(s.commandsByBot, validIds),
        remoteProvidersByBot: pruneBotRecord(s.remoteProvidersByBot, validIds),
        remoteModelStateByBot: pruneBotRecord(s.remoteModelStateByBot, validIds),
      };
    }),

  clearBotPreview: (botId) =>
    set((s) => {
      let changed = false;
      const bots = s.bots.map((b) => {
        if (b.id !== botId) return b;
        if (b.lastMessagePreview == null && b.lastMessageAt == null) return b;
        changed = true;
        return { ...b, lastMessagePreview: null, lastMessageAt: null };
      });
      return changed ? { bots } : s;
    }),

  refreshBots: async (client) => {
    const bots = await client.listBots();
    get().setBots(bots);
    return bots;
  },

  loadBotCommands: async (client, botId) => {
    const cmds = await client.getBotCommands(botId).catch(() => [] as HostSlashCommandDto[]);
    set((s) => ({
      commandsByBot: { ...s.commandsByBot, [botId]: cmds },
    }));
  },

  loadRemoteBotModels: async (client, botId, sessionId) => {
    set((s) => ({
      remoteModelStateByBot: {
        ...s.remoteModelStateByBot,
        [botId]: {
          ...(s.remoteModelStateByBot[botId] ?? {}),
          loading: true,
          error: null,
        },
      },
    }));
    try {
      const res = await client.getBotModels(botId, sessionId);
      const cleanProvider =
        res.currentProviderId && res.currentProviderId.toLowerCase() !== "remote"
          ? res.currentProviderId
          : null;
      const cleanModel =
        res.currentModelId && res.currentModelId.toLowerCase() !== "remote"
          ? res.currentModelId
          : null;
      set((s) => ({
        remoteProvidersByBot: { ...s.remoteProvidersByBot, [botId]: res.providers },
        remoteModelStateByBot: {
          ...s.remoteModelStateByBot,
          [botId]: {
            currentProviderId: cleanProvider,
            currentModelId: cleanModel,
            currentThinkingLevel: res.currentThinkingLevel ?? null,
            loading: false,
            error: null,
          },
        },
      }));
    } catch (err) {
      set((s) => ({
        remoteModelStateByBot: {
          ...s.remoteModelStateByBot,
          [botId]: {
            ...(s.remoteModelStateByBot[botId] ?? {}),
            loading: false,
            error: err instanceof Error ? err.message : "Failed to load models",
          },
        },
      }));
    }
  },

  setRemoteModelSelection: (botId, providerId, modelId, thinkingLevel) => {
    set((s) => {
      const prev = s.remoteModelStateByBot[botId] ?? { loading: false, error: null };
      const cleanProvider =
        providerId && providerId.trim() && providerId.trim().toLowerCase() !== "remote"
          ? providerId.trim()
          : prev.currentProviderId ?? null;
      const cleanModel =
        modelId && modelId.trim() && modelId.trim().toLowerCase() !== "remote"
          ? modelId.trim()
          : prev.currentModelId ?? null;
      return {
        remoteModelStateByBot: {
          ...s.remoteModelStateByBot,
          [botId]: {
            ...prev,
            currentProviderId: cleanProvider,
            currentModelId: cleanModel,
            currentThinkingLevel: thinkingLevel ?? prev.currentThinkingLevel ?? null,
          },
        },
      };
    });
  },

  createBot: async (client, input) => {
    const created = await client.createBot(input);
    await get().refreshBots(client);
    if (!get().bots.some((b) => b.id === created.id)) {
      set((s) => ({ bots: [...s.bots, created] }));
    }
    return created;
  },

  updateBotProfile: async (client, botId, patch) => {
    const updated = await client.updateBot(botId, patch);
    set((s) => ({
      bots: s.bots.map((b) => (b.id === botId ? updated : b)),
    }));
  },

  deleteBot: async (client, botId) => {
    await client.deleteBot(botId);
    await get().refreshBots(client);
    void import("./workbenchStore").then(({ useWorkbenchStore }) => {
      useWorkbenchStore.getState().pruneScope(botId);
    });
  },

  loadBotDetails: async (client, botId) => {
    const [doc, policy] = await Promise.all([
      client.getBotAgentsDoc(botId),
      client.getBotPolicy(botId),
    ]);
    return { doc, policy };
  },

  saveAgentsDoc: (client, botId, content) => client.saveBotAgentsDoc(botId, content),

  updateBotPolicy: async (client, botId, patch) => {
    const updated = await client.updateBotPolicy(botId, patch);
    await Promise.all([
      get().refreshBots(client).catch(() => void 0),
      get().loadBotCommands(client, botId).catch(() => void 0),
    ]);
    return updated;
  },

  reset: () => set({ bots: [], commandsByBot: {}, remoteProvidersByBot: {}, remoteModelStateByBot: {} }),
}));

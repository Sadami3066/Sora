import { create } from "zustand";
import type { HostClient } from "../api/hostClient";
import type {
  HostAgentDocDto,
  HostBotDto,
  HostBotPolicyDto,
  HostProviderDto,
  HostSlashCommandDto,
} from "../api/types";

export interface BotStoreState {
  bots: HostBotDto[];
  commandsByBot: Record<string, HostSlashCommandDto[]>;
  remoteProvidersByBot: Record<string, HostProviderDto[]>;

  setBots: (bots: HostBotDto[]) => void;
  refreshBots: (client: HostClient) => Promise<HostBotDto[]>;
  loadBotCommands: (client: HostClient, botId: string) => Promise<void>;
  loadRemoteBotModels: (client: HostClient, botId: string, sessionId?: string) => Promise<void>;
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

export const useBotStore = create<BotStoreState>((set, get) => ({
  bots: [],
  commandsByBot: {},
  remoteProvidersByBot: {},

  setBots: (bots) => set({ bots }),

  refreshBots: async (client) => {
    const bots = await client.listBots();
    set({ bots });
    return bots;
  },

  loadBotCommands: async (client, botId) => {
    const cmds = await client.getBotCommands(botId).catch(() => [] as HostSlashCommandDto[]);
    set((s) => ({
      commandsByBot: { ...s.commandsByBot, [botId]: cmds },
    }));
  },

  loadRemoteBotModels: async (client, botId, sessionId) => {
    const res = await client.getBotModels(botId, sessionId).catch(() => null);
    if (!res) return;
    set((s) => ({
      remoteProvidersByBot: { ...s.remoteProvidersByBot, [botId]: res.providers },
    }));
  },

  createBot: async (client, input) => {
    const created = await client.createBot(input);
    await get().refreshBots(client);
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

  reset: () => set({ bots: [], commandsByBot: {}, remoteProvidersByBot: {} }),
}));

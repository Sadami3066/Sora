import { create } from "zustand";
import type { HostClient } from "../api/hostClient";
import {
  computeContextPercent,
  encodeAttachmentBlock,
  formatClockTime,
  mapHostMessageToTurn,
  normalizeThinkingLevel,
} from "../api/mappers";
import type {
  AttachmentChip,
  BrowserElementComment,
  ChatTurn,
  ComposerAttachment,
  HostArchivedSessionDetailDto,
  HostArchivedSessionSummaryDto,
  HostBotDto,
  HostPendingQuestionDto,
  HostQueuedInputDto,
  HostUsageDto,
  QuestionAnswerInput,
  SessionTranscript,
  ThinkingLevel,
  TurnBlock,
} from "../api/types";
import { translate } from "../i18n";
import { useBotStore } from "./botStore";
import { type LiveRunState, useStreamStore } from "./streamStore";
import { useSuperStore } from "./superStore";

export const MAX_CACHED_TRANSCRIPTS = 10;
export const DEFAULT_SESSION_PAGE_SIZE = 40;

export interface SlashCommandStatus {
  kind: "compact" | "goal";
  phase: "running" | "done" | "error";
  message: string;
  retryText?: string;
}

const ACTIVE_BOT_STORAGE_KEY = "sora:activeBotId";
const COMPOSER_DRAFTS_STORAGE_KEY = "sora:composerDrafts";
const MAX_STORED_DRAFTS = 50;
const MAX_DRAFT_CHARS = 32_768;

let draftPersistTimer: ReturnType<typeof setTimeout> | null = null;
let pendingDraftsToFlush: Record<string, string> | null = null;
let draftFlushHookInstalled = false;

function loadStoredBotId(): string {
  if (typeof window === "undefined") return "";
  try {
    return window.localStorage.getItem(ACTIVE_BOT_STORAGE_KEY) ?? "";
  } catch {
    return "";
  }
}

function saveStoredBotId(botId: string): void {
  if (typeof window === "undefined") return;
  try {
    if (botId) window.localStorage.setItem(ACTIVE_BOT_STORAGE_KEY, botId);
    else window.localStorage.removeItem(ACTIVE_BOT_STORAGE_KEY);
  } catch {
    return;
  }
}

function loadStoredComposerDrafts(): Record<string, string> {
  if (typeof window === "undefined") return {};
  try {
    const raw = window.localStorage.getItem(COMPOSER_DRAFTS_STORAGE_KEY);
    if (!raw) return {};
    const parsed = JSON.parse(raw) as unknown;
    if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) return {};
    const out: Record<string, string> = {};
    for (const [k, v] of Object.entries(parsed as Record<string, unknown>)) {
      if (typeof v === "string" && v.length > 0 && v.length <= MAX_DRAFT_CHARS) {
        out[k] = v;
      }
    }
    return out;
  } catch {
    return {};
  }
}

function writeComposerDraftsNow(drafts: Record<string, string>): void {
  if (typeof window === "undefined") return;
  try {
    const entries = Object.entries(drafts)
      .filter(([, v]) => typeof v === "string" && v.length > 0)
      .slice(-MAX_STORED_DRAFTS)
      .map(([k, v]) => [k, v.length > MAX_DRAFT_CHARS ? v.slice(0, MAX_DRAFT_CHARS) : v] as const);
    window.localStorage.setItem(
      COMPOSER_DRAFTS_STORAGE_KEY,
      JSON.stringify(Object.fromEntries(entries)),
    );
  } catch {
    return;
  }
}

function flushPendingComposerDrafts(): void {
  if (draftPersistTimer !== null) {
    clearTimeout(draftPersistTimer);
    draftPersistTimer = null;
  }
  if (pendingDraftsToFlush !== null) {
    const snapshot = pendingDraftsToFlush;
    pendingDraftsToFlush = null;
    writeComposerDraftsNow(snapshot);
  }
}

function ensureDraftFlushHook(): void {
  if (draftFlushHookInstalled || typeof window === "undefined") return;
  draftFlushHookInstalled = true;
  window.addEventListener("pagehide", flushPendingComposerDrafts);
  window.addEventListener("beforeunload", flushPendingComposerDrafts);
}

function schedulePersistComposerDrafts(drafts: Record<string, string>, immediate = false): void {
  if (typeof window === "undefined") return;
  ensureDraftFlushHook();
  if (draftPersistTimer !== null) {
    clearTimeout(draftPersistTimer);
    draftPersistTimer = null;
  }
  if (immediate) {
    pendingDraftsToFlush = null;
    writeComposerDraftsNow(drafts);
    return;
  }
  pendingDraftsToFlush = drafts;
  draftPersistTimer = setTimeout(() => {
    draftPersistTimer = null;
    const snapshot = pendingDraftsToFlush;
    pendingDraftsToFlush = null;
    if (snapshot) writeComposerDraftsNow(snapshot);
  }, 250);
}

export function evictTranscriptLru(
  cache: Record<string, SessionTranscript>,
  order: string[],
  keepBotId: string,
  maxCount = MAX_CACHED_TRANSCRIPTS,
): { transcriptByBot: Record<string, SessionTranscript>; lruOrder: string[] } {
  const nextOrder = [...order];
  const nextCache = { ...cache };
  while (nextOrder.length > maxCount) {
    const candidateIdx = nextOrder.findIndex((id) => id !== keepBotId);
    if (candidateIdx < 0) break;
    const [evictId] = nextOrder.splice(candidateIdx, 1);
    delete nextCache[evictId];
  }
  return { transcriptByBot: nextCache, lruOrder: nextOrder };
}

function touchLru(order: string[], id: string): string[] {
  return [...order.filter((x) => x !== id), id];
}

function clearResolvedQuestionFromState(
  state: Pick<SessionStoreState, "pendingQuestions" | "transcriptByBot">,
  requestId: string,
): Partial<SessionStoreState> {
  const nextPending = state.pendingQuestions.filter((q) => q.requestId !== requestId);
  let nextTranscripts = state.transcriptByBot;
  let changed = nextPending.length !== state.pendingQuestions.length;
  for (const [botId, tr] of Object.entries(state.transcriptByBot)) {
    if (tr.pendingQuestion?.requestId === requestId) {
      if (nextTranscripts === state.transcriptByBot) {
        nextTranscripts = { ...state.transcriptByBot };
      }
      nextTranscripts[botId] = { ...tr, pendingQuestion: null };
      changed = true;
    }
  }
  if (!changed) return state as Partial<SessionStoreState>;
  return {
    pendingQuestions: nextPending,
    transcriptByBot: nextTranscripts,
  };
}

function materializeFinishedLiveRun(
  run: LiveRunState,
  locale: "zh-CN" | "en",
): ChatTurn | null {
  if (run.streaming || run.blocks.length === 0) return null;
  const textParts = run.blocks
    .filter((b): b is Extract<TurnBlock, { kind: "text" }> => b.kind === "text")
    .map((b) => b.text);
  const rawText = textParts.join("\n\n");
  const durationMs =
    run.finishedAt && run.startedAt > 0 && run.finishedAt >= run.startedAt
      ? run.finishedAt - run.startedAt
      : undefined;
  return {
    id: `m-local-${run.runId}`,
    runId: run.runId,
    role: "assistant",
    rawText,
    timestamp: formatClockTime(run.finishedAt ?? run.startedAt, locale),
    durationMs,
    status: run.status === "failed" ? "failed" : run.status === "stopped" ? "stopped" : "done",
    failed: run.failed,
    error: run.error,
    notices: [],
    attachments: [],
    blocks: run.blocks,
  };
}

function mergeOptimisticTurns(
  serverTurns: ChatTurn[],
  existingTurns: ChatTurn[] | undefined,
  preserveOptimistic: boolean,
): ChatTurn[] {
  if (!preserveOptimistic || !existingTurns || existingTurns.length === 0) {
    return serverTurns;
  }
  const trailingLocal: ChatTurn[] = [];
  for (let i = existingTurns.length - 1; i >= 0; i--) {
    const turn = existingTurns[i];
    if (turn.id.startsWith("u-local-")) {
      trailingLocal.unshift(turn);
    } else {
      break;
    }
  }
  if (trailingLocal.length === 0) return serverTurns;
  const serverUserTail = [...serverTurns].reverse().find((t) => t.role === "user");
  const unpersisted = trailingLocal.filter((localTurn) => {
    const localText = localTurn.rawText.trim();
    if (!serverUserTail) return true;
    const serverText = serverUserTail.rawText.trim();
    if (localText && serverText === localText) return false;
    if (!localText && localTurn.attachments.length > 0 && serverUserTail.attachments.length > 0) {
      return false;
    }
    return true;
  });
  return unpersisted.length > 0 ? [...serverTurns, ...unpersisted] : serverTurns;
}

const inFlightLoads = new Map<string, Promise<void>>();
const pendingLoads = new Map<string, { locale: "zh-CN" | "en"; reconcileRunId?: string }>();
const inFlightSends = new Map<string, Promise<boolean>>();
const modelUpdateSeqByBot = new Map<string, number>();
const slashStatusTimers = new Map<string, ReturnType<typeof setTimeout>>();
let localSeq = 0;

export interface SessionStoreState {
  activeBotId: string;
  sessionIdByBot: Record<string, string>;
  botIdBySessionId: Record<string, string>;
  transcriptByBot: Record<string, SessionTranscript>;
  lruOrder: string[];
  busyByBot: Record<string, boolean>;
  unreadByBot: Record<string, true>;
  loadingBotIds: Record<string, true>;
  botLoadErrors: Record<string, string>;
  loadingEarlierByBot: Record<string, true>;
  loadEarlierErrorByBot: Record<string, string>;
  archivesByBot: Record<string, HostArchivedSessionSummaryDto[]>;
  archivedDetail: HostArchivedSessionDetailDto | null;
  pendingQuestions: HostPendingQuestionDto[];
  composerFocusTick: number;
  actionError: string | null;
  composerTextBySession: Record<string, string>;
  quotedTextBySession: Record<string, string | null>;
  elementCommentsBySession: Record<string, BrowserElementComment[]>;
  slashStatusBySession: Record<string, SlashCommandStatus>;

  clearActionError: () => void;
  clearSlashStatus: (key: string) => void;
  seedEmptyBotTranscript: (botId: string) => void;
  hydrateBots: (client: HostClient, bots: HostBotDto[], locale: "zh-CN" | "en") => Promise<void>;
  syncBots: (bots: HostBotDto[], locale: "zh-CN" | "en", client?: HostClient) => void;
  selectBot: (client: HostClient, botId: string, locale: "zh-CN" | "en") => Promise<void>;
  loadBotSession: (
    client: HostClient,
    botId: string,
    locale: "zh-CN" | "en",
    reconcileRunId?: string,
  ) => Promise<void>;
  loadEarlierMessages: (
    client: HostClient,
    botId: string,
    locale: "zh-CN" | "en",
  ) => Promise<number>;
  resetBotSession: (client: HostClient, botId: string, locale: "zh-CN" | "en") => Promise<void>;
  rewindBot: (
    client: HostClient,
    botId: string,
    beforeUserTurnIndex: number,
    restoreText: string | undefined,
    locale: "zh-CN" | "en",
  ) => Promise<boolean>;
  loadBotArchives: (client: HostClient, botId: string) => Promise<void>;
  openArchive: (client: HostClient, botId: string, archiveId: string) => Promise<void>;
  closeArchive: () => void;
  patchSessionUsage: (sessionId: string, usage: HostUsageDto) => void;
  refreshQuestions: (client: HostClient) => Promise<void>;
  updateBotModel: (
    client: HostClient,
    botId: string,
    model: string,
    thinking: ThinkingLevel,
    locale: "zh-CN" | "en",
    options?: { skipLoad?: boolean },
  ) => Promise<void>;
  compactBot: (
    client: HostClient,
    botId: string,
    locale: "zh-CN" | "en",
  ) => Promise<{ ok: boolean; message?: string | null }>;
  setQueueForSession: (sessionId: string, queue: HostQueuedInputDto[]) => void;
  admitOptimisticUserInput: (sessionId: string, text: string, locale: "zh-CN" | "en") => void;
  removeQueuedInput: (
    client: HostClient,
    botId: string,
    kind: "steer" | "follow_up",
    text: string,
  ) => Promise<void>;
  promoteQueuedInput: (client: HostClient, botId: string, text: string) => Promise<void>;
  sendMessage: (
    client: HostClient,
    options: {
      botId: string;
      locale: "zh-CN" | "en";
      sendWhileRunning: "steer" | "queue";
      overrideText?: string;
      attachments?: ComposerAttachment[];
    },
  ) => Promise<boolean>;
  stopBot: (client: HostClient, botId: string) => Promise<void>;
  retryBot: (client: HostClient, botId: string) => Promise<void>;
  answerQuestion: (
    client: HostClient,
    requestId: string,
    answers: QuestionAnswerInput[],
  ) => Promise<void>;
  dismissQuestion: (client: HostClient, requestId: string) => Promise<void>;
  resumeInterruptedRun: (
    client: HostClient,
    botId: string,
    locale: "zh-CN" | "en",
  ) => Promise<void>;
  dismissInterruptedRun: (client: HostClient, botId: string) => Promise<void>;
  setComposerText: (key: string, value: string) => void;
  setQuotedText: (key: string, value: string | null) => void;
  addElementComment: (key: string, item: BrowserElementComment) => void;
  removeElementComment: (key: string, commentId: string) => void;
  clearElementComments: (key: string) => void;
  setBotBusy: (botId: string, busy: boolean) => void;
  markBotUnread: (botId: string) => void;
  clearBotUnread: (botId: string) => void;
  requestComposerFocus: () => void;
  reset: () => void;
}

export const useSessionStore = create<SessionStoreState>((set, get) => {
  const setSlashStatus = (
    key: string,
    status: SlashCommandStatus,
    autoClearMs?: number,
  ) => {
    const prevTimer = slashStatusTimers.get(key);
    if (prevTimer) {
      clearTimeout(prevTimer);
      slashStatusTimers.delete(key);
    }
    set((s) => ({
      slashStatusBySession: { ...s.slashStatusBySession, [key]: status },
    }));
    if (autoClearMs && autoClearMs > 0) {
      const timer = setTimeout(() => {
        slashStatusTimers.delete(key);
        get().clearSlashStatus(key);
      }, autoClearMs);
      slashStatusTimers.set(key, timer);
    }
  };

  return {
    activeBotId: loadStoredBotId(),
    sessionIdByBot: {},
    botIdBySessionId: {},
    transcriptByBot: {},
    lruOrder: [],
    busyByBot: {},
    unreadByBot: {},
    loadingBotIds: {},
    botLoadErrors: {},
    loadingEarlierByBot: {},
    loadEarlierErrorByBot: {},
    archivesByBot: {},
    archivedDetail: null,
    pendingQuestions: [],
    composerFocusTick: 0,
    actionError: null,
    composerTextBySession: loadStoredComposerDrafts(),
    quotedTextBySession: {},
    elementCommentsBySession: {},
    slashStatusBySession: {},

    clearActionError: () => set({ actionError: null }),

    seedEmptyBotTranscript: (botId) =>
      set((s) => {
        if (s.transcriptByBot[botId]) return s;
        const nextErrors = { ...s.botLoadErrors };
        delete nextErrors[botId];
        const nextOrder = [botId, ...s.lruOrder.filter((id) => id !== botId)].slice(
          0,
          MAX_CACHED_TRANSCRIPTS,
        );
        return {
          lruOrder: nextOrder,
          botLoadErrors: nextErrors,
          transcriptByBot: {
            ...s.transcriptByBot,
            [botId]: {
              sessionId: "",
              botId,
              turns: [],
              usage: null,
              contextPercent: 0,
              queuedInputs: [],
              pendingQuestion: null,
              loadedAt: Date.now(),
            },
          },
        };
      }),

    clearSlashStatus: (key) => {
      const prevTimer = slashStatusTimers.get(key);
      if (prevTimer) {
        clearTimeout(prevTimer);
        slashStatusTimers.delete(key);
      }
      set((s) => {
        if (!s.slashStatusBySession[key]) return s;
        const next = { ...s.slashStatusBySession };
        delete next[key];
        return { slashStatusBySession: next };
      });
    },

    hydrateBots: async (client, bots, locale) => {
      const nextBusy: Record<string, boolean> = {};
      for (const b of bots) {
        if (typeof b.busy === "boolean") {
          nextBusy[b.id] = b.busy;
        }
      }
      let targetBotId = get().activeBotId;
      if (!targetBotId || !bots.some((b) => b.id === targetBotId)) {
        targetBotId = bots.find((b) => b.isHome)?.id ?? bots[0]?.id ?? "";
      }
      saveStoredBotId(targetBotId);
      set((s) => ({
        activeBotId: targetBotId,
        busyByBot: { ...nextBusy, ...s.busyByBot },
      }));
      await Promise.all([
        targetBotId ? get().loadBotSession(client, targetBotId, locale) : Promise.resolve(),
        targetBotId ? useBotStore.getState().loadBotCommands(client, targetBotId) : Promise.resolve(),
        get().refreshQuestions(client),
      ]);
    },

    syncBots: (bots, locale, client) => {
      const curActive = get().activeBotId;
      const valid = new Set(bots.map((b) => b.id));
      let nextActive = curActive;
      if (!nextActive || !valid.has(nextActive)) {
        nextActive = bots.find((b) => b.isHome)?.id ?? bots[0]?.id ?? "";
      }
      if (nextActive !== curActive) {
        saveStoredBotId(nextActive);
      }
      set((s) => {
        const nextSessionIdByBot: Record<string, string> = {};
        const nextBotIdBySessionId: Record<string, string> = {};
        for (const [bId, sId] of Object.entries(s.sessionIdByBot)) {
          if (valid.has(bId)) {
            nextSessionIdByBot[bId] = sId;
            nextBotIdBySessionId[sId] = bId;
          }
        }
        const nextTranscriptByBot: Record<string, SessionTranscript> = {};
        for (const [bId, tr] of Object.entries(s.transcriptByBot)) {
          if (valid.has(bId)) {
            nextTranscriptByBot[bId] = tr;
            if (tr.sessionId) nextBotIdBySessionId[tr.sessionId] = bId;
          }
        }
        const nextLruOrder = s.lruOrder.filter((bId) => valid.has(bId));
        const nextBusy: Record<string, boolean> = {};
        for (const [bId, busy] of Object.entries(s.busyByBot)) {
          if (valid.has(bId)) nextBusy[bId] = busy;
        }
        for (const b of bots) {
          if (typeof b.busy === "boolean" && nextBusy[b.id] === undefined) {
            nextBusy[b.id] = b.busy;
          }
        }
        const nextUnread: Record<string, true> = {};
        for (const bId of Object.keys(s.unreadByBot)) {
          if (valid.has(bId)) nextUnread[bId] = true;
        }
        const nextArchives: Record<string, HostArchivedSessionSummaryDto[]> = {};
        for (const [bId, list] of Object.entries(s.archivesByBot)) {
          if (valid.has(bId)) nextArchives[bId] = list;
        }
        const nextLoadingBotIds: Record<string, true> = {};
        for (const bId of Object.keys(s.loadingBotIds)) {
          if (valid.has(bId)) nextLoadingBotIds[bId] = true;
        }
        const nextBotLoadErrors: Record<string, string> = {};
        for (const [bId, msg] of Object.entries(s.botLoadErrors)) {
          if (valid.has(bId)) nextBotLoadErrors[bId] = msg;
        }
        const nextLoadingEarlier: Record<string, true> = {};
        for (const bId of Object.keys(s.loadingEarlierByBot)) {
          if (valid.has(bId)) nextLoadingEarlier[bId] = true;
        }
        const nextLoadEarlierError: Record<string, string> = {};
        for (const [bId, msg] of Object.entries(s.loadEarlierErrorByBot)) {
          if (valid.has(bId)) nextLoadEarlierError[bId] = msg;
        }
        const removedSids = new Set<string>();
        for (const sId of Object.keys(s.botIdBySessionId)) {
          if (!nextBotIdBySessionId[sId]) removedSids.add(sId);
        }
        const pruneSessionRecord = <V,>(rec: Record<string, V>): Record<string, V> => {
          const out: Record<string, V> = {};
          for (const [k, v] of Object.entries(rec)) {
            if (!removedSids.has(k)) out[k] = v;
          }
          return out;
        };
        const nextPendingQuestions =
          removedSids.size > 0
            ? s.pendingQuestions.filter((q) => !removedSids.has(q.sessionId))
            : s.pendingQuestions;
        if (removedSids.size > 0) {
          const streamStore = useStreamStore.getState();
          for (const sid of removedSids) {
            if (streamStore.activeBySession[sid]) streamStore.clearRun(sid);
          }
        }
        return {
          activeBotId: nextActive,
          sessionIdByBot: nextSessionIdByBot,
          botIdBySessionId: nextBotIdBySessionId,
          transcriptByBot: nextTranscriptByBot,
          lruOrder: nextLruOrder,
          busyByBot: nextBusy,
          unreadByBot: nextUnread,
          archivesByBot: nextArchives,
          loadingBotIds: nextLoadingBotIds,
          botLoadErrors: nextBotLoadErrors,
          loadingEarlierByBot: nextLoadingEarlier,
          loadEarlierErrorByBot: nextLoadEarlierError,
          slashStatusBySession: pruneSessionRecord(s.slashStatusBySession),
          quotedTextBySession: pruneSessionRecord(s.quotedTextBySession),
          elementCommentsBySession: pruneSessionRecord(s.elementCommentsBySession),
          pendingQuestions: nextPendingQuestions,
          archivedDetail:
            nextActive !== curActive || !valid.has(curActive) ? null : s.archivedDetail,
        };
      });
      if (client && nextActive && nextActive !== curActive) {
        void get().loadBotSession(client, nextActive, locale);
        void useBotStore.getState().loadBotCommands(client, nextActive);
      }
    },

    selectBot: async (client, botId, locale) => {
      saveStoredBotId(botId);
      set((s) => {
        const nextOrder = s.transcriptByBot[botId] ? touchLru(s.lruOrder, botId) : s.lruOrder;
        const nextUnread = { ...s.unreadByBot };
        delete nextUnread[botId];
        return {
          activeBotId: botId,
          archivedDetail: null,
          lruOrder: nextOrder,
          unreadByBot: nextUnread,
          composerFocusTick: s.composerFocusTick + 1,
        };
      });
      await Promise.all([
        get().loadBotSession(client, botId, locale),
        useBotStore.getState().loadBotCommands(client, botId),
      ]);
    },

    loadBotSession: async (client, botId, locale, reconcileRunId) => {
      const existing = inFlightLoads.get(botId);
      if (existing) {
        const prev = pendingLoads.get(botId);
        pendingLoads.set(botId, {
          locale,
          reconcileRunId: reconcileRunId ?? prev?.reconcileRunId,
        });
        return existing;
      }

      const promise = (async () => {
        set((s) => {
          const nextErrors = { ...s.botLoadErrors };
          delete nextErrors[botId];
          return {
            loadingBotIds: { ...s.loadingBotIds, [botId]: true },
            botLoadErrors: nextErrors,
          };
        });
        try {
          const existingTranscript = get().transcriptByBot[botId];
          const limit =
            existingTranscript && existingTranscript.turns.length > DEFAULT_SESSION_PAGE_SIZE
              ? Math.min(5000, existingTranscript.turns.length + 10)
              : DEFAULT_SESSION_PAGE_SIZE;
          const detail = await client.getBotSession(botId, { limit });
          const sessionId = detail.sessionId;

          const serverTurns: ChatTurn[] = detail.messages
            .filter((m) => !m.streaming)
            .map((m) => mapHostMessageToTurn(m, locale));
          const liveNow = useStreamStore.getState().activeBySession[sessionId];
          const preserveOptimistic =
            !reconcileRunId &&
            Boolean(
              (detail.busy && liveNow?.streaming) ||
                liveNow?.runId.startsWith("pending-") ||
                inFlightSends.has(botId),
            );
          const latestExisting = get().transcriptByBot[botId];
          const turns = mergeOptimisticTurns(serverTurns, latestExisting?.turns, preserveOptimistic);

          const rawProvider = detail.model?.providerId?.trim() ?? "";
          const rawModelId = detail.model?.modelId?.trim() ?? "";
          const validDetailModel =
            rawProvider &&
            rawModelId &&
            rawProvider.toLowerCase() !== "remote" &&
            rawModelId.toLowerCase() !== "remote"
              ? `${rawProvider}/${rawModelId}`
              : undefined;
          const sanitizedExistingModel =
            latestExisting?.model && !latestExisting.model.toLowerCase().startsWith("remote/")
              ? latestExisting.model
              : undefined;
          const model = validDetailModel ?? sanitizedExistingModel;
          const thinking = detail.model?.thinkingLevel
            ? normalizeThinkingLevel(detail.model.thinkingLevel)
            : latestExisting?.thinking;

          const transcript: SessionTranscript = {
            sessionId,
            botId,
            turns,
            model,
            thinking,
            usage: detail.usage ?? null,
            contextPercent: computeContextPercent(detail.usage),
            queuedInputs: detail.queuedInputs ?? [],
            pendingQuestion: detail.pendingQuestion ?? null,
            interruptedRun: detail.interruptedRun ?? null,
            totalMessages: Math.max(detail.totalMessages ?? 0, turns.length),
            hasMore: Boolean(detail.hasMore),
            nextBefore: detail.nextBefore ?? null,
            userTurnOffset: detail.userTurnOffset ?? 0,
            loadedAt: Date.now(),
          };

          set((s) => {
            const curExisting = s.transcriptByBot[botId];
            const curLive = useStreamStore.getState().activeBySession[sessionId];
            const keepOptimistic =
              !reconcileRunId &&
              Boolean(
                (detail.busy && curLive?.streaming) ||
                  curLive?.runId.startsWith("pending-") ||
                  inFlightSends.has(botId),
              );
            const mergedTurns = mergeOptimisticTurns(
              serverTurns,
              curExisting?.turns,
              keepOptimistic,
            );
            const finalTranscript: SessionTranscript =
              mergedTurns === transcript.turns
                ? transcript
                : {
                    ...transcript,
                    turns: mergedTurns,
                    totalMessages: Math.max(transcript.totalMessages ?? 0, mergedTurns.length),
                  };
            const nextOrder = touchLru(s.lruOrder, botId);
            const evicted = evictTranscriptLru(
              { ...s.transcriptByBot, [botId]: finalTranscript },
              nextOrder,
              s.activeBotId,
            );
            const nextLoading = { ...s.loadingBotIds };
            delete nextLoading[botId];
            const nextErrors = { ...s.botLoadErrors };
            delete nextErrors[botId];
            const nextBotBySession = { ...s.botIdBySessionId, [sessionId]: botId };
            return {
              ...evicted,
              sessionIdByBot: { ...s.sessionIdByBot, [botId]: sessionId },
              botIdBySessionId: nextBotBySession,
              busyByBot: { ...s.busyByBot, [botId]: Boolean(detail.busy) },
              loadingBotIds: nextLoading,
              botLoadErrors: nextErrors,
            };
          });

          if (reconcileRunId) {
            useStreamStore.getState().clearRun(sessionId, reconcileRunId);
          } else if (!detail.busy) {
            const live = useStreamStore.getState().activeBySession[sessionId];
            if (live && !live.runId.startsWith("pending-") && !inFlightSends.has(botId)) {
              useStreamStore.getState().clearRun(sessionId);
            }
          } else if (detail.busy && detail.activeRunSnapshot) {
            useStreamStore.getState().hydrateFromSnapshot(sessionId, detail.activeRunSnapshot);
          }
        } catch (err) {
          const msg = err instanceof Error ? err.message : "Failed to load bot session";
          set((s) => {
            const nextLoading = { ...s.loadingBotIds };
            delete nextLoading[botId];
            return {
              loadingBotIds: nextLoading,
              botLoadErrors: { ...s.botLoadErrors, [botId]: msg },
            };
          });
        } finally {
          inFlightLoads.delete(botId);
        }
      })();

      inFlightLoads.set(botId, promise);
      await promise;

      const queued = pendingLoads.get(botId);
      if (queued) {
        pendingLoads.delete(botId);
        await get().loadBotSession(client, botId, queued.locale, queued.reconcileRunId);
      }
    },

    loadEarlierMessages: async (client, botId, locale) => {
      const curState = get();
      if (curState.loadingEarlierByBot[botId]) return 0;
      const current = curState.transcriptByBot[botId];
      if (!current || !current.hasMore || current.nextBefore == null) return 0;

      set((s) => {
        const nextErr = { ...s.loadEarlierErrorByBot };
        delete nextErr[botId];
        return {
          loadingEarlierByBot: { ...s.loadingEarlierByBot, [botId]: true },
          loadEarlierErrorByBot: nextErr,
        };
      });

      try {
        const detail = await client.getBotSession(botId, {
          limit: DEFAULT_SESSION_PAGE_SIZE,
          before: current.nextBefore,
        });
        const olderTurns = detail.messages
          .filter((m) => !m.streaming)
          .map((m) => mapHostMessageToTurn(m, locale));

        let addedCount = 0;
        set((s) => {
          const latest = s.transcriptByBot[botId];
          if (!latest) {
            const nextLoad = { ...s.loadingEarlierByBot };
            delete nextLoad[botId];
            return { loadingEarlierByBot: nextLoad };
          }
          const existingIds = new Set(latest.turns.map((t) => t.id));
          const uniqueOlder = olderTurns.filter((t) => !existingIds.has(t.id));
          addedCount = uniqueOlder.length;
          const nextLoad = { ...s.loadingEarlierByBot };
          delete nextLoad[botId];
          return {
            loadingEarlierByBot: nextLoad,
            transcriptByBot: {
              ...s.transcriptByBot,
              [botId]: {
                ...latest,
                turns: [...uniqueOlder, ...latest.turns],
                totalMessages: detail.totalMessages ?? latest.totalMessages,
                hasMore: Boolean(detail.hasMore),
                nextBefore: detail.nextBefore ?? null,
                userTurnOffset: detail.userTurnOffset ?? 0,
              },
            },
          };
        });
        return addedCount;
      } catch (err) {
        const msg = err instanceof Error ? err.message : "Failed to load earlier messages";
        set((s) => {
          const nextLoad = { ...s.loadingEarlierByBot };
          delete nextLoad[botId];
          return {
            loadingEarlierByBot: nextLoad,
            loadEarlierErrorByBot: { ...s.loadEarlierErrorByBot, [botId]: msg },
          };
        });
        return 0;
      }
    },

    resetBotSession: async (client, botId, locale) => {
      set({ actionError: null });
      const oldSessionId = get().sessionIdByBot[botId];
      try {
        const res = await client.resetBotSession(botId);
        if (oldSessionId) {
          useStreamStore.getState().clearRun(oldSessionId);
        }
        useBotStore.getState().clearBotPreview(botId);
        set((s) => {
          const prevTr = s.transcriptByBot[botId];
          const emptyTr: SessionTranscript = {
            sessionId: res.newSessionId,
            botId,
            turns: [],
            model: prevTr?.model,
            thinking: prevTr?.thinking,
            usage: null,
            contextPercent: 0,
            queuedInputs: [],
            pendingQuestion: null,
            interruptedRun: null,
            totalMessages: 0,
            hasMore: false,
            nextBefore: null,
            userTurnOffset: 0,
            loadedAt: Date.now(),
          };
          return {
            sessionIdByBot: { ...s.sessionIdByBot, [botId]: res.newSessionId },
            botIdBySessionId: { ...s.botIdBySessionId, [res.newSessionId]: botId },
            transcriptByBot: { ...s.transcriptByBot, [botId]: emptyTr },
            busyByBot: { ...s.busyByBot, [botId]: false },
            archivedDetail: null,
          };
        });
        await Promise.all([
          get().loadBotSession(client, botId, locale),
          get().loadBotArchives(client, botId),
          ...(typeof client.listBots === "function"
            ? [useBotStore.getState().refreshBots(client).catch(() => void 0)]
            : []),
        ]);
      } catch (err) {
        set({
          actionError: err instanceof Error ? err.message : "Failed to reset session",
        });
      }
    },

    rewindBot: async (client, botId, beforeUserTurnIndex, restoreText, locale) => {
      set({ actionError: null });
      try {
        await client.rewindBot(botId, beforeUserTurnIndex);
        const sid = get().sessionIdByBot[botId];
        if (sid) {
          useStreamStore.getState().clearRun(sid);
        }
        await get().loadBotSession(client, botId, locale);
        if (restoreText) {
          set((s) => ({
            composerTextBySession: {
              ...s.composerTextBySession,
              [botId]: restoreText,
            },
            composerFocusTick: s.composerFocusTick + 1,
          }));
        }
        return true;
      } catch (err) {
        set({
          actionError: err instanceof Error ? err.message : "Failed to rewind conversation",
        });
        return false;
      }
    },

    loadBotArchives: async (client, botId) => {
      try {
        const list = await client.listBotArchives(botId);
        set((s) => ({
          archivesByBot: { ...s.archivesByBot, [botId]: list },
        }));
      } catch {
        void 0;
      }
    },

    openArchive: async (client, botId, archiveId) => {
      set({ actionError: null });
      try {
        const detail = await client.getBotArchive(botId, archiveId);
        set({ archivedDetail: detail });
      } catch (err) {
        set({
          actionError: err instanceof Error ? err.message : "Failed to load archived session",
        });
      }
    },

    closeArchive: () => set({ archivedDetail: null }),

    patchSessionUsage: (sessionId, usage) => {
      set((s) => {
        const botId = s.botIdBySessionId[sessionId];
        if (!botId) return s;
        const tr = s.transcriptByBot[botId];
        if (!tr) return s;
        return {
          transcriptByBot: {
            ...s.transcriptByBot,
            [botId]: {
              ...tr,
              usage,
              contextPercent: computeContextPercent(usage),
            },
          },
        };
      });
    },

    refreshQuestions: async (client) => {
      let list: HostPendingQuestionDto[];
      try {
        list = await client.listQuestions();
      } catch {
        return;
      }
      const bySession = new Map(list.map((q) => [q.sessionId, q]));
      set((s) => {
        let changed = false;
        let nextTranscripts = s.transcriptByBot;
        for (const [botId, tr] of Object.entries(s.transcriptByBot)) {
          const nextQ = bySession.get(tr.sessionId) ?? null;
          if ((tr.pendingQuestion?.requestId ?? null) !== (nextQ?.requestId ?? null)) {
            if (!changed) {
              nextTranscripts = { ...s.transcriptByBot };
              changed = true;
            }
            nextTranscripts[botId] = { ...tr, pendingQuestion: nextQ };
          }
        }
        return changed
          ? { pendingQuestions: list, transcriptByBot: nextTranscripts }
          : { pendingQuestions: list };
      });
    },

    updateBotModel: async (client, botId, model, thinking, locale, options) => {
      const slash = model.indexOf("/");
      if (slash < 1) return;
      const providerId = model.slice(0, slash);
      const modelId = model.slice(slash + 1);
      let sid = get().sessionIdByBot[botId];
      if (!sid) {
        await get().loadBotSession(client, botId, locale);
        sid = get().sessionIdByBot[botId];
      }
      if (!sid) return;
      const prevTr = get().transcriptByBot[botId];
      set((s) => {
        const tr = s.transcriptByBot[botId];
        if (!tr) return s;
        return {
          actionError: null,
          transcriptByBot: {
            ...s.transcriptByBot,
            [botId]: { ...tr, model, thinking },
          },
        };
      });
      const seq = (modelUpdateSeqByBot.get(botId) ?? 0) + 1;
      modelUpdateSeqByBot.set(botId, seq);
      try {
        await client.setSessionModel(sid, providerId, modelId, thinking.toUpperCase());
        useBotStore.getState().setRemoteModelSelection(botId, providerId, modelId, thinking);
        if (!options?.skipLoad && modelUpdateSeqByBot.get(botId) === seq) {
          void get().loadBotSession(client, botId, locale);
        }
      } catch (err) {
        if (modelUpdateSeqByBot.get(botId) !== seq) return;
        const msg = err instanceof Error ? err.message : "Failed to switch model";
        set((s) => {
          const cur = s.transcriptByBot[botId];
          return {
            actionError: msg,
            transcriptByBot:
              cur && prevTr
                ? {
                    ...s.transcriptByBot,
                    [botId]: { ...cur, model: prevTr.model, thinking: prevTr.thinking },
                  }
                : s.transcriptByBot,
          };
        });
        throw err;
      }
    },

    compactBot: async (client, botId, locale) => {
      let sid = get().sessionIdByBot[botId];
      if (!sid) {
        await get().loadBotSession(client, botId, locale);
        sid = get().sessionIdByBot[botId];
      }
      if (!sid) {
        return { ok: false, message: "No active session" };
      }
      setSlashStatus(botId, {
        kind: "compact",
        phase: "running",
        message: translate(locale, "slash.compacting"),
      });
      try {
        const res = await client.compactSession(sid);
        if (res.ok) {
          await get().loadBotSession(client, botId, locale);
          setSlashStatus(
            botId,
            {
              kind: "compact",
              phase: "done",
              message: res.message || translate(locale, "slash.compactDone"),
            },
            3600,
          );
        } else {
          setSlashStatus(
            botId,
            {
              kind: "compact",
              phase: "done",
              message: res.message || translate(locale, "slash.compactEmpty"),
            },
            3600,
          );
        }
        return { ok: res.ok, message: res.message };
      } catch (err) {
        const msg = err instanceof Error ? err.message : "Compaction failed";
        setSlashStatus(botId, {
          kind: "compact",
          phase: "error",
          message: translate(locale, "slash.compactFailed", { error: msg }),
          retryText: "/compact",
        });
        return { ok: false, message: msg };
      }
    },

    setQueueForSession: (sessionId, queue) => {
      set((s) => {
        const botId = s.botIdBySessionId[sessionId];
        if (!botId) return s;
        const tr = s.transcriptByBot[botId];
        if (!tr) return s;
        return {
          transcriptByBot: {
            ...s.transcriptByBot,
            [botId]: { ...tr, queuedInputs: queue },
          },
        };
      });
    },

    admitOptimisticUserInput: (sessionId, text, locale) => {
      const cleanText = text.trim();
      if (!cleanText) return;
      set((s) => {
        const botId = s.botIdBySessionId[sessionId];
        if (!botId) return s;
        const tr = s.transcriptByBot[botId];
        if (!tr) return s;
        const last = tr.turns[tr.turns.length - 1];
        if (last && last.role === "user" && last.rawText.trim() === cleanText) return s;
        localSeq += 1;
        const admittedTurn: ChatTurn = {
          id: `u-admitted-${Date.now()}-${localSeq}`,
          runId: "",
          role: "user",
          rawText: cleanText,
          timestamp: formatClockTime(Date.now(), locale),
          status: "done",
          failed: false,
          notices: [],
          attachments: [],
          blocks: [],
        };
        return {
          transcriptByBot: {
            ...s.transcriptByBot,
            [botId]: {
              ...tr,
              turns: [...tr.turns, admittedTurn],
              queuedInputs: tr.queuedInputs.filter((q) => q.text.trim() !== cleanText),
            },
          },
        };
      });
    },

    removeQueuedInput: async (client, botId, kind, text) => {
      const sid = get().sessionIdByBot[botId];
      if (!sid) return;
      try {
        const queue = await client.removeQueuedInput(sid, kind, text);
        get().setQueueForSession(sid, queue);
        const currentDraft = (get().composerTextBySession[botId] ?? "").trim();
        const restored = currentDraft ? `${text}\n${currentDraft}` : text;
        get().setComposerText(botId, restored);
      } catch (err) {
        set({
          actionError: err instanceof Error ? err.message : "Failed to remove queued message",
        });
      }
    },

    promoteQueuedInput: async (client, botId, text) => {
      const sid = get().sessionIdByBot[botId];
      if (!sid) return;
      try {
        const queue = await client.promoteQueuedInput(sid, text);
        get().setQueueForSession(sid, queue);
      } catch (err) {
        set({
          actionError: err instanceof Error ? err.message : "Failed to promote queued message",
        });
      }
    },

    sendMessage: async (client, options) => {
      const lockKey = options.botId;
      if (inFlightSends.has(lockKey)) return false;

      const sendMessageImpl = async (
        c: HostClient,
        opts: Parameters<SessionStoreState["sendMessage"]>[1],
      ): Promise<boolean> => {
        const {
          botId,
          locale,
          sendWhileRunning,
          overrideText,
          attachments = [],
        } = opts;
        const raw = (overrideText ?? get().composerTextBySession[botId] ?? "").trim();
        if (!raw && attachments.length === 0) return false;

        if (attachments.length === 0 && raw === "/compact") {
          get().setComposerText(botId, "");
          await get().compactBot(c, botId, locale);
          return true;
        }

        let sessionId = get().sessionIdByBot[botId];
        if (!sessionId) {
          await get().loadBotSession(c, botId, locale);
          sessionId = get().sessionIdByBot[botId];
        }
        if (!sessionId) {
          set({ actionError: "Bot session is not ready yet" });
          return false;
        }

        const goalMatch =
          attachments.length === 0 ? raw.match(/^\/goal(?:\s+([\s\S]*))?$/i) : null;
        if (goalMatch) {
          const currentBot = useBotStore.getState().bots.find((b) => b.id === botId);
          if (currentBot?.isRemote) {
            get().setComposerText(botId, "");
            setSlashStatus(botId, {
              kind: "goal",
              phase: "error",
              message: translate(locale, "slash.goalRemoteUnsupported"),
            });
            return false;
          }
          const arg = (goalMatch[1] ?? "").trim();
          const lowerArg = arg.toLowerCase();
          get().setComposerText(botId, "");
          if (!arg) {
            setSlashStatus(botId, {
              kind: "goal",
              phase: "error",
              message: translate(locale, "slash.goalUsage"),
            });
            return false;
          }
          try {
            if (lowerArg === "pause") {
              setSlashStatus(botId, {
                kind: "goal",
                phase: "running",
                message: translate(locale, "common.loading"),
              });
              await c.pauseSessionGoal(sessionId);
              useSuperStore.getState().bumpGoalVersion();
              setSlashStatus(
                botId,
                { kind: "goal", phase: "done", message: translate(locale, "slash.goalPaused") },
                3600,
              );
              return true;
            }
            if (lowerArg === "resume") {
              setSlashStatus(botId, {
                kind: "goal",
                phase: "running",
                message: translate(locale, "common.loading"),
              });
              await c.resumeSessionGoal(sessionId);
              useSuperStore.getState().bumpGoalVersion();
              setSlashStatus(
                botId,
                { kind: "goal", phase: "done", message: translate(locale, "slash.goalResumed") },
                3600,
              );
              return true;
            }
            if (lowerArg === "clear" || lowerArg === "stop" || lowerArg === "cancel") {
              setSlashStatus(botId, {
                kind: "goal",
                phase: "running",
                message: translate(locale, "common.loading"),
              });
              await c.deleteSessionGoal(sessionId);
              useSuperStore.getState().bumpGoalVersion();
              setSlashStatus(
                botId,
                { kind: "goal", phase: "done", message: translate(locale, "slash.goalCleared") },
                3600,
              );
              return true;
            }

            setSlashStatus(botId, {
              kind: "goal",
              phase: "running",
              message: translate(locale, "common.loading"),
            });
            await c.createSessionGoal(sessionId, { objective: arg });
            useSuperStore.getState().bumpGoalVersion();
            setSlashStatus(
              botId,
              {
                kind: "goal",
                phase: "done",
                message: translate(locale, "slash.goalStarted", { objective: arg }),
              },
              3600,
            );
            const live = useStreamStore.getState().activeBySession[sessionId];
            const busy = Boolean(live?.streaming) || Boolean(get().busyByBot[botId]);
            if (!busy) {
              await sendMessageImpl(c, {
                botId,
                locale,
                sendWhileRunning,
                overrideText: arg,
              });
            }
            return true;
          } catch (err) {
            const msg = err instanceof Error ? err.message : "Goal command failed";
            setSlashStatus(botId, {
              kind: "goal",
              phase: "error",
              message: translate(locale, "slash.goalFailed", { error: msg }),
              retryText: raw,
            });
            return false;
          }
        }

        const quoted = overrideText === undefined ? get().quotedTextBySession[botId] : null;
        const baseText = quoted ? `> ${quoted}\n\n${raw}` : raw;

        const inlineImages: Array<{ data: string; mimeType: string; name?: string }> = [];
        const stagedMeta: Array<{ path: string; name: string; mime: string; size: number }> = [];
        const chips: AttachmentChip[] = [];

        for (const att of attachments) {
          if (att.kind === "folder" && att.folderPath) {
            try {
              const staged = await c.stageFolderAttachment(botId, att.folderPath);
              stagedMeta.push({
                path: staged.path,
                name: staged.name,
                mime: staged.mime,
                size: staged.size,
              });
              chips.push({
                id: staged.id,
                name: staged.name,
                mime: staged.mime,
                size: staged.size,
                path: staged.path,
                kind: "folder",
              });
            } catch (err) {
              const msg = err instanceof Error ? err.message : "Failed to attach folder";
              set({
                actionError: translate(locale, "chat.folderStageFailed", { error: msg }),
              });
              return false;
            }
            continue;
          }

          if (att.isInlineImage && att.dataBase64) {
            inlineImages.push({
              data: att.dataBase64,
              mimeType: att.mimeType,
              name: att.name,
            });
          }
          try {
            const staged = att.file
              ? await c.stageAttachmentStream(botId, att.file, att.name, att.mimeType)
              : await c.stageAttachment(botId, {
                  name: att.name,
                  mimeType: att.mimeType,
                  dataBase64: att.dataBase64 ?? "",
                });
            stagedMeta.push({
              path: staged.path,
              name: staged.name,
              mime: staged.mime,
              size: staged.size,
            });
            chips.push({
              id: staged.id,
              name: staged.name,
              mime: staged.mime,
              size: staged.size,
              path: staged.path,
              kind: att.kind,
              previewUrl: att.previewUrl,
            });
          } catch (err) {
            if (!att.isInlineImage || !att.dataBase64) {
              set({
                actionError: err instanceof Error ? err.message : "Failed to upload attachment",
              });
              return false;
            }
            chips.push({
              id: att.id,
              name: att.name,
              mime: att.mimeType,
              size: att.size,
              path: att.name,
              kind: "image",
              previewUrl: att.previewUrl,
            });
          }
        }

        const attachmentBlock = encodeAttachmentBlock(stagedMeta);
        const userContent = attachmentBlock
          ? baseText
            ? `${attachmentBlock}\n\n${baseText}`
            : attachmentBlock
          : baseText;

        const clearDraftOnSuccess = () => {
          if (overrideText === undefined) {
            get().setComposerText(botId, "");
            get().setQuotedText(botId, null);
          }
        };

        const liveRun = useStreamStore.getState().activeBySession[sessionId];
        const isCurrentlyRunning = Boolean(liveRun?.streaming) || Boolean(get().busyByBot[botId]);

        if (isCurrentlyRunning) {
          const queuedKind: "steer" | "follow_up" =
            sendWhileRunning === "queue" ? "follow_up" : "steer";
          const optimisticItem: HostQueuedInputDto = { kind: queuedKind, text: userContent };
          const prevQueue = get().transcriptByBot[botId]?.queuedInputs ?? [];
          get().setQueueForSession(sessionId, [...prevQueue, optimisticItem]);
          clearDraftOnSuccess();
          try {
            if (sendWhileRunning === "queue") {
              await c.followUpSession(sessionId, userContent, inlineImages);
            } else {
              await c.sendPrompt(sessionId, {
                text: userContent,
                steer: true,
                images: inlineImages,
              });
            }
            return true;
          } catch (err) {
            const curQueue = get().transcriptByBot[botId]?.queuedInputs ?? [];
            let removed = false;
            get().setQueueForSession(
              sessionId,
              curQueue.filter((item) => {
                if (!removed && item.kind === queuedKind && item.text === userContent) {
                  removed = true;
                  return false;
                }
                return true;
              }),
            );
            if (overrideText === undefined && !(get().composerTextBySession[botId] ?? "").trim()) {
              get().setComposerText(botId, baseText);
            }
            set({ actionError: err instanceof Error ? err.message : "Request failed" });
            return false;
          }
        }

        const carryTurn = liveRun ? materializeFinishedLiveRun(liveRun, locale) : null;
        localSeq += 1;
        const pendingRunId = `pending-${Date.now()}-${localSeq}`;
        const userTurn: ChatTurn = {
          id: `u-local-${Date.now()}-${localSeq}`,
          runId: pendingRunId,
          role: "user",
          rawText: baseText,
          timestamp: formatClockTime(Date.now(), locale),
          status: "done",
          failed: false,
          notices: [],
          attachments: chips,
          blocks: [],
        };

        set((s) => {
          const tr = s.transcriptByBot[botId];
          const baseTurns = tr ? [...tr.turns] : [];
          if (
            carryTurn &&
            !baseTurns.some((t) => t.role === "assistant" && t.runId === carryTurn.runId)
          ) {
            baseTurns.push(carryTurn);
          }
          const nextTurns = [...baseTurns, userTurn];
          const nextTr: SessionTranscript = tr
            ? { ...tr, turns: nextTurns }
            : {
                sessionId,
                botId,
                turns: nextTurns,
                usage: null,
                contextPercent: 0,
                queuedInputs: [],
                pendingQuestion: null,
                loadedAt: Date.now(),
              };
          return {
            transcriptByBot: { ...s.transcriptByBot, [botId]: nextTr },
            busyByBot: { ...s.busyByBot, [botId]: true },
          };
        });

        useStreamStore.getState().beginRun(sessionId, pendingRunId);

        try {
          await c.sendPrompt(sessionId, {
            text: userContent,
            steer: false,
            images: inlineImages,
          });
          clearDraftOnSuccess();
          return true;
        } catch (err) {
          const msg = err instanceof Error ? err.message : "Request failed";
          useStreamStore.getState().failRun(sessionId, pendingRunId, msg);
          get().setBotBusy(botId, false);
          set({ actionError: msg });
          return false;
        }
      };

      const promise = sendMessageImpl(client, options).finally(() => {
        inFlightSends.delete(lockKey);
      });
      inFlightSends.set(lockKey, promise);
      return promise;
    },

    stopBot: async (client, botId) => {
      const sid = get().sessionIdByBot[botId];
      if (!sid) return;
      set({ actionError: null });
      try {
        await client.abortSession(sid);
      } catch (err) {
        set({ actionError: err instanceof Error ? err.message : "Failed to stop bot" });
        return;
      }
      const cur = useStreamStore.getState().activeBySession[sid];
      if (cur) {
        useStreamStore.getState().finishRun(sid, cur.runId, "stopped");
      }
      get().setBotBusy(botId, false);
    },

    retryBot: async (client, botId) => {
      const sid = get().sessionIdByBot[botId];
      if (!sid) return;
      const pendingRunId = `pending-retry-${Date.now()}`;
      useStreamStore.getState().beginRun(sid, pendingRunId);
      get().setBotBusy(botId, true);
      try {
        await client.retrySession(sid);
      } catch (err) {
        const msg = err instanceof Error ? err.message : "Retry failed";
        useStreamStore.getState().failRun(sid, pendingRunId, msg);
        get().setBotBusy(botId, false);
      }
    },

    answerQuestion: async (client, requestId, answers) => {
      set({ actionError: null });
      try {
        await client.answerQuestion(requestId, answers);
        set((s) => clearResolvedQuestionFromState(s, requestId));
        await get().refreshQuestions(client);
      } catch (err) {
        set({ actionError: err instanceof Error ? err.message : "Failed to submit answer" });
      }
    },

    dismissQuestion: async (client, requestId) => {
      set({ actionError: null });
      try {
        await client.dismissQuestion(requestId);
        set((s) => clearResolvedQuestionFromState(s, requestId));
        await get().refreshQuestions(client);
      } catch (err) {
        set({ actionError: err instanceof Error ? err.message : "Failed to dismiss question" });
      }
    },

    resumeInterruptedRun: async (client, botId, locale) => {
      const sid = get().sessionIdByBot[botId];
      if (!sid) return;
      set({ actionError: null });
      try {
        await client.resumeInterruptedRun(sid);
        set((s) => {
          const tr = s.transcriptByBot[botId];
          if (!tr) return s;
          return {
            transcriptByBot: {
              ...s.transcriptByBot,
              [botId]: { ...tr, interruptedRun: null },
            },
          };
        });
        await get().loadBotSession(client, botId, locale);
      } catch (err) {
        const msg = err instanceof Error ? err.message : "Failed to resume task";
        set({ actionError: msg });
        throw err;
      }
    },

    dismissInterruptedRun: async (client, botId) => {
      const sid = get().sessionIdByBot[botId];
      if (!sid) return;
      set({ actionError: null });
      try {
        await client.dismissInterruptedRun(sid);
        set((s) => {
          const tr = s.transcriptByBot[botId];
          if (!tr) return s;
          return {
            transcriptByBot: {
              ...s.transcriptByBot,
              [botId]: { ...tr, interruptedRun: null },
            },
          };
        });
      } catch (err) {
        const msg = err instanceof Error ? err.message : "Failed to dismiss notice";
        set({ actionError: msg });
        throw err;
      }
    },

    setComposerText: (key, value) => {
      set((s) => {
        const next = { ...s.composerTextBySession, [key]: value };
        schedulePersistComposerDrafts(next, value.length === 0);
        return { composerTextBySession: next };
      });
    },

    setQuotedText: (key, value) => {
      set((s) => ({
        quotedTextBySession: { ...s.quotedTextBySession, [key]: value },
        composerFocusTick: value ? s.composerFocusTick + 1 : s.composerFocusTick,
      }));
    },

    addElementComment: (key, item) => {
      set((s) => {
        const existing = s.elementCommentsBySession[key] ?? [];
        return {
          elementCommentsBySession: {
            ...s.elementCommentsBySession,
            [key]: [...existing, item],
          },
          composerFocusTick: s.composerFocusTick + 1,
        };
      });
    },

    removeElementComment: (key, commentId) => {
      set((s) => {
        const existing = s.elementCommentsBySession[key];
        if (!existing || existing.length === 0) return s;
        const next = existing.filter((c) => c.id !== commentId);
        const nextMap = { ...s.elementCommentsBySession };
        if (next.length === 0) {
          delete nextMap[key];
        } else {
          nextMap[key] = next;
        }
        return { elementCommentsBySession: nextMap };
      });
    },

    clearElementComments: (key) => {
      set((s) => {
        if (!s.elementCommentsBySession[key]) return s;
        const nextMap = { ...s.elementCommentsBySession };
        delete nextMap[key];
        return { elementCommentsBySession: nextMap };
      });
    },

    setBotBusy: (botId, busy) => {
      set((s) => {
        if (Boolean(s.busyByBot[botId]) === busy) return s;
        return {
          busyByBot: { ...s.busyByBot, [botId]: busy },
        };
      });
    },

    markBotUnread: (botId) => {
      set((s) => ({
        unreadByBot: { ...s.unreadByBot, [botId]: true },
      }));
    },

    clearBotUnread: (botId) => {
      set((s) => {
        if (!s.unreadByBot[botId]) return s;
        const next = { ...s.unreadByBot };
        delete next[botId];
        return { unreadByBot: next };
      });
    },

    requestComposerFocus: () => {
      set((s) => ({ composerFocusTick: s.composerFocusTick + 1 }));
    },

    reset: () => {
      inFlightLoads.clear();
      pendingLoads.clear();
      inFlightSends.clear();
      modelUpdateSeqByBot.clear();
      for (const timer of slashStatusTimers.values()) {
        clearTimeout(timer);
      }
      slashStatusTimers.clear();
      set({
        sessionIdByBot: {},
        botIdBySessionId: {},
        transcriptByBot: {},
        lruOrder: [],
        busyByBot: {},
        unreadByBot: {},
        loadingBotIds: {},
        botLoadErrors: {},
        loadingEarlierByBot: {},
        loadEarlierErrorByBot: {},
        archivesByBot: {},
        archivedDetail: null,
        pendingQuestions: [],
        slashStatusBySession: {},
      });
    },
  };
});

import { create } from "zustand";
import { HostClient } from "../api/hostClient";
import { normalizeThinkingLevel } from "../api/mappers";
import type { HostSseEvent } from "../api/types";
import { translate } from "../i18n";
import {
  clearBrowserToken,
  discoverHostConnection,
  getDesktopEnv,
  reconnectHostNative,
  saveManualBrowserToken,
  showDesktopNotification,
  subscribeDesktopHostStatus,
  subscribeDesktopSystemResumed,
  type DesktopEnv,
} from "../platform/bridge";
import {
  collectNewNotificationItems,
  isUserAbortedError,
  resetNotificationBaselines,
  seedNotificationBaselines,
} from "../platform/notifications";
import { useBotStore } from "./botStore";
import { useGroupStore } from "./groupStore";
import { useSessionStore } from "./sessionStore";
import { useSettingsStore } from "./settingsStore";
import { useStreamStore } from "./streamStore";
import { SUPER_SESSION_ID, useSuperStore } from "./superStore";

export type ConnectionPhase = "connecting" | "live" | "error" | "needs_token";

let sseUnsubscribe: (() => void) | null = null;
let desktopHostStatusUnsub: (() => void) | null = null;
let desktopSystemResumedUnsub: (() => void) | null = null;
let connectGeneration = 0;
const notifiedGroupEvents = new Set<string>();

function resolveGroupNotifyLabel(groupId: string, botName: string): string {
  const grp = useGroupStore.getState().groups.find((g) => g.id === groupId);
  return grp?.name ? `${grp.name} · ${botName}` : botName;
}

function reconcileAllBots(client: HostClient): void {
  const sStore = useSessionStore.getState();
  const botStore = useBotStore.getState();
  const settingsStore = useSettingsStore.getState();
  const loc = settingsStore.locale;
  void settingsStore.refreshSettingsData(client);
  void sStore.refreshQuestions(client);
  void botStore.refreshBots(client).then((freshBots) => {
    const activeState = useSessionStore.getState();
    const validIds = new Set(freshBots.map((b) => b.id));
    activeState.syncBots(freshBots, loc, client);
    const syncedState = useSessionStore.getState();
    const activeBotId = syncedState.activeBotId;
    if (activeBotId) {
      void botStore.loadBotCommands(client, activeBotId);
    }
    const botsToRefresh = new Set<string>();
    if (activeBotId && validIds.has(activeBotId)) {
      botsToRefresh.add(activeBotId);
    }
    const botBySession = syncedState.botIdBySessionId;
    for (const sid of Object.keys(useStreamStore.getState().activeBySession)) {
      if (sid && sid !== SUPER_SESSION_ID) {
        const botId = botBySession[sid];
        if (botId && validIds.has(botId)) botsToRefresh.add(botId);
      }
    }
    for (const botId of botsToRefresh) {
      void syncedState.loadBotSession(client, botId, loc);
    }
  });
  const sup = useSuperStore.getState();
  void sup.refreshHost(client);
  void sup.refreshState(client);
  void sup.refreshInbox(client);
  void useGroupStore.getState().refreshGroups(client).then(() => {
    const selectedGroupId = useGroupStore.getState().selectedGroupId;
    if (selectedGroupId) {
      void useGroupStore.getState().loadMessages(client, selectedGroupId);
    }
  });
}

function resolveBotLabel(botId: string | undefined, locale: "zh-CN" | "en"): string {
  if (!botId) return translate(locale, "nav.untitledChat");
  return (
    useBotStore.getState().bots.find((b) => b.id === botId)?.name ||
    translate(locale, "nav.untitledChat")
  );
}

function handleHostSseEvent(client: HostClient, ev: HostSseEvent): void {
  const sessionStore = useSessionStore.getState();
  const streamStore = useStreamStore.getState();
  const botStore = useBotStore.getState();
  const settingsStore = useSettingsStore.getState();
  const locale = settingsStore.locale;

  if (ev.type === "resync_required") {
    reconcileAllBots(client);
    return;
  }

  if (ev.type === "interrupted_changed") {
    if (sessionStore.activeBotId) {
      void sessionStore.loadBotSession(client, sessionStore.activeBotId, locale);
    }
    return;
  }

  if (ev.type === "questions_changed") {
    void sessionStore.refreshQuestions(client).then(() => {
      const fresh = collectNewNotificationItems(
        "question",
        useSessionStore.getState().pendingQuestions,
        (q) => q.requestId,
      );
      const botBySession = useSessionStore.getState().botIdBySessionId;
      for (const q of fresh) {
        const isSuper = ev.status?.startsWith("super:");
        const botId = botBySession[q.sessionId];
        const title = isSuper ? "Super Sora" : resolveBotLabel(botId, locale);
        void showDesktopNotification({
          tag: isSuper ? "super" : botId ? `bot:${botId}` : `session:${q.sessionId}`,
          title: translate(locale, "notify.questionTitle", { title }),
          body: translate(locale, "notify.questionBody"),
          command: isSuper
            ? { kind: "super" }
            : botId
              ? { kind: "bot", botId }
              : { kind: "chat", sessionId: q.sessionId },
        });
      }
    });
    if (ev.status?.startsWith("super:")) {
      useSuperStore.getState().scheduleRefreshState(client);
    }
    return;
  }

  if (ev.type === "inbox_changed") {
    void useSuperStore
      .getState()
      .refreshInbox(client)
      .then(() => {
        const fresh = collectNewNotificationItems(
          "inbox",
          useSuperStore.getState().inbox,
          (item) => item.id,
        );
        const botBySession = useSessionStore.getState().botIdBySessionId;
        for (const item of fresh) {
          if ((item.source !== "timer" && item.source !== "goal") || item.status !== "unread") continue;
          const botId = item.sessionId ? botBySession[item.sessionId] : undefined;
          void showDesktopNotification({
            tag: botId ? `bot:${botId}` : item.sessionId ? `session:${item.sessionId}` : `inbox:${item.id}`,
            title:
              item.title ||
              (item.source === "goal"
                ? translate(locale, "notify.goalTitle")
                : translate(locale, "notify.timerTitle")),
            body: item.summary || translate(locale, "notify.chatDoneBody"),
            command: botId
              ? { kind: "bot", botId }
              : item.sessionId
                ? { kind: "chat", sessionId: item.sessionId }
                : { kind: "feature", view: "inbox" },
          });
        }
      });
    return;
  }

  if (ev.type === "goal_changed") {
    useSuperStore.getState().bumpGoalVersion();
    return;
  }

  if (ev.type === "jobs_changed") {
    useSuperStore.getState().bumpJobsVersion();
    return;
  }

  if (ev.type === "dispatch_progress" || ev.type === "dispatch_question") {
    useSuperStore.getState().scheduleRefreshState(client);
    return;
  }

  if (ev.type === "bot_session_reset") {
    const botId = ev.botId || (ev.sessionId ? sessionStore.botIdBySessionId[ev.sessionId] : undefined);
    if (botId) {
      const oldSid = sessionStore.sessionIdByBot[botId];
      if (oldSid) streamStore.clearRun(oldSid);
      botStore.clearBotPreview(botId);
      void botStore.refreshBots(client);
      void sessionStore.loadBotSession(client, botId, locale);
      void sessionStore.loadBotArchives(client, botId);
    }
    return;
  }

  if (ev.type === "super_host_changed") {
    const sup = useSuperStore.getState();
    void sup.refreshHost(client);
    void sup.refreshState(client);
    void sup.refreshTeam(client);
    void sup.refreshSuperModels(client);
    void sup.refreshSuperSettings(client).catch(() => void 0);
    void useSettingsStore.getState().refreshRelay(client);
    return;
  }

  if (ev.type === "super_state_changed") {
    useSuperStore.getState().scheduleRefreshState(client);
    return;
  }

  if (ev.type === "settings_changed") {
    void settingsStore.refreshSettingsData(client);
    if (ev.status === "reload" || ev.status === "settings") {
      const activeBotId = useSessionStore.getState().activeBotId;
      if (activeBotId) {
        if (ev.status === "reload") {
          void botStore.loadBotCommands(client, activeBotId);
        }
        const activeBot = botStore.bots.find((b) => b.id === activeBotId);
        const sessionState = useSessionStore.getState();
        const activeSessionId = sessionState.sessionIdByBot[activeBotId] ?? "";
        const isStreaming = Boolean(
          sessionState.busyByBot[activeBotId] ||
            (activeSessionId && streamStore.activeBySession[activeSessionId]?.streaming),
        );
        if (activeBot && !activeBot.isRemote && !isStreaming) {
          void sessionState.loadBotSession(client, activeBotId, locale);
        }
      }
      const superStore = useSuperStore.getState();
      void superStore.refreshSuperModels(client);
      void superStore.refreshState(client);
    }
    return;
  }

  if (ev.type === "groups_changed") {
    const groupStore = useGroupStore.getState();
    if (ev.payload) {
      try {
        const parsed = JSON.parse(ev.payload) as import("../api/types").ProjectGroupDto[];
        groupStore.applyGroupsChanged(parsed);
      } catch {
        void groupStore.refreshGroups(client);
      }
    } else {
      void groupStore.refreshGroups(client);
    }
    return;
  }

  if (ev.type === "group_preview_updated") {
    if (ev.payload) {
      try {
        const parsed = JSON.parse(ev.payload) as {
          groupId?: string;
          lastMessagePreview?: string | null;
          lastMessageAt?: number | null;
        };
        if (parsed.groupId) {
          useGroupStore
            .getState()
            .applyGroupPreviewUpdated(
              parsed.groupId,
              parsed.lastMessagePreview ?? null,
              parsed.lastMessageAt ?? null,
            );
        }
      } catch {
        // ignore malformed preview payload
      }
    }
    return;
  }

  if (ev.type === "group_message_added") {
    if (ev.payload) {
      try {
        const parsed = JSON.parse(ev.payload) as import("../api/types").GroupMessageDto;
        useGroupStore.getState().applyMessageAdded(parsed);
      } catch {
        if (ev.groupId) void useGroupStore.getState().loadMessages(client, ev.groupId);
      }
    } else if (ev.groupId) {
      void useGroupStore.getState().loadMessages(client, ev.groupId);
    }
    return;
  }

  if (ev.type === "group_reply_updated") {
    if (ev.payload) {
      try {
        const parsed = JSON.parse(ev.payload) as import("../api/types").GroupReplyDto;
        const prevMsg = (useGroupStore.getState().messagesByGroup[parsed.groupId] ?? []).find(
          (m) => m.id === parsed.messageId,
        );
        const prevReply = prevMsg?.replies.find((r) => r.botRef === parsed.botRef);
        useGroupStore.getState().applyReplyUpdated(parsed);

        const attempt = parsed.attempt ?? 1;
        if (parsed.pendingQuestion) {
          const qKey = `gq:${parsed.groupId}:${parsed.messageId}:${parsed.botRef}:${parsed.pendingQuestion.requestId}`;
          if (!notifiedGroupEvents.has(qKey)) {
            notifiedGroupEvents.add(qKey);
            void showDesktopNotification({
              tag: qKey,
              title: translate(locale, "notify.questionTitle", {
                title: resolveGroupNotifyLabel(parsed.groupId, parsed.botName),
              }),
              body: translate(locale, "notify.questionBody"),
              command: { kind: "group", groupId: parsed.groupId },
            });
          }
        } else if (
          (parsed.status === "done" || parsed.status === "error") &&
          prevReply &&
          prevReply.status !== parsed.status
        ) {
          const rKey = `gr:${parsed.groupId}:${parsed.messageId}:${parsed.botRef}:a${attempt}:${parsed.status}`;
          if (!notifiedGroupEvents.has(rKey)) {
            notifiedGroupEvents.add(rKey);
            if (notifiedGroupEvents.size > 400) {
              const first = notifiedGroupEvents.values().next().value;
              if (first) notifiedGroupEvents.delete(first);
            }
            const label = resolveGroupNotifyLabel(parsed.groupId, parsed.botName);
            void showDesktopNotification({
              tag: rKey,
              title: translate(
                locale,
                parsed.status === "done" ? "notify.chatDoneTitle" : "notify.chatFailedTitle",
                { title: label },
              ),
              body:
                parsed.status === "done"
                  ? parsed.text.trim().slice(0, 100) || translate(locale, "notify.chatDoneBody")
                  : parsed.error?.trim() || translate(locale, "notify.chatFailedBody"),
              command: { kind: "group", groupId: parsed.groupId },
            });
          }
        }
      } catch {
        if (ev.groupId) void useGroupStore.getState().loadMessages(client, ev.groupId);
      }
    }
    return;
  }

  if (ev.type === "group_reply_delta") {
    if (ev.groupId && ev.messageId && ev.botRef && ev.delta) {
      useGroupStore
        .getState()
        .applyReplyDelta(ev.groupId, ev.messageId, ev.botRef, ev.delta, ev.runId ?? null);
    }
    return;
  }

  if (ev.type === "group_attachment_progress") {
    if (ev.payload) {
      try {
        const parsed = JSON.parse(
          ev.payload,
        ) as import("../api/types").GroupAttachmentProgressEvent;
        useGroupStore.getState().applyAttachmentProgress(parsed);
      } catch {
        // ignore malformed attachment progress payload
      }
    }
    return;
  }

  if (ev.type === "bots_changed") {
    void botStore.refreshBots(client).then((freshBots) => {
      sessionStore.syncBots(freshBots, locale, client);
      const activeBotId = useSessionStore.getState().activeBotId;
      if (activeBotId) {
        void botStore.loadBotCommands(client, activeBotId);
      }
    });
    void useSuperStore.getState().refreshTeam(client);
    return;
  }

  if (ev.type.startsWith("super_")) {
    const baseType = ev.type.slice("super_".length);
    const runId = ev.runId || "super-live";
    if (baseType === "run_started") {
      streamStore.beginRun(SUPER_SESSION_ID, runId);
      useSuperStore.getState().scheduleRefreshState(client);
      return;
    }
    if (baseType === "activity_changed") {
      streamStore.setActivity(SUPER_SESSION_ID, runId, ev.activity ?? null);
      return;
    }
    if (baseType === "text_delta" && ev.text) {
      streamStore.enqueueTextDelta(SUPER_SESSION_ID, runId, ev.text);
      return;
    }
    if (baseType === "reasoning_delta" && ev.text) {
      streamStore.enqueueReasoningDelta(SUPER_SESSION_ID, runId, ev.text);
      return;
    }
    if ((baseType === "tool_call_started" || baseType === "tool_started") && ev.toolName) {
      streamStore.upsertToolStart(
        SUPER_SESSION_ID,
        runId,
        ev.callId || `tl-${Date.now()}`,
        ev.toolName,
        ev.arguments,
      );
      return;
    }
    if (baseType === "tool_finished" && ev.toolName) {
      streamStore.finishTool(
        SUPER_SESSION_ID,
        runId,
        ev.callId || "",
        ev.toolName,
        ev.output ?? "",
        Boolean(ev.isError),
        ev.durationMs ?? 0,
        ev.images ?? null,
      );
      return;
    }
    if (baseType === "custom_card" && (ev.payload || ev.text)) {
      streamStore.addCustomCard(
        SUPER_SESSION_ID,
        runId,
        ev.customType || "card",
        ev.payload || "{}",
        ev.text || "",
      );
      return;
    }
    if (baseType === "run_finished") {
      streamStore.finishRun(SUPER_SESSION_ID, runId, ev.status, ev.text);
      void showDesktopNotification({
        tag: "super",
        title: translate(locale, "notify.superDoneTitle"),
        body: translate(locale, "notify.chatDoneBody"),
        command: { kind: "super" },
      });
      void useSuperStore
        .getState()
        .refreshState(client)
        .finally(() => {
          streamStore.clearRun(SUPER_SESSION_ID, runId);
        });
      return;
    }
    if (baseType === "run_failed") {
      const errText = ev.text?.trim() || "Run failed";
      streamStore.failRun(SUPER_SESSION_ID, runId, errText);
      if (!isUserAbortedError(errText)) {
        void showDesktopNotification({
          tag: "super",
          title: translate(locale, "notify.superFailedTitle"),
          body: translate(locale, "notify.chatFailedBody"),
          command: { kind: "super" },
        });
      }
      void useSuperStore
        .getState()
        .refreshState(client)
        .finally(() => {
          streamStore.clearRun(SUPER_SESSION_ID, runId);
        });
      return;
    }
    if (baseType === "capabilities_changed") {
      useSuperStore.getState().scheduleRefreshState(client);
      return;
    }
    if (baseType === "usage_changed" && ev.usage) {
      useSuperStore.getState().patchUsage(ev.usage);
      return;
    }
    if (
      baseType === "queue_changed" ||
      baseType === "queue_dropped" ||
      baseType === "user_input_admitted" ||
      baseType === "turn_injected" ||
      baseType === "session_updated"
    ) {
      useSuperStore.getState().scheduleRefreshState(client);
    }
    return;
  }

  if (ev.type === "sync:capabilities_changed") {
    void botStore.refreshBots(client).then((bots) => {
      sessionStore.syncBots(bots, locale, client);
    });
    return;
  }

  if (ev.type === "sync:model_changed") {
    const targetBotId = ev.botId;
    if (targetBotId) {
      botStore.setRemoteModelSelection(targetBotId, ev.providerId, ev.modelId, ev.thinkingLevel);
      const validModel =
        ev.providerId &&
        ev.modelId &&
        ev.providerId.toLowerCase() !== "remote" &&
        ev.modelId.toLowerCase() !== "remote"
          ? `${ev.providerId}/${ev.modelId}`
          : undefined;
      useSessionStore.setState((s) => {
        const cur = s.transcriptByBot[targetBotId];
        if (!cur) return s;
        return {
          transcriptByBot: {
            ...s.transcriptByBot,
            [targetBotId]: {
              ...cur,
              model: validModel ?? cur.model,
              thinking: ev.thinkingLevel ? normalizeThinkingLevel(ev.thinkingLevel) : cur.thinking,
            },
          },
        };
      });
      if (targetBotId === useSessionStore.getState().activeBotId) {
        const sid = ev.sessionId ?? useSessionStore.getState().sessionIdByBot[targetBotId];
        void botStore.loadRemoteBotModels(client, targetBotId, sid || undefined);
      }
    }
    return;
  }

  if (ev.type === "devices_changed") {
    void botStore.refreshBots(client).then((bots) => {
      sessionStore.syncBots(bots, locale, client);
      const activeBotId = useSessionStore.getState().activeBotId;
      const activeBot = bots.find((b) => b.id === activeBotId);
      const activeSid = activeBotId ? useSessionStore.getState().sessionIdByBot[activeBotId] : undefined;
      if (
        activeBot?.isRemote &&
        activeBotId &&
        ev.status &&
        (ev.status.startsWith("sync:sessions_changed:") || ev.status.startsWith("sync:bot_activity:"))
      ) {
        const isStreaming = Boolean(activeSid && useStreamStore.getState().activeBySession[activeSid]);
        if (!isStreaming) {
          void sessionStore.loadBotSession(client, activeBotId, useSettingsStore.getState().locale);
        }
      }
    });
    const sup = useSuperStore.getState();
    void sup.refreshHost(client);
    void sup.refreshSuperModels(client);
    void sup.refreshTeam(client);
    void sup.refreshState(client);
    void useGroupStore.getState().refreshGroups(client);
    void settingsStore.refreshRelay(client);
    if (ev.status === "state:online") {
      const selectedGroupId = useGroupStore.getState().selectedGroupId;
      if (selectedGroupId) {
        void useGroupStore.getState().loadMessages(client, selectedGroupId);
      }
    }
    return;
  }

  const sid = ev.sessionId;
  if (!sid) return;

  const botId = ev.botId || useSessionStore.getState().botIdBySessionId[sid];
  const runId = ev.runId || "live";

  if (ev.type === "usage_changed" && ev.usage) {
    sessionStore.patchSessionUsage(sid, ev.usage);
    return;
  }

  if (ev.type === "notice") {
    return;
  }

  if (ev.type === "queue_changed") {
    sessionStore.setQueueForSession(sid, [
      ...(ev.steering ?? []).map((text) => ({ kind: "steer" as const, text })),
      ...(ev.followUp ?? []).map((text) => ({ kind: "follow_up" as const, text })),
    ]);
    return;
  }

  if (ev.type === "user_input_admitted") {
    if (ev.text) {
      sessionStore.admitOptimisticUserInput(sid, ev.text, locale);
    }
    if (botId) void sessionStore.loadBotSession(client, botId, locale);
    return;
  }

  if (ev.type === "queue_dropped" || ev.type === "turn_injected") {
    if (botId) void sessionStore.loadBotSession(client, botId, locale);
    return;
  }

  if (ev.type === "run_started") {
    streamStore.beginRun(sid, runId);
    if (botId) sessionStore.setBotBusy(botId, true);
    return;
  }

  if (ev.type === "activity_changed") {
    streamStore.setActivity(sid, runId, ev.activity ?? null);
    return;
  }

  if (ev.type === "text_delta" && ev.text) {
    streamStore.enqueueTextDelta(sid, runId, ev.text);
    return;
  }

  if (ev.type === "reasoning_delta" && ev.text) {
    streamStore.enqueueReasoningDelta(sid, runId, ev.text);
    return;
  }

  if ((ev.type === "tool_call_started" || ev.type === "tool_started") && ev.toolName) {
    streamStore.upsertToolStart(sid, runId, ev.callId || `tl-${Date.now()}`, ev.toolName, ev.arguments);
    return;
  }

  if (ev.type === "tool_finished" && ev.toolName) {
    streamStore.finishTool(
      sid,
      runId,
      ev.callId || "",
      ev.toolName,
      ev.output ?? "",
      Boolean(ev.isError),
      ev.durationMs ?? 0,
      ev.images ?? null,
    );
    return;
  }

  if (ev.type === "custom_card" && (ev.payload || ev.text)) {
    streamStore.addCustomCard(sid, runId, ev.customType || "card", ev.payload || "{}", ev.text || "");
    return;
  }

  if (ev.type === "run_finished") {
    streamStore.finishRun(sid, runId, ev.status, ev.text);
    if (botId) {
      sessionStore.setBotBusy(botId, false);
      if (botId !== sessionStore.activeBotId) {
        sessionStore.markBotUnread(botId);
      }
    }
    const title = resolveBotLabel(botId, locale);
    void showDesktopNotification({
      tag: botId ? `bot:${botId}` : `session:${sid}`,
      title: translate(locale, "notify.chatDoneTitle", { title }),
      body: translate(locale, "notify.chatDoneBody"),
      command: botId ? { kind: "bot", botId } : { kind: "chat", sessionId: sid },
    });
    if (botId) void sessionStore.loadBotSession(client, botId, locale, runId);
    return;
  }

  if (ev.type === "run_failed") {
    const errText = ev.text?.trim() || "";
    const curLive = streamStore.activeBySession[sid];
    const wasAborted =
      curLive?.status === "stopped" || isUserAbortedError(errText);
    if (wasAborted) {
      streamStore.finishRun(sid, runId, "stopped");
    } else {
      streamStore.failRun(sid, runId, errText || "Run failed");
      const title = resolveBotLabel(botId, locale);
      void showDesktopNotification({
        tag: botId ? `bot:${botId}` : `session:${sid}`,
        title: translate(locale, "notify.chatFailedTitle", { title }),
        body: translate(locale, "notify.chatFailedBody"),
        command: botId ? { kind: "bot", botId } : { kind: "chat", sessionId: sid },
      });
    }
    if (botId) {
      sessionStore.setBotBusy(botId, false);
      void sessionStore.loadBotSession(client, botId, locale);
    }
    return;
  }

  if (ev.type === "session_updated" || ev.type === "capabilities_changed") {
    if (botId) void sessionStore.loadBotSession(client, botId, locale);
  }
}

export interface ConnectionStoreState {
  status: ConnectionPhase;
  sseConnected: boolean;
  sseLost: boolean;
  error: string | null;
  client: HostClient | null;
  desktopEnv: DesktopEnv | null;

  bootstrap: () => Promise<void>;
  reconnect: () => Promise<void>;
  submitBrowserToken: (token: string) => Promise<void>;
  disconnect: () => void;
}

export const useConnectionStore = create<ConnectionStoreState>((set, get) => ({
  status: "connecting",
  sseConnected: false,
  sseLost: false,
  error: null,
  client: null,
  desktopEnv: null,

  bootstrap: async () => {
    const gen = ++connectGeneration;
    if (sseUnsubscribe) {
      sseUnsubscribe();
      sseUnsubscribe = null;
    }
    if (desktopHostStatusUnsub) {
      desktopHostStatusUnsub();
      desktopHostStatusUnsub = null;
    }
    if (desktopSystemResumedUnsub) {
      desktopSystemResumedUnsub();
      desktopSystemResumedUnsub = null;
    }
    useStreamStore.getState().resetAll();
    useSuperStore.getState().reset();
    useGroupStore.getState().reset();
    set({ status: "connecting", error: null, sseConnected: false, sseLost: false });

    const env = await getDesktopEnv().catch(() => null);
    if (gen !== connectGeneration) return;
    if (env) set({ desktopEnv: env });

    try {
      let client: HostClient;
      const useMockPreview =
        import.meta.env.DEV &&
        typeof window !== "undefined" &&
        (() => {
          const p = new URLSearchParams(window.location.search).get("mock");
          return p === "1" || p === "true";
        })();

      if (useMockPreview) {
        const { MockHostClient } = await import("../mock/mockHostClient");
        if (gen !== connectGeneration) return;
        client = new MockHostClient();
      } else {
        const conn = await discoverHostConnection();
        if (gen !== connectGeneration) return;
        if (!conn) {
          set({
            client: null,
            status: env?.isElectron ? "error" : "needs_token",
            error: null,
          });
          return;
        }
        client = new HostClient({ baseUrl: conn.baseUrl, token: conn.token });
      }
      await client.getHealth();
      if (gen !== connectGeneration) return;

      const settingsStore = useSettingsStore.getState();
      const botStore = useBotStore.getState();
      const sessionStore = useSessionStore.getState();

      await settingsStore.refreshSettingsData(client);
      if (gen !== connectGeneration) return;

      const bots = await botStore.refreshBots(client);
      if (gen !== connectGeneration) return;

      await sessionStore.hydrateBots(client, bots, useSettingsStore.getState().locale);
      if (gen !== connectGeneration) return;

      await Promise.all([
        sessionStore.refreshQuestions(client),
        useSuperStore.getState().refreshInbox(client),
        useGroupStore.getState().refreshGroups(client).catch(() => []),
      ]);
      if (gen !== connectGeneration) return;

      const seededSessions = useSessionStore.getState();
      seedNotificationBaselines({
        questionIds: seededSessions.pendingQuestions.map((q) => q.requestId),
        inboxIds: useSuperStore.getState().inbox.map((item) => item.id),
      });

      let hadSse = false;
      let sseDisconnectedAfterOpen = false;
      const attachSse = () => {
        if (sseUnsubscribe) {
          sseUnsubscribe();
          sseUnsubscribe = null;
        }
        sseUnsubscribe = client.subscribeEvents(
          (ev) => handleHostSseEvent(client, ev),
          (connected) => {
            if (gen !== connectGeneration) return;
            const shouldReconcile = connected && hadSse && sseDisconnectedAfterOpen;
            if (connected) {
              hadSse = true;
              sseDisconnectedAfterOpen = false;
            } else if (hadSse) {
              sseDisconnectedAfterOpen = true;
            }
            set({
              sseConnected: connected,
              sseLost: !connected && hadSse,
            });
            if (shouldReconcile) {
              reconcileAllBots(client);
            }
          },
        );
      };
      attachSse();

      desktopHostStatusUnsub = subscribeDesktopHostStatus((statusEvent) => {
        if (gen !== connectGeneration) return;
        if (statusEvent.status === "restarting") {
          set({ sseConnected: false, sseLost: true });
          return;
        }
        if (statusEvent.status === "restarted" && statusEvent.connection) {
          client.updateConnection({
            baseUrl: statusEvent.connection.baseUrl,
            token: statusEvent.connection.token,
          });
          set({ status: "live", error: null });
          attachSse();
          reconcileAllBots(client);
          return;
        }
        if (statusEvent.status === "crashed") {
          set({
            status: "error",
            sseConnected: false,
            sseLost: true,
            error: statusEvent.error ?? "Host service stopped",
          });
        }
      });

      desktopSystemResumedUnsub = subscribeDesktopSystemResumed(() => {
        if (gen !== connectGeneration) return;
        reconcileAllBots(client);
      });

      set({ client, status: "live", error: null });
    } catch (err) {
      if (gen !== connectGeneration) return;
      const msg = err instanceof Error ? err.message : "Failed to connect";
      if (!env?.isElectron && msg.includes("401")) {
        clearBrowserToken();
        set({ client: null, status: "needs_token", error: msg });
        return;
      }
      set({ client: null, status: "error", error: msg });
    }
  },

  reconnect: async () => {
    await reconnectHostNative().catch(() => null);
    await get().bootstrap();
  },

  submitBrowserToken: async (token) => {
    saveManualBrowserToken(token);
    await get().bootstrap();
  },

  disconnect: () => {
    connectGeneration++;
    if (sseUnsubscribe) {
      sseUnsubscribe();
      sseUnsubscribe = null;
    }
    if (desktopHostStatusUnsub) {
      desktopHostStatusUnsub();
      desktopHostStatusUnsub = null;
    }
    if (desktopSystemResumedUnsub) {
      desktopSystemResumedUnsub();
      desktopSystemResumedUnsub = null;
    }
    useStreamStore.getState().resetAll();
    useSuperStore.getState().reset();
    useGroupStore.getState().reset();
    notifiedGroupEvents.clear();
    resetNotificationBaselines();
  },
}));

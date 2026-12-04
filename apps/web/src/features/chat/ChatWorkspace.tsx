import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import {
  IconAlertCircle,
  IconArrowLeft,
  IconHistory,
  IconLayoutSidebarRight,
  IconLoader2,
  IconRefresh,
} from "@tabler/icons-react";
import {
  formatClockTime,
  mapHostMessageToTurn,
  normalizeThinkingLevel,
} from "../../api/mappers";
import type { HostBotDto, QuestionAnswerInput } from "../../api/types";
import { useI18n } from "../../i18n";
import { useBotStore } from "../../stores/botStore";
import { useConnectionStore } from "../../stores/connectionStore";
import { useSessionStore } from "../../stores/sessionStore";
import { useSettingsStore } from "../../stores/settingsStore";
import { useStreamStore } from "../../stores/streamStore";
import { useWorkbenchStore } from "../../stores/workbenchStore";
import {
  Button,
  ChatLoadingSkeleton,
  ConfirmDialog,
  IconButton,
  NoticeBar,
  Popover,
  StatusDot,
} from "../../ui";
import { BotAvatar, BrandIcon, PiMascot } from "../shared/BrandAssets";
import { Composer } from "./Composer";
import { ContextMeter } from "./ContextMeter";
import { GoalBar } from "./GoalBar";
import { JobsBar } from "./JobsBar";
import { MessageList } from "./MessageList";
import { UsageSheet } from "./UsageSheet";

type GreetingPair = {
  plain:
    | "chat.greetingMorning"
    | "chat.greetingAfternoon"
    | "chat.greetingEvening"
    | "chat.greetingNight"
    | "chat.greetingDefault";
  named:
    | "chat.greetingMorningNamed"
    | "chat.greetingAfternoonNamed"
    | "chat.greetingEveningNamed"
    | "chat.greetingNightNamed"
    | "chat.greetingDefaultNamed";
};

function resolveGreetingKeys(): GreetingPair {
  const hour = new Date().getHours();
  if (hour >= 5 && hour < 12) {
    return { plain: "chat.greetingMorning", named: "chat.greetingMorningNamed" };
  }
  if (hour >= 12 && hour < 17) {
    return { plain: "chat.greetingAfternoon", named: "chat.greetingAfternoonNamed" };
  }
  if (hour >= 17 && hour < 21) {
    return { plain: "chat.greetingEvening", named: "chat.greetingEveningNamed" };
  }
  if (hour >= 21 || hour < 4) {
    return { plain: "chat.greetingNight", named: "chat.greetingNightNamed" };
  }
  return { plain: "chat.greetingDefault", named: "chat.greetingDefaultNamed" };
}

export function ChatWorkspace({
  onOpenBotSettings,
  onOpenProvidersSettings,
  returnToGroup,
  onReturnToGroup,
}: {
  onOpenBotSettings: (bot: HostBotDto) => void;
  onOpenProvidersSettings: () => void;
  returnToGroup?: { id: string; name: string } | null;
  onReturnToGroup?: () => void;
}) {
  const { t } = useI18n();
  const client = useConnectionStore((s) => s.client);
  const desktopEnv = useConnectionStore((s) => s.desktopEnv);
  const isElectron = Boolean(desktopEnv?.isElectron);

  const bots = useBotStore((s) => s.bots);
  const commandsByBot = useBotStore((s) => s.commandsByBot);
  const remoteProvidersByBot = useBotStore((s) => s.remoteProvidersByBot);
  const loadBotCommands = useBotStore((s) => s.loadBotCommands);
  const loadRemoteBotModels = useBotStore((s) => s.loadRemoteBotModels);

  const activeBotId = useSessionStore((s) => s.activeBotId);
  const sessionIdByBot = useSessionStore((s) => s.sessionIdByBot);
  const botIdBySessionId = useSessionStore((s) => s.botIdBySessionId);
  const transcriptByBot = useSessionStore((s) => s.transcriptByBot);
  const busyByBot = useSessionStore((s) => s.busyByBot);
  const loadingBotIds = useSessionStore((s) => s.loadingBotIds);
  const botLoadErrors = useSessionStore((s) => s.botLoadErrors);
  const loadingEarlierByBot = useSessionStore((s) => s.loadingEarlierByBot);
  const loadEarlierErrorByBot = useSessionStore((s) => s.loadEarlierErrorByBot);
  const archivesByBot = useSessionStore((s) => s.archivesByBot);
  const archivedDetail = useSessionStore((s) => s.archivedDetail);
  const pendingQuestions = useSessionStore((s) => s.pendingQuestions);
  const slashStatusBySession = useSessionStore((s) => s.slashStatusBySession);

  const setQuotedText = useSessionStore((s) => s.setQuotedText);
  const selectBot = useSessionStore((s) => s.selectBot);
  const loadBotSession = useSessionStore((s) => s.loadBotSession);
  const loadEarlierMessages = useSessionStore((s) => s.loadEarlierMessages);
  const resetBotSession = useSessionStore((s) => s.resetBotSession);
  const rewindBot = useSessionStore((s) => s.rewindBot);
  const loadBotArchives = useSessionStore((s) => s.loadBotArchives);
  const openArchive = useSessionStore((s) => s.openArchive);
  const closeArchive = useSessionStore((s) => s.closeArchive);
  const sendMessage = useSessionStore((s) => s.sendMessage);
  const stopBot = useSessionStore((s) => s.stopBot);
  const retryBot = useSessionStore((s) => s.retryBot);
  const compactBot = useSessionStore((s) => s.compactBot);
  const updateBotModel = useSessionStore((s) => s.updateBotModel);
  const removeQueuedInput = useSessionStore((s) => s.removeQueuedInput);
  const promoteQueuedInput = useSessionStore((s) => s.promoteQueuedInput);
  const answerQuestion = useSessionStore((s) => s.answerQuestion);
  const dismissQuestion = useSessionStore((s) => s.dismissQuestion);
  const resumeInterruptedRun = useSessionStore((s) => s.resumeInterruptedRun);
  const dismissInterruptedRun = useSessionStore((s) => s.dismissInterruptedRun);
  const clearSlashStatus = useSessionStore((s) => s.clearSlashStatus);

  const activeBot = useMemo(
    () => bots.find((b) => b.id === activeBotId) ?? bots[0] ?? null,
    [activeBotId, bots],
  );
  const resolvedBotId = activeBot?.id ?? "";
  const activeSessionId = resolvedBotId ? sessionIdByBot[resolvedBotId] ?? "" : "";
  const transcript = resolvedBotId ? transcriptByBot[resolvedBotId] : undefined;
  const isBusy = Boolean(resolvedBotId && busyByBot[resolvedBotId]);
  const isLoadingSession = Boolean(resolvedBotId && loadingBotIds[resolvedBotId]);
  const sessionLoadError = resolvedBotId ? botLoadErrors[resolvedBotId] ?? "" : "";
  const loadingEarlier = Boolean(resolvedBotId && loadingEarlierByBot[resolvedBotId]);
  const earlierError = resolvedBotId ? loadEarlierErrorByBot[resolvedBotId] ?? "" : "";
  const slashStatus = resolvedBotId ? slashStatusBySession[resolvedBotId] ?? null : null;
  const botArchives = resolvedBotId ? archivesByBot[resolvedBotId] : undefined;

  const hasLiveRun = useStreamStore((s) =>
    Boolean(activeSessionId && s.activeBySession[activeSessionId]),
  );
  const isStreaming = useStreamStore((s) =>
    Boolean(activeSessionId && s.activeBySession[activeSessionId]?.streaming),
  );

  const dark = useSettingsStore((s) => s.dark);
  const locale = useSettingsStore((s) => s.locale);
  const hostSettings = useSettingsStore((s) => s.hostSettings);
  const providers = useSettingsStore((s) => s.providers);

  const workbenchOpen = useWorkbenchStore((s) => s.open);
  const toggleWorkbench = useWorkbenchStore((s) => s.toggleWorkbench);

  const [compacting, setCompacting] = useState(false);
  const [draggingFiles, setDraggingFiles] = useState(false);
  const [confirmReset, setConfirmReset] = useState(false);

  const dragDepthRef = useRef(0);
  const rewindingRef = useRef(false);
  const snapToBottomRef = useRef<(() => void) | null>(null);
  const attachFilesRef = useRef<((files: FileList | File[]) => void) | null>(null);

  useEffect(() => {
    dragDepthRef.current = 0;
    rewindingRef.current = false;
    setDraggingFiles(false);
  }, [resolvedBotId]);

  useEffect(() => {
    if (!client || !activeBot) return;
    if (!commandsByBot[activeBot.id]) {
      void loadBotCommands(client, activeBot.id);
    }
    if (activeBot.isRemote && activeBot.online) {
      void loadRemoteBotModels(client, activeBot.id, activeSessionId || undefined);
    }
  }, [
    activeBot,
    activeSessionId,
    client,
    commandsByBot,
    loadBotCommands,
    loadRemoteBotModels,
  ]);

  const effectiveProviders = useMemo(() => {
    if (activeBot?.isRemote) {
      return remoteProvidersByBot[activeBot.id] ?? [];
    }
    return providers;
  }, [activeBot, providers, remoteProvidersByBot]);

  const remoteModelStateByBot = useBotStore((s) => s.remoteModelStateByBot);
  const remoteModelState = activeBot?.isRemote ? remoteModelStateByBot[activeBot.id] : undefined;

  const hasConfiguredEffectiveProvider = useMemo(
    () => effectiveProviders.some((p) => p.configured),
    [effectiveProviders],
  );

  const currentModel = useMemo(() => {
    if (!hasConfiguredEffectiveProvider) return "";
    const sanitize = (candidate?: string | null): string | null => {
      const clean = candidate?.trim();
      if (!clean || !clean.includes("/")) return null;
      const pid = clean.split("/")[0];
      if (!pid || pid.toLowerCase() === "remote") return null;
      if (effectiveProviders.some((p) => p.id === pid && p.configured)) return clean;
      return null;
    };
    const fromTranscript = sanitize(transcript?.model);
    if (fromTranscript) return fromTranscript;
    if (activeBot?.isRemote && remoteModelState?.currentProviderId && remoteModelState?.currentModelId) {
      const fromRemoteState = sanitize(
        `${remoteModelState.currentProviderId}/${remoteModelState.currentModelId}`,
      );
      if (fromRemoteState) return fromRemoteState;
    }
    const fromDefault = sanitize(activeBot?.defaultModel);
    if (fromDefault) return fromDefault;
    if (hostSettings && !activeBot?.isRemote) {
      const fromHost = sanitize(`${hostSettings.defaultProvider}/${hostSettings.defaultModel}`);
      if (fromHost) return fromHost;
    }
    return "";
  }, [
    activeBot,
    effectiveProviders,
    hasConfiguredEffectiveProvider,
    hostSettings,
    remoteModelState,
    transcript?.model,
  ]);

  const currentThinking = normalizeThinkingLevel(
    transcript?.thinking ??
      (activeBot?.isRemote ? remoteModelState?.currentThinkingLevel : undefined) ??
      activeBot?.defaultThinkingLevel ??
      (activeBot?.isRemote ? "off" : hostSettings?.defaultThinkingLevel),
  );

  const activeQuestion = useMemo(() => {
    if (!activeSessionId) return null;
    return (
      pendingQuestions.find((q) => q.sessionId === activeSessionId) ??
      transcript?.pendingQuestion ??
      null
    );
  }, [activeSessionId, pendingQuestions, transcript?.pendingQuestion]);

  const foreignPendingQuestion = useMemo(
    () => pendingQuestions.find((q) => q.sessionId !== activeSessionId) ?? null,
    [activeSessionId, pendingQuestions],
  );
  const foreignPendingBotId = foreignPendingQuestion
    ? botIdBySessionId[foreignPendingQuestion.sessionId] ?? null
    : null;
  const foreignPendingBot = foreignPendingBotId
    ? bots.find((b) => b.id === foreignPendingBotId) ?? null
    : null;

  const greetingKeys = useMemo(() => resolveGreetingKeys(), [resolvedBotId]);

  const handleQuote = useCallback(
    (txt: string) => {
      if (resolvedBotId) setQuotedText(resolvedBotId, txt);
    },
    [resolvedBotId, setQuotedText],
  );

  const handleRetry = useCallback(() => {
    if (client && resolvedBotId) void retryBot(client, resolvedBotId);
  }, [client, resolvedBotId, retryBot]);

  const handleRequestRewind = useCallback(
    (turnIndex: number, rawText: string) => {
      if (!client || !resolvedBotId || rewindingRef.current) return;
      rewindingRef.current = true;
      void rewindBot(client, resolvedBotId, turnIndex, rawText, locale).finally(() => {
        rewindingRef.current = false;
      });
    },
    [client, locale, resolvedBotId, rewindBot],
  );

  const handleAnswerQuestion = useCallback(
    async (reqId: string, answers: QuestionAnswerInput[]) => {
      if (client) await answerQuestion(client, reqId, answers);
    },
    [answerQuestion, client],
  );

  const handleDismissQuestion = useCallback(
    async (reqId: string) => {
      if (client) await dismissQuestion(client, reqId);
    },
    [client, dismissQuestion],
  );

  const turns = useMemo(() => transcript?.turns ?? [], [transcript?.turns]);

  const viewingArchive = Boolean(
    archivedDetail && activeBot && archivedDetail.botId === activeBot.id,
  );
  const archivedTurns = useMemo(() => {
    if (!viewingArchive || !archivedDetail) return [];
    return archivedDetail.messages.map((m) => mapHostMessageToTurn(m, locale));
  }, [archivedDetail, locale, viewingArchive]);

  if (!activeBot) {
    return null;
  }

  const remoteOffline = Boolean(activeBot.isRemote && !activeBot.online);
  const ctxPct = transcript?.contextPercent ?? 0;
  const usage = transcript?.usage;
  const userNickname = hostSettings?.userNickname?.trim() || "";
  const isHeroEmpty =
    !viewingArchive &&
    !(isLoadingSession && !transcript) &&
    !sessionLoadError &&
    turns.length === 0 &&
    !hasLiveRun &&
    !activeQuestion;

  const slashStatusBar = slashStatus ? (
    <div className="my-2 w-full">
      <div
        className="flex items-center justify-between gap-2 rounded-[12px] px-3.5 py-2 text-[12.5px]"
        style={{
          background: "var(--pi-paper)",
          border: `0.5px solid ${slashStatus.phase === "error" ? "var(--pi-danger)" : "var(--pi-hairline)"}`,
          color: slashStatus.phase === "error" ? "var(--pi-danger)" : "var(--pi-ink-secondary)",
        }}
      >
        <div className="flex min-w-0 items-center gap-2">
          {slashStatus.phase === "running" ? (
            <IconLoader2
              size={14}
              className="shrink-0 animate-spin"
              style={{ color: "var(--pi-accent)" }}
            />
          ) : slashStatus.phase === "error" ? (
            <IconAlertCircle size={14} className="shrink-0" style={{ color: "var(--pi-danger)" }} />
          ) : (
            <BrandIcon
              name="status/confirm"
              size={14}
              className="shrink-0"
              style={{ color: "var(--pi-success)" }}
            />
          )}
          <span className="truncate">{slashStatus.message}</span>
        </div>
        <div className="flex shrink-0 items-center gap-1">
          {slashStatus.phase === "error" && slashStatus.retryText && client && (
            <Button
              variant="ghost"
              size="sm"
              onClick={() => {
                void sendMessage(client, {
                  botId: activeBot.id,
                  locale,
                  sendWhileRunning: hostSettings?.sendWhileRunning === "queue" ? "queue" : "steer",
                  overrideText: slashStatus.retryText,
                });
              }}
            >
              {t("chat.retry")}
            </Button>
          )}
          {slashStatus.phase !== "running" && (
            <button
              type="button"
              onClick={() => clearSlashStatus(activeBot.id)}
              aria-label={t("common.close")}
              className="flex h-5 w-5 items-center justify-center rounded-full hover:bg-[var(--pi-hover)]"
            >
              <BrandIcon name="navigation/close" size={12} />
            </button>
          )}
        </div>
      </div>
    </div>
  ) : null;

  const composerElement = (variant: "hero" | "docked") => (
    <Composer
      dark={dark}
      variant={variant}
      sessionId={activeBot.id}
      queuedInputs={transcript?.queuedInputs ?? []}
      providers={effectiveProviders}
      slashCommands={commandsByBot[activeBot.id] ?? []}
      currentModel={currentModel}
      currentThinking={currentThinking}
      modelsLoading={remoteModelState?.loading}
      modelsError={remoteModelState?.error}
      onRetryLoadModels={
        activeBot.isRemote && client
          ? () => void loadRemoteBotModels(client, activeBot.id, activeSessionId || undefined)
          : undefined
      }
      isRemote={Boolean(activeBot.isRemote)}
      remoteOffline={remoteOffline}
      isBusy={isBusy}
      isStreamingOverride={isBusy || isStreaming}
      sendKey={hostSettings?.sendKey === "mod_enter" ? "mod_enter" : "enter"}
      sendWhileRunning="steer"
      onModelChange={async (model, thinking) => {
        if (client) await updateBotModel(client, activeBot.id, model, thinking, locale);
      }}
      onOpenProvidersSettings={onOpenProvidersSettings}
      onSend={(overrideText, atts) => {
        if (!client) return false;
        return sendMessage(client, {
          botId: activeBot.id,
          locale,
          sendWhileRunning: "steer",
          overrideText,
          attachments: atts,
        });
      }}
      onSendFollowUp={(overrideText, atts) => {
        if (!client) return false;
        return sendMessage(client, {
          botId: activeBot.id,
          locale,
          sendWhileRunning: "queue",
          overrideText,
          attachments: atts,
        });
      }}
      onStop={() => {
        if (client) void stopBot(client, activeBot.id);
      }}
      onRemoveQueued={
        client ? (kind, text) => removeQueuedInput(client, activeBot.id, kind, text) : undefined
      }
      onPromoteQueued={
        client ? (text) => promoteQueuedInput(client, activeBot.id, text) : undefined
      }
      onSnapToBottom={() => snapToBottomRef.current?.()}
      attachFilesRef={attachFilesRef}
    />
  );

  return (
    <div
      className="relative flex min-h-0 min-w-0 flex-1 flex-col"
      onDragEnter={(e) => {
        if (remoteOffline || viewingArchive || !Array.from(e.dataTransfer.types).includes("Files")) {
          return;
        }
        e.preventDefault();
        dragDepthRef.current += 1;
        setDraggingFiles(true);
      }}
      onDragOver={(e) => {
        if (remoteOffline || viewingArchive || !Array.from(e.dataTransfer.types).includes("Files")) {
          return;
        }
        e.preventDefault();
        e.dataTransfer.dropEffect = "copy";
      }}
      onDragLeave={(e) => {
        if (!draggingFiles) return;
        e.preventDefault();
        dragDepthRef.current = Math.max(0, dragDepthRef.current - 1);
        if (dragDepthRef.current === 0) {
          setDraggingFiles(false);
        }
      }}
      onDrop={(e) => {
        dragDepthRef.current = 0;
        setDraggingFiles(false);
        if (remoteOffline || viewingArchive) return;
        const files = e.dataTransfer.files;
        if (files && files.length > 0) {
          e.preventDefault();
          attachFilesRef.current?.(files);
        }
      }}
    >
      <header
        data-ui-id="ChatWorkspace > Header"
        className="pi-workspace-header flex h-[46px] shrink-0 items-center justify-between gap-2 px-5"
      >
        <div className="flex min-w-0 flex-1 items-center gap-2 overflow-hidden">
          {returnToGroup && onReturnToGroup && (
            <button
              type="button"
              onClick={onReturnToGroup}
              className="flex h-[26px] shrink-0 items-center gap-1 rounded-[6px] px-2 text-[12px] font-medium whitespace-nowrap transition-colors hover:bg-[var(--pi-hover)]"
              style={{
                color: "var(--pi-accent)",
                background: "var(--pi-accent-soft)",
              }}
            >
              <BrandIcon name="navigation/back" size={13} />
              <span className="max-w-[120px] truncate">{returnToGroup.name}</span>
            </button>
          )}
          <button
            type="button"
            onClick={() => onOpenBotSettings(activeBot)}
            title={t("nav.botSettings")}
            className="flex min-h-[26px] min-w-0 items-center gap-1.5 rounded-[6px] px-1.5 py-0.5 whitespace-nowrap transition-colors hover:bg-[var(--pi-hover)]"
          >
            <BotAvatar
              avatar={activeBot.avatar}
              name={activeBot.name}
              isHome={activeBot.isHome}
              isRemote={activeBot.isRemote}
              dark={dark}
              size={18}
            />
            <span
              className="max-w-[160px] truncate text-[13px] font-semibold"
              style={{ color: "var(--pi-ink)" }}
            >
              {activeBot.name}
            </span>
          </button>

          {(activeBot.deviceName || (!activeBot.isRemote && hostSettings?.deviceName)) && (
            <span
              className="hidden items-center gap-1.5 text-[11.5px] whitespace-nowrap sm:inline-flex"
              style={{ color: "var(--pi-ink-tertiary)" }}
            >
              <StatusDot tone={activeBot.isRemote && !activeBot.online ? "neutral" : "success"} />
              <span>{activeBot.deviceName || hostSettings?.deviceName}</span>
            </span>
          )}
        </div>

        <div className="flex shrink-0 items-center gap-1 whitespace-nowrap">
          <Popover
            align="end"
            className="w-[300px] p-2.5"
            trigger={
              <IconButton
                size="sm"
                label={t("bot.archivesTitle")}
                onClick={() => {
                  if (client) void loadBotArchives(client, activeBot.id);
                }}
              >
                <IconHistory size={15.5} stroke={1.65} />
              </IconButton>
            }
          >
            <div className="space-y-1.5">
              <div
                className="flex items-center justify-between px-1.5 py-0.5 text-[11.5px] font-semibold"
                style={{ color: "var(--pi-ink-secondary)" }}
              >
                <span>{t("bot.archivesTitle")}</span>
                {client && (
                  <button
                    type="button"
                    onClick={() => void loadBotArchives(client, activeBot.id)}
                    className="text-[11px] font-medium hover:underline"
                    style={{ color: "var(--pi-accent)" }}
                  >
                    {t("conn.retry")}
                  </button>
                )}
              </div>
              {!botArchives || botArchives.length === 0 ? (
                <div
                  className="px-2 py-4 text-center text-[12px]"
                  style={{ color: "var(--pi-ink-tertiary)" }}
                >
                  {t("bot.archivesEmpty")}
                </div>
              ) : (
                <div className="max-h-[280px] space-y-1 overflow-y-auto">
                  {botArchives.map((item) => {
                    const selectedArchive =
                      viewingArchive && archivedDetail?.archiveId === item.archiveId;
                    return (
                      <button
                        key={item.archiveId}
                        type="button"
                        onClick={() => {
                          if (client) void openArchive(client, activeBot.id, item.archiveId);
                        }}
                        className="w-full rounded-[8px] px-2.5 py-2 text-left transition-colors hover:bg-[var(--pi-hover)]"
                        style={{
                          background: selectedArchive ? "var(--pi-wash)" : "transparent",
                        }}
                      >
                        <div className="flex items-center justify-between gap-2 text-[11px]">
                          <span style={{ color: "var(--pi-ink-tertiary)" }}>
                            {formatClockTime(item.archivedAt, locale)}
                          </span>
                          <span
                            className="tabular-nums"
                            style={{ color: "var(--pi-ink-tertiary)" }}
                          >
                            {t("bot.archiveMessageCount", { count: item.messageCount })}
                          </span>
                        </div>
                        <div
                          className="mt-0.5 truncate text-[12.5px]"
                          style={{ color: "var(--pi-ink)" }}
                        >
                          {item.preview || t("nav.untitledChat")}
                        </div>
                      </button>
                    );
                  })}
                </div>
              )}
            </div>
          </Popover>

          <IconButton
            size="sm"
            label={t("bot.resetSession")}
            disabled={remoteOffline || !client}
            onClick={() => setConfirmReset(true)}
          >
            <IconRefresh size={15} stroke={1.7} />
          </IconButton>

          {activeSessionId && (
            <Popover
              align="end"
              className="w-[272px] p-3.5"
              trigger={<ContextMeter percent={ctxPct} usage={usage} />}
            >
              <UsageSheet
                percent={ctxPct}
                usage={usage}
                compacting={compacting}
                busy={isStreaming || isBusy || !client}
                onCompact={() => {
                  if (!client) return;
                  setCompacting(true);
                  void compactBot(client, activeBot.id, locale).finally(() =>
                    setCompacting(false),
                  );
                }}
              />
            </Popover>
          )}

          <IconButton
            size="sm"
            label={t("nav.botSettings")}
            onClick={() => onOpenBotSettings(activeBot)}
          >
            <BrandIcon name="system/settings" size={15} />
          </IconButton>

          {!isElectron && (
            <IconButton
              size="sm"
              label={t("chat.workbenchToggle")}
              active={workbenchOpen}
              onClick={toggleWorkbench}
            >
              <IconLayoutSidebarRight size={16} stroke={1.65} />
            </IconButton>
          )}
        </div>
      </header>

      {remoteOffline && (
        <div className="px-4 pt-2">
          <NoticeBar
            tone="warning"
            message={t("chat.remoteOffline", { device: activeBot.deviceName || activeBot.name })}
          />
        </div>
      )}

      {foreignPendingBot && (
        <div className="px-4 pt-2">
          <NoticeBar
            tone="warning"
            message={t("chat.foreignQuestionBanner", { title: foreignPendingBot.name })}
            action={
              <Button
                variant="secondary"
                size="sm"
                onClick={() => {
                  if (client) void selectBot(client, foreignPendingBot.id, locale);
                }}
              >
                {t("chat.foreignQuestionJump")}
              </Button>
            }
          />
        </div>
      )}

      {viewingArchive && archivedDetail ? (
        <>
          <div className="px-4 pt-2">
            <NoticeBar
              tone="info"
              message={t("bot.archiveReadOnlyBanner")}
              action={
                <Button variant="secondary" size="sm" onClick={closeArchive}>
                  <IconArrowLeft size={13} stroke={1.8} />
                  <span>{t("bot.archiveBackToLive")}</span>
                </Button>
              }
            />
          </div>
          <MessageList
            sessionId={`archive:${archivedDetail.archiveId}`}
            turns={archivedTurns}
            pendingQuestion={null}
            compactProcess={hostSettings?.processDetail === "compact"}
            dark={dark}
            canRetry={false}
            canRewind={false}
            assistantAvatar={{
              name: activeBot.name,
              avatar: activeBot.avatar,
              isHome: activeBot.isHome,
              isRemote: activeBot.isRemote,
            }}
            onQuote={handleQuote}
            onRetry={() => {}}
            onAnswerQuestion={handleAnswerQuestion}
            onDismissQuestion={handleDismissQuestion}
          />
        </>
      ) : isHeroEmpty ? (
        <div
          data-ui-id="ChatWorkspace > Hero"
          className="pi-hero-shell flex min-h-0 flex-1 flex-col items-center justify-center px-6 pb-10"
        >
          <div className="flex w-full max-w-[680px] flex-col items-center">
            <PiMascot mood="wave" size={44} dark={dark} className="mb-3.5 opacity-90" />

            <h1 className="pi-hero-title mb-5 text-center" style={{ color: "var(--pi-ink)" }}>
              {userNickname
                ? t(greetingKeys.named, { name: userNickname })
                : t(greetingKeys.plain)}
            </h1>
            {slashStatusBar}
            {composerElement("hero")}
          </div>
        </div>
      ) : !transcript && sessionLoadError ? (
        <>
          <div className="flex min-h-0 flex-1 flex-col items-center justify-center px-6">
            <div className="w-full max-w-[480px]">
              <NoticeBar
                tone="danger"
                message={t("chat.sessionLoadFailed", { error: sessionLoadError })}
                action={
                  client ? (
                    <Button
                      variant="primary"
                      size="sm"
                      onClick={() => void loadBotSession(client, activeBot.id, locale)}
                    >
                      {t("chat.retry")}
                    </Button>
                  ) : undefined
                }
              />
            </div>
          </div>
          {composerElement("docked")}
        </>
      ) : !transcript && isLoadingSession ? (
        <div className="min-h-0 flex-1 overflow-y-auto">
          <ChatLoadingSkeleton />
        </div>
      ) : (
        <>
          <MessageList
            sessionId={activeSessionId || activeBot.id}
            turns={turns}
            queuedInputs={transcript?.queuedInputs ?? []}
            pendingQuestion={activeQuestion}
            interruptedRun={transcript?.interruptedRun ?? null}
            compactProcess={hostSettings?.processDetail === "compact"}
            dark={dark}
            canRetry={!remoteOffline}
            assistantAvatar={{
              name: activeBot.name,
              avatar: activeBot.avatar,
              isHome: activeBot.isHome,
              isRemote: activeBot.isRemote,
            }}
            canRewind={
              Boolean(activeSessionId) &&
              (!activeBot.isRemote ||
                (Boolean(activeBot.online) && Boolean(activeBot.capabilities?.includes("bot-manage"))))
            }
            hasMoreEarlier={Boolean(transcript?.hasMore)}
            earlierCount={
              transcript?.nextBefore ??
              Math.max(0, (transcript?.totalMessages ?? turns.length) - turns.length)
            }
            loadingEarlier={loadingEarlier}
            earlierError={earlierError || null}
            userTurnOffset={transcript?.userTurnOffset ?? 0}
            onLoadEarlier={
              client
                ? () => {
                    void loadEarlierMessages(client, activeBot.id, locale);
                  }
                : undefined
            }
            onQuote={handleQuote}
            onRetry={handleRetry}
            onRewindTurn={handleRequestRewind}
            onAnswerQuestion={handleAnswerQuestion}
            onDismissQuestion={handleDismissQuestion}
            onResumeInterrupted={
              client ? () => resumeInterruptedRun(client, activeBot.id, locale) : undefined
            }
            onDismissInterrupted={
              client ? () => dismissInterruptedRun(client, activeBot.id) : undefined
            }
            onWithdrawQueued={
              client ? (kind, text) => removeQueuedInput(client, activeBot.id, kind, text) : undefined
            }
            onPromoteQueued={
              client ? (text) => promoteQueuedInput(client, activeBot.id, text) : undefined
            }
            footerSlot={slashStatusBar}
            scrollRefOut={snapToBottomRef}
          />
          {activeSessionId && (
            <div className="shrink-0 px-4">
              <GoalBar sessionId={activeSessionId} />
              <JobsBar sessionId={activeSessionId} />
            </div>
          )}
          {composerElement("docked")}
        </>
      )}

      {draggingFiles && !remoteOffline && !viewingArchive && (
        <div
          className="pointer-events-none absolute inset-3 z-40 flex items-center justify-center rounded-[18px] border-2 border-dashed"
          style={{
            borderColor: "var(--pi-accent)",
            background: "var(--pi-accent-soft)",
            color: "var(--pi-accent)",
          }}
        >
          <span className="text-[14px] font-medium">{t("chat.dropFiles")}</span>
        </div>
      )}

      <ConfirmDialog
        open={confirmReset}
        onOpenChange={setConfirmReset}
        title={t("bot.resetSessionTitle")}
        description={t("bot.resetSessionDesc", { name: activeBot.name })}
        confirmLabel={t("bot.resetSessionConfirm")}
        cancelLabel={t("common.cancel")}
        onConfirm={() => {
          if (!client) return;
          setConfirmReset(false);
          void resetBotSession(client, activeBot.id, locale);
        }}
      />
    </div>
  );
}

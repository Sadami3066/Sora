import { useEffect, useMemo, useState } from "react";
import { IconArrowDown, IconArrowLeft, IconLayoutSidebarRight } from "@tabler/icons-react";
import { formatWorkerStatus } from "../../api/formatters";
import {
  computeContextPercent,
  mapHostMessageToTurn,
  normalizeThinkingLevel,
} from "../../api/mappers";
import type { ComposerAttachment, HostWorkerDetailDto } from "../../api/types";
import { useI18n } from "../../i18n";
import { useBotStore } from "../../stores/botStore";
import { useConnectionStore } from "../../stores/connectionStore";
import { useSettingsStore } from "../../stores/settingsStore";
import { useSuperStore } from "../../stores/superStore";
import { useWorkbenchStore } from "../../stores/workbenchStore";
import { ConfirmDialog, IconButton, NoticeBar, Popover, StatusDot } from "../../ui";
import { AskQuestionCard } from "../chat/AskQuestionCard";
import { Composer } from "../chat/Composer";
import { ContextMeter } from "../chat/ContextMeter";
import { useChatScroll } from "../chat/scrollPolicy";
import { TurnItem } from "../chat/TurnItem";
import { UsageSheet } from "../chat/UsageSheet";
import { BotAvatar, BrandIcon, PiActivityIcon } from "../shared/BrandAssets";

export function WorkerWorkspace({
  onOpenProvidersSettings,
}: {
  onOpenProvidersSettings: () => void;
}) {
  const { t } = useI18n();
  const client = useConnectionStore((s) => s.client);
  const isElectron = useConnectionStore((s) => Boolean(s.desktopEnv?.isElectron));
  const dark = useSettingsStore((s) => s.dark);
  const locale = useSettingsStore((s) => s.locale);
  const hostSettings = useSettingsStore((s) => s.hostSettings);
  const providers = useSettingsStore((s) => s.providers);
  const bots = useBotStore((s) => s.bots);

  const selectedWorkerId = useSuperStore((s) => s.selectedWorkerId);
  const superModels = useSuperStore((s) => s.superModels);
  const superTeam = useSuperStore((s) => s.team);
  const setSelectedWorkerId = useSuperStore((s) => s.setSelectedWorkerId);
  const refreshSuperModels = useSuperStore((s) => s.refreshSuperModels);
  const stopWorker = useSuperStore((s) => s.stopWorker);
  const deleteWorker = useSuperStore((s) => s.deleteWorker);

  const workbenchOpen = useWorkbenchStore((s) => s.open);
  const toggleWorkbench = useWorkbenchStore((s) => s.toggleWorkbench);

  const [detail, setDetail] = useState<HostWorkerDetailDto | null>(null);
  const [prompt, setPrompt] = useState("");
  const [compacting, setCompacting] = useState(false);
  const [confirmDelete, setConfirmDelete] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (client && superModels.length === 0) {
      void refreshSuperModels(client);
    }
  }, [client, refreshSuperModels, superModels.length]);

  useEffect(() => {
    if (!client || !selectedWorkerId) {
      setDetail(null);
      setError(null);
      return undefined;
    }
    setDetail(null);
    setError(null);
    void client
      .getSuperWorker(selectedWorkerId)
      .then(setDetail)
      .catch((err) => setError(err instanceof Error ? err.message : "Failed to load worker"));

    const unsubscribe = client.streamSuperWorker(selectedWorkerId, {
      onSnapshot: (snap) => {
        setDetail(snap);
        setError(null);
      },
      onDeleted: () => {
        setSelectedWorkerId(null);
      },
      onError: (err) => {
        setError(err.message);
      },
    });
    return () => {
      unsubscribe();
    };
  }, [client, selectedWorkerId, setSelectedWorkerId]);

  const turns = useMemo(() => {
    if (!detail) return [];
    return detail.messages.map((m) => mapHostMessageToTurn(m, locale));
  }, [detail, locale]);

  const lastAssistantIdx = useMemo(() => {
    for (let i = turns.length - 1; i >= 0; i--) {
      if (turns[i].role === "assistant") return i;
    }
    return -1;
  }, [turns]);

  const worker = detail?.worker;

  const { matchedBot, teamMatch, resolvedAvatar } = useMemo(() => {
    if (!worker) {
      return {
        matchedBot: undefined,
        teamMatch: undefined,
        resolvedAvatar: null as string | null,
      };
    }
    const bot = worker.isRemote
      ? (worker.deviceId
          ? bots.find((b) => b.id === `remote:${worker.deviceId}:${worker.botId}`)
          : undefined) ??
        bots.find(
          (b) => b.remoteBotId === worker.botId && (!worker.deviceId || b.deviceId === worker.deviceId),
        )
      : bots.find((b) => !b.isRemote && b.id === worker.botId) ??
        bots.find((b) => b.id === worker.botId);
    const tm = worker.isRemote
      ? superTeam.find(
          (m) =>
            (worker.deviceId ? m.deviceId === worker.deviceId : m.isRemote) &&
            (m.botId === worker.botId || m.name === worker.botName),
        )
      : superTeam.find((m) => !m.isRemote && m.botId === worker.botId) ??
        superTeam.find((m) => m.botId === worker.botId);
    return {
      matchedBot: bot,
      teamMatch: tm,
      resolvedAvatar: bot?.avatar ?? tm?.avatar ?? null,
    };
  }, [bots, superTeam, worker]);

  const hostStatus = useSuperStore((s) => s.state?.hostStatus ?? s.hostInfo?.status ?? null);
  const hostReadOnly =
    hostStatus?.mode === "remote_offline" || hostStatus?.mode === "handover_switching";
  const workerReconnecting = Boolean(worker?.linkOffline);
  const workerOnline = !worker?.isRemote || (!workerReconnecting && (teamMatch?.online ?? matchedBot?.online ?? false));
  const workerControlsDisabled = hostReadOnly || !workerOnline;
  const effectiveProviders = superModels.length > 0 ? superModels : providers;

  const hasConfiguredWorkerProvider = useMemo(
    () => effectiveProviders.some((p) => p.configured),
    [effectiveProviders],
  );
  const currentModel = useMemo(() => {
    if (!detail?.providerId || !detail?.modelId) return "";
    if (worker?.isRemote) return `${detail.providerId}/${detail.modelId}`;
    if (!hasConfiguredWorkerProvider) return "";
    const configured = effectiveProviders.some(
      (p) => p.id === detail.providerId && p.configured,
    );
    return configured ? `${detail.providerId}/${detail.modelId}` : "";
  }, [detail?.modelId, detail?.providerId, effectiveProviders, hasConfiguredWorkerProvider, worker?.isRemote]);
  const currentThinking = normalizeThinkingLevel(detail?.thinkingLevel);
  const compactProcess = hostSettings?.processDetail === "compact";
  const usage = detail?.usage ?? null;
  const ctxPct = computeContextPercent(usage);
  const workerArtifactSessionId = selectedWorkerId ? `worker:${selectedWorkerId}` : "";
  const isRunning = Boolean(
    detail?.streaming || worker?.status === "running" || worker?.status === "working",
  );

  const { scrollRef, contentRef, showJumpToBottom, snapToBottom } = useChatScroll(
    selectedWorkerId || "",
    `${turns.length}:${detail?.worker.pendingQuestion?.requestId ?? ""}:${detail?.messages[detail.messages.length - 1]?.text.length ?? 0}`,
    { isStreaming: Boolean(detail?.streaming) },
  );

  const handleSend = async (
    overrideText?: string,
    attachments?: ComposerAttachment[],
  ): Promise<boolean> => {
    const text = (overrideText ?? prompt).trim();
    const images = (attachments ?? [])
      .filter((a) => a.isInlineImage && Boolean(a.dataBase64))
      .map((a) => ({ data: a.dataBase64!, mimeType: a.mimeType, name: a.name }));
    if (!client || !selectedWorkerId || (!text && images.length === 0) || workerControlsDisabled) {
      return false;
    }
    setError(null);
    if (text === "/compact") {
      if (!overrideText) setPrompt("");
      setCompacting(true);
      try {
        await client.compactSuperWorker(selectedWorkerId);
        return true;
      } catch (err) {
        setError(err instanceof Error ? err.message : "Failed to compact");
        return false;
      } finally {
        setCompacting(false);
      }
    }
    try {
      await client.sendSuperWorkerPrompt(selectedWorkerId, {
        text,
        ...(images.length > 0 ? { images } : {}),
      });
      if (!overrideText) setPrompt("");
      snapToBottom();
      return true;
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to send message");
      return false;
    }
  };

  const handleStop = () => {
    if (!client || !selectedWorkerId) return;
    setError(null);
    void stopWorker(client, selectedWorkerId).catch((err) =>
      setError(err instanceof Error ? err.message : "Failed to stop worker"),
    );
  };

  return (
    <div className="relative flex min-h-0 min-w-0 flex-1 flex-col">
      <header
        className="pi-workspace-header flex h-[46px] shrink-0 items-center justify-between gap-2 px-5"
      >
        <div className="flex min-w-0 flex-1 items-center gap-2 overflow-hidden whitespace-nowrap">
          <IconButton
            size="sm"
            label={t("common.back")}
            onClick={() => setSelectedWorkerId(null)}
          >
            <IconArrowLeft size={15.5} stroke={1.75} />
          </IconButton>

          {worker ? (
            <>
              <BotAvatar
                avatar={resolvedAvatar}
                name={worker.botName}
                isHome={matchedBot?.isHome}
                isRemote={worker.isRemote}
                dark={dark}
                size={20}
              />
              <span
                className="max-w-[260px] truncate text-[13.5px] font-semibold"
                style={{ color: "var(--pi-ink)" }}
              >
                {worker.title || worker.botName}
              </span>
              {worker.title && worker.title !== worker.botName && (
                <span
                  className="hidden max-w-[140px] truncate text-[12px] sm:inline"
                  style={{ color: "var(--pi-ink-tertiary)" }}
                >
                  · {worker.botName}
                </span>
              )}
              <span
                className="inline-flex items-center gap-1.5 text-[11.5px] font-medium"
                style={{
                  color:
                    workerReconnecting || !workerOnline
                      ? "var(--pi-warning)"
                      : worker.status === "failed"
                        ? "var(--pi-danger)"
                        : worker.status === "running" || worker.status === "working"
                          ? "var(--pi-accent)"
                          : "var(--pi-ink-tertiary)",
                }}
              >
                <StatusDot
                  tone={
                    workerReconnecting || !workerOnline
                      ? "warning"
                      : worker.status === "failed"
                        ? "danger"
                        : worker.status === "running" || worker.status === "working"
                          ? "accent"
                          : "neutral"
                  }
                />
                <span>
                  {workerReconnecting || (!workerOnline && (worker.status === "running" || worker.status === "working" || worker.status === "queued" || worker.status === "waiting_input"))
                    ? t("enum.worker.reconnecting")
                    : !workerOnline
                      ? t("nav.offline")
                      : formatWorkerStatus(worker.status, t)}
                </span>
              </span>
              {worker.isRemote && worker.deviceName && (
                <span className="text-[11.5px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                  · {worker.deviceName}
                </span>
              )}
            </>
          ) : (
            <span className="text-[13.5px] font-semibold" style={{ color: "var(--pi-ink)" }}>
              {t("super.workerDetailTitle")}
            </span>
          )}
        </div>

        <div className="flex shrink-0 items-center gap-1 whitespace-nowrap">
          <Popover
            align="end"
            className="w-[272px] p-3.5"
            trigger={<ContextMeter percent={ctxPct} usage={usage} />}
          >
            <UsageSheet
              percent={ctxPct}
              usage={usage}
              compacting={compacting}
              busy={Boolean(detail?.streaming) || !client || workerControlsDisabled}
              onCompact={() => {
                if (!client || !selectedWorkerId || workerControlsDisabled) return;
                setCompacting(true);
                setError(null);
                void client
                  .compactSuperWorker(selectedWorkerId)
                  .catch((err) =>
                    setError(err instanceof Error ? err.message : "Failed to compact"),
                  )
                  .finally(() => setCompacting(false));
              }}
            />
          </Popover>

          <IconButton
            size="sm"
            label={t("super.drawerWorkerDelete")}
            disabled={hostReadOnly}
            onClick={() => setConfirmDelete(true)}
          >
            <BrandIcon name="action/delete" size={14.5} />
          </IconButton>

          {!isElectron && (
            <IconButton
              size="sm"
              label={t("chat.workbenchToggle")}
              active={workbenchOpen}
              onClick={toggleWorkbench}
            >
              <IconLayoutSidebarRight size={15.5} stroke={1.65} />
            </IconButton>
          )}
        </div>
      </header>

      {(workerReconnecting || (!workerOnline && worker)) && (
        <div className="px-4 pt-2">
          <NoticeBar tone="warning" message={t("super.workerOfflineBanner")} />
        </div>
      )}

      {error && (
        <div className="px-4 pt-2">
          <NoticeBar tone="danger" message={error} />
        </div>
      )}

      <div className="relative flex min-h-0 flex-1 flex-col">
        <div ref={scrollRef} data-scrollable className="min-h-0 flex-1 overflow-y-auto px-4 py-4">
          <div ref={contentRef} className="mx-auto w-full max-w-[760px] space-y-1">
            {!detail ? (
              <div className="py-12 text-center text-[13px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                {t("common.loading")}
              </div>
            ) : (
              <>
                {turns.map((turn, idx) => (
                  <TurnItem
                    key={turn.id}
                    turn={turn}
                    sessionId={workerArtifactSessionId}
                    isLastAssistant={idx === lastAssistantIdx}
                    compactProcess={compactProcess}
                    dark={dark}
                    canRetry={false}
                    onQuote={(q) => {
                      setPrompt((prev) => (prev ? `${prev}\n> ${q}` : `> ${q}`));
                    }}
                    onRetry={() => void 0}
                  />
                ))}

                {(detail.streaming || detail.activeToolText) && (
                  <div
                    className="flex items-center gap-2 py-2 text-[12.5px]"
                    style={{ color: "var(--pi-ink-secondary)" }}
                  >
                    <PiActivityIcon size={16} dark={dark} />
                    <span>{detail.activeToolText || t("activity.thinking")}</span>
                  </div>
                )}

                {detail.worker.pendingQuestion && client && selectedWorkerId && (
                  <AskQuestionCard
                    key={detail.worker.pendingQuestion.requestId}
                    question={detail.worker.pendingQuestion}
                    onSubmit={async (reqId, answers) => {
                      await client.answerSuperWorkerQuestion(selectedWorkerId, reqId, answers);
                    }}
                    onDismiss={async (reqId) => {
                      await client.dismissSuperWorkerQuestion(selectedWorkerId, reqId);
                    }}
                  />
                )}
              </>
            )}
          </div>
        </div>

        {showJumpToBottom && (
          <button
            type="button"
            onClick={snapToBottom}
            aria-label={t("chat.jumpBottom")}
            title={t("chat.jumpBottom")}
            className="absolute bottom-3 left-1/2 z-20 flex h-8 w-8 -translate-x-1/2 items-center justify-center rounded-full transition-transform duration-150 hover:scale-105"
            style={{
              background: "var(--pi-surface)",
              color: "var(--pi-ink)",
              border: "0.5px solid var(--pi-surface-rim)",
              boxShadow: "var(--pi-composer-shadow)",
            }}
          >
            <IconArrowDown size={16} stroke={1.8} />
          </button>
        )}
      </div>

      <Composer
        dark={dark}
        variant="docked"
        sessionId={selectedWorkerId ? `worker:${selectedWorkerId}` : "worker:__none__"}
        controlledValue={prompt}
        onControlledValueChange={setPrompt}
        providers={effectiveProviders}
        currentModel={currentModel}
        currentThinking={currentThinking}
        showPermissions={false}
        allowAttachments={false}
        showModelPicker={Boolean(worker && !worker.isRemote && !workerControlsDisabled)}
        isStreamingOverride={isRunning}
        remoteOffline={workerControlsDisabled}
        placeholderOverride={
          hostReadOnly
            ? t("super.hostOfflinePlaceholder")
            : t("super.workerPromptPlaceholder")
        }
        sendKey={hostSettings?.sendKey === "mod_enter" ? "mod_enter" : "enter"}
        sendWhileRunning={hostSettings?.sendWhileRunning === "queue" ? "queue" : "steer"}
        onModelChange={(modelSpec, thinking) => {
          if (!client || !selectedWorkerId) return;
          const slash = modelSpec.indexOf("/");
          if (slash < 1) return;
          setError(null);
          return client
            .setSuperWorkerModel(
              selectedWorkerId,
              modelSpec.slice(0, slash),
              modelSpec.slice(slash + 1),
              thinking.toUpperCase(),
            )
            .then(() => void 0);
        }}
        onOpenProvidersSettings={onOpenProvidersSettings}
        onSend={(overrideText, atts) => handleSend(overrideText, atts)}
        onStop={handleStop}
        onSnapToBottom={snapToBottom}
      />

      <ConfirmDialog
        open={confirmDelete}
        onOpenChange={setConfirmDelete}
        title={t("super.deleteWorkerTitle")}
        description={t("super.deleteWorkerDesc", {
          name: worker?.title || worker?.botName || "",
        })}
        confirmLabel={t("common.delete")}
        cancelLabel={t("common.cancel")}
        onConfirm={() => {
          if (!client || !selectedWorkerId) return;
          setConfirmDelete(false);
          setError(null);
          void deleteWorker(client, selectedWorkerId).catch((err) =>
            setError(err instanceof Error ? err.message : "Failed to delete worker"),
          );
        }}
      />
    </div>
  );
}

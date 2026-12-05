import { useEffect, useMemo, useRef, useState } from "react";
import { IconLayoutSidebarRight } from "@tabler/icons-react";
import type {
  GroupMessageDto,
  GroupMessageImageDto,
  GroupReplyDto,
  GroupReplyQuestionDto,
  HostBotDto,
  HostPendingQuestionDto,
  PresentedItem,
  ProjectGroupDto,
} from "../../api/types";
import { useI18n } from "../../i18n";
import { useBotStore } from "../../stores/botStore";
import { useConnectionStore } from "../../stores/connectionStore";
import { replyStreamKey, useGroupStore } from "../../stores/groupStore";
import { useSettingsStore } from "../../stores/settingsStore";
import { useWorkbenchStore } from "../../stores/workbenchStore";
import { IconButton } from "../../ui";
import { AskQuestionCard } from "../chat/AskQuestionCard";
import { MarkdownView } from "../chat/MarkdownView";
import { PresentCard } from "../chat/PresentCard";
import { BotAvatar, BrandIcon, PiActivityIcon } from "../shared/BrandAssets";
import { GroupAvatar } from "./GroupAvatar";
import {
  botRefForHostBot,
  buildGroupMentionOptions,
  detectMentionTrigger,
  extractMentionTargets,
  filterMentionOptions,
  insertMentionToken,
  splitMentionHighlightSegments,
  type GroupMentionOption,
  type MentionTrigger,
} from "./mentionUtils";

function GroupCardRenderer({ card, sessionId }: { card: unknown; sessionId?: string }) {
  const obj = typeof card === "object" && card !== null ? (card as Record<string, unknown>) : null;
  const payload = obj?.payload ?? card;
  const payloadObj =
    typeof payload === "object" && payload !== null ? (payload as Record<string, unknown>) : null;
  const text = typeof obj?.text === "string" ? obj.text : "";

  if (payloadObj && Array.isArray(payloadObj.items)) {
    return (
      <PresentCard
        sessionId={sessionId ?? ""}
        items={payloadObj.items as PresentedItem[]}
      />
    );
  }
  if (payloadObj && (typeof payloadObj.title === "string" || typeof payloadObj.cardId === "string")) {
    const title = typeof payloadObj.title === "string" ? payloadObj.title : text;
    return (
      <div
        className="my-1.5 rounded-[12px] p-3"
        style={{ background: "var(--pi-surface)", border: "0.5px solid var(--pi-hairline)" }}
      >
        {title && (
          <div className="mb-1 text-[12.5px] font-semibold" style={{ color: "var(--pi-ink)" }}>
            {title}
          </div>
        )}
        {payloadObj.data !== undefined && (
          <pre
            data-scrollable
            className="max-h-48 overflow-auto text-[11.5px]"
            style={{ fontFamily: "var(--pi-font-mono)", color: "var(--pi-ink-secondary)" }}
          >
            {JSON.stringify(payloadObj.data, null, 2)}
          </pre>
        )}
      </div>
    );
  }
  return (
    <div
      className="my-1.5 rounded-[12px] p-3"
      style={{ background: "var(--pi-surface)", border: "0.5px solid var(--pi-hairline)" }}
    >
      {text ? (
        <MarkdownView content={text} />
      ) : (
        <pre
          data-scrollable
          className="max-h-48 overflow-auto text-[11.5px]"
          style={{ fontFamily: "var(--pi-font-mono)", color: "var(--pi-ink-secondary)" }}
        >
          {typeof payload === "string" ? payload : JSON.stringify(payload, null, 2)}
        </pre>
      )}
    </div>
  );
}

function toHostPendingQuestion(q: GroupReplyQuestionDto): HostPendingQuestionDto {
  return {
    requestId: q.requestId,
    sessionId: q.sessionId,
    toolCallId: q.toolCallId ?? "",
    questions: q.questions.map((item) => ({
      id: item.id,
      header: item.header ?? null,
      question: item.question,
      options: item.options.map((o) => ({ label: o.label, description: o.description ?? null })),
      multiSelect: Boolean(item.multiSelect),
    })),
  };
}

function GroupReplyBlock({
  groupId,
  reply,
  bot,
  dark,
  onOpenBot,
  onRetry,
  onAnswerQuestion,
  onCancelQuestion,
}: {
  groupId: string;
  reply: GroupReplyDto;
  bot?: HostBotDto;
  dark: boolean;
  onOpenBot: () => void;
  onRetry: () => void;
  onAnswerQuestion: (
    requestId: string,
    answers: Array<{ questionId: string; selected: string[]; custom?: string | null; skipped?: boolean }>,
  ) => Promise<void>;
  onCancelQuestion: (requestId: string) => Promise<void>;
}) {
  const { t } = useI18n();
  const key = replyStreamKey(groupId, reply.messageId, reply.botRef, reply.attempt ?? 1);
  const streamingText = useGroupStore((s) => s.streamingTextByKey[key]);
  const displayText =
    streamingText !== undefined && streamingText.length > reply.text.length
      ? streamingText
      : reply.text;
  const localizedError =
    reply.error === "Interrupted by restart" ? t("group.abortedOnRestart") : reply.error;
  const hasBubbleContent = Boolean(
    localizedError || displayText || reply.cards.length > 0 || reply.pendingQuestion,
  );
  const isWaitingInProgress =
    reply.status === "pending" || reply.status === "queued" || reply.status === "running";
  const stageLabel = (() => {
    switch (reply.stage) {
      case "contacting":
        return t("group.stage.contacting");
      case "queued":
        return t("group.stage.queued");
      case "thinking":
        return t("group.stage.thinking");
      case "reading":
        return t("group.stage.reading");
      case "editing":
        return t("group.stage.editing");
      case "running":
        return t("group.stage.running");
      case "searching":
        return t("group.stage.searching");
      case "responding":
        return t("group.stage.responding");
      default:
        if (reply.status === "queued") return t("group.stage.queued");
        if (reply.status === "pending") return t("group.stage.contacting");
        return t("group.stage.thinking");
    }
  })();

  const statusLabel = (() => {
    switch (reply.status) {
      case "queued":
        return hasBubbleContent ? t("group.statusQueued") : null;
      case "running":
      case "pending":
        return hasBubbleContent ? t("group.statusRunning") : null;
      case "offline":
        return t("group.statusOffline");
      case "error":
        return t("group.statusError");
      case "aborted":
        return t("group.statusAborted");
      default:
        return null;
    }
  })();

  const canRetry =
    reply.status === "offline" || reply.status === "error" || reply.status === "aborted";
  const displayName = bot?.name ?? reply.botName;
  const deviceLabel = bot?.deviceName || "";

  return (
    <div className="flex items-start gap-2.5">
      <button
        type="button"
        onClick={onOpenBot}
        disabled={!bot}
        title={displayName}
        className="mt-0.5 shrink-0 transition-opacity hover:opacity-80 disabled:opacity-70"
      >
        <BotAvatar
          avatar={bot?.avatar ?? reply.botAvatar}
          name={displayName}
          isHome={bot?.isHome}
          isRemote={bot?.isRemote}
          dark={dark}
          size={32}
        />
      </button>

      <div className="min-w-0 max-w-[82%] flex-1">
        <div className="mb-1 flex flex-wrap items-center gap-x-1.5 gap-y-0.5 text-[12px]">
          <button
            type="button"
            onClick={onOpenBot}
            disabled={!bot}
            className="truncate font-medium transition-opacity hover:opacity-80 disabled:opacity-70"
            style={{ color: "var(--pi-ink-secondary)" }}
          >
            {displayName}
          </button>

          {deviceLabel && (
            <span className="text-[11px]" style={{ color: "var(--pi-ink-tertiary)" }}>
              · {deviceLabel}
            </span>
          )}

          {statusLabel && (
            <span
              className="text-[11px] font-medium"
              style={{
                color:
                  reply.status === "error"
                    ? "var(--pi-danger)"
                    : reply.status === "running" || reply.status === "pending"
                      ? "var(--pi-accent)"
                      : "var(--pi-ink-tertiary)",
              }}
            >
              · {statusLabel}
            </span>
          )}

          {canRetry && (
            <button
              type="button"
              onClick={onRetry}
              className="ml-1 inline-flex items-center gap-1 rounded-[6px] px-1.5 py-0.5 text-[11px] font-medium transition-colors hover:bg-[var(--pi-hover)]"
              style={{ color: "var(--pi-accent)" }}
            >
              <BrandIcon name="action/retry" size={11.5} />
              <span>{t("group.retry")}</span>
            </button>
          )}
        </div>

        {hasBubbleContent ? (
          <div
            className="inline-block max-w-full rounded-[16px] rounded-tl-[4px] px-3.5 py-2.5"
            style={{
              background: "var(--pi-surface)",
              border: "0.5px solid var(--pi-hairline)",
            }}
          >
            {localizedError && (
              <div
                className="mb-1.5 text-[12px]"
                style={{
                  color:
                    reply.status === "aborted" ? "var(--pi-ink-tertiary)" : "var(--pi-danger)",
                }}
              >
                {localizedError}
              </div>
            )}

            {displayText && (
              <div className="text-[13.5px] leading-[1.6]">
                <MarkdownView content={displayText} />
              </div>
            )}

            {reply.cards.length > 0 && (
              <div className="mt-1.5 space-y-1.5">
                {reply.cards.map((card, i) => (
                  <GroupCardRenderer key={i} card={card} sessionId={reply.sessionId ?? ""} />
                ))}
              </div>
            )}

            {reply.pendingQuestion && (
              <div className="mt-2">
                <AskQuestionCard
                  question={toHostPendingQuestion(reply.pendingQuestion)}
                  onSubmit={onAnswerQuestion}
                  onDismiss={onCancelQuestion}
                />
              </div>
            )}
          </div>
        ) : isWaitingInProgress ? (
          <div
            className="flex items-center gap-1.5 py-0.5 text-[12px]"
            style={{ color: "var(--pi-ink-secondary)" }}
          >
            {reply.status === "running" ? (
              <PiActivityIcon size={15} dark={dark} />
            ) : (
              <span
                className="inline-block h-1.5 w-1.5 rounded-full"
                style={{
                  background:
                    reply.status === "pending" ? "var(--pi-accent)" : "var(--pi-ink-tertiary)",
                }}
              />
            )}
            <span className={reply.status === "running" ? "pi-text-shimmer" : undefined}>
              {stageLabel}
            </span>
          </div>
        ) : null}
      </div>
    </div>
  );
}

const EMPTY_GROUP_MESSAGES: GroupMessageDto[] = [];

export function GroupWorkspace({
  group,
  onOpenBot,
  onOpenSettings,
}: {
  group: ProjectGroupDto;
  onOpenBot: (botId: string) => void;
  onOpenSettings: () => void;
}) {
  const { t } = useI18n();
  const client = useConnectionStore((s) => s.client);
  const dark = useSettingsStore((s) => s.dark);
  const hostSettings = useSettingsStore((s) => s.hostSettings);
  const bots = useBotStore((s) => s.bots);
  const workbenchOpen = useWorkbenchStore((s) => s.open);
  const toggleWorkbench = useWorkbenchStore((s) => s.toggleWorkbench);
  const setWorkbenchTarget = useWorkbenchStore((s) => s.setWorkbenchTarget);
  const openPanel = useWorkbenchStore((s) => s.openPanel);

  const rawMessages = useGroupStore((s) => s.messagesByGroup[group.id]);
  const messages = rawMessages ?? EMPTY_GROUP_MESSAGES;
  const hasMore = useGroupStore((s) => Boolean(s.hasMoreByGroup[group.id]));
  const loading = useGroupStore((s) => Boolean(s.loadingByGroup[group.id]));
  const loadMessages = useGroupStore((s) => s.loadMessages);
  const loadMoreMessages = useGroupStore((s) => s.loadMoreMessages);
  const sendMessage = useGroupStore((s) => s.sendMessage);
  const retryReply = useGroupStore((s) => s.retryReply);
  const answerQuestion = useGroupStore((s) => s.answerQuestion);
  const cancelQuestion = useGroupStore((s) => s.cancelQuestion);

  const [text, setText] = useState("");
  const [images, setImages] = useState<GroupMessageImageDto[]>([]);
  const [sending, setSending] = useState(false);
  const [sendError, setSendError] = useState<string | null>(null);
  const [mentionTrigger, setMentionTrigger] = useState<MentionTrigger | null>(null);
  const [mentionIndex, setMentionIndex] = useState(0);
  const [membersPopoverOpen, setMembersPopoverOpen] = useState(false);

  const inputRef = useRef<HTMLTextAreaElement | null>(null);
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const feedEndRef = useRef<HTMLDivElement | null>(null);
  const membersPopoverRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    setMembersPopoverOpen(false);
    if (client) {
      void loadMessages(client, group.id);
    }
  }, [client, group.id, loadMessages]);

  useEffect(() => {
    if (!membersPopoverOpen) return;
    const onPointerDown = (event: MouseEvent) => {
      if (membersPopoverRef.current && !membersPopoverRef.current.contains(event.target as Node)) {
        setMembersPopoverOpen(false);
      }
    };
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape") {
        setMembersPopoverOpen(false);
      }
    };
    document.addEventListener("mousedown", onPointerDown);
    document.addEventListener("keydown", onKeyDown);
    return () => {
      document.removeEventListener("mousedown", onPointerDown);
      document.removeEventListener("keydown", onKeyDown);
    };
  }, [membersPopoverOpen]);

  useEffect(() => {
    feedEndRef.current?.scrollIntoView({ block: "end" });
  }, [group.id, messages.length]);

  const botByRef = useMemo(() => {
    const map = new Map<string, HostBotDto>();
    for (const bot of bots) {
      map.set(botRefForHostBot(bot), bot);
    }
    return map;
  }, [bots]);

  const mentionOptions = useMemo(
    () => buildGroupMentionOptions(bots, group.memberBotRefs),
    [bots, group.memberBotRefs],
  );

  const filteredMentions = useMemo(() => {
    if (!mentionTrigger) return [];
    return filterMentionOptions(mentionOptions, mentionTrigger.query);
  }, [mentionOptions, mentionTrigger]);

  const applyMentionOption = (opt: GroupMentionOption) => {
    if (!mentionTrigger) return;
    const { nextText, nextCaret } = insertMentionToken(text, mentionTrigger, opt);
    setText(nextText);
    setMentionTrigger(null);
    setMentionIndex(0);
    requestAnimationFrame(() => {
      const el = inputRef.current;
      if (el) {
        el.focus();
        el.setSelectionRange(nextCaret, nextCaret);
      }
    });
  };

  const handleTextChange = (nextVal: string, caret: number) => {
    setText(nextVal);
    const nextTrigger = detectMentionTrigger(nextVal, caret);
    setMentionTrigger(nextTrigger);
    setMentionIndex(0);
  };

  const handlePickImages = async (files: FileList | null) => {
    if (!files || files.length === 0) return;
    const added: GroupMessageImageDto[] = [];
    for (const file of Array.from(files).slice(0, 6)) {
      if (!file.type.startsWith("image/")) continue;
      const b64 = await new Promise<string | null>((resolve) => {
        const reader = new FileReader();
        reader.onload = () => {
          const result = typeof reader.result === "string" ? reader.result : "";
          const comma = result.indexOf(",");
          resolve(comma >= 0 ? result.slice(comma + 1) : null);
        };
        reader.onerror = () => resolve(null);
        reader.readAsDataURL(file);
      });
      if (b64) {
        added.push({ data: b64, mimeType: file.type, name: file.name });
      }
    }
    if (added.length > 0) {
      setImages((prev) => [...prev, ...added].slice(0, 6));
    }
  };

  const handleSend = async () => {
    if (!client || sending) return;
    const parsed = extractMentionTargets(text, mentionOptions);
    if (!parsed.cleanText && images.length === 0) return;
    setSending(true);
    setSendError(null);
    try {
      await sendMessage(client, group.id, parsed.cleanText, parsed.targetBotRefs, images);
      setText("");
      setImages([]);
      setMentionTrigger(null);
    } catch (err) {
      setSendError(err instanceof Error ? err.message : String(err));
    } finally {
      setSending(false);
    }
  };

  const renderUserText = (msg: GroupMessageDto) => {
    const segments = splitMentionHighlightSegments(msg.text, mentionOptions);
    return (
      <span>
        {segments.map((seg, i) =>
          seg.botRef ? (
            <span
              key={i}
              className="mx-0.5 inline-block rounded px-1 py-0.2 font-medium"
              style={{
                background: "var(--pi-accent-soft)",
                color: "var(--pi-accent)",
              }}
            >
              {seg.text}
            </span>
          ) : (
            <span key={i}>{seg.text}</span>
          ),
        )}
      </span>
    );
  };

  const sendKeyMode = hostSettings?.sendKey === "mod_enter" ? "mod_enter" : "enter";

  return (
    <div className="relative flex min-h-0 min-w-0 flex-1 flex-col">
      <header
        data-ui-id="GroupWorkspace > Header"
        className="pi-workspace-header flex h-[46px] shrink-0 items-center justify-between gap-3 px-5"
      >
        <div className="flex min-w-0 flex-1 items-center gap-2.5">
          <GroupAvatar group={group} bots={bots} dark={dark} size={24} />
          <span className="truncate text-[13.5px] font-semibold" style={{ color: "var(--pi-ink)" }}>
            {group.name}
          </span>

          <div ref={membersPopoverRef} className="relative shrink-0">
            <button
              type="button"
              onClick={() => setMembersPopoverOpen((open) => !open)}
              className="flex h-7 items-center gap-2 rounded-full px-2 transition-colors hover:bg-[var(--pi-hover)]"
              aria-expanded={membersPopoverOpen}
            >
              {mentionOptions.length > 0 && (
                <span className="flex items-center -space-x-1.5">
                  {mentionOptions.slice(0, 4).map((m) => {
                    const hostBot = botByRef.get(m.botRef);
                    return (
                      <span
                        key={m.botRef}
                        className="inline-block rounded-full ring-2 ring-[var(--pi-canvas)]"
                      >
                        <BotAvatar
                          avatar={m.avatar}
                          name={m.botName}
                          isHome={hostBot?.isHome}
                          isRemote={hostBot?.isRemote}
                          dark={dark}
                          size={20}
                        />
                      </span>
                    );
                  })}
                </span>
              )}
              <span className="text-[11.5px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                {t("group.memberCount", { count: group.memberBotRefs.length })}
              </span>
            </button>

            {membersPopoverOpen && (
              <div
                className="absolute top-full left-0 z-30 mt-1.5 w-60 rounded-[12px] p-1.5 shadow-lg"
                style={{
                  background: "var(--pi-surface)",
                  border: "0.5px solid var(--pi-hairline)",
                }}
              >
                {mentionOptions.length === 0 ? (
                  <div
                    className="px-2.5 py-2 text-[12px]"
                    style={{ color: "var(--pi-ink-tertiary)" }}
                  >
                    {t("group.emptyMembers")}
                  </div>
                ) : (
                  <div className="max-h-64 space-y-0.5 overflow-y-auto">
                    {mentionOptions.map((m) => {
                      const hostBot = botByRef.get(m.botRef);
                      const devLabel = hostBot?.deviceName || m.deviceName;
                      return (
                        <button
                          key={m.botRef}
                          type="button"
                          disabled={!hostBot}
                          onClick={() => {
                            if (!hostBot) return;
                            setMembersPopoverOpen(false);
                            onOpenBot(hostBot.id);
                          }}
                          className="flex w-full items-center gap-2.5 rounded-[8px] px-2 py-1.5 text-left transition-colors hover:bg-[var(--pi-hover)] disabled:opacity-60"
                        >
                          <BotAvatar
                            avatar={m.avatar}
                            name={m.botName}
                            isHome={hostBot?.isHome}
                            isRemote={hostBot?.isRemote}
                            dark={dark}
                            size={24}
                          />
                          <div className="min-w-0 flex-1">
                            <div
                              className="truncate text-[12.5px] font-medium"
                              style={{ color: "var(--pi-ink)" }}
                            >
                              {m.botName}
                            </div>
                            {devLabel && (
                              <div
                                className="truncate text-[11px]"
                                style={{ color: "var(--pi-ink-tertiary)" }}
                              >
                                {devLabel}
                              </div>
                            )}
                          </div>
                        </button>
                      );
                    })}
                  </div>
                )}
              </div>
            )}
          </div>
        </div>

        <div className="flex shrink-0 items-center gap-1">
          {group.workingDir && (
            <IconButton
              size="sm"
              label={t("wb.filesTitle")}
              active={workbenchOpen}
              onClick={() => {
                if (workbenchOpen) {
                  toggleWorkbench();
                  return;
                }
                const wd = group.workingDir!;
                const localDeviceId = bots.find((b) => !b.isRemote)?.deviceId ?? "";
                const targetDeviceId = wd.deviceId === localDeviceId ? "" : wd.deviceId;
                setWorkbenchTarget(targetDeviceId, wd.path);
                openPanel("files");
              }}
            >
              <IconLayoutSidebarRight size={16} stroke={1.7} />
            </IconButton>
          )}
          <IconButton size="sm" label={t("group.settings")} onClick={onOpenSettings}>
            <BrandIcon name="system/settings" size={16} />
          </IconButton>
        </div>
      </header>

      <div className="min-h-0 flex-1 overflow-y-auto px-5 py-4">
        <div className="mx-auto flex w-full max-w-[780px] flex-col gap-5">
          {hasMore && (
            <div className="flex justify-center">
              <button
                type="button"
                disabled={loading}
                onClick={() => client && void loadMoreMessages(client, group.id)}
                className="rounded-full px-3 py-1 text-[12px] transition-colors hover:bg-[var(--pi-hover)]"
                style={{
                  color: "var(--pi-ink-secondary)",
                  border: "0.5px solid var(--pi-hairline)",
                }}
              >
                {t("group.loadEarlier")}
              </button>
            </div>
          )}

          {messages.length === 0 ? (
            <div
              className="py-12 text-center text-[13px]"
              style={{ color: "var(--pi-ink-tertiary)" }}
            >
              {group.memberBotRefs.length === 0 ? t("group.emptyMembers") : t("group.emptyMessages")}
            </div>
          ) : (
            messages.map((msg) => (
              <div key={msg.id} className="space-y-2.5">
                <div className="flex flex-col items-end gap-1">
                  <div
                    className="max-w-[82%] rounded-[18px] rounded-br-[4px] px-3.5 py-2 text-[13.5px] leading-[1.55] whitespace-pre-wrap"
                    style={{
                      background: "var(--pi-user-bubble)",
                      border: "1px solid var(--pi-user-bubble-border)",
                      color: "var(--pi-ink)",
                    }}
                  >
                    {msg.isBroadcast && (
                      <span
                        className="mr-1.5 inline-block rounded px-1.5 py-0.2 text-[10.5px] font-medium"
                        style={{
                          background: "var(--pi-accent-soft)",
                          color: "var(--pi-accent)",
                        }}
                      >
                        {t("group.broadcastTag")}
                      </span>
                    )}
                    {msg.text && renderUserText(msg)}
                    {msg.images.length > 0 && (
                      <div className="mt-2 flex flex-wrap gap-1.5">
                        {msg.images.map((img, i) => (
                          <img
                            key={i}
                            src={`data:${img.mimeType};base64,${img.data}`}
                            alt={img.name ?? "image"}
                            className="max-h-36 rounded-[8px] object-cover"
                          />
                        ))}
                      </div>
                    )}
                  </div>
                </div>

                {msg.replies.length > 0 && (
                  <div className="space-y-2">
                    {msg.replies.map((reply) => {
                      const hostBot = botByRef.get(reply.botRef);
                      return (
                        <GroupReplyBlock
                          key={reply.botRef}
                          groupId={group.id}
                          reply={reply}
                          bot={hostBot}
                          dark={dark}
                          onOpenBot={() => hostBot && onOpenBot(hostBot.id)}
                          onRetry={() => {
                            if (!client) return;
                            setSendError(null);
                            void retryReply(client, group.id, msg.id, reply.botRef).catch((err) => {
                              setSendError(
                                err instanceof Error ? err.message : t("chat.failedGeneric"),
                              );
                            });
                          }}
                          onAnswerQuestion={async (reqId, answers) => {
                            if (!client) return;
                            await answerQuestion(client, group.id, msg.id, reqId, reply.botRef, answers);
                          }}
                          onCancelQuestion={async (reqId) => {
                            if (!client) return;
                            await cancelQuestion(client, group.id, msg.id, reqId, reply.botRef);
                          }}
                        />
                      );
                    })}
                  </div>
                )}
              </div>
            ))
          )}
          <div ref={feedEndRef} />
        </div>
      </div>

      <div className="shrink-0 px-5 pt-2 pb-4">
        <div className="relative mx-auto w-full max-w-[780px]">
          {mentionTrigger && filteredMentions.length > 0 && (
            <div
              className="absolute bottom-full left-0 z-20 mb-2 max-h-52 w-64 overflow-y-auto rounded-[10px] p-1 shadow-lg"
              style={{
                background: "var(--pi-surface)",
                border: "0.5px solid var(--pi-hairline)",
              }}
            >
              {filteredMentions.map((opt, idx) => (
                <button
                  key={opt.botRef}
                  type="button"
                  onMouseDown={(e) => {
                    e.preventDefault();
                    applyMentionOption(opt);
                  }}
                  className="flex w-full items-center gap-2 rounded-[7px] px-2.5 py-1.5 text-left text-[12.5px]"
                  style={{
                    background: idx === mentionIndex ? "var(--pi-wash)" : "transparent",
                    color: "var(--pi-ink)",
                  }}
                >
                  <BotAvatar avatar={opt.avatar} name={opt.botName} dark={dark} size={18} />
                  <span className="min-w-0 flex-1 truncate">{opt.mentionHandle}</span>
                  {!opt.online && (
                    <span className="text-[10.5px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                      {t("group.statusOffline")}
                    </span>
                  )}
                </button>
              ))}
            </div>
          )}

          {sendError && (
            <div className="mb-1.5 text-[12px]" style={{ color: "var(--pi-danger)" }}>
              {sendError}
            </div>
          )}

          <div
            className="pi-composer-shell rounded-[18px] px-3 py-2"
            style={{
              background: "var(--pi-composer)",
              border: "1px solid var(--pi-hairline)",
              boxShadow: "var(--pi-composer-shadow)",
            }}
          >
            {images.length > 0 && (
              <div className="mb-2 flex flex-wrap gap-2">
                {images.map((img, i) => (
                  <div key={i} className="relative">
                    <img
                      src={`data:${img.mimeType};base64,${img.data}`}
                      alt={img.name ?? "attachment"}
                      className="h-14 w-14 rounded-[8px] object-cover"
                    />
                    <button
                      type="button"
                      onClick={() => setImages((prev) => prev.filter((_, idx) => idx !== i))}
                      className="absolute -top-1.5 -right-1.5 flex h-4 w-4 items-center justify-center rounded-full"
                      style={{ background: "var(--pi-ink)", color: "var(--pi-canvas)" }}
                    >
                      <BrandIcon name="navigation/close" size={10} />
                    </button>
                  </div>
                ))}
              </div>
            )}

            <div className="flex items-end gap-2">
              <input
                ref={fileInputRef}
                type="file"
                accept="image/*"
                multiple
                className="hidden"
                onChange={(e) => {
                  void handlePickImages(e.target.files);
                  e.target.value = "";
                }}
              />
              <IconButton
                size="sm"
                label={t("chat.attach")}
                onClick={() => fileInputRef.current?.click()}
              >
                <BrandIcon name="file/attachment" size={16} />
              </IconButton>

              <textarea
                ref={inputRef}
                value={text}
                onChange={(e) => handleTextChange(e.target.value, e.target.selectionStart ?? e.target.value.length)}
                onClick={(e) => handleTextChange(text, (e.target as HTMLTextAreaElement).selectionStart ?? text.length)}
                onKeyDown={(e) => {
                  if (mentionTrigger && filteredMentions.length > 0) {
                    if (e.key === "ArrowDown") {
                      e.preventDefault();
                      setMentionIndex((i) => (i + 1) % filteredMentions.length);
                      return;
                    }
                    if (e.key === "ArrowUp") {
                      e.preventDefault();
                      setMentionIndex((i) => (i - 1 + filteredMentions.length) % filteredMentions.length);
                      return;
                    }
                    if (e.key === "Enter" || e.key === "Tab") {
                      e.preventDefault();
                      applyMentionOption(filteredMentions[mentionIndex] ?? filteredMentions[0]);
                      return;
                    }
                    if (e.key === "Escape") {
                      e.preventDefault();
                      setMentionTrigger(null);
                      return;
                    }
                  }
                  const isSubmit =
                    sendKeyMode === "mod_enter"
                      ? e.key === "Enter" && (e.metaKey || e.ctrlKey)
                      : e.key === "Enter" && !e.shiftKey;
                  if (isSubmit) {
                    e.preventDefault();
                    void handleSend();
                  }
                }}
                placeholder={t("group.composerPlaceholder")}
                rows={1}
                disabled={group.memberBotRefs.length === 0}
                className="max-h-36 min-h-[32px] flex-1 resize-none bg-transparent py-1 text-[13.5px] leading-[1.45] outline-none"
                style={{ color: "var(--pi-ink)" }}
              />

              <button
                type="button"
                disabled={sending || group.memberBotRefs.length === 0 || (!text.trim() && images.length === 0)}
                onClick={() => void handleSend()}
                aria-label={t("chat.send")}
                className="flex h-8 w-8 shrink-0 items-center justify-center rounded-full transition-opacity disabled:opacity-40"
                style={{ background: "var(--pi-accent)", color: "#FAFAFC" }}
              >
                <BrandIcon name="navigation/arrow_up" size={16} />
              </button>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}

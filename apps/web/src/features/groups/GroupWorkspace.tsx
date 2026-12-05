import { useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import { IconLayoutSidebarRight } from "@tabler/icons-react";
import type {
  ComposerAttachment,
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
import { useSessionStore } from "../../stores/sessionStore";
import { useSettingsStore } from "../../stores/settingsStore";
import { useWorkbenchStore } from "../../stores/workbenchStore";
import { IconButton } from "../../ui";
import { AskQuestionCard } from "../chat/AskQuestionCard";
import { Composer } from "../chat/Composer";
import { MarkdownView } from "../chat/MarkdownView";
import { PresentCard } from "../chat/PresentCard";
import { useChatScroll } from "../chat/scrollPolicy";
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
  onStopReply,
  onPromoteQueued,
  onCancelQueued,
  onQuote,
  onAnswerQuestion,
  onCancelQuestion,
}: {
  groupId: string;
  reply: GroupReplyDto;
  bot?: HostBotDto;
  dark: boolean;
  onOpenBot: () => void;
  onRetry: () => void;
  onStopReply: () => void;
  onPromoteQueued: () => void;
  onCancelQueued: () => void;
  onQuote: (text: string) => void;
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

          {hasBubbleContent && reply.status === "running" && (
            <button
              type="button"
              onClick={onStopReply}
              aria-label={t("group.stopOne")}
              title={t("group.stopOne")}
              className="ml-1 inline-flex h-5 w-5 items-center justify-center rounded-[5px] transition-colors hover:bg-[var(--pi-hover)]"
              style={{ color: "var(--pi-ink-tertiary)" }}
            >
              <span
                aria-hidden="true"
                className="h-2.5 w-2.5 rounded-[2px]"
                style={{ background: "currentColor" }}
              />
            </button>
          )}

          {displayText.trim().length > 0 && (
            <button
              type="button"
              onClick={() => onQuote(displayText.slice(0, 400))}
              aria-label={t("group.quote")}
              title={t("group.quote")}
              className="ml-1 inline-flex h-5 items-center gap-0.5 rounded-[5px] px-1 text-[11px] transition-colors hover:bg-[var(--pi-hover)]"
              style={{ color: "var(--pi-ink-tertiary)" }}
            >
              <BrandIcon name="action/quote" size={11} />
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
            className="flex flex-wrap items-center gap-2 py-0.5 text-[12px]"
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
            {reply.status === "running" && (
              <button
                type="button"
                onClick={onStopReply}
                aria-label={t("group.stopOne")}
                title={t("group.stopOne")}
                className="inline-flex h-5 w-5 items-center justify-center rounded-[5px] transition-colors hover:bg-[var(--pi-hover)]"
                style={{ color: "var(--pi-ink-tertiary)" }}
              >
                <span
                  aria-hidden="true"
                  className="h-2.5 w-2.5 rounded-[2px]"
                  style={{ background: "currentColor" }}
                />
              </button>
            )}
            {reply.status === "queued" && (
              <>
                <button
                  type="button"
                  onClick={onPromoteQueued}
                  className="rounded-[5px] px-1.5 py-0.5 text-[11px] font-medium transition-colors hover:bg-[var(--pi-hover)]"
                  style={{ color: "var(--pi-accent)" }}
                >
                  {t("group.queuePromote")}
                </button>
                <button
                  type="button"
                  onClick={onCancelQueued}
                  className="rounded-[5px] px-1.5 py-0.5 text-[11px] transition-colors hover:bg-[var(--pi-hover)]"
                  style={{ color: "var(--pi-ink-tertiary)" }}
                >
                  {t("group.queueCancel")}
                </button>
              </>
            )}
          </div>
        ) : null}
      </div>
    </div>
  );
}

const EMPTY_GROUP_MESSAGES: GroupMessageDto[] = [];
const MAX_GROUP_INLINE_TEXT_BYTES = 256 * 1024;
const EMPTY_PROVIDERS: import("../../api/types").HostProviderDto[] = [];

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
  const relayStatus = useSettingsStore((s) => s.relayStatus);
  const bots = useBotStore((s) => s.bots);
  const workbenchOpen = useWorkbenchStore((s) => s.open);
  const toggleWorkbench = useWorkbenchStore((s) => s.toggleWorkbench);
  const setWorkbenchTarget = useWorkbenchStore((s) => s.setWorkbenchTarget);
  const openPanel = useWorkbenchStore((s) => s.openPanel);

  const composerKey = `group:${group.id}`;
  const text = useSessionStore((s) => s.composerTextBySession[composerKey] ?? "");
  const setComposerText = useSessionStore((s) => s.setComposerText);
  const quotedText = useSessionStore((s) => s.quotedTextBySession[composerKey] ?? null);
  const setQuotedText = useSessionStore((s) => s.setQuotedText);

  const rawMessages = useGroupStore((s) => s.messagesByGroup[group.id]);
  const messages = rawMessages ?? EMPTY_GROUP_MESSAGES;
  const hasMore = useGroupStore((s) => Boolean(s.hasMoreByGroup[group.id]));
  const loading = useGroupStore((s) => Boolean(s.loadingByGroup[group.id]));
  const streamingByGroup = useGroupStore((s) => s.streamingTextByKey);
  const loadMessages = useGroupStore((s) => s.loadMessages);
  const loadMoreMessages = useGroupStore((s) => s.loadMoreMessages);
  const sendMessage = useGroupStore((s) => s.sendMessage);
  const stopGroup = useGroupStore((s) => s.stopGroup);
  const cancelQueuedReply = useGroupStore((s) => s.cancelQueuedReply);
  const promoteQueuedReply = useGroupStore((s) => s.promoteQueuedReply);
  const retryReply = useGroupStore((s) => s.retryReply);
  const answerQuestion = useGroupStore((s) => s.answerQuestion);
  const cancelQuestion = useGroupStore((s) => s.cancelQuestion);

  const [sendError, setSendError] = useState<string | null>(null);
  const [mentionTrigger, setMentionTrigger] = useState<MentionTrigger | null>(null);
  const [mentionIndex, setMentionIndex] = useState(0);
  const [boundMentionRefs, setBoundMentionRefs] = useState<string[]>([]);
  const [membersPopoverOpen, setMembersPopoverOpen] = useState(false);
  const [queueTrayOpen, setQueueTrayOpen] = useState(false);
  const [draggingFiles, setDraggingFiles] = useState(false);

  const textareaRef = useRef<HTMLTextAreaElement | null>(null);
  const attachFilesRef = useRef<((files: FileList | File[]) => void) | null>(null);
  const dragDepthRef = useRef(0);
  const membersPopoverRef = useRef<HTMLDivElement | null>(null);
  const prependAnchorRef = useRef<{ prevHeight: number; prevTop: number } | null>(null);

  const localDeviceId = useMemo(
    () =>
      bots.find((b) => !b.isRemote && b.deviceId)?.deviceId ||
      relayStatus?.deviceId ||
      undefined,
    [bots, relayStatus?.deviceId],
  );
  const localDeviceName = useMemo(
    () =>
      bots.find((b) => !b.isRemote && b.deviceName)?.deviceName ||
      hostSettings?.deviceName ||
      undefined,
    [bots, hostSettings?.deviceName],
  );

  const { activeReplyCount, queuedItems } = useMemo(() => {
    let active = 0;
    const queued: Array<{ msg: GroupMessageDto; reply: GroupReplyDto }> = [];
    for (const m of messages) {
      for (const r of m.replies) {
        if (r.status === "pending" || r.status === "queued" || r.status === "running") {
          active += 1;
        }
        if (r.status === "queued") {
          queued.push({ msg: m, reply: r });
        }
      }
    }
    return { activeReplyCount: active, queuedItems: queued };
  }, [messages]);

  const scrollSignal = useMemo(() => {
    const tail = messages[messages.length - 1];
    if (!tail) return "empty";
    let streamLen = 0;
    for (const r of tail.replies) {
      streamLen += (
        streamingByGroup[replyStreamKey(group.id, tail.id, r.botRef, r.attempt ?? 1)] ?? r.text
      ).length;
    }
    return `${tail.id}:${tail.replies.map((r) => `${r.status}:${r.stage ?? ""}`).join(",")}:${streamLen}`;
  }, [group.id, messages, streamingByGroup]);

  const { scrollRef, contentRef, showJumpToBottom, snapToBottom, disengageFollowing } =
    useChatScroll(`group:${group.id}`, scrollSignal, { isStreaming: activeReplyCount > 0 });

  useLayoutEffect(() => {
    const pending = prependAnchorRef.current;
    const el = scrollRef.current;
    if (!pending || !el || loading) return;
    prependAnchorRef.current = null;
    const delta = el.scrollHeight - pending.prevHeight;
    if (delta > 0) {
      el.scrollTop = pending.prevTop + delta;
    }
  }, [loading, messages.length, scrollRef]);

  useEffect(() => {
    setMembersPopoverOpen(false);
    setBoundMentionRefs([]);
    setMentionTrigger(null);
    setSendError(null);
    dragDepthRef.current = 0;
    setDraggingFiles(false);
    prependAnchorRef.current = null;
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

  const botByRef = useMemo(() => {
    const map = new Map<string, HostBotDto>();
    for (const bot of bots) {
      map.set(botRefForHostBot(bot, localDeviceId), bot);
    }
    return map;
  }, [bots, localDeviceId]);

  const mentionOptions = useMemo(
    () => buildGroupMentionOptions(bots, group.memberBotRefs, localDeviceId, localDeviceName),
    [bots, group.memberBotRefs, localDeviceId, localDeviceName],
  );

  const mentionByRef = useMemo(() => {
    const map = new Map<string, GroupMentionOption>();
    for (const opt of mentionOptions) map.set(opt.botRef, opt);
    return map;
  }, [mentionOptions]);

  const filteredMentions = useMemo(() => {
    if (!mentionTrigger) return [];
    return filterMentionOptions(mentionOptions, mentionTrigger.query);
  }, [mentionOptions, mentionTrigger]);

  const parsedDraftTargets = useMemo(
    () => extractMentionTargets(text, mentionOptions, boundMentionRefs),
    [boundMentionRefs, mentionOptions, text],
  );

  const applyMentionOption = (opt: GroupMentionOption) => {
    if (!mentionTrigger) return;
    const { nextText, nextCaret } = insertMentionToken(text, mentionTrigger, opt);
    setComposerText(composerKey, nextText);
    setBoundMentionRefs((prev) => (prev.includes(opt.botRef) ? prev : [...prev, opt.botRef]));
    setMentionTrigger(null);
    setMentionIndex(0);
    requestAnimationFrame(() => {
      const el = textareaRef.current;
      if (el) {
        el.focus();
        el.setSelectionRange(nextCaret, nextCaret);
      }
    });
  };

  const removeTargetedMember = (botRef: string) => {
    const opt = mentionByRef.get(botRef);
    setBoundMentionRefs((prev) => prev.filter((r) => r !== botRef));
    if (!opt) return;
    const escaped = opt.mentionHandle.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
    const nextText = text
      .replace(new RegExp(`@${escaped}\\s*`, "gi"), "")
      .replace(/^\s+/, "");
    setComposerText(composerKey, nextText);
  };

  const handleLoadEarlier = () => {
    if (!client || loading) return;
    const el = scrollRef.current;
    if (el) {
      prependAnchorRef.current = { prevHeight: el.scrollHeight, prevTop: el.scrollTop };
    }
    disengageFollowing();
    void loadMoreMessages(client, group.id);
  };

  const convertAttachmentsAndSend = async (
    mode: "queue" | "steer",
    overrideText?: string,
    atts: ComposerAttachment[] = [],
  ): Promise<boolean> => {
    if (!client) return false;
    const rawText = (overrideText ?? useSessionStore.getState().composerTextBySession[composerKey] ?? "").trim();
    const quotePrefix = !overrideText && quotedText ? `> ${quotedText.replace(/\n/g, "\n> ")}\n\n` : "";
    const parsed = extractMentionTargets(rawText, mentionOptions, boundMentionRefs);

    const imgs: GroupMessageImageDto[] = [];
    const textBlocks: string[] = [];
    for (const att of atts) {
      if (att.isInlineImage && att.dataBase64) {
        imgs.push({ data: att.dataBase64, mimeType: att.mimeType, name: att.name });
        continue;
      }
      if (
        (att.kind === "text" || att.mimeType.startsWith("text/")) &&
        att.file &&
        att.size <= MAX_GROUP_INLINE_TEXT_BYTES
      ) {
        try {
          const content = await att.file.text();
          textBlocks.push(`<attached_file name="${att.name}">\n${content}\n</attached_file>`);
          continue;
        } catch {
          // fall through to unsupported error
        }
      }
      setSendError(t("group.unsupportedAttachment", { name: att.name }));
      return false;
    }

    const combinedBody = [quotePrefix + parsed.cleanText, ...textBlocks]
      .filter((s) => s.trim().length > 0)
      .join("\n\n")
      .trim();
    if (!combinedBody && imgs.length === 0) return false;

    setSendError(null);
    try {
      await sendMessage(
        client,
        group.id,
        combinedBody,
        parsed.targetBotRefs,
        imgs.slice(0, 6),
        mode,
      );
      if (!overrideText) {
        setComposerText(composerKey, "");
        if (quotedText) setQuotedText(composerKey, null);
        setBoundMentionRefs([]);
        setMentionTrigger(null);
      }
      snapToBottom();
      return true;
    } catch (err) {
      setSendError(err instanceof Error ? err.message : String(err));
      return false;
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
    <div
      className="relative flex min-h-0 min-w-0 flex-1 flex-col"
      onDragEnter={(e) => {
        if (group.memberBotRefs.length === 0 || !Array.from(e.dataTransfer.types).includes("Files")) {
          return;
        }
        e.preventDefault();
        dragDepthRef.current += 1;
        setDraggingFiles(true);
      }}
      onDragOver={(e) => {
        if (group.memberBotRefs.length === 0 || !Array.from(e.dataTransfer.types).includes("Files")) {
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
        if (group.memberBotRefs.length === 0) return;
        const files = e.dataTransfer.files;
        if (files && files.length > 0) {
          e.preventDefault();
          attachFilesRef.current?.(files);
        }
      }}
    >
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

      <div className="relative min-h-0 flex-1">
        <div
          ref={scrollRef}
          className="h-full overflow-y-auto px-5 py-4"
        >
          <div ref={contentRef} className="mx-auto flex w-full max-w-[780px] flex-col gap-5">
            {hasMore && (
              <div className="flex justify-center">
                <button
                  type="button"
                  disabled={loading}
                  onClick={handleLoadEarlier}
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
                            onStopReply={() => {
                              if (!client) return;
                              setSendError(null);
                              void stopGroup(client, group.id, {
                                botRef: reply.botRef,
                                messageId: msg.id,
                                cancelQueued: false,
                              }).catch((err) => {
                                setSendError(
                                  err instanceof Error ? err.message : t("chat.failedGeneric"),
                                );
                              });
                            }}
                            onPromoteQueued={() => {
                              if (!client) return;
                              setSendError(null);
                              void promoteQueuedReply(client, group.id, msg.id, reply.botRef).catch(
                                (err) => {
                                  setSendError(
                                    err instanceof Error ? err.message : t("chat.failedGeneric"),
                                  );
                                },
                              );
                            }}
                            onCancelQueued={() => {
                              if (!client) return;
                              setSendError(null);
                              void cancelQueuedReply(client, group.id, msg.id, reply.botRef).catch(
                                (err) => {
                                  setSendError(
                                    err instanceof Error ? err.message : t("chat.failedGeneric"),
                                  );
                                },
                              );
                            }}
                            onQuote={(quoteSnippet) => {
                              setQuotedText(composerKey, quoteSnippet);
                              textareaRef.current?.focus();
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
          </div>
        </div>

        {showJumpToBottom && (
          <button
            type="button"
            onClick={snapToBottom}
            aria-label={t("chat.jumpBottom")}
            title={t("chat.jumpBottom")}
            className="absolute bottom-3 left-1/2 z-20 flex h-8 w-8 -translate-x-1/2 items-center justify-center rounded-full transition-transform duration-150 hover:scale-105 motion-safe:active:scale-[0.95]"
            style={{
              background: "var(--pi-canvas)",
              border: "1px solid var(--pi-canvas-border)",
              boxShadow: "var(--pi-composer-shadow)",
              color: "var(--pi-ink)",
            }}
          >
            <BrandIcon name="navigation/chevron_down" size={16} />
          </button>
        )}
      </div>

      {sendError && (
        <div
          className="mx-auto mb-1 flex w-full max-w-[760px] items-center justify-between gap-2 px-5 text-[12px]"
          style={{ color: "var(--pi-danger)" }}
        >
          <span className="truncate">{sendError}</span>
          <button
            type="button"
            onClick={() => setSendError(null)}
            className="shrink-0 opacity-75 hover:opacity-100"
          >
            <BrandIcon name="navigation/close" size={12} />
          </button>
        </div>
      )}

      <Composer
        dark={dark}
        sessionId={composerKey}
        providers={EMPTY_PROVIDERS}
        currentModel=""
        currentThinking="off"
        allowFolderAttach={false}
        allowAttachments
        allowSlashMenu={false}
        showModelPicker={false}
        disabled={group.memberBotRefs.length === 0}
        isStreamingOverride={activeReplyCount > 0}
        stopBadgeCount={activeReplyCount}
        placeholderOverride={
          group.memberBotRefs.length === 0
            ? t("group.emptyMembers")
            : t("group.composerPlaceholder")
        }
        sendKey={sendKeyMode}
        sendWhileRunning="queue"
        primaryActionWhileStreaming="queue"
        textareaRefExternal={textareaRef}
        attachFilesRef={attachFilesRef}
        onSnapToBottom={snapToBottom}
        onCaretChange={(nextVal, caret) => {
          setMentionTrigger(detectMentionTrigger(nextVal, caret, mentionOptions));
          setMentionIndex(0);
        }}
        onTextareaKeyDown={(e) => {
          if (mentionTrigger && filteredMentions.length > 0) {
            if (e.key === "ArrowDown") {
              e.preventDefault();
              setMentionIndex((i) => (i + 1) % filteredMentions.length);
              return true;
            }
            if (e.key === "ArrowUp") {
              e.preventDefault();
              setMentionIndex((i) => (i - 1 + filteredMentions.length) % filteredMentions.length);
              return true;
            }
            if (e.key === "Enter" || e.key === "Tab") {
              e.preventDefault();
              applyMentionOption(filteredMentions[mentionIndex] ?? filteredMentions[0]);
              return true;
            }
            if (e.key === "Escape") {
              e.preventDefault();
              setMentionTrigger(null);
              return true;
            }
          }
          return false;
        }}
        overlayMenu={
          mentionTrigger && filteredMentions.length > 0 ? (
            <div
              className="pi-popover absolute bottom-full left-0 z-30 mb-2 max-h-52 w-72 overflow-y-auto p-1.5"
            >
              {filteredMentions.map((opt, idx) => (
                <button
                  key={opt.botRef}
                  type="button"
                  onMouseDown={(e) => {
                    e.preventDefault();
                    applyMentionOption(opt);
                  }}
                  className="flex w-full items-center gap-2 rounded-[8px] px-2.5 py-1.5 text-left text-[12.5px]"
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
          ) : null
        }
        topSlot={
          <div className="mb-1.5 space-y-1">
            {queuedItems.length > 0 && (
              <div
                className="rounded-[10px] px-3 py-1.5"
                style={{
                  background: "var(--pi-wash)",
                  border: "0.5px solid var(--pi-hairline)",
                }}
              >
                <button
                  type="button"
                  onClick={() => setQueueTrayOpen((o) => !o)}
                  className="flex w-full items-center justify-between text-[12px] font-medium"
                  style={{ color: "var(--pi-ink-secondary)" }}
                >
                  <span>{t("group.queueTrayTitle", { count: queuedItems.length })}</span>
                  <span style={{ color: "var(--pi-ink-tertiary)" }}>
                    {queueTrayOpen ? "▾" : "▸"}
                  </span>
                </button>
                {queueTrayOpen && (
                  <div className="mt-1.5 max-h-36 space-y-1 overflow-y-auto">
                    {queuedItems.map(({ msg, reply }) => (
                      <div
                        key={`${msg.id}:${reply.botRef}`}
                        className="flex items-center gap-2 rounded-[7px] px-2 py-1 text-[11.5px]"
                        style={{ background: "var(--pi-surface)", color: "var(--pi-ink)" }}
                      >
                        <span className="shrink-0 font-medium" style={{ color: "var(--pi-accent)" }}>
                          @{reply.botName}
                        </span>
                        <span
                          className="min-w-0 flex-1 truncate"
                          style={{ color: "var(--pi-ink-secondary)" }}
                        >
                          {msg.text || t("group.imagePlaceholder")}
                        </span>
                        <button
                          type="button"
                          onClick={() =>
                            client && void promoteQueuedReply(client, group.id, msg.id, reply.botRef)
                          }
                          className="shrink-0 rounded px-1.5 py-0.5 font-medium hover:bg-[var(--pi-hover)]"
                          style={{ color: "var(--pi-accent)" }}
                        >
                          {t("group.queuePromote")}
                        </button>
                        <button
                          type="button"
                          onClick={() => {
                            if (!client) return;
                            void cancelQueuedReply(client, group.id, msg.id, reply.botRef).then(() => {
                              if (msg.text) setComposerText(composerKey, msg.text);
                              textareaRef.current?.focus();
                            });
                          }}
                          className="shrink-0 rounded px-1.5 py-0.5 hover:bg-[var(--pi-hover)]"
                          style={{ color: "var(--pi-ink-secondary)" }}
                        >
                          {t("group.queueEditBack")}
                        </button>
                        <button
                          type="button"
                          onClick={() =>
                            client && void cancelQueuedReply(client, group.id, msg.id, reply.botRef)
                          }
                          className="shrink-0 rounded px-1.5 py-0.5 hover:bg-[var(--pi-hover)]"
                          style={{ color: "var(--pi-ink-tertiary)" }}
                        >
                          {t("group.queueCancel")}
                        </button>
                      </div>
                    ))}
                  </div>
                )}
              </div>
            )}

            {group.memberBotRefs.length > 0 && (
              <div className="flex flex-wrap items-center gap-x-2 gap-y-1 px-1 text-[11.5px]">
                {parsedDraftTargets.isBroadcast ? (
                  <span style={{ color: "var(--pi-ink-tertiary)" }}>
                    {t("group.targetAll", { count: group.memberBotRefs.length })}
                  </span>
                ) : (
                  parsedDraftTargets.targetBotRefs.map((ref) => {
                    const opt = mentionByRef.get(ref);
                    const fallbackLabel = ref.split(":").slice(2).join(":") || ref;
                    return (
                      <span
                        key={ref}
                        className="inline-flex items-center gap-1"
                        style={{ color: "var(--pi-accent)" }}
                      >
                        <span>@{opt?.mentionHandle ?? fallbackLabel}</span>
                        <button
                          type="button"
                          onClick={() => removeTargetedMember(ref)}
                          className="opacity-70 hover:opacity-100"
                          aria-label={t("common.close")}
                        >
                          ×
                        </button>
                      </span>
                    );
                  })
                )}
              </div>
            )}
          </div>
        }
        onModelChange={() => undefined}
        onOpenProvidersSettings={() => undefined}
        onSend={(overrideText, atts) => convertAttachmentsAndSend("queue", overrideText, atts)}
        onSendSteer={(overrideText, atts) => convertAttachmentsAndSend("steer", overrideText, atts)}
        onStop={() => {
          if (!client) return;
          void stopGroup(client, group.id, { cancelQueued: false }).catch((err) => {
            setSendError(err instanceof Error ? err.message : t("chat.failedGeneric"));
          });
        }}
      />

      {draggingFiles && group.memberBotRefs.length > 0 && (
        <div
          className="pointer-events-none absolute inset-3 z-40 flex items-center justify-center rounded-[18px] border-2 border-dashed"
          style={{
            borderColor: "var(--pi-accent)",
            background: "var(--pi-accent-soft)",
            color: "var(--pi-accent)",
          }}
        >
          <span className="text-[14px] font-medium">{t("chat.attach")}</span>
        </div>
      )}
    </div>
  );
}

import { memo, type MutableRefObject, type ReactNode, useEffect, useMemo, useRef, useState } from "react";
import { classifyAttachmentKind, formatAttachmentSize } from "../../api/mappers";
import type {
  BrowserElementComment,
  ComposerAttachment,
  HostProviderDto,
  HostQueuedInputDto,
  HostSlashCommandDto,
  ThinkingLevel,
} from "../../api/types";
import { useI18n } from "../../i18n";
import { pickWorkspaceDirectory } from "../../platform/bridge";
import { useConnectionStore } from "../../stores/connectionStore";
import { useSessionStore } from "../../stores/sessionStore";
import { useStreamStore } from "../../stores/streamStore";
import { DropdownItem, DropdownMenu, IconButton, Popover } from "../../ui";
import { BrandIcon } from "../shared/BrandAssets";
import { ModelPicker } from "./ModelPicker";

const EMPTY_ELEMENT_COMMENTS: BrowserElementComment[] = [];

function formatElementCommentsForPrompt(comments: BrowserElementComment[]): string {
  if (comments.length === 0) return "";
  const first = comments[0];
  const safeUrl = first.url.replace(/"/g, "&quot;");
  const safeTitle = first.title.replace(/"/g, "&quot;");
  const openTag = safeTitle
    ? `<browser_comments url="${safeUrl}" title="${safeTitle}">`
    : `<browser_comments url="${safeUrl}">`;

  let imgIdx = 0;
  const sections = comments.map((item) => {
    const lines = ["Selection:"];
    const snippet = item.text ? ` ${item.text}` : "";
    lines.push(`>[Element: ${item.selector}]${snippet}`);
    if (item.screenshotBase64) {
      lines.push(`>Image: ${imgIdx++}`);
    }
    if (item.comment) {
      lines.push(`Comment: "${item.comment}"`);
    }
    return lines.join("\n");
  });

  return `${openTag}\n${sections.join("\n\n")}\n</browser_comments>`;
}

const MAX_ATTACHMENT_COUNT = 20;
const MAX_ATTACHMENT_BYTES = 100 * 1024 * 1024;
const MAX_INLINE_IMAGE_BYTES = 10 * 1024 * 1024;
const INLINE_IMAGE_MIMES = new Set(["image/png", "image/jpeg", "image/webp", "image/gif"]);

type AttachmentReadResult =
  | { attachment: ComposerAttachment }
  | { error: "too_large" | "read_failed" };

function readFileAsComposerAttachment(file: File): Promise<AttachmentReadResult> {
  if (file.size > MAX_ATTACHMENT_BYTES) return Promise.resolve({ error: "too_large" });
  const mimeType = file.type || "application/octet-stream";
  const kind = classifyAttachmentKind(mimeType, file.name);
  const isInlineImage =
    INLINE_IMAGE_MIMES.has(mimeType.toLowerCase()) && file.size <= MAX_INLINE_IMAGE_BYTES;
  const id = `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;

  if (!isInlineImage) {
    return Promise.resolve({
      attachment: {
        id,
        name: file.name || "attachment",
        mimeType,
        size: file.size,
        kind,
        isInlineImage: false,
        file,
        previewUrl: kind === "image" ? URL.createObjectURL(file) : undefined,
      },
    });
  }

  return new Promise((resolve) => {
    const reader = new FileReader();
    reader.onload = () => {
      const result = typeof reader.result === "string" ? reader.result : "";
      const comma = result.indexOf(",");
      const dataBase64 = comma >= 0 ? result.slice(comma + 1) : "";
      resolve({
        attachment: {
          id,
          name: file.name || "attachment",
          mimeType,
          size: file.size,
          kind,
          isInlineImage: true,
          dataBase64,
          file,
          previewUrl: result,
        },
      });
    };
    reader.onerror = () => resolve({ error: "read_failed" });
    reader.readAsDataURL(file);
  });
}

function folderDisplayName(folderPath: string): string {
  const clean = folderPath.replace(/[\\/]+$/, "");
  const parts = clean.split(/[\\/]/);
  return parts[parts.length - 1] || folderPath;
}

export const Composer = memo(function Composer({
  dark,
  variant = "docked",
  sessionId,
  controlledValue,
  onControlledValueChange,
  queuedInputs,
  providers,
  slashCommands = [],
  currentModel,
  currentThinking,
  allowFolderAttach = true,
  allowAttachments = true,
  allowSlashMenu = true,
  showModelPicker = true,
  modelsLoading = false,
  modelsError = null,
  onRetryLoadModels,
  isRemote = false,
  remoteOffline = false,
  disabled = false,
  isBusy = false,
  isStreamingOverride,
  stopBadgeCount,
  placeholderOverride,
  sendKey,
  sendWhileRunning,
  primaryActionWhileStreaming = "steer",
  topSlot,
  overlayMenu,
  onCaretChange,
  onTextareaKeyDown,
  textareaRefExternal,
  onModelChange,
  onOpenProvidersSettings,
  onSend,
  onSendFollowUp,
  onSendSteer,
  onStop,
  onRemoveQueued,
  onPromoteQueued,
  onSnapToBottom,
  attachFilesRef,
}: {
  dark: boolean;
  variant?: "hero" | "docked";
  sessionId: string;
  controlledValue?: string;
  onControlledValueChange?: (value: string) => void;
  queuedInputs?: HostQueuedInputDto[];
  providers: HostProviderDto[];
  slashCommands?: HostSlashCommandDto[];
  currentModel: string;
  currentThinking: ThinkingLevel;
  allowFolderAttach?: boolean;
  allowAttachments?: boolean;
  allowSlashMenu?: boolean;
  showModelPicker?: boolean;
  modelsLoading?: boolean;
  modelsError?: string | null;
  onRetryLoadModels?: () => void;
  isRemote?: boolean;
  remoteOffline?: boolean;
  disabled?: boolean;
  isBusy?: boolean;
  isStreamingOverride?: boolean;
  stopBadgeCount?: number;
  placeholderOverride?: string;
  sendKey: "enter" | "mod_enter";
  sendWhileRunning: "steer" | "queue";
  primaryActionWhileStreaming?: "steer" | "queue";
  topSlot?: ReactNode;
  overlayMenu?: ReactNode;
  onCaretChange?: (value: string, caret: number) => void;
  onTextareaKeyDown?: (e: React.KeyboardEvent<HTMLTextAreaElement>) => boolean | void;
  textareaRefExternal?: MutableRefObject<HTMLTextAreaElement | null>;
  onModelChange: (model: string, thinking: ThinkingLevel) => Promise<void> | void;
  onOpenProvidersSettings: () => void;
  onSend: (overrideText?: string, attachments?: ComposerAttachment[]) => Promise<boolean | void> | boolean | void;
  onSendFollowUp?: (overrideText?: string, attachments?: ComposerAttachment[]) => Promise<boolean | void> | boolean | void;
  onSendSteer?: (overrideText?: string, attachments?: ComposerAttachment[]) => Promise<boolean | void> | boolean | void;
  onStop: () => void;
  onRemoveQueued?: (kind: "steer" | "follow_up", text: string) => Promise<void>;
  onPromoteQueued?: (text: string) => Promise<void>;
  onSnapToBottom?: () => void;
  attachFilesRef?: MutableRefObject<((files: FileList | File[]) => void) | null>;
}) {
  const { t } = useI18n();
  const isElectron = useConnectionStore((s) => Boolean(s.desktopEnv?.isElectron));
  const storeText = useSessionStore((s) => s.composerTextBySession[sessionId] ?? "");
  const quotedText = useSessionStore((s) => s.quotedTextBySession[sessionId] ?? null);
  const elementComments =
    useSessionStore((s) => s.elementCommentsBySession[sessionId]) ?? EMPTY_ELEMENT_COMMENTS;
  const composerFocusTick = useSessionStore((s) => s.composerFocusTick);
  const setStoreComposerText = useSessionStore((s) => s.setComposerText);
  const setQuotedText = useSessionStore((s) => s.setQuotedText);
  const removeElementComment = useSessionStore((s) => s.removeElementComment);
  const clearElementComments = useSessionStore((s) => s.clearElementComments);
  const liveStreaming = useStreamStore((s) => Boolean(s.activeBySession[sessionId]?.streaming));

  const isControlled = controlledValue !== undefined && onControlledValueChange !== undefined;
  const composerText = isControlled ? controlledValue : storeText;
  const onComposerChange = (next: string) => {
    if (isControlled) {
      onControlledValueChange(next);
    } else {
      setStoreComposerText(sessionId, next);
    }
  };

  const effectiveDisabled = remoteOffline || disabled;
  const isStreaming = isStreamingOverride !== undefined ? isStreamingOverride : liveStreaming || isBusy;
  const onClearQuote = () => setQuotedText(sessionId, null);

  const [attachments, setAttachments] = useState<ComposerAttachment[]>([]);
  const [warning, setWarning] = useState<string | null>(null);
  const textareaRef = useRef<HTMLTextAreaElement | null>(null);
  const assignTextareaRef = (el: HTMLTextAreaElement | null) => {
    textareaRef.current = el;
    if (textareaRefExternal) textareaRefExternal.current = el;
  };
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const folderInputRef = useRef<HTMLInputElement | null>(null);
  const warningTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const historyRef = useRef<Record<string, string[]>>({});
  const historyIdxRef = useRef<number>(-1);
  const historyDraftRef = useRef<string>("");
  const sendingRef = useRef(false);
  const attachmentsCountRef = useRef(0);
  attachmentsCountRef.current = attachments.length;
  const pendingObjectUrlsRef = useRef<Set<string>>(new Set());

  const revokePendingObjectUrl = (url?: string) => {
    if (!url || !pendingObjectUrlsRef.current.has(url)) return;
    pendingObjectUrlsRef.current.delete(url);
    URL.revokeObjectURL(url);
  };

  const revokeAllPendingObjectUrls = () => {
    for (const url of pendingObjectUrlsRef.current) {
      URL.revokeObjectURL(url);
    }
    pendingObjectUrlsRef.current.clear();
  };

  useEffect(() => {
    revokeAllPendingObjectUrls();
    setAttachments([]);
    setWarning(null);
    historyIdxRef.current = -1;
    historyDraftRef.current = "";
    return () => {
      revokeAllPendingObjectUrls();
    };
  }, [sessionId]);

  useEffect(() => {
    if (effectiveDisabled || composerFocusTick === 0) return;
    requestAnimationFrame(() => {
      textareaRef.current?.focus();
    });
  }, [composerFocusTick, effectiveDisabled]);

  useEffect(() => {
    return () => {
      if (warningTimerRef.current !== null) clearTimeout(warningTimerRef.current);
    };
  }, []);

  useEffect(() => {
    if (typeof CSS !== "undefined" && CSS.supports("field-sizing", "content")) {
      return undefined;
    }
    const el = textareaRef.current;
    if (!el) return undefined;
    const raf = requestAnimationFrame(() => {
      el.style.height = "auto";
      el.style.height = `${Math.min(el.scrollHeight, 168)}px`;
    });
    return () => cancelAnimationFrame(raf);
  }, [composerText]);

  const allCommands = useMemo(() => {
    const seen = new Set<string>();
    const list: Array<{ command: string; description: string; insertOnly?: boolean }> = [];
    const push = (command: string, description: string, insertOnly = false) => {
      const key = command.toLowerCase();
      if (seen.has(key)) return;
      seen.add(key);
      list.push({ command, description, insertOnly });
    };
    push("/compact", t("usage.compactNow"));
    if (!isControlled && !isRemote) {
      push("/goal", t("slash.goalDesc"), true);
    }
    for (const c of slashCommands) {
      const cmd = c.name.startsWith("/") ? c.name : `/${c.name}`;
      if (isRemote && cmd.toLowerCase() === "/goal") continue;
      push(cmd, c.description || c.source, cmd === "/goal" || cmd.startsWith("/skill:"));
    }
    return list;
  }, [isControlled, isRemote, slashCommands, t]);

  const [slashIndex, setSlashIndex] = useState(0);
  const [slashDismissed, setSlashDismissed] = useState(false);

  const showSlashMenu =
    allowSlashMenu && !slashDismissed && composerText.startsWith("/") && !composerText.includes(" ");
  const filteredCommands = useMemo(() => {
    if (!showSlashMenu) return [];
    const needle = composerText.toLowerCase();
    return allCommands.filter((c) => c.command.toLowerCase().includes(needle)).slice(0, 8);
  }, [allCommands, composerText, showSlashMenu]);

  useEffect(() => {
    setSlashIndex(0);
    setSlashDismissed(false);
  }, [composerText]);

  const showWarning = (message: string) => {
    setWarning(message);
    if (warningTimerRef.current !== null) clearTimeout(warningTimerRef.current);
    warningTimerRef.current = setTimeout(() => setWarning(null), 3200);
  };

  const removeAttachment = (id: string) => {
    setAttachments((prev) => {
      const target = prev.find((x) => x.id === id);
      if (target?.previewUrl) revokePendingObjectUrl(target.previewUrl);
      return prev.filter((x) => x.id !== id);
    });
  };

  const appendFiles = async (fileList: FileList | File[]) => {
    const files = Array.from(fileList);
    if (files.length === 0) return;
    const remaining = Math.max(0, MAX_ATTACHMENT_COUNT - attachmentsCountRef.current);
    if (remaining === 0) {
      showWarning(t("chat.attachmentTooMany", { max: MAX_ATTACHMENT_COUNT }));
      return;
    }
    const overflowCount = files.length > remaining;
    const slice = files.slice(0, remaining);
    const results = await Promise.all(slice.map(readFileAsComposerAttachment));
    const loaded: ComposerAttachment[] = [];
    let hasTooLarge = false;
    for (const res of results) {
      if ("attachment" in res) {
        if (res.attachment.previewUrl?.startsWith("blob:")) {
          pendingObjectUrlsRef.current.add(res.attachment.previewUrl);
        }
        loaded.push(res.attachment);
      } else if (res.error === "too_large") {
        hasTooLarge = true;
      }
    }
    if (hasTooLarge && overflowCount) {
      showWarning(
        `${t("chat.attachmentTooMany", { max: MAX_ATTACHMENT_COUNT })} · ${t("chat.attachmentTooLarge")}`,
      );
    } else if (hasTooLarge) {
      showWarning(t("chat.attachmentTooLarge"));
    } else if (overflowCount) {
      showWarning(t("chat.attachmentTooMany", { max: MAX_ATTACHMENT_COUNT }));
    }
    if (loaded.length > 0) {
      setAttachments((prev) => [...prev, ...loaded].slice(0, MAX_ATTACHMENT_COUNT));
    }
  };

  const handleAttachFolder = async () => {
    if (isElectron) {
      const picked = await pickWorkspaceDirectory();
      if (!picked) return;
      if (attachmentsCountRef.current >= MAX_ATTACHMENT_COUNT) {
        showWarning(t("chat.attachmentTooMany", { max: MAX_ATTACHMENT_COUNT }));
        return;
      }
      setAttachments((prev) => {
        if (prev.some((x) => x.kind === "folder" && x.folderPath === picked)) return prev;
        const folderAtt: ComposerAttachment = {
          id: `folder-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`,
          name: folderDisplayName(picked),
          mimeType: "inode/directory",
          size: 0,
          kind: "folder",
          isInlineImage: false,
          folderPath: picked,
        };
        return [...prev, folderAtt].slice(0, MAX_ATTACHMENT_COUNT);
      });
      return;
    }
    folderInputRef.current?.click();
  };

  const appendFilesRef = useRef(appendFiles);
  appendFilesRef.current = appendFiles;

  useEffect(() => {
    if (!attachFilesRef) return undefined;
    attachFilesRef.current = (files) => {
      void appendFilesRef.current(files);
    };
    return () => {
      attachFilesRef.current = null;
    };
  }, [attachFilesRef]);

  const triggerSend = async (overrideText?: string, modeArg: boolean | "steer" = false) => {
    if (sendingRef.current) return;
    const hasElementComments = !overrideText && elementComments.length > 0;
    const commentImageAttachments: ComposerAttachment[] = hasElementComments
      ? elementComments
          .filter((item) => Boolean(item.screenshotBase64))
          .map((item, idx) => ({
            id: `el-img-${item.id}`,
            name: `element-${idx + 1}.png`,
            mimeType: item.screenshotMimeType,
            size: Math.round((item.screenshotBase64.length * 3) / 4),
            kind: "image",
            isInlineImage: true,
            dataBase64: item.screenshotBase64,
            previewUrl: `data:${item.screenshotMimeType};base64,${item.screenshotBase64}`,
          }))
      : [];
    const files = overrideText ? [] : [...commentImageAttachments, ...attachments];
    const baseText = (overrideText ?? composerText).trim();
    const commentBlock = hasElementComments ? formatElementCommentsForPrompt(elementComments) : "";
    const textToSend = commentBlock
      ? baseText
        ? `${commentBlock}\n\n${baseText}`
        : commentBlock
      : baseText;

    if (!textToSend && files.length === 0) return;
    if (!overrideText && baseText) {
      const prevHist = historyRef.current[sessionId] ?? [];
      if (prevHist[prevHist.length - 1] !== baseText) {
        historyRef.current[sessionId] = [...prevHist.slice(-49), baseText];
      }
      historyIdxRef.current = -1;
      historyDraftRef.current = "";
    }
    onSnapToBottom?.();
    sendingRef.current = true;
    try {
      const sendOverride = overrideText ?? (hasElementComments ? textToSend : undefined);
      const ok =
        modeArg === "steer" && onSendSteer
          ? await onSendSteer(sendOverride, files)
          : modeArg === true && onSendFollowUp
            ? await onSendFollowUp(sendOverride, files)
            : await onSend(sendOverride, files);
      if (ok !== false && !overrideText) {
        for (const f of attachments) {
          if (f.previewUrl) pendingObjectUrlsRef.current.delete(f.previewUrl);
        }
        setAttachments([]);
        if (hasElementComments) {
          onComposerChange("");
          if (!isControlled && quotedText) onClearQuote();
          clearElementComments(sessionId);
        }
      }
    } finally {
      sendingRef.current = false;
    }
  };

  const canSend =
    (composerText.trim().length > 0 || attachments.length > 0 || elementComments.length > 0) &&
    !effectiveDisabled;
  const isHero = variant === "hero";

  return (
    <div className={isHero ? "w-full" : "pi-chat-gutter shrink-0 pt-1 pb-4"}>
      <div className={`relative mx-auto w-full ${isHero ? "max-w-[680px]" : "max-w-[760px]"}`}>
        {overlayMenu}
        {topSlot}
        {!topSlot && queuedInputs && queuedInputs.length > 0 && (
          <div className="mb-2 space-y-1">
            {queuedInputs.map((q, idx) => (
              <div
                key={`${q.kind}:${idx}:${q.text}`}
                className="flex items-center gap-2 rounded-[10px] px-3 py-1.5 text-[12px]"
                style={{
                  background: "var(--pi-wash)",
                  border: "0.5px solid var(--pi-hairline)",
                  color: "var(--pi-ink-secondary)",
                }}
              >
                <span className="min-w-0 flex-1 truncate">{q.text}</span>
                {onPromoteQueued && (
                  <button
                    type="button"
                    onClick={() => void onPromoteQueued(q.text)}
                    aria-label={t("chat.steerTag")}
                    className="rounded px-1.5 py-0.5 hover:bg-[var(--pi-hover)]"
                    style={{ color: "var(--pi-accent)" }}
                  >
                    ↑
                  </button>
                )}
                {onRemoveQueued && (
                  <button
                    type="button"
                    onClick={() => void onRemoveQueued(q.kind, q.text)}
                    aria-label={t("common.close")}
                    className="rounded px-1.5 py-0.5 hover:bg-[var(--pi-hover)]"
                  >
                    ×
                  </button>
                )}
              </div>
            ))}
          </div>
        )}
        {showSlashMenu && filteredCommands.length > 0 && (
          <div className="pi-popover absolute right-0 bottom-full left-0 z-30 mb-2 max-h-[240px] overflow-y-auto p-1.5">
            {filteredCommands.map((cmd, idx) => (
              <button
                key={cmd.command}
                type="button"
                onClick={() => {
                  if (cmd.insertOnly) {
                    onComposerChange(`${cmd.command} `);
                    textareaRef.current?.focus();
                  } else {
                    onComposerChange("");
                    triggerSend(cmd.command);
                  }
                }}
                className="flex w-full items-center justify-between gap-3 rounded-[10px] px-3 py-1.5 text-left text-[13px] transition-colors hover:bg-[var(--pi-hover)]"
                style={{
                  background: idx === slashIndex ? "var(--pi-wash)" : "transparent",
                }}
              >
                <span
                  className="shrink-0 font-medium"
                  style={{ fontFamily: "var(--pi-font-mono)", color: "var(--pi-ink)" }}
                >
                  {cmd.command}
                </span>
                <span className="truncate text-[12px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                  {cmd.description}
                </span>
              </button>
            ))}
          </div>
        )}

        <div
          data-ui-id="Composer"
          className="pi-composer-shell px-3.5 pt-2.5 pb-2"
          data-streaming={isStreaming ? "true" : "false"}
        >
          {!isControlled && quotedText && (
            <div
              className="mb-2 flex items-center justify-between gap-2 rounded-[9px] px-3 py-1.5 text-[12px]"
              style={{ background: "var(--pi-wash)", color: "var(--pi-ink-secondary)" }}
            >
              <span className="truncate">{t("chat.quotedPrefix", { text: quotedText })}</span>
              <button type="button" onClick={onClearQuote} aria-label={t("chat.clearQuote")}>
                <BrandIcon name="navigation/close" size={13.5} />
              </button>
            </div>
          )}

          {(attachments.length > 0 || elementComments.length > 0) && (
            <div className="mb-2 flex flex-wrap items-center gap-2">
              {attachments.map((att) =>
                att.previewUrl ? (
                  <div
                    key={att.id}
                    className="relative h-13 w-13 overflow-hidden rounded-[9px]"
                    style={{ border: "1px solid var(--pi-border-subtle)", boxShadow: "var(--pi-input-shadow)" }}
                  >
                    <img src={att.previewUrl} alt={att.name} className="h-full w-full object-cover" />
                    <button
                      type="button"
                      onClick={() => removeAttachment(att.id)}
                      aria-label={t("chat.removeAttachment")}
                      className="absolute top-1 right-1 flex h-4 w-4 items-center justify-center rounded-full bg-black/65 text-white"
                    >
                      <BrandIcon name="navigation/close" size={10} />
                    </button>
                  </div>
                ) : (
                  <div
                    key={att.id}
                    title={att.folderPath || att.name}
                    className="inline-flex h-9 max-w-[240px] items-center gap-2 rounded-[9px] px-2.5 text-[12px]"
                    style={{
                      background: "var(--pi-wash)",
                      border: "1px solid var(--pi-border-subtle)",
                      color: "var(--pi-ink)",
                    }}
                  >
                    {att.kind === "folder" ? (
                      <BrandIcon name="file/folder_closed" size={14} className="shrink-0" style={{ color: "var(--pi-accent)" }} />
                    ) : att.kind === "text" ? (
                      <BrandIcon name="file/plain" size={14} className="shrink-0" />
                    ) : (
                      <BrandIcon name="file/attachment" size={14} className="shrink-0" />
                    )}
                    <div className="min-w-0">
                      <div className="truncate font-medium">{att.name}</div>
                      {att.kind === "folder" ? (
                        <div className="truncate text-[10.5px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                          {isRemote ? t("chat.folderRemoteHint") : att.folderPath}
                        </div>
                      ) : (
                        <div className="text-[10.5px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                          {formatAttachmentSize(att.size)}
                        </div>
                      )}
                    </div>
                    <button
                      type="button"
                      onClick={() => removeAttachment(att.id)}
                      aria-label={t("chat.removeAttachment")}
                      className="flex h-5 w-5 shrink-0 items-center justify-center rounded-full hover:bg-[var(--pi-hover)]"
                    >
                      <BrandIcon name="navigation/close" size={11} />
                    </button>
                  </div>
                ),
              )}

              {elementComments.map((item) =>
                item.screenshotBase64 ? (
                  <div
                    key={item.id}
                    title={item.comment || item.selector}
                    className="relative h-12 w-12 overflow-hidden rounded-[8px]"
                    style={{
                      background: "var(--pi-paper)",
                      boxShadow: "0 0 0 1px var(--pi-canvas-border)",
                    }}
                  >
                    <img
                      src={`data:${item.screenshotMimeType};base64,${item.screenshotBase64}`}
                      alt={item.selector}
                      className="h-full w-full object-cover"
                    />
                    <button
                      type="button"
                      onClick={() => removeElementComment(sessionId, item.id)}
                      aria-label={t("chat.removeAttachment")}
                      className="absolute top-0.5 right-0.5 flex h-4 w-4 items-center justify-center rounded-full bg-black/65 text-white"
                    >
                      <BrandIcon name="navigation/close" size={9.5} />
                    </button>
                  </div>
                ) : null,
              )}

              {elementComments.length > 0 && (
                <Popover
                  side="top"
                  align="start"
                  className="w-[340px] max-w-[90vw] p-3"
                  trigger={
                    <button
                      type="button"
                      className="inline-flex h-8 items-center gap-1.5 rounded-[8px] px-2.5 text-[12px] font-medium transition-colors hover:bg-[var(--pi-hover)]"
                      style={{
                        background: "var(--pi-accent-soft)",
                        color: "var(--pi-accent)",
                      }}
                    >
                      <BrandIcon name="chat/unread" size={13.5} />
                      <span>
                        {t("browser.elementCommentsCount", { count: elementComments.length })}
                      </span>
                    </button>
                  }
                >
                  <div className="space-y-2.5">
                    <div className="flex items-center justify-between gap-2">
                      <span
                        className="truncate text-[12.5px] font-semibold"
                        style={{ color: "var(--pi-ink)" }}
                      >
                        {elementComments[0]?.title || elementComments[0]?.url}
                      </span>
                      <button
                        type="button"
                        onClick={() => clearElementComments(sessionId)}
                        className="shrink-0 text-[11.5px] hover:underline"
                        style={{ color: "var(--pi-ink-tertiary)" }}
                      >
                        {t("browser.clearElementComments")}
                      </button>
                    </div>
                    <div className="max-h-[260px] space-y-2 overflow-y-auto">
                      {elementComments.map((item) => (
                        <div
                          key={item.id}
                          className="space-y-1.5 rounded-[9px] p-2.5"
                          style={{ background: "var(--pi-paper)" }}
                        >
                          <div className="flex items-start justify-between gap-2">
                            <div
                              className="min-w-0 flex-1 border-l-2 pl-2 text-[11.5px] leading-[1.45]"
                              style={{
                                borderColor: "var(--pi-canvas-border)",
                                color: "var(--pi-ink-secondary)",
                              }}
                            >
                              <div className="truncate font-mono text-[10.5px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                                {item.selector}
                              </div>
                              {item.text && <div className="line-clamp-2">{item.text}</div>}
                            </div>
                            <button
                              type="button"
                              onClick={() => removeElementComment(sessionId, item.id)}
                              aria-label={t("chat.removeAttachment")}
                              className="flex h-5 w-5 shrink-0 items-center justify-center rounded hover:bg-[var(--pi-hover)]"
                              style={{ color: "var(--pi-ink-tertiary)" }}
                            >
                              <BrandIcon name="navigation/close" size={11} />
                            </button>
                          </div>
                          {item.screenshotBase64 && (
                            <img
                              src={`data:${item.screenshotMimeType};base64,${item.screenshotBase64}`}
                              alt={item.selector}
                              className="max-h-[84px] w-full rounded-[6px] object-contain"
                              style={{ background: "var(--pi-canvas)" }}
                            />
                          )}
                          {item.comment && (
                            <div className="text-[12.5px] leading-[1.45]" style={{ color: "var(--pi-ink)" }}>
                              {item.comment}
                            </div>
                          )}
                        </div>
                      ))}
                    </div>
                  </div>
                </Popover>
              )}
            </div>
          )}

          {warning && (
            <div className="mb-2 text-[12px]" style={{ color: "var(--pi-danger)" }}>
              {warning}
            </div>
          )}

          <input
            ref={fileInputRef}
            type="file"
            multiple
            className="hidden"
            onChange={(e) => {
              if (e.target.files?.length) void appendFiles(e.target.files);
              e.target.value = "";
            }}
          />
          <input
            ref={folderInputRef}
            type="file"
            multiple
            {...({ webkitdirectory: "" } as Record<string, string>)}
            className="hidden"
            onChange={(e) => {
              if (e.target.files?.length) void appendFiles(e.target.files);
              e.target.value = "";
            }}
          />

          <textarea
            ref={assignTextareaRef}
            rows={isHero ? 2 : 1}
            disabled={effectiveDisabled}
            value={composerText}
            onChange={(e) => {
              onComposerChange(e.target.value);
              onCaretChange?.(e.target.value, e.target.selectionStart ?? e.target.value.length);
            }}
            onClick={(e) => {
              const target = e.target as HTMLTextAreaElement;
              onCaretChange?.(target.value, target.selectionStart ?? target.value.length);
            }}
            onKeyUp={(e) => {
              if (e.key === "ArrowLeft" || e.key === "ArrowRight" || e.key === "Home" || e.key === "End") {
                const target = e.target as HTMLTextAreaElement;
                onCaretChange?.(target.value, target.selectionStart ?? target.value.length);
              }
            }}
            onPaste={(e) => {
              const files = Array.from(e.clipboardData?.files ?? []);
              if (files.length > 0) {
                e.preventDefault();
                void appendFiles(files);
              }
            }}
            onKeyDown={(e) => {
              if (e.nativeEvent.isComposing || e.keyCode === 229) return;
              if (onTextareaKeyDown?.(e) === true) return;
              if (e.key === "Escape") {
                if (showSlashMenu && filteredCommands.length > 0) {
                  e.preventDefault();
                  setSlashDismissed(true);
                  return;
                }
                if (!isControlled && quotedText) {
                  e.preventDefault();
                  onClearQuote();
                  return;
                }
                textareaRef.current?.blur();
                return;
              }
              if (showSlashMenu && filteredCommands.length > 0) {
                if (e.key === "ArrowDown") {
                  e.preventDefault();
                  setSlashIndex((i) => (i + 1) % filteredCommands.length);
                  return;
                }
                if (e.key === "ArrowUp") {
                  e.preventDefault();
                  setSlashIndex((i) => (i - 1 + filteredCommands.length) % filteredCommands.length);
                  return;
                }
                if (e.key === "Tab" || (e.key === "Enter" && !e.shiftKey)) {
                  e.preventDefault();
                  const chosen = filteredCommands[slashIndex] ?? filteredCommands[0];
                  if (chosen) {
                    if (chosen.insertOnly) {
                      onComposerChange(`${chosen.command} `);
                    } else {
                      onComposerChange("");
                      triggerSend(chosen.command);
                    }
                  }
                  return;
                }
              }
              const hist = historyRef.current[sessionId] ?? [];
              const el = textareaRef.current;
              if (
                hist.length > 0 &&
                el &&
                !e.shiftKey &&
                !e.metaKey &&
                !e.ctrlKey &&
                !e.altKey
              ) {
                if (e.key === "ArrowUp" && el.selectionStart === 0 && el.selectionEnd === 0) {
                  e.preventDefault();
                  if (historyIdxRef.current < 0) {
                    historyDraftRef.current = composerText;
                    historyIdxRef.current = hist.length - 1;
                  } else if (historyIdxRef.current > 0) {
                    historyIdxRef.current -= 1;
                  }
                  onComposerChange(hist[historyIdxRef.current] ?? "");
                  return;
                }
                if (
                  e.key === "ArrowDown" &&
                  historyIdxRef.current >= 0 &&
                  el.selectionStart === composerText.length
                ) {
                  e.preventDefault();
                  if (historyIdxRef.current < hist.length - 1) {
                    historyIdxRef.current += 1;
                    onComposerChange(hist[historyIdxRef.current] ?? "");
                  } else {
                    historyIdxRef.current = -1;
                    onComposerChange(historyDraftRef.current);
                  }
                  return;
                }
              }
              if (sendKey === "mod_enter") {
                if (e.key === "Enter" && (e.metaKey || e.ctrlKey)) {
                  e.preventDefault();
                  triggerSend();
                }
              } else if (e.key === "Enter" && !e.shiftKey) {
                e.preventDefault();
                triggerSend();
              }
            }}
            placeholder={
              placeholderOverride ??
              (isStreaming
                ? sendWhileRunning === "queue"
                  ? t("chat.placeholderQueue")
                  : t("chat.placeholderStreaming")
                : sendKey === "mod_enter"
                  ? t("chat.placeholderModEnter")
                  : t("chat.placeholder"))
            }
            className={`pi-composer-textarea pi-field-auto max-h-[168px] w-full resize-none bg-transparent px-1 py-1 text-[14px] leading-[1.55] placeholder:opacity-55 disabled:opacity-45 ${
              isHero ? "min-h-[58px]" : "min-h-[36px]"
            }`}
            style={{
              color:
                allowSlashMenu && composerText.trimStart().startsWith("/")
                  ? "var(--pi-accent)"
                  : "var(--pi-ink)",
            }}
          />

          <div className="mt-1.5 flex items-center justify-between gap-1.5 pt-0.5">
            <div className="flex shrink-0 items-center gap-1">
              {allowAttachments && (
                <DropdownMenu
                  align="start"
                  trigger={
                    <IconButton
                      size="sm"
                      label={t("chat.attach")}
                      disabled={effectiveDisabled}
                    >
                      <BrandIcon name="action/add" size={16} />
                    </IconButton>
                  }
                >
                  <DropdownItem
                    icon={<BrandIcon name="file/plain" size={14} />}
                    label={t("chat.attachFile")}
                    onSelect={() => fileInputRef.current?.click()}
                  />
                  {allowFolderAttach && (
                    <DropdownItem
                      icon={<BrandIcon name="file/folder_closed" size={14} />}
                      label={t("chat.attachFolder")}
                      onSelect={() => void handleAttachFolder()}
                    />
                  )}
                </DropdownMenu>
              )}
            </div>

            <div className="flex min-w-0 items-center gap-1.5 whitespace-nowrap">
              {showModelPicker && (
                <ModelPicker
                  providers={providers}
                  currentModel={currentModel}
                  currentThinking={currentThinking}
                  dark={dark}
                  isRemote={isRemote}
                  loading={modelsLoading}
                  error={modelsError}
                  onRetry={onRetryLoadModels}
                  onSelect={(model, thinking) => {
                    void Promise.resolve(onModelChange(model, thinking)).catch((err) => {
                      showWarning(err instanceof Error ? err.message : t("chat.switchFailed"));
                    });
                  }}
                  onOpenProvidersSettings={onOpenProvidersSettings}
                />
              )}

              {isStreaming && !effectiveDisabled && canSend && onSendSteer && primaryActionWhileStreaming === "queue" && (
                <button
                  type="button"
                  onClick={() => void triggerSend(undefined, "steer")}
                  aria-label={t("chat.steerTag")}
                  title={t("chat.steerPendingHint")}
                  className="flex h-8 shrink-0 items-center justify-center rounded-full px-2.5 text-[12.5px] font-medium transition-colors hover:bg-[var(--pi-hover)]"
                  style={{ color: "var(--pi-accent)" }}
                >
                  {t("chat.steerTag")}
                </button>
              )}
              {isStreaming && !effectiveDisabled && canSend && onSendFollowUp && (
                <button
                  type="button"
                  onClick={() => void triggerSend(undefined, true)}
                  aria-label={t("chat.queueButton")}
                  title={t("chat.followUpPendingHint")}
                  className="flex h-8 shrink-0 items-center justify-center rounded-full px-2.5 text-[12.5px] font-medium transition-colors hover:bg-[var(--pi-hover)]"
                  style={{ color: "var(--pi-ink-secondary)" }}
                >
                  {t("chat.queueButton")}
                </button>
              )}
              {isStreaming && !effectiveDisabled && (
                <button
                  type="button"
                  onClick={onStop}
                  aria-label={t("chat.stop")}
                  title={t("chat.stop")}
                  className="flex h-8 shrink-0 items-center justify-center gap-1 rounded-full transition-[opacity,transform] duration-150 hover:opacity-90 motion-safe:active:scale-[0.94] px-2.5"
                  style={{ background: "var(--pi-accent)", color: "var(--pi-on-accent)" }}
                >
                  <span
                    aria-hidden="true"
                    className="h-[11px] w-[11px] rounded-[2.5px]"
                    style={{ background: "currentColor" }}
                  />
                  {stopBadgeCount !== undefined && stopBadgeCount > 1 && (
                    <span className="text-[11px] font-medium tabular-nums">
                      {stopBadgeCount}
                    </span>
                  )}
                </button>
              )}
              {(!isStreaming || effectiveDisabled || canSend) && (
                <button
                  type="button"
                  onClick={() => void triggerSend()}
                  disabled={!canSend}
                  aria-label={
                    isStreaming
                      ? primaryActionWhileStreaming === "queue"
                        ? t("chat.queueButton")
                        : t("chat.steerTag")
                      : t("chat.send")
                  }
                  title={
                    isStreaming
                      ? primaryActionWhileStreaming === "queue"
                        ? t("chat.followUpPendingHint")
                        : t("chat.steerPendingHint")
                      : t("chat.send")
                  }
                  className="flex h-8 w-8 shrink-0 items-center justify-center rounded-full transition-[opacity,transform] duration-150 hover:opacity-90 motion-safe:active:scale-[0.94] disabled:opacity-35"
                  style={{ background: "var(--pi-accent)", color: "var(--pi-on-accent)" }}
                >
                  <BrandIcon name="navigation/arrow_up" size={16} />
                </button>
              )}
            </div>
          </div>
        </div>
      </div>
    </div>
  );
});

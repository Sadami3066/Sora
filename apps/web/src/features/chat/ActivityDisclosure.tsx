import { memo, type ReactNode, useEffect, useMemo, useRef, useState } from "react";
import { createPortal } from "react-dom";
import type { ActivityStep, ToolImageItem, ToolTraceItem } from "../../api/types";
import { useI18n } from "../../i18n";
import { BrandIcon, PiActivityIcon } from "../shared/BrandAssets";
import {
  extractLiveThinkingLine,
  firstErrorLine,
  formatElapsed,
  groupProcessSteps,
  reasoningPreview,
  toolArgsPreview,
  toolDescriptionArg,
  toolIconKind,
  type ToolIconKind,
  toolProgressLabel,
} from "./toolPresentation";

const MIN_THINKING_DWELL_MS = 380;
const DISCLOSURE_EXPANDED_MAP = new Map<string, boolean>();
const MAX_DISCLOSURE_CACHE = 240;

function prefersReducedMotion(): boolean {
  return (
    typeof window !== "undefined" &&
    typeof window.matchMedia === "function" &&
    window.matchMedia("(prefers-reduced-motion: reduce)").matches
  );
}

export function CollapsibleContent({
  open,
  nested = false,
  children,
}: {
  open: boolean;
  nested?: boolean;
  children: ReactNode;
}) {
  const [mounted, setMounted] = useState(open);
  const [visible, setVisible] = useState(open);
  const containerRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    if (open) {
      setMounted(true);
      if (prefersReducedMotion()) {
        setVisible(true);
        return undefined;
      }
      let innerFrame = 0;
      const outerFrame = requestAnimationFrame(() => {
        innerFrame = requestAnimationFrame(() => {
          setVisible(true);
        });
      });
      return () => {
        cancelAnimationFrame(outerFrame);
        if (innerFrame) cancelAnimationFrame(innerFrame);
      };
    }

    setVisible(false);
    if (!mounted) return undefined;
    if (prefersReducedMotion()) {
      setMounted(false);
      return undefined;
    }
    const timer = setTimeout(() => setMounted(false), nested ? 220 : 260);
    return () => clearTimeout(timer);
  }, [mounted, nested, open]);

  return (
    <div
      ref={containerRef}
      className={nested ? "pi-collapse pi-collapse-nested" : "pi-collapse"}
      data-open={visible ? "true" : "false"}
      aria-hidden={!open}
      inert={!open ? true : undefined}
      onTransitionEnd={(e) => {
        if (e.target === containerRef.current && !open) {
          setMounted(false);
        }
      }}
    >
      <div className="pi-collapse-inner">{mounted ? children : null}</div>
    </div>
  );
}

function readDisclosureExpanded(persistKey?: string): boolean {
  if (!persistKey) return false;
  return DISCLOSURE_EXPANDED_MAP.get(persistKey) ?? false;
}

function writeDisclosureExpanded(persistKey: string | undefined, value: boolean): void {
  if (!persistKey) return;
  if (!DISCLOSURE_EXPANDED_MAP.has(persistKey) && DISCLOSURE_EXPANDED_MAP.size >= MAX_DISCLOSURE_CACHE) {
    const oldest = DISCLOSURE_EXPANDED_MAP.keys().next().value;
    if (oldest) DISCLOSURE_EXPANDED_MAP.delete(oldest);
  }
  DISCLOSURE_EXPANDED_MAP.set(persistKey, value);
}

function ToolKindIcon({
  kind,
  color,
  size = 13,
}: {
  kind: ToolIconKind;
  color: string;
  size?: number;
}) {
  switch (kind) {
    case "book":
      return <BrandIcon name="ai/skills" size={size} style={{ color }} />;
    case "pen":
      return <BrandIcon name="action/pen" size={size} style={{ color }} />;
    case "terminal":
      return <BrandIcon name="system/terminal" size={size} style={{ color }} />;
    case "search":
      return <BrandIcon name="action/search" size={size} style={{ color }} />;
    case "brain":
      return <BrandIcon name="ai/memory" size={size} style={{ color }} />;
    case "apps":
      return <BrandIcon name="ai/mini_apps" size={size} style={{ color }} />;
    case "clock":
      return <BrandIcon name="system/timer" size={size} style={{ color }} />;
    case "folder":
      return <BrandIcon name="file/folder_closed" size={size} style={{ color }} />;
    case "file":
      return <BrandIcon name="file/plain" size={size} style={{ color }} />;
    case "target":
      return <BrandIcon name="ai/goal" size={size} style={{ color }} />;
    case "check":
      return <BrandIcon name="status/confirm" size={size} style={{ color }} />;
    default:
      return (
        <span
          className="inline-block h-[6px] w-[6px] rounded-full"
          style={{ background: color }}
        />
      );
  }
}

function TimelineRailNode({
  connectTop,
  connectBottom,
  marker,
  children,
}: {
  connectTop: boolean;
  connectBottom: boolean;
  marker: React.ReactNode;
  children: React.ReactNode;
}) {
  return (
    <div className="relative flex items-stretch">
      <div className="relative flex w-[22px] shrink-0 flex-col items-center">
        <div
          className="w-[1px]"
          style={{
            height: 9,
            background: connectTop ? "var(--pi-hairline)" : "transparent",
          }}
        />
        <div className="flex h-[16px] w-[16px] shrink-0 items-center justify-center">
          {marker}
        </div>
        <div
          className="w-[1px] flex-1"
          style={{
            minHeight: 4,
            background: connectBottom ? "var(--pi-hairline)" : "transparent",
          }}
        />
      </div>
      <div className="min-w-0 flex-1 pb-0.5">{children}</div>
    </div>
  );
}

function ReasoningRow({
  text,
  active,
  compact,
  failed,
  connectTop,
  connectBottom,
}: {
  text: string;
  active: boolean;
  compact: boolean;
  failed: boolean;
  connectTop: boolean;
  connectBottom: boolean;
}) {
  const { t } = useI18n();
  const [expanded, setExpanded] = useState(false);
  const preview = useMemo(() => (compact ? "" : reasoningPreview(text)), [compact, text]);

  const dotColor = failed
    ? "var(--pi-danger)"
    : active
      ? "var(--pi-ink-secondary)"
      : "color-mix(in oklab, var(--pi-ink-tertiary) 62%, transparent)";

  return (
    <TimelineRailNode
      connectTop={connectTop}
      connectBottom={connectBottom}
      marker={<span className="inline-block h-[6px] w-[6px] rounded-full" style={{ background: dotColor }} />}
    >
      <button
        type="button"
        aria-expanded={expanded}
        onClick={() => setExpanded((v) => !v)}
        className="flex min-h-[30px] w-full items-center gap-2 rounded-[7px] px-1.5 py-1 text-left transition-colors hover:bg-[var(--pi-hover)]"
      >
        <span
          className={`shrink-0 text-[12px] font-medium ${active ? "pi-text-shimmer" : ""}`}
          style={{ color: active ? "var(--pi-ink-secondary)" : "var(--pi-ink-tertiary)" }}
        >
          {compact ? t("activity.reasoningCompact") : t("activity.reasoning")}
        </span>
        {!expanded && preview && (
          <span
            className="min-w-0 flex-1 truncate text-[11.5px]"
            style={{ color: "var(--pi-ink-tertiary)" }}
          >
            {preview}
          </span>
        )}
        {(expanded || !preview) && <span className="flex-1" />}
        <BrandIcon
          name="navigation/chevron_right"
          size={12}
          className="shrink-0 transition-transform duration-150"
          style={{
            color: "var(--pi-ink-tertiary)",
            transform: expanded ? "rotate(90deg)" : "rotate(0deg)",
          }}
        />
      </button>

      {text.trim() && (
        <CollapsibleContent open={expanded} nested>
          <div
            className="px-1.5 pt-0.5 pb-2 text-[12px] leading-[1.65] whitespace-pre-wrap break-words"
            style={{ color: "var(--pi-ink-tertiary)" }}
          >
            {text.trim()}
          </div>
        </CollapsibleContent>
      )}
    </TimelineRailNode>
  );
}

function ToolTimelineRow({
  tool,
  compact,
  connectTop,
  connectBottom,
}: {
  tool: ToolTraceItem;
  compact: boolean;
  connectTop: boolean;
  connectBottom: boolean;
}) {
  const { t, locale } = useI18n();
  const [expanded, setExpanded] = useState(false);
  const [copied, setCopied] = useState(false);
  const [lightboxImage, setLightboxImage] = useState<ToolImageItem | null>(null);
  const copyTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  useEffect(() => {
    if (!lightboxImage) return undefined;
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape") setLightboxImage(null);
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [lightboxImage]);

  useEffect(() => {
    return () => {
      if (copyTimerRef.current !== null) clearTimeout(copyTimerRef.current);
    };
  }, []);

  const isFailed = tool.status === "failed";
  const isRunning = tool.status === "running";
  const descTitle = !compact && !isFailed ? toolDescriptionArg(tool.rawArgs) : null;
  const title = descTitle ?? tool.name;

  const preview = useMemo(() => {
    if (compact) return "";
    if (isFailed) return firstErrorLine(tool.output);
    if (descTitle) return "";
    return toolArgsPreview(tool.rawArgs);
  }, [compact, descTitle, isFailed, tool.output, tool.rawArgs]);

  const iconColor = isFailed ? "var(--pi-danger)" : "var(--pi-ink-tertiary)";

  return (
    <TimelineRailNode
      connectTop={connectTop}
      connectBottom={connectBottom}
      marker={
        isRunning ? (
          <span
            className="inline-block h-[12px] w-[12px] animate-spin rounded-full border-[1.5px] border-current border-t-transparent"
            style={{ color: "var(--pi-accent)" }}
          />
        ) : (
          <ToolKindIcon kind={toolIconKind(tool.name)} color={iconColor} size={13} />
        )
      }
    >
      <button
        type="button"
        aria-expanded={expanded}
        onClick={() => setExpanded((v) => !v)}
        className="flex min-h-[30px] w-full items-center gap-2 rounded-[7px] px-1.5 py-1 text-left transition-colors hover:bg-[var(--pi-hover)]"
      >
        <span
          className={`truncate text-[12px] ${preview ? "max-w-[190px] shrink-0" : "flex-1"}`}
          style={{
            fontFamily: descTitle ? "var(--pi-font-sans)" : "var(--pi-font-mono)",
            fontWeight: descTitle ? 500 : 450,
            color: isFailed
              ? "var(--pi-danger)"
              : descTitle
                ? "var(--pi-ink)"
                : "var(--pi-ink-secondary)",
          }}
        >
          {title}
        </span>

        {preview && (
          <span
            className="min-w-0 flex-1 truncate text-[11.5px]"
            style={{
              fontFamily: isFailed ? "var(--pi-font-sans)" : "var(--pi-font-mono)",
              color: isFailed ? "var(--pi-danger)" : "var(--pi-ink-tertiary)",
            }}
          >
            {preview}
          </span>
        )}
        {!preview && <span className="flex-1" />}

        {!isRunning && tool.durationMs > 0 && (
          <span
            className="shrink-0 text-[11px] tabular-nums"
            style={{ color: "var(--pi-ink-tertiary)" }}
          >
            {tool.durationMs < 1000 ? `${tool.durationMs}ms` : formatElapsed(tool.durationMs, locale)}
          </span>
        )}

        <BrandIcon
          name="navigation/chevron_right"
          size={12}
          className="shrink-0 transition-transform duration-150"
          style={{
            color: "var(--pi-ink-tertiary)",
            transform: expanded ? "rotate(90deg)" : "rotate(0deg)",
          }}
        />
      </button>

      <CollapsibleContent open={expanded} nested>
        <div className="space-y-2 px-1.5 pt-1 pb-2.5">
          {tool.argsText.trim() && (
            <div>
              <div className="mb-0.5 text-[11px] font-medium" style={{ color: "var(--pi-ink-tertiary)" }}>
                {t("activity.toolArgs")}
              </div>
              <pre
                data-scrollable
                className="max-h-28 overflow-auto text-[11px] leading-[1.55] whitespace-pre-wrap break-words"
                style={{ fontFamily: "var(--pi-font-mono)", color: "var(--pi-ink-tertiary)" }}
              >
                {tool.argsText}
              </pre>
            </div>
          )}

          {tool.output && (
            <div>
              <div className="mb-0.5 flex items-center justify-between gap-2">
                <span className="text-[11px] font-medium" style={{ color: "var(--pi-ink-tertiary)" }}>
                  {t("activity.toolOutput")}
                </span>
                <button
                  type="button"
                  onClick={(e) => {
                    e.stopPropagation();
                    void navigator.clipboard?.writeText(tool.output);
                    setCopied(true);
                    if (copyTimerRef.current !== null) clearTimeout(copyTimerRef.current);
                    copyTimerRef.current = setTimeout(() => setCopied(false), 1200);
                  }}
                  aria-label={t("activity.copyOutput")}
                  className="flex h-6 w-6 items-center justify-center rounded-md transition-colors hover:bg-[var(--pi-hover)]"
                  style={{ color: "var(--pi-ink-tertiary)" }}
                >
                  {copied ? <BrandIcon name="status/confirm" size={12.5} /> : <BrandIcon name="action/copy" size={12.5} />}
                </button>
              </div>
              <pre
                data-scrollable
                className="max-h-52 overflow-auto rounded-[8px] px-2.5 py-2 text-[11.5px] leading-[1.55] whitespace-pre-wrap break-words"
                style={{
                  background: "var(--pi-code-bg)",
                  fontFamily: "var(--pi-font-mono)",
                  color: isFailed ? "var(--pi-danger)" : "var(--pi-ink-secondary)",
                }}
              >
                {tool.output}
              </pre>
            </div>
          )}

          {tool.images && tool.images.length > 0 && (
            <div className="flex flex-wrap items-center gap-2 pt-0.5">
              {tool.images.map((img, idx) => (
                <button
                  key={`${tool.id}-img-${idx}`}
                  type="button"
                  onClick={(e) => {
                    e.stopPropagation();
                    setLightboxImage(img);
                  }}
                  aria-label={t("activity.toolImageZoom")}
                  title={t("activity.toolImageZoom")}
                  className="overflow-hidden rounded-[8px] transition-transform duration-150 motion-safe:hover:scale-[1.02] motion-safe:active:scale-[0.98]"
                  style={{
                    background: "var(--pi-wash)",
                    border: "1px solid var(--pi-canvas-border)",
                  }}
                >
                  <img
                    src={img.dataUrl}
                    alt={tool.rawArgs.path || tool.name}
                    className="block h-[84px] max-w-[144px] min-w-[64px] object-cover"
                    loading="lazy"
                  />
                </button>
              ))}
            </div>
          )}
        </div>
      </CollapsibleContent>

      {lightboxImage &&
        typeof document !== "undefined" &&
        createPortal(
          <div
            role="dialog"
            aria-modal="true"
            aria-label={t("activity.toolImageZoom")}
            onClick={() => setLightboxImage(null)}
            className="pi-dialog-overlay fixed inset-0 z-[1000] flex items-center justify-center p-6"
            style={{ background: "rgba(0, 0, 0, 0.84)" }}
          >
            <button
              type="button"
              onClick={() => setLightboxImage(null)}
              aria-label={t("activity.toolImageClose")}
              className="fixed top-4 right-4 flex h-11 w-11 items-center justify-center rounded-full text-white transition-opacity hover:opacity-85"
              style={{ background: "rgba(0, 0, 0, 0.52)" }}
            >
              <BrandIcon name="navigation/close" size={18} />
            </button>
            <img
              src={lightboxImage.dataUrl}
              alt={tool.rawArgs.path || tool.name}
              onClick={(e) => e.stopPropagation()}
              className="pi-dialog-content max-h-[88vh] max-w-[92vw] rounded-[10px] object-contain shadow-2xl"
            />
          </div>,
          document.body,
        )}
    </TimelineRailNode>
  );
}

function ToolGroupNode({
  tools,
  compact,
  connectTop,
  connectBottom,
}: {
  tools: ToolTraceItem[];
  compact: boolean;
  connectTop: boolean;
  connectBottom: boolean;
}) {
  const { t } = useI18n();
  const [expanded, setExpanded] = useState(false);
  const running = tools.some((x) => x.status === "running");
  const failed = tools.some((x) => x.status === "failed");
  const dotColor = failed
    ? "var(--pi-danger)"
    : running
      ? "var(--pi-warning)"
      : "color-mix(in oklab, var(--pi-ink-tertiary) 62%, transparent)";

  return (
    <TimelineRailNode
      connectTop={connectTop}
      connectBottom={connectBottom}
      marker={<span className="inline-block h-[6px] w-[6px] rounded-full" style={{ background: dotColor }} />}
    >
      <button
        type="button"
        aria-expanded={expanded}
        onClick={() => setExpanded((v) => !v)}
        className="flex min-h-[30px] w-full items-center justify-between gap-2 rounded-[7px] px-1.5 py-1 text-left transition-colors hover:bg-[var(--pi-hover)]"
      >
        <span className="truncate text-[12px]" style={{ color: "var(--pi-ink-secondary)" }}>
          {t("activity.toolGroup", { count: tools.length })}
        </span>
        <BrandIcon
          name="navigation/chevron_right"
          size={12}
          className="shrink-0 transition-transform duration-150"
          style={{
            color: "var(--pi-ink-tertiary)",
            transform: expanded ? "rotate(90deg)" : "rotate(0deg)",
          }}
        />
      </button>

      <CollapsibleContent open={expanded} nested>
        <div className="pt-1 pl-2">
          {tools.map((tool, idx) => (
            <ToolTimelineRow
              key={tool.id}
              tool={tool}
              compact={compact}
              connectTop={idx > 0}
              connectBottom={idx < tools.length - 1}
            />
          ))}
        </div>
      </CollapsibleContent>
    </TimelineRailNode>
  );
}

export const ActivityDisclosure = memo(function ActivityDisclosure({
  steps,
  streaming,
  status = "done",
  durationMs,
  compact = false,
  dark = false,
  persistKey,
}: {
  steps: ActivityStep[];
  streaming?: boolean;
  status?: "done" | "stopped" | "failed";
  durationMs?: number;
  compact?: boolean;
  dark?: boolean;
  persistKey?: string;
}) {
  const { t, locale } = useI18n();
  const [expanded, setExpanded] = useState(() => readDisclosureExpanded(persistKey));
  const [displayedLine, setDisplayedLine] = useState<{ slotKey: string; text: string } | null>(null);
  const lastSwapAtRef = useRef(0);

  useEffect(() => {
    setExpanded(readDisclosureExpanded(persistKey));
  }, [persistKey]);

  const runningTool = useMemo(
    () =>
      steps.find((s): s is Extract<ActivityStep, { kind: "tool" }> =>
        s.kind === "tool" && s.tool.status === "running",
      ) ?? null,
    [steps],
  );

  const lastStep = steps[steps.length - 1] ?? null;
  const activeThinking = useMemo(() => {
    if (!streaming || runningTool || !lastStep || lastStep.kind !== "thinking" || compact) {
      return null;
    }
    return extractLiveThinkingLine(lastStep.text);
  }, [compact, lastStep, runningTool, streaming]);

  useEffect(() => {
    if (!activeThinking) {
      setDisplayedLine(null);
      lastSwapAtRef.current = 0;
      return;
    }
    const now = Date.now();
    if (!displayedLine || displayedLine.slotKey === activeThinking.slotKey) {
      if (displayedLine?.text !== activeThinking.text) {
        setDisplayedLine(activeThinking);
      }
      return;
    }
    const elapsed = now - lastSwapAtRef.current;
    if (elapsed >= MIN_THINKING_DWELL_MS) {
      lastSwapAtRef.current = now;
      setDisplayedLine(activeThinking);
      return;
    }
    const timer = setTimeout(() => {
      lastSwapAtRef.current = Date.now();
      setDisplayedLine(activeThinking);
    }, MIN_THINKING_DWELL_MS - elapsed);
    return () => clearTimeout(timer);
  }, [activeThinking, displayedLine]);

  const nodes = useMemo(() => groupProcessSteps(steps), [steps]);

  if (steps.length === 0) return null;

  const isFailed = !streaming && status === "failed";
  const isStopped = !streaming && status === "stopped";

  const resolvedDurationMs =
    typeof durationMs === "number" && durationMs > 0
      ? durationMs
      : steps.reduce((acc, s) => acc + (s.kind === "tool" && s.tool.durationMs > 0 ? s.tool.durationMs : 0), 0);

  const elapsedText = resolvedDurationMs > 0 ? formatElapsed(resolvedDurationMs, locale) : "";

  let summaryText: string;
  if (streaming) {
    if (runningTool) {
      summaryText = compact
        ? t("activity.callingTool")
        : toolProgressLabel(runningTool.tool.name, runningTool.tool.rawArgs);
    } else if (displayedLine) {
      summaryText = displayedLine.text;
    } else {
      summaryText = t("activity.thinking");
    }
  } else if (isFailed) {
    summaryText = elapsedText ? `${t("activity.failed")} · ${elapsedText}` : t("activity.failed");
  } else if (isStopped) {
    summaryText = elapsedText ? `${t("activity.stopped")} · ${elapsedText}` : t("activity.stopped");
  } else {
    summaryText = elapsedText
      ? t("activity.doneElapsed", { elapsed: elapsedText })
      : t("activity.doneShort");
  }

  return (
    <div className="mb-2.5 w-full">
      <button
        type="button"
        aria-expanded={expanded}
        onClick={() =>
          setExpanded((v) => {
            const next = !v;
            writeDisclosureExpanded(persistKey, next);
            return next;
          })
        }
        className="flex min-h-[34px] w-full items-center justify-between gap-2.5 rounded-[8px] px-1 py-1 text-left transition-colors hover:bg-[var(--pi-hover)]"
      >
        <div className="flex min-w-0 flex-1 items-center gap-2">
          {streaming && <PiActivityIcon size={16} dark={dark} />}
          <span
            key={streaming && displayedLine ? displayedLine.slotKey : "summary"}
            className={`min-w-0 truncate text-[12.5px] font-medium ${
              streaming && displayedLine ? "pi-text-shimmer pi-thinking-line-enter" : ""
            }`}
            style={{
              color: streaming
                ? "var(--pi-ink-secondary)"
                : isFailed
                  ? "var(--pi-danger)"
                  : "var(--pi-ink-tertiary)",
            }}
          >
            {summaryText}
          </span>
        </div>

        <BrandIcon
          name="navigation/chevron_right"
          size={13}
          className="shrink-0 transition-transform duration-150"
          style={{
            color: "var(--pi-ink-tertiary)",
            transform: expanded ? "rotate(90deg)" : "rotate(0deg)",
          }}
        />
      </button>

      <CollapsibleContent open={expanded}>
        <div className="mt-1 mb-1">
          {nodes.map((node, idx) => {
            const connectTop = idx > 0;
            const connectBottom = idx < nodes.length - 1;
            if (node.kind === "tool_run") {
              return (
                <ToolGroupNode
                  key={node.id}
                  tools={node.tools}
                  compact={compact}
                  connectTop={connectTop}
                  connectBottom={connectBottom}
                />
              );
            }
            if (node.step.kind === "thinking") {
              return (
                <ReasoningRow
                  key={node.id}
                  text={node.step.text}
                  active={Boolean(streaming && idx === nodes.length - 1)}
                  compact={compact}
                  failed={isFailed && idx === nodes.length - 1}
                  connectTop={connectTop}
                  connectBottom={connectBottom}
                />
              );
            }
            return (
              <ToolTimelineRow
                key={node.id}
                tool={node.step.tool}
                compact={compact}
                connectTop={connectTop}
                connectBottom={connectBottom}
              />
            );
          })}
        </div>
      </CollapsibleContent>
    </div>
  );
});

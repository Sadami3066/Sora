import { useCallback, useEffect, useRef, useState } from "react";
import {
  IconArrowRight,
  IconFocus2,
  IconHome,
  IconMessageForward,
  IconMinus,
  IconPrinter,
} from "@tabler/icons-react";
import { formatAttachmentSize } from "../api/mappers";
import { BrandIcon, PiMascot } from "../features/shared/BrandAssets";
import { useI18n } from "../i18n";
import {
  type BrowserControlState,
  type BrowserDownloadItem,
  type BrowserElementCapture,
  type BrowserFindResult,
  type BrowserHistoryEntry,
  type BrowserPreferences,
  type BrowserTabState,
  browserBack,
  browserCancelElementPick,
  browserCaptureScreenshot,
  browserClearDownloads,
  browserClearHistory,
  browserDeleteHistoryItem,
  browserFindInPage,
  browserForward,
  browserGetDownloads,
  browserGetHistory,
  browserGetPageContext,
  browserGetPreferences,
  browserGetZoom,
  browserHide,
  browserMount,
  browserNavigate,
  browserOpenDownload,
  browserPickElement,
  browserPrint,
  browserReload,
  browserResumeAgentControl,
  browserSetBounds,
  browserSetZoom,
  browserStop,
  browserStopAgentControl,
  browserStopFindInPage,
  openExternalUrl,
  subscribeBrowserControlState,
  subscribeBrowserDownloads,
  subscribeBrowserFindResult,
  subscribeBrowserState,
} from "../platform/bridge";
import { useSessionStore } from "../stores/sessionStore";
import { DEFAULT_BROWSER_HOMEPAGE, useSettingsStore } from "../stores/settingsStore";
import { SUPER_SESSION_ID, useSuperStore } from "../stores/superStore";
import { useWorkbenchStore } from "../stores/workbenchStore";
import { Button, IconButton, Input, Popover, StatusDot } from "../ui";
import type { WorkbenchPanelContext } from "./registry";

const EMPTY_TAB: BrowserTabState = {
  id: "",
  url: "",
  title: "",
  favicon: "",
  loading: false,
  canGoBack: false,
  canGoForward: false,
  error: null,
};

const QUICK_BOOKMARKS = [
  { label: "GitHub", url: "https://github.com" },
  { label: "MDN Docs", url: "https://developer.mozilla.org" },
  { label: "localhost:3000", url: "http://localhost:3000" },
  { label: "localhost:5173", url: "http://localhost:5173" },
];

function tabDisplayLabel(title: string, url: string, fallback: string): string {
  if (title.trim()) return title.trim();
  if (url) {
    try {
      return new URL(url).hostname || url;
    } catch {
      return url;
    }
  }
  return fallback;
}

function formatDisplayUrl(rawUrl: string, showFull: boolean): string {
  if (!rawUrl || showFull) return rawUrl;
  try {
    const parsed = new URL(rawUrl);
    return parsed.host || rawUrl;
  } catch {
    return rawUrl;
  }
}

function resolveUserBrowserInput(
  raw: string,
  engine: "google" | "bing" | "duckduckgo" | "baidu",
): string {
  const trimmed = raw.trim();
  if (!trimmed) return "";
  if (
    /^[a-zA-Z][a-zA-Z0-9+.-]*:\/\//.test(trimmed) ||
    /^(javascript|data|file|about|mailto):/i.test(trimmed) ||
    /^(localhost|127\.0\.0\.1|\[::1\])(:\d+)?(\/.*)?$/i.test(trimmed) ||
    /^([a-zA-Z0-9-]+(?:\.[a-zA-Z0-9-]+)*|\[[0-9a-fA-F:]+\]):(\d{1,5})(\/.*)?$/.test(trimmed) ||
    (!/\s/.test(trimmed) && /^[^/\s]+\.[a-zA-Z]{2,}(:\d+)?(\/.*)?$/.test(trimmed))
  ) {
    return trimmed;
  }
  const encoded = encodeURIComponent(trimmed);
  switch (engine) {
    case "bing":
      return `https://www.bing.com/search?q=${encoded}`;
    case "duckduckgo":
      return `https://duckduckgo.com/?q=${encoded}`;
    case "baidu":
      return `https://www.baidu.com/s?wd=${encoded}`;
    default:
      return `https://www.google.com/search?q=${encoded}`;
  }
}

export default function BrowserPanel({ context }: { context: WorkbenchPanelContext }) {
  const { t } = useI18n();
  const dark = useSettingsStore((s) => s.dark);
  const searchEngine = useSettingsStore((s) => s.browserSearchEngine);
  const browserHomepage = useSettingsStore((s) => s.browserHomepage);

  const workbenchOpen = useWorkbenchStore((s) => s.open);
  const activePanelId = useWorkbenchStore((s) => s.activePanelId);
  const overlayCount = useWorkbenchStore((s) => s.overlayCount);
  const updateTabTitle = useWorkbenchStore((s) => s.updateTabTitle);

  const activeBotId = useSessionStore((s) => s.activeBotId) || context.botId || "home";
  const setComposerText = useSessionStore((s) => s.setComposerText);
  const addElementComment = useSessionStore((s) => s.addElementComment);

  const myTabId = context.tabId || "browser-default";
  const myScopeId = context.scopeId || context.botId || undefined;
  const initialPayloadUrl =
    typeof context.payload?.url === "string" ? context.payload.url.trim() : "";
  const effectiveInitialUrl = initialPayloadUrl || browserHomepage.trim();

  const [tabState, setTabState] = useState<BrowserTabState>({
    ...EMPTY_TAB,
    id: myTabId,
    url: effectiveInitialUrl,
  });
  const [urlInput, setUrlInput] = useState(effectiveInitialUrl);
  const [addressFocused, setAddressFocused] = useState(false);
  const [prefs, setPrefs] = useState<BrowserPreferences | null>(null);
  const [zoomFactor, setZoomFactor] = useState(1);

  const [menuOpen, setMenuOpen] = useState(false);
  const [picking, setPicking] = useState(false);
  const [pendingCapture, setPendingCapture] = useState<BrowserElementCapture | null>(null);
  const [commentDraft, setCommentDraft] = useState("");

  const [findOpen, setFindOpen] = useState(false);
  const [findQuery, setFindQuery] = useState("");
  const [findResult, setFindResult] = useState<BrowserFindResult | null>(null);

  const [drawer, setDrawer] = useState<"none" | "downloads" | "history">("none");
  const [downloads, setDownloads] = useState<BrowserDownloadItem[]>([]);
  const [historyItems, setHistoryItems] = useState<BrowserHistoryEntry[]>([]);
  const [historyQuery, setHistoryQuery] = useState("");
  const [controlState, setControlState] = useState<BrowserControlState>({ active: false });

  const viewportRef = useRef<HTMLDivElement | null>(null);
  const initialNavDoneRef = useRef(false);
  const pickSeqRef = useRef(0);
  const lastKnownUrlRef = useRef<string>("");
  const lastPayloadUrlRef = useRef<string>(initialPayloadUrl);
  const addressFocusedRef = useRef(false);

  const isTabVisible =
    context.isActiveTab !== undefined
      ? context.isActiveTab
      : workbenchOpen && activePanelId === "browser";
  const shouldShowView = isTabVisible && overlayCount === 0 && Boolean(tabState.url);

  const getViewportBounds = useCallback(() => {
    const el = viewportRef.current;
    if (!el) return null;
    const rect = el.getBoundingClientRect();
    if (rect.width < 40 || rect.height < 40) return null;
    return {
      x: Math.round(rect.left),
      y: Math.round(rect.top),
      width: Math.round(rect.width),
      height: Math.round(rect.height),
    };
  }, []);

  const syncFromNavSnapshot = useCallback(
    (snapshot: { tabs?: BrowserTabState[] } | null) => {
      if (!snapshot?.tabs) return;
      const mine = snapshot.tabs.find((x) => x.id === myTabId);
      if (!mine) return;
      if (!mine.url && lastKnownUrlRef.current) {
        void browserNavigate(lastKnownUrlRef.current, myTabId, myScopeId).then(syncFromNavSnapshot);
        return;
      }
      setTabState(mine);
      const nextUrl = mine.url || "";
      if (nextUrl) {
        lastKnownUrlRef.current = nextUrl;
      }
      if (!addressFocusedRef.current) {
        setUrlInput(nextUrl);
      }
      const label = tabDisplayLabel(mine.title, mine.url, t("wb.browserTitle"));
      if (context.tabId) {
        updateTabTitle(context.tabId, label);
      }
    },
    [context.tabId, myScopeId, myTabId, t, updateTabTitle],
  );

  useEffect(() => {
    void browserGetPreferences().then((p) => {
      if (p) setPrefs(p);
    });
    void browserGetZoom(myTabId).then((z) => {
      setZoomFactor(Number.isFinite(z) && z > 0 ? z : 1);
    });
    void browserGetDownloads().then(setDownloads);
  }, [myTabId]);

  useEffect(() => {
    const unsubNav = subscribeBrowserState((next) => syncFromNavSnapshot(next));
    const unsubDl = subscribeBrowserDownloads((items) => setDownloads(items));
    const unsubFind = subscribeBrowserFindResult((res) => {
      if (res.tabId === myTabId) setFindResult(res);
    });
    const unsubCtrl = subscribeBrowserControlState((st) => {
      if (st.tabId && st.tabId !== myTabId) return;
      if (st.scopeId && myScopeId && st.scopeId !== myScopeId) return;
      setControlState(st);
    });
    return () => {
      unsubNav();
      unsubDl();
      unsubFind();
      unsubCtrl();
      pickSeqRef.current += 1;
      void browserCancelElementPick(myTabId);
      void browserStopFindInPage(myTabId);
      void browserHide(myTabId);
    };
  }, [myScopeId, myTabId, syncFromNavSnapshot]);

  useEffect(() => {
    if (drawer !== "history") return;
    void browserGetHistory(historyQuery).then(setHistoryItems);
  }, [drawer, historyQuery]);

  useEffect(() => {
    if (drawer !== "downloads") return;
    void browserGetDownloads().then(setDownloads);
  }, [drawer]);

  useEffect(() => {
    if (!initialPayloadUrl || initialPayloadUrl === lastPayloadUrlRef.current) return;
    lastPayloadUrlRef.current = initialPayloadUrl;
    const resolved = resolveUserBrowserInput(initialPayloadUrl, searchEngine);
    if (!resolved) return;
    lastKnownUrlRef.current = resolved;
    setTabState((prev) => ({ ...prev, url: resolved, error: null }));
    if (!addressFocusedRef.current) {
      setUrlInput(resolved);
    }
    void browserNavigate(resolved, myTabId, myScopeId).then(syncFromNavSnapshot);
  }, [initialPayloadUrl, myScopeId, myTabId, searchEngine, syncFromNavSnapshot]);

  useEffect(() => {
    const el = viewportRef.current;
    if (!el || !shouldShowView) {
      void browserHide(myTabId);
      return undefined;
    }

    let boundsRaf: number | null = null;
    let mountedOnce = false;
    const syncBounds = (allowMount: boolean) => {
      const bounds = getViewportBounds();
      if (!bounds) return;
      if (allowMount && !mountedOnce) {
        mountedOnce = true;
        let mountUrl: string | undefined;
        if (!lastKnownUrlRef.current && effectiveInitialUrl && !initialNavDoneRef.current) {
          initialNavDoneRef.current = true;
          mountUrl = resolveUserBrowserInput(effectiveInitialUrl, searchEngine) || undefined;
        }
        void browserMount(bounds, mountUrl, myTabId, myScopeId).then(syncFromNavSnapshot);
      } else if (mountedOnce) {
        if (boundsRaf !== null) cancelAnimationFrame(boundsRaf);
        boundsRaf = requestAnimationFrame(() => {
          boundsRaf = null;
          void browserSetBounds(bounds, myTabId);
        });
      }
    };

    syncBounds(true);
    const ro = new ResizeObserver(() => syncBounds(true));
    ro.observe(el);
    const onResize = () => syncBounds(false);
    window.addEventListener("resize", onResize);

    return () => {
      if (boundsRaf !== null) cancelAnimationFrame(boundsRaf);
      ro.disconnect();
      window.removeEventListener("resize", onResize);
      void browserHide(myTabId);
    };
  }, [effectiveInitialUrl, getViewportBounds, myScopeId, myTabId, searchEngine, shouldShowView, syncFromNavSnapshot]);

  const navigateTo = async (raw: string) => {
    const resolved = resolveUserBrowserInput(raw, searchEngine);
    if (!resolved) return;
    lastKnownUrlRef.current = resolved;
    initialNavDoneRef.current = true;
    setDrawer("none");
    if (shouldShowView) {
      const next = await browserNavigate(resolved, myTabId, myScopeId);
      syncFromNavSnapshot(next);
      return;
    }
    const bounds = getViewportBounds();
    if (!bounds) return;
    const mounted = await browserMount(bounds, resolved, myTabId, myScopeId);
    syncFromNavSnapshot(mounted);
  };

  const resolveTargetComposerKey = useCallback((): string => {
    if (context.activeView === "super") {
      return SUPER_SESSION_ID;
    }
    if (context.activeView === "group" && context.botId.startsWith("group:")) {
      return context.botId;
    }
    return useSessionStore.getState().activeBotId || context.botId || activeBotId;
  }, [activeBotId, context.activeView, context.botId]);

  const handleTogglePickElement = async () => {
    if (!tabState.url) return;
    if (picking) {
      pickSeqRef.current += 1;
      setPicking(false);
      await browserCancelElementPick(myTabId);
      return;
    }
    setPendingCapture(null);
    setCommentDraft("");
    setDrawer("none");
    setPicking(true);
    const seq = ++pickSeqRef.current;
    try {
      const captured = await browserPickElement(myTabId);
      if (pickSeqRef.current !== seq) return;
      setPicking(false);
      if (captured) {
        setPendingCapture(captured);
      }
    } catch {
      if (pickSeqRef.current === seq) setPicking(false);
    }
  };

  const handleConfirmElementComment = () => {
    if (!pendingCapture) return;
    const targetKey = resolveTargetComposerKey();
    if (!targetKey) return;
    const includeScreenshot = prefs?.commentScreenshotMode !== "never";
    addElementComment(targetKey, {
      id: `elem-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`,
      url: pendingCapture.url,
      title: pendingCapture.title,
      selector: pendingCapture.selector,
      tagName: pendingCapture.tagName,
      text: pendingCapture.text,
      comment: commentDraft.trim(),
      screenshotBase64: includeScreenshot ? pendingCapture.screenshotBase64 : "",
      screenshotMimeType: pendingCapture.screenshotMimeType,
      createdAt: Date.now(),
    });
    setPendingCapture(null);
    setCommentDraft("");
  };

  const handleCaptureViewportToChat = async () => {
    setMenuOpen(false);
    const shot = await browserCaptureScreenshot(myTabId);
    if (!shot) return;
    const targetKey = resolveTargetComposerKey();
    if (!targetKey) return;
    addElementComment(targetKey, {
      id: `shot-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`,
      url: shot.url,
      title: shot.title,
      selector: "viewport",
      tagName: "viewport",
      text: "",
      comment: "",
      screenshotBase64: shot.dataBase64,
      screenshotMimeType: shot.mimeType,
      createdAt: Date.now(),
    });
  };

  const handleQuotePage = async () => {
    const ctx = await browserGetPageContext(myTabId);
    if (!ctx) return;
    const targetKey = resolveTargetComposerKey();
    if (!targetKey) return;
    const snippet = ctx.text.trim().slice(0, 1200);
    const header = ctx.title ? `[${ctx.title}](${ctx.url})` : ctx.url;
    const formatted = snippet ? `${header}\n\n${snippet}` : header;
    if (targetKey === SUPER_SESSION_ID) {
      const current = useSuperStore.getState().composerText;
      const next = current ? `${current.trimEnd()}\n\n${formatted}\n` : `${formatted}\n`;
      useSuperStore.getState().setComposerText(next);
      return;
    }
    const sessionState = useSessionStore.getState();
    const current = sessionState.composerTextBySession[targetKey] ?? "";
    const next = current ? `${current.trimEnd()}\n\n${formatted}\n` : `${formatted}\n`;
    setComposerText(targetKey, next);
  };

  const applyZoom = async (nextFactor: number) => {
    const applied = await browserSetZoom(nextFactor, myTabId);
    setZoomFactor(applied);
  };

  const closeFind = () => {
    setFindOpen(false);
    setFindQuery("");
    setFindResult(null);
    void browserStopFindInPage(myTabId);
  };

  const shownAddressValue = addressFocused
    ? urlInput
    : formatDisplayUrl(urlInput, Boolean(prefs?.showFullUrl));

  return (
    <div className="flex h-full min-h-0 flex-col">
      <div className="flex shrink-0 items-center gap-1 px-2.5 py-2">
        <IconButton
          size="sm"
          label={t("browser.back")}
          disabled={!tabState.canGoBack}
          onClick={() => void browserBack(myTabId).then(syncFromNavSnapshot)}
        >
          <BrandIcon name="navigation/back" size={14.5} />
        </IconButton>

        <IconButton
          size="sm"
          label={t("browser.forward")}
          disabled={!tabState.canGoForward}
          onClick={() => void browserForward(myTabId).then(syncFromNavSnapshot)}
        >
          <IconArrowRight size={14.5} stroke={1.7} />
        </IconButton>

        <IconButton
          size="sm"
          label={tabState.loading ? t("browser.stop") : t("browser.reload")}
          disabled={!tabState.url}
          onClick={() =>
            void (tabState.loading ? browserStop(myTabId) : browserReload(myTabId)).then(
              syncFromNavSnapshot,
            )
          }
        >
          {tabState.loading ? (
            <BrandIcon name="navigation/close" size={14.5} />
          ) : (
            <BrandIcon name="action/retry" size={14.5} />
          )}
        </IconButton>

        <IconButton
          size="sm"
          label={t("browser.pickElement")}
          active={picking}
          disabled={!tabState.url}
          onClick={() => void handleTogglePickElement()}
        >
          <IconFocus2 size={14.5} stroke={1.7} />
        </IconButton>

        <form
          className="min-w-0 flex-1"
          onSubmit={(e) => {
            e.preventDefault();
            void navigateTo(urlInput);
          }}
        >
          <Input
            value={shownAddressValue}
            onChange={(e) => setUrlInput(e.target.value)}
            onFocus={(e) => {
              addressFocusedRef.current = true;
              setAddressFocused(true);
              requestAnimationFrame(() => e.target.select());
            }}
            onBlur={() => {
              addressFocusedRef.current = false;
              setAddressFocused(false);
            }}
            placeholder={t("browser.urlPlaceholder")}
            className="h-8 text-[12.5px]"
          />
        </form>

        <IconButton
          size="sm"
          label={t("browser.sendToChat")}
          disabled={!tabState.url}
          onClick={() => void handleQuotePage()}
        >
          <IconMessageForward size={14.5} stroke={1.7} />
        </IconButton>

        <Popover
          open={menuOpen}
          onOpenChange={(v) => {
            setMenuOpen(v);
            if (v) void browserGetZoom(myTabId).then(setZoomFactor);
          }}
          align="end"
          className="w-[244px] p-1.5"
          trigger={
            <IconButton size="sm" label={t("browser.moreMenu")} active={menuOpen}>
              <BrandIcon name="navigation/more" size={15} />
            </IconButton>
          }
        >
          <div className="space-y-0.5 text-[12.5px]">
            <button
              type="button"
              disabled={!tabState.url}
              onClick={() => {
                setMenuOpen(false);
                setFindOpen(true);
              }}
              className="flex h-8 w-full items-center gap-2 rounded-[8px] px-2.5 text-left transition-colors hover:bg-[var(--pi-hover)] disabled:opacity-40"
              style={{ color: "var(--pi-ink)" }}
            >
              <BrandIcon name="action/search" size={14} />
              <span>{t("browser.findInPage")}</span>
            </button>

            <button
              type="button"
              disabled={!tabState.url}
              onClick={() => {
                setMenuOpen(false);
                void browserPrint(myTabId);
              }}
              className="flex h-8 w-full items-center gap-2 rounded-[8px] px-2.5 text-left transition-colors hover:bg-[var(--pi-hover)] disabled:opacity-40"
              style={{ color: "var(--pi-ink)" }}
            >
              <IconPrinter size={14} stroke={1.7} />
              <span>{t("browser.print")}</span>
            </button>

            <div className="flex h-8 items-center justify-between gap-2 px-2.5">
              <span style={{ color: "var(--pi-ink-secondary)" }}>{t("browser.zoom")}</span>
              <div className="flex items-center gap-1">
                <button
                  type="button"
                  disabled={!tabState.url}
                  onClick={() => void applyZoom(zoomFactor - 0.1)}
                  className="flex h-6 w-6 items-center justify-center rounded-md hover:bg-[var(--pi-hover)] disabled:opacity-40"
                  style={{ color: "var(--pi-ink)" }}
                >
                  <IconMinus size={12.5} />
                </button>
                <button
                  type="button"
                  disabled={!tabState.url}
                  title={t("browser.zoomReset")}
                  onClick={() => void applyZoom(1)}
                  className="min-w-[42px] rounded-md px-1 py-0.5 text-center text-[11.5px] font-medium tabular-nums hover:bg-[var(--pi-hover)]"
                  style={{ color: "var(--pi-ink)" }}
                >
                  {Math.round(zoomFactor * 100)}%
                </button>
                <button
                  type="button"
                  disabled={!tabState.url}
                  onClick={() => void applyZoom(zoomFactor + 0.1)}
                  className="flex h-6 w-6 items-center justify-center rounded-md hover:bg-[var(--pi-hover)] disabled:opacity-40"
                  style={{ color: "var(--pi-ink)" }}
                >
                  <BrandIcon name="action/add" size={12.5} />
                </button>
              </div>
            </div>

            <button
              type="button"
              disabled={!tabState.url}
              onClick={() => void handleCaptureViewportToChat()}
              className="flex h-8 w-full items-center gap-2 rounded-[8px] px-2.5 text-left transition-colors hover:bg-[var(--pi-hover)] disabled:opacity-40"
              style={{ color: "var(--pi-ink)" }}
            >
              <BrandIcon name="file/camera" size={14} />
              <span>{t("browser.captureViewport")}</span>
            </button>

            <button
              type="button"
              onClick={() => {
                setMenuOpen(false);
                void navigateTo(browserHomepage.trim() || DEFAULT_BROWSER_HOMEPAGE);
              }}
              className="flex h-8 w-full items-center gap-2 rounded-[8px] px-2.5 text-left transition-colors hover:bg-[var(--pi-hover)]"
              style={{ color: "var(--pi-ink)" }}
            >
              <IconHome size={14} stroke={1.7} />
              <span>{t("browser.home")}</span>
            </button>

            <div className="my-1 h-[1px]" style={{ background: "var(--pi-hairline)" }} />

            <button
              type="button"
              onClick={() => {
                setMenuOpen(false);
                setDrawer((d) => (d === "downloads" ? "none" : "downloads"));
              }}
              className="flex h-8 w-full items-center gap-2 rounded-[8px] px-2.5 text-left transition-colors hover:bg-[var(--pi-hover)]"
              style={{ color: "var(--pi-ink)" }}
            >
              <BrandIcon name="action/download" size={14} />
              <span className="flex-1">{t("browser.downloads")}</span>
              {downloads.length > 0 && (
                <span className="text-[11px] tabular-nums" style={{ color: "var(--pi-ink-tertiary)" }}>
                  {downloads.length}
                </span>
              )}
            </button>

            <button
              type="button"
              onClick={() => {
                setMenuOpen(false);
                setDrawer((d) => (d === "history" ? "none" : "history"));
              }}
              className="flex h-8 w-full items-center gap-2 rounded-[8px] px-2.5 text-left transition-colors hover:bg-[var(--pi-hover)]"
              style={{ color: "var(--pi-ink)" }}
            >
              <BrandIcon name="action/archive" size={14} />
              <span>{t("browser.history")}</span>
            </button>

            <button
              type="button"
              disabled={!tabState.url}
              onClick={() => {
                setMenuOpen(false);
                if (tabState.url) void openExternalUrl(tabState.url);
              }}
              className="flex h-8 w-full items-center gap-2 rounded-[8px] px-2.5 text-left transition-colors hover:bg-[var(--pi-hover)] disabled:opacity-40"
              style={{ color: "var(--pi-ink)" }}
            >
              <BrandIcon name="navigation/external_link" size={14} />
              <span>{t("browser.openExternal")}</span>
            </button>

            <div className="my-1 h-[1px]" style={{ background: "var(--pi-hairline)" }} />

            <button
              type="button"
              onClick={() => {
                setMenuOpen(false);
                window.dispatchEvent(new CustomEvent("sora:open-management", { detail: "browser" }));
              }}
              className="flex h-8 w-full items-center gap-2 rounded-[8px] px-2.5 text-left transition-colors hover:bg-[var(--pi-hover)]"
              style={{ color: "var(--pi-ink)" }}
            >
              <BrandIcon name="system/settings" size={14} />
              <span>{t("browser.openSettings")}</span>
            </button>
          </div>
        </Popover>
      </div>

      {(controlState.active || controlState.paused) && (
        <div
          className="flex shrink-0 items-center justify-between gap-2 px-3 py-1.5 text-[12px]"
          style={
            controlState.active
              ? { background: "var(--pi-accent-soft)", color: "var(--pi-accent)" }
              : { background: "var(--pi-paper)", color: "var(--pi-ink-secondary)" }
          }
        >
          <div className="flex min-w-0 items-center gap-2">
            <StatusDot tone={controlState.active ? "accent" : "warning"} pulse={controlState.active} />
            <span className="truncate font-medium">
              {controlState.active ? t("browser.agentControlling") : t("browser.agentPaused")}
            </span>
          </div>
          <Button
            variant="ghost"
            size="sm"
            onClick={() =>
              void (controlState.active
                ? browserStopAgentControl(myScopeId)
                : browserResumeAgentControl(myScopeId))
            }
          >
            {controlState.active ? t("browser.agentTakeOver") : t("browser.agentResume")}
          </Button>
        </div>
      )}

      {picking && (
        <div
          className="flex shrink-0 items-center justify-between gap-2 px-3 py-1.5 text-[12px]"
          style={{ background: "var(--pi-accent-soft)", color: "var(--pi-accent)" }}
        >
          <span className="truncate font-medium">{t("browser.pickingHint")}</span>
          <button
            type="button"
            onClick={() => void handleTogglePickElement()}
            className="shrink-0 rounded px-1.5 py-0.5 text-[11.5px] font-medium hover:bg-black/5"
          >
            {t("common.cancel")}
          </button>
        </div>
      )}

      {findOpen && (
        <div
          className="flex shrink-0 items-center gap-1.5 px-2.5 py-1.5"
          style={{ background: "var(--pi-chrome)" }}
        >
          <Input
            autoFocus
            value={findQuery}
            onChange={(e) => {
              const next = e.target.value;
              setFindQuery(next);
              if (!next.trim()) {
                setFindResult(null);
                void browserStopFindInPage(myTabId);
              } else {
                void browserFindInPage(next, { forward: true, findNext: false, tabId: myTabId });
              }
            }}
            onKeyDown={(e) => {
              if (e.key === "Enter" && findQuery.trim()) {
                e.preventDefault();
                void browserFindInPage(findQuery, {
                  forward: !e.shiftKey,
                  findNext: true,
                  tabId: myTabId,
                });
              } else if (e.key === "Escape") {
                e.preventDefault();
                closeFind();
              }
            }}
            placeholder={t("browser.findPlaceholder")}
            className="h-7 flex-1 text-[12px]"
          />
          {findQuery.trim() && (
            <span
              className="shrink-0 px-1 text-[11px] tabular-nums"
              style={{ color: "var(--pi-ink-tertiary)" }}
            >
              {findResult && findResult.matches > 0
                ? `${findResult.activeMatchOrdinal}/${findResult.matches}`
                : t("browser.findNoMatches")}
            </span>
          )}
          <IconButton
            size="sm"
            label={t("browser.findInPage")}
            disabled={!findQuery.trim()}
            onClick={() =>
              void browserFindInPage(findQuery, { forward: false, findNext: true, tabId: myTabId })
            }
          >
            <BrandIcon name="navigation/chevron_down" size={13.5} className="rotate-180" />
          </IconButton>
          <IconButton
            size="sm"
            label={t("browser.findInPage")}
            disabled={!findQuery.trim()}
            onClick={() =>
              void browserFindInPage(findQuery, { forward: true, findNext: true, tabId: myTabId })
            }
          >
            <BrandIcon name="navigation/chevron_down" size={13.5} />
          </IconButton>
          <IconButton size="sm" label={t("common.close")} onClick={closeFind}>
            <BrandIcon name="navigation/close" size={13.5} />
          </IconButton>
        </div>
      )}

      {drawer === "downloads" && (
        <div
          className="max-h-[220px] shrink-0 space-y-2 overflow-y-auto px-3 py-2.5"
          style={{ background: "var(--pi-chrome)" }}
        >
          <div className="flex items-center justify-between gap-2">
            <span className="text-[12px] font-semibold" style={{ color: "var(--pi-ink)" }}>
              {t("browser.downloads")}
            </span>
            <div className="flex items-center gap-1">
              {downloads.length > 0 && (
                <Button
                  variant="ghost"
                  size="sm"
                  onClick={() => {
                    void browserClearDownloads().then(() => setDownloads([]));
                  }}
                >
                  {t("browser.clearElementComments")}
                </Button>
              )}
              <IconButton size="sm" label={t("common.close")} onClick={() => setDrawer("none")}>
                <BrandIcon name="navigation/close" size={13.5} />
              </IconButton>
            </div>
          </div>
          {downloads.length === 0 ? (
            <div className="py-4 text-center text-[12px]" style={{ color: "var(--pi-ink-tertiary)" }}>
              {t("browser.downloadsEmpty")}
            </div>
          ) : (
            <div className="space-y-1">
              {downloads.map((dl) => (
                <div
                  key={dl.id}
                  className="flex items-center justify-between gap-2 rounded-[8px] px-2.5 py-1.5 text-[12px]"
                  style={{ background: "var(--pi-canvas)" }}
                >
                  <div className="min-w-0 flex-1">
                    <div className="truncate font-medium" style={{ color: "var(--pi-ink)" }}>
                      {dl.filename}
                    </div>
                    <div className="text-[11px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                      {dl.totalBytes > 0
                        ? `${formatAttachmentSize(dl.receivedBytes)} / ${formatAttachmentSize(dl.totalBytes)}`
                        : formatAttachmentSize(dl.receivedBytes)}
                      {" · "}
                      {dl.state}
                    </div>
                  </div>
                  {dl.savePath && dl.state === "completed" && (
                    <IconButton
                      size="sm"
                      label={t("nav.revealFolder")}
                      onClick={() => void browserOpenDownload(dl.savePath)}
                    >
                      <BrandIcon name="file/folder_closed" size={13.5} />
                    </IconButton>
                  )}
                </div>
              ))}
            </div>
          )}
        </div>
      )}

      {drawer === "history" && (
        <div
          className="max-h-[260px] shrink-0 space-y-2 overflow-y-auto px-3 py-2.5"
          style={{ background: "var(--pi-chrome)" }}
        >
          <div className="flex items-center justify-between gap-2">
            <span className="text-[12px] font-semibold" style={{ color: "var(--pi-ink)" }}>
              {t("browser.history")}
            </span>
            <div className="flex items-center gap-1">
              {historyItems.length > 0 && (
                <Button
                  variant="ghost"
                  size="sm"
                  onClick={() => {
                    void browserClearHistory().then(() => setHistoryItems([]));
                  }}
                >
                  {t("browser.clearElementComments")}
                </Button>
              )}
              <IconButton size="sm" label={t("common.close")} onClick={() => setDrawer("none")}>
                <BrandIcon name="navigation/close" size={13.5} />
              </IconButton>
            </div>
          </div>
          <Input
            value={historyQuery}
            onChange={(e) => setHistoryQuery(e.target.value)}
            placeholder={t("browser.historySearch")}
            className="h-7.5 text-[12px]"
          />
          {historyItems.length === 0 ? (
            <div className="py-4 text-center text-[12px]" style={{ color: "var(--pi-ink-tertiary)" }}>
              {t("browser.historyEmpty")}
            </div>
          ) : (
            <div className="space-y-0.5">
              {historyItems.slice(0, 40).map((item) => (
                <div
                  key={item.id}
                  className="group flex items-center justify-between gap-2 rounded-[8px] px-2 py-1.5 text-[12px] hover:bg-[var(--pi-hover)]"
                >
                  <button
                    type="button"
                    onClick={() => void navigateTo(item.url)}
                    className="min-w-0 flex-1 text-left"
                  >
                    <div className="truncate font-medium" style={{ color: "var(--pi-ink)" }}>
                      {item.title || item.url}
                    </div>
                    <div className="truncate text-[11px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                      {item.url}
                    </div>
                  </button>
                  <IconButton
                    size="sm"
                    label={t("common.delete")}
                    className="pi-hover-reveal"
                    onClick={() => {
                      void browserDeleteHistoryItem(item.id).then(setHistoryItems);
                    }}
                  >
                    <BrandIcon name="action/delete" size={12.5} />
                  </IconButton>
                </div>
              ))}
            </div>
          )}
        </div>
      )}

      {tabState.error && (
        <div
          className="shrink-0 px-3 py-1.5 text-[12px]"
          style={{ background: "var(--pi-wash)", color: "var(--pi-danger)" }}
        >
          {tabState.error}
        </div>
      )}

      <div
        ref={viewportRef}
        className="relative min-h-0 flex-1 overflow-hidden"
        style={{ background: "var(--pi-surface)" }}
      >
        {tabState.url && overlayCount > 0 && (
          <div
            className="flex h-full flex-col items-center justify-center gap-2 px-6 text-center"
            style={{ color: "var(--pi-ink-tertiary)" }}
          >
            <BrandIcon name="system/language" size={20} className="opacity-60" />
            <span className="max-w-full truncate text-[12.5px] font-medium">
              {tabDisplayLabel(tabState.title, tabState.url, tabState.url)}
            </span>
          </div>
        )}
        {!tabState.url && (
          <div className="flex h-full flex-col items-center justify-center px-6 text-center">
            <PiMascot mood="wave" size={52} dark={dark} className="mb-3" />
            <div className="text-[14.5px] font-semibold" style={{ color: "var(--pi-ink)" }}>
              {t("browser.emptyTitle")}
            </div>
            <p
              className="mt-1.5 max-w-[340px] text-[12.5px] leading-[1.55]"
              style={{ color: "var(--pi-ink-tertiary)" }}
            >
              {t("browser.emptyDesc")}
            </p>
            <div className="mt-4 flex flex-wrap justify-center gap-2">
              {QUICK_BOOKMARKS.map((bm) => (
                <Button
                  key={bm.url}
                  variant="secondary"
                  size="sm"
                  onClick={() => void navigateTo(bm.url)}
                >
                  <BrandIcon name="system/language" size={13.5} />
                  <span>{bm.label}</span>
                </Button>
              ))}
            </div>
          </div>
        )}
      </div>

      {pendingCapture && (
        <div
          className="shrink-0 space-y-2.5 p-3"
          style={{
            background: "var(--pi-chrome)",
            boxShadow: "0 -4px 16px -8px rgba(15, 23, 42, 0.12)",
          }}
        >
          <div className="flex items-start gap-2.5">
            {pendingCapture.screenshotBase64 && prefs?.commentScreenshotMode !== "never" && (
              <img
                src={`data:image/png;base64,${pendingCapture.screenshotBase64}`}
                alt={pendingCapture.selector}
                className="max-h-[60px] max-w-[140px] shrink-0 rounded-[7px] object-contain"
                style={{
                  background: "var(--pi-canvas)",
                  boxShadow: "0 0 0 1px var(--pi-canvas-border)",
                }}
              />
            )}
            <div className="min-w-0 flex-1 space-y-0.5">
              <div
                className="truncate font-mono text-[11px]"
                style={{ color: "var(--pi-ink-tertiary)" }}
                title={pendingCapture.selector}
              >
                {pendingCapture.selector}
              </div>
              {pendingCapture.text && (
                <div
                  className="line-clamp-2 text-[12px] leading-[1.45]"
                  style={{ color: "var(--pi-ink-secondary)" }}
                >
                  {pendingCapture.text}
                </div>
              )}
            </div>
          </div>

          <Input
            autoFocus
            value={commentDraft}
            onChange={(e) => setCommentDraft(e.target.value)}
            onKeyDown={(e) => {
              if (e.nativeEvent.isComposing || e.keyCode === 229) return;
              if (e.key === "Enter" && !e.shiftKey) {
                e.preventDefault();
                handleConfirmElementComment();
              } else if (e.key === "Escape") {
                e.preventDefault();
                setPendingCapture(null);
                setCommentDraft("");
              }
            }}
            placeholder={t("browser.commentPlaceholder")}
            className="h-9 text-[12.5px]"
          />

          <div className="flex items-center justify-between gap-2">
            <Button variant="ghost" size="sm" onClick={() => void handleTogglePickElement()}>
              <IconFocus2 size={13.5} />
              <span>{t("browser.pickAnother")}</span>
            </Button>
            <div className="flex items-center gap-1.5">
              <Button
                variant="ghost"
                size="sm"
                onClick={() => {
                  setPendingCapture(null);
                  setCommentDraft("");
                }}
              >
                {t("common.cancel")}
              </Button>
              <Button variant="primary" size="sm" onClick={handleConfirmElementComment}>
                {t("browser.addComment")}
              </Button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

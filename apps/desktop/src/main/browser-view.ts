import fs from "node:fs";
import path from "node:path";
import { app, session, shell, WebContentsView, type BrowserWindow, type Session } from "electron";
import {
  DESKTOP_IPC_CHANNELS,
  type BrowserBounds,
  type BrowserControlState,
  type BrowserDownloadItem,
  type BrowserElementCapture,
  type BrowserFindResult,
  type BrowserHistoryEntry,
  type BrowserNavState,
  type BrowserPageContext,
  type BrowserPreferences,
  type BrowserScreenshotResult,
  type BrowserStorageSummary,
  type BrowserTabState,
} from "../shared/bridge.js";
import { BrowserDataStore } from "./browser-store.js";

const BROWSER_PERSIST_PARTITION = "persist:sora-browser";
const BROWSER_EPHEMERAL_PARTITION = "sora-browser-ephemeral";
const MAX_TABS = 16;
const GLOBAL_PAUSE_KEY = "__global__";

function prefsFilePath(): string | null {
  try {
    return path.join(app.getPath("userData"), "browser-prefs.json");
  } catch {
    return null;
  }
}

function readPersistSessionPref(): boolean {
  const file = prefsFilePath();
  if (!file) return true;
  try {
    if (!fs.existsSync(file)) return true;
    const parsed = JSON.parse(fs.readFileSync(file, "utf8")) as { persistSession?: boolean };
    return parsed.persistSession !== false;
  } catch {
    return true;
  }
}

function writePersistSessionPref(persistSession: boolean): void {
  const file = prefsFilePath();
  if (!file) return;
  try {
    fs.mkdirSync(path.dirname(file), { recursive: true });
    fs.writeFileSync(file, JSON.stringify({ persistSession }), "utf8");
  } catch {
    void 0;
  }
}

export function normalizeBrowserUrl(raw: string): string | null {
  const trimmed = raw.trim();
  if (!trimmed) return null;

  const hostPortMatch =
    /^([a-zA-Z0-9-]+(?:\.[a-zA-Z0-9-]+)*|\[[0-9a-fA-F:]+\]):(\d{1,5})(\/.*)?$/.exec(trimmed);
  if (hostPortMatch) {
    const port = Number(hostPortMatch[2]);
    if (port >= 1 && port <= 65_535) {
      try {
        return new URL(`http://${trimmed}`).href;
      } catch {
        return null;
      }
    }
  }

  const schemeMatch = /^([a-zA-Z][a-zA-Z0-9+.-]*):/.exec(trimmed);
  if (schemeMatch) {
    const scheme = schemeMatch[1].toLowerCase();
    if (scheme !== "http" && scheme !== "https") {
      return null;
    }
    try {
      return new URL(trimmed).href;
    } catch {
      return null;
    }
  }

  if (/^(localhost|127\.0\.0\.1|\[::1\])(:\d+)?(\/.*)?$/i.test(trimmed)) {
    try {
      return new URL(`http://${trimmed}`).href;
    } catch {
      return null;
    }
  }

  if (!/\s/.test(trimmed) && /^[^/\s]+\.[a-zA-Z]{2,}(:\d+)?(\/.*)?$/.test(trimmed)) {
    try {
      return new URL(`https://${trimmed}`).href;
    } catch {
      return null;
    }
  }

  return `https://www.google.com/search?q=${encodeURIComponent(trimmed)}`;
}

function clampBounds(bounds: BrowserBounds): BrowserBounds {
  return {
    x: Math.max(0, Math.round(bounds.x)),
    y: Math.max(0, Math.round(bounds.y)),
    width: Math.max(120, Math.round(bounds.width)),
    height: Math.max(120, Math.round(bounds.height)),
  };
}

function emptyNavState(tabs: BrowserTabState[] = [], activeTabId = ""): BrowserNavState {
  return {
    url: "",
    title: "",
    loading: false,
    canGoBack: false,
    canGoForward: false,
    error: null,
    activeTabId,
    tabs,
  };
}

interface ManagedTab {
  id: string;
  view: WebContentsView;
  state: BrowserTabState;
  ownerScopeId?: string;
  lastUsedAt: number;
}

export class EmbeddedBrowserManager {
  private tabs = new Map<string, ManagedTab>();
  private tabOrder: string[] = [];
  private activeTabId = "";
  private hostWindow: BrowserWindow | null = null;
  private lastBounds: BrowserBounds = { x: 0, y: 0, width: 480, height: 480 };
  private visible = false;
  private viewportMounted = false;
  private mountedTabId = "";
  private tabSeq = 0;
  private persistSession = readPersistSessionPref();
  private readonly store = new BrowserDataStore();
  private readonly downloadBoundSessions = new WeakSet<Session>();
  private scopeControlTimers = new Map<string, ReturnType<typeof setTimeout>>();
  private scopeControlStates = new Map<string, BrowserControlState>();
  private scopePaused = new Set<string>();

  setHostWindow(win: BrowserWindow | null): void {
    this.hostWindow = win;
  }

  private emitDownloads(): void {
    if (this.hostWindow && !this.hostWindow.isDestroyed()) {
      this.hostWindow.webContents.send(
        DESKTOP_IPC_CHANNELS.browserDownloadsChanged,
        this.store.getDownloads(),
      );
    }
  }

  private emitControlState(next: BrowserControlState): void {
    const key = next.scopeId?.trim() || GLOBAL_PAUSE_KEY;
    this.scopeControlStates.set(key, next);
    const prevTimer = this.scopeControlTimers.get(key);
    if (prevTimer) {
      clearTimeout(prevTimer);
      this.scopeControlTimers.delete(key);
    }
    if (this.hostWindow && !this.hostWindow.isDestroyed()) {
      this.hostWindow.webContents.send(DESKTOP_IPC_CHANNELS.browserControlStateChanged, next);
    }
    if (next.active) {
      const timer = setTimeout(() => {
        this.emitControlState({
          active: false,
          ...(next.scopeId ? { scopeId: next.scopeId } : {}),
          ...(next.tabId ? { tabId: next.tabId } : {}),
        });
      }, 6_000);
      this.scopeControlTimers.set(key, timer);
    }
  }

  private ensureDownloadHook(sess: Session): void {
    if (this.downloadBoundSessions.has(sess)) return;
    this.downloadBoundSessions.add(sess);

    sess.on("will-download", (_event, item) => {
      const url = item.getURL();
      const policy = this.store.evaluateSitePolicy(url, "download");
      if (policy.decision === "deny") {
        item.cancel();
        return;
      }

      const prefs = this.store.getPreferences();
      const filename = item.getFilename() || "download";
      if (!prefs.askBeforeDownload && policy.decision !== "ask") {
        const baseDir = prefs.downloadDir || app.getPath("downloads");
        try {
          fs.mkdirSync(baseDir, { recursive: true });
          const parsed = path.parse(filename);
          let candidate = path.join(baseDir, filename);
          let suffix = 1;
          while (fs.existsSync(candidate) && suffix < 100) {
            candidate = path.join(baseDir, `${parsed.name} (${suffix++})${parsed.ext}`);
          }
          item.setSavePath(candidate);
        } catch {
          void 0;
        }
      }

      const dlId = `dl-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`;
      const startedAt = Date.now();
      const push = (state: BrowserDownloadItem["state"]) => {
        this.store.upsertDownload({
          id: dlId,
          filename,
          url,
          savePath: item.getSavePath() || "",
          totalBytes: item.getTotalBytes(),
          receivedBytes: item.getReceivedBytes(),
          state,
          startedAt,
        });
        this.emitDownloads();
      };

      push("progressing");
      item.on("updated", (_ev, st) => {
        push(st === "interrupted" ? "interrupted" : "progressing");
      });
      item.once("done", (_ev, st) => {
        push(st === "completed" ? "completed" : st === "cancelled" ? "cancelled" : "interrupted");
      });
    });
  }

  private activePartition(): string {
    return this.persistSession ? BROWSER_PERSIST_PARTITION : BROWSER_EPHEMERAL_PARTITION;
  }

  private buildSnapshot(): BrowserNavState {
    const tabList = this.tabOrder
      .map((id) => this.tabs.get(id)?.state)
      .filter((t): t is BrowserTabState => Boolean(t));
    const active = this.tabs.get(this.activeTabId)?.state;
    if (!active) {
      return emptyNavState(tabList, "");
    }
    return {
      url: active.url,
      title: active.title,
      loading: active.loading,
      canGoBack: active.canGoBack,
      canGoForward: active.canGoForward,
      error: active.error,
      activeTabId: active.id,
      tabs: tabList,
    };
  }

  private emitSnapshot(): BrowserNavState {
    const snapshot = this.buildSnapshot();
    if (this.hostWindow && !this.hostWindow.isDestroyed()) {
      this.hostWindow.webContents.send(DESKTOP_IPC_CHANNELS.browserStateChanged, snapshot);
    }
    return snapshot;
  }

  private syncVisibility(): void {
    const canRender =
      this.visible &&
      this.viewportMounted &&
      this.lastBounds.width >= 120 &&
      this.lastBounds.height >= 120;
    for (const [id, tab] of this.tabs) {
      const shouldShow = canRender && id === this.activeTabId && Boolean(tab.state.url);
      if (shouldShow) {
        tab.view.setBounds(this.lastBounds);
      }
      tab.view.setVisible(shouldShow);
    }
  }

  private evictLruTabIfNeeded(): void {
    while (this.tabOrder.length >= MAX_TABS) {
      let victim: ManagedTab | null = null;
      for (const tab of this.tabs.values()) {
        if (tab.id === this.activeTabId || tab.id === this.mountedTabId) continue;
        if (!victim || tab.lastUsedAt < victim.lastUsedAt) {
          victim = tab;
        }
      }
      if (!victim) {
        const firstId = this.tabOrder.find((id) => id !== this.mountedTabId) ?? this.tabOrder[0];
        if (!firstId) break;
        this.closeTab(firstId);
      } else {
        this.closeTab(victim.id);
      }
    }
  }

  private createManagedTab(
    win: BrowserWindow,
    requestedId?: string,
    ownerScopeId?: string,
  ): ManagedTab {
    if (this.hostWindow && this.hostWindow !== win) {
      this.destroy();
    }
    this.hostWindow = win;
    this.evictLruTabIfNeeded();

    const cleanScopeId = ownerScopeId?.trim() || undefined;
    const partition = this.activePartition();
    const activeSess = session.fromPartition(partition);
    this.ensureDownloadHook(activeSess);
    const cleanUa = activeSess
      .getUserAgent()
      .replace(/\sElectron\/[^\s]+/g, "")
      .replace(/\sSora\/[^\s]+/gi, "");
    if (cleanUa && cleanUa !== activeSess.getUserAgent()) {
      activeSess.setUserAgent(cleanUa);
    }

    const view = new WebContentsView({
      webPreferences: {
        partition,
        contextIsolation: true,
        nodeIntegration: false,
        sandbox: true,
        spellcheck: false,
      },
    });

    const id = requestedId?.trim() || `tab-${++this.tabSeq}`;
    const managed: ManagedTab = {
      id,
      view,
      ownerScopeId: cleanScopeId,
      lastUsedAt: Date.now(),
      state: {
        id,
        url: "",
        title: "",
        favicon: "",
        loading: false,
        canGoBack: false,
        canGoForward: false,
        error: null,
        ...(cleanScopeId ? { ownerScopeId: cleanScopeId } : {}),
      },
    };

    const wc = view.webContents;

    wc.setWindowOpenHandler(({ url }) => {
      const safe = normalizeBrowserUrl(url);
      if (safe) {
        if (this.hostWindow && !this.hostWindow.isDestroyed()) {
          this.hostWindow.webContents.send(DESKTOP_IPC_CHANNELS.browserOpenTabRequested, {
            url: safe,
            ...(managed.ownerScopeId ? { scopeId: managed.ownerScopeId } : {}),
            source: "popup",
          });
        } else {
          void wc.loadURL(safe);
        }
      }
      return { action: "deny" };
    });

    wc.on("will-navigate", (event, url) => {
      try {
        const parsed = new URL(url);
        if (parsed.protocol !== "http:" && parsed.protocol !== "https:") {
          event.preventDefault();
        }
      } catch {
        event.preventDefault();
      }
    });

    const syncTab = (patch: Partial<BrowserTabState> = {}) => {
      if (!this.tabs.has(id)) return;
      const history = wc.navigationHistory;
      managed.state = {
        ...managed.state,
        url: wc.getURL() || managed.state.url,
        title: wc.getTitle() || managed.state.title,
        canGoBack: history ? history.canGoBack() : false,
        canGoForward: history ? history.canGoForward() : false,
        ...patch,
      };
      this.syncVisibility();
      this.emitSnapshot();
    };

    wc.on("did-start-loading", () => syncTab({ loading: true, error: null }));
    wc.on("did-stop-loading", () => syncTab({ loading: false }));
    wc.on("did-navigate", (_e, url) => {
      syncTab({ url, error: null });
      this.store.recordHistory(url, wc.getTitle() || "");
    });
    wc.on("did-navigate-in-page", (_e, url) => {
      syncTab({ url });
      this.store.recordHistory(url, wc.getTitle() || "");
    });
    wc.on("page-title-updated", (_e, title) => {
      syncTab({ title });
      const curUrl = wc.getURL();
      if (curUrl) this.store.recordHistory(curUrl, title);
    });
    wc.on("found-in-page", (_e, result) => {
      if (this.hostWindow && !this.hostWindow.isDestroyed()) {
        const payload: BrowserFindResult = {
          tabId: id,
          activeMatchOrdinal: result.activeMatchOrdinal,
          matches: result.matches,
          finalUpdate: result.finalUpdate,
        };
        this.hostWindow.webContents.send(DESKTOP_IPC_CHANNELS.browserFindResult, payload);
      }
    });
    wc.on("page-favicon-updated", (_e, favicons) => {
      const icon = favicons[0] ?? "";
      if (icon) syncTab({ favicon: icon });
    });
    wc.on("did-fail-load", (_e, errorCode, errorDescription, validatedUrl, isMainFrame) => {
      if (!isMainFrame || errorCode === -3) return;
      syncTab({
        loading: false,
        url: validatedUrl || managed.state.url,
        error: errorDescription || `Load error (${errorCode})`,
      });
    });

    win.contentView.addChildView(view);
    view.setVisible(false);
    this.tabs.set(id, managed);
    this.tabOrder.push(id);
    return managed;
  }

  private tabsForScope(scopeId?: string): ManagedTab[] {
    const clean = scopeId?.trim();
    const list: ManagedTab[] = [];
    for (const id of this.tabOrder) {
      const tab = this.tabs.get(id);
      if (!tab) continue;
      if (!clean || tab.ownerScopeId === clean) list.push(tab);
    }
    return list;
  }

  private ensureTab(
    win: BrowserWindow,
    tabId?: string,
    scopeId?: string,
    activate = true,
  ): ManagedTab {
    const key = tabId?.trim();
    const cleanScope = scopeId?.trim() || undefined;
    if (key) {
      if (this.hostWindow === win) {
        const existing = this.tabs.get(key);
        if (existing) {
          existing.lastUsedAt = Date.now();
          if (cleanScope && !existing.ownerScopeId) {
            existing.ownerScopeId = cleanScope;
            existing.state = { ...existing.state, ownerScopeId: cleanScope };
          }
          if (activate) this.activeTabId = existing.id;
          return existing;
        }
      }
      const created = this.createManagedTab(win, key, cleanScope);
      if (activate) this.activeTabId = created.id;
      return created;
    }
    if (this.hostWindow === win && this.activeTabId) {
      const existing = this.tabs.get(this.activeTabId);
      if (existing && (!cleanScope || existing.ownerScopeId === cleanScope)) {
        existing.lastUsedAt = Date.now();
        return existing;
      }
    }
    const created = this.createManagedTab(win, undefined, cleanScope);
    if (activate) this.activeTabId = created.id;
    return created;
  }

  mount(
    win: BrowserWindow | null,
    bounds: BrowserBounds,
    url?: string,
    tabId?: string,
    scopeId?: string,
  ): BrowserNavState {
    if (!win || win.isDestroyed()) return this.buildSnapshot();
    this.lastBounds = clampBounds(bounds);
    this.viewportMounted = true;
    this.visible = true;
    const tab = this.ensureTab(win, tabId, scopeId, true);
    this.mountedTabId = tab.id;
    if (url) {
      const normalized = normalizeBrowserUrl(url);
      const currentLoaded = tab.state.url || tab.view.webContents.getURL();
      if (normalized && normalized !== currentLoaded) {
        tab.state = { ...tab.state, url: normalized, loading: true, error: null };
        this.syncVisibility();
        void tab.view.webContents.loadURL(normalized);
        return this.emitSnapshot();
      }
    }
    this.syncVisibility();
    return this.emitSnapshot();
  }

  createTab(
    win: BrowserWindow | null,
    bounds: BrowserBounds,
    url?: string,
    scopeId?: string,
  ): BrowserNavState {
    if (!win || win.isDestroyed()) return this.buildSnapshot();
    this.lastBounds = clampBounds(bounds);
    this.visible = true;
    const tab = this.createManagedTab(win, undefined, scopeId);
    this.activeTabId = tab.id;
    if (url) {
      const normalized = normalizeBrowserUrl(url);
      if (normalized) {
        tab.state = { ...tab.state, url: normalized, loading: true, error: null };
        this.syncVisibility();
        void tab.view.webContents.loadURL(normalized);
        return this.emitSnapshot();
      }
    }
    this.syncVisibility();
    return this.emitSnapshot();
  }

  switchTab(win: BrowserWindow | null, tabId: string, bounds?: BrowserBounds): BrowserNavState {
    if (!win || win.isDestroyed()) return this.buildSnapshot();
    const tab = this.tabs.get(tabId);
    if (!tab) return this.buildSnapshot();
    tab.lastUsedAt = Date.now();
    if (bounds) this.lastBounds = clampBounds(bounds);
    this.activeTabId = tabId;
    this.visible = this.viewportMounted;
    this.syncVisibility();
    return this.emitSnapshot();
  }

  closeScope(scopeId: string): void {
    const clean = scopeId.trim();
    if (!clean) return;
    const ids = Array.from(this.tabs.values())
      .filter((t) => t.ownerScopeId === clean)
      .map((t) => t.id);
    for (const id of ids) {
      this.closeTab(id);
    }
    this.scopePaused.delete(clean);
    const timer = this.scopeControlTimers.get(clean);
    if (timer) {
      clearTimeout(timer);
      this.scopeControlTimers.delete(clean);
    }
    this.scopeControlStates.delete(clean);
  }

  closeTab(tabId: string): BrowserNavState {
    const tab = this.tabs.get(tabId);
    if (!tab) return this.buildSnapshot();
    const idx = this.tabOrder.indexOf(tabId);
    this.tabs.delete(tabId);
    if (idx >= 0) this.tabOrder.splice(idx, 1);

    try {
      if (this.hostWindow && !this.hostWindow.isDestroyed()) {
        this.hostWindow.contentView.removeChildView(tab.view);
      }
    } catch {
      void 0;
    }
    try {
      const wc = tab.view.webContents as unknown as { close?: () => void };
      wc.close?.();
    } catch {
      void 0;
    }

    if (this.activeTabId === tabId) {
      const nextId = this.tabOrder[Math.min(idx, this.tabOrder.length - 1)] ?? "";
      this.activeTabId = nextId;
    }
    this.syncVisibility();
    return this.emitSnapshot();
  }

  setBounds(bounds: BrowserBounds, tabId?: string): void {
    this.lastBounds = clampBounds(bounds);
    const targetId = tabId?.trim() || this.activeTabId;
    const active = this.tabs.get(targetId);
    if (
      active &&
      this.visible &&
      this.viewportMounted &&
      targetId === this.activeTabId &&
      active.state.url
    ) {
      active.view.setBounds(this.lastBounds);
    }
  }

  hide(tabId?: string): void {
    if (tabId?.trim()) {
      const key = tabId.trim();
      const tab = this.tabs.get(key);
      if (tab) tab.view.setVisible(false);
      if (this.activeTabId === key || this.mountedTabId === key) {
        this.visible = false;
        this.viewportMounted = false;
        this.mountedTabId = "";
      }
      return;
    }
    this.visible = false;
    this.viewportMounted = false;
    this.mountedTabId = "";
    for (const tab of this.tabs.values()) {
      tab.view.setVisible(false);
    }
  }

  navigate(
    win: BrowserWindow | null,
    rawUrl: string,
    tabId?: string,
    scopeId?: string,
  ): BrowserNavState {
    if (!win || win.isDestroyed()) return this.buildSnapshot();
    const tab = this.ensureTab(win, tabId, scopeId, true);
    const normalized = normalizeBrowserUrl(rawUrl);
    if (!normalized) {
      tab.state = { ...tab.state, error: "Unsupported URL" };
      return this.emitSnapshot();
    }
    if (this.viewportMounted) {
      this.visible = true;
    }
    tab.state = { ...tab.state, url: normalized, loading: true, error: null };
    this.syncVisibility();
    void tab.view.webContents.loadURL(normalized);
    return this.emitSnapshot();
  }

  goBack(tabId?: string): BrowserNavState {
    const tab = this.tabs.get(tabId?.trim() || this.activeTabId);
    const history = tab?.view.webContents.navigationHistory;
    if (history?.canGoBack()) {
      history.goBack();
    }
    return this.buildSnapshot();
  }

  goForward(tabId?: string): BrowserNavState {
    const tab = this.tabs.get(tabId?.trim() || this.activeTabId);
    const history = tab?.view.webContents.navigationHistory;
    if (history?.canGoForward()) {
      history.goForward();
    }
    return this.buildSnapshot();
  }

  reload(tabId?: string): BrowserNavState {
    const tab = this.tabs.get(tabId?.trim() || this.activeTabId);
    if (tab && tab.state.url) {
      tab.view.webContents.reload();
    }
    return this.buildSnapshot();
  }

  stop(tabId?: string): BrowserNavState {
    const tab = this.tabs.get(tabId?.trim() || this.activeTabId);
    if (tab) {
      tab.view.webContents.stop();
      tab.state = { ...tab.state, loading: false };
      return this.emitSnapshot();
    }
    return this.buildSnapshot();
  }

  async getPageContext(tabId?: string): Promise<BrowserPageContext | null> {
    const tab = this.tabs.get(tabId?.trim() || this.activeTabId);
    if (!tab) return null;
    const wc = tab.view.webContents;
    const url = wc.getURL();
    if (!url) return null;
    try {
      const result = (await wc.executeJavaScript(
        `(() => ({
          url: window.location.href || "",
          title: document.title || "",
          text: (document.body ? document.body.innerText : "").slice(0, 12000)
        }))()`,
        true,
      )) as BrowserPageContext;
      return result;
    } catch {
      return {
        url,
        title: wc.getTitle() || "",
        text: "",
      };
    }
  }

  async cancelElementPick(tabId?: string): Promise<void> {
    const tab = this.tabs.get(tabId?.trim() || this.activeTabId);
    if (!tab) return;
    const wc = tab.view.webContents;
    if (wc.isDestroyed()) return;
    try {
      await wc.executeJavaScript(
        `(() => { if (typeof window.__orbitCancelElementPicker === "function") window.__orbitCancelElementPicker(); })()`,
        true,
      );
    } catch {
      void 0;
    }
  }

  async pickElement(tabId?: string): Promise<BrowserElementCapture | null> {
    const resolvedTabId = tabId?.trim() || this.activeTabId;
    const tab = this.tabs.get(resolvedTabId);
    if (!tab) return null;
    const wc = tab.view.webContents;
    if (wc.isDestroyed() || !wc.getURL()) return null;

    await this.cancelElementPick(resolvedTabId);

    const pickerScript = `(() => new Promise((resolve) => {
      const HOST_ID = "__orbit_element_picker_host__";
      const existing = document.getElementById(HOST_ID);
      if (existing) existing.remove();
      if (typeof window.__orbitCancelElementPicker === "function") {
        try { window.__orbitCancelElementPicker(); } catch {}
      }

      const host = document.createElement("div");
      host.id = HOST_ID;
      host.style.cssText = "position:fixed;inset:0;z-index:2147483647;pointer-events:none;contain:layout style;";
      const shadow = host.attachShadow({ mode: "closed" });

      const box = document.createElement("div");
      box.style.cssText = "position:fixed;display:none;pointer-events:none;box-sizing:border-box;border:2px solid #2563EB;background:rgba(37,99,235,0.10);border-radius:4px;transition:all 40ms ease-out;";

      const tagPill = document.createElement("div");
      tagPill.style.cssText = "position:fixed;display:none;pointer-events:none;padding:2px 7px;border-radius:5px;background:#14161D;color:#F8FAFC;font:500 11px/1.4 ui-monospace,SFMono-Regular,Menlo,monospace;white-space:nowrap;box-shadow:0 4px 12px rgba(0,0,0,0.22);";

      shadow.appendChild(box);
      shadow.appendChild(tagPill);
      (document.documentElement || document.body).appendChild(host);

      const prevCursor = document.documentElement.style.cursor;
      document.documentElement.style.cursor = "crosshair";

      let hovered = null;
      let done = false;

      const buildSelector = (el) => {
        if (!el || el.nodeType !== 1) return "";
        const uiId = el.getAttribute("data-ui-id");
        if (uiId) return '[data-ui-id="' + uiId.replace(/"/g, '\\\\"') + '"]';
        if (el.id && /^[A-Za-z_][A-Za-z0-9_-]*$/.test(el.id)) return "#" + el.id;
        const aria = el.getAttribute("aria-label");
        if (aria && aria.length <= 40) {
          return el.tagName.toLowerCase() + '[aria-label="' + aria.replace(/"/g, '\\\\"') + '"]';
        }
        const parts = [];
        let cur = el;
        let depth = 0;
        while (cur && cur.nodeType === 1 && depth < 4) {
          const tag = cur.tagName.toLowerCase();
          if (tag === "html" || tag === "body") break;
          if (cur.id && /^[A-Za-z_][A-Za-z0-9_-]*$/.test(cur.id)) {
            parts.unshift("#" + cur.id);
            break;
          }
          let seg = tag;
          const parent = cur.parentElement;
          if (parent) {
            const siblings = Array.from(parent.children).filter((c) => c.tagName === cur.tagName);
            if (siblings.length > 1) {
              seg += ":nth-of-type(" + (siblings.indexOf(cur) + 1) + ")";
            }
          }
          parts.unshift(seg);
          cur = parent;
          depth++;
        }
        return parts.join(" > ") || el.tagName.toLowerCase();
      };

      const updateHighlight = (el) => {
        if (!el || el === host || host.contains(el)) {
          box.style.display = "none";
          tagPill.style.display = "none";
          return;
        }
        const r = el.getBoundingClientRect();
        if (r.width < 2 || r.height < 2) {
          box.style.display = "none";
          tagPill.style.display = "none";
          return;
        }
        box.style.display = "block";
        box.style.left = r.left + "px";
        box.style.top = r.top + "px";
        box.style.width = r.width + "px";
        box.style.height = r.height + "px";

        const label = el.tagName.toLowerCase() + "  " + Math.round(r.width) + "×" + Math.round(r.height);
        tagPill.textContent = label;
        tagPill.style.display = "block";
        const pillTop = r.top >= 26 ? r.top - 24 : Math.min(window.innerHeight - 24, r.bottom + 6);
        const pillLeft = Math.max(6, Math.min(window.innerWidth - 180, r.left));
        tagPill.style.left = pillLeft + "px";
        tagPill.style.top = pillTop + "px";
      };

      const cleanup = () => {
        if (done) return;
        done = true;
        window.removeEventListener("mousemove", onMove, true);
        window.removeEventListener("mousedown", onBlock, true);
        window.removeEventListener("mouseup", onBlock, true);
        window.removeEventListener("click", onClick, true);
        window.removeEventListener("keydown", onKeyDown, true);
        window.removeEventListener("scroll", onScroll, true);
        document.documentElement.style.cursor = prevCursor;
        host.remove();
        delete window.__orbitCancelElementPicker;
      };

      const onMove = (e) => {
        const el = document.elementFromPoint(e.clientX, e.clientY);
        hovered = el;
        updateHighlight(el);
      };

      const onScroll = () => {
        if (hovered) updateHighlight(hovered);
      };

      const onBlock = (e) => {
        e.preventDefault();
        e.stopPropagation();
        e.stopImmediatePropagation();
      };

      const onClick = (e) => {
        e.preventDefault();
        e.stopPropagation();
        e.stopImmediatePropagation();
        const el = document.elementFromPoint(e.clientX, e.clientY) || hovered;
        if (!el) {
          cleanup();
          resolve(null);
          return;
        }
        const r = el.getBoundingClientRect();
        const payload = {
          url: window.location.href || "",
          title: document.title || "",
          selector: buildSelector(el),
          tagName: el.tagName.toLowerCase(),
          text: ((el.innerText || el.textContent || el.getAttribute("aria-label") || el.getAttribute("alt") || "").replace(/\\s+/g, " ").trim()).slice(0, 400),
          rect: {
            x: Math.max(0, r.left),
            y: Math.max(0, r.top),
            width: Math.max(1, Math.min(r.width, window.innerWidth - Math.max(0, r.left))),
            height: Math.max(1, Math.min(r.height, window.innerHeight - Math.max(0, r.top))),
          },
          viewportWidth: window.innerWidth,
          viewportHeight: window.innerHeight,
        };
        cleanup();
        requestAnimationFrame(() => requestAnimationFrame(() => resolve(payload)));
      };

      const onKeyDown = (e) => {
        if (e.key === "Escape") {
          e.preventDefault();
          e.stopPropagation();
          cleanup();
          resolve(null);
        }
      };

      window.__orbitCancelElementPicker = () => {
        cleanup();
        resolve(null);
      };

      window.addEventListener("mousemove", onMove, true);
      window.addEventListener("mousedown", onBlock, true);
      window.addEventListener("mouseup", onBlock, true);
      window.addEventListener("click", onClick, true);
      window.addEventListener("keydown", onKeyDown, true);
      window.addEventListener("scroll", onScroll, true);
    }))()`;

    try {
      const picked = (await wc.executeJavaScript(pickerScript, true)) as {
        url: string;
        title: string;
        selector: string;
        tagName: string;
        text: string;
        rect: { x: number; y: number; width: number; height: number };
        viewportWidth: number;
        viewportHeight: number;
      } | null;

      if (!picked || wc.isDestroyed()) return null;

      const zoom = wc.getZoomFactor() || 1;
      const pad = 4;
      const viewW = Math.max(1, Math.round((picked.viewportWidth || this.lastBounds.width) * zoom));
      const viewH = Math.max(1, Math.round((picked.viewportHeight || this.lastBounds.height) * zoom));
      const x = Math.max(0, Math.floor(picked.rect.x * zoom) - pad);
      const y = Math.max(0, Math.floor(picked.rect.y * zoom) - pad);
      const width = Math.max(8, Math.min(viewW - x, Math.ceil(picked.rect.width * zoom) + pad * 2));
      const height = Math.max(8, Math.min(viewH - y, Math.ceil(picked.rect.height * zoom) + pad * 2));

      let screenshotBase64 = "";
      try {
        const image = await wc.capturePage({ x, y, width, height });
        if (!image.isEmpty()) {
          screenshotBase64 = image.toPNG().toString("base64");
        }
      } catch {
        screenshotBase64 = "";
      }

      return {
        tabId: resolvedTabId,
        url: picked.url || wc.getURL(),
        title: picked.title || wc.getTitle() || "",
        selector: picked.selector || picked.tagName || "element",
        tagName: picked.tagName || "element",
        text: picked.text || "",
        rect: { x, y, width, height },
        screenshotBase64,
        screenshotMimeType: "image/png",
      };
    } catch {
      return null;
    }
  }

  async captureScreenshot(tabId?: string): Promise<BrowserScreenshotResult | null> {
    const tab = this.tabs.get(tabId?.trim() || this.activeTabId);
    if (!tab) return null;
    const wc = tab.view.webContents;
    if (wc.isDestroyed() || !wc.getURL()) return null;
    try {
      const image = await wc.capturePage();
      if (image.isEmpty()) return null;
      return {
        url: wc.getURL(),
        title: wc.getTitle() || "",
        dataBase64: image.toPNG().toString("base64"),
        mimeType: "image/png",
      };
    } catch {
      return null;
    }
  }

  findInPage(
    text: string,
    options?: { forward?: boolean; findNext?: boolean; tabId?: string },
  ): void {
    const tab = this.tabs.get(options?.tabId?.trim() || this.activeTabId);
    if (!tab || tab.view.webContents.isDestroyed()) return;
    const query = text.trim();
    if (!query) {
      tab.view.webContents.stopFindInPage("clearSelection");
      return;
    }
    tab.view.webContents.findInPage(query, {
      forward: options?.forward ?? true,
      findNext: options?.findNext ?? false,
    });
  }

  stopFindInPage(tabId?: string): void {
    const tab = this.tabs.get(tabId?.trim() || this.activeTabId);
    if (!tab || tab.view.webContents.isDestroyed()) return;
    tab.view.webContents.stopFindInPage("clearSelection");
  }

  setZoom(factor: number, tabId?: string): number {
    const clamped = Math.min(2.5, Math.max(0.5, Math.round(factor * 100) / 100));
    const tab = this.tabs.get(tabId?.trim() || this.activeTabId);
    if (!tab || tab.view.webContents.isDestroyed()) return clamped;
    tab.view.webContents.setZoomFactor(clamped);
    return tab.view.webContents.getZoomFactor();
  }

  getZoom(tabId?: string): number {
    const tab = this.tabs.get(tabId?.trim() || this.activeTabId);
    if (!tab || tab.view.webContents.isDestroyed()) return 1;
    return Math.round(tab.view.webContents.getZoomFactor() * 100) / 100;
  }

  print(tabId?: string): void {
    const tab = this.tabs.get(tabId?.trim() || this.activeTabId);
    if (!tab || tab.view.webContents.isDestroyed()) return;
    tab.view.webContents.print({});
  }

  getPreferences(): BrowserPreferences {
    return this.store.getPreferences();
  }

  updatePreferences(patch: Partial<BrowserPreferences>): BrowserPreferences {
    return this.store.updatePreferences(patch);
  }

  getHistory(query?: string): BrowserHistoryEntry[] {
    return this.store.getHistory(query);
  }

  deleteHistoryItem(id: string): BrowserHistoryEntry[] {
    return this.store.deleteHistoryItem(id);
  }

  clearHistory(): void {
    this.store.clearHistory();
  }

  getDownloads(): BrowserDownloadItem[] {
    return this.store.getDownloads();
  }

  clearDownloads(): void {
    this.store.clearDownloads();
    this.emitDownloads();
  }

  async openDownload(savePath: string): Promise<void> {
    const clean = savePath.trim();
    if (!clean) return;
    if (fs.existsSync(clean)) {
      shell.showItemInFolder(clean);
    }
  }

  stopAgentControl(scopeId?: string): void {
    const cleanScope = scopeId?.trim() || undefined;
    this.scopePaused.add(cleanScope || GLOBAL_PAUSE_KEY);
    this.emitControlState({
      active: false,
      paused: true,
      ...(cleanScope ? { scopeId: cleanScope } : {}),
    });
  }

  resumeAgentControl(scopeId?: string): void {
    const cleanScope = scopeId?.trim() || undefined;
    if (cleanScope) {
      this.scopePaused.delete(cleanScope);
      this.scopePaused.delete(GLOBAL_PAUSE_KEY);
    } else {
      this.scopePaused.clear();
    }
    this.emitControlState({
      active: false,
      paused: false,
      ...(cleanScope ? { scopeId: cleanScope } : {}),
    });
  }

  private waitForLoadSettle(wc: Electron.WebContents, timeoutMs = 10_000): Promise<void> {
    return new Promise((resolve) => {
      if (!wc.isLoadingMainFrame()) {
        setTimeout(resolve, 250);
        return;
      }
      let settled = false;
      const done = () => {
        if (settled) return;
        settled = true;
        clearTimeout(timer);
        wc.off("did-stop-loading", done);
        wc.off("did-fail-load", onFail);
        setTimeout(resolve, 200);
      };
      const onFail = (
        _e: Electron.Event,
        _errorCode: number,
        _errorDescription: string,
        _validatedURL: string,
        isMainFrame: boolean,
      ) => {
        if (isMainFrame) done();
      };
      const timer = setTimeout(done, timeoutMs);
      wc.once("did-stop-loading", done);
      wc.on("did-fail-load", onFail);
    });
  }

  async executeAgentAction(payload: Record<string, unknown>): Promise<Record<string, unknown>> {
    const prefs = this.store.getPreferences();
    if (!prefs.browserUseEnabled) {
      return {
        ok: false,
        error: "Browser Use is disabled in Desktop Browser Settings.",
      };
    }

    const action = String(payload.action ?? "").trim().toLowerCase();
    const approved = Boolean(payload.approved);
    const requestedTabId = typeof payload.tabId === "string" ? payload.tabId.trim() : "";
    const scopeId =
      (typeof payload.scopeId === "string" ? payload.scopeId.trim() : "") ||
      (typeof payload.botId === "string" ? payload.botId.trim() : "");

    if (!action) {
      return { ok: false, error: "Missing browser action" };
    }

    if (this.scopePaused.has(GLOBAL_PAUSE_KEY) || (scopeId && this.scopePaused.has(scopeId))) {
      return { ok: false, error: "Browser control was paused by the user. Resume Sora in the browser bar to continue." };
    }

    if (action === "history") {
      if (prefs.historyAccessPolicy === "deny") {
        return { ok: false, error: "Browser history access is denied by user settings." };
      }
      if (prefs.historyAccessPolicy === "ask" && !approved) {
        return {
          ok: false,
          permissionRequired: true,
          reason: "Allow access to built-in browser history",
          origin: "browser://history",
        };
      }
      const query = typeof payload.query === "string" ? payload.query : "";
      return { ok: true, items: this.store.getHistory(query).slice(0, 50) };
    }

    const scopeTabs = this.tabsForScope(scopeId || undefined);
    const latestScopeTab = scopeTabs.reduce<ManagedTab | null>(
      (best, cur) => (!best || cur.lastUsedAt > best.lastUsedAt ? cur : best),
      null,
    );
    const mountedTab = this.mountedTabId ? this.tabs.get(this.mountedTabId) : undefined;
    const mountedMatchesScope = Boolean(
      this.viewportMounted &&
        mountedTab &&
        (!scopeId || mountedTab.ownerScopeId === scopeId || !mountedTab.ownerScopeId),
    );
    const activeForScope =
      (mountedMatchesScope ? mountedTab : undefined) ||
      latestScopeTab ||
      (!scopeId ? this.tabs.get(this.activeTabId) : undefined) ||
      null;

    if (action === "tabs") {
      return {
        ok: true,
        activeTabId: activeForScope?.id ?? "",
        tabs: scopeTabs.map((t) => t.state),
      };
    }

    if (action === "close_tab") {
      const target = requestedTabId || activeForScope?.id || "";
      const targetTab = target ? this.tabs.get(target) : undefined;
      if (!targetTab) return { ok: false, error: "No tab to close" };
      if (scopeId && targetTab.ownerScopeId && targetTab.ownerScopeId !== scopeId) {
        return { ok: false, error: "Tab does not belong to this bot." };
      }
      this.closeTab(target);
      const remaining = this.tabsForScope(scopeId || undefined);
      return {
        ok: true,
        activeTabId: remaining[remaining.length - 1]?.id ?? "",
        tabs: remaining.map((t) => t.state),
      };
    }

    if (action === "switch_tab") {
      const targetTab = requestedTabId ? this.tabs.get(requestedTabId) : undefined;
      if (!targetTab) {
        return { ok: false, error: "Tab not found" };
      }
      if (scopeId && targetTab.ownerScopeId && targetTab.ownerScopeId !== scopeId) {
        return { ok: false, error: "Tab does not belong to this bot." };
      }
      const snap = this.switchTab(this.hostWindow, requestedTabId);
      return { ok: true, activeTabId: snap.activeTabId, url: snap.url, title: snap.title };
    }

    if (action === "navigate" || action === "open" || action === "new_tab") {
      const rawUrl = String(payload.url ?? "").trim();
      const normalized = normalizeBrowserUrl(rawUrl);
      if (!normalized) {
        return { ok: false, error: "Invalid URL" };
      }
      const policy = this.store.evaluateSitePolicy(normalized, "browse");
      if (policy.decision === "deny") {
        return { ok: false, error: `Access to ${policy.origin} is blocked by browser site permissions.` };
      }
      if (policy.decision === "ask" && !approved) {
        return {
          ok: false,
          permissionRequired: true,
          origin: policy.origin,
          reason: `Allow Sora to browse ${policy.origin}`,
        };
      }
      if (!this.hostWindow || this.hostWindow.isDestroyed()) {
        return { ok: false, error: "Desktop window is not available." };
      }

      if (requestedTabId) {
        const existingReq = this.tabs.get(requestedTabId);
        if (existingReq && scopeId && existingReq.ownerScopeId && existingReq.ownerScopeId !== scopeId) {
          return { ok: false, error: "Tab does not belong to this bot." };
        }
      }

      const prevMountedTabId = this.mountedTabId;
      const shouldRequestRendererTab =
        action === "new_tab" || (scopeId ? scopeTabs.length === 0 && !requestedTabId : this.tabOrder.length === 0);
      const assignedTabId = shouldRequestRendererTab
        ? requestedTabId || `browser-agent-${++this.tabSeq}`
        : requestedTabId || activeForScope?.id || undefined;
      if (shouldRequestRendererTab) {
        this.hostWindow.webContents.send(DESKTOP_IPC_CHANNELS.browserOpenTabRequested, {
          url: normalized,
          ...(scopeId ? { scopeId } : {}),
          tabId: assignedTabId,
          source: "agent",
        });
        const deadline = Date.now() + 450;
        while (Date.now() < deadline) {
          if (
            this.viewportMounted &&
            this.mountedTabId &&
            (this.mountedTabId === assignedTabId || (action !== "new_tab" && this.mountedTabId !== prevMountedTabId))
          ) {
            break;
          }
          await new Promise((r) => setTimeout(r, 25));
        }
      }

      const resolvedTabId =
        assignedTabId ||
        (mountedMatchesScope && this.mountedTabId ? this.mountedTabId : undefined) ||
        undefined;
      const shouldActivate =
        !this.viewportMounted || !mountedTab || !scopeId || mountedTab.ownerScopeId === scopeId || resolvedTabId === this.mountedTabId;
      const tab = this.ensureTab(this.hostWindow, resolvedTabId, scopeId || undefined, shouldActivate);
      this.emitControlState({
        active: true,
        action: "navigate",
        url: normalized,
        tabId: tab.id,
        ...(scopeId ? { scopeId } : {}),
      });
      this.visible = this.viewportMounted;
      const alreadyNavigatingTarget =
        tab.state.url === normalized && (tab.state.loading || tab.view.webContents.getURL() === normalized);
      if (!alreadyNavigatingTarget) {
        tab.state = { ...tab.state, url: normalized, loading: true, error: null };
        this.syncVisibility();
        this.emitSnapshot();
        try {
          await tab.view.webContents.loadURL(normalized);
        } catch {
          // loadURL may reject on redirects; waitForLoadSettle checks final state
        }
      } else {
        this.syncVisibility();
        this.emitSnapshot();
      }
      await this.waitForLoadSettle(tab.view.webContents);
      return {
        ok: true,
        tabId: tab.id,
        url: tab.view.webContents.getURL(),
        title: tab.view.webContents.getTitle(),
      };
    }

    const tab = requestedTabId ? this.tabs.get(requestedTabId) : activeForScope;
    if (!tab || tab.view.webContents.isDestroyed()) {
      return { ok: false, error: "No active browser tab. Call browser(action=\"navigate\", url=...) first." };
    }
    if (scopeId && tab.ownerScopeId && tab.ownerScopeId !== scopeId) {
      return { ok: false, error: "Tab does not belong to this bot." };
    }
    tab.lastUsedAt = Date.now();
    const wc = tab.view.webContents;
    const currentUrl = wc.getURL();
    if (currentUrl) {
      const policy = this.store.evaluateSitePolicy(currentUrl, "browse");
      if (policy.decision === "deny") {
        return { ok: false, error: `Access to ${policy.origin} is blocked by browser site permissions.` };
      }
      if (policy.decision === "ask" && !approved) {
        return {
          ok: false,
          permissionRequired: true,
          origin: policy.origin,
          reason: `Allow Sora to interact with ${policy.origin}`,
        };
      }
    }

    this.emitControlState({
      active: true,
      action,
      url: currentUrl,
      tabId: tab.id,
      ...(scopeId ? { scopeId } : {}),
    });

    if (action === "back") {
      this.goBack(tab.id);
      await this.waitForLoadSettle(wc, 5000);
      return { ok: true, tabId: tab.id, url: wc.getURL(), title: wc.getTitle() };
    }
    if (action === "forward") {
      this.goForward(tab.id);
      await this.waitForLoadSettle(wc, 5000);
      return { ok: true, tabId: tab.id, url: wc.getURL(), title: wc.getTitle() };
    }
    if (action === "reload") {
      this.reload(tab.id);
      await this.waitForLoadSettle(wc, 8000);
      return { ok: true, tabId: tab.id, url: wc.getURL(), title: wc.getTitle() };
    }
    if (action === "screenshot") {
      const shot = await this.captureScreenshot(tab.id);
      if (!shot) return { ok: false, error: "Failed to capture screenshot" };
      return {
        ok: true,
        tabId: tab.id,
        url: shot.url,
        title: shot.title,
        imageBase64: shot.dataBase64,
        mimeType: shot.mimeType,
      };
    }
    if (action === "snapshot") {
      const snap = (await wc.executeJavaScript(
        `(() => {
          const prev = document.querySelectorAll("[data-orbit-ref]");
          for (const p of prev) p.removeAttribute("data-orbit-ref");
          const selector = 'a[href],button,input,textarea,select,[role="button"],[role="link"],[role="tab"],[role="menuitem"],[role="checkbox"],[role="switch"],[contenteditable="true"]';
          const nodes = Array.from(document.querySelectorAll(selector));
          const elements = [];
          let refId = 1;
          for (const el of nodes) {
            if (elements.length >= 120) break;
            const r = el.getBoundingClientRect();
            const style = window.getComputedStyle(el);
            if (r.width < 2 || r.height < 2 || style.visibility === "hidden" || style.display === "none") continue;
            if (r.bottom < -120 || r.top > window.innerHeight + 360) continue;
            const ref = String(refId++);
            el.setAttribute("data-orbit-ref", ref);
            const tag = el.tagName.toLowerCase();
            const role = el.getAttribute("role") || (tag === "a" ? "link" : tag === "button" ? "button" : tag);
            const label = (
              el.getAttribute("aria-label") ||
              el.getAttribute("placeholder") ||
              el.innerText ||
              el.getAttribute("title") ||
              el.getAttribute("name") ||
              ""
            ).replace(/\\s+/g, " ").trim().slice(0, 120);
            const val = "value" in el && typeof el.value === "string" && el.type !== "password" ? el.value.slice(0, 80) : "";
            const href = tag === "a" ? (el.getAttribute("href") || "").slice(0, 140) : "";
            elements.push({ ref, role, tag, label, value: val, href, disabled: Boolean(el.disabled) });
          }
          const text = (document.body ? document.body.innerText : "").replace(/\\n{3,}/g, "\\n\\n").trim().slice(0, 6000);
          return {
            url: window.location.href,
            title: document.title,
            scrollY: Math.round(window.scrollY),
            scrollHeight: Math.round(document.documentElement.scrollHeight),
            viewportHeight: window.innerHeight,
            elements,
            text,
          };
        })()`,
        true,
      )) as Record<string, unknown>;
      return { ok: true, tabId: tab.id, ...snap };
    }
    if (action === "click") {
      const ref = typeof payload.ref === "string" ? payload.ref.trim() : "";
      const selector = typeof payload.selector === "string" ? payload.selector.trim() : "";
      if (!ref && !selector) return { ok: false, error: "Provide ref or selector to click" };
      const clicked = (await wc.executeJavaScript(
        `((ref, selector) => {
          const el = ref ? document.querySelector('[data-orbit-ref="' + CSS.escape(ref) + '"]') : document.querySelector(selector);
          if (!el) return { ok: false, error: "Element not found" };
          el.scrollIntoView({ block: "center", inline: "nearest", behavior: "instant" });
          el.focus?.();
          el.click();
          return { ok: true, tag: el.tagName.toLowerCase(), text: (el.innerText || el.getAttribute("aria-label") || "").trim().slice(0, 120) };
        })(${JSON.stringify(ref)}, ${JSON.stringify(selector)})`,
        true,
      )) as Record<string, unknown>;
      await this.waitForLoadSettle(wc, 3000);
      return { ...clicked, tabId: tab.id, url: wc.getURL(), title: wc.getTitle() };
    }
    if (action === "type") {
      const ref = typeof payload.ref === "string" ? payload.ref.trim() : "";
      const selector = typeof payload.selector === "string" ? payload.selector.trim() : "";
      const text = typeof payload.text === "string" ? payload.text : "";
      const clear = payload.clear !== false;
      const submit = Boolean(payload.submit);
      const typed = (await wc.executeJavaScript(
        `((ref, selector, text, clear, submit) => {
          const el = ref
            ? document.querySelector('[data-orbit-ref="' + CSS.escape(ref) + '"]')
            : selector
              ? document.querySelector(selector)
              : document.activeElement;
          if (!el) return { ok: false, error: "Target input not found" };
          el.scrollIntoView({ block: "center", inline: "nearest", behavior: "instant" });
          el.focus?.();
          if (el.isContentEditable) {
            if (clear) el.textContent = "";
            el.textContent = (el.textContent || "") + text;
            el.dispatchEvent(new Event("input", { bubbles: true }));
          } else if ("value" in el) {
            const proto = el.tagName === "TEXTAREA" ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
            const setter = Object.getOwnPropertyDescriptor(proto, "value")?.set;
            const nextVal = clear ? text : String(el.value || "") + text;
            if (setter) setter.call(el, nextVal);
            else el.value = nextVal;
            el.dispatchEvent(new Event("input", { bubbles: true }));
            el.dispatchEvent(new Event("change", { bubbles: true }));
          } else {
            return { ok: false, error: "Element is not editable" };
          }
          if (submit) {
            el.dispatchEvent(new KeyboardEvent("keydown", { key: "Enter", code: "Enter", bubbles: true }));
            el.dispatchEvent(new KeyboardEvent("keyup", { key: "Enter", code: "Enter", bubbles: true }));
            el.form?.requestSubmit?.();
          }
          return { ok: true, tag: el.tagName.toLowerCase() };
        })(${JSON.stringify(ref)}, ${JSON.stringify(selector)}, ${JSON.stringify(text)}, ${JSON.stringify(clear)}, ${JSON.stringify(submit)})`,
        true,
      )) as Record<string, unknown>;
      if (submit) await this.waitForLoadSettle(wc, 4000);
      return { ...typed, tabId: tab.id, url: wc.getURL(), title: wc.getTitle() };
    }
    if (action === "press") {
      const key = typeof payload.key === "string" && payload.key.trim() ? payload.key.trim() : "Enter";
      wc.sendInputEvent({ type: "keyDown", keyCode: key });
      wc.sendInputEvent({ type: "keyUp", keyCode: key });
      await new Promise((r) => setTimeout(r, 200));
      return { ok: true, tabId: tab.id, key, url: wc.getURL() };
    }
    if (action === "scroll") {
      const direction = typeof payload.direction === "string" ? payload.direction : "down";
      const amount = typeof payload.amount === "number" && Number.isFinite(payload.amount) ? payload.amount : 520;
      const pos = (await wc.executeJavaScript(
        `((dir, amt) => {
          if (dir === "top") window.scrollTo({ top: 0, behavior: "instant" });
          else if (dir === "bottom") window.scrollTo({ top: document.documentElement.scrollHeight, behavior: "instant" });
          else if (dir === "up") window.scrollBy({ top: -Math.abs(amt), behavior: "instant" });
          else window.scrollBy({ top: Math.abs(amt), behavior: "instant" });
          return { scrollY: Math.round(window.scrollY), scrollHeight: Math.round(document.documentElement.scrollHeight) };
        })(${JSON.stringify(direction)}, ${JSON.stringify(amount)})`,
        true,
      )) as Record<string, unknown>;
      return { ok: true, tabId: tab.id, ...pos };
    }
    if (action === "cdp") {
      if (!prefs.cdpEnabled) {
        return {
          ok: false,
          error: "Full CDP access is disabled. Enable it in Desktop Browser Settings -> Developer options.",
        };
      }
      const method = typeof payload.method === "string" ? payload.method.trim() : "";
      if (!method) return { ok: false, error: "Missing CDP method" };
      const params =
        payload.params && typeof payload.params === "object"
          ? (payload.params as Record<string, unknown>)
          : undefined;
      try {
        if (!wc.debugger.isAttached()) {
          wc.debugger.attach("1.3");
        }
        const cdpResult = await wc.debugger.sendCommand(method, params);
        return { ok: true, tabId: tab.id, result: cdpResult };
      } catch (err) {
        return { ok: false, error: err instanceof Error ? err.message : "CDP command failed" };
      }
    }

    return { ok: false, error: `Unsupported browser action: ${action}` };
  }

  async getStorageSummary(): Promise<BrowserStorageSummary> {
    try {
      const cookies = await session.fromPartition(BROWSER_PERSIST_PARTITION).cookies.get({});
      const domainCounts = new Map<string, number>();
      for (const c of cookies) {
        const domain = (c.domain || "").replace(/^\.+/, "").toLowerCase();
        if (!domain) continue;
        domainCounts.set(domain, (domainCounts.get(domain) ?? 0) + 1);
      }
      const sites = Array.from(domainCounts.entries())
        .map(([domain, cookieCount]) => ({ domain, cookieCount }))
        .sort((a, b) => b.cookieCount - a.cookieCount || a.domain.localeCompare(b.domain));
      return {
        persistSession: this.persistSession,
        totalCookies: cookies.length,
        sites,
      };
    } catch {
      return {
        persistSession: this.persistSession,
        totalCookies: 0,
        sites: [],
      };
    }
  }

  async setPersistSession(persist: boolean): Promise<BrowserStorageSummary> {
    const next = Boolean(persist);
    if (next !== this.persistSession) {
      this.persistSession = next;
      writePersistSessionPref(next);
      this.destroy();
      this.emitSnapshot();
    }
    return this.getStorageSummary();
  }

  async clearDomainCookies(domain: string): Promise<BrowserStorageSummary> {
    const target = domain.trim().replace(/^\.+/, "").toLowerCase();
    if (!target) return this.getStorageSummary();
    try {
      const sess = session.fromPartition(BROWSER_PERSIST_PARTITION);
      const all = await sess.cookies.get({});
      for (const c of all) {
        const normalized = (c.domain || "").replace(/^\.+/, "").toLowerCase();
        if (normalized === target || normalized.endsWith(`.${target}`)) {
          const scheme = c.secure ? "https" : "http";
          const host = (c.domain || target).replace(/^\.+/, "");
          const cookiePath = c.path || "/";
          await sess.cookies.remove(`${scheme}://${host}${cookiePath}`, c.name).catch(() => void 0);
        }
      }
      await sess.cookies.flushStore();
    } catch {
      void 0;
    }
    return this.getStorageSummary();
  }

  async clearCache(): Promise<void> {
    try {
      await session.fromPartition(BROWSER_PERSIST_PARTITION).clearCache();
      await session.fromPartition(BROWSER_EPHEMERAL_PARTITION).clearCache();
    } catch {
      void 0;
    }
  }

  async clearAllData(): Promise<BrowserStorageSummary> {
    try {
      const sess = session.fromPartition(BROWSER_PERSIST_PARTITION);
      await sess.clearStorageData();
      await sess.clearCache();
      await sess.cookies.flushStore();
      await session.fromPartition(BROWSER_EPHEMERAL_PARTITION).clearStorageData();
    } catch {
      void 0;
    }
    return this.getStorageSummary();
  }

  async flushCookies(): Promise<void> {
    try {
      await session.fromPartition(BROWSER_PERSIST_PARTITION).cookies.flushStore();
    } catch {
      void 0;
    }
  }

  destroy(): void {
    const win = this.hostWindow;
    const allTabs = Array.from(this.tabs.values());
    this.tabs.clear();
    this.tabOrder = [];
    this.activeTabId = "";
    this.hostWindow = null;
    this.visible = false;
    this.viewportMounted = false;
    this.mountedTabId = "";
    this.scopePaused.clear();
    this.scopeControlStates.clear();
    for (const timer of this.scopeControlTimers.values()) {
      clearTimeout(timer);
    }
    this.scopeControlTimers.clear();
    for (const tab of allTabs) {
      try {
        if (win && !win.isDestroyed()) {
          win.contentView.removeChildView(tab.view);
        }
      } catch {
        void 0;
      }
      try {
        const wc = tab.view.webContents as unknown as { close?: () => void };
        wc.close?.();
      } catch {
        void 0;
      }
    }
  }
}

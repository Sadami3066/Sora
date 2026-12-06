import { create } from "zustand";
import type { OpenPreviewTarget } from "../api/types";
import { browserCloseScope, browserCloseTab, browserHide } from "../platform/bridge";

const WIDTH_STORAGE_KEY = "sora:workbenchWidth";
const DEFAULT_WIDTH = 520;
const MIN_WIDTH = 360;
const MAX_WIDTH = 1080;

function clampWidth(width: number): number {
  return Math.min(MAX_WIDTH, Math.max(MIN_WIDTH, Math.round(width)));
}

function readInitialWidth(): number {
  if (typeof window === "undefined") return DEFAULT_WIDTH;
  try {
    const raw = Number(window.localStorage.getItem(WIDTH_STORAGE_KEY));
    if (Number.isFinite(raw) && raw > 0) return clampWidth(raw);
  } catch {
    return DEFAULT_WIDTH;
  }
  return DEFAULT_WIDTH;
}

export function previewTargetKey(target: OpenPreviewTarget): string {
  if (target.source === "fs") {
    return `fs:${target.deviceId ?? "local"}:${target.root}:${target.path}`;
  }
  if (target.source === "group-artifact") {
    return `gart:${target.groupId}:${target.botRef}:${target.artifactId ?? target.path}`;
  }
  return target.source === "workspace"
    ? `ws:${target.botId}:${target.path}`
    : `art:${target.sessionId}:${target.artifactId ?? target.path}`;
}

export type FilesViewMode = "tree" | "editor";

export interface WorkbenchTab {
  id: string;
  panelId: string;
  title?: string;
  payload?: Record<string, unknown> | null;
}

export interface BotWorkbenchState {
  open: boolean;
  tabs: WorkbenchTab[];
  activeTabId: string;
  activePanelId: string;
  filesViewMode: FilesViewMode;
  filesCurrentPath: string;
  contextPayload: Record<string, unknown> | null;
  openFiles: OpenPreviewTarget[];
  activeFileKey: string | null;
  draftByFileKey: Record<string, string>;
  baselineByFileKey: Record<string, string>;
}

export function createEmptyBotWorkbenchState(): BotWorkbenchState {
  return {
    open: false,
    tabs: [],
    activeTabId: "",
    activePanelId: "new-tab",
    filesViewMode: "tree",
    filesCurrentPath: "",
    contextPayload: null,
    openFiles: [],
    activeFileKey: null,
    draftByFileKey: {},
    baselineByFileKey: {},
  };
}

let tabSeq = 1;
function createTab(
  panelId: string,
  payload?: Record<string, unknown> | null,
  explicitId?: string,
): WorkbenchTab {
  return {
    id: explicitId?.trim() || `wb-tab-${tabSeq++}`,
    panelId,
    payload: payload ?? null,
  };
}

function normalizePanelId(panelId: string): string {
  if (panelId === "preview" || panelId === "session-inspector") return "files";
  return panelId;
}

const MULTI_INSTANCE_PANELS = new Set(["terminal", "browser", "new-tab"]);

function deleteRemoteOrLocalTerminal(termId: unknown): void {
  if (typeof termId !== "string" || !termId.trim()) return;
  void import("./connectionStore").then(({ useConnectionStore }) => {
    void useConnectionStore.getState().client?.deleteTerminal(termId).catch(() => void 0);
  });
}

function cleanupScopeResources(scopeKey: string, scopeState?: BotWorkbenchState): void {
  if (scopeState) {
    for (const tab of scopeState.tabs) {
      if (tab.panelId === "terminal") {
        deleteRemoteOrLocalTerminal(tab.payload?.termId);
      }
    }
  }
  void browserCloseScope(scopeKey);
}

function snapshotTopLevel(s: WorkbenchStoreState): BotWorkbenchState {
  return {
    open: s.open,
    tabs: s.tabs,
    activeTabId: s.activeTabId,
    activePanelId: s.activePanelId,
    filesViewMode: s.filesViewMode,
    filesCurrentPath: s.filesCurrentPath,
    contextPayload: s.contextPayload,
    openFiles: s.openFiles,
    activeFileKey: s.activeFileKey,
    draftByFileKey: s.draftByFileKey,
    baselineByFileKey: s.baselineByFileKey,
  };
}

function withActiveScope(
  s: WorkbenchStoreState,
  updater: (scope: BotWorkbenchState) => BotWorkbenchState,
): Partial<WorkbenchStoreState> {
  const scopeKey = s.activeScopeKey || "home";
  const current = s.scopes[scopeKey] ?? snapshotTopLevel(s);
  const next = updater(current);
  return {
    ...next,
    scopes: {
      ...s.scopes,
      [scopeKey]: next,
    },
  };
}

export interface WorkbenchStoreState extends BotWorkbenchState {
  activeScopeKey: string;
  scopes: Record<string, BotWorkbenchState>;
  width: number;
  overlayCount: number;
  setActiveScope: (scopeKey: string) => void;
  pruneScope: (scopeKey: string) => void;
  pruneDeviceScopes: (deviceId: string) => void;
  pruneRemoteScopes: () => void;
  openPanel: (panelId: string, payload?: Record<string, unknown>) => void;
  addTab: (panelId: string, payload?: Record<string, unknown>, explicitTabId?: string) => void;
  openBrowserTabInScope: (
    scopeKey: string,
    payload?: Record<string, unknown> | null,
    explicitTabId?: string,
  ) => void;
  replaceTab: (tabId: string, panelId: string, payload?: Record<string, unknown>) => void;
  selectTab: (tabId: string) => void;
  closeTab: (tabId: string) => void;
  updateTabTitle: (tabId: string, title: string) => void;
  setTabPayload: (tabId: string, patch: Record<string, unknown>, scopeKey?: string) => void;
  togglePanel: (panelId: string) => void;
  toggleWorkbench: () => void;
  close: () => void;
  setWidth: (width: number, persist?: boolean) => void;
  setFilesViewMode: (mode: FilesViewMode) => void;
  setFilesCurrentPath: (relPath: string) => void;
  openFileInPreview: (target: OpenPreviewTarget) => void;
  closePreviewFile: (key: string) => void;
  setActivePreviewFile: (key: string) => void;
  setFileDraft: (key: string, val: string | undefined) => void;
  setFileBaseline: (key: string, val: string | undefined) => void;
  clearFileDraft: (key: string) => void;
  pushOverlay: () => void;
  popOverlay: () => void;
}

const initialEmpty = createEmptyBotWorkbenchState();

export const useWorkbenchStore = create<WorkbenchStoreState>((set) => ({
  ...initialEmpty,
  activeScopeKey: "home",
  scopes: { home: initialEmpty },
  width: readInitialWidth(),
  overlayCount: 0,

  setActiveScope: (rawScopeKey) =>
    set((s) => {
      const nextKey = rawScopeKey.trim() || "home";
      if (nextKey === s.activeScopeKey) {
        if (s.scopes[nextKey]) return s;
        return {
          scopes: { ...s.scopes, [nextKey]: snapshotTopLevel(s) },
        };
      }
      void browserHide();
      const prevKey = s.activeScopeKey || "home";
      const savedPrev = snapshotTopLevel(s);
      const nextScope = s.scopes[nextKey] ?? createEmptyBotWorkbenchState();
      return {
        activeScopeKey: nextKey,
        ...nextScope,
        scopes: {
          ...s.scopes,
          [prevKey]: savedPrev,
          [nextKey]: nextScope,
        },
      };
    }),

  pruneScope: (rawScopeKey) =>
    set((s) => {
      const scopeKey = rawScopeKey.trim();
      if (!scopeKey) return s;
      const targetScope = s.scopes[scopeKey] ?? (s.activeScopeKey === scopeKey ? snapshotTopLevel(s) : undefined);
      cleanupScopeResources(scopeKey, targetScope);
      const nextScopes = { ...s.scopes };
      delete nextScopes[scopeKey];
      if (s.activeScopeKey === scopeKey) {
        const blank = createEmptyBotWorkbenchState();
        nextScopes[scopeKey] = blank;
        return {
          ...blank,
          scopes: nextScopes,
        };
      }
      return { scopes: nextScopes };
    }),

  pruneDeviceScopes: (deviceId) =>
    set((s) => {
      const cleanId = deviceId.trim();
      if (!cleanId) return s;
      const prefix = `remote:${cleanId}:`;
      const nextScopes = { ...s.scopes };
      let changed = false;
      for (const [key, scopeState] of Object.entries(nextScopes)) {
        const matchesRemoteBot = key.startsWith(prefix);
        const fsFromDevice = scopeState.openFiles.filter(
          (f) => f.source === "fs" && f.deviceId === cleanId,
        );
        if (matchesRemoteBot) {
          cleanupScopeResources(key, scopeState);
          delete nextScopes[key];
          changed = true;
        } else if (fsFromDevice.length > 0) {
          const remaining = scopeState.openFiles.filter(
            (f) => !(f.source === "fs" && f.deviceId === cleanId),
          );
          const nextActive =
            remaining.length > 0
              ? (remaining.some((f) => previewTargetKey(f) === scopeState.activeFileKey)
                  ? scopeState.activeFileKey
                  : previewTargetKey(remaining[remaining.length - 1]))
              : null;
          nextScopes[key] = {
            ...scopeState,
            openFiles: remaining,
            activeFileKey: nextActive,
            filesViewMode: remaining.length === 0 ? "tree" : scopeState.filesViewMode,
          };
          changed = true;
        }
      }
      if (!changed) return s;
      if (s.activeScopeKey.startsWith(prefix)) {
        const blank = createEmptyBotWorkbenchState();
        return { ...blank, scopes: nextScopes };
      }
      const refreshedActive = nextScopes[s.activeScopeKey] ?? snapshotTopLevel(s);
      return { ...refreshedActive, scopes: nextScopes };
    }),

  pruneRemoteScopes: () =>
    set((s) => {
      const nextScopes = { ...s.scopes };
      let changed = false;
      for (const [key, scopeState] of Object.entries(nextScopes)) {
        if (key.startsWith("remote:")) {
          cleanupScopeResources(key, scopeState);
          delete nextScopes[key];
          changed = true;
        }
      }
      if (!changed) return s;
      if (s.activeScopeKey.startsWith("remote:")) {
        const blank = createEmptyBotWorkbenchState();
        return { ...blank, scopes: nextScopes };
      }
      return { scopes: nextScopes };
    }),

  openPanel: (panelId, payload) =>
    set((s) =>
      withActiveScope(s, (cur) => {
        const resolvedId = normalizePanelId(panelId);
        const nextFilesMode =
          panelId === "preview"
            ? cur.openFiles.length > 0
              ? "editor"
              : "tree"
            : cur.filesViewMode;

        const existing = cur.tabs.find((t) => t.panelId === resolvedId);
        if (existing) {
          const nextTabs =
            payload !== undefined
              ? cur.tabs.map((t) => (t.id === existing.id ? { ...t, payload } : t))
              : cur.tabs;
          return {
            ...cur,
            open: true,
            tabs: nextTabs,
            activeTabId: existing.id,
            activePanelId: resolvedId,
            filesViewMode: nextFilesMode,
            contextPayload: payload ?? existing.payload ?? null,
          };
        }

        const created = createTab(resolvedId, payload ?? null);
        return {
          ...cur,
          open: true,
          tabs: [...cur.tabs, created],
          activeTabId: created.id,
          activePanelId: resolvedId,
          filesViewMode: nextFilesMode,
          contextPayload: payload ?? null,
        };
      }),
    ),

  addTab: (panelId, payload, explicitTabId) =>
    set((s) =>
      withActiveScope(s, (cur) => {
        const resolvedId = normalizePanelId(panelId);
        if (resolvedId === "new-tab") {
          const existingNewTab = cur.tabs.find((t) => t.panelId === "new-tab");
          if (existingNewTab) {
            return {
              ...cur,
              open: true,
              activeTabId: existingNewTab.id,
              activePanelId: "new-tab",
              contextPayload: existingNewTab.payload ?? null,
            };
          }
        }
        if (!MULTI_INSTANCE_PANELS.has(resolvedId)) {
          const existing = cur.tabs.find((t) => t.panelId === resolvedId);
          if (existing) {
            return {
              ...cur,
              open: true,
              activeTabId: existing.id,
              activePanelId: resolvedId,
              contextPayload: payload ?? existing.payload ?? null,
            };
          }
        }
        if (explicitTabId) {
          const existingById = cur.tabs.find((t) => t.id === explicitTabId);
          if (existingById) {
            const nextTabs =
              payload !== undefined
                ? cur.tabs.map((t) =>
                    t.id === explicitTabId ? { ...t, payload: { ...(t.payload ?? {}), ...payload } } : t,
                  )
                : cur.tabs;
            return {
              ...cur,
              open: true,
              tabs: nextTabs,
              activeTabId: existingById.id,
              activePanelId: existingById.panelId,
              contextPayload: payload ?? existingById.payload ?? null,
            };
          }
        }
        const hasExistingTerm =
          resolvedId === "terminal" && cur.tabs.some((t) => t.panelId === "terminal");
        const nextPayload =
          hasExistingTerm && payload?.fresh === undefined
            ? { ...(payload ?? {}), fresh: true }
            : (payload ?? null);
        const created = createTab(resolvedId, nextPayload, explicitTabId);
        return {
          ...cur,
          open: true,
          tabs: [...cur.tabs, created],
          activeTabId: created.id,
          activePanelId: resolvedId,
          contextPayload: nextPayload,
        };
      }),
    ),

  openBrowserTabInScope: (scopeKey, payload, explicitTabId) =>
    set((s) => {
      const targetKey = scopeKey.trim() || s.activeScopeKey || "home";
      const applyUpdate = (cur: BotWorkbenchState, forceOpen: boolean): BotWorkbenchState => {
        if (explicitTabId) {
          const existingById = cur.tabs.find((t) => t.id === explicitTabId);
          if (existingById) {
            const nextPayload = payload ?? existingById.payload ?? null;
            return {
              ...cur,
              open: forceOpen ? true : cur.open,
              tabs: cur.tabs.map((t) => (t.id === explicitTabId ? { ...t, payload: nextPayload } : t)),
              activeTabId: existingById.id,
              activePanelId: "browser",
              contextPayload: nextPayload,
            };
          }
        }
        const existingBrowser = cur.tabs.find((t) => t.panelId === "browser");
        if (existingBrowser && (!cur.open || cur.activeTabId !== existingBrowser.id)) {
          const nextPayload = payload ?? existingBrowser.payload ?? null;
          return {
            ...cur,
            open: forceOpen ? true : cur.open,
            tabs: cur.tabs.map((t) => (t.id === existingBrowser.id ? { ...t, payload: nextPayload } : t)),
            activeTabId: existingBrowser.id,
            activePanelId: "browser",
            contextPayload: nextPayload,
          };
        }
        const created = createTab("browser", payload ?? null, explicitTabId);
        return {
          ...cur,
          open: forceOpen ? true : cur.open,
          tabs: [...cur.tabs, created],
          activeTabId: created.id,
          activePanelId: "browser",
          contextPayload: payload ?? null,
        };
      };

      const isCurrent = targetKey === s.activeScopeKey;
      const cur = s.scopes[targetKey] ?? (isCurrent ? snapshotTopLevel(s) : createEmptyBotWorkbenchState());
      const next = applyUpdate(cur, true);
      if (isCurrent) {
        return {
          ...next,
          scopes: { ...s.scopes, [targetKey]: next },
        };
      }
      return {
        scopes: { ...s.scopes, [targetKey]: next },
      };
    }),

  replaceTab: (tabId, panelId, payload) =>
    set((s) =>
      withActiveScope(s, (cur) => {
        const resolvedId = normalizePanelId(panelId);
        if (!MULTI_INSTANCE_PANELS.has(resolvedId)) {
          const existing = cur.tabs.find((t) => t.panelId === resolvedId && t.id !== tabId);
          if (existing) {
            const filtered = cur.tabs.filter((t) => t.id !== tabId);
            return {
              ...cur,
              open: true,
              tabs: filtered,
              activeTabId: existing.id,
              activePanelId: resolvedId,
              contextPayload: payload ?? existing.payload ?? null,
            };
          }
        }
        const hasOtherTerm =
          resolvedId === "terminal" &&
          cur.tabs.some((t) => t.panelId === "terminal" && t.id !== tabId);
        const nextPayload =
          hasOtherTerm && payload?.fresh === undefined
            ? { ...(payload ?? {}), fresh: true }
            : (payload ?? null);
        return {
          ...cur,
          open: true,
          tabs: cur.tabs.map((t) =>
            t.id === tabId ? { ...t, panelId: resolvedId, title: undefined, payload: nextPayload } : t,
          ),
          activeTabId: tabId,
          activePanelId: resolvedId,
          contextPayload: nextPayload,
        };
      }),
    ),

  selectTab: (tabId) =>
    set((s) =>
      withActiveScope(s, (cur) => {
        const target = cur.tabs.find((t) => t.id === tabId);
        if (!target) return cur;
        return {
          ...cur,
          open: true,
          activeTabId: target.id,
          activePanelId: target.panelId,
          contextPayload: target.payload ?? null,
        };
      }),
    ),

  closeTab: (tabId) =>
    set((s) =>
      withActiveScope(s, (cur) => {
        const idx = cur.tabs.findIndex((t) => t.id === tabId);
        if (idx < 0) return cur;
        const closing = cur.tabs[idx];
        if (closing?.panelId === "browser") {
          void browserCloseTab(closing.id);
        } else if (closing?.panelId === "terminal") {
          deleteRemoteOrLocalTerminal(closing.payload?.termId);
        }
        const nextTabs = cur.tabs.filter((t) => t.id !== tabId);
        if (nextTabs.length === 0) {
          return {
            ...cur,
            open: false,
            tabs: [],
            activeTabId: "",
            contextPayload: null,
          };
        }
        if (cur.activeTabId === tabId) {
          const neighbor = nextTabs[Math.min(idx, nextTabs.length - 1)] ?? nextTabs[0];
          return {
            ...cur,
            tabs: nextTabs,
            activeTabId: neighbor.id,
            activePanelId: neighbor.panelId,
            contextPayload: neighbor.payload ?? null,
          };
        }
        return { ...cur, tabs: nextTabs };
      }),
    ),

  updateTabTitle: (tabId, title) =>
    set((s) =>
      withActiveScope(s, (cur) => {
        const tab = cur.tabs.find((t) => t.id === tabId);
        if (!tab || tab.title === title) return cur;
        return {
          ...cur,
          tabs: cur.tabs.map((t) => (t.id === tabId ? { ...t, title } : t)),
        };
      }),
    ),

  setTabPayload: (tabId, patch, explicitScopeKey) =>
    set((s) => {
      const scopeKey = explicitScopeKey?.trim() || s.activeScopeKey || "home";
      const isCurrent = scopeKey === s.activeScopeKey;
      const cur = s.scopes[scopeKey] ?? (isCurrent ? snapshotTopLevel(s) : undefined);
      if (!cur) return s;
      let updatedPayload: Record<string, unknown> | null = null;
      let changed = false;
      const nextTabs = cur.tabs.map((t) => {
        if (t.id !== tabId) return t;
        changed = true;
        updatedPayload = { ...(t.payload ?? {}), ...patch };
        return { ...t, payload: updatedPayload };
      });
      if (!changed) return s;
      const nextScope: BotWorkbenchState = {
        ...cur,
        tabs: nextTabs,
        contextPayload: cur.activeTabId === tabId ? updatedPayload : cur.contextPayload,
      };
      if (isCurrent) {
        return {
          ...nextScope,
          scopes: { ...s.scopes, [scopeKey]: nextScope },
        };
      }
      return {
        scopes: { ...s.scopes, [scopeKey]: nextScope },
      };
    }),

  togglePanel: (panelId) =>
    set((s) =>
      withActiveScope(s, (cur) => {
        const resolvedId = normalizePanelId(panelId);
        if (cur.open && cur.activePanelId === resolvedId) {
          return { ...cur, open: false };
        }
        const existing = cur.tabs.find((t) => t.panelId === resolvedId);
        if (existing) {
          return {
            ...cur,
            open: true,
            activeTabId: existing.id,
            activePanelId: resolvedId,
            contextPayload: existing.payload ?? null,
          };
        }
        const created = createTab(resolvedId, null);
        return {
          ...cur,
          open: true,
          tabs: [...cur.tabs, created],
          activeTabId: created.id,
          activePanelId: resolvedId,
          contextPayload: null,
        };
      }),
    ),

  toggleWorkbench: () =>
    set((s) =>
      withActiveScope(s, (cur) => {
        if (cur.open) {
          return { ...cur, open: false };
        }
        if (cur.tabs.length > 0) {
          return { ...cur, open: true };
        }
        const created = createTab("new-tab", null);
        return {
          ...cur,
          open: true,
          tabs: [created],
          activeTabId: created.id,
          activePanelId: "new-tab",
          contextPayload: null,
        };
      }),
    ),

  close: () => set((s) => withActiveScope(s, (cur) => ({ ...cur, open: false }))),

  setWidth: (width, persist = true) => {
    const clamped = clampWidth(width);
    if (persist && typeof window !== "undefined") {
      try {
        window.localStorage.setItem(WIDTH_STORAGE_KEY, String(clamped));
      } catch {
        void 0;
      }
    }
    set({ width: clamped });
  },

  setFilesViewMode: (mode) =>
    set((s) => withActiveScope(s, (cur) => ({ ...cur, filesViewMode: mode }))),

  setFilesCurrentPath: (relPath) =>
    set((s) => withActiveScope(s, (cur) => ({ ...cur, filesCurrentPath: relPath }))),

  openFileInPreview: (target) =>
    set((s) =>
      withActiveScope(s, (cur) => {
        const key = previewTargetKey(target);
        const exists = cur.openFiles.some((f) => previewTargetKey(f) === key);
        const existingTab = cur.tabs.find((t) => t.panelId === "files");
        const filesTab = existingTab ?? createTab("files", null);
        const nextTabs = existingTab ? cur.tabs : [...cur.tabs, filesTab];
        return {
          ...cur,
          open: true,
          tabs: nextTabs,
          activeTabId: filesTab.id,
          activePanelId: "files",
          filesViewMode: "editor",
          openFiles: exists ? cur.openFiles : [...cur.openFiles.slice(-11), target],
          activeFileKey: key,
        };
      }),
    ),

  closePreviewFile: (key) =>
    set((s) =>
      withActiveScope(s, (cur) => {
        const idx = cur.openFiles.findIndex((f) => previewTargetKey(f) === key);
        if (idx < 0) return cur;
        const nextFiles = cur.openFiles.filter((f) => previewTargetKey(f) !== key);
        let nextActive = cur.activeFileKey;
        if (cur.activeFileKey === key) {
          const neighbor = nextFiles[idx] ?? nextFiles[idx - 1] ?? null;
          nextActive = neighbor ? previewTargetKey(neighbor) : null;
        }
        const nextDrafts = { ...cur.draftByFileKey };
        delete nextDrafts[key];
        const nextBaselines = { ...cur.baselineByFileKey };
        delete nextBaselines[key];
        return {
          ...cur,
          openFiles: nextFiles,
          activeFileKey: nextActive,
          filesViewMode: nextFiles.length === 0 ? "tree" : cur.filesViewMode,
          draftByFileKey: nextDrafts,
          baselineByFileKey: nextBaselines,
        };
      }),
    ),

  setActivePreviewFile: (key) =>
    set((s) =>
      withActiveScope(s, (cur) => ({
        ...cur,
        activeFileKey: key,
        filesViewMode: "editor",
      })),
    ),

  setFileDraft: (key, val) =>
    set((s) =>
      withActiveScope(s, (cur) => {
        if (val === undefined) {
          if (!(key in cur.draftByFileKey)) return cur;
          const next = { ...cur.draftByFileKey };
          delete next[key];
          return { ...cur, draftByFileKey: next };
        }
        return {
          ...cur,
          draftByFileKey: { ...cur.draftByFileKey, [key]: val },
        };
      }),
    ),

  setFileBaseline: (key, val) =>
    set((s) =>
      withActiveScope(s, (cur) => {
        if (val === undefined) {
          if (!(key in cur.baselineByFileKey)) return cur;
          const next = { ...cur.baselineByFileKey };
          delete next[key];
          return { ...cur, baselineByFileKey: next };
        }
        return {
          ...cur,
          baselineByFileKey: { ...cur.baselineByFileKey, [key]: val },
        };
      }),
    ),

  clearFileDraft: (key) =>
    set((s) =>
      withActiveScope(s, (cur) => {
        if (!(key in cur.draftByFileKey) && !(key in cur.baselineByFileKey)) return cur;
        const nextDrafts = { ...cur.draftByFileKey };
        delete nextDrafts[key];
        const nextBaselines = { ...cur.baselineByFileKey };
        delete nextBaselines[key];
        return {
          ...cur,
          draftByFileKey: nextDrafts,
          baselineByFileKey: nextBaselines,
        };
      }),
    ),

  pushOverlay: () => set((s) => ({ overlayCount: s.overlayCount + 1 })),
  popOverlay: () => set((s) => ({ overlayCount: Math.max(0, s.overlayCount - 1) })),
}));

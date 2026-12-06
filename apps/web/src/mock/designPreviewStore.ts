import { create } from "zustand";
import type { ManagementSectionId } from "../features/management/ManagementWorkspace";

export type UiStyleId = "native" | "editorial" | "workbench";

export const UI_STYLE_OPTIONS: Array<{
  id: UiStyleId;
  labelZh: string;
  labelEn: string;
  hintZh: string;
  hintEn: string;
}> = [
  {
    id: "native",
    labelZh: "A 原生极简",
    labelEn: "A · Native",
    hintZh: "Linear / macOS · 平铺分栏",
    hintEn: "Linear / macOS · Flat split",
  },
  {
    id: "editorial",
    labelZh: "B 阅读手账",
    labelEn: "B · Editorial",
    hintZh: "Things / Notion · 无框留白",
    hintEn: "Things / Notion · Borderless",
  },
  {
    id: "workbench",
    labelZh: "C 硬核工具",
    labelEn: "C · Workbench",
    hintZh: "Zed / Raycast · 浮动偏好窗",
    hintEn: "Zed / Raycast · Modal prefs",
  },
];

const UI_STYLE_KEY = "sora:uiStyle:v1";

export function isMockMode(): boolean {
  if (!import.meta.env.DEV || typeof window === "undefined") return false;
  try {
    const params = new URLSearchParams(window.location.search);
    return params.get("mock") === "1" || params.get("mock") === "true";
  } catch {
    return false;
  }
}

function normalizeUiStyle(raw?: string | null): UiStyleId {
  if (raw === "editorial" || raw === "workbench" || raw === "native") {
    return raw;
  }
  return "native";
}

function readInitialUiStyle(): UiStyleId {
  if (typeof window === "undefined") return "native";
  try {
    if (import.meta.env.DEV) {
      const fromQuery = new URLSearchParams(window.location.search).get("style");
      if (fromQuery === "native" || fromQuery === "editorial" || fromQuery === "workbench") {
        return fromQuery;
      }
    }
    return normalizeUiStyle(window.localStorage.getItem(UI_STYLE_KEY));
  } catch {
    return "native";
  }
}

export function applyUiStyleAttribute(style: UiStyleId): void {
  if (typeof document === "undefined") return;
  document.documentElement.dataset.uiStyle = style;
}

export type PreviewJumpCommand =
  | { kind: "rich_chat" }
  | { kind: "empty_hero" }
  | { kind: "super_main" }
  | { kind: "management"; section: ManagementSectionId };

export interface DesignPreviewState {
  uiStyle: UiStyleId;
  panelOpen: boolean;
  inspectMode: boolean;
  hostOfflineSim: boolean;
  lastCopiedId: string | null;
  pendingJump: (PreviewJumpCommand & { tick: number }) | null;

  setUiStyle: (style: UiStyleId) => void;
  setPanelOpen: (open: boolean) => void;
  togglePanel: () => void;
  setInspectMode: (on: boolean) => void;
  setHostOfflineSim: (offline: boolean) => void;
  setLastCopiedId: (id: string | null) => void;
  requestJump: (cmd: PreviewJumpCommand) => void;
  clearPendingJump: () => void;
}

const initialStyle = readInitialUiStyle();
applyUiStyleAttribute(initialStyle);

export const useDesignPreviewStore = create<DesignPreviewState>((set) => ({
  uiStyle: initialStyle,
  panelOpen: isMockMode(),
  inspectMode: false,
  hostOfflineSim: false,
  lastCopiedId: null,
  pendingJump: null,

  setUiStyle: (uiStyle) => {
    applyUiStyleAttribute(uiStyle);
    if (typeof window !== "undefined") {
      try {
        window.localStorage.setItem(UI_STYLE_KEY, uiStyle);
      } catch {
        // ignore storage errors
      }
    }
    set({ uiStyle });
  },

  setPanelOpen: (panelOpen) => set({ panelOpen }),
  togglePanel: () => set((s) => ({ panelOpen: !s.panelOpen })),
  setInspectMode: (inspectMode) => set({ inspectMode }),
  setHostOfflineSim: (hostOfflineSim) => set({ hostOfflineSim }),
  setLastCopiedId: (lastCopiedId) => set({ lastCopiedId }),
  requestJump: (cmd) => set({ pendingJump: { ...cmd, tick: Date.now() } }),
  clearPendingJump: () => set({ pendingJump: null }),
}));

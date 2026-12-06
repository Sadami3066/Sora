import { contextBridge, ipcRenderer } from "electron";
import {
  DESKTOP_IPC_CHANNELS,
  type BrowserBounds,
  type BrowserControlState,
  type BrowserDownloadItem,
  type BrowserFindResult,
  type BrowserNavState,
  type BrowserOpenTabRequest,
  type BrowserPreferences,
  type DesktopBridge,
  type DesktopHostStatusEvent,
  type DesktopNavigateCommand,
  type DesktopNotificationPayload,
  type DesktopTrayStatePayload,
} from "../shared/bridge.js";

const bridge: DesktopBridge = {
  getEnv: () => ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.getEnv),
  getHostConnection: () => ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.getHostConnection),
  reconnectHost: () => ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.reconnectHost),
  pickDirectory: (title?: string) => ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.pickDirectory, title),
  openExternal: (url: string) => ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.openExternal, url),
  revealInFileManager: (absPath: string) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.revealInFileManager, absPath),
  setLanguage: (locale: "zh-CN" | "en") =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.setLanguage, locale),
  setThemeAppearance: (dark: boolean, surfaceColor: string, inkColor: string) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.setThemeAppearance, dark, surfaceColor, inkColor),
  setAppIcon: (presetId: string) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.setAppIcon, String(presetId ?? "")),
  windowMinimize: () => ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.windowMinimize),
  windowToggleMaximize: () => ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.windowToggleMaximize),
  windowClose: () => ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.windowClose),
  windowIsMaximized: () => ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.windowIsMaximized),
  getCloseToTray: () => ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.getCloseToTray),
  setCloseToTray: (enabled: boolean) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.setCloseToTray, Boolean(enabled)),
  getAutoStart: () => ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.getAutoStart),
  setAutoStart: (enabled: boolean) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.setAutoStart, Boolean(enabled)),
  getNotificationsEnabled: () =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.getNotificationsEnabled),
  setNotificationsEnabled: (enabled: boolean) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.setNotificationsEnabled, Boolean(enabled)),
  showNotification: (payload: DesktopNotificationPayload) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.showNotification, payload),
  updateTrayState: (payload: DesktopTrayStatePayload) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.updateTrayState, payload),
  consumePendingNavigateCommand: () =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.consumePendingNavigateCommand),
  onNavigateCommand: (cb) => {
    const listener = (_event: Electron.IpcRendererEvent, cmd: DesktopNavigateCommand) => {
      if (cmd && typeof cmd === "object") cb(cmd);
    };
    ipcRenderer.on(DESKTOP_IPC_CHANNELS.navigateCommand, listener);
    return () => {
      ipcRenderer.removeListener(DESKTOP_IPC_CHANNELS.navigateCommand, listener);
    };
  },
  onHostStatus: (cb) => {
    const listener = (_event: Electron.IpcRendererEvent, statusEvent: DesktopHostStatusEvent) => {
      if (statusEvent && typeof statusEvent === "object") cb(statusEvent);
    };
    ipcRenderer.on(DESKTOP_IPC_CHANNELS.hostStatusChanged, listener);
    return () => {
      ipcRenderer.removeListener(DESKTOP_IPC_CHANNELS.hostStatusChanged, listener);
    };
  },
  onSystemResumed: (cb) => {
    const listener = () => {
      cb();
    };
    ipcRenderer.on(DESKTOP_IPC_CHANNELS.systemResumed, listener);
    return () => {
      ipcRenderer.removeListener(DESKTOP_IPC_CHANNELS.systemResumed, listener);
    };
  },
  checkForUpdates: () => ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.checkForUpdates),
  listCrashLogs: () => ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.listCrashLogs),
  clearCrashLogs: () => ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.clearCrashLogs),
  onWindowMaximizedChange: (cb) => {
    const listener = (_event: Electron.IpcRendererEvent, maximized: boolean) => {
      cb(Boolean(maximized));
    };
    ipcRenderer.on(DESKTOP_IPC_CHANNELS.windowMaximizedChanged, listener);
    return () => {
      ipcRenderer.removeListener(DESKTOP_IPC_CHANNELS.windowMaximizedChanged, listener);
    };
  },
  browserMount: (bounds: BrowserBounds, url?: string, tabId?: string, scopeId?: string) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserMount, bounds, url, tabId, scopeId),
  browserSetBounds: (bounds: BrowserBounds, tabId?: string) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserSetBounds, bounds, tabId),
  browserHide: (tabId?: string) => ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserHide, tabId),
  browserNavigate: (rawUrl: string, tabId?: string, scopeId?: string) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserNavigate, rawUrl, tabId, scopeId),
  browserCreateTab: (bounds: BrowserBounds, url?: string, scopeId?: string) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserCreateTab, bounds, url, scopeId),
  browserSwitchTab: (tabId: string, bounds: BrowserBounds) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserSwitchTab, tabId, bounds),
  browserCloseTab: (tabId: string) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserCloseTab, tabId),
  browserCloseScope: (scopeId: string) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserCloseScope, scopeId),
  browserBack: (tabId?: string) => ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserBack, tabId),
  browserForward: (tabId?: string) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserForward, tabId),
  browserReload: (tabId?: string) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserReload, tabId),
  browserStop: (tabId?: string) => ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserStop, tabId),
  browserDestroy: () => ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserDestroy),
  browserGetPageContext: (tabId?: string) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserGetPageContext, tabId),
  browserPickElement: (tabId?: string) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserPickElement, tabId),
  browserCancelElementPick: (tabId?: string) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserCancelElementPick, tabId),
  browserCaptureScreenshot: (tabId?: string) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserCaptureScreenshot, tabId),
  browserFindInPage: (
    text: string,
    options?: { forward?: boolean; findNext?: boolean; tabId?: string },
  ) => ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserFindInPage, text, options),
  browserStopFindInPage: (tabId?: string) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserStopFindInPage, tabId),
  browserSetZoom: (factor: number, tabId?: string) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserSetZoom, factor, tabId),
  browserGetZoom: (tabId?: string) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserGetZoom, tabId),
  browserPrint: (tabId?: string) => ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserPrint, tabId),
  browserGetPreferences: () => ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserGetPreferences),
  browserUpdatePreferences: (patch: Partial<BrowserPreferences>) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserUpdatePreferences, patch),
  browserGetHistory: (query?: string) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserGetHistory, query),
  browserDeleteHistoryItem: (id: string) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserDeleteHistoryItem, id),
  browserClearHistory: () => ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserClearHistory),
  browserGetDownloads: () => ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserGetDownloads),
  browserClearDownloads: () => ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserClearDownloads),
  browserOpenDownload: (savePath: string) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserOpenDownload, savePath),
  browserStopAgentControl: (scopeId?: string) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserStopAgentControl, scopeId),
  browserResumeAgentControl: (scopeId?: string) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserResumeAgentControl, scopeId),
  browserGetStorageSummary: () =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserGetStorageSummary),
  browserSetPersistSession: (persist: boolean) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserSetPersistSession, persist),
  browserClearDomainCookies: (domain: string) =>
    ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserClearDomainCookies, domain),
  browserClearCache: () => ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserClearCache),
  browserClearAllData: () => ipcRenderer.invoke(DESKTOP_IPC_CHANNELS.browserClearAllData),
  onBrowserState: (cb) => {
    const listener = (_event: Electron.IpcRendererEvent, state: BrowserNavState) => {
      cb(state);
    };
    ipcRenderer.on(DESKTOP_IPC_CHANNELS.browserStateChanged, listener);
    return () => {
      ipcRenderer.removeListener(DESKTOP_IPC_CHANNELS.browserStateChanged, listener);
    };
  },
  onBrowserOpenTabRequest: (cb) => {
    const listener = (
      _event: Electron.IpcRendererEvent,
      payload: string | BrowserOpenTabRequest,
    ) => {
      if (typeof payload === "string" && payload) {
        cb({ url: payload });
      } else if (payload && typeof payload === "object" && typeof payload.url === "string" && payload.url) {
        cb(payload);
      }
    };
    ipcRenderer.on(DESKTOP_IPC_CHANNELS.browserOpenTabRequested, listener);
    return () => {
      ipcRenderer.removeListener(DESKTOP_IPC_CHANNELS.browserOpenTabRequested, listener);
    };
  },
  onBrowserDownloads: (cb) => {
    const listener = (_event: Electron.IpcRendererEvent, items: BrowserDownloadItem[]) => {
      if (Array.isArray(items)) cb(items);
    };
    ipcRenderer.on(DESKTOP_IPC_CHANNELS.browserDownloadsChanged, listener);
    return () => {
      ipcRenderer.removeListener(DESKTOP_IPC_CHANNELS.browserDownloadsChanged, listener);
    };
  },
  onBrowserFindResult: (cb) => {
    const listener = (_event: Electron.IpcRendererEvent, result: BrowserFindResult) => {
      if (result && typeof result === "object") cb(result);
    };
    ipcRenderer.on(DESKTOP_IPC_CHANNELS.browserFindResult, listener);
    return () => {
      ipcRenderer.removeListener(DESKTOP_IPC_CHANNELS.browserFindResult, listener);
    };
  },
  onBrowserControlState: (cb) => {
    const listener = (_event: Electron.IpcRendererEvent, state: BrowserControlState) => {
      if (state && typeof state === "object") cb(state);
    };
    ipcRenderer.on(DESKTOP_IPC_CHANNELS.browserControlStateChanged, listener);
    return () => {
      ipcRenderer.removeListener(DESKTOP_IPC_CHANNELS.browserControlStateChanged, listener);
    };
  },
};

contextBridge.exposeInMainWorld("soraDesktop", bridge);

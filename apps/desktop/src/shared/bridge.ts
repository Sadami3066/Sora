export interface HostConnectionInfo {
  baseUrl: string;
  token: string;
  port: number;
  pid: number;
  ownedSidecar: boolean;
  homeDir: string;
}

export interface DesktopHostStatusEvent {
  status: "restarting" | "restarted" | "crashed";
  attempt?: number;
  connection?: HostConnectionInfo;
  error?: string;
}

export interface DesktopAutoStartState {
  supported: boolean;
  enabled: boolean;
  reason?: string;
}

export interface DesktopEnvInfo {
  isElectron: true;
  version: string;
  platform: "darwin" | "win32" | "linux";
  arch: string;
  homeDir: string;
}

export interface BrowserBounds {
  x: number;
  y: number;
  width: number;
  height: number;
}

export interface BrowserTabState {
  id: string;
  url: string;
  title: string;
  favicon: string;
  loading: boolean;
  canGoBack: boolean;
  canGoForward: boolean;
  error: string | null;
  ownerScopeId?: string;
}

export interface BrowserOpenTabRequest {
  url: string;
  scopeId?: string;
  tabId?: string;
  source?: "agent" | "link" | "popup";
}

export interface BrowserNavState {
  url: string;
  title: string;
  loading: boolean;
  canGoBack: boolean;
  canGoForward: boolean;
  error: string | null;
  activeTabId?: string;
  tabs?: BrowserTabState[];
}

export interface BrowserPageContext {
  url: string;
  title: string;
  text: string;
}

export interface BrowserElementCapture {
  tabId: string;
  url: string;
  title: string;
  selector: string;
  tagName: string;
  text: string;
  rect: { x: number; y: number; width: number; height: number };
  screenshotBase64: string;
  screenshotMimeType: "image/png";
}

export interface BrowserScreenshotResult {
  url: string;
  title: string;
  dataBase64: string;
  mimeType: "image/png";
}

export type BrowserPermissionDecision = "allow" | "ask" | "deny";

export interface BrowserSiteRule {
  origin: string;
  browse: BrowserPermissionDecision;
  download: BrowserPermissionDecision;
}

export interface BrowserPreferences {
  browserUseEnabled: boolean;
  externalLinkTarget: "builtin" | "system";
  localLinkTarget: "builtin" | "system";
  showFullUrl: boolean;
  commentScreenshotMode: "always" | "never";
  downloadDir: string;
  askBeforeDownload: boolean;
  historyAccessPolicy: BrowserPermissionDecision;
  defaultBrowsePolicy: BrowserPermissionDecision;
  defaultDownloadPolicy: BrowserPermissionDecision;
  siteRules: BrowserSiteRule[];
  cdpEnabled: boolean;
}

export interface BrowserHistoryEntry {
  id: string;
  url: string;
  title: string;
  visitedAt: number;
}

export interface BrowserDownloadItem {
  id: string;
  filename: string;
  url: string;
  savePath: string;
  totalBytes: number;
  receivedBytes: number;
  state: "progressing" | "completed" | "cancelled" | "interrupted";
  startedAt: number;
}

export interface BrowserFindResult {
  tabId: string;
  activeMatchOrdinal: number;
  matches: number;
  finalUpdate: boolean;
}

export interface BrowserControlState {
  active: boolean;
  paused?: boolean;
  action?: string;
  url?: string;
  tabId?: string;
  scopeId?: string;
}

export interface BrowserSiteStorageItem {
  domain: string;
  cookieCount: number;
}

export interface BrowserStorageSummary {
  persistSession: boolean;
  totalCookies: number;
  sites: BrowserSiteStorageItem[];
}

export type DesktopFeatureView = "timers" | "inbox" | "memory" | "skills" | "mcp";

export type DesktopNavigateCommand =
  | { kind: "bot"; botId: string }
  | { kind: "chat"; sessionId: string }
  | { kind: "group"; groupId: string }
  | { kind: "super" }
  | { kind: "new_chat" }
  | { kind: "settings"; tab: string; autoCheckUpdate?: boolean }
  | { kind: "feature"; view: DesktopFeatureView };

export interface DesktopNotificationPayload {
  tag: string;
  title: string;
  body: string;
  command?: DesktopNavigateCommand;
}

export interface DesktopTraySessionItem {
  id: string;
  title: string;
}

export interface DesktopTrayStatePayload {
  activeRunsCount: number;
  recentSessions: DesktopTraySessionItem[];
}

export interface DesktopUpdateCheckResult {
  status: "up_to_date" | "update_available" | "error";
  currentVersion: string;
  latestVersion?: string;
  releaseNotes?: string;
  downloadUrl?: string;
  releaseUrl?: string;
  checkedAt: number;
  error?: string;
}

export interface DesktopCrashRecord {
  id: string;
  timestamp: number;
  processType: string;
  reason: string;
  exitCode?: number;
}

export interface DesktopBridge {
  getEnv(): Promise<DesktopEnvInfo>;
  getHostConnection(): Promise<HostConnectionInfo>;
  reconnectHost(): Promise<HostConnectionInfo>;
  pickDirectory(title?: string): Promise<string | null>;
  openExternal(url: string): Promise<void>;
  revealInFileManager(absPath: string): Promise<void>;
  setLanguage(locale: "zh-CN" | "en"): Promise<void>;
  setThemeAppearance(dark: boolean, surfaceColor: string, inkColor: string): Promise<void>;
  setAppIcon(presetId: string): Promise<void>;
  windowMinimize(): Promise<void>;
  windowToggleMaximize(): Promise<boolean>;
  windowClose(): Promise<void>;
  windowIsMaximized(): Promise<boolean>;
  getCloseToTray(): Promise<boolean>;
  setCloseToTray(enabled: boolean): Promise<boolean>;
  getAutoStart(): Promise<DesktopAutoStartState>;
  setAutoStart(enabled: boolean): Promise<DesktopAutoStartState>;
  getNotificationsEnabled(): Promise<boolean>;
  setNotificationsEnabled(enabled: boolean): Promise<boolean>;
  showNotification(payload: DesktopNotificationPayload): Promise<void>;
  updateTrayState(payload: DesktopTrayStatePayload): Promise<void>;
  consumePendingNavigateCommand(): Promise<DesktopNavigateCommand | null>;
  onNavigateCommand(cb: (cmd: DesktopNavigateCommand) => void): () => void;
  onHostStatus(cb: (event: DesktopHostStatusEvent) => void): () => void;
  onSystemResumed(cb: () => void): () => void;
  checkForUpdates(): Promise<DesktopUpdateCheckResult>;
  listCrashLogs(): Promise<DesktopCrashRecord[]>;
  clearCrashLogs(): Promise<void>;
  onWindowMaximizedChange(cb: (maximized: boolean) => void): () => void;
  browserMount(
    bounds: BrowserBounds,
    url?: string,
    tabId?: string,
    scopeId?: string,
  ): Promise<BrowserNavState>;
  browserSetBounds(bounds: BrowserBounds, tabId?: string): Promise<void>;
  browserHide(tabId?: string): Promise<void>;
  browserNavigate(rawUrl: string, tabId?: string, scopeId?: string): Promise<BrowserNavState>;
  browserCreateTab(bounds: BrowserBounds, url?: string, scopeId?: string): Promise<BrowserNavState>;
  browserSwitchTab(tabId: string, bounds: BrowserBounds): Promise<BrowserNavState>;
  browserCloseTab(tabId: string): Promise<BrowserNavState>;
  browserCloseScope(scopeId: string): Promise<void>;
  browserBack(tabId?: string): Promise<BrowserNavState>;
  browserForward(tabId?: string): Promise<BrowserNavState>;
  browserReload(tabId?: string): Promise<BrowserNavState>;
  browserStop(tabId?: string): Promise<BrowserNavState>;
  browserDestroy(): Promise<void>;
  browserGetPageContext(tabId?: string): Promise<BrowserPageContext | null>;
  browserPickElement(tabId?: string): Promise<BrowserElementCapture | null>;
  browserCancelElementPick(tabId?: string): Promise<void>;
  browserCaptureScreenshot(tabId?: string): Promise<BrowserScreenshotResult | null>;
  browserFindInPage(
    text: string,
    options?: { forward?: boolean; findNext?: boolean; tabId?: string },
  ): Promise<void>;
  browserStopFindInPage(tabId?: string): Promise<void>;
  browserSetZoom(factor: number, tabId?: string): Promise<number>;
  browserGetZoom(tabId?: string): Promise<number>;
  browserPrint(tabId?: string): Promise<void>;
  browserGetPreferences(): Promise<BrowserPreferences>;
  browserUpdatePreferences(patch: Partial<BrowserPreferences>): Promise<BrowserPreferences>;
  browserGetHistory(query?: string): Promise<BrowserHistoryEntry[]>;
  browserDeleteHistoryItem(id: string): Promise<BrowserHistoryEntry[]>;
  browserClearHistory(): Promise<void>;
  browserGetDownloads(): Promise<BrowserDownloadItem[]>;
  browserClearDownloads(): Promise<void>;
  browserOpenDownload(savePath: string): Promise<void>;
  browserStopAgentControl(scopeId?: string): Promise<void>;
  browserResumeAgentControl(scopeId?: string): Promise<void>;
  browserGetStorageSummary(): Promise<BrowserStorageSummary>;
  browserSetPersistSession(persist: boolean): Promise<BrowserStorageSummary>;
  browserClearDomainCookies(domain: string): Promise<BrowserStorageSummary>;
  browserClearCache(): Promise<void>;
  browserClearAllData(): Promise<BrowserStorageSummary>;
  onBrowserState(cb: (state: BrowserNavState) => void): () => void;
  onBrowserOpenTabRequest(cb: (req: BrowserOpenTabRequest) => void): () => void;
  onBrowserDownloads(cb: (items: BrowserDownloadItem[]) => void): () => void;
  onBrowserFindResult(cb: (result: BrowserFindResult) => void): () => void;
  onBrowserControlState(cb: (state: BrowserControlState) => void): () => void;
}

export const DESKTOP_IPC_CHANNELS = {
  getEnv: "sora:get-env",
  getHostConnection: "sora:get-host-connection",
  reconnectHost: "sora:reconnect-host",
  pickDirectory: "sora:pick-directory",
  openExternal: "sora:open-external",
  revealInFileManager: "sora:reveal-in-file-manager",
  setLanguage: "sora:set-language",
  setThemeAppearance: "sora:set-theme-appearance",
  setAppIcon: "sora:set-app-icon",
  windowMinimize: "sora:window-minimize",
  windowToggleMaximize: "sora:window-toggle-maximize",
  windowClose: "sora:window-close",
  windowIsMaximized: "sora:window-is-maximized",
  getCloseToTray: "sora:get-close-to-tray",
  setCloseToTray: "sora:set-close-to-tray",
  getAutoStart: "sora:get-auto-start",
  setAutoStart: "sora:set-auto-start",
  getNotificationsEnabled: "sora:get-notifications-enabled",
  setNotificationsEnabled: "sora:set-notifications-enabled",
  showNotification: "sora:show-notification",
  updateTrayState: "sora:update-tray-state",
  consumePendingNavigateCommand: "sora:consume-pending-navigate",
  navigateCommand: "sora:navigate-command",
  hostStatusChanged: "sora:host-status-changed",
  systemResumed: "sora:system-resumed",
  checkForUpdates: "sora:check-for-updates",
  listCrashLogs: "sora:list-crash-logs",
  clearCrashLogs: "sora:clear-crash-logs",
  windowMaximizedChanged: "sora:window-maximized-changed",
  browserMount: "sora:browser-mount",
  browserSetBounds: "sora:browser-set-bounds",
  browserHide: "sora:browser-hide",
  browserNavigate: "sora:browser-navigate",
  browserCreateTab: "sora:browser-create-tab",
  browserSwitchTab: "sora:browser-switch-tab",
  browserCloseTab: "sora:browser-close-tab",
  browserCloseScope: "sora:browser-close-scope",
  browserBack: "sora:browser-back",
  browserForward: "sora:browser-forward",
  browserReload: "sora:browser-reload",
  browserStop: "sora:browser-stop",
  browserDestroy: "sora:browser-destroy",
  browserGetPageContext: "sora:browser-get-page-context",
  browserPickElement: "sora:browser-pick-element",
  browserCancelElementPick: "sora:browser-cancel-element-pick",
  browserCaptureScreenshot: "sora:browser-capture-screenshot",
  browserFindInPage: "sora:browser-find-in-page",
  browserStopFindInPage: "sora:browser-stop-find-in-page",
  browserSetZoom: "sora:browser-set-zoom",
  browserGetZoom: "sora:browser-get-zoom",
  browserPrint: "sora:browser-print",
  browserGetPreferences: "sora:browser-get-preferences",
  browserUpdatePreferences: "sora:browser-update-preferences",
  browserGetHistory: "sora:browser-get-history",
  browserDeleteHistoryItem: "sora:browser-delete-history-item",
  browserClearHistory: "sora:browser-clear-history",
  browserGetDownloads: "sora:browser-get-downloads",
  browserClearDownloads: "sora:browser-clear-downloads",
  browserOpenDownload: "sora:browser-open-download",
  browserStopAgentControl: "sora:browser-stop-agent-control",
  browserResumeAgentControl: "sora:browser-resume-agent-control",
  browserGetStorageSummary: "sora:browser-get-storage-summary",
  browserSetPersistSession: "sora:browser-set-persist-session",
  browserClearDomainCookies: "sora:browser-clear-domain-cookies",
  browserClearCache: "sora:browser-clear-cache",
  browserClearAllData: "sora:browser-clear-all-data",
  browserStateChanged: "sora:browser-state-changed",
  browserOpenTabRequested: "sora:browser-open-tab-requested",
  browserDownloadsChanged: "sora:browser-downloads-changed",
  browserFindResult: "sora:browser-find-result",
  browserControlStateChanged: "sora:browser-control-state-changed",
} as const;

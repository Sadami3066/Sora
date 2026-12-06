export interface DesktopHostConnection {
  baseUrl: string;
  token: string;
  port?: number;
  pid?: number;
  ownedSidecar?: boolean;
  homeDir?: string;
  source: "electron" | "hash" | "storage" | "manual";
}

export interface DesktopHostStatusEvent {
  status: "restarting" | "restarted" | "crashed";
  attempt?: number;
  connection?: {
    baseUrl: string;
    token: string;
    port: number;
    pid: number;
    ownedSidecar: boolean;
    homeDir: string;
  };
  error?: string;
}

export interface DesktopAutoStartState {
  supported: boolean;
  enabled: boolean;
  reason?: string;
}

export interface DesktopEnv {
  isElectron: boolean;
  version: string;
  platform: "darwin" | "win32" | "linux" | "web";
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

interface ElectronPreloadBridge {
  getEnv(): Promise<Omit<DesktopEnv, "isElectron"> & { isElectron: true }>;
  getHostConnection(): Promise<{
    baseUrl: string;
    token: string;
    port: number;
    pid: number;
    ownedSidecar: boolean;
    homeDir: string;
  }>;
  reconnectHost(): Promise<{
    baseUrl: string;
    token: string;
    port: number;
    pid: number;
    ownedSidecar: boolean;
    homeDir: string;
  }>;
  pickDirectory(title?: string): Promise<string | null>;
  openExternal(url: string): Promise<void>;
  revealInFileManager(absPath: string): Promise<void>;
  setLanguage(locale: "zh-CN" | "en"): Promise<void>;
  setThemeAppearance(dark: boolean, surfaceColor: string, inkColor: string): Promise<void>;
  setAppIcon?(presetId: string): Promise<void>;
  windowMinimize(): Promise<void>;
  windowToggleMaximize(): Promise<boolean>;
  windowClose(): Promise<void>;
  windowIsMaximized(): Promise<boolean>;
  getCloseToTray(): Promise<boolean>;
  setCloseToTray(enabled: boolean): Promise<boolean>;
  getAutoStart?(): Promise<DesktopAutoStartState>;
  setAutoStart?(enabled: boolean): Promise<DesktopAutoStartState>;
  getNotificationsEnabled(): Promise<boolean>;
  setNotificationsEnabled(enabled: boolean): Promise<boolean>;
  showNotification(payload: DesktopNotificationPayload): Promise<void>;
  updateTrayState(payload: DesktopTrayStatePayload): Promise<void>;
  consumePendingNavigateCommand(): Promise<DesktopNavigateCommand | null>;
  onNavigateCommand(cb: (cmd: DesktopNavigateCommand) => void): () => void;
  onHostStatus?(cb: (event: DesktopHostStatusEvent) => void): () => void;
  onSystemResumed?(cb: () => void): () => void;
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
  browserCloseScope?(scopeId: string): Promise<void>;
  browserBack(tabId?: string): Promise<BrowserNavState>;
  browserForward(tabId?: string): Promise<BrowserNavState>;
  browserReload(tabId?: string): Promise<BrowserNavState>;
  browserStop(tabId?: string): Promise<BrowserNavState>;
  browserDestroy(): Promise<void>;
  browserGetPageContext(tabId?: string): Promise<BrowserPageContext | null>;
  browserPickElement?(tabId?: string): Promise<BrowserElementCapture | null>;
  browserCancelElementPick?(tabId?: string): Promise<void>;
  browserCaptureScreenshot?(tabId?: string): Promise<BrowserScreenshotResult | null>;
  browserFindInPage?(
    text: string,
    options?: { forward?: boolean; findNext?: boolean; tabId?: string },
  ): Promise<void>;
  browserStopFindInPage?(tabId?: string): Promise<void>;
  browserSetZoom?(factor: number, tabId?: string): Promise<number>;
  browserGetZoom?(tabId?: string): Promise<number>;
  browserPrint?(tabId?: string): Promise<void>;
  browserGetPreferences?(): Promise<BrowserPreferences>;
  browserUpdatePreferences?(patch: Partial<BrowserPreferences>): Promise<BrowserPreferences>;
  browserGetHistory?(query?: string): Promise<BrowserHistoryEntry[]>;
  browserDeleteHistoryItem?(id: string): Promise<BrowserHistoryEntry[]>;
  browserClearHistory?(): Promise<void>;
  browserGetDownloads?(): Promise<BrowserDownloadItem[]>;
  browserClearDownloads?(): Promise<void>;
  browserOpenDownload?(savePath: string): Promise<void>;
  browserStopAgentControl?(scopeId?: string): Promise<void>;
  browserResumeAgentControl?(scopeId?: string): Promise<void>;
  browserGetStorageSummary(): Promise<BrowserStorageSummary>;
  browserSetPersistSession(persist: boolean): Promise<BrowserStorageSummary>;
  browserClearDomainCookies(domain: string): Promise<BrowserStorageSummary>;
  browserClearCache(): Promise<void>;
  browserClearAllData(): Promise<BrowserStorageSummary>;
  onBrowserState(cb: (state: BrowserNavState) => void): () => void;
  onBrowserOpenTabRequest(cb: (req: BrowserOpenTabRequest | string) => void): () => void;
  onBrowserDownloads?(cb: (items: BrowserDownloadItem[]) => void): () => void;
  onBrowserFindResult?(cb: (result: BrowserFindResult) => void): () => void;
  onBrowserControlState?(cb: (state: BrowserControlState) => void): () => void;
}

declare global {
  interface Window {
    soraDesktop?: ElectronPreloadBridge;
  }
}

const SESSION_TOKEN_KEY = "sora:browserToken";

function getElectronBridge(): ElectronPreloadBridge | null {
  if (typeof window === "undefined") return null;
  return window.soraDesktop ?? null;
}

export function isElectronApp(): boolean {
  return getElectronBridge() !== null;
}

export async function getDesktopEnv(): Promise<DesktopEnv> {
  const native = getElectronBridge();
  if (native) {
    return native.getEnv();
  }
  return {
    isElectron: false,
    version: "2.0.3",
    platform: "web",
    arch: "browser",
    homeDir: "",
  };
}

function readBrowserHashToken(): string | null {
  if (typeof window === "undefined") return null;
  const rawHash = window.location.hash;
  if (!rawHash || !rawHash.includes("token=")) return null;
  const params = new URLSearchParams(rawHash.replace(/^#/, ""));
  const token = params.get("token")?.trim();
  if (!token) return null;
  try {
    window.sessionStorage.setItem(SESSION_TOKEN_KEY, token);
    const cleanUrl = window.location.pathname + window.location.search;
    window.history.replaceState(null, "", cleanUrl);
  } catch {
    return token;
  }
  return token;
}

export function saveManualBrowserToken(token: string): void {
  if (typeof window === "undefined") return;
  try {
    window.sessionStorage.setItem(SESSION_TOKEN_KEY, token.trim());
  } catch {
    return;
  }
}

export function clearBrowserToken(): void {
  if (typeof window === "undefined") return;
  try {
    window.sessionStorage.removeItem(SESSION_TOKEN_KEY);
  } catch {
    return;
  }
}

export async function discoverHostConnection(): Promise<DesktopHostConnection | null> {
  const native = getElectronBridge();
  if (native) {
    const conn = await native.getHostConnection();
    return { ...conn, source: "electron" };
  }
  const fromHash = readBrowserHashToken();
  if (fromHash) {
    return {
      baseUrl: window.location.origin,
      token: fromHash,
      source: "hash",
    };
  }
  if (typeof window !== "undefined") {
    try {
      const saved = window.sessionStorage.getItem(SESSION_TOKEN_KEY)?.trim();
      if (saved) {
        return {
          baseUrl: window.location.origin,
          token: saved,
          source: "storage",
        };
      }
    } catch {
      return null;
    }
  }
  return null;
}

export async function reconnectHostNative(): Promise<DesktopHostConnection | null> {
  const native = getElectronBridge();
  if (native) {
    const conn = await native.reconnectHost();
    return { ...conn, source: "electron" };
  }
  return discoverHostConnection();
}

export async function pickWorkspaceDirectory(title?: string): Promise<string | null> {
  const native = getElectronBridge();
  if (!native) return null;
  return native.pickDirectory(title);
}

export async function openExternalUrl(url: string): Promise<void> {
  const native = getElectronBridge();
  if (native) {
    await native.openExternal(url);
    return;
  }
  if (typeof window !== "undefined") {
    window.open(url, "_blank", "noopener,noreferrer");
  }
}

export async function revealInFileManager(absPath: string): Promise<void> {
  const native = getElectronBridge();
  if (!native) return;
  await native.revealInFileManager(absPath);
}

export async function syncNativeLanguage(locale: "zh-CN" | "en"): Promise<void> {
  const native = getElectronBridge();
  if (!native) return;
  await native.setLanguage(locale);
}

export async function syncNativeThemeAppearance(
  dark: boolean,
  surfaceColor: string,
  inkColor: string,
): Promise<void> {
  const native = getElectronBridge();
  if (!native) return;
  await native.setThemeAppearance(dark, surfaceColor, inkColor);
}

export async function syncNativeAppIcon(presetId: string): Promise<void> {
  const native = getElectronBridge();
  if (!native?.setAppIcon) return;
  await native.setAppIcon(presetId);
}

export async function windowMinimize(): Promise<void> {
  const native = getElectronBridge();
  if (!native) return;
  await native.windowMinimize();
}

export async function windowToggleMaximize(): Promise<boolean> {
  const native = getElectronBridge();
  if (!native) return false;
  return native.windowToggleMaximize();
}

export async function windowClose(): Promise<void> {
  const native = getElectronBridge();
  if (!native) return;
  await native.windowClose();
}

export async function windowIsMaximized(): Promise<boolean> {
  const native = getElectronBridge();
  if (!native) return false;
  return native.windowIsMaximized();
}

export async function getDesktopCloseToTray(): Promise<boolean> {
  const native = getElectronBridge();
  if (!native) return false;
  return native.getCloseToTray();
}

export async function setDesktopCloseToTray(enabled: boolean): Promise<boolean> {
  const native = getElectronBridge();
  if (!native) return false;
  return native.setCloseToTray(enabled);
}

export async function getDesktopAutoStart(): Promise<DesktopAutoStartState> {
  const native = getElectronBridge();
  if (!native?.getAutoStart) return { supported: false, enabled: false };
  return native.getAutoStart();
}

export async function setDesktopAutoStart(enabled: boolean): Promise<DesktopAutoStartState> {
  const native = getElectronBridge();
  if (!native?.setAutoStart) return { supported: false, enabled: false };
  return native.setAutoStart(enabled);
}

export function subscribeDesktopHostStatus(
  cb: (event: DesktopHostStatusEvent) => void,
): () => void {
  const native = getElectronBridge();
  if (!native?.onHostStatus) return () => {};
  return native.onHostStatus(cb);
}

export function subscribeDesktopSystemResumed(cb: () => void): () => void {
  const native = getElectronBridge();
  if (!native?.onSystemResumed) return () => {};
  return native.onSystemResumed(cb);
}

export function subscribeWindowMaximized(cb: (maximized: boolean) => void): () => void {
  const native = getElectronBridge();
  if (!native) return () => {};
  return native.onWindowMaximizedChange(cb);
}

export async function browserMount(
  bounds: BrowserBounds,
  url?: string,
  tabId?: string,
  scopeId?: string,
): Promise<BrowserNavState | null> {
  const native = getElectronBridge();
  if (!native) return null;
  return native.browserMount(bounds, url, tabId, scopeId);
}

export async function browserSetBounds(bounds: BrowserBounds, tabId?: string): Promise<void> {
  const native = getElectronBridge();
  if (!native) return;
  await native.browserSetBounds(bounds, tabId);
}

export async function browserHide(tabId?: string): Promise<void> {
  const native = getElectronBridge();
  if (!native) return;
  await native.browserHide(tabId);
}

export async function browserNavigate(
  rawUrl: string,
  tabId?: string,
  scopeId?: string,
): Promise<BrowserNavState | null> {
  const native = getElectronBridge();
  if (!native) return null;
  return native.browserNavigate(rawUrl, tabId, scopeId);
}

export async function browserCreateTab(
  bounds: BrowserBounds,
  url?: string,
  scopeId?: string,
): Promise<BrowserNavState | null> {
  const native = getElectronBridge();
  if (!native) return null;
  return native.browserCreateTab(bounds, url, scopeId);
}

export async function browserSwitchTab(
  tabId: string,
  bounds: BrowserBounds,
): Promise<BrowserNavState | null> {
  const native = getElectronBridge();
  if (!native) return null;
  return native.browserSwitchTab(tabId, bounds);
}

export async function browserCloseTab(tabId: string): Promise<BrowserNavState | null> {
  const native = getElectronBridge();
  if (!native) return null;
  return native.browserCloseTab(tabId);
}

export async function browserCloseScope(scopeId: string): Promise<void> {
  const native = getElectronBridge();
  if (!native?.browserCloseScope) return;
  await native.browserCloseScope(scopeId);
}

export async function browserBack(tabId?: string): Promise<BrowserNavState | null> {
  const native = getElectronBridge();
  if (!native) return null;
  return native.browserBack(tabId);
}

export async function browserForward(tabId?: string): Promise<BrowserNavState | null> {
  const native = getElectronBridge();
  if (!native) return null;
  return native.browserForward(tabId);
}

export async function browserReload(tabId?: string): Promise<BrowserNavState | null> {
  const native = getElectronBridge();
  if (!native) return null;
  return native.browserReload(tabId);
}

export async function browserStop(tabId?: string): Promise<BrowserNavState | null> {
  const native = getElectronBridge();
  if (!native) return null;
  return native.browserStop(tabId);
}

export async function browserDestroy(): Promise<void> {
  const native = getElectronBridge();
  if (!native) return;
  await native.browserDestroy();
}

export async function browserGetPageContext(tabId?: string): Promise<BrowserPageContext | null> {
  const native = getElectronBridge();
  if (!native) return null;
  return native.browserGetPageContext(tabId);
}

export async function browserPickElement(tabId?: string): Promise<BrowserElementCapture | null> {
  const native = getElectronBridge();
  if (!native?.browserPickElement) return null;
  return native.browserPickElement(tabId);
}

export async function browserCancelElementPick(tabId?: string): Promise<void> {
  const native = getElectronBridge();
  if (!native?.browserCancelElementPick) return;
  await native.browserCancelElementPick(tabId);
}

export async function browserCaptureScreenshot(
  tabId?: string,
): Promise<BrowserScreenshotResult | null> {
  const native = getElectronBridge();
  if (!native?.browserCaptureScreenshot) return null;
  return native.browserCaptureScreenshot(tabId);
}

export async function browserFindInPage(
  text: string,
  options?: { forward?: boolean; findNext?: boolean; tabId?: string },
): Promise<void> {
  const native = getElectronBridge();
  if (!native?.browserFindInPage) return;
  await native.browserFindInPage(text, options);
}

export async function browserStopFindInPage(tabId?: string): Promise<void> {
  const native = getElectronBridge();
  if (!native?.browserStopFindInPage) return;
  await native.browserStopFindInPage(tabId);
}

export async function browserSetZoom(factor: number, tabId?: string): Promise<number> {
  const native = getElectronBridge();
  if (!native?.browserSetZoom) return factor;
  return native.browserSetZoom(factor, tabId);
}

export async function browserGetZoom(tabId?: string): Promise<number> {
  const native = getElectronBridge();
  if (!native?.browserGetZoom) return 1;
  return native.browserGetZoom(tabId);
}

export async function browserPrint(tabId?: string): Promise<void> {
  const native = getElectronBridge();
  if (!native?.browserPrint) return;
  await native.browserPrint(tabId);
}

export async function browserGetPreferences(): Promise<BrowserPreferences | null> {
  const native = getElectronBridge();
  if (!native?.browserGetPreferences) return null;
  return native.browserGetPreferences();
}

export async function browserUpdatePreferences(
  patch: Partial<BrowserPreferences>,
): Promise<BrowserPreferences | null> {
  const native = getElectronBridge();
  if (!native?.browserUpdatePreferences) return null;
  return native.browserUpdatePreferences(patch);
}

export async function browserGetHistory(query?: string): Promise<BrowserHistoryEntry[]> {
  const native = getElectronBridge();
  if (!native?.browserGetHistory) return [];
  return native.browserGetHistory(query);
}

export async function browserDeleteHistoryItem(id: string): Promise<BrowserHistoryEntry[]> {
  const native = getElectronBridge();
  if (!native?.browserDeleteHistoryItem) return [];
  return native.browserDeleteHistoryItem(id);
}

export async function browserClearHistory(): Promise<void> {
  const native = getElectronBridge();
  if (!native?.browserClearHistory) return;
  await native.browserClearHistory();
}

export async function browserGetDownloads(): Promise<BrowserDownloadItem[]> {
  const native = getElectronBridge();
  if (!native?.browserGetDownloads) return [];
  return native.browserGetDownloads();
}

export async function browserClearDownloads(): Promise<void> {
  const native = getElectronBridge();
  if (!native?.browserClearDownloads) return;
  await native.browserClearDownloads();
}

export async function browserOpenDownload(savePath: string): Promise<void> {
  const native = getElectronBridge();
  if (!native?.browserOpenDownload) return;
  await native.browserOpenDownload(savePath);
}

export async function browserStopAgentControl(scopeId?: string): Promise<void> {
  const native = getElectronBridge();
  if (!native?.browserStopAgentControl) return;
  await native.browserStopAgentControl(scopeId);
}

export async function browserResumeAgentControl(scopeId?: string): Promise<void> {
  const native = getElectronBridge();
  if (!native?.browserResumeAgentControl) return;
  await native.browserResumeAgentControl(scopeId);
}

export async function browserGetStorageSummary(): Promise<BrowserStorageSummary | null> {
  const native = getElectronBridge();
  if (!native) return null;
  return native.browserGetStorageSummary();
}

export async function browserSetPersistSession(
  persist: boolean,
): Promise<BrowserStorageSummary | null> {
  const native = getElectronBridge();
  if (!native) return null;
  return native.browserSetPersistSession(persist);
}

export async function browserClearDomainCookies(
  domain: string,
): Promise<BrowserStorageSummary | null> {
  const native = getElectronBridge();
  if (!native) return null;
  return native.browserClearDomainCookies(domain);
}

export async function browserClearCache(): Promise<void> {
  const native = getElectronBridge();
  if (!native) return;
  await native.browserClearCache();
}

export async function browserClearAllData(): Promise<BrowserStorageSummary | null> {
  const native = getElectronBridge();
  if (!native) return null;
  return native.browserClearAllData();
}

export function subscribeBrowserState(cb: (state: BrowserNavState) => void): () => void {
  const native = getElectronBridge();
  if (!native) return () => {};
  return native.onBrowserState(cb);
}

export function subscribeBrowserOpenTabRequest(
  cb: (req: BrowserOpenTabRequest) => void,
): () => void {
  const native = getElectronBridge();
  if (!native?.onBrowserOpenTabRequest) return () => {};
  return native.onBrowserOpenTabRequest((payload) => {
    if (typeof payload === "string" && payload) {
      cb({ url: payload });
    } else if (payload && typeof payload === "object" && typeof payload.url === "string" && payload.url) {
      cb(payload);
    }
  });
}

export function subscribeBrowserDownloads(
  cb: (items: BrowserDownloadItem[]) => void,
): () => void {
  const native = getElectronBridge();
  if (!native?.onBrowserDownloads) return () => {};
  return native.onBrowserDownloads(cb);
}

export function subscribeBrowserFindResult(
  cb: (result: BrowserFindResult) => void,
): () => void {
  const native = getElectronBridge();
  if (!native?.onBrowserFindResult) return () => {};
  return native.onBrowserFindResult(cb);
}

export function subscribeBrowserControlState(
  cb: (state: BrowserControlState) => void,
): () => void {
  const native = getElectronBridge();
  if (!native?.onBrowserControlState) return () => {};
  return native.onBrowserControlState(cb);
}

export async function getDesktopNotificationsEnabled(): Promise<boolean> {
  const native = getElectronBridge();
  if (!native?.getNotificationsEnabled) return true;
  return native.getNotificationsEnabled();
}

export async function setDesktopNotificationsEnabled(enabled: boolean): Promise<boolean> {
  const native = getElectronBridge();
  if (!native?.setNotificationsEnabled) return Boolean(enabled);
  return native.setNotificationsEnabled(enabled);
}

export async function showDesktopNotification(
  payload: DesktopNotificationPayload,
): Promise<void> {
  const native = getElectronBridge();
  if (!native?.showNotification) return;
  await native.showNotification(payload);
}

export async function updateDesktopTrayState(payload: DesktopTrayStatePayload): Promise<void> {
  const native = getElectronBridge();
  if (!native?.updateTrayState) return;
  await native.updateTrayState(payload);
}

export async function consumePendingDesktopNavigateCommand(): Promise<DesktopNavigateCommand | null> {
  const native = getElectronBridge();
  if (!native?.consumePendingNavigateCommand) return null;
  return native.consumePendingNavigateCommand();
}

export function onDesktopNavigateCommand(cb: (cmd: DesktopNavigateCommand) => void): () => void {
  const native = getElectronBridge();
  if (!native?.onNavigateCommand) return () => {};
  return native.onNavigateCommand(cb);
}

export async function checkDesktopUpdates(): Promise<DesktopUpdateCheckResult | null> {
  const native = getElectronBridge();
  if (!native?.checkForUpdates) return null;
  return native.checkForUpdates();
}

export async function listDesktopCrashLogs(): Promise<DesktopCrashRecord[]> {
  const native = getElectronBridge();
  if (!native?.listCrashLogs) return [];
  return native.listCrashLogs();
}

export async function clearDesktopCrashLogs(): Promise<void> {
  const native = getElectronBridge();
  if (!native?.clearCrashLogs) return;
  await native.clearCrashLogs();
}

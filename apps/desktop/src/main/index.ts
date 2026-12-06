import fs from "node:fs";
import path from "node:path";
import {
  app,
  BrowserWindow,
  dialog,
  ipcMain,
  Menu,
  type MenuItemConstructorOptions,
  nativeImage,
  nativeTheme,
  Notification,
  powerMonitor,
  protocol,
  shell,
  Tray,
} from "electron";
import {
  DESKTOP_IPC_CHANNELS,
  type BrowserBounds,
  type BrowserPreferences,
  type DesktopBridge,
  type DesktopEnvInfo,
  type DesktopNavigateCommand,
  type DesktopNotificationPayload,
  type DesktopTrayStatePayload,
} from "../shared/bridge.js";
import { getDesktopAutoStartState, setDesktopAutoStartEnabled } from "./autostart.js";
import { DesktopBrowserRpcServer } from "./browser-rpc.js";
import { EmbeddedBrowserManager } from "./browser-view.js";
import { clearDesktopCrashes, listDesktopCrashes, recordDesktopCrash } from "./crash-log.js";
import { extractDeepLinkFromArgv, parseDeepLinkUrl } from "./deeplink.js";
import { HostManager } from "./host-manager.js";
import { readEnv } from "../shared/env.js";
import { APP_CSP_HEADER, isAllowedAppNavigation } from "./security.js";
import { checkGitHubUpdate } from "./updater.js";
import {
  loadAppIconPresetId,
  loadCloseToTray,
  loadNotificationsEnabled,
  loadWindowState,
  saveAppIconPresetId,
  saveCloseToTray,
  saveNotificationsEnabled,
  saveWindowBackgroundColor,
  saveWindowState,
} from "./window-state.js";

const APP_SCHEME = "sora";
const APP_ORIGIN = `${APP_SCHEME}://app`;

protocol.registerSchemesAsPrivileged([
  {
    scheme: APP_SCHEME,
    privileges: {
      standard: true,
      secure: true,
      supportFetchAPI: true,
      corsEnabled: true,
      stream: true,
    },
  },
]);

const MIME_BY_EXT: Record<string, string> = {
  ".html": "text/html; charset=utf-8",
  ".js": "application/javascript; charset=utf-8",
  ".mjs": "application/javascript; charset=utf-8",
  ".css": "text/css; charset=utf-8",
  ".json": "application/json; charset=utf-8",
  ".svg": "image/svg+xml",
  ".png": "image/png",
  ".webp": "image/webp",
  ".jpg": "image/jpeg",
  ".jpeg": "image/jpeg",
  ".ico": "image/x-icon",
  ".woff2": "font/woff2",
  ".woff": "font/woff",
  ".ttf": "font/ttf",
  ".otf": "font/otf",
};

function resolveRepoRoot(): string | null {
  const fromDist = path.resolve(__dirname, "..", "..", "..", "..");
  if (fs.existsSync(path.join(fromDist, "apps", "web"))) {
    return fromDist;
  }
  const fromCwd = path.resolve(process.cwd(), "..", "..");
  if (fs.existsSync(path.join(fromCwd, "apps", "web"))) {
    return fromCwd;
  }
  return null;
}

function resolveWebDistDir(repoRoot: string | null): string {
  const packaged = path.join(process.resourcesPath, "web-dist");
  if (app.isPackaged && fs.existsSync(path.join(packaged, "index.html"))) {
    return packaged;
  }
  if (repoRoot) {
    return path.join(repoRoot, "apps", "web", "dist");
  }
  return path.resolve(__dirname, "..", "..", "..", "web", "dist");
}

function resolveIconPath(repoRoot: string | null, fileName: string): string | null {
  const candidates = [
    path.join(process.resourcesPath, "icons", fileName),
    repoRoot ? path.join(repoRoot, "apps", "desktop", "assets", "icons", fileName) : "",
    path.resolve(__dirname, "..", "..", "assets", "icons", fileName),
  ].filter(Boolean);
  return candidates.find((p) => fs.existsSync(p)) ?? null;
}

function isAllowedExternalUrl(rawUrl: string): boolean {
  try {
    const parsed = new URL(rawUrl);
    return parsed.protocol === "http:" || parsed.protocol === "https:" || parsed.protocol === "mailto:";
  } catch {
    return false;
  }
}

function registerAppProtocol(webDistDir: string): void {
  const rootResolved = path.resolve(webDistDir);
  protocol.handle(APP_SCHEME, async (request) => {
    try {
      const parsed = new URL(request.url);
      let rel = decodeURIComponent(parsed.pathname).replace(/^\/+/, "");
      if (!rel || rel.endsWith("/")) {
        rel = `${rel}index.html`;
      }
      const candidate = path.resolve(rootResolved, rel);
      const insideRoot =
        candidate === rootResolved || candidate.startsWith(rootResolved + path.sep);
      const target =
        insideRoot && fs.existsSync(candidate) && fs.statSync(candidate).isFile()
          ? candidate
          : path.join(rootResolved, "index.html");
      const data = await fs.promises.readFile(target);
      const ext = path.extname(target).toLowerCase();
      return new Response(data, {
        status: 200,
        headers: {
          "Content-Type": MIME_BY_EXT[ext] ?? "application/octet-stream",
          ...(ext === ".html" ? { "Content-Security-Policy": APP_CSP_HEADER } : {}),
        },
      });
    } catch {
      return new Response("Not Found", { status: 404 });
    }
  });
}

let mainWindow: BrowserWindow | null = null;
let rendererReady = false;
let tray: Tray | null = null;
let allowWindowClose = false;
let shutdownStarted = false;
let quitConfirmationInFlight = false;
let quitConfirmed = false;
let currentLocale: "zh-CN" | "en" = "zh-CN";
let activeAppIconPresetId = "01-star";
let pendingNavigateCommand: DesktopNavigateCommand | null = null;
const ALLOWED_APP_ICON_PRESETS = new Set([
  "01-star",
  "02-cloud",
  "03-star2",
  "04-cute",
  "05-terminal",
  "06-bird",
  "07-balloon",
  "08-evil",
  "09-leaf",
  "10-lunar",
  "11-solar",
  "12-aurora",
  "13-lightning",
  "14-meteor",
  "15-rainbow",
  "16-snow",
]);

function resolvePresetWindowIconPath(presetId: string): string | null {
  const safeId = ALLOWED_APP_ICON_PRESETS.has(presetId) ? presetId : "01-star";
  return (
    resolveIconPath(repoRoot, path.join("presets", `${safeId}.png`)) ??
    resolveIconPath(repoRoot, "icon.png")
  );
}

function resolvePresetTrayIconPath(presetId: string): string | null {
  const safeId = ALLOWED_APP_ICON_PRESETS.has(presetId) ? presetId : "01-star";
  return (
    resolveIconPath(repoRoot, path.join("presets", `${safeId}-tray.png`)) ??
    resolveIconPath(repoRoot, "tray.png") ??
    resolveIconPath(repoRoot, "32x32.png") ??
    resolveIconPath(repoRoot, "icon.png")
  );
}

function applyDesktopAppIcon(presetId: string): void {
  const safeId = ALLOWED_APP_ICON_PRESETS.has(presetId) ? presetId : "01-star";
  activeAppIconPresetId = safeId;
  saveAppIconPresetId(hostManager.homeDir, safeId);
  const winIconPath = resolvePresetWindowIconPath(safeId);
  if (winIconPath) {
    const img = nativeImage.createFromPath(winIconPath);
    if (!img.isEmpty()) {
      if (mainWindow && !mainWindow.isDestroyed()) {
        mainWindow.setIcon(img);
      }
      if (process.platform === "darwin" && app.dock) {
        app.dock.setIcon(img);
      }
    }
  }
  const trayIconPath = resolvePresetTrayIconPath(safeId);
  if (trayIconPath && tray) {
    const img = nativeImage.createFromPath(trayIconPath);
    if (!img.isEmpty()) {
      tray.setImage(img);
    }
  }
}
let trayState: DesktopTrayStatePayload = { activeRunsCount: 0, recentSessions: [] };
const activeNotifications = new Map<string, Notification>();
const recentCrashTimes: number[] = [];

const repoRoot = resolveRepoRoot();
const hostManager = new HostManager({
  resourceDir: app.isPackaged ? process.resourcesPath : null,
  repoRoot,
});
let closeToTrayEnabled = loadCloseToTray(hostManager.homeDir);
let notificationsEnabled = loadNotificationsEnabled(hostManager.homeDir);
{
  const initialIcon = loadAppIconPresetId(hostManager.homeDir);
  activeAppIconPresetId = ALLOWED_APP_ICON_PRESETS.has(initialIcon) ? initialIcon : "01-star";
}
const browserManager = new EmbeddedBrowserManager();
const browserRpcServer = new DesktopBrowserRpcServer(hostManager.homeDir, browserManager);
hostManager.setExtraEnvProvider((): Record<string, string> => {
  const bridgeEnv = browserRpcServer.getBridgeEnv();
  if (!bridgeEnv) return {};
  return {
    SORA_DESKTOP_BROWSER_URL: bridgeEnv.url,
    SORA_DESKTOP_BROWSER_TOKEN: bridgeEnv.token,
  };
});
hostManager.setCrashListener(({ code, signal, timestamp }) => {
  recordDesktopCrash(hostManager.homeDir, {
    processType: "sidecar",
    reason: signal ? `signal:${signal}` : `exit:${code ?? "unknown"}`,
    exitCode: typeof code === "number" ? code : undefined,
    timestamp,
  });
});
hostManager.setStatusListener((statusEvent) => {
  if (mainWindow && !mainWindow.isDestroyed()) {
    mainWindow.webContents.send(DESKTOP_IPC_CHANNELS.hostStatusChanged, statusEvent);
  }
});

function buildAutoStartAdapter() {
  return {
    platform: process.platform,
    isPackaged: app.isPackaged,
    execPath: process.execPath,
    env: process.env,
    getLoginItemSettings: () => app.getLoginItemSettings(),
    setLoginItemSettings: (settings: {
      openAtLogin: boolean;
      openAsHidden?: boolean;
      args?: string[];
    }) => {
      app.setLoginItemSettings(settings);
    },
  };
}

function focusMainWindow(): void {
  if (!mainWindow || mainWindow.isDestroyed()) {
    if (app.isReady()) {
      createMainWindow();
    }
    return;
  }
  if (!mainWindow.isVisible()) mainWindow.show();
  if (mainWindow.isMinimized()) mainWindow.restore();
  mainWindow.focus();
}

function dispatchNavigateCommand(cmd: DesktopNavigateCommand): void {
  focusMainWindow();
  if (mainWindow && !mainWindow.isDestroyed() && rendererReady) {
    mainWindow.webContents.send(DESKTOP_IPC_CHANNELS.navigateCommand, cmd);
    return;
  }
  pendingNavigateCommand = cmd;
}

function handleDeepLinkUrl(rawUrl: string): void {
  const cmd = parseDeepLinkUrl(rawUrl);
  if (cmd) {
    dispatchNavigateCommand(cmd);
  }
}

async function requestGracefulQuit(): Promise<void> {
  if (quitConfirmationInFlight || quitConfirmed || shutdownStarted) return;
  quitConfirmationInFlight = true;
  try {
    const activeCount = await hostManager.queryActiveRunCount();
    if (activeCount === null || activeCount > 0) {
      const isEn = currentLocale === "en";
      const message =
        activeCount === null
          ? isEn
            ? "Could not verify whether background tasks are still running. Quitting now may interrupt unfinished replies."
            : "暂时无法确认后台是否仍有正在运行的任务，立即退出可能会中断未完成的回复。"
          : isEn
            ? `${activeCount} conversation task${activeCount > 1 ? "s are" : " is"} still running. Quitting now will stop active tasks.`
            : `当前仍有 ${activeCount} 个对话任务正在运行，立即退出将中断这些任务。`;
      const detail = isEn
        ? "Are you sure you want to quit Sora?"
        : "确认要退出 Sora 吗？";
      const options: Electron.MessageBoxOptions = {
        type: "question",
        title: isEn ? "Quit Sora" : "退出 Sora",
        message,
        detail,
        buttons: isEn ? ["Cancel", "Quit"] : ["取消", "仍然退出"],
        defaultId: 0,
        cancelId: 0,
      };
      const parentWin =
        mainWindow && !mainWindow.isDestroyed() && mainWindow.isVisible() ? mainWindow : undefined;
      const { response } = parentWin
        ? await dialog.showMessageBox(parentWin, options)
        : await dialog.showMessageBox(options);
      if (response !== 1) return;
    }
    quitConfirmed = true;
    allowWindowClose = true;
    app.quit();
  } finally {
    quitConfirmationInFlight = false;
  }
}

function formatTraySessionLabel(title: string, isEn: boolean): string {
  const clean = title.trim() || (isEn ? "Untitled Chat" : "未命名对话");
  return clean.length > 26 ? `${clean.slice(0, 25)}…` : clean;
}

function refreshTrayUi(): void {
  if (!tray) return;
  const isEn = currentLocale === "en";
  tray.setContextMenu(buildTrayMenu());
  if (trayState.activeRunsCount > 0) {
    tray.setToolTip(
      isEn
        ? `Sora — ${trayState.activeRunsCount} active task${trayState.activeRunsCount > 1 ? "s" : ""}`
        : `Sora — 正在运行 ${trayState.activeRunsCount} 个任务`,
    );
  } else {
    tray.setToolTip("Sora");
  }
}

function buildTrayMenu(): Menu {
  const isEn = currentLocale === "en";
  const template: MenuItemConstructorOptions[] = [];

  if (trayState.activeRunsCount > 0) {
    template.push(
      {
        label: isEn
          ? `Running: ${trayState.activeRunsCount} active task${trayState.activeRunsCount > 1 ? "s" : ""}`
          : `运行中：${trayState.activeRunsCount} 个任务`,
        enabled: false,
      },
      { type: "separator" },
    );
  }

  template.push(
    {
      label: isEn ? "Show Sora" : "显示 Sora",
      click: () => focusMainWindow(),
    },
    {
      label: isEn ? "New Chat" : "新对话",
      click: () => dispatchNavigateCommand({ kind: "new_chat" }),
    },
  );

  if (trayState.recentSessions.length > 0) {
    template.push({ type: "separator" });
    for (const sess of trayState.recentSessions.slice(0, 5)) {
      template.push({
        label: formatTraySessionLabel(sess.title, isEn),
        click: () => dispatchNavigateCommand({ kind: "bot", botId: sess.id }),
      });
    }
  }

  template.push(
    { type: "separator" },
    {
      label: isEn ? "Check for Updates…" : "检查更新…",
      click: () =>
        dispatchNavigateCommand({
          kind: "settings",
          tab: "diagnostics",
          autoCheckUpdate: true,
        }),
    },
    {
      label: isEn ? "Quit Sora" : "退出 Sora",
      click: () => {
        void requestGracefulQuit();
      },
    },
  );

  return Menu.buildFromTemplate(template);
}

function createTray(): void {
  const iconPath = resolvePresetTrayIconPath(activeAppIconPresetId);
  if (!iconPath) return;
  const img = nativeImage.createFromPath(iconPath);
  if (img.isEmpty()) return;
  tray = new Tray(img);
  tray.setToolTip("Sora");
  tray.setContextMenu(buildTrayMenu());
  tray.on("click", () => focusMainWindow());
}

function configureApplicationMenu(): void {
  const editMenu: MenuItemConstructorOptions = { role: "editMenu" };
  const viewSubmenu: MenuItemConstructorOptions[] = [
    { role: "reload" },
    { role: "forceReload" },
    { type: "separator" },
    { role: "resetZoom" },
    { role: "zoomIn" },
    { role: "zoomOut" },
    { type: "separator" },
    { role: "togglefullscreen" },
  ];
  if (!app.isPackaged) {
    viewSubmenu.push({ type: "separator" }, { role: "toggleDevTools" });
  }
  const viewMenu: MenuItemConstructorOptions = {
    label: "View",
    submenu: viewSubmenu,
  };
  if (process.platform === "darwin") {
    Menu.setApplicationMenu(
      Menu.buildFromTemplate([
        { role: "appMenu" },
        editMenu,
        viewMenu,
        { role: "windowMenu" },
      ]),
    );
    return;
  }
  Menu.setApplicationMenu(Menu.buildFromTemplate([editMenu, viewMenu]));
}

function createMainWindow(): void {
  const devUrl = readEnv("SORA_DEV_URL");
  const bounds = loadWindowState(hostManager.homeDir);
  const appIconPath = resolvePresetWindowIconPath(activeAppIconPresetId);
  const isMac = process.platform === "darwin";
  const initialBg =
    bounds.backgroundColor || (nativeTheme.shouldUseDarkColors ? "#161614" : "#f7f6f2");

  const win = new BrowserWindow({
    width: bounds.width,
    height: bounds.height,
    x: bounds.x,
    y: bounds.y,
    minWidth: 960,
    minHeight: 640,
    show: false,
    title: "Sora",
    icon: appIconPath ?? undefined,
    backgroundColor: initialBg,
    frame: isMac,
    ...(isMac
      ? {
          titleBarStyle: "hiddenInset" as const,
          trafficLightPosition: { x: 14, y: 12 },
        }
      : {
          autoHideMenuBar: true,
        }),
    webPreferences: {
      preload: path.join(__dirname, "..", "preload", "index.cjs"),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
      spellcheck: false,
    },
  });

  if (bounds.maximized) {
    win.maximize();
  }

  let saveTimer: ReturnType<typeof setTimeout> | null = null;
  const scheduleSave = () => {
    if (saveTimer) clearTimeout(saveTimer);
    saveTimer = setTimeout(() => {
      if (!win.isDestroyed()) saveWindowState(hostManager.homeDir, win);
    }, 300);
  };

  win.on("resize", scheduleSave);
  win.on("move", scheduleSave);
  win.on("focus", () => {
    for (const notification of activeNotifications.values()) {
      try {
        notification.close();
      } catch {
        // Ignore stale OS notification handles on cleanup.
      }
    }
    activeNotifications.clear();
  });
  win.on("maximize", () => {
    if (!win.isDestroyed()) {
      win.webContents.send(DESKTOP_IPC_CHANNELS.windowMaximizedChanged, true);
    }
  });
  win.on("unmaximize", () => {
    if (!win.isDestroyed()) {
      win.webContents.send(DESKTOP_IPC_CHANNELS.windowMaximizedChanged, false);
    }
  });
  win.on("close", (event) => {
    if (saveTimer) clearTimeout(saveTimer);
    saveWindowState(hostManager.homeDir, win);
    if (!allowWindowClose) {
      event.preventDefault();
      if (tray && closeToTrayEnabled) {
        win.hide();
      } else {
        void requestGracefulQuit();
      }
    }
  });
  win.on("closed", () => {
    browserManager.destroy();
    if (mainWindow === win) {
      mainWindow = null;
      rendererReady = false;
    }
  });

  win.webContents.on("did-start-loading", () => {
    rendererReady = false;
    browserManager.destroy();
  });

  win.webContents.on("did-finish-load", () => {
    rendererReady = true;
    browserManager.setHostWindow(win);
  });

  win.webContents.on("render-process-gone", (_event, details) => {
    if (details.reason === "clean-exit") return;
    rendererReady = false;
    browserManager.destroy();
    const now = Date.now();
    recordDesktopCrash(hostManager.homeDir, {
      processType: "renderer",
      reason: details.reason,
      exitCode: details.exitCode,
      timestamp: now,
    });
    while (recentCrashTimes.length > 0 && now - recentCrashTimes[0]! > 60_000) {
      recentCrashTimes.shift();
    }
    if (recentCrashTimes.length < 3) {
      recentCrashTimes.push(now);
      setTimeout(() => {
        if (!win.isDestroyed()) {
          win.reload();
        }
      }, 600);
    }
  });

  win.once("ready-to-show", () => {
    win.show();
  });

  const openUrlByPreference = (url: string) => {
    if (!isAllowedExternalUrl(url)) return;
    let isLocal = false;
    try {
      const host = new URL(url).hostname.toLowerCase();
      isLocal = host === "localhost" || host === "127.0.0.1" || host === "::1" || host === "[::1]";
    } catch {
      isLocal = false;
    }
    const prefs = browserManager.getPreferences();
    const target = isLocal ? prefs.localLinkTarget : prefs.externalLinkTarget;
    if (target === "builtin" && !win.isDestroyed()) {
      win.webContents.send(DESKTOP_IPC_CHANNELS.browserOpenTabRequested, {
        url,
        source: "link",
      });
      return;
    }
    void shell.openExternal(url);
  };

  win.webContents.setWindowOpenHandler(({ url }) => {
    openUrlByPreference(url);
    return { action: "deny" };
  });

  win.webContents.on("will-navigate", (event, url) => {
    const allowedOrigin = devUrl || APP_ORIGIN;
    if (!isAllowedAppNavigation(url, allowedOrigin)) {
      event.preventDefault();
      openUrlByPreference(url);
    }
  });

  win.webContents.on("context-menu", (_event, params) => {
    const hasSelection = params.selectionText.trim().length > 0;
    if (!params.isEditable && !hasSelection) return;
    const isEn = currentLocale === "en";
    const template: MenuItemConstructorOptions[] = [];
    if (params.isEditable) {
      template.push(
        { role: "undo", label: isEn ? "Undo" : "撤销", enabled: params.editFlags.canUndo },
        { role: "redo", label: isEn ? "Redo" : "重做", enabled: params.editFlags.canRedo },
        { type: "separator" },
        { role: "cut", label: isEn ? "Cut" : "剪切", enabled: params.editFlags.canCut },
        { role: "copy", label: isEn ? "Copy" : "复制", enabled: params.editFlags.canCopy },
        { role: "paste", label: isEn ? "Paste" : "粘贴", enabled: params.editFlags.canPaste },
        { type: "separator" },
        { role: "selectAll", label: isEn ? "Select All" : "全选" },
      );
    } else if (hasSelection) {
      template.push(
        { role: "copy", label: isEn ? "Copy" : "复制", enabled: params.editFlags.canCopy },
        { role: "selectAll", label: isEn ? "Select All" : "全选" },
      );
    }
    if (!app.isPackaged) {
      template.push(
        { type: "separator" },
        {
          label: isEn ? "Inspect Element" : "检查元素",
          click: () => win.webContents.inspectElement(params.x, params.y),
        },
      );
    }
    if (template.length > 0) {
      Menu.buildFromTemplate(template).popup({ window: win });
    }
  });

  if (devUrl) {
    void win.loadURL(devUrl);
  } else {
    void win.loadURL(`${APP_ORIGIN}/index.html`);
  }

  mainWindow = win;
  browserManager.setHostWindow(win);
}

function registerIpcHandlers(): void {
  ipcMain.handle(DESKTOP_IPC_CHANNELS.getEnv, async (): Promise<DesktopEnvInfo> => {
    const platform =
      process.platform === "darwin" || process.platform === "win32"
        ? process.platform
        : "linux";
    return {
      isElectron: true,
      version: app.getVersion(),
      platform,
      arch: process.arch,
      homeDir: hostManager.homeDir,
    };
  });

  ipcMain.handle(DESKTOP_IPC_CHANNELS.getHostConnection, async () => {
    return hostManager.ensureConnected();
  });

  ipcMain.handle(DESKTOP_IPC_CHANNELS.reconnectHost, async () => {
    return hostManager.reconnect();
  });

  ipcMain.handle(
    DESKTOP_IPC_CHANNELS.pickDirectory,
    async (_event, title?: string): Promise<string | null> => {
      const targetWin = mainWindow && !mainWindow.isDestroyed() ? mainWindow : undefined;
      const result = targetWin
        ? await dialog.showOpenDialog(targetWin, {
            title: title || (currentLocale === "en" ? "Select Workspace Folder" : "选择工作区目录"),
            properties: ["openDirectory", "createDirectory"],
          })
        : await dialog.showOpenDialog({
            title: title || (currentLocale === "en" ? "Select Workspace Folder" : "选择工作区目录"),
            properties: ["openDirectory", "createDirectory"],
          });
      if (result.canceled || result.filePaths.length === 0) return null;
      return result.filePaths[0] ?? null;
    },
  );

  ipcMain.handle(DESKTOP_IPC_CHANNELS.openExternal, async (_event, url: string) => {
    if (typeof url === "string" && isAllowedExternalUrl(url)) {
      await shell.openExternal(url);
    }
  });

  ipcMain.handle(DESKTOP_IPC_CHANNELS.revealInFileManager, async (_event, absPath: string) => {
    if (typeof absPath !== "string" || !absPath.trim()) return;
    if (fs.existsSync(absPath)) {
      shell.showItemInFolder(absPath);
    }
  });

  ipcMain.handle(
    DESKTOP_IPC_CHANNELS.setLanguage,
    async (_event, locale: "zh-CN" | "en") => {
      currentLocale = locale === "en" ? "en" : "zh-CN";
      refreshTrayUi();
    },
  );

  ipcMain.handle(
    DESKTOP_IPC_CHANNELS.setThemeAppearance,
    async (_event, _dark: boolean, surfaceColor: string) => {
      if (typeof surfaceColor === "string" && surfaceColor.startsWith("#")) {
        saveWindowBackgroundColor(hostManager.homeDir, surfaceColor);
        if (mainWindow && !mainWindow.isDestroyed()) {
          mainWindow.setBackgroundColor(surfaceColor);
        }
      }
    },
  );

  ipcMain.handle(DESKTOP_IPC_CHANNELS.setAppIcon, async (_event, presetId: string) => {
    applyDesktopAppIcon(typeof presetId === "string" ? presetId : "01-star");
  });

  ipcMain.handle(DESKTOP_IPC_CHANNELS.windowMinimize, async () => {
    if (mainWindow && !mainWindow.isDestroyed()) {
      mainWindow.minimize();
    }
  });

  ipcMain.handle(DESKTOP_IPC_CHANNELS.windowToggleMaximize, async () => {
    if (!mainWindow || mainWindow.isDestroyed()) return false;
    if (mainWindow.isMaximized()) {
      mainWindow.unmaximize();
    } else {
      mainWindow.maximize();
    }
    return mainWindow.isMaximized();
  });

  ipcMain.handle(DESKTOP_IPC_CHANNELS.windowClose, async () => {
    if (mainWindow && !mainWindow.isDestroyed()) {
      mainWindow.close();
    }
  });

  ipcMain.handle(DESKTOP_IPC_CHANNELS.windowIsMaximized, async () => {
    return Boolean(mainWindow && !mainWindow.isDestroyed() && mainWindow.isMaximized());
  });

  ipcMain.handle(DESKTOP_IPC_CHANNELS.getCloseToTray, async () => {
    return closeToTrayEnabled;
  });

  ipcMain.handle(DESKTOP_IPC_CHANNELS.setCloseToTray, async (_event, enabled: boolean) => {
    closeToTrayEnabled = saveCloseToTray(hostManager.homeDir, Boolean(enabled));
    return closeToTrayEnabled;
  });

  ipcMain.handle(DESKTOP_IPC_CHANNELS.getAutoStart, async () => {
    return getDesktopAutoStartState(buildAutoStartAdapter());
  });

  ipcMain.handle(DESKTOP_IPC_CHANNELS.setAutoStart, async (_event, enabled: boolean) => {
    return setDesktopAutoStartEnabled(Boolean(enabled), buildAutoStartAdapter());
  });

  ipcMain.handle(DESKTOP_IPC_CHANNELS.getNotificationsEnabled, async () => {
    return notificationsEnabled;
  });

  ipcMain.handle(DESKTOP_IPC_CHANNELS.setNotificationsEnabled, async (_event, enabled: boolean) => {
    notificationsEnabled = saveNotificationsEnabled(hostManager.homeDir, Boolean(enabled));
    return notificationsEnabled;
  });

  ipcMain.handle(
    DESKTOP_IPC_CHANNELS.showNotification,
    async (_event, payload: DesktopNotificationPayload) => {
      if (!notificationsEnabled || !Notification.isSupported()) return;
      if (mainWindow && !mainWindow.isDestroyed() && mainWindow.isVisible() && mainWindow.isFocused()) {
        return;
      }
      const tag = typeof payload?.tag === "string" && payload.tag ? payload.tag : "default";
      const prev = activeNotifications.get(tag);
      if (prev) {
        prev.close();
        activeNotifications.delete(tag);
      }
      const iconPath = resolvePresetWindowIconPath(activeAppIconPresetId);
      const notification = new Notification({
        title: String(payload?.title || "Sora"),
        body: String(payload?.body || ""),
        ...(iconPath ? { icon: iconPath } : {}),
      });
      activeNotifications.set(tag, notification);
      notification.on("click", () => {
        activeNotifications.delete(tag);
        notification.close();
        if (payload?.command) {
          dispatchNavigateCommand(payload.command);
        } else {
          focusMainWindow();
        }
      });
      notification.on("close", () => {
        if (activeNotifications.get(tag) === notification) {
          activeNotifications.delete(tag);
        }
      });
      notification.show();
    },
  );

  ipcMain.handle(
    DESKTOP_IPC_CHANNELS.updateTrayState,
    async (_event, payload: DesktopTrayStatePayload) => {
      const count =
        typeof payload?.activeRunsCount === "number" && Number.isFinite(payload.activeRunsCount)
          ? Math.max(0, Math.round(payload.activeRunsCount))
          : 0;
      const sessions = Array.isArray(payload?.recentSessions)
        ? payload.recentSessions
            .filter(
              (item) =>
                Boolean(item) &&
                typeof item.id === "string" &&
                item.id.trim().length > 0 &&
                typeof item.title === "string",
            )
            .slice(0, 5)
        : [];
      trayState = { activeRunsCount: count, recentSessions: sessions };
      refreshTrayUi();
    },
  );

  ipcMain.handle(DESKTOP_IPC_CHANNELS.consumePendingNavigateCommand, async () => {
    const cmd = pendingNavigateCommand;
    pendingNavigateCommand = null;
    rendererReady = true;
    return cmd;
  });

  ipcMain.handle(DESKTOP_IPC_CHANNELS.checkForUpdates, async () => {
    return checkGitHubUpdate(app.getVersion(), process.platform, process.arch);
  });

  ipcMain.handle(DESKTOP_IPC_CHANNELS.listCrashLogs, async () => {
    return listDesktopCrashes(hostManager.homeDir);
  });

  ipcMain.handle(DESKTOP_IPC_CHANNELS.clearCrashLogs, async () => {
    clearDesktopCrashes(hostManager.homeDir);
  });

  ipcMain.handle(
    DESKTOP_IPC_CHANNELS.browserMount,
    async (_event, bounds: BrowserBounds, url?: string, tabId?: string, scopeId?: string) => {
      return browserManager.mount(mainWindow, bounds, url, tabId, scopeId);
    },
  );

  ipcMain.handle(
    DESKTOP_IPC_CHANNELS.browserSetBounds,
    async (_event, bounds: BrowserBounds, tabId?: string) => {
      browserManager.setBounds(bounds, tabId);
    },
  );

  ipcMain.handle(DESKTOP_IPC_CHANNELS.browserHide, async (_event, tabId?: string) => {
    browserManager.hide(tabId);
  });

  ipcMain.handle(
    DESKTOP_IPC_CHANNELS.browserNavigate,
    async (_event, rawUrl: string, tabId?: string, scopeId?: string) => {
      return browserManager.navigate(mainWindow, rawUrl, tabId, scopeId);
    },
  );

  ipcMain.handle(
    DESKTOP_IPC_CHANNELS.browserCreateTab,
    async (_event, bounds: BrowserBounds, url?: string, scopeId?: string) => {
      return browserManager.createTab(mainWindow, bounds, url, scopeId);
    },
  );

  ipcMain.handle(
    DESKTOP_IPC_CHANNELS.browserSwitchTab,
    async (_event, tabId: string, bounds: BrowserBounds) => {
      return browserManager.switchTab(mainWindow, tabId, bounds);
    },
  );

  ipcMain.handle(DESKTOP_IPC_CHANNELS.browserCloseTab, async (_event, tabId: string) => {
    return browserManager.closeTab(tabId);
  });

  ipcMain.handle(DESKTOP_IPC_CHANNELS.browserCloseScope, async (_event, scopeId: string) => {
    browserManager.closeScope(String(scopeId ?? ""));
  });

  ipcMain.handle(DESKTOP_IPC_CHANNELS.browserBack, async (_event, tabId?: string) =>
    browserManager.goBack(tabId),
  );
  ipcMain.handle(DESKTOP_IPC_CHANNELS.browserForward, async (_event, tabId?: string) =>
    browserManager.goForward(tabId),
  );
  ipcMain.handle(DESKTOP_IPC_CHANNELS.browserReload, async (_event, tabId?: string) =>
    browserManager.reload(tabId),
  );
  ipcMain.handle(DESKTOP_IPC_CHANNELS.browserStop, async (_event, tabId?: string) =>
    browserManager.stop(tabId),
  );
  ipcMain.handle(DESKTOP_IPC_CHANNELS.browserDestroy, async () => browserManager.destroy());
  ipcMain.handle(DESKTOP_IPC_CHANNELS.browserGetPageContext, async (_event, tabId?: string) =>
    browserManager.getPageContext(tabId),
  );
  ipcMain.handle(DESKTOP_IPC_CHANNELS.browserPickElement, async (_event, tabId?: string) =>
    browserManager.pickElement(tabId),
  );
  ipcMain.handle(DESKTOP_IPC_CHANNELS.browserCancelElementPick, async (_event, tabId?: string) =>
    browserManager.cancelElementPick(tabId),
  );
  ipcMain.handle(DESKTOP_IPC_CHANNELS.browserCaptureScreenshot, async (_event, tabId?: string) =>
    browserManager.captureScreenshot(tabId),
  );
  ipcMain.handle(
    DESKTOP_IPC_CHANNELS.browserFindInPage,
    async (
      _event,
      text: string,
      options?: { forward?: boolean; findNext?: boolean; tabId?: string },
    ) => {
      browserManager.findInPage(String(text ?? ""), options);
    },
  );
  ipcMain.handle(DESKTOP_IPC_CHANNELS.browserStopFindInPage, async (_event, tabId?: string) => {
    browserManager.stopFindInPage(tabId);
  });
  ipcMain.handle(
    DESKTOP_IPC_CHANNELS.browserSetZoom,
    async (_event, factor: number, tabId?: string) => browserManager.setZoom(Number(factor), tabId),
  );
  ipcMain.handle(DESKTOP_IPC_CHANNELS.browserGetZoom, async (_event, tabId?: string) =>
    browserManager.getZoom(tabId),
  );
  ipcMain.handle(DESKTOP_IPC_CHANNELS.browserPrint, async (_event, tabId?: string) => {
    browserManager.print(tabId);
  });
  ipcMain.handle(DESKTOP_IPC_CHANNELS.browserGetPreferences, async () =>
    browserManager.getPreferences(),
  );
  ipcMain.handle(
    DESKTOP_IPC_CHANNELS.browserUpdatePreferences,
    async (_event, patch: Partial<BrowserPreferences>) =>
      browserManager.updatePreferences(patch ?? {}),
  );
  ipcMain.handle(DESKTOP_IPC_CHANNELS.browserGetHistory, async (_event, query?: string) =>
    browserManager.getHistory(query),
  );
  ipcMain.handle(DESKTOP_IPC_CHANNELS.browserDeleteHistoryItem, async (_event, id: string) =>
    browserManager.deleteHistoryItem(String(id ?? "")),
  );
  ipcMain.handle(DESKTOP_IPC_CHANNELS.browserClearHistory, async () => {
    browserManager.clearHistory();
  });
  ipcMain.handle(DESKTOP_IPC_CHANNELS.browserGetDownloads, async () =>
    browserManager.getDownloads(),
  );
  ipcMain.handle(DESKTOP_IPC_CHANNELS.browserClearDownloads, async () => {
    browserManager.clearDownloads();
  });
  ipcMain.handle(DESKTOP_IPC_CHANNELS.browserOpenDownload, async (_event, savePath: string) =>
    browserManager.openDownload(String(savePath ?? "")),
  );
  ipcMain.handle(DESKTOP_IPC_CHANNELS.browserStopAgentControl, async (_event, scopeId?: string) => {
    browserManager.stopAgentControl(scopeId);
  });
  ipcMain.handle(DESKTOP_IPC_CHANNELS.browserResumeAgentControl, async (_event, scopeId?: string) => {
    browserManager.resumeAgentControl(scopeId);
  });
  ipcMain.handle(DESKTOP_IPC_CHANNELS.browserGetStorageSummary, async () =>
    browserManager.getStorageSummary(),
  );
  ipcMain.handle(
    DESKTOP_IPC_CHANNELS.browserSetPersistSession,
    async (_event, persist: boolean) => browserManager.setPersistSession(Boolean(persist)),
  );
  ipcMain.handle(
    DESKTOP_IPC_CHANNELS.browserClearDomainCookies,
    async (_event, domain: string) => browserManager.clearDomainCookies(String(domain ?? "")),
  );
  ipcMain.handle(DESKTOP_IPC_CHANNELS.browserClearCache, async () => browserManager.clearCache());
  ipcMain.handle(DESKTOP_IPC_CHANNELS.browserClearAllData, async () =>
    browserManager.clearAllData(),
  );
}

const initialDeepLink = extractDeepLinkFromArgv(process.argv);
if (initialDeepLink) {
  const initialCmd = parseDeepLinkUrl(initialDeepLink);
  if (initialCmd) pendingNavigateCommand = initialCmd;
}

app.setName("Sora");

const gotSingleInstanceLock = app.requestSingleInstanceLock();
if (!gotSingleInstanceLock) {
  app.quit();
} else {
  app.on("second-instance", (_event, argv) => {
    const url = extractDeepLinkFromArgv(argv);
    if (url) {
      handleDeepLinkUrl(url);
    } else {
      focusMainWindow();
    }
  });

  app.on("open-url", (event, url) => {
    event.preventDefault();
    handleDeepLinkUrl(url);
  });

  void app.whenReady().then(() => {
    if (app.isPackaged) {
      const registered = app.setAsDefaultProtocolClient(APP_SCHEME);
      if (!registered) {
        console.warn(`[desktop] failed to register default protocol client for ${APP_SCHEME}://`);
      }
    }
    configureApplicationMenu();
    if (!readEnv("SORA_DEV_URL")) {
      registerAppProtocol(resolveWebDistDir(repoRoot));
    }
    registerIpcHandlers();
    createTray();
    const launchedInBackground =
      process.argv.includes("--background") ||
      (process.platform === "darwin" && Boolean(app.getLoginItemSettings().wasOpenedAsHidden));
    if (!launchedInBackground || !tray) {
      createMainWindow();
    }

    powerMonitor.on("resume", () => {
      void hostManager.handleSystemWake().then((conn) => {
        if (mainWindow && !mainWindow.isDestroyed()) {
          if (conn) {
            mainWindow.webContents.send(DESKTOP_IPC_CHANNELS.hostStatusChanged, {
              status: "restarted",
              connection: conn,
            });
          }
          mainWindow.webContents.send(DESKTOP_IPC_CHANNELS.systemResumed);
        }
      });
    });

    void browserRpcServer
      .start()
      .catch((err) => console.warn("[desktop] failed to start browser RPC server:", err))
      .finally(() => {
        void hostManager.ensureConnected().catch(() => undefined);
      });

    app.on("activate", () => {
      if (BrowserWindow.getAllWindows().length === 0) {
        createMainWindow();
      } else {
        focusMainWindow();
      }
    });
  });

  app.on("before-quit", (event) => {
    if (shutdownStarted) {
      event.preventDefault();
      return;
    }
    if (!quitConfirmed) {
      event.preventDefault();
      void requestGracefulQuit();
      return;
    }
    allowWindowClose = true;
    shutdownStarted = true;
    event.preventDefault();
    void browserManager
      .flushCookies()
      .catch(() => undefined)
      .then(() => {
        browserRpcServer.stop();
        browserManager.destroy();
        return hostManager.shutdownIfOwned();
      })
      .finally(() => {
        app.exit(0);
      });
  });

  app.on("window-all-closed", () => {
    if (process.platform !== "darwin") {
      app.quit();
    }
  });
}

export type { DesktopBridge };

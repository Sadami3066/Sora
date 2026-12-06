import { Suspense, useEffect, useRef, useState } from "react";
import { IconLayoutSidebarRightCollapse } from "@tabler/icons-react";
import { useI18n } from "../i18n";
import { browserHide, subscribeBrowserOpenTabRequest } from "../platform/bridge";
import { useBotStore } from "../stores/botStore";
import { useConnectionStore } from "../stores/connectionStore";
import { useGroupStore } from "../stores/groupStore";
import { useSessionStore } from "../stores/sessionStore";
import { useSettingsStore } from "../stores/settingsStore";
import { previewTargetKey, useWorkbenchStore } from "../stores/workbenchStore";
import { IconButton, Input, SplitHandle } from "../ui";
import { BrandIcon } from "../features/shared/BrandAssets";
import {
  getAvailableWorkbenchPanels,
  getWorkbenchPanel,
  type WorkbenchPanelDefinition,
} from "./registry";

const TAB_BRAND_ICONS: Record<string, string> = {
  files: "file/folder_closed",
  diff: "system/git_branch",
  terminal: "system/terminal",
  browser: "system/language",
};

function NewTabLauncher({
  tabId,
  available,
  isElectron,
  onSelectPanel,
  onOpenUrl,
}: {
  tabId: string;
  available: WorkbenchPanelDefinition[];
  isElectron: boolean;
  onSelectPanel: (panelId: string) => void;
  onOpenUrl: (url: string) => void;
}) {
  const { t } = useI18n();
  const [query, setQuery] = useState("");

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = query.trim();
    if (!trimmed) return;
    if (isElectron) {
      onOpenUrl(trimmed);
    } else {
      onSelectPanel("files");
    }
  };

  return (
    <div
      key={tabId}
      className="flex h-full min-h-0 flex-1 flex-col items-center justify-center px-6 py-8"
      style={{ background: "var(--pi-surface)" }}
    >
      <div className="w-full max-w-[380px] space-y-6">
        {isElectron && (
          <form onSubmit={handleSubmit} className="relative">
            <BrandIcon
              name="action/search"
              size={15}
              className="pointer-events-none absolute top-1/2 left-3.5 -translate-y-1/2"
              style={{ color: "var(--pi-ink-tertiary)" }}
            />
            <Input
              autoFocus
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder={t("wb.newTabSearchPlaceholder")}
              className="h-10 rounded-[8px] pl-9 text-[13px]"
            />
          </form>
        )}

        <div className="space-y-2.5">
          <div className="px-1 text-[12px] font-medium" style={{ color: "var(--pi-ink-tertiary)" }}>
            {t("wb.quickLaunch")}
          </div>
          <div className="grid grid-cols-2 gap-2.5">
            {available.map((panel) => {
              const Icon = panel.icon;
              const brandIcon = TAB_BRAND_ICONS[panel.id];
              return (
                <button
                  key={panel.id}
                  type="button"
                  onClick={() => onSelectPanel(panel.id)}
                  className="flex flex-col items-start gap-2.5 rounded-[14px] p-4 text-left transition-[background-color,border-color,transform] duration-150 hover:bg-[var(--pi-hover)] motion-safe:active:scale-[0.98]"
                  style={{
                    background: "var(--pi-chrome)",
                    border: "1px solid var(--pi-canvas-border)",
                    color: "var(--pi-ink)",
                  }}
                >
                  <span
                    className="flex h-7 w-7 items-center justify-center rounded-[8px]"
                    style={{
                      background: "var(--pi-canvas)",
                      color: "var(--pi-ink-secondary)",
                    }}
                  >
                    {brandIcon ? (
                      <BrandIcon name={brandIcon} size={15} />
                    ) : (
                      <Icon size={15.5} stroke={1.7} />
                    )}
                  </span>
                  <span className="text-[13px] font-medium">{t(panel.labelKey)}</span>
                </button>
              );
            })}
          </div>
        </div>
      </div>
    </div>
  );
}

export function WorkbenchDock({
  activeView = "chat",
  sidebarOpen = true,
}: {
  activeView?: string;
  sidebarOpen?: boolean;
}) {
  const { t } = useI18n();
  const open = useWorkbenchStore((s) => s.open);
  const tabs = useWorkbenchStore((s) => s.tabs);
  const activeTabId = useWorkbenchStore((s) => s.activeTabId);
  const width = useWorkbenchStore((s) => s.width);
  const addTab = useWorkbenchStore((s) => s.addTab);
  const replaceTab = useWorkbenchStore((s) => s.replaceTab);
  const selectTab = useWorkbenchStore((s) => s.selectTab);
  const closeTab = useWorkbenchStore((s) => s.closeTab);
  const close = useWorkbenchStore((s) => s.close);
  const setWidth = useWorkbenchStore((s) => s.setWidth);
  const overlayCount = useWorkbenchStore((s) => s.overlayCount);
  const pushOverlay = useWorkbenchStore((s) => s.pushOverlay);
  const popOverlay = useWorkbenchStore((s) => s.popOverlay);

  const activeBotId = useSessionStore((s) => s.activeBotId);
  const sessionIdByBot = useSessionStore((s) => s.sessionIdByBot);
  const bots = useBotStore((s) => s.bots);
  const groups = useGroupStore((s) => s.groups);
  const selectedGroupId = useGroupStore((s) => s.selectedGroupId);
  const desktopEnv = useConnectionStore((s) => s.desktopEnv);
  const isElectron = Boolean(desktopEnv?.isElectron);

  const [resizing, setResizing] = useState(false);
  const [viewportWidth, setViewportWidth] = useState(() =>
    typeof window !== "undefined" ? window.innerWidth : 1360,
  );

  useEffect(() => {
    if (typeof window === "undefined") return undefined;
    const onResize = () => setViewportWidth(window.innerWidth);
    window.addEventListener("resize", onResize);
    return () => window.removeEventListener("resize", onResize);
  }, []);

  const dragCleanupRef = useRef<(() => void) | null>(null);
  useEffect(() => {
    return () => {
      dragCleanupRef.current?.();
    };
  }, []);

  useEffect(() => {
    if (!isElectron) return undefined;
    return subscribeBrowserOpenTabRequest((url) => {
      const state = useWorkbenchStore.getState();
      const existingBrowser = state.tabs.find((tab) => tab.panelId === "browser");
      if (existingBrowser && (!state.open || state.activeTabId !== existingBrowser.id)) {
        state.openPanel("browser", url ? { url } : undefined);
      } else {
        state.addTab("browser", url ? { url } : undefined);
      }
    });
  }, [isElectron]);

  const activeGroup =
    activeView === "group" && selectedGroupId
      ? groups.find((g) => g.id === selectedGroupId) ?? null
      : null;
  const localDeviceId = bots.find((b) => !b.isRemote)?.deviceId ?? null;
  const relayDevices = useSettingsStore((s) => s.relayDevices);
  const relayStatus = useSettingsStore((s) => s.relayStatus);
  const workbenchDeviceId = useWorkbenchStore((s) => s.workbenchDeviceId);
  const openFiles = useWorkbenchStore((s) => s.openFiles);
  const closePreviewFile = useWorkbenchStore((s) => s.closePreviewFile);
  const useGroupWorkspace = Boolean(activeGroup && activeGroup.workingDir);
  const groupWdDevice = activeGroup?.workingDir?.deviceId ?? "";
  const groupWdPath = activeGroup?.workingDir?.path ?? "";
  const groupIdKey = activeGroup?.id ?? "";
  const lastSyncedGroupRef = useRef<string>("");

  useEffect(() => {
    if (!useGroupWorkspace || !groupIdKey || !groupWdPath) {
      lastSyncedGroupRef.current = "";
      if (workbenchDeviceId) {
        useWorkbenchStore.getState().setWorkbenchTarget("", "");
      }
      return;
    }
    const syncKey = `${groupIdKey}:${groupWdDevice}:${groupWdPath}`;
    if (lastSyncedGroupRef.current === syncKey) return;
    lastSyncedGroupRef.current = syncKey;
    const apiDev =
      groupWdDevice && groupWdDevice !== "local" && groupWdDevice !== localDeviceId
        ? groupWdDevice
        : "";
    useWorkbenchStore.getState().setWorkbenchTarget(apiDev, groupWdPath);
  }, [groupIdKey, groupWdDevice, groupWdPath, localDeviceId, useGroupWorkspace, workbenchDeviceId]);

  useEffect(() => {
    const enrolled = Boolean(relayStatus?.enrolled);
    const activeRemoteDeviceIds = new Set(
      enrolled ? relayDevices.filter((d) => !d.isSelf).map((d) => d.deviceId) : [],
    );
    if (
      workbenchDeviceId &&
      workbenchDeviceId !== "local" &&
      workbenchDeviceId !== localDeviceId &&
      !activeRemoteDeviceIds.has(workbenchDeviceId)
    ) {
      useWorkbenchStore.getState().setWorkbenchTarget("", "");
    }
    for (const file of openFiles) {
      if (
        file.source === "fs" &&
        file.deviceId &&
        file.deviceId !== "local" &&
        file.deviceId !== localDeviceId &&
        !activeRemoteDeviceIds.has(file.deviceId)
      ) {
        closePreviewFile(previewTargetKey(file));
      }
    }
  }, [closePreviewFile, localDeviceId, openFiles, relayDevices, relayStatus?.enrolled, workbenchDeviceId]);

  const botId =
    activeView === "group" && activeGroup
      ? `group:${activeGroup.id}`
      : activeView === "super"
        ? "home"
        : activeBotId || bots[0]?.id || "home";
  const activeSessionId = activeView === "group" && activeGroup ? null : (sessionIdByBot[botId] ?? null);
  const activeBot = bots.find((b) => b.id === botId);
  const baseCtx = {
    botId,
    sessionId: activeSessionId,
    isRemote:
      activeView === "group" && activeGroup
        ? Boolean(
            activeGroup.workingDir &&
              localDeviceId &&
              activeGroup.workingDir.deviceId !== "local" &&
              activeGroup.workingDir.deviceId !== localDeviceId,
          )
        : Boolean(activeBot?.isRemote),
    activeView,
  };
  const available = getAvailableWorkbenchPanels(baseCtx, isElectron);
  const availableIds = new Set(available.map((p) => p.id));

  const visibleTabs = tabs.filter(
    (tab) => tab.panelId === "new-tab" || availableIds.has(tab.panelId),
  );
  const resolvedActiveTab =
    visibleTabs.find((tab) => tab.id === activeTabId) ?? visibleTabs[0] ?? null;

  const clampDynamicWidth = (raw: number) => {
    const curViewport = typeof window !== "undefined" ? window.innerWidth : viewportWidth;
    const sidebarReserve = sidebarOpen ? 268 : 64;
    const available = Math.max(320, curViewport - sidebarReserve - 400);
    const maxW = Math.min(720, available);
    const minW = Math.min(360, maxW);
    return Math.min(maxW, Math.max(minW, Math.round(raw)));
  };
  const effectiveWidth = clampDynamicWidth(width);

  const startResize = (e: React.MouseEvent) => {
    e.preventDefault();
    dragCleanupRef.current?.();
    const startX = e.clientX;
    const startWidth = effectiveWidth;
    let latestWidth = startWidth;
    let moveRaf: number | null = null;
    let cleaned = false;
    setResizing(true);
    pushOverlay();
    const onMove = (ev: MouseEvent) => {
      latestWidth = clampDynamicWidth(startWidth + (startX - ev.clientX));
      if (moveRaf !== null) return;
      moveRaf = requestAnimationFrame(() => {
        moveRaf = null;
        setWidth(latestWidth, false);
      });
    };
    const cleanup = () => {
      if (cleaned) return;
      cleaned = true;
      if (moveRaf !== null) {
        cancelAnimationFrame(moveRaf);
        moveRaf = null;
      }
      setResizing(false);
      popOverlay();
      setWidth(clampDynamicWidth(latestWidth), true);
      window.removeEventListener("mousemove", onMove);
      window.removeEventListener("mouseup", cleanup);
      window.removeEventListener("blur", cleanup);
      dragCleanupRef.current = null;
    };
    dragCleanupRef.current = cleanup;
    window.addEventListener("mousemove", onMove);
    window.addEventListener("mouseup", cleanup);
    window.addEventListener("blur", cleanup);
  };

  let terminalIndex = 0;
  const terminalTotal = visibleTabs.filter((x) => x.panelId === "terminal").length;
  const dockVisible = open && activeView !== "management";
  const browserViewAllowed =
    dockVisible && resolvedActiveTab?.panelId === "browser" && overlayCount === 0;

  useEffect(() => {
    if (!isElectron) return;
    if (!browserViewAllowed) {
      void browserHide();
    }
  }, [isElectron, browserViewAllowed]);

  useEffect(() => {
    if (!isElectron) return undefined;
    return () => {
      void browserHide();
    };
  }, [isElectron]);

  return (
    <>
      {resizing && <div className="fixed inset-0 z-40 cursor-col-resize" />}
      {dockVisible && (
        <SplitHandle
          active={resizing}
          label="Resize workbench"
          onMouseDown={startResize}
          onDoubleClick={() => setWidth(520, true)}
        />
      )}
      <aside
        aria-hidden={!dockVisible}
        className={`pi-inset-canvas relative flex h-full shrink-0 flex-col overflow-hidden sm:rounded-[14px] ${
          resizing
            ? ""
            : "transition-[width,opacity] duration-200 ease-out motion-reduce:transition-none"
        }`}
        style={{
          width: dockVisible ? effectiveWidth : 0,
          opacity: dockVisible ? 1 : 0,
          borderWidth: dockVisible ? undefined : 0,
          boxShadow: dockVisible ? undefined : "none",
          pointerEvents: dockVisible ? "auto" : "none",
        }}
      >
        <div
          className="relative flex h-full flex-col overflow-hidden"
          style={{ width: effectiveWidth }}
        >
        <div
          className="flex h-[44px] shrink-0 items-center justify-between gap-2 px-2.5"
          style={{
            background: "var(--pi-chrome)",
          }}
        >
          <div className="pi-scroll-fade-x flex min-w-0 flex-1 items-center gap-1 py-1.5 pr-1">
            {visibleTabs.map((tab) => {
              const isNewTab = tab.panelId === "new-tab";
              const panel = isNewTab ? null : getWorkbenchPanel(tab.panelId);
              if (!isNewTab && !panel) return null;
              const Icon = panel?.icon;
              const brandIcon = panel ? TAB_BRAND_ICONS[panel.id] : undefined;
              const active = resolvedActiveTab?.id === tab.id;
              if (tab.panelId === "terminal") terminalIndex += 1;
              const baseLabel = isNewTab ? t("wb.newTabTitle") : t(panel!.labelKey);
              const label =
                tab.title ||
                (tab.panelId === "terminal" && terminalTotal > 1
                  ? `${baseLabel} ${terminalIndex}`
                  : baseLabel);
              const hideCloseBtn = visibleTabs.length === 1 && isNewTab;

              return (
                <div
                  key={tab.id}
                  onMouseDown={(e) => {
                    if (e.button === 1 && !hideCloseBtn) {
                      e.preventDefault();
                      closeTab(tab.id);
                    }
                  }}
                  className="group flex h-[28px] max-w-[172px] shrink-0 items-center gap-1.5 rounded-[9px] px-2 text-[12px] font-medium transition-[background-color,border-color,color,box-shadow] duration-150"
                  style={{
                    background: active ? "var(--pi-canvas)" : "transparent",
                    color: active ? "var(--pi-ink)" : "var(--pi-ink-tertiary)",
                    border: active ? "1px solid var(--pi-canvas-border)" : "1px solid transparent",
                    boxShadow: active ? "0 1px 2px rgba(0, 0, 0, 0.04)" : "none",
                  }}
                >
                  <button
                    type="button"
                    title={label}
                    onClick={() => selectTab(tab.id)}
                    className="flex min-w-0 flex-1 items-center gap-1.5 whitespace-nowrap"
                  >
                    {isNewTab ? (
                      <BrandIcon name="ai/mini_apps" size={13} className="shrink-0 opacity-75" />
                    ) : brandIcon ? (
                      <BrandIcon name={brandIcon} size={13.5} className="shrink-0" />
                    ) : (
                      Icon && <Icon size={13.5} stroke={1.7} />
                    )}
                    <span className="truncate">{label}</span>
                  </button>
                  {!hideCloseBtn && (
                    <button
                      type="button"
                      aria-label={t("common.close")}
                      onClick={(e) => {
                        e.stopPropagation();
                        closeTab(tab.id);
                      }}
                      className={`flex h-4 w-4 shrink-0 items-center justify-center rounded transition-opacity hover:bg-[var(--pi-hover)] ${
                        active ? "opacity-65 hover:opacity-100" : "pi-hover-reveal"
                      }`}
                    >
                      <BrandIcon name="navigation/close" size={11} />
                    </button>
                  )}
                </div>
              );
            })}

            <IconButton
              size="sm"
              label={t("wb.addTab")}
              className="shrink-0"
              onClick={() => addTab("new-tab")}
            >
              <BrandIcon name="action/add" size={14} />
            </IconButton>
          </div>

          <div className="flex shrink-0 items-center gap-0.5">
            <IconButton label={t("wb.collapse")} size="sm" onClick={close}>
              <IconLayoutSidebarRightCollapse size={15.5} stroke={1.65} />
            </IconButton>
          </div>
        </div>

        <div className="relative flex min-h-0 flex-1 flex-col overflow-hidden">
          {visibleTabs.map((tab) => {
            const isActive = resolvedActiveTab?.id === tab.id;
            if (tab.panelId === "new-tab") {
              return (
                <div
                  key={tab.id}
                  className="min-h-0 flex-1 flex-col overflow-hidden"
                  style={{ display: isActive ? "flex" : "none" }}
                >
                  <NewTabLauncher
                    tabId={tab.id}
                    available={available}
                    isElectron={isElectron}
                    onSelectPanel={(panelId) => replaceTab(tab.id, panelId)}
                    onOpenUrl={(url) => replaceTab(tab.id, "browser", { url })}
                  />
                </div>
              );
            }
            const panel = getWorkbenchPanel(tab.panelId);
            if (!panel) return null;
            const ctx = {
              ...baseCtx,
              tabId: tab.id,
              isActiveTab: dockVisible && isActive,
              payload: tab.payload ?? null,
            };
            return (
              <div
                key={tab.id}
                className="min-h-0 flex-1 flex-col overflow-hidden"
                style={{ display: isActive ? "flex" : "none" }}
              >
                <Suspense
                  fallback={
                    <div
                      className="py-8 text-center text-[13px]"
                      style={{ color: "var(--pi-ink-tertiary)" }}
                    >
                      {t("common.loading")}
                    </div>
                  }
                >
                  <panel.Component context={ctx} />
                </Suspense>
              </div>
            );
          })}
        </div>
        </div>
      </aside>
    </>
  );
}

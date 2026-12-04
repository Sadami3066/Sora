import { useEffect, useMemo, useRef, useState } from "react";
import {
  IconLayoutGrid,
  IconLayoutSidebarLeftCollapse,
  IconLayoutSidebarLeftExpand,
  IconLoader2,
  IconPlugConnected,
  IconRefresh,
} from "@tabler/icons-react";
import type { HostBotDto, ProjectGroupDto } from "../../api/types";
import { useI18n } from "../../i18n";
import { windowToggleMaximize } from "../../platform/bridge";
import { formatShortcut } from "../../platform/shortcuts";
import { useBotStore } from "../../stores/botStore";
import { useConnectionStore } from "../../stores/connectionStore";
import { useGroupStore } from "../../stores/groupStore";
import { useSessionStore } from "../../stores/sessionStore";
import { useSettingsStore } from "../../stores/settingsStore";
import { useSuperStore } from "../../stores/superStore";
import {
  ConfirmDialog,
  ContextMenu,
  ContextMenuItem,
  ContextMenuSeparator,
  IconButton,
  SplitHandle,
} from "../../ui";
import type { ManagementSectionId } from "../management/ManagementWorkspace";
import { GroupAvatar } from "../groups/GroupAvatar";
import { BotAvatar, BrandIcon, DevicePlatformIcon, PiBrandMark } from "../shared/BrandAssets";
import type { MainViewId } from "./AppShell";

const SIDEBAR_WIDTH_KEY = "sora:sidebarWidth";
const SIDEBAR_TOOLS_OPEN_KEY = "sora:sidebarToolsOpen";
const DEFAULT_SIDEBAR_WIDTH = 256;
const MIN_SIDEBAR_WIDTH = 210;
const MAX_SIDEBAR_WIDTH = 380;
const COLLAPSED_SIDEBAR_WIDTH = 52;

function readStoredToolsOpen(): boolean {
  if (typeof window === "undefined") return false;
  try {
    return window.localStorage.getItem(SIDEBAR_TOOLS_OPEN_KEY) === "1";
  } catch {
    return false;
  }
}

function saveStoredToolsOpen(open: boolean): void {
  if (typeof window === "undefined") return;
  try {
    window.localStorage.setItem(SIDEBAR_TOOLS_OPEN_KEY, open ? "1" : "0");
  } catch {
    return;
  }
}

function readStoredSidebarWidth(): number {
  if (typeof window === "undefined") return DEFAULT_SIDEBAR_WIDTH;
  try {
    const raw = Number(window.localStorage.getItem(SIDEBAR_WIDTH_KEY));
    if (Number.isFinite(raw) && raw >= MIN_SIDEBAR_WIDTH && raw <= MAX_SIDEBAR_WIDTH) {
      return Math.round(raw);
    }
  } catch {
    return DEFAULT_SIDEBAR_WIDTH;
  }
  return DEFAULT_SIDEBAR_WIDTH;
}

function saveStoredSidebarWidth(width: number): void {
  if (typeof window === "undefined") return;
  try {
    window.localStorage.setItem(SIDEBAR_WIDTH_KEY, String(width));
  } catch {
    return;
  }
}

export function Sidebar({
  open,
  hideHeader = false,
  activeView,
  activeManagementSection,
  onSelectBot,
  onSelectSuper,
  onOpenManagement,
  onToggleCollapse,
  onOpenSearch,
  onOpenCreateBot,
  onOpenBotSettings,
  onSelectGroup,
  onOpenCreateGroup,
  onOpenGroupSettings,
}: {
  open: boolean;
  hideHeader?: boolean;
  activeView: MainViewId;
  activeManagementSection?: ManagementSectionId;
  onSelectBot: (botId: string) => void;
  onSelectSuper: () => void;
  onOpenManagement: (section: ManagementSectionId) => void;
  onToggleCollapse: () => void;
  onOpenSearch: () => void;
  onOpenCreateBot: (target?: { deviceId: string; deviceName: string }) => void;
  onOpenBotSettings: (bot: HostBotDto) => void;
  onSelectGroup: (groupId: string) => void;
  onOpenCreateGroup: () => void;
  onOpenGroupSettings: (group: ProjectGroupDto) => void;
}) {
  const { t } = useI18n();
  const client = useConnectionStore((s) => s.client);
  const desktopEnv = useConnectionStore((s) => s.desktopEnv);
  const dark = useSettingsStore((s) => s.dark);
  const locale = useSettingsStore((s) => s.locale);
  const bots = useBotStore((s) => s.bots);
  const deleteBot = useBotStore((s) => s.deleteBot);
  const activeBotId = useSessionStore((s) => s.activeBotId);
  const busyByBot = useSessionStore((s) => s.busyByBot);
  const unreadByBot = useSessionStore((s) => s.unreadByBot);
  const sessionIdByBot = useSessionStore((s) => s.sessionIdByBot);
  const pendingQuestions = useSessionStore((s) => s.pendingQuestions);
  const resetBotSession = useSessionStore((s) => s.resetBotSession);

  const superState = useSuperStore((s) => s.state);
  const superHost = useSuperStore((s) => s.hostInfo);
  const inbox = useSuperStore((s) => s.inbox);
  const unreadInboxCount = useSuperStore((s) => s.unreadInboxCount);
  const relayDevices = useSettingsStore((s) => s.relayDevices);
  const relayStatus = useSettingsStore((s) => s.relayStatus);
  const groups = useGroupStore((s) => s.groups);
  const selectedGroupId = useGroupStore((s) => s.selectedGroupId);

  const isElectron = Boolean(desktopEnv?.isElectron);
  const isMac = desktopEnv?.platform === "darwin";
  const isFrameless = Boolean(isElectron && !isMac);
  const isMacOverlay = Boolean(isElectron && isMac);

  const [sidebarWidth, setSidebarWidth] = useState<number>(() => readStoredSidebarWidth());
  const [resizing, setResizing] = useState(false);
  const [toolsOpen, setToolsOpen] = useState<boolean>(() => readStoredToolsOpen());
  const [resetTarget, setResetTarget] = useState<HostBotDto | null>(null);
  const [deleteTarget, setDeleteTarget] = useState<HostBotDto | null>(null);
  const [createMenuOpen, setCreateMenuOpen] = useState(false);
  const createMenuRef = useRef<HTMLDivElement | null>(null);
  const dragStartRef = useRef<{ x: number; w: number } | null>(null);

  useEffect(() => {
    if (!createMenuOpen) return undefined;
    const onDocDown = (e: MouseEvent) => {
      if (createMenuRef.current && !createMenuRef.current.contains(e.target as Node)) {
        setCreateMenuOpen(false);
      }
    };
    document.addEventListener("mousedown", onDocDown);
    return () => document.removeEventListener("mousedown", onDocDown);
  }, [createMenuOpen]);

  const deviceById = useMemo(
    () => new Map(relayDevices.map((d) => [d.deviceId, d])),
    [relayDevices],
  );
  const orderedBots = useMemo(() => {
    const visible = bots.filter((b) => !b.groupId);
    const locals = visible.filter((b) => !b.isRemote);
    const remotes = visible
      .filter((b) => b.isRemote)
      .toSorted((a, b) => {
        const onlineDiff = Number(Boolean(b.online)) - Number(Boolean(a.online));
        if (onlineDiff !== 0) return onlineDiff;
        const devCmp = (a.deviceName || a.deviceId || "").localeCompare(b.deviceName || b.deviceId || "");
        if (devCmp !== 0) return devCmp;
        return a.name.localeCompare(b.name);
      });
    return [...locals, ...remotes];
  }, [bots]);
  const enabledTeamCount = useMemo(
    () => bots.filter((b) => b.enabledInSuper !== false).length,
    [bots],
  );

  const questionSessionIds = useMemo(() => {
    const set = new Set<string>();
    for (const q of pendingQuestions) set.add(q.sessionId);
    return set;
  }, [pendingQuestions]);

  const dispatchedBotIds = useMemo(() => {
    const map = new Map<string, string>();
    for (const d of superState?.activeDispatches ?? []) {
      const matched = bots.find(
        (b) =>
          b.id === d.botId ||
          (b.isRemote && b.deviceId === d.deviceId && b.remoteBotId === d.botId),
      );
      if (matched) map.set(matched.id, d.status);
    }
    return map;
  }, [bots, superState?.activeDispatches]);

  useEffect(() => {
    if (!resizing) return;
    const onMove = (e: MouseEvent) => {
      if (!dragStartRef.current) return;
      const next = Math.min(
        MAX_SIDEBAR_WIDTH,
        Math.max(MIN_SIDEBAR_WIDTH, dragStartRef.current.w + (e.clientX - dragStartRef.current.x)),
      );
      setSidebarWidth(next);
    };
    const onUp = (e: MouseEvent) => {
      if (dragStartRef.current) {
        const finalWidth = Math.min(
          MAX_SIDEBAR_WIDTH,
          Math.max(
            MIN_SIDEBAR_WIDTH,
            dragStartRef.current.w + (e.clientX - dragStartRef.current.x),
          ),
        );
        saveStoredSidebarWidth(finalWidth);
      }
      dragStartRef.current = null;
      setResizing(false);
    };
    window.addEventListener("mousemove", onMove);
    window.addEventListener("mouseup", onUp);
    return () => {
      window.removeEventListener("mousemove", onMove);
      window.removeEventListener("mouseup", onUp);
    };
  }, [resizing]);

  const startResize = (e: React.MouseEvent) => {
    if (!open) return;
    e.preventDefault();
    dragStartRef.current = { x: e.clientX, w: sidebarWidth };
    setResizing(true);
  };

  const toggleToolsOpen = () => {
    setToolsOpen((prev) => {
      const next = !prev;
      saveStoredToolsOpen(next);
      return next;
    });
  };

  const activeDispatchCount = (superState?.activeDispatches ?? []).length;
  const superQuestionCount =
    (superState?.pendingQuestion ? 1 : 0) + (superState?.pendingBotQuestions?.length ?? 0);
  const superBusy = Boolean(superState?.busy) || activeDispatchCount > 0;
  const inboxTotal = unreadInboxCount || inbox.filter((i) => i.status === "unread").length;

  const renderBotRow = (bot: HostBotDto) => {
    const selected = activeView === "chat" && bot.id === activeBotId;
    const isRemote = Boolean(bot.isRemote);
    const offline = Boolean(isRemote && !bot.online);
    const online = !offline;
    const sid = sessionIdByBot[bot.id];
    const hasQuestion = Boolean(sid && questionSessionIds.has(sid));
    const dispatchStatus = dispatchedBotIds.get(bot.id);
    const busy = Boolean(busyByBot[bot.id] || bot.busy || dispatchStatus);
    const unread = Boolean(unreadByBot[bot.id]) && !selected;
    const peerDevice = bot.deviceId ? deviceById.get(bot.deviceId) : undefined;
    const deviceLabel = isRemote
      ? bot.deviceName || peerDevice?.name || bot.deviceId || ""
      : bot.deviceName || relayStatus?.deviceName || t("auto.thisDevice");
    const devicePlatform = isRemote ? peerDevice?.platform : desktopEnv?.platform;
    const deviceCaps = bot.capabilities ?? peerDevice?.capabilities;

    return (
      <ContextMenu
        key={bot.id}
        trigger={
          <div className="group relative flex items-center">
            <button
              type="button"
              disabled={offline}
              onClick={() => onSelectBot(bot.id)}
              className={`flex min-h-[44px] min-w-0 flex-1 items-center gap-2.5 rounded-[9px] px-2.5 py-1.5 text-left transition-colors ${
                offline ? "opacity-55" : "hover:bg-[var(--pi-hover)]"
              }`}
              style={{
                background: selected ? "var(--pi-wash)" : "transparent",
                color: selected ? "var(--pi-ink)" : "var(--pi-ink-secondary)",
              }}
            >
              <div className="shrink-0">
                <BotAvatar
                  avatar={bot.avatar}
                  name={bot.name}
                  isHome={bot.isHome}
                  isRemote={bot.isRemote}
                  dark={dark}
                  size={24}
                />
              </div>

              <div className="min-w-0 flex-1 pr-5">
                <div
                  className="truncate text-[13px] leading-[1.3]"
                  style={{
                    color: selected ? "var(--pi-ink)" : "var(--pi-ink-secondary)",
                    fontWeight: selected ? 600 : 480,
                  }}
                >
                  {bot.name}
                </div>
                <div
                  className="mt-0.5 flex items-center gap-1.5 text-[11px] leading-[1.25]"
                  style={{ color: "var(--pi-ink-tertiary)" }}
                >
                  <DevicePlatformIcon
                    platform={devicePlatform}
                    capabilities={deviceCaps}
                    size={11}
                  />
                  <span
                    className="h-1.5 w-1.5 shrink-0 rounded-full"
                    style={{
                      background: online ? "var(--pi-success)" : "var(--pi-ink-tertiary)",
                    }}
                  />
                  <span className="truncate">{deviceLabel}</span>
                </div>
              </div>

              <div className="flex shrink-0 items-center gap-1 pr-5">
                {hasQuestion ? (
                  <span
                    className="h-2 w-2 rounded-full"
                    style={{ background: "var(--pi-warning)" }}
                    title={t("notify.questionBody")}
                  />
                ) : busy ? (
                  <IconLoader2
                    size={13}
                    stroke={2}
                    className="animate-spin"
                    style={{ color: "var(--pi-accent)" }}
                  />
                ) : unread ? (
                  <span
                    className="h-1.5 w-1.5 rounded-full"
                    style={{ background: "var(--pi-accent)" }}
                  />
                ) : null}
              </div>
            </button>

            <button
              type="button"
              aria-label={t("nav.botSettings")}
              title={t("nav.botSettings")}
              onClick={(e) => {
                e.stopPropagation();
                onOpenBotSettings(bot);
              }}
              className="pi-hover-reveal absolute right-1.5 flex h-6 w-6 items-center justify-center rounded-[6px] transition-opacity hover:bg-[var(--pi-hover)]"
              style={{ color: "var(--pi-ink-tertiary)" }}
            >
              <BrandIcon name="system/settings" size={13} />
            </button>
          </div>
        }
      >
        <ContextMenuItem
          icon={<BrandIcon name="system/settings" size={14} />}
          label={t("nav.botSettings")}
          onSelect={() => onOpenBotSettings(bot)}
        />
        <ContextMenuItem
          icon={<IconRefresh size={14} stroke={1.8} />}
          label={t("bot.resetSession")}
          disabled={offline}
          onSelect={() => setResetTarget(bot)}
        />
        {!bot.isHome && !bot.isRemote && (
          <>
            <ContextMenuSeparator />
            <ContextMenuItem
              icon={<BrandIcon name="action/delete" size={14} />}
              label={t("bot.deleteBot")}
              danger
              onSelect={() => setDeleteTarget(bot)}
            />
          </>
        )}
      </ContextMenu>
    );
  };

  const renderCompactRail = () => (
    <div
      className="flex h-full flex-col items-center justify-between py-2.5"
      style={{ width: COLLAPSED_SIDEBAR_WIDTH }}
    >
      <div className="flex flex-col items-center gap-1.5">
        {!hideHeader && (
          <IconButton size="md" label={t("nav.expandSidebar")} onClick={onToggleCollapse}>
            <IconLayoutSidebarLeftExpand size={17} stroke={1.7} />
          </IconButton>
        )}

        <button
          type="button"
          title={t("super.title")}
          onClick={onSelectSuper}
          data-active={activeView === "super"}
          className="pi-sora-entry relative flex h-8 w-8 items-center justify-center rounded-[9px]"
        >
          <PiBrandMark size={19} dark={true} />
          {(superBusy || superQuestionCount > 0) && (
            <span
              className="absolute top-1 right-1 h-1.5 w-1.5 rounded-full"
              style={{
                background: superQuestionCount > 0 ? "var(--pi-warning)" : "#FAFAFC",
              }}
            />
          )}
        </button>

        <IconButton
          size="md"
          label={`${t("nav.search")} (${formatShortcut(["mod", "k"], desktopEnv?.platform)})`}
          onClick={onOpenSearch}
        >
          <BrandIcon name="action/search" size={16} />
        </IconButton>

        <IconButton
          size="md"
          label={t("nav.createBot")}
          onClick={() => onOpenCreateBot()}
        >
          <BrandIcon name="action/add" size={16} />
        </IconButton>

        <div className="my-0.5 h-[0.5px] w-6" style={{ background: "var(--pi-hairline)" }} />

        <div className="flex max-h-[300px] flex-col items-center gap-1.5 overflow-y-auto py-0.5">
          {groups.slice(0, 8).map((group) => {
            const selected = activeView === "group" && group.id === selectedGroupId;
            return (
              <button
                key={group.id}
                type="button"
                title={group.name}
                onClick={() => onSelectGroup(group.id)}
                className="relative flex h-8 w-8 items-center justify-center rounded-[9px] transition-colors hover:bg-[var(--pi-hover)]"
                style={{ background: selected ? "var(--pi-wash)" : "transparent" }}
              >
                <GroupAvatar group={group} bots={bots} dark={dark} size={20} />
              </button>
            );
          })}
          {orderedBots.slice(0, 12).map((bot) => {
            const selected = activeView === "chat" && bot.id === activeBotId;
            const offline = Boolean(bot.isRemote && !bot.online);
            const busy = Boolean(busyByBot[bot.id] || bot.busy || dispatchedBotIds.has(bot.id));
            return (
              <button
                key={bot.id}
                type="button"
                disabled={offline}
                title={bot.name}
                onClick={() => onSelectBot(bot.id)}
                className="relative flex h-8 w-8 items-center justify-center rounded-[9px] transition-colors hover:bg-[var(--pi-hover)]"
                style={{
                  background: selected ? "var(--pi-wash)" : "transparent",
                  opacity: offline ? 0.55 : 1,
                }}
              >
                <BotAvatar
                  avatar={bot.avatar}
                  name={bot.name}
                  isHome={bot.isHome}
                  isRemote={bot.isRemote}
                  dark={dark}
                  size={20}
                />
                {busy && (
                  <span
                    className="absolute top-0.5 right-0.5 h-1.5 w-1.5 rounded-full"
                    style={{ background: "var(--pi-accent)" }}
                  />
                )}
                {bot.isRemote && (
                  <span
                    className="absolute right-0.5 bottom-0.5 h-1.5 w-1.5 rounded-full"
                    style={{
                      background: bot.online ? "var(--pi-success)" : "var(--pi-ink-tertiary)",
                    }}
                  />
                )}
              </button>
            );
          })}
        </div>
      </div>

      <div className="flex flex-col items-center gap-1 pt-2">
        <IconButton
          size="md"
          label={t("nav.settings")}
          active={activeView === "management"}
          onClick={() => onOpenManagement("general")}
        >
          <BrandIcon name="system/settings" size={16} />
        </IconButton>
      </div>
    </div>
  );

  return (
    <>
      {resizing && <div className="fixed inset-0 z-40 cursor-col-resize" />}

      <aside
        className={`relative flex h-full shrink-0 flex-col overflow-hidden select-none ${
          resizing ? "" : "transition-[width] duration-200 ease-out"
        }`}
        style={{
          width: open ? sidebarWidth : COLLAPSED_SIDEBAR_WIDTH,
          background: "var(--pi-chrome)",
        }}
      >
        {!open ? (
          renderCompactRail()
        ) : (
          <div className="flex h-full flex-col" style={{ width: sidebarWidth }}>
            {!hideHeader && (
              <div
                className="pi-drag-region flex h-[44px] shrink-0 items-center justify-between px-3"
                style={{ paddingLeft: isMacOverlay ? 76 : 12 }}
                onDoubleClick={() => {
                  if (isFrameless) void windowToggleMaximize();
                }}
              >
                <div className="pi-no-drag flex items-center gap-2">
                  {!isMacOverlay && <PiBrandMark size={19} dark={dark} />}
                  <span
                    className="text-[13.5px] font-semibold tracking-tight"
                    style={{ color: "var(--pi-ink)" }}
                  >
                    {t("app.name")}
                  </span>
                </div>

                <div className="pi-no-drag flex items-center gap-0.5">
                  <IconButton size="sm" label={t("nav.collapseSidebar")} onClick={onToggleCollapse}>
                    <IconLayoutSidebarLeftCollapse size={16} stroke={1.7} />
                  </IconButton>
                </div>
              </div>
            )}

            <div className="shrink-0 space-y-1 px-2.5 pt-1 pb-2">
              <button
                type="button"
                onClick={onSelectSuper}
                data-active={activeView === "super"}
                className="pi-sora-entry flex min-h-[46px] w-full items-center gap-2.5 rounded-[10px] px-2.5 py-1.5 text-left"
              >
                <span className="flex h-6 w-6 shrink-0 items-center justify-center">
                  <PiBrandMark size={24} dark={true} />
                </span>
                <span className="min-w-0 flex-1">
                  <span
                    className="block truncate text-[13px] leading-[1.3]"
                    style={{
                      color: "#FAFAFC",
                      fontWeight: activeView === "super" ? 650 : 560,
                    }}
                  >
                    {t("super.title")}
                  </span>
                  <span
                    className="block truncate text-[11px] leading-[1.25]"
                    style={{ color: "rgba(250, 250, 252, 0.82)" }}
                  >
                    {t("super.teamSummary", { count: enabledTeamCount })}
                  </span>
                </span>
                {superQuestionCount > 0 ? (
                  <span
                    className="rounded-full px-1.5 py-0.5 text-[10px] font-semibold tabular-nums"
                    style={{
                      background: "rgba(255, 255, 255, 0.22)",
                      color: "#FAFAFC",
                    }}
                  >
                    {superQuestionCount}
                  </span>
                ) : activeDispatchCount > 0 ? (
                  <span
                    className="flex items-center gap-1 text-[11px] tabular-nums"
                    style={{ color: "#FAFAFC" }}
                  >
                    <IconLoader2 size={12} stroke={2} className="animate-spin" />
                    <span>{activeDispatchCount}</span>
                  </span>
                ) : superHost?.status?.mode === "remote_offline" ? (
                  <span
                    className="h-1.5 w-1.5 shrink-0 rounded-full"
                    style={{ background: "var(--pi-danger)" }}
                  />
                ) : superBusy ? (
                  <IconLoader2
                    size={12}
                    stroke={2}
                    className="animate-spin"
                    style={{ color: "#FAFAFC" }}
                  />
                ) : null}
              </button>

              <div className="flex items-center gap-1 pt-0.5">
                <button
                  type="button"
                  onClick={onOpenSearch}
                  className="flex h-[30px] min-w-0 flex-1 items-center gap-2 rounded-[8px] px-2.5 text-[12.5px] transition-colors hover:bg-[var(--pi-hover)]"
                  style={{ color: "var(--pi-ink-tertiary)" }}
                >
                  <BrandIcon name="action/search" size={14} />
                  <span className="truncate">{t("nav.search")}</span>
                  <span className="ml-auto text-[10.5px] opacity-65">
                    {formatShortcut(["mod", "k"], desktopEnv?.platform)}
                  </span>
                </button>
              </div>

              <div className="pt-0.5">
                <button
                  type="button"
                  onClick={toggleToolsOpen}
                  aria-expanded={toolsOpen}
                  className="flex h-[28px] w-full items-center gap-2 rounded-[8px] px-2.5 text-[12px] font-medium transition-colors hover:bg-[var(--pi-hover)]"
                  style={{ color: "var(--pi-ink-tertiary)" }}
                >
                  <IconLayoutGrid size={13.5} stroke={1.65} className="shrink-0" />
                  <span className="min-w-0 flex-1 truncate text-left">
                    {t("nav.toolsGroup")}
                  </span>
                  {inboxTotal > 0 && (
                    <span
                      className="rounded-full px-1.5 py-0.5 text-[10px] font-medium tabular-nums"
                      style={{
                        background: "var(--pi-accent-soft)",
                        color: "var(--pi-accent)",
                      }}
                    >
                      {inboxTotal}
                    </span>
                  )}
                  <BrandIcon
                    name="navigation/chevron_down"
                    size={12}
                    className={`shrink-0 transition-transform duration-200 ${toolsOpen ? "rotate-0" : "-rotate-90"}`}
                  />
                </button>

                <div className="pi-collapse" data-open={toolsOpen} aria-hidden={!toolsOpen}>
                  <div className="pi-collapse-inner">
                    <div className="mt-1 space-y-0.5 pl-2">
                      <button
                        type="button"
                        tabIndex={toolsOpen ? 0 : -1}
                        onClick={() => onOpenManagement("automations")}
                        className="flex h-[29px] w-full items-center gap-2 rounded-[8px] px-2.5 text-[12.5px] font-medium transition-colors hover:bg-[var(--pi-hover)]"
                        style={{
                          background:
                            activeView === "management" && activeManagementSection === "automations"
                              ? "var(--pi-wash)"
                              : "transparent",
                          color:
                            activeView === "management" && activeManagementSection === "automations"
                              ? "var(--pi-ink)"
                              : "var(--pi-ink-secondary)",
                        }}
                      >
                        <BrandIcon name="system/timer" size={14} />
                        <span className="min-w-0 flex-1 truncate text-left">{t("nav.timers")}</span>
                      </button>

                      <button
                        type="button"
                        tabIndex={toolsOpen ? 0 : -1}
                        onClick={() => onOpenManagement("memory")}
                        className="flex h-[29px] w-full items-center gap-2 rounded-[8px] px-2.5 text-[12.5px] font-medium transition-colors hover:bg-[var(--pi-hover)]"
                        style={{
                          background:
                            activeView === "management" && activeManagementSection === "memory"
                              ? "var(--pi-wash)"
                              : "transparent",
                          color:
                            activeView === "management" && activeManagementSection === "memory"
                              ? "var(--pi-ink)"
                              : "var(--pi-ink-secondary)",
                        }}
                      >
                        <BrandIcon name="ai/memory" size={14} />
                        <span className="truncate">{t("settings.navMemory")}</span>
                      </button>

                      <button
                        type="button"
                        tabIndex={toolsOpen ? 0 : -1}
                        onClick={() => onOpenManagement("skills")}
                        className="flex h-[29px] w-full items-center gap-2 rounded-[8px] px-2.5 text-[12.5px] font-medium transition-colors hover:bg-[var(--pi-hover)]"
                        style={{
                          background:
                            activeView === "management" && activeManagementSection === "skills"
                              ? "var(--pi-wash)"
                              : "transparent",
                          color:
                            activeView === "management" && activeManagementSection === "skills"
                              ? "var(--pi-ink)"
                              : "var(--pi-ink-secondary)",
                        }}
                      >
                        <BrandIcon name="ai/skills" size={14} />
                        <span className="truncate">{t("nav.skills")}</span>
                      </button>

                      <button
                        type="button"
                        tabIndex={toolsOpen ? 0 : -1}
                        onClick={() => onOpenManagement("mcp")}
                        className="flex h-[29px] w-full items-center gap-2 rounded-[8px] px-2.5 text-[12.5px] font-medium transition-colors hover:bg-[var(--pi-hover)]"
                        style={{
                          background:
                            activeView === "management" && activeManagementSection === "mcp"
                              ? "var(--pi-wash)"
                              : "transparent",
                          color:
                            activeView === "management" && activeManagementSection === "mcp"
                              ? "var(--pi-ink)"
                              : "var(--pi-ink-secondary)",
                        }}
                      >
                        <IconPlugConnected size={14.5} stroke={1.65} className="shrink-0" />
                        <span className="truncate">{t("nav.mcp")}</span>
                      </button>
                    </div>
                  </div>
                </div>
              </div>
            </div>

            <div className="pi-scroll-shadow min-h-0 flex-1 overflow-y-auto">
              <div className="space-y-1 px-2.5 pt-2 pb-3">
                <div className="flex items-center justify-between px-1.5">
                  <span
                    className="text-[11px] font-semibold tracking-wide"
                    style={{ color: "var(--pi-ink-tertiary)" }}
                  >
                    {t("nav.localBots")}
                  </span>
                  <div ref={createMenuRef} className="relative">
                    <IconButton
                      size="sm"
                      label={t("nav.createBot")}
                      onClick={() => setCreateMenuOpen((v) => !v)}
                    >
                      <BrandIcon name="action/add" size={13.5} />
                    </IconButton>
                    {createMenuOpen && (
                      <div
                        className="absolute top-full right-0 z-30 mt-1 w-36 rounded-[10px] p-1 shadow-lg"
                        style={{
                          background: "var(--pi-surface)",
                          border: "0.5px solid var(--pi-hairline)",
                        }}
                      >
                        <button
                          type="button"
                          onClick={() => {
                            setCreateMenuOpen(false);
                            onOpenCreateBot();
                          }}
                          className="flex w-full items-center gap-2 rounded-[7px] px-2.5 py-1.5 text-left text-[12.5px] transition-colors hover:bg-[var(--pi-hover)]"
                          style={{ color: "var(--pi-ink)" }}
                        >
                          <BrandIcon name="action/add" size={13} />
                          <span>{t("group.createBot")}</span>
                        </button>
                        <button
                          type="button"
                          onClick={() => {
                            setCreateMenuOpen(false);
                            onOpenCreateGroup();
                          }}
                          className="flex w-full items-center gap-2 rounded-[7px] px-2.5 py-1.5 text-left text-[12.5px] transition-colors hover:bg-[var(--pi-hover)]"
                          style={{ color: "var(--pi-ink)" }}
                        >
                          <BrandIcon name="chat/new_chat" size={13} />
                          <span>{t("group.create")}</span>
                        </button>
                      </div>
                    )}
                  </div>
                </div>

                {groups.length > 0 && (
                  <div className="space-y-0.5 pb-1">
                    {groups.map((group) => {
                      const selected =
                        (activeView === "group" || activeView === "group-settings") &&
                        selectedGroupId === group.id;
                      return (
                        <div key={group.id} className="group relative flex items-center">
                          <button
                            type="button"
                            onClick={() => onSelectGroup(group.id)}
                            className="flex min-h-[38px] min-w-0 flex-1 items-center gap-2.5 rounded-[9px] px-2.5 py-1.5 pr-8 text-left transition-colors hover:bg-[var(--pi-hover)]"
                            style={{
                              background: selected ? "var(--pi-wash)" : "transparent",
                            }}
                          >
                            <GroupAvatar group={group} bots={bots} dark={dark} size={22} />
                            <div className="min-w-0 flex-1">
                              <div
                                className="truncate text-[13px] leading-[1.3]"
                                style={{
                                  color: "var(--pi-ink)",
                                  fontWeight: selected ? 600 : 500,
                                }}
                              >
                                {group.name}
                              </div>
                              <div
                                className="truncate text-[10.5px] leading-[1.2]"
                                style={{ color: "var(--pi-ink-tertiary)" }}
                              >
                                {t("group.memberCount", { count: group.memberBotRefs.length })}
                              </div>
                            </div>
                          </button>
                          <button
                            type="button"
                            aria-label={t("group.settings")}
                            title={t("group.settings")}
                            onClick={(e) => {
                              e.stopPropagation();
                              onOpenGroupSettings(group);
                            }}
                            className="pi-hover-reveal absolute right-1.5 flex h-6 w-6 items-center justify-center rounded-[6px] transition-opacity hover:bg-[var(--pi-hover)]"
                            style={{ color: "var(--pi-ink-tertiary)" }}
                          >
                            <BrandIcon name="system/settings" size={13} />
                          </button>
                        </div>
                      );
                    })}
                  </div>
                )}

                <div className="space-y-0.5">{orderedBots.map(renderBotRow)}</div>
              </div>
            </div>

            <div className="flex shrink-0 items-center px-2.5 py-2.5">
              <button
                type="button"
                onClick={() => onOpenManagement("general")}
                className="flex h-8 w-full items-center gap-2 rounded-[8px] px-2.5 text-[12.5px] font-medium transition-colors hover:bg-[var(--pi-hover)]"
                style={{
                  background: activeView === "management" ? "var(--pi-wash)" : "transparent",
                  color: activeView === "management" ? "var(--pi-ink)" : "var(--pi-ink-secondary)",
                }}
              >
                <BrandIcon name="system/settings" size={15} />
                <span className="truncate">{t("nav.settings")}</span>
              </button>
            </div>
          </div>
        )}
      </aside>

      {open && (
        <SplitHandle
          active={resizing}
          label="Resize sidebar"
          onMouseDown={startResize}
          onDoubleClick={() => {
            setSidebarWidth(DEFAULT_SIDEBAR_WIDTH);
            saveStoredSidebarWidth(DEFAULT_SIDEBAR_WIDTH);
          }}
        />
      )}

      <ConfirmDialog
        open={Boolean(resetTarget)}
        onOpenChange={(v) => {
          if (!v) setResetTarget(null);
        }}
        title={t("bot.resetSessionTitle")}
        description={t("bot.resetSessionDesc", { name: resetTarget?.name ?? "" })}
        confirmLabel={t("bot.resetSessionConfirm")}
        cancelLabel={t("common.cancel")}
        onConfirm={() => {
          if (!client || !resetTarget) return;
          const targetId = resetTarget.id;
          setResetTarget(null);
          void resetBotSession(client, targetId, locale);
        }}
      />

      <ConfirmDialog
        open={Boolean(deleteTarget)}
        onOpenChange={(v) => {
          if (!v) setDeleteTarget(null);
        }}
        title={t("bot.deleteBot")}
        description={t("bot.deleteBotDesc")}
        confirmLabel={t("common.delete")}
        cancelLabel={t("common.cancel")}
        danger
        onConfirm={() => {
          if (!client || !deleteTarget) return;
          const targetId = deleteTarget.id;
          setDeleteTarget(null);
          void deleteBot(client, targetId).then(() => {
            useSessionStore.getState().syncBots(useBotStore.getState().bots, locale, client);
          });
        }}
      />
    </>
  );
}

import { IconCheck, IconChevronDown } from "@tabler/icons-react";
import { useCallback, useEffect, useMemo, useState } from "react";
import { formatRelativeTime } from "../../api/mappers";
import type {
  HostBotDto,
  HostSaveTimerRequest,
  HostTimerDto,
  ProjectGroupDto,
} from "../../api/types";
import { useI18n } from "../../i18n";
import { useBotStore } from "../../stores/botStore";
import { useConnectionStore } from "../../stores/connectionStore";
import { useGroupStore } from "../../stores/groupStore";
import { useSettingsStore } from "../../stores/settingsStore";
import { useSuperStore } from "../../stores/superStore";
import {
  Button,
  Card,
  ConfirmDialog,
  Dialog,
  EmptyState,
  IconButton,
  Input,
  Skeleton,
  StatusDot,
  Switch,
  Textarea,
  Select,
} from "../../ui";
import { GroupAvatar } from "../groups/GroupAvatar";
import { botRefForHostBot } from "../groups/mentionUtils";
import { BotAvatar, BrandIcon, PiBrandMark } from "../shared/BrandAssets";
import { formatTimerSchedule, validateTimerDraft, weekdayLabel } from "./timerSchedule";

const SUPER_ROUTER_TARGET = "super:router";
const SORA_TARGET = "sora";
const GROUP_TARGET_PREFIX = "group:";
const LAST_DELIVERY_STORAGE_KEY = "sora:lastTimerDelivery";

function isSuperTarget(targetBotId?: string | null): boolean {
  const clean = (targetBotId ?? "").trim().toLowerCase();
  return clean === SUPER_ROUTER_TARGET || clean === SORA_TARGET || clean === "super";
}

function isGroupTarget(targetBotId?: string | null): boolean {
  return (targetBotId ?? "").trim().toLowerCase().startsWith(GROUP_TARGET_PREFIX);
}

function groupIdFromTarget(targetBotId?: string | null): string {
  const trimmed = (targetBotId ?? "").trim();
  return trimmed.toLowerCase().startsWith(GROUP_TARGET_PREFIX)
    ? trimmed.slice(GROUP_TARGET_PREFIX.length).trim()
    : "";
}

function canonicalBotRef(deviceId: string, botId: string): string {
  return `bot:${deviceId}:${botId}`;
}

interface RememberedDelivery {
  targetValue: string;
  targetMemberBotRefs: string[];
}

function readLastDelivery(): RememberedDelivery | null {
  if (typeof window === "undefined") return null;
  try {
    const raw = window.localStorage.getItem(LAST_DELIVERY_STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<RememberedDelivery>;
    if (!parsed || typeof parsed.targetValue !== "string" || !parsed.targetValue.trim()) {
      return null;
    }
    return {
      targetValue: parsed.targetValue.trim(),
      targetMemberBotRefs: Array.isArray(parsed.targetMemberBotRefs)
        ? parsed.targetMemberBotRefs.filter((x): x is string => typeof x === "string" && x.trim().length > 0)
        : [],
    };
  } catch {
    return null;
  }
}

function writeLastDelivery(delivery: RememberedDelivery): void {
  if (typeof window === "undefined") return;
  try {
    window.localStorage.setItem(LAST_DELIVERY_STORAGE_KEY, JSON.stringify(delivery));
  } catch {
    return;
  }
}

interface TimerTargetOptionItem {
  kind: "sora" | "group" | "bot";
  value: string;
  label: string;
  deviceLabel?: string;
  subtitle?: string;
  disabled?: boolean;
  group?: ProjectGroupDto;
  bot?: HostBotDto;
}

export function AutomationsSettings({
  onOpenBot,
  onOpenGroup,
  onOpenSuperMain,
}: {
  scope?: "pi" | "super";
  onOpenBot?: (botId: string) => void;
  onOpenGroup?: (groupId: string) => void;
  onOpenSuperMain?: () => void;
}) {
  const { t } = useI18n();
  const client = useConnectionStore((s) => s.client);
  const locale = useSettingsStore((s) => s.locale);
  const dark = useSettingsStore((s) => s.dark);
  const relayDevices = useSettingsStore((s) => s.relayDevices);
  const relayStatus = useSettingsStore((s) => s.relayStatus);
  const bots = useBotStore((s) => s.bots);
  const groups = useGroupStore((s) => s.groups);
  const refreshGroups = useGroupStore((s) => s.refreshGroups);
  const refreshSuperState = useSuperStore((s) => s.refreshState);

  const [timers, setTimers] = useState<HostTimerDto[]>([]);
  const [filterScope, setFilterScope] = useState<"all" | "sora" | "groups" | "bots">("all");
  const [query, setQuery] = useState("");
  const [loading, setLoading] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const [editorOpen, setEditorOpen] = useState(false);
  const [editingTimer, setEditingTimer] = useState<HostTimerDto | null>(null);
  const [name, setName] = useState("");
  const [prompt, setPrompt] = useState("");
  const [triggerType, setTriggerType] = useState<"once" | "daily" | "weekly" | "cron">("daily");
  const [date, setDate] = useState(() => new Date().toISOString().slice(0, 10));
  const [time, setTime] = useState("09:00");
  const [days, setDays] = useState<number[]>([1, 2, 3, 4, 5]);
  const [cronExpression, setCronExpression] = useState("0 9 * * 1-5");
  const [targetValue, setTargetValue] = useState("");
  const [targetMemberBotRefs, setTargetMemberBotRefs] = useState<string[]>([]);
  const [targetDropdownOpen, setTargetDropdownOpen] = useState(false);
  const [memberDropdownOpen, setMemberDropdownOpen] = useState(false);
  const [enabledDraft, setEnabledDraft] = useState(true);
  const [formError, setFormError] = useState<string | null>(null);
  const [deleteTarget, setDeleteTarget] = useState<HostTimerDto | null>(null);

  const deviceById = useMemo(
    () => new Map(relayDevices.map((d) => [d.deviceId, d])),
    [relayDevices],
  );
  const localDeviceId = relayStatus?.deviceId?.trim() || "";
  const localDeviceLabel = relayStatus?.deviceName?.trim() || t("auto.thisDevice");

  const botByCanonicalRef = useMemo(() => {
    const map = new Map<string, HostBotDto>();
    for (const b of bots) {
      map.set(botRefForHostBot(b, localDeviceId), b);
      const remoteId = b.remoteBotId ?? b.id;
      if (b.deviceId) {
        map.set(canonicalBotRef(b.deviceId, remoteId), b);
      }
    }
    return map;
  }, [bots, localDeviceId]);

  const resolveBotByRef = useCallback(
    (ref: string): { name: string; deviceLabel: string; bot: HostBotDto | null } => {
      const bot = botByCanonicalRef.get(ref) ?? null;
      if (bot) {
        const dev = bot.deviceId ? deviceById.get(bot.deviceId) : undefined;
        const devLabel = bot.deviceName?.trim() || dev?.name || (bot.isRemote ? "" : localDeviceLabel);
        return { name: bot.name, deviceLabel: devLabel, bot };
      }
      const parts = ref.split(":");
      const devId = parts.length >= 3 ? parts[1] : "";
      const botId = parts.length >= 3 ? parts.slice(2).join(":") : ref;
      const dev = devId ? deviceById.get(devId) : undefined;
      const devLabel = dev?.name || (devId && devId === localDeviceId ? localDeviceLabel : "");
      return { name: botId || ref, deviceLabel: devLabel, bot: null };
    },
    [botByCanonicalRef, deviceById, localDeviceId, localDeviceLabel],
  );

  const findMatchedBot = useCallback(
    (timer: Pick<HostTimerDto, "targetBotId" | "deviceId" | "targetBotRef">) => {
      const targetId = (timer.targetBotId ?? "").trim();
      const targetRef = (timer.targetBotRef ?? "").trim();
      return (
        bots.find((b) => {
          const remoteId = b.remoteBotId ?? b.id;
          if (targetRef && b.deviceId && canonicalBotRef(b.deviceId, remoteId) === targetRef) {
            return true;
          }
          if (timer.deviceId && b.deviceId) {
            return b.deviceId === timer.deviceId && remoteId === targetId;
          }
          return !b.isRemote && b.id === targetId;
        }) ?? null
      );
    },
    [bots],
  );

  const findMatchedGroup = useCallback(
    (targetBotId?: string | null): ProjectGroupDto | null => {
      const gid = groupIdFromTarget(targetBotId);
      if (!gid) return null;
      return groups.find((g) => g.id === gid) ?? null;
    },
    [groups],
  );

  const loadTimers = useCallback(async () => {
    if (!client) return;
    setLoading(true);
    setError(null);
    try {
      const [timerList] = await Promise.all([
        client.listTimers(),
        refreshSuperState(client),
        refreshGroups(client).catch(() => []),
      ]);
      setTimers(timerList);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to load timers");
    } finally {
      setLoading(false);
    }
  }, [client, refreshGroups, refreshSuperState]);

  useEffect(() => {
    void loadTimers();
  }, [loadTimers]);

  const targetOptions = useMemo<TimerTargetOptionItem[]>(() => {
    const editingTarget = editingTimer
      ? isSuperTarget(editingTimer.targetBotId)
        ? SORA_TARGET
        : isGroupTarget(editingTimer.targetBotId)
          ? `${GROUP_TARGET_PREFIX}${groupIdFromTarget(editingTimer.targetBotId)}`
          : editingTimer.targetBotRef ||
            (editingTimer.deviceId
              ? canonicalBotRef(editingTimer.deviceId, editingTimer.targetBotId)
              : editingTimer.targetBotId)
      : null;

    const opts: TimerTargetOptionItem[] = [
      { kind: "sora", value: SORA_TARGET, label: t("auto.targetSuperMain") },
    ];

    for (const group of groups) {
      opts.push({
        kind: "group",
        value: `${GROUP_TARGET_PREFIX}${group.id}`,
        label: group.name,
        subtitle: t("auto.groupMembersCount", { count: group.memberBotRefs.length }),
        group,
      });
    }

    for (const bot of bots) {
      const remoteBotId = bot.remoteBotId ?? bot.id;
      const value = bot.deviceId ? canonicalBotRef(bot.deviceId, remoteBotId) : bot.id;
      const dev = bot.deviceId ? deviceById.get(bot.deviceId) : undefined;
      const devLabel = bot.deviceName?.trim() || dev?.name || localDeviceLabel;
      const isRemote = Boolean(bot.isRemote);
      const isOnline = !isRemote || (bot.online !== false && dev?.online !== false);
      const caps = bot.capabilities ?? dev?.capabilities ?? [];
      const supportsTimers = !isRemote || caps.includes("bot-timers");
      const suffix = !isOnline
        ? t("auto.targetOfflineSuffix")
        : !supportsTimers
          ? t("auto.targetUpgradeSuffix")
          : "";
      const isCurrentEditingTarget = editingTarget === value;
      opts.push({
        kind: "bot",
        value,
        label: bot.name,
        deviceLabel: devLabel,
        subtitle: suffix ? suffix.trim() : undefined,
        disabled: !isCurrentEditingTarget && (!isOnline || !supportsTimers),
        bot,
      });
    }

    if (editingTarget && !opts.some((o) => o.value === editingTarget)) {
      if (isGroupTarget(editingTarget)) {
        const gid = groupIdFromTarget(editingTarget);
        opts.push({
          kind: "group",
          value: editingTarget,
          label: gid || editingTarget,
        });
      } else {
        const matched = editingTimer ? findMatchedBot(editingTimer) : null;
        const fallbackName = matched?.name ?? editingTimer?.targetBotId ?? editingTarget;
        const fallbackDev = editingTimer?.deviceName?.trim();
        opts.push({
          kind: "bot",
          value: editingTarget,
          label: fallbackName,
          deviceLabel: fallbackDev || undefined,
          bot: matched ?? undefined,
        });
      }
    }
    return opts;
  }, [bots, deviceById, editingTimer, findMatchedBot, groups, localDeviceLabel, t]);

  const selectedTargetOption = useMemo(
    () => targetOptions.find((o) => o.value === targetValue) ?? targetOptions[0] ?? null,
    [targetOptions, targetValue],
  );

  const selectedGroup = useMemo(
    () => (isGroupTarget(targetValue) ? findMatchedGroup(targetValue) : null),
    [findMatchedGroup, targetValue],
  );

  const resolveTimerTargetLabel = useCallback(
    (timer: HostTimerDto): string | null => {
      if (!timer.targetBotId) return null;
      if (isSuperTarget(timer.targetBotId)) {
        return timer.deviceName
          ? `${t("auto.targetSuperMain")} · ${timer.deviceName}`
          : t("auto.targetSuperMain");
      }
      if (isGroupTarget(timer.targetBotId)) {
        const grp = findMatchedGroup(timer.targetBotId);
        return grp?.name ?? groupIdFromTarget(timer.targetBotId);
      }
      const matched = findMatchedBot(timer);
      const botLabel = matched?.name ?? timer.targetBotId;
      const deviceLabel = timer.deviceName?.trim() || matched?.deviceName?.trim();
      return deviceLabel ? `${botLabel} · ${deviceLabel}` : botLabel;
    },
    [findMatchedBot, findMatchedGroup, t],
  );

  const formatTimerError = (code: string): string => {
    const upper = code.trim().toUpperCase();
    if (upper === "SESSION_MISSING") return t("auto.errorSessionMissing");
    if (upper === "OPEN_FAILED") return t("auto.errorOpenFailed");
    if (upper === "DELIVERY_FAILED") return t("auto.errorDeliveryFailed");
    return code;
  };

  const openEditor = (existing?: HostTimerDto) => {
    setEditingTimer(existing ?? null);
    setName(existing?.name ?? "");
    setPrompt(existing?.prompt ?? "");
    setTriggerType(existing?.triggerType ?? "daily");
    setDate(existing?.date || new Date().toISOString().slice(0, 10));
    setTime(existing?.time || "09:00");
    setDays(existing?.days.length ? existing.days : [1, 2, 3, 4, 5]);
    setCronExpression(existing?.cronExpression || "0 9 * * 1-5");
    setEnabledDraft(existing ? existing.enabled : true);
    setTargetDropdownOpen(false);
    setMemberDropdownOpen(false);
    if (existing?.targetBotId) {
      if (isSuperTarget(existing.targetBotId)) {
        setTargetValue(SORA_TARGET);
        setTargetMemberBotRefs([]);
      } else if (isGroupTarget(existing.targetBotId)) {
        setTargetValue(`${GROUP_TARGET_PREFIX}${groupIdFromTarget(existing.targetBotId)}`);
        setTargetMemberBotRefs(existing.targetMemberBotRefs ?? []);
      } else if (existing.targetBotRef) {
        setTargetValue(existing.targetBotRef);
        setTargetMemberBotRefs([]);
      } else if (existing.deviceId) {
        setTargetValue(canonicalBotRef(existing.deviceId, existing.targetBotId));
        setTargetMemberBotRefs([]);
      } else {
        setTargetValue(existing.targetBotId);
        setTargetMemberBotRefs([]);
      }
    } else {
      const remembered = readLastDelivery();
      const matchedOption = remembered
        ? targetOptions.find((opt) => opt.value === remembered.targetValue && !opt.disabled)
        : null;
      if (matchedOption) {
        setTargetValue(matchedOption.value);
        if (matchedOption.kind === "group" && matchedOption.group) {
          const validMembers = new Set(matchedOption.group.memberBotRefs);
          setTargetMemberBotRefs(
            remembered!.targetMemberBotRefs.filter((ref) => validMembers.has(ref)),
          );
        } else {
          setTargetMemberBotRefs([]);
        }
      } else {
        setTargetValue(targetOptions[0]?.value ?? SORA_TARGET);
        setTargetMemberBotRefs([]);
      }
    }
    setFormError(null);
    setEditorOpen(true);
  };

  const handleSaveTimer = async () => {
    if (!client) return;
    const trimmedPrompt = prompt.trim();
    const trimmedName =
      name.trim() ||
      (trimmedPrompt ? trimmedPrompt.replace(/\s+/g, " ").slice(0, 28) : "");

    const resolvedTarget = targetValue.trim() || targetOptions[0]?.value || SORA_TARGET;
    const groupTarget = isGroupTarget(resolvedTarget);
    const uniqueSelectedMembers = Array.from(new Set(targetMemberBotRefs));
    const validSelectedMembers = selectedGroup
      ? uniqueSelectedMembers.filter((ref) => selectedGroup.memberBotRefs.includes(ref))
      : uniqueSelectedMembers;
    const normalizedMemberRefs =
      !groupTarget
        ? editingTimer
          ? []
          : undefined
        : selectedGroup &&
            selectedGroup.memberBotRefs.length > 0 &&
            validSelectedMembers.length >= selectedGroup.memberBotRefs.length
          ? []
          : validSelectedMembers;

    const payload: HostSaveTimerRequest = {
      name: trimmedName,
      prompt: trimmedPrompt,
      triggerType,
      date: triggerType === "once" ? date.trim() : undefined,
      time: triggerType !== "cron" ? time.trim() : undefined,
      days: triggerType === "weekly" ? days : undefined,
      cronExpression: triggerType === "cron" ? cronExpression.trim() : undefined,
      enabled: enabledDraft,
      targetBotId: resolvedTarget,
      targetMemberBotRefs: normalizedMemberRefs,
    };

    const issue = validateTimerDraft(payload);
    if (issue) {
      setFormError(t("auto.invalidSchedule"));
      return;
    }
    if (triggerType === "once" && enabledDraft) {
      const scheduled = new Date(`${date.trim()}T${time.trim()}`);
      if (!Number.isNaN(scheduled.getTime()) && scheduled.getTime() <= Date.now()) {
        setFormError(t("auto.pastTimeError"));
        return;
      }
    }

    setBusy(true);
    setFormError(null);
    try {
      if (editingTimer) {
        await client.updateTimer(editingTimer.id, payload, editingTimer.deviceId);
      } else {
        await client.createTimer(payload);
      }
      writeLastDelivery({
        targetValue: resolvedTarget,
        targetMemberBotRefs: normalizedMemberRefs ?? [],
      });
      setEditorOpen(false);
      await loadTimers();
    } catch (err) {
      setFormError(err instanceof Error ? err.message : "Failed to save timer");
    } finally {
      setBusy(false);
    }
  };

  const handleOpenTimerTarget = (timer: HostTimerDto) => {
    if (!timer.targetBotId) return;
    if (isSuperTarget(timer.targetBotId)) {
      onOpenSuperMain?.();
      return;
    }
    if (isGroupTarget(timer.targetBotId)) {
      const gid = groupIdFromTarget(timer.targetBotId);
      if (gid && groups.some((g) => g.id === gid)) onOpenGroup?.(gid);
      return;
    }
    const matched = findMatchedBot(timer);
    const targetId = matched?.id ?? (bots.some((b) => b.id === timer.targetBotId) ? timer.targetBotId : null);
    if (targetId) onOpenBot?.(targetId);
  };

  const filteredTimers = useMemo(() => {
    const q = query.trim().toLowerCase();
    return timers.filter((timer) => {
      if (filterScope === "sora" && !isSuperTarget(timer.targetBotId)) return false;
      if (filterScope === "groups" && !isGroupTarget(timer.targetBotId)) return false;
      if (
        filterScope === "bots" &&
        (isSuperTarget(timer.targetBotId) || isGroupTarget(timer.targetBotId))
      ) {
        return false;
      }
      if (!q) return true;
      const targetLabel = (resolveTimerTargetLabel(timer) ?? "").toLowerCase();
      return (
        timer.name.toLowerCase().includes(q) ||
        timer.prompt.toLowerCase().includes(q) ||
        targetLabel.includes(q)
      );
    });
  }, [filterScope, query, resolveTimerTargetLabel, timers]);

  const activeTimers = useMemo(
    () =>
      filteredTimers
        .filter((x) => x.enabled)
        .toSorted((a, b) => (a.nextRunAt ?? Number.MAX_SAFE_INTEGER) - (b.nextRunAt ?? Number.MAX_SAFE_INTEGER)),
    [filteredTimers],
  );

  const inactiveTimers = useMemo(
    () => filteredTimers.filter((x) => !x.enabled),
    [filteredTimers],
  );

  const renderTargetAvatar = (opt: TimerTargetOptionItem, size = 22) => {
    if (opt.kind === "sora") {
      return <PiBrandMark size={size} dark={dark} />;
    }
    if (opt.kind === "group") {
      return (
        <GroupAvatar
          group={opt.group ?? { name: opt.label, memberBotRefs: [] }}
          bots={bots}
          dark={dark}
          size={size}
        />
      );
    }
    return (
      <BotAvatar
        avatar={opt.bot?.avatar ?? null}
        name={opt.label}
        isHome={opt.bot?.isHome}
        isRemote={opt.bot?.isRemote}
        dark={dark}
        size={size}
      />
    );
  };

  const renderTimerCard = (timer: HostTimerDto) => {
    const isSora = isSuperTarget(timer.targetBotId);
    const isGroup = isGroupTarget(timer.targetBotId);
    const matchedGroup = isGroup ? findMatchedGroup(timer.targetBotId) : null;
    const matchedBot = !isSora && !isGroup ? findMatchedBot(timer) : null;

    const targetDisplayName = isSora
      ? t("auto.targetSuperMain")
      : isGroup
        ? matchedGroup?.name ?? groupIdFromTarget(timer.targetBotId)
        : matchedBot?.name ?? timer.targetBotId;
    const targetDeviceName = isSora
      ? timer.deviceName?.trim()
      : !isGroup
        ? timer.deviceName?.trim() || matchedBot?.deviceName?.trim()
        : undefined;

    const memberRefs = timer.targetMemberBotRefs ?? [];
    const groupMemberNames =
      isGroup && memberRefs.length > 0
        ? memberRefs.map((ref) => resolveBotByRef(ref).name)
        : [];
    const groupRecipientSummary = isGroup
      ? memberRefs.length === 0 ||
        (matchedGroup && memberRefs.length >= matchedGroup.memberBotRefs.length)
        ? t("auto.groupBroadcastTag")
        : t("auto.groupMembersSelected", {
            count: memberRefs.length,
            total: matchedGroup?.memberBotRefs.length ?? memberRefs.length,
            names: groupMemberNames.slice(0, 3).join(", ") + (groupMemberNames.length > 3 ? "…" : ""),
          })
      : null;

    return (
      <Card key={`${timer.deviceId ?? "local"}:${timer.id}`} className={`space-y-2.5 p-4 transition-opacity ${timer.enabled ? "" : "opacity-65"}`}>
        <div className="flex items-start justify-between gap-3">
          <div className="min-w-0 flex-1 space-y-1.5">
            <div className="flex flex-wrap items-center gap-2">
              <StatusDot tone={timer.lastError ? "danger" : timer.enabled ? "success" : "neutral"} />
              <span className="text-[13.5px] font-semibold" style={{ color: "var(--pi-ink)" }}>
                {timer.name}
              </span>
              <span className="text-[11.5px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                {formatTimerSchedule(timer, locale)}
              </span>
              {timer.lastError && (
                <span className="text-[11.5px]" style={{ color: "var(--pi-danger)" }}>
                  {formatTimerError(timer.lastError)}
                </span>
              )}
            </div>

            {timer.targetBotId && (
              <div className="flex flex-wrap items-center gap-1.5">
                <button
                  type="button"
                  onClick={() => handleOpenTimerTarget(timer)}
                  className="inline-flex max-w-full items-center gap-1.5 rounded-full py-0.5 pr-2.5 pl-0.5 text-[12px] transition-colors hover:bg-[var(--pi-hover)]"
                  style={{
                    background: "var(--pi-chrome)",
                    color: "var(--pi-ink-secondary)",
                  }}
                >
                  {isSora ? (
                    <PiBrandMark size={20} dark={dark} />
                  ) : isGroup ? (
                    <GroupAvatar
                      group={matchedGroup ?? { name: targetDisplayName, memberBotRefs: [] }}
                      bots={bots}
                      dark={dark}
                      size={20}
                    />
                  ) : (
                    <BotAvatar
                      avatar={matchedBot?.avatar ?? null}
                      name={targetDisplayName}
                      isHome={matchedBot?.isHome}
                      isRemote={matchedBot?.isRemote}
                      dark={dark}
                      size={20}
                    />
                  )}
                  <span className="truncate font-medium" style={{ color: "var(--pi-ink)" }}>
                    {targetDisplayName}
                  </span>
                  {targetDeviceName && (
                    <span
                      className="truncate text-[10.5px] opacity-75"
                      style={{ color: "var(--pi-ink-tertiary)" }}
                    >
                      {targetDeviceName}
                    </span>
                  )}
                  {groupRecipientSummary && (
                    <span
                      className="truncate rounded-full px-1.5 py-0.5 text-[10.5px]"
                      style={{
                        background: "var(--pi-surface)",
                        color: "var(--pi-ink-tertiary)",
                      }}
                    >
                      {groupRecipientSummary}
                    </span>
                  )}
                </button>
              </div>
            )}

            <p className="line-clamp-2 text-[12.5px]" style={{ color: "var(--pi-ink-secondary)" }}>
              {timer.prompt}
            </p>
            <div className="flex flex-wrap gap-3 text-[11.5px]" style={{ color: "var(--pi-ink-tertiary)" }}>
              {timer.nextRunAt && (
                <span>
                  {t("auto.nextRun", {
                    time: formatRelativeTime(timer.nextRunAt, locale),
                  })}
                </span>
              )}
              {timer.lastDeliveredAt && (
                <span>
                  {t("auto.lastRun", {
                    time: formatRelativeTime(timer.lastDeliveredAt, locale),
                  })}
                </span>
              )}
            </div>
          </div>

          <Switch
            checked={timer.enabled}
            disabled={busy}
            onCheckedChange={(checked) => {
              if (!client) return;
              setBusy(true);
              void client
                .toggleTimer(timer.id, checked, timer.deviceId)
                .then(() => loadTimers())
                .catch((err) => setError(err instanceof Error ? err.message : "Failed"))
                .finally(() => setBusy(false));
            }}
          />
        </div>

        <div className="flex flex-wrap items-center justify-end gap-1.5 pt-1">
          {timer.targetBotId && (
            <Button variant="ghost" size="sm" onClick={() => handleOpenTimerTarget(timer)}>
              <BrandIcon name="navigation/external_link" size={13.5} />
              <span>{t("auto.openSession")}</span>
            </Button>
          )}
          <Button
            variant="ghost"
            size="sm"
            disabled={busy}
            onClick={() => {
              if (!client) return;
              setBusy(true);
              void client
                .runTimerNow(timer.id, timer.deviceId)
                .then(() => loadTimers())
                .catch((err) => setError(err instanceof Error ? err.message : "Failed"))
                .finally(() => setBusy(false));
            }}
          >
            <BrandIcon name="action/play" size={13.5} />
            <span>{t("auto.runNow")}</span>
          </Button>
          <Button variant="ghost" size="sm" onClick={() => openEditor(timer)}>
            {t("common.edit")}
          </Button>
          <IconButton
            size="sm"
            label={t("common.delete")}
            onClick={() => setDeleteTarget(timer)}
          >
            <BrandIcon name="action/delete" size={14} />
          </IconButton>
        </div>
      </Card>
    );
  };

  return (
    <div className="space-y-4">
      {error && (
        <div
          className="flex items-center justify-between gap-2 rounded-[10px] px-3 py-2 text-[12.5px]"
          style={{
            background: "var(--pi-paper)",
            border: "1px solid var(--pi-border-subtle)",
            color: "var(--pi-danger)",
          }}
        >
          <span className="truncate">{error}</span>
          <Button variant="ghost" size="sm" onClick={() => void loadTimers()}>
            {t("conn.retry")}
          </Button>
        </div>
      )}

      <div className="flex flex-wrap items-center justify-between gap-2.5">
        <div
          className="inline-flex rounded-[8px] p-0.5"
          style={{
            background: "var(--pi-chrome)",
          }}
        >
          {(["all", "sora", "groups", "bots"] as const).map((item) => {
            const active = filterScope === item;
            const label =
              item === "all"
                ? t("auto.filterAll")
                : item === "sora"
                  ? t("auto.filterSora")
                  : item === "groups"
                    ? t("auto.filterGroups")
                    : t("auto.filterBots");
            return (
              <button
                key={item}
                type="button"
                onClick={() => setFilterScope(item)}
                className="rounded-[6px] px-2.5 py-1 text-[12px] font-medium transition-all"
                style={{
                  background: active ? "var(--pi-surface)" : "transparent",
                  color: active ? "var(--pi-ink)" : "var(--pi-ink-tertiary)",
                  boxShadow: active ? "var(--pi-pill-shadow)" : undefined,
                }}
              >
                {label}
              </button>
            );
          })}
        </div>
        <div className="relative min-w-[200px] flex-1">
          <BrandIcon
            name="action/search"
            size={14}
            className="pointer-events-none absolute top-1/2 left-3 -translate-y-1/2"
            style={{ color: "var(--pi-ink-tertiary)" }}
          />
          <Input
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder={t("auto.searchPlaceholder")}
            className="h-8.5 pl-8.5 text-[12.5px]"
          />
        </div>
        <Button variant="secondary" size="sm" onClick={() => openEditor()}>
          <BrandIcon name="action/add" size={14} />
          <span>{t("auto.newTimer")}</span>
        </Button>
      </div>

      {loading && timers.length === 0 ? (
        <div className="space-y-2.5" aria-busy="true">
          <Card className="space-y-2.5 p-4">
            <Skeleton className="h-4 w-44" />
            <Skeleton className="h-3 w-4/5" />
            <Skeleton className="h-3 w-32" />
          </Card>
          <Card className="space-y-2.5 p-4">
            <Skeleton className="h-4 w-36" />
            <Skeleton className="h-3 w-2/3" />
          </Card>
        </div>
      ) : timers.length === 0 ? (
        <EmptyState
          icon={<BrandIcon name="system/timer" size={20} />}
          title={t("auto.emptyTimers")}
          description={t("auto.superEmptyDesc")}
          action={
            <Button variant="secondary" size="sm" onClick={() => openEditor()}>
              <BrandIcon name="action/add" size={14} />
              <span>{t("auto.newTimer")}</span>
            </Button>
          }
        />
      ) : filteredTimers.length === 0 ? (
        <EmptyState
          icon={<BrandIcon name="action/search" size={18} />}
          title={t("auto.searchEmpty")}
        />
      ) : (
        <div className="space-y-5">
          {activeTimers.length > 0 && (
            <div className="space-y-2.5">
              <div className="px-0.5 text-[11.5px] font-semibold" style={{ color: "var(--pi-ink-tertiary)" }}>
                {t("auto.groupActive")} ({activeTimers.length})
              </div>
              {activeTimers.map(renderTimerCard)}
            </div>
          )}
          {inactiveTimers.length > 0 && (
            <div className="space-y-2.5">
              <div className="px-0.5 text-[11.5px] font-semibold" style={{ color: "var(--pi-ink-tertiary)" }}>
                {t("auto.groupInactive")} ({inactiveTimers.length})
              </div>
              {inactiveTimers.map(renderTimerCard)}
            </div>
          )}
        </div>
      )}

      <Dialog
        open={editorOpen}
        onOpenChange={setEditorOpen}
        title={editingTimer ? t("auto.editTimer") : t("auto.newTimer")}
      >
        <div className="space-y-3">
          <div className="space-y-1">
            <label className="block text-[12px] font-medium" style={{ color: "var(--pi-ink-secondary)" }}>
              {t("auto.timerName")}
            </label>
            <Input value={name} onChange={(e) => setName(e.target.value)} />
          </div>

          <div className="space-y-1">
            <label className="block text-[12px] font-medium" style={{ color: "var(--pi-ink-secondary)" }}>
              {t("auto.timerPrompt")}
            </label>
            <Textarea rows={3} value={prompt} onChange={(e) => setPrompt(e.target.value)} />
          </div>

          {targetOptions.length > 0 && selectedTargetOption && (
            <div className="space-y-1">
              <label className="block text-[12px] font-medium" style={{ color: "var(--pi-ink-secondary)" }}>
                {t("auto.targetSession")}
              </label>
              <div className="relative">
                <button
                  type="button"
                  onClick={() => {
                    setTargetDropdownOpen((v) => !v);
                    setMemberDropdownOpen(false);
                  }}
                  className="pi-input flex h-9 w-full items-center justify-between gap-2 px-3 text-left text-[13.5px]"
                >
                  <span className="flex min-w-0 items-center gap-2">
                    {renderTargetAvatar(selectedTargetOption, 20)}
                    <span className="truncate font-medium" style={{ color: "var(--pi-ink)" }}>
                      {selectedTargetOption.label}
                    </span>
                    {selectedTargetOption.deviceLabel && (
                      <span
                        className="truncate text-[11px] opacity-75"
                        style={{ color: "var(--pi-ink-tertiary)" }}
                      >
                        {selectedTargetOption.deviceLabel}
                      </span>
                    )}
                    {selectedTargetOption.kind === "group" && selectedTargetOption.subtitle && (
                      <span className="shrink-0 text-[11px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                        {selectedTargetOption.subtitle}
                      </span>
                    )}
                  </span>
                  <IconChevronDown
                    size={15}
                    className={`shrink-0 transition-transform ${targetDropdownOpen ? "rotate-180" : ""}`}
                    style={{ color: "var(--pi-ink-tertiary)" }}
                  />
                </button>

                {targetDropdownOpen && (
                  <div
                    className="pi-popover mt-1.5 max-h-[240px] w-full space-y-2 overflow-y-auto p-1.5"
                    style={{ background: "var(--pi-surface)" }}
                  >
                    {(
                      [
                        { kind: "sora", title: t("auto.targetSectionSora") },
                        { kind: "group", title: t("auto.targetSectionGroups") },
                        { kind: "bot", title: t("auto.targetSectionBots") },
                      ] as const
                    ).map((sec) => {
                      const items = targetOptions.filter((o) => o.kind === sec.kind);
                      if (items.length === 0) return null;
                      return (
                        <div key={sec.kind} className="space-y-0.5">
                          <div
                            className="px-2 py-0.5 text-[10.5px] font-semibold tracking-wide uppercase"
                            style={{ color: "var(--pi-ink-tertiary)" }}
                          >
                            {sec.title}
                          </div>
                          {items.map((opt) => {
                            const active = opt.value === selectedTargetOption.value;
                            return (
                              <button
                                key={opt.value}
                                type="button"
                                disabled={opt.disabled}
                                onClick={() => {
                                  if (opt.value !== targetValue) {
                                    setTargetValue(opt.value);
                                    setTargetMemberBotRefs([]);
                                  }
                                  setTargetDropdownOpen(false);
                                }}
                                className="flex w-full items-center justify-between gap-2 rounded-[7px] px-2 py-1.5 text-left transition-colors hover:bg-[var(--pi-hover)] disabled:cursor-not-allowed disabled:opacity-45"
                                style={{
                                  background: active ? "var(--pi-accent-soft)" : undefined,
                                }}
                              >
                                <span className="flex min-w-0 items-center gap-2">
                                  {renderTargetAvatar(opt, 22)}
                                  <span
                                    className="truncate text-[13px] font-medium"
                                    style={{ color: active ? "var(--pi-accent)" : "var(--pi-ink)" }}
                                  >
                                    {opt.label}
                                  </span>
                                  {opt.deviceLabel && (
                                    <span
                                      className="truncate text-[11px] opacity-75"
                                      style={{ color: "var(--pi-ink-tertiary)" }}
                                    >
                                      {opt.deviceLabel}
                                    </span>
                                  )}
                                  {opt.subtitle && (
                                    <span className="shrink-0 text-[11px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                                      {opt.subtitle}
                                    </span>
                                  )}
                                </span>
                                {active && <IconCheck size={14} style={{ color: "var(--pi-accent)" }} />}
                              </button>
                            );
                          })}
                        </div>
                      );
                    })}
                  </div>
                )}
              </div>
            </div>
          )}

          {selectedGroup && selectedGroup.memberBotRefs.length > 0 && (
            <div className="space-y-1">
              <label className="block text-[12px] font-medium" style={{ color: "var(--pi-ink-secondary)" }}>
                {t("auto.groupMembersLabel")}
              </label>
              <div className="relative">
                {(() => {
                  const selectedRefs = targetMemberBotRefs.filter((r) =>
                    selectedGroup.memberBotRefs.includes(r),
                  );
                  const isBroadcast =
                    selectedRefs.length === 0 ||
                    selectedRefs.length >= selectedGroup.memberBotRefs.length;
                  const selectedNames = selectedRefs.map((r) => resolveBotByRef(r).name);
                  const summaryText = isBroadcast
                    ? t("auto.groupMembersAll")
                    : t("auto.groupMembersSelected", {
                        count: selectedRefs.length,
                        total: selectedGroup.memberBotRefs.length,
                        names:
                          selectedNames.slice(0, 2).join(", ") +
                          (selectedNames.length > 2 ? "…" : ""),
                      });
                  return (
                    <>
                      <button
                        type="button"
                        onClick={() => {
                          setMemberDropdownOpen((v) => !v);
                          setTargetDropdownOpen(false);
                        }}
                        className="pi-input flex h-9 w-full items-center justify-between gap-2 px-3 text-left text-[13px]"
                      >
                        <span className="truncate" style={{ color: "var(--pi-ink)" }}>
                          {summaryText}
                        </span>
                        <IconChevronDown
                          size={15}
                          className={`shrink-0 transition-transform ${memberDropdownOpen ? "rotate-180" : ""}`}
                          style={{ color: "var(--pi-ink-tertiary)" }}
                        />
                      </button>

                      {memberDropdownOpen && (
                        <div
                          className="pi-popover mt-1.5 max-h-[210px] w-full space-y-1 overflow-y-auto p-1.5"
                          style={{ background: "var(--pi-surface)" }}
                        >
                          <button
                            type="button"
                            onClick={() => setTargetMemberBotRefs([])}
                            className="flex w-full items-center justify-between gap-2 rounded-[7px] px-2 py-1.5 text-left text-[12.5px] transition-colors hover:bg-[var(--pi-hover)]"
                            style={{
                              background: isBroadcast ? "var(--pi-accent-soft)" : undefined,
                            }}
                          >
                            <span className="flex items-center gap-2">
                              <span
                                className="flex h-4 w-4 items-center justify-center rounded-[4px]"
                                style={{
                                  background: isBroadcast ? "var(--pi-accent)" : "var(--pi-chrome)",
                                  color: isBroadcast ? "var(--pi-on-accent)" : "transparent",
                                  border: isBroadcast ? "none" : "1px solid var(--pi-hairline)",
                                }}
                              >
                                <IconCheck size={11} stroke={2.5} />
                              </span>
                              <span
                                className="font-medium"
                                style={{ color: isBroadcast ? "var(--pi-accent)" : "var(--pi-ink)" }}
                              >
                                {t("auto.groupMembersAll")}
                              </span>
                            </span>
                          </button>

                          <div className="my-1 h-px w-full" style={{ background: "var(--pi-hairline)" }} />

                          {selectedGroup.memberBotRefs.map((ref) => {
                            const info = resolveBotByRef(ref);
                            const checked = !isBroadcast && selectedRefs.includes(ref);
                            return (
                              <button
                                key={ref}
                                type="button"
                                onClick={() => {
                                  const next = isBroadcast
                                    ? [ref]
                                    : selectedRefs.includes(ref)
                                      ? selectedRefs.filter((r) => r !== ref)
                                      : [...selectedRefs, ref];
                                  if (next.length >= selectedGroup.memberBotRefs.length) {
                                    setTargetMemberBotRefs([]);
                                  } else {
                                    setTargetMemberBotRefs(next);
                                  }
                                }}
                                className="flex w-full items-center justify-between gap-2 rounded-[7px] px-2 py-1.5 text-left transition-colors hover:bg-[var(--pi-hover)]"
                              >
                                <span className="flex min-w-0 items-center gap-2">
                                  <span
                                    className="flex h-4 w-4 shrink-0 items-center justify-center rounded-[4px]"
                                    style={{
                                      background: checked ? "var(--pi-accent)" : "var(--pi-chrome)",
                                      color: checked ? "var(--pi-on-accent)" : "transparent",
                                      border: checked ? "none" : "1px solid var(--pi-hairline)",
                                    }}
                                  >
                                    <IconCheck size={11} stroke={2.5} />
                                  </span>
                                  <BotAvatar
                                    avatar={info.bot?.avatar ?? null}
                                    name={info.name}
                                    isHome={info.bot?.isHome}
                                    isRemote={info.bot?.isRemote}
                                    dark={dark}
                                    size={20}
                                  />
                                  <span className="truncate text-[13px]" style={{ color: "var(--pi-ink)" }}>
                                    {info.name}
                                  </span>
                                  {info.deviceLabel && (
                                    <span
                                      className="truncate text-[11px] opacity-75"
                                      style={{ color: "var(--pi-ink-tertiary)" }}
                                    >
                                      {info.deviceLabel}
                                    </span>
                                  )}
                                </span>
                              </button>
                            );
                          })}
                        </div>
                      )}
                    </>
                  );
                })()}
              </div>
            </div>
          )}

          <div className="space-y-1">
            <label className="block text-[12px] font-medium" style={{ color: "var(--pi-ink-secondary)" }}>
              {t("auto.triggerType")}
            </label>
            <Select
              value={triggerType}
              onValueChange={(v) =>
                setTriggerType(v as "once" | "daily" | "weekly" | "cron")
              }
              options={[
                { value: "daily", label: t("auto.typeDaily") },
                { value: "weekly", label: t("auto.typeWeekly") },
                { value: "once", label: t("auto.typeOnce") },
                { value: "cron", label: t("auto.typeCron") },
              ]}
              className="w-full"
            />
          </div>

          {triggerType === "once" && (
            <div className="grid grid-cols-2 gap-2">
              <Input type="date" value={date} onChange={(e) => setDate(e.target.value)} />
              <Input type="time" value={time} onChange={(e) => setTime(e.target.value)} />
            </div>
          )}

          {triggerType === "daily" && (
            <Input type="time" value={time} onChange={(e) => setTime(e.target.value)} />
          )}

          {triggerType === "weekly" && (
            <div className="space-y-2">
              <div className="flex flex-wrap gap-1.5">
                {[1, 2, 3, 4, 5, 6, 7].map((d) => {
                  const selected = days.includes(d);
                  return (
                    <button
                      key={d}
                      type="button"
                      onClick={() =>
                        setDays((prev) =>
                          prev.includes(d) ? prev.filter((x) => x !== d) : [...prev, d],
                        )
                      }
                      className="rounded-[8px] px-2.5 py-1 text-[12px] font-medium transition-colors"
                      style={{
                        background: selected ? "var(--pi-accent-soft)" : "var(--pi-chrome)",
                        color: selected ? "var(--pi-accent)" : "var(--pi-ink-secondary)",
                        border: "1px solid var(--pi-border-subtle)",
                      }}
                    >
                      {weekdayLabel(d, locale)}
                    </button>
                  );
                })}
              </div>
              <Input type="time" value={time} onChange={(e) => setTime(e.target.value)} />
            </div>
          )}

          {triggerType === "cron" && (
            <Input
              value={cronExpression}
              onChange={(e) => setCronExpression(e.target.value)}
              placeholder="0 9 * * 1-5"
              style={{ fontFamily: "var(--pi-font-mono)" }}
            />
          )}

          <div className="flex items-center justify-between pt-1">
            <span className="text-[12.5px]" style={{ color: "var(--pi-ink-secondary)" }}>
              {t("auto.enabledLabel")}
            </span>
            <Switch checked={enabledDraft} onCheckedChange={setEnabledDraft} />
          </div>

          {formError && (
            <div className="text-[12.5px]" style={{ color: "var(--pi-danger)" }}>
              {formError}
            </div>
          )}

          <div className="flex justify-end gap-2 pt-2">
            <Button variant="ghost" onClick={() => setEditorOpen(false)}>
              {t("common.cancel")}
            </Button>
            <Button variant="primary" disabled={busy} onClick={() => void handleSaveTimer()}>
              {t("common.save")}
            </Button>
          </div>
        </div>
      </Dialog>

      <ConfirmDialog
        open={Boolean(deleteTarget)}
        onOpenChange={(v) => {
          if (!v) setDeleteTarget(null);
        }}
        title={t("auto.deleteTimerTitle")}
        description={deleteTarget?.name ?? ""}
        confirmLabel={t("common.delete")}
        cancelLabel={t("common.cancel")}
        danger
        onConfirm={() => {
          if (!client || !deleteTarget) return;
          const targetId = deleteTarget.id;
          const targetDeviceId = deleteTarget.deviceId;
          setDeleteTarget(null);
          setBusy(true);
          void client
            .deleteTimer(targetId, targetDeviceId)
            .then(() => loadTimers())
            .catch((err) => setError(err instanceof Error ? err.message : "Failed"))
            .finally(() => setBusy(false));
        }}
      />
    </div>
  );
}

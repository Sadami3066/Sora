import { useEffect, useMemo, useState } from "react";
import type { GroupWorkingDirDto, HostBotDto, ProjectGroupDto } from "../../api/types";
import { useAutoSave } from "../../hooks/useAutoSave";
import { useI18n } from "../../i18n";
import { useBotStore } from "../../stores/botStore";
import { useConnectionStore } from "../../stores/connectionStore";
import { useGroupStore } from "../../stores/groupStore";
import { useSettingsStore } from "../../stores/settingsStore";
import { Button, ConfirmDialog, Switch } from "../../ui";
import { AutoSaveBadge } from "../shared/AutoSaveBadge";
import { BotAvatar, BrandIcon, DevicePlatformIcon } from "../shared/BrandAssets";
import { DeviceFolderPickerDialog } from "../shared/DeviceFolderPickerDialog";
import { botRefForHostBot } from "./mentionUtils";

export function GroupSettingsView({
  group,
  onBack,
  onDisbanded,
}: {
  group: ProjectGroupDto;
  onBack: () => void;
  onDisbanded: () => void;
}) {
  const { t } = useI18n();
  const client = useConnectionStore((s) => s.client);
  const desktopEnv = useConnectionStore((s) => s.desktopEnv);
  const dark = useSettingsStore((s) => s.dark);
  const relayDevices = useSettingsStore((s) => s.relayDevices);
  const relayStatus = useSettingsStore((s) => s.relayStatus);
  const hostSettings = useSettingsStore((s) => s.hostSettings);
  const bots = useBotStore((s) => s.bots);
  const refreshBots = useBotStore((s) => s.refreshBots);
  const updateGroup = useGroupStore((s) => s.updateGroup);
  const deleteGroup = useGroupStore((s) => s.deleteGroup);
  const inviteMembers = useGroupStore((s) => s.inviteMembers);
  const kickMember = useGroupStore((s) => s.kickMember);

  const localDeviceId = useMemo(
    () =>
      bots.find((b) => !b.isRemote && b.deviceId)?.deviceId ||
      relayStatus?.deviceId ||
      undefined,
    [bots, relayStatus?.deviceId],
  );

  const [name, setName] = useState(group.name);
  const [brief, setBrief] = useState(group.projectBrief);
  const [wdDeviceId, setWdDeviceId] = useState(group.workingDir?.deviceId ?? "");
  const [wdPath, setWdPath] = useState(group.workingDir?.path ?? "");
  const [enabledInSuper, setEnabledInSuper] = useState(group.enabledInSuper !== false);
  const [savingSuperToggle, setSavingSuperToggle] = useState(false);
  const [folderPickerOpen, setFolderPickerOpen] = useState(false);
  const [savingWd, setSavingWd] = useState(false);
  const [confirmDisband, setConfirmDisband] = useState(false);
  const [disbanding, setDisbanding] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    setName(group.name);
    setBrief(group.projectBrief);
    setWdDeviceId(group.workingDir?.deviceId ?? "");
    setWdPath(group.workingDir?.path ?? "");
    setEnabledInSuper(group.enabledInSuper !== false);
    setDisbanding(false);
    setError(null);
  }, [group.id]);

  useEffect(() => {
    setWdDeviceId(group.workingDir?.deviceId ?? "");
    setWdPath(group.workingDir?.path ?? "");
  }, [group.workingDir?.deviceId, group.workingDir?.path]);

  useEffect(() => {
    setEnabledInSuper(group.enabledInSuper !== false);
  }, [group.enabledInSuper]);

  const draftMetaKey = `${name.trim()}\u0000${brief.trim()}`;
  const baselineMetaKey = `${group.name.trim()}\u0000${group.projectBrief.trim()}`;
  const nameValidationError = name.trim() ? null : t("group.nameRequired");

  const metaAutoSave = useAutoSave({
    value: { name: name.trim(), brief: brief.trim() },
    serializedKey: draftMetaKey,
    baselineKey: baselineMetaKey,
    resetKey: group.id,
    enabled: Boolean(client) && !disbanding && name.trim().length > 0,
    debounceMs: 450,
    onSave: async (draft) => {
      if (!client) return;
      await updateGroup(client, group.id, {
        name: draft.name,
        projectBrief: draft.brief,
      });
      await refreshBots(client);
    },
  });

  const persistWorkingDir = async (nextDeviceId: string, nextPath: string) => {
    if (!client) return;
    const prevDev = wdDeviceId;
    const prevPath = wdPath;
    setWdDeviceId(nextDeviceId);
    setWdPath(nextPath);
    setSavingWd(true);
    setError(null);
    try {
      const clearWorkingDir = !nextDeviceId || !nextPath.trim();
      const workingDir: GroupWorkingDirDto | null = clearWorkingDir
        ? null
        : { deviceId: nextDeviceId, path: nextPath.trim() };
      await updateGroup(client, group.id, {
        workingDir,
        clearWorkingDir,
      });
      await refreshBots(client);
    } catch (err) {
      setWdDeviceId(prevDev);
      setWdPath(prevPath);
      setError(err instanceof Error ? err.message : String(err));
    } finally {
      setSavingWd(false);
    }
  };

  const botByRef = useMemo(() => {
    const map = new Map<string, HostBotDto>();
    for (const bot of bots) map.set(botRefForHostBot(bot, localDeviceId), bot);
    return map;
  }, [bots, localDeviceId]);

  const inviteCandidates = useMemo(
    () =>
      bots.filter((b) => {
        if (b.isHome || b.remoteBotId === "home" || b.id === "home") return false;
        const ref = botRefForHostBot(b, localDeviceId);
        return !b.groupId && !group.memberBotRefs.includes(ref);
      }),
    [bots, group.memberBotRefs, localDeviceId],
  );

  const selectedDeviceMeta = useMemo(() => {
    if (!wdDeviceId) return null;
    const localBot = bots.find((b) => !b.isRemote);
    if (
      wdDeviceId === "local" ||
      (localDeviceId && wdDeviceId === localDeviceId) ||
      localBot?.deviceId === wdDeviceId
    ) {
      return {
        label: localBot?.deviceName || hostSettings?.deviceName || t("files.deviceLocal"),
        platform: desktopEnv?.platform,
        capabilities: undefined,
      };
    }
    const relay = relayDevices.find((d) => d.deviceId === wdDeviceId);
    if (relay) {
      return {
        label: relay.name || wdDeviceId,
        platform: relay.platform,
        capabilities: relay.capabilities,
      };
    }
    return { label: wdDeviceId, platform: undefined, capabilities: undefined };
  }, [bots, desktopEnv?.platform, hostSettings?.deviceName, localDeviceId, relayDevices, t, wdDeviceId]);

  const handleInvite = async (bot: HostBotDto) => {
    if (!client) return;
    setError(null);
    try {
      await inviteMembers(client, group.id, [botRefForHostBot(bot, localDeviceId)]);
      await refreshBots(client);
    } catch (err) {
      setError(err instanceof Error ? err.message : String(err));
    }
  };

  const handleKick = async (botRef: string) => {
    if (!client) return;
    setError(null);
    try {
      await kickMember(client, group.id, botRef);
      await refreshBots(client);
    } catch (err) {
      setError(err instanceof Error ? err.message : String(err));
    }
  };

  return (
    <div className="flex min-h-0 flex-1 flex-col overflow-y-auto px-6 py-6">
      <div className="mx-auto w-full max-w-[540px] space-y-6">
        <div className="flex items-center justify-between gap-2.5">
          <div className="flex items-center gap-2.5">
            <button
              type="button"
              onClick={() => {
                void metaAutoSave.flush();
                onBack();
              }}
              aria-label={t("common.back")}
              className="flex h-7 w-7 items-center justify-center rounded-[7px] transition-colors hover:bg-[var(--pi-hover)]"
              style={{ color: "var(--pi-ink-secondary)" }}
            >
              <BrandIcon name="navigation/back" size={16} />
            </button>
            <h1 className="text-[16px] font-semibold" style={{ color: "var(--pi-ink)" }}>
              {t("group.settings")}
            </h1>
          </div>
          <AutoSaveBadge
            status={savingWd || savingSuperToggle ? "saving" : metaAutoSave.status}
            error={metaAutoSave.error}
            onRetry={() => void metaAutoSave.saveNow()}
          />
        </div>

        <div className="space-y-4">
          <div className="space-y-1.5">
            <label className="block text-[12.5px] font-medium" style={{ color: "var(--pi-ink-secondary)" }}>
              {t("group.name")}
            </label>
            <input
              value={name}
              onChange={(e) => {
                setName(e.target.value);
                setError(null);
              }}
              onBlur={() => void metaAutoSave.flush()}
              maxLength={64}
              className="h-9 w-full rounded-[9px] px-3 text-[13.5px] outline-none"
              style={{
                background: "var(--pi-surface)",
                border: "0.5px solid var(--pi-hairline)",
                color: "var(--pi-ink)",
              }}
            />
          </div>

          <div className="space-y-1.5">
            <label className="block text-[12.5px] font-medium" style={{ color: "var(--pi-ink-secondary)" }}>
              {t("group.brief")}
            </label>
            <textarea
              value={brief}
              onChange={(e) => setBrief(e.target.value)}
              onBlur={() => void metaAutoSave.flush()}
              placeholder={t("group.briefPlaceholder")}
              rows={3}
              className="min-h-[84px] max-h-[168px] w-full resize-none overflow-y-auto rounded-[9px] px-3 py-2 text-[13px] outline-none"
              style={{
                background: "var(--pi-surface)",
                border: "0.5px solid var(--pi-hairline)",
                color: "var(--pi-ink)",
              }}
            />
          </div>

          <div
            className="flex items-center justify-between gap-3 rounded-[9px] px-3 py-2.5"
            style={{
              background: "var(--pi-surface)",
              border: "0.5px solid var(--pi-hairline)",
            }}
          >
            <div className="min-w-0">
              <div className="text-[13px] font-medium" style={{ color: "var(--pi-ink)" }}>
                {t("group.allowInSuper")}
              </div>
            </div>
            <Switch
              checked={enabledInSuper}
              ariaLabel={t("group.allowInSuper")}
              disabled={savingSuperToggle || !client}
              onCheckedChange={(checked) => {
                if (!client) return;
                const prev = enabledInSuper;
                setEnabledInSuper(checked);
                setSavingSuperToggle(true);
                setError(null);
                void updateGroup(client, group.id, { enabledInSuper: checked })
                  .catch((err) => {
                    setEnabledInSuper(prev);
                    setError(err instanceof Error ? err.message : String(err));
                  })
                  .finally(() => setSavingSuperToggle(false));
              }}
            />
          </div>

          <div className="space-y-1.5">
            <label className="block text-[12.5px] font-medium" style={{ color: "var(--pi-ink-secondary)" }}>
              {t("group.workingDir")}
            </label>
            <div
              className="flex h-10 items-center gap-2 rounded-[9px] px-3"
              style={{
                background: "var(--pi-surface)",
                border: "0.5px solid var(--pi-hairline)",
              }}
            >
              {wdDeviceId && wdPath ? (
                <>
                  <DevicePlatformIcon
                    platform={selectedDeviceMeta?.platform}
                    capabilities={selectedDeviceMeta?.capabilities}
                    size={14}
                    style={{ color: "var(--pi-ink-secondary)" }}
                  />
                  <span
                    className="shrink-0 text-[12.5px] font-medium"
                    style={{ color: "var(--pi-ink-secondary)" }}
                  >
                    {selectedDeviceMeta?.label}
                  </span>
                  <span
                    className="min-w-0 flex-1 truncate text-[12.5px]"
                    style={{ color: "var(--pi-ink)", fontFamily: "var(--pi-font-mono)" }}
                    title={wdPath}
                  >
                    {wdPath}
                  </span>
                  <button
                    type="button"
                    aria-label={t("group.workingDirNone")}
                    disabled={savingWd}
                    onClick={() => void persistWorkingDir("", "")}
                    className="flex h-6 w-6 shrink-0 items-center justify-center rounded-[6px] transition-colors hover:bg-[var(--pi-hover)]"
                    style={{ color: "var(--pi-ink-tertiary)" }}
                  >
                    <BrandIcon name="navigation/close" size={13} />
                  </button>
                </>
              ) : (
                <span className="min-w-0 flex-1 text-[13px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                  {t("group.workingDirNone")}
                </span>
              )}
              <Button
                type="button"
                variant="secondary"
                size="sm"
                disabled={savingWd}
                onClick={() => setFolderPickerOpen(true)}
              >
                {t("files.switchFolder")}
              </Button>
            </div>
          </div>

          <DeviceFolderPickerDialog
            open={folderPickerOpen}
            onOpenChange={setFolderPickerOpen}
            title={t("group.workingDir")}
            initialDeviceId={wdDeviceId || undefined}
            initialPath={wdPath || undefined}
            allowUnset
            onSelect={(picked) => {
              if (!picked) {
                void persistWorkingDir("", "");
                return;
              }
              void persistWorkingDir(picked.deviceId, picked.path);
            }}
          />

          {(nameValidationError || error) && (
            <div className="text-[12.5px]" style={{ color: "var(--pi-danger)" }}>
              {nameValidationError || error}
            </div>
          )}
        </div>

        <div className="space-y-2 border-t pt-4" style={{ borderColor: "var(--pi-hairline)" }}>
          <div className="text-[12.5px] font-medium" style={{ color: "var(--pi-ink-secondary)" }}>
            {t("group.members")}
          </div>
          {group.memberBotRefs.length === 0 ? (
            <div className="text-[12.5px]" style={{ color: "var(--pi-ink-tertiary)" }}>
              {t("group.emptyMembers")}
            </div>
          ) : (
            <div className="space-y-1.5">
              {group.memberBotRefs.map((ref) => {
                const bot = botByRef.get(ref);
                const fallbackName = ref.split(":").pop() || ref;
                return (
                  <div
                    key={ref}
                    className="flex items-center gap-2.5 rounded-[9px] px-3 py-2"
                    style={{
                      background: "var(--pi-surface)",
                      border: "0.5px solid var(--pi-hairline)",
                    }}
                  >
                    <BotAvatar
                      avatar={bot?.avatar}
                      name={bot?.name ?? fallbackName}
                      isHome={bot?.isHome}
                      isRemote={bot?.isRemote}
                      dark={dark}
                      size={20}
                    />
                    <span className="min-w-0 flex-1 truncate text-[13px]" style={{ color: "var(--pi-ink)" }}>
                      {bot?.name ?? fallbackName}
                      {bot?.deviceName && (
                        <span className="ml-1.5 text-[11px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                          {bot.deviceName}
                        </span>
                      )}
                    </span>
                    <button
                      type="button"
                      onClick={() => void handleKick(ref)}
                      className="rounded-[6px] px-2 py-1 text-[11.5px] transition-colors hover:bg-[var(--pi-hover)]"
                      style={{ color: "var(--pi-danger)" }}
                    >
                      {t("group.kick")}
                    </button>
                  </div>
                );
              })}
            </div>
          )}

          {inviteCandidates.length > 0 && (
            <div className="space-y-1.5 pt-2">
              <div className="text-[12px] font-medium" style={{ color: "var(--pi-ink-tertiary)" }}>
                {t("group.invite")}
              </div>
              <div className="flex flex-wrap gap-1.5">
                {inviteCandidates.map((bot) => (
                  <button
                    key={bot.id}
                    type="button"
                    onClick={() => void handleInvite(bot)}
                    className="inline-flex items-center gap-1.5 rounded-full px-2.5 py-1 text-[12px] transition-colors hover:bg-[var(--pi-hover)]"
                    style={{
                      background: "var(--pi-surface)",
                      border: "0.5px solid var(--pi-hairline)",
                      color: "var(--pi-ink)",
                    }}
                  >
                    <BotAvatar
                      avatar={bot.avatar}
                      name={bot.name}
                      isHome={bot.isHome}
                      isRemote={bot.isRemote}
                      dark={dark}
                      size={16}
                    />
                    <span>{bot.name}</span>
                    {bot.deviceName && (
                      <span style={{ color: "var(--pi-ink-tertiary)" }}>{bot.deviceName}</span>
                    )}
                    <BrandIcon name="action/add" size={12} />
                  </button>
                ))}
              </div>
            </div>
          )}
        </div>

        <div className="border-t pt-4" style={{ borderColor: "var(--pi-hairline)" }}>
          <Button type="button" variant="danger" onClick={() => setConfirmDisband(true)}>
            {t("group.disband")}
          </Button>
        </div>

        <ConfirmDialog
          open={confirmDisband}
          onOpenChange={setConfirmDisband}
          title={t("group.disband")}
          description={t("group.disbandConfirm", { name: group.name })}
          confirmLabel={t("group.disband")}
          cancelLabel={t("common.cancel")}
          danger
          onConfirm={async () => {
            if (!client) return;
            setDisbanding(true);
            setError(null);
            try {
              await deleteGroup(client, group.id);
              await refreshBots(client);
              onDisbanded();
            } catch (err) {
              setDisbanding(false);
              setError(err instanceof Error ? err.message : String(err));
              throw err;
            }
          }}
        />
      </div>
    </div>
  );
}

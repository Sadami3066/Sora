import { useMemo, useState } from "react";
import type { GroupWorkingDirDto, HostBotDto } from "../../api/types";
import { useI18n } from "../../i18n";
import { useBotStore } from "../../stores/botStore";
import { useConnectionStore } from "../../stores/connectionStore";
import { useGroupStore } from "../../stores/groupStore";
import { useSettingsStore } from "../../stores/settingsStore";
import { Button } from "../../ui";
import { BotAvatar, BrandIcon, DevicePlatformIcon } from "../shared/BrandAssets";
import { DeviceFolderPickerDialog } from "../shared/DeviceFolderPickerDialog";
import { botRefForHostBot } from "./mentionUtils";

export function GroupCreateView({
  onCancel,
  onCreated,
}: {
  onCancel: () => void;
  onCreated: (groupId: string) => void;
}) {
  const { t } = useI18n();
  const client = useConnectionStore((s) => s.client);
  const desktopEnv = useConnectionStore((s) => s.desktopEnv);
  const dark = useSettingsStore((s) => s.dark);
  const relayDevices = useSettingsStore((s) => s.relayDevices);
  const hostSettings = useSettingsStore((s) => s.hostSettings);
  const bots = useBotStore((s) => s.bots);
  const refreshBots = useBotStore((s) => s.refreshBots);
  const createGroup = useGroupStore((s) => s.createGroup);

  const [name, setName] = useState("");
  const [brief, setBrief] = useState("");
  const [wdDeviceId, setWdDeviceId] = useState("");
  const [wdPath, setWdPath] = useState("");
  const [folderPickerOpen, setFolderPickerOpen] = useState(false);
  const [selectedRefs, setSelectedRefs] = useState<string[]>([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const relayStatus = useSettingsStore((s) => s.relayStatus);
  const localDeviceId = useMemo(
    () =>
      bots.find((b) => !b.isRemote && b.deviceId)?.deviceId ||
      relayStatus?.deviceId ||
      undefined,
    [bots, relayStatus?.deviceId],
  );
  const eligibleBots = useMemo(
    () => bots.filter((b) => !b.isHome && b.remoteBotId !== "home" && b.id !== "home" && !b.groupId),
    [bots],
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

  const toggleMember = (bot: HostBotDto) => {
    const ref = botRefForHostBot(bot, localDeviceId);
    setSelectedRefs((prev) =>
      prev.includes(ref) ? prev.filter((r) => r !== ref) : [...prev, ref],
    );
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!client) return;
    const cleanName = name.trim();
    if (!cleanName) {
      setError(t("group.nameRequired"));
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const workingDir: GroupWorkingDirDto | null =
        wdDeviceId && wdPath.trim()
          ? { deviceId: wdDeviceId, path: wdPath.trim() }
          : null;
      const created = await createGroup(client, {
        name: cleanName,
        projectBrief: brief.trim(),
        workingDir,
        memberBotRefs: selectedRefs,
      });
      await refreshBots(client);
      onCreated(created.id);
    } catch (err) {
      setError(err instanceof Error ? err.message : String(err));
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="flex min-h-0 flex-1 flex-col overflow-y-auto px-6 py-6">
      <div className="mx-auto w-full max-w-[540px]">
        <div className="mb-5 flex items-center gap-2.5">
          <button
            type="button"
            onClick={onCancel}
            aria-label={t("common.back")}
            className="flex h-7 w-7 items-center justify-center rounded-[7px] transition-colors hover:bg-[var(--pi-hover)]"
            style={{ color: "var(--pi-ink-secondary)" }}
          >
            <BrandIcon name="navigation/back" size={16} />
          </button>
          <h1 className="text-[16px] font-semibold" style={{ color: "var(--pi-ink)" }}>
            {t("group.create")}
          </h1>
        </div>

        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="space-y-1.5">
            <label className="block text-[12.5px] font-medium" style={{ color: "var(--pi-ink-secondary)" }}>
              {t("group.name")}
            </label>
            <input
              value={name}
              onChange={(e) => setName(e.target.value)}
              placeholder={t("group.namePlaceholder")}
              maxLength={64}
              autoFocus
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
                    onClick={() => {
                      setWdDeviceId("");
                      setWdPath("");
                    }}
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
                setWdDeviceId("");
                setWdPath("");
                return;
              }
              setWdDeviceId(picked.deviceId);
              setWdPath(picked.path);
            }}
          />

          <div className="space-y-1.5">
            <label className="block text-[12.5px] font-medium" style={{ color: "var(--pi-ink-secondary)" }}>
              {t("group.invite")}
            </label>
            {eligibleBots.length === 0 ? (
              <div
                className="rounded-[9px] px-3 py-2.5 text-[12.5px]"
                style={{
                  background: "var(--pi-surface)",
                  border: "0.5px solid var(--pi-hairline)",
                  color: "var(--pi-ink-tertiary)",
                }}
              >
                {t("group.noEligibleBots")}
              </div>
            ) : (
              <div className="grid grid-cols-1 gap-1.5 sm:grid-cols-2">
                {eligibleBots.map((bot) => {
                  const ref = botRefForHostBot(bot, localDeviceId);
                  const checked = selectedRefs.includes(ref);
                  return (
                    <button
                      key={bot.id}
                      type="button"
                      onClick={() => toggleMember(bot)}
                      className="flex items-center gap-2 rounded-[9px] px-2.5 py-2 text-left transition-colors"
                      style={{
                        background: checked ? "var(--pi-accent-soft)" : "var(--pi-surface)",
                        border: checked
                          ? "1px solid var(--pi-accent)"
                          : "0.5px solid var(--pi-hairline)",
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
                      <span className="min-w-0 flex-1">
                        <span
                          className="block truncate text-[12.5px] font-medium"
                          style={{ color: "var(--pi-ink)" }}
                        >
                          {bot.name}
                        </span>
                        {bot.deviceName && (
                          <span
                            className="block truncate text-[11px]"
                            style={{ color: "var(--pi-ink-tertiary)" }}
                          >
                            {bot.deviceName}
                          </span>
                        )}
                      </span>
                    </button>
                  );
                })}
              </div>
            )}
          </div>

          {error && (
            <div className="text-[12.5px]" style={{ color: "var(--pi-danger)" }}>
              {error}
            </div>
          )}

          <div className="flex items-center justify-end gap-2 pt-2">
            <Button type="button" variant="ghost" onClick={onCancel}>
              {t("common.cancel")}
            </Button>
            <Button type="submit" variant="primary" disabled={busy}>
              {t("group.create")}
            </Button>
          </div>
        </form>
      </div>
    </div>
  );
}

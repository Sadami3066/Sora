import { useMemo, useState } from "react";
import type { GroupWorkingDirDto, HostBotDto } from "../../api/types";
import { useI18n } from "../../i18n";
import { useBotStore } from "../../stores/botStore";
import { useConnectionStore } from "../../stores/connectionStore";
import { useGroupStore } from "../../stores/groupStore";
import { useSettingsStore } from "../../stores/settingsStore";
import { Button, Select } from "../../ui";
import { BotAvatar, BrandIcon } from "../shared/BrandAssets";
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
  const [selectedRefs, setSelectedRefs] = useState<string[]>([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const eligibleBots = useMemo(
    () => bots.filter((b) => !b.isHome && !b.groupId),
    [bots],
  );

  const deviceOptions = useMemo(() => {
    const map = new Map<string, string>();
    const localBot = bots.find((b) => !b.isRemote);
    if (localBot?.deviceId) {
      map.set(localBot.deviceId, localBot.deviceName || hostSettings?.deviceName || localBot.deviceId);
    }
    for (const d of relayDevices) {
      if (!map.has(d.deviceId)) map.set(d.deviceId, d.name || d.deviceId);
    }
    return Array.from(map.entries()).map(([deviceId, label]) => ({ deviceId, label }));
  }, [bots, hostSettings?.deviceName, relayDevices]);

  const toggleMember = (bot: HostBotDto) => {
    const ref = botRefForHostBot(bot);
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
              className="w-full resize-y rounded-[9px] px-3 py-2 text-[13px] outline-none"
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
            <div className="flex gap-2">
              <div className="min-w-[180px]">
                <Select
                  value={wdDeviceId || "__none__"}
                  onValueChange={(val) => {
                    const next = val === "__none__" ? "" : val;
                    setWdDeviceId(next);
                    if (!next) setWdPath("");
                  }}
                  ariaLabel={t("group.workingDir")}
                  options={[
                    { value: "__none__", label: t("group.workingDirNone") },
                    ...deviceOptions.map((d) => ({ value: d.deviceId, label: d.label })),
                  ]}
                />
              </div>
              {wdDeviceId && (
                <input
                  value={wdPath}
                  onChange={(e) => setWdPath(e.target.value)}
                  placeholder={t("group.workingDirPathPlaceholder")}
                  className="h-9 min-w-0 flex-1 rounded-[9px] px-3 text-[13px] outline-none"
                  style={{
                    background: "var(--pi-surface)",
                    border: "0.5px solid var(--pi-hairline)",
                    color: "var(--pi-ink)",
                  }}
                />
              )}
            </div>
          </div>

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
                  const ref = botRefForHostBot(bot);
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

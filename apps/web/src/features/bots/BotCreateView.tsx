import { useMemo, useState } from "react";
import { useI18n } from "../../i18n";
import { useBotStore } from "../../stores/botStore";
import { useConnectionStore } from "../../stores/connectionStore";
import { useSettingsStore } from "../../stores/settingsStore";
import { Button, Input, NoticeBar, Select, type SelectOption, Switch } from "../../ui";
import { BrandIcon, DevicePlatformIcon } from "../shared/BrandAssets";
import { DeviceFolderPickerDialog } from "../shared/DeviceFolderPickerDialog";
import { BotAvatarPicker } from "./BotAvatarPicker";

const LOCAL_DEVICE_SENTINEL = "__local__";

export function BotCreateView({
  targetDeviceId,
  targetDeviceName,
  onBack,
  onCreated,
}: {
  targetDeviceId?: string | null;
  targetDeviceName?: string | null;
  onBack: () => void;
  onCreated: (botId: string) => void;
}) {
  const { t } = useI18n();
  const client = useConnectionStore((s) => s.client);
  const desktopEnv = useConnectionStore((s) => s.desktopEnv);
  const dark = useSettingsStore((s) => s.dark);
  const providers = useSettingsStore((s) => s.providers);
  const relayDevices = useSettingsStore((s) => s.relayDevices);
  const relayStatus = useSettingsStore((s) => s.relayStatus);
  const createBot = useBotStore((s) => s.createBot);

  const [name, setName] = useState("");
  const [nameTouched, setNameTouched] = useState(false);
  const [submitted, setSubmitted] = useState(false);
  const [intro, setIntro] = useState("");
  const [avatar, setAvatar] = useState("");
  const [selectedDevice, setSelectedDevice] = useState(() => targetDeviceId || LOCAL_DEVICE_SENTINEL);
  const [defaultModel, setDefaultModel] = useState("");
  const [customCwd, setCustomCwd] = useState("");
  const [folderPickerOpen, setFolderPickerOpen] = useState(false);
  const [enabledInSuper, setEnabledInSuper] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const deviceOptions = useMemo<SelectOption[]>(() => {
    const localLabel = relayStatus?.deviceName?.trim() || t("bot.deviceLocal");
    const opts: SelectOption[] = [
      {
        value: LOCAL_DEVICE_SENTINEL,
        label: localLabel,
        leading: <DevicePlatformIcon platform={desktopEnv?.platform} size={14} />,
      },
    ];
    for (const dev of relayDevices) {
      if (dev.isSelf) continue;
      const canManage = dev.capabilities.includes("bot-manage");
      const disabled = !dev.online || !canManage;
      const suffix = !dev.online
        ? t("auto.targetOfflineSuffix")
        : !canManage
          ? t("auto.targetUpgradeSuffix")
          : "";
      opts.push({
        value: dev.deviceId,
        label: `${dev.name}${suffix}`,
        leading: (
          <DevicePlatformIcon
            platform={dev.platform}
            capabilities={dev.capabilities}
            size={14}
          />
        ),
        disabled: disabled && selectedDevice !== dev.deviceId,
      });
    }
    if (selectedDevice !== LOCAL_DEVICE_SENTINEL && !opts.some((o) => o.value === selectedDevice)) {
      opts.push({
        value: selectedDevice,
        label: targetDeviceName || selectedDevice,
        leading: <DevicePlatformIcon size={14} />,
      });
    }
    return opts;
  }, [desktopEnv?.platform, relayDevices, relayStatus?.deviceName, selectedDevice, t, targetDeviceName]);

  const effectiveTargetDeviceId = selectedDevice === LOCAL_DEVICE_SENTINEL ? null : selectedDevice;
  const activeRemoteDevice =
    effectiveTargetDeviceId == null
      ? null
      : relayDevices.find((d) => d.deviceId === effectiveTargetDeviceId) ?? null;
  const activeDeviceDisplayName =
    effectiveTargetDeviceId == null
      ? null
      : activeRemoteDevice?.name ||
        targetDeviceName ||
        effectiveTargetDeviceId;
  const canPickCustomCwd =
    effectiveTargetDeviceId == null ||
    Boolean(activeRemoteDevice?.online && activeRemoteDevice.capabilities.includes("device-fs"));

  const modelOptions = useMemo(() => {
    const opts = [{ value: "__inherit__", label: t("bot.modelInherit") }];
    for (const p of providers.filter((x) => x.configured)) {
      for (const m of p.models) {
        opts.push({ value: `${p.id}/${m.id}`, label: `${p.name} · ${m.displayName || m.id}` });
      }
    }
    return opts;
  }, [providers, t]);

  const trimmedName = name.trim();
  const showNameError = (nameTouched || submitted) && trimmedName.length === 0;

  const handleCreate = async (e: React.FormEvent) => {
    e.preventDefault();
    setSubmitted(true);
    if (!client || busy || !trimmedName) return;
    setBusy(true);
    setError(null);
    try {
      const created = await createBot(client, {
        name: trimmedName,
        intro: intro.trim() || undefined,
        avatar: avatar || undefined,
        targetDeviceId: effectiveTargetDeviceId || undefined,
        model: !effectiveTargetDeviceId && defaultModel ? defaultModel : undefined,
        enabledInSuper,
        customCwd: customCwd.trim() || undefined,
      });
      onCreated(created.id);
    } catch (err) {
      setError(err instanceof Error ? err.message : t("conn.failedHint"));
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="flex min-h-0 flex-1 flex-col overflow-hidden">
      <header className="pi-workspace-header flex h-[48px] shrink-0 items-center justify-between gap-3 px-5">
        <div className="flex items-center gap-2.5">
          <Button type="button" variant="ghost" size="sm" onClick={onBack}>
            <BrandIcon name="navigation/back" size={15} />
            <span>{t("common.back")}</span>
          </Button>
          <h1 className="text-[14px] font-semibold" style={{ color: "var(--pi-ink)" }}>
            {activeDeviceDisplayName ? `${t("bot.createTitle")} · ${activeDeviceDisplayName}` : t("bot.createTitle")}
          </h1>
        </div>
      </header>

      <div className="min-h-0 flex-1 overflow-y-auto px-6 py-7">
        <form onSubmit={(e) => void handleCreate(e)} noValidate className="mx-auto max-w-[680px] space-y-6">
          {error && <NoticeBar tone="danger" message={error} />}

          <BotAvatarPicker
            value={avatar || null}
            fallbackName={trimmedName || "Bot"}
            isRemote={Boolean(effectiveTargetDeviceId)}
            dark={dark}
            hasExplicitAvatar={Boolean(avatar)}
            onChange={setAvatar}
            onReset={() => setAvatar("")}
          />

          <div className="space-y-1.5">
            <label
              htmlFor="bot-create-name"
              className="block text-[12.5px] font-medium"
              style={{ color: "var(--pi-ink-secondary)" }}
            >
              {t("bot.nameLabel")}
            </label>
            <Input
              id="bot-create-name"
              autoFocus
              required
              value={name}
              onChange={(e) => setName(e.target.value)}
              onBlur={() => setNameTouched(true)}
              aria-invalid={showNameError}
              aria-describedby={showNameError ? "bot-create-name-error" : undefined}
              placeholder={t("bot.namePlaceholder")}
            />
            {showNameError && (
              <p
                id="bot-create-name-error"
                role="alert"
                className="text-[12px]"
                style={{ color: "var(--pi-danger)" }}
              >
                {t("bot.nameRequired")}
              </p>
            )}
          </div>

          <div className="space-y-1.5">
            <label
              htmlFor="bot-create-intro"
              className="block text-[12.5px] font-medium"
              style={{ color: "var(--pi-ink-secondary)" }}
            >
              {t("bot.introLabel")}
            </label>
            <Input
              id="bot-create-intro"
              value={intro}
              onChange={(e) => setIntro(e.target.value)}
              placeholder={t("bot.introPlaceholder")}
            />
          </div>

          {deviceOptions.length > 1 && (
            <div className="space-y-1.5">
              <div
                className="block text-[12.5px] font-medium"
                style={{ color: "var(--pi-ink-secondary)" }}
              >
                {t("bot.deviceLabel")}
              </div>
              <Select
                ariaLabel={t("bot.deviceLabel")}
                value={selectedDevice}
                onValueChange={(nextDev) => {
                  if (nextDev !== selectedDevice) {
                    setSelectedDevice(nextDev);
                    setCustomCwd("");
                  }
                }}
                options={deviceOptions}
                className="w-full"
              />
            </div>
          )}

          <div className="space-y-1.5">
            <div
              className="block text-[12.5px] font-medium"
              style={{ color: "var(--pi-ink-secondary)" }}
            >
              {t("bot.cwdLabel")}
            </div>
            <div className="flex items-center gap-2">
              <div
                className="flex min-w-0 flex-1 items-center rounded-[8px] px-3 py-2 text-[12.5px]"
                style={{
                  background: "var(--pi-surface)",
                  color: customCwd ? "var(--pi-ink)" : "var(--pi-ink-tertiary)",
                  border: "0.5px solid var(--pi-hairline)",
                  fontFamily: customCwd ? "var(--pi-font-mono)" : undefined,
                }}
              >
                <span className="truncate">{customCwd || t("bot.cwdDefault")}</span>
              </div>
              <Button
                type="button"
                variant="secondary"
                size="sm"
                disabled={!canPickCustomCwd}
                onClick={() => setFolderPickerOpen(true)}
              >
                {t("bot.pickDir")}
              </Button>
              {customCwd && (
                <Button
                  type="button"
                  variant="ghost"
                  size="sm"
                  onClick={() => setCustomCwd("")}
                >
                  {t("bot.cwdReset")}
                </Button>
              )}
            </div>
            {effectiveTargetDeviceId && !canPickCustomCwd && (
              <p className="text-[11.5px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                {t("bot.cwdRemoteUpgrade")}
              </p>
            )}
          </div>

          {!effectiveTargetDeviceId && (
            <div className="space-y-1.5">
              <div
                className="block text-[12.5px] font-medium"
                style={{ color: "var(--pi-ink-secondary)" }}
              >
                {t("wb.model")}
              </div>
              <Select
                ariaLabel={t("wb.model")}
                value={defaultModel || "__inherit__"}
                onValueChange={(v) => setDefaultModel(v === "__inherit__" ? "" : v)}
                options={modelOptions}
                className="w-full"
              />
            </div>
          )}

          <div className="flex items-center justify-between gap-3">
            <span className="text-[13.5px]" style={{ color: "var(--pi-ink)" }}>
              {t("bot.superEnabled")}
            </span>
            <Switch
              checked={enabledInSuper}
              onCheckedChange={setEnabledInSuper}
            />
          </div>

          <div className="flex items-center justify-end gap-2.5 pt-2">
            <Button type="button" variant="secondary" onClick={onBack} disabled={busy}>
              {t("bot.cancel")}
            </Button>
            <Button type="submit" variant="primary" disabled={busy}>
              {t("bot.create")}
            </Button>
          </div>
        </form>
      </div>

      <DeviceFolderPickerDialog
        open={folderPickerOpen}
        onOpenChange={setFolderPickerOpen}
        title={t("bot.cwdLabel")}
        lockedDeviceId={effectiveTargetDeviceId || "local"}
        initialDeviceId={effectiveTargetDeviceId || "local"}
        initialPath={customCwd || undefined}
        allowUnset
        onSelect={(picked) => {
          setCustomCwd(picked?.path ?? "");
        }}
      />
    </div>
  );
}

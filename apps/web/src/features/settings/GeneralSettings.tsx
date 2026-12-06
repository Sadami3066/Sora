import { useEffect, useMemo, useState } from "react";
import { useI18n, type AppLanguagePreference } from "../../i18n";
import {
  getDesktopAutoStart,
  getDesktopCloseToTray,
  getDesktopNotificationsEnabled,
  setDesktopAutoStart,
  setDesktopCloseToTray,
  setDesktopNotificationsEnabled,
} from "../../platform/bridge";
import { useConnectionStore } from "../../stores/connectionStore";
import { useSettingsStore } from "../../stores/settingsStore";
import { InfoTip, Select, Slider, Switch } from "../../ui";

export function GeneralSettings() {
  const { t } = useI18n();
  const client = useConnectionStore((s) => s.client);
  const isElectron = useConnectionStore((s) => Boolean(s.desktopEnv?.isElectron));

  const languagePref = useSettingsStore((s) => s.languagePref);
  const hostSettings = useSettingsStore((s) => s.hostSettings);
  const setLanguagePref = useSettingsStore((s) => s.setLanguagePref);
  const patchHostSettings = useSettingsStore((s) => s.patchHostSettings);

  const [compactDraft, setCompactDraft] = useState(hostSettings?.compactionTriggerPercent ?? 75);
  const [closeToTray, setCloseToTray] = useState(true);
  const [autoStartSupported, setAutoStartSupported] = useState(false);
  const [autoStartEnabled, setAutoStartEnabled] = useState(false);
  const [autoStartError, setAutoStartError] = useState<string | null>(null);
  const [notificationsEnabled, setNotificationsEnabled] = useState(true);

  useEffect(() => {
    if (isElectron) {
      void getDesktopCloseToTray().then(setCloseToTray).catch(() => void 0);
      void getDesktopAutoStart()
        .then((res) => {
          setAutoStartSupported(res.supported);
          setAutoStartEnabled(res.enabled);
        })
        .catch(() => void 0);
      void getDesktopNotificationsEnabled()
        .then(setNotificationsEnabled)
        .catch(() => void 0);
    }
  }, [isElectron]);

  useEffect(() => {
    if (hostSettings) {
      setCompactDraft(hostSettings.compactionTriggerPercent);
    }
  }, [hostSettings]);

  const languageOptions = useMemo(
    () => [
      { value: "system", label: t("settings.langSystem") },
      { value: "zh-CN", label: "简体中文" },
      { value: "en", label: "English" },
    ],
    [t],
  );

  const sendKeyOptions = useMemo(
    () => [
      { value: "enter", label: t("settings.sendEnter") },
      { value: "mod_enter", label: t("settings.sendModEnter") },
    ],
    [t],
  );

  const runningSendOptions = useMemo(
    () => [
      { value: "steer", label: t("settings.steer") },
      { value: "queue", label: t("settings.queue") },
    ],
    [t],
  );

  const processDetailOptions = useMemo(
    () => [
      { value: "detailed", label: t("settings.processDetailed") },
      { value: "compact", label: t("settings.processCompact") },
    ],
    [t],
  );

  return (
    <div data-ui-id="GeneralSettings" className="space-y-7">
      <section className="space-y-1">
        <h3 className="pb-1.5 text-[11.5px] font-semibold" style={{ color: "var(--pi-ink-tertiary)" }}>
          {t("settings.sectionChatBehavior")}
        </h3>

        <div className="space-y-1">
          <div className="flex flex-col justify-between gap-2.5 py-3 sm:flex-row sm:items-center">
            <div className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
              {t("settings.language")}
            </div>
            <Select
              value={languagePref}
              onValueChange={(v) => void setLanguagePref(client, v as AppLanguagePreference)}
              options={languageOptions}
              className="w-[190px]"
            />
          </div>

          {hostSettings && (
            <>
              <div className="flex flex-col justify-between gap-2.5 py-3 sm:flex-row sm:items-center">
                <div className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
                  {t("settings.sendKey")}
                </div>
                <Select
                  value={hostSettings.sendKey === "mod_enter" ? "mod_enter" : "enter"}
                  onValueChange={(v) => {
                    if (client) void patchHostSettings(client, { sendKey: v });
                  }}
                  options={sendKeyOptions}
                  className="w-[190px]"
                />
              </div>

              <div className="flex flex-col justify-between gap-2.5 py-3 sm:flex-row sm:items-center">
                <div className="flex items-center gap-1.5">
                  <span className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
                    {t("settings.sendWhileRunning")}
                  </span>
                  <InfoTip text={t("settings.sendWhileRunningDesc")} label={t("settings.sendWhileRunning")} />
                </div>
                <Select
                  value={hostSettings.sendWhileRunning === "queue" ? "queue" : "steer"}
                  onValueChange={(v) => {
                    if (client) void patchHostSettings(client, { sendWhileRunning: v });
                  }}
                  options={runningSendOptions}
                  className="w-[190px]"
                />
              </div>

              <div className="flex flex-col justify-between gap-2.5 py-3 sm:flex-row sm:items-center">
                <div className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
                  {t("settings.processDetailLabel")}
                </div>
                <Select
                  value={hostSettings.processDetail === "compact" ? "compact" : "detailed"}
                  onValueChange={(v) => {
                    if (client) void patchHostSettings(client, { processDetail: v });
                  }}
                  options={processDetailOptions}
                  className="w-[190px]"
                />
              </div>
            </>
          )}
        </div>
      </section>

      {hostSettings && (
        <section className="space-y-1">
          <h3 className="pb-1.5 text-[11.5px] font-semibold" style={{ color: "var(--pi-ink-tertiary)" }}>
            {t("settings.sectionReliability")}
          </h3>

          <div className="space-y-1">
            <div className="space-y-2.5 py-3">
              <div className="flex items-center justify-between gap-3">
                <div className="flex items-center gap-1.5">
                  <span className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
                    {t("settings.compactionThreshold")}
                  </span>
                  <InfoTip text={t("settings.compactionDesc")} label={t("settings.compactionThreshold")} />
                </div>
                <span
                  className="shrink-0 text-[12.5px] font-semibold tabular-nums"
                  style={{ color: "var(--pi-ink-secondary)" }}
                >
                  {compactDraft}%
                </span>
              </div>
              <Slider
                value={compactDraft}
                min={50}
                max={90}
                step={5}
                ariaLabel={t("settings.compactionThreshold")}
                onValueChange={setCompactDraft}
                onValueCommit={(val) => {
                  if (client) void patchHostSettings(client, { compactionTriggerPercent: val });
                }}
              />
            </div>

            <div className="flex items-center justify-between gap-3 py-3">
              <div className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
                {t("settings.autoRetry")}
              </div>
              <Switch
                checked={hostSettings.autoRetry}
                ariaLabel={t("settings.autoRetry")}
                onCheckedChange={(checked) => {
                  if (client) void patchHostSettings(client, { autoRetry: checked });
                }}
              />
            </div>

            <div className="flex items-center justify-between gap-3 py-3">
              <div className="flex items-center gap-1.5">
                <span className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
                  {t("settings.backgroundWake")}
                </span>
                <InfoTip text={t("settings.backgroundWakeDesc")} label={t("settings.backgroundWake")} />
              </div>
              <Switch
                checked={hostSettings.backgroundJobWake}
                ariaLabel={t("settings.backgroundWake")}
                onCheckedChange={(checked) => {
                  if (client) void patchHostSettings(client, { backgroundJobWake: checked });
                }}
              />
            </div>

            {isElectron && (
              <>
                <div className="flex items-center justify-between gap-3 py-3">
                  <div className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
                    {t("settings.closeToTray")}
                  </div>
                  <Switch
                    checked={closeToTray}
                    ariaLabel={t("settings.closeToTray")}
                    onCheckedChange={(checked) => {
                      setCloseToTray(checked);
                      void setDesktopCloseToTray(checked).then(setCloseToTray);
                    }}
                  />
                </div>

                {autoStartSupported && (
                  <div className="py-3">
                    <div className="flex items-center justify-between gap-3">
                      <div className="flex items-center gap-1.5">
                        <span className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
                          {t("settings.autoStartTray")}
                        </span>
                        <InfoTip
                          text={t("settings.autoStartTrayDesc")}
                          label={t("settings.autoStartTray")}
                        />
                      </div>
                      <Switch
                        checked={autoStartEnabled}
                        ariaLabel={t("settings.autoStartTray")}
                        onCheckedChange={(checked) => {
                          const prev = autoStartEnabled;
                          setAutoStartError(null);
                          setAutoStartEnabled(checked);
                          void setDesktopAutoStart(checked)
                            .then((res) => {
                              setAutoStartSupported(res.supported);
                              setAutoStartEnabled(res.enabled);
                              if (!res.supported && res.reason) {
                                setAutoStartError(res.reason);
                              }
                            })
                            .catch((err) => {
                              setAutoStartEnabled(prev);
                              setAutoStartError(
                                err instanceof Error
                                  ? t("settings.saveFailed", { error: err.message })
                                  : t("settings.saveFailed", { error: "" }),
                              );
                            });
                        }}
                      />
                    </div>
                    {autoStartError && (
                      <div className="mt-1.5 text-[12px]" style={{ color: "var(--pi-danger)" }}>
                        {autoStartError}
                      </div>
                    )}
                  </div>
                )}

                <div className="flex items-center justify-between gap-3 py-3">
                  <div className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
                    {t("settings.notifications")}
                  </div>
                  <Switch
                    checked={notificationsEnabled}
                    ariaLabel={t("settings.notifications")}
                    onCheckedChange={(checked) => {
                      setNotificationsEnabled(checked);
                      void setDesktopNotificationsEnabled(checked).then(setNotificationsEnabled);
                    }}
                  />
                </div>
              </>
            )}
          </div>
        </section>
      )}
    </div>
  );
}

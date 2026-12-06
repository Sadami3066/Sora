import { type ReactNode, useCallback, useEffect, useMemo, useRef, useState } from "react";
import { IconUser } from "@tabler/icons-react";
import type { HostBotDto, HostBotPolicyDto } from "../../api/types";
import { type AutoSaveStatus, useAutoSave } from "../../hooks/useAutoSave";
import { useI18n } from "../../i18n";
import { useBotStore } from "../../stores/botStore";
import { useConnectionStore } from "../../stores/connectionStore";
import { useSessionStore } from "../../stores/sessionStore";
import { useSettingsStore } from "../../stores/settingsStore";
import {
  Button,
  ConfirmDialog,
  Input,
  NoticeBar,
  Select,
  Switch,
  Textarea,
} from "../../ui";
import { AutoSaveBadge } from "../shared/AutoSaveBadge";
import { BrandIcon } from "../shared/BrandAssets";
import { DeviceFolderPickerDialog } from "../shared/DeviceFolderPickerDialog";
import { BotAvatarPicker } from "./BotAvatarPicker";
import { BotCapabilitiesPanel } from "./BotCapabilitiesPanel";

type BotSettingsSection = "identity" | "instructions" | "capabilities";

export function BotSettingsView({
  bot,
  onBack,
}: {
  bot: HostBotDto;
  onBack: () => void;
}) {
  const { t } = useI18n();
  const client = useConnectionStore((s) => s.client);
  const dark = useSettingsStore((s) => s.dark);
  const locale = useSettingsStore((s) => s.locale);
  const providers = useSettingsStore((s) => s.providers);
  const relayDevices = useSettingsStore((s) => s.relayDevices);
  const loadBotDetails = useBotStore((s) => s.loadBotDetails);
  const updateBotProfile = useBotStore((s) => s.updateBotProfile);
  const saveAgentsDoc = useBotStore((s) => s.saveAgentsDoc);
  const updateBotPolicy = useBotStore((s) => s.updateBotPolicy);
  const deleteBot = useBotStore((s) => s.deleteBot);
  const resetBotSession = useSessionStore((s) => s.resetBotSession);

  const [section, setSection] = useState<BotSettingsSection>("identity");
  const [name, setName] = useState(bot.name);
  const [intro, setIntro] = useState(bot.intro ?? "");
  const [avatarDraft, setAvatarDraft] = useState(bot.avatar ?? "");
  const [clearAvatarFlag, setClearAvatarFlag] = useState(false);
  const [defaultModel, setDefaultModel] = useState(bot.defaultModel ?? "");
  const [customCwdDraft, setCustomCwdDraft] = useState(bot.customCwd ?? "");
  const [clearCustomCwdFlag, setClearCustomCwdFlag] = useState(false);
  const [folderPickerOpen, setFolderPickerOpen] = useState(false);
  const [enabledInSuper, setEnabledInSuper] = useState(bot.enabledInSuper ?? true);
  const [agentsDoc, setAgentsDoc] = useState("");
  const [agentsDocBaseline, setAgentsDocBaseline] = useState("");
  const [policy, setPolicy] = useState<HostBotPolicyDto | null>(null);
  const [detailsStatus, setDetailsStatus] = useState<"loading" | "ready" | "error">("loading");
  const [immediateStatus, setImmediateStatus] = useState<AutoSaveStatus>("idle");
  const [busy, setBusy] = useState(false);
  const [saveError, setSaveError] = useState<string | null>(null);
  const [confirmDelete, setConfirmDelete] = useState(false);
  const [deleting, setDeleting] = useState(false);
  const [confirmReset, setConfirmReset] = useState(false);
  const immediateTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const latestBotRef = useRef(bot);
  latestBotRef.current = bot;

  useEffect(() => {
    return () => {
      if (immediateTimerRef.current !== null) clearTimeout(immediateTimerRef.current);
    };
  }, []);

  const fetchDetails = useCallback(
    (targetBot: HostBotDto) => {
      if (!client) return;
      setDetailsStatus("loading");
      void loadBotDetails(client, targetBot.id)
        .then((res) => {
          const content = res.doc.content ?? "";
          setAgentsDoc(content);
          setAgentsDocBaseline(content);
          setPolicy(res.policy);
          if (typeof res.policy.superEnabled === "boolean") {
            setEnabledInSuper(res.policy.superEnabled);
          }
          setDetailsStatus("ready");
        })
        .catch(() => {
          setDetailsStatus("error");
        });
    },
    [client, loadBotDetails],
  );

  useEffect(() => {
    const currentBot = latestBotRef.current;
    setSection("identity");
    setName(currentBot.name);
    setIntro(currentBot.intro ?? "");
    setAvatarDraft(currentBot.avatar ?? "");
    setClearAvatarFlag(false);
    setDefaultModel(currentBot.defaultModel ?? "");
    setCustomCwdDraft(currentBot.customCwd ?? "");
    setClearCustomCwdFlag(false);
    setEnabledInSuper(currentBot.enabledInSuper ?? true);
    setSaveError(null);
    setImmediateStatus("idle");
    setPolicy(null);
    fetchDetails(currentBot);
  }, [bot.id, fetchDetails]);

  const runImmediateSave = useCallback(
    async (task: () => Promise<void>) => {
      if (!client) return;
      setSaveError(null);
      setImmediateStatus("saving");
      if (immediateTimerRef.current !== null) clearTimeout(immediateTimerRef.current);
      try {
        await task();
        setImmediateStatus("saved");
        immediateTimerRef.current = setTimeout(() => {
          setImmediateStatus((prev) => (prev === "saved" ? "idle" : prev));
        }, 1800);
      } catch (err) {
        setImmediateStatus("error");
        setSaveError(err instanceof Error ? err.message : "Failed to save settings");
      }
    },
    [client],
  );

  const profileAutoSave = useAutoSave({
    value: { name: name.trim(), intro: intro.trim() },
    serializedKey: `${name.trim()}\u0000${intro.trim()}`,
    baselineKey: `${bot.name.trim()}\u0000${(bot.intro ?? "").trim()}`,
    resetKey: bot.id,
    enabled: Boolean(client) && !deleting && detailsStatus === "ready" && name.trim().length > 0,
    debounceMs: 450,
    onSave: async (draft) => {
      if (!client) return;
      await updateBotProfile(client, bot.id, {
        name: draft.name,
        intro: draft.intro,
        clearIntro: !draft.intro,
      });
    },
  });

  const docAutoSave = useAutoSave({
    value: agentsDoc,
    serializedKey: agentsDoc,
    baselineKey: agentsDocBaseline,
    resetKey: bot.id,
    enabled: Boolean(client) && !deleting && detailsStatus === "ready",
    debounceMs: 500,
    onSave: async (content) => {
      if (!client) return;
      await saveAgentsDoc(client, bot.id, content);
      setAgentsDocBaseline(content);
    },
  });

  const persistPolicy = useCallback(
    (nextPolicy: HostBotPolicyDto, nextSuperEnabled: boolean = enabledInSuper) => {
      setPolicy(nextPolicy);
      if (!client) return;
      const hasPlugins =
        bot.isRemote ||
        (nextPolicy.availablePlugins?.length ?? 0) > 0 ||
        (nextPolicy.plugins?.length ?? 0) > 0;
      void runImmediateSave(() =>
        updateBotPolicy(client, bot.id, {
          allCapabilities: bot.isHome ? true : nextPolicy.allCapabilities,
          skills: nextPolicy.skills,
          ...(hasPlugins ? { plugins: nextPolicy.plugins ?? [] } : {}),
          mcpServers: nextPolicy.mcpServers,
          ...(nextPolicy.screenToolsSupported ? { screenTools: Boolean(nextPolicy.screenTools) } : {}),
          ...(nextPolicy.miniappToolsSupported ? { miniappTools: Boolean(nextPolicy.miniappTools) } : {}),
          ...(nextPolicy.browserToolsSupported ? { browserTools: Boolean(nextPolicy.browserTools) } : {}),
          memoryScope: nextPolicy.memoryScope,
          memoryDispatch: nextPolicy.memoryDispatch,
          superEnabled: nextSuperEnabled,
          disabledBaseTools: nextPolicy.disabledBaseTools ?? [],
        }).then(() => undefined),
      );
    },
    [bot.id, bot.isHome, bot.isRemote, client, enabledInSuper, runImmediateSave, updateBotPolicy],
  );

  const combinedStatus: AutoSaveStatus =
    immediateStatus === "error" || profileAutoSave.status === "error" || docAutoSave.status === "error"
      ? "error"
      : immediateStatus === "saving" || profileAutoSave.status === "saving" || docAutoSave.status === "saving"
        ? "saving"
        : immediateStatus === "saved" || profileAutoSave.status === "saved" || docAutoSave.status === "saved"
          ? "saved"
          : "idle";
  const combinedError = profileAutoSave.error || docAutoSave.error || saveError;

  const modelOptions = useMemo(() => {
    const opts = [{ value: "__inherit__", label: t("bot.modelInherit") }];
    for (const p of providers.filter((x) => x.configured)) {
      for (const m of p.models) {
        opts.push({ value: `${p.id}/${m.id}`, label: `${p.name} · ${m.displayName || m.id}` });
      }
    }
    return opts;
  }, [providers, t]);

  const navItems: Array<{
    id: BotSettingsSection;
    label: string;
    icon: ReactNode;
  }> = [
    {
      id: "identity",
      label: t("bot.navIdentity"),
      icon: <IconUser size={15} stroke={1.65} className="shrink-0 opacity-80" />,
    },
    {
      id: "instructions",
      label: t("bot.navInstructions"),
      icon: <BrandIcon name="file/plain" size={15} className="shrink-0 opacity-80" />,
    },
    {
      id: "capabilities",
      label: t("bot.navCapabilities"),
      icon: <BrandIcon name="ai/agent" size={15} className="shrink-0 opacity-80" />,
    },
  ];

  return (
    <div
      className="pi-mgmt-shell flex min-h-0 flex-1 flex-col overflow-hidden"
      style={{ background: "var(--pi-chrome)" }}
    >
      <header
        className="pi-workspace-header flex h-[48px] shrink-0 items-center justify-between gap-3 px-4"
        style={{ background: "var(--pi-chrome)" }}
      >
        <div className="flex min-w-0 items-center gap-2.5">
          <Button
            type="button"
            variant="ghost"
            size="sm"
            onClick={() => {
              void profileAutoSave.flush();
              void docAutoSave.flush();
              onBack();
            }}
          >
            <BrandIcon name="navigation/back" size={15} />
            <span>{t("common.back")}</span>
          </Button>
          <h1 className="truncate text-[13.5px] font-semibold" style={{ color: "var(--pi-ink)" }}>
            {name.trim() || bot.name}
          </h1>
        </div>

        <div className="flex shrink-0 items-center gap-2">
          <AutoSaveBadge status={combinedStatus} error={combinedError} />
          <Button
            type="button"
            variant="secondary"
            size="sm"
            disabled={busy}
            onClick={() => setConfirmReset(true)}
          >
            <BrandIcon name="action/retry" size={14} />
            <span>{t("bot.resetSession")}</span>
          </Button>
          {!bot.isHome &&
            (!bot.isRemote || (Boolean(bot.online) && Boolean(bot.capabilities?.includes("bot-manage")))) && (
            <Button
              type="button"
              variant="danger"
              size="sm"
              disabled={busy}
              onClick={() => setConfirmDelete(true)}
            >
              {t("bot.deleteBot")}
            </Button>
          )}
        </div>
      </header>

      <div className="flex min-h-0 flex-1 overflow-hidden">
        <aside
          className="pi-mgmt-nav hidden w-[200px] shrink-0 flex-col gap-1 overflow-y-auto px-2.5 pt-2 pb-4 sm:flex"
          style={{ background: "var(--pi-chrome)" }}
        >
          {navItems.map((item) => {
            const active = section === item.id;
            return (
              <button
                key={item.id}
                type="button"
                data-active={active ? "true" : "false"}
                onClick={() => setSection(item.id)}
                className="pi-mgmt-nav-item flex min-h-[34px] w-full items-center gap-2 px-2.5 py-1.5 text-[12.5px] font-medium transition-colors hover:bg-[var(--pi-hover)]"
                style={{
                  color: active ? "var(--pi-ink)" : "var(--pi-ink-secondary)",
                }}
              >
                {item.icon}
                <span className="truncate">{item.label}</span>
              </button>
            );
          })}
        </aside>

        <div
          className="flex min-w-0 flex-1 flex-col overflow-hidden sm:mr-2 sm:mb-2 sm:rounded-[12px]"
          style={{
            background: "var(--pi-canvas)",
            boxShadow: "var(--pi-canvas-shadow)",
          }}
        >
          <div
            className="flex shrink-0 items-center gap-1 overflow-x-auto px-4 py-2 sm:hidden"
            style={{ background: "var(--pi-chrome)" }}
          >
            {navItems.map((item) => {
              const active = section === item.id;
              return (
                <button
                  key={item.id}
                  type="button"
                  onClick={() => setSection(item.id)}
                  className="rounded-[8px] px-3 py-1 text-[12.5px] font-medium whitespace-nowrap"
                  style={{
                    background: active ? "var(--pi-surface)" : "transparent",
                    color: active ? "var(--pi-ink)" : "var(--pi-ink-secondary)",
                  }}
                >
                  {item.label}
                </button>
              );
            })}
          </div>

          <div className="min-h-0 flex-1 overflow-y-auto px-6 py-7">
            <div
              className={`mx-auto space-y-6 ${
                section === "capabilities" ? "max-w-[740px]" : "max-w-[680px]"
              }`}
            >
              {saveError && <NoticeBar tone="danger" message={saveError} />}

              {section === "identity" && (
                <div className="space-y-5">
                  <BotAvatarPicker
                    value={clearAvatarFlag ? null : avatarDraft || null}
                    fallbackName={name.trim() || bot.name}
                    isHome={bot.isHome}
                    isRemote={bot.isRemote}
                    dark={dark}
                    hasExplicitAvatar={Boolean(!clearAvatarFlag && avatarDraft)}
                    onChange={(nextAvatar) => {
                      setAvatarDraft(nextAvatar);
                      setClearAvatarFlag(false);
                      void runImmediateSave(() =>
                        updateBotProfile(client!, bot.id, { avatar: nextAvatar }),
                      );
                    }}
                    onReset={() => {
                      setAvatarDraft("");
                      setClearAvatarFlag(true);
                      void runImmediateSave(() =>
                        updateBotProfile(client!, bot.id, { clearAvatar: true }),
                      );
                    }}
                  />

                  <div className="space-y-1.5">
                    <label
                      htmlFor="bot-settings-name"
                      className="block text-[12.5px] font-medium"
                      style={{ color: "var(--pi-ink-secondary)" }}
                    >
                      {t("bot.nameLabel")}
                    </label>
                    <Input
                      id="bot-settings-name"
                      value={name}
                      onChange={(e) => setName(e.target.value)}
                      onBlur={() => void profileAutoSave.flush()}
                    />
                  </div>

                  <div className="space-y-1.5">
                    <label
                      htmlFor="bot-settings-intro"
                      className="block text-[12.5px] font-medium"
                      style={{ color: "var(--pi-ink-secondary)" }}
                    >
                      {t("bot.introLabel")}
                    </label>
                    <Input
                      id="bot-settings-intro"
                      value={intro}
                      onChange={(e) => setIntro(e.target.value)}
                      onBlur={() => void profileAutoSave.flush()}
                      placeholder={t("bot.introPlaceholder")}
                    />
                  </div>

                  {!bot.isRemote && (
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
                        onValueChange={(v) => {
                          const nextModel = v === "__inherit__" ? "" : v;
                          setDefaultModel(nextModel);
                          void runImmediateSave(() =>
                            updateBotProfile(client!, bot.id, {
                              defaultModel: nextModel || undefined,
                              updateDefaultModel: true,
                            }),
                          );
                        }}
                        options={modelOptions}
                        className="w-full"
                      />
                    </div>
                  )}

                  {(() => {
                    const remoteDev = bot.isRemote && bot.deviceId
                      ? relayDevices.find((d) => d.deviceId === bot.deviceId)
                      : null;
                    const canManageCwd =
                      !bot.isRemote ||
                      (Boolean(bot.online) &&
                        Boolean(bot.capabilities?.includes("bot-manage")) &&
                        Boolean(remoteDev?.capabilities.includes("device-fs")));
                    const activeCustomCwd = clearCustomCwdFlag ? "" : customCwdDraft;
                    return (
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
                              color: activeCustomCwd ? "var(--pi-ink)" : "var(--pi-ink-tertiary)",
                              border: "0.5px solid var(--pi-hairline)",
                              fontFamily: activeCustomCwd ? "var(--pi-font-mono)" : undefined,
                            }}
                          >
                            <span className="truncate">{activeCustomCwd || t("bot.cwdDefault")}</span>
                          </div>
                          <Button
                            type="button"
                            variant="secondary"
                            size="sm"
                            disabled={!canManageCwd}
                            onClick={() => setFolderPickerOpen(true)}
                          >
                            {t("bot.pickDir")}
                          </Button>
                          {activeCustomCwd && canManageCwd && (
                            <Button
                              type="button"
                              variant="ghost"
                              size="sm"
                              onClick={() => {
                                setCustomCwdDraft("");
                                setClearCustomCwdFlag(Boolean(bot.customCwd));
                                void runImmediateSave(() =>
                                  updateBotProfile(client!, bot.id, { clearCustomCwd: true }),
                                );
                              }}
                            >
                              {t("bot.cwdReset")}
                            </Button>
                          )}
                        </div>
                        {bot.isRemote && !canManageCwd && (
                          <p className="text-[11.5px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                            {t("bot.cwdRemoteUpgrade")}
                          </p>
                        )}
                      </div>
                    );
                  })()}

                  <div className="flex items-center justify-between gap-3">
                    <span className="text-[13.5px]" style={{ color: "var(--pi-ink)" }}>
                      {t("bot.superEnabled")}
                    </span>
                    <Switch
                      checked={enabledInSuper}
                      onCheckedChange={(checked) => {
                        setEnabledInSuper(checked);
                        void runImmediateSave(async () => {
                          await updateBotProfile(client!, bot.id, { enabledInSuper: checked });
                        });
                      }}
                    />
                  </div>
                </div>
              )}

              {section === "instructions" && (
                <div className="space-y-3">
                  {detailsStatus === "error" ? (
                    <NoticeBar
                      tone="danger"
                      message={t("bot.detailsLoadFailed")}
                      action={
                        <Button type="button" variant="secondary" size="sm" onClick={() => fetchDetails(bot)}>
                          {t("conn.retry")}
                        </Button>
                      }
                    />
                  ) : detailsStatus === "loading" ? (
                    <div className="py-10 text-center text-[13px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                      {t("common.loading")}
                    </div>
                  ) : (
                    <Textarea
                      rows={16}
                      value={agentsDoc}
                      onChange={(e) => setAgentsDoc(e.target.value)}
                      onBlur={() => void docAutoSave.flush()}
                      placeholder={t("bot.instructionsPlaceholder")}
                      style={{ fontFamily: "var(--pi-font-mono)" }}
                    />
                  )}
                </div>
              )}

              {section === "capabilities" && (
                <BotCapabilitiesPanel
                  bot={bot}
                  policy={policy}
                  detailsStatus={detailsStatus}
                  onChangePolicy={(nextPolicy) => persistPolicy(nextPolicy)}
                  onRetryDetails={() => fetchDetails(bot)}
                />
              )}
            </div>
          </div>
        </div>
      </div>

      <ConfirmDialog
        open={confirmReset}
        onOpenChange={setConfirmReset}
        title={t("bot.resetSessionTitle")}
        description={t("bot.resetSessionDesc", { name: bot.name })}
        confirmLabel={t("bot.resetSessionConfirm")}
        cancelLabel={t("common.cancel")}
        onConfirm={() => {
          if (!client) return;
          setConfirmReset(false);
          void resetBotSession(client, bot.id, locale);
        }}
      />

      <ConfirmDialog
        open={confirmDelete}
        onOpenChange={setConfirmDelete}
        title={t("bot.deleteBot")}
        description={t("bot.deleteBotDesc")}
        confirmLabel={t("common.delete")}
        cancelLabel={t("common.cancel")}
        danger
        onConfirm={() => {
          if (!client) return;
          setDeleting(true);
          setBusy(true);
          void deleteBot(client, bot.id)
            .then(() => {
              useSessionStore.getState().syncBots(useBotStore.getState().bots, locale, client);
              setConfirmDelete(false);
              onBack();
            })
            .catch((err) => {
              setDeleting(false);
              setSaveError(err instanceof Error ? err.message : "Failed to delete bot");
              setConfirmDelete(false);
            })
            .finally(() => setBusy(false));
        }}
      />

      <DeviceFolderPickerDialog
        open={folderPickerOpen}
        onOpenChange={setFolderPickerOpen}
        title={t("bot.cwdLabel")}
        lockedDeviceId={bot.isRemote && bot.deviceId ? bot.deviceId : "local"}
        initialDeviceId={bot.isRemote && bot.deviceId ? bot.deviceId : "local"}
        initialPath={(clearCustomCwdFlag ? "" : customCwdDraft) || (!bot.isRemote ? bot.cwd : "") || undefined}
        allowUnset
        onSelect={(picked) => {
          if (!picked) {
            setCustomCwdDraft("");
            setClearCustomCwdFlag(Boolean(bot.customCwd));
            void runImmediateSave(() =>
              updateBotProfile(client!, bot.id, { clearCustomCwd: true }),
            );
          } else {
            setCustomCwdDraft(picked.path);
            setClearCustomCwdFlag(false);
            void runImmediateSave(() =>
              updateBotProfile(client!, bot.id, { customCwd: picked.path }),
            );
          }
        }}
      />
    </div>
  );
}

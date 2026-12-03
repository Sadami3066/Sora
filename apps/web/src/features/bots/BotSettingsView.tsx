import { useCallback, useEffect, useMemo, useState } from "react";
import {
  IconArrowLeft,
  IconChevronDown,
  IconChevronRight,
  IconFileText,
  IconRefresh,
  IconSparkles,
  IconUser,
} from "@tabler/icons-react";
import type { HostBotDto, HostBotPolicyDto } from "../../api/types";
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
import { BotAvatarPicker } from "./BotAvatarPicker";
import {
  convertSelectionForMode,
  resolveEnabledCapabilities,
  toggleCapabilitySelection,
} from "./botPolicyHelpers";

type BotSettingsSection = "identity" | "instructions" | "capabilities";

const BASE_TOOL_GROUP_ORDER = ["web", "planning", "delivery", "platform"] as const;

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
  const [enabledInSuper, setEnabledInSuper] = useState(bot.enabledInSuper ?? true);
  const [agentsDoc, setAgentsDoc] = useState("");
  const [policy, setPolicy] = useState<HostBotPolicyDto | null>(null);
  const [detailsStatus, setDetailsStatus] = useState<"loading" | "ready" | "error">("loading");
  const [busy, setBusy] = useState(false);
  const [saveError, setSaveError] = useState<string | null>(null);
  const [confirmDelete, setConfirmDelete] = useState(false);
  const [confirmReset, setConfirmReset] = useState(false);
  const [baseToolsOpen, setBaseToolsOpen] = useState(false);

  const fetchDetails = useCallback(
    (targetBot: HostBotDto) => {
      if (!client) return;
      setDetailsStatus("loading");
      void loadBotDetails(client, targetBot.id)
        .then((res) => {
          setAgentsDoc(res.doc.content ?? "");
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
    setSection("identity");
    setName(bot.name);
    setIntro(bot.intro ?? "");
    setAvatarDraft(bot.avatar ?? "");
    setClearAvatarFlag(false);
    setDefaultModel(bot.defaultModel ?? "");
    setEnabledInSuper(bot.enabledInSuper ?? true);
    setSaveError(null);
    setBaseToolsOpen(false);
    setPolicy(null);
    fetchDetails(bot);
  }, [bot, fetchDetails]);

  const modelOptions = useMemo(() => {
    const opts = [{ value: "__inherit__", label: t("bot.modelInherit") }];
    for (const p of providers.filter((x) => x.configured)) {
      for (const m of p.models) {
        opts.push({ value: `${p.id}/${m.id}`, label: `${p.name} · ${m.displayName || m.id}` });
      }
    }
    return opts;
  }, [providers, t]);

  const scopeOptions = useMemo(
    () => [
      { value: "personal", label: t("bot.scopePersonal") },
      { value: "work_only", label: t("bot.scopeWorkOnly") },
      { value: "off", label: t("bot.scopeOff") },
    ],
    [t],
  );

  const navItems: Array<{
    id: BotSettingsSection;
    label: string;
    icon: typeof IconUser;
  }> = [
    { id: "identity", label: t("bot.navIdentity"), icon: IconUser },
    { id: "instructions", label: t("bot.navInstructions"), icon: IconFileText },
    { id: "capabilities", label: t("bot.navCapabilities"), icon: IconSparkles },
  ];

  const handleSave = async () => {
    if (!client || detailsStatus !== "ready" || busy) return;
    setBusy(true);
    setSaveError(null);
    try {
      await updateBotProfile(client, bot.id, {
        name: name.trim() || bot.name,
        intro: intro.trim(),
        clearIntro: !intro.trim(),
        ...(avatarDraft && avatarDraft !== (bot.avatar ?? "") ? { avatar: avatarDraft } : {}),
        ...(clearAvatarFlag ? { clearAvatar: true } : {}),
        defaultModel: defaultModel || undefined,
        updateDefaultModel: !bot.isRemote,
        enabledInSuper,
      });
      await saveAgentsDoc(client, bot.id, agentsDoc);
      if (policy) {
        const hasPlugins =
          bot.isRemote ||
          (policy.availablePlugins?.length ?? 0) > 0 ||
          (policy.plugins?.length ?? 0) > 0;
        await updateBotPolicy(client, bot.id, {
          allCapabilities: bot.isHome ? true : policy.allCapabilities,
          skills: policy.skills,
          ...(hasPlugins ? { plugins: policy.plugins ?? [] } : {}),
          mcpServers: policy.mcpServers,
          ...(policy.screenToolsSupported ? { screenTools: Boolean(policy.screenTools) } : {}),
          ...(policy.miniappToolsSupported ? { miniappTools: Boolean(policy.miniappTools) } : {}),
          ...(policy.browserToolsSupported ? { browserTools: Boolean(policy.browserTools) } : {}),
          memoryScope: policy.memoryScope,
          memoryDispatch: policy.memoryDispatch,
          superEnabled: enabledInSuper,
          disabledBaseTools: policy.disabledBaseTools ?? [],
        });
      }
      onBack();
    } catch (err) {
      setSaveError(err instanceof Error ? err.message : "Failed to save settings");
    } finally {
      setBusy(false);
    }
  };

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
          <Button type="button" variant="ghost" size="sm" onClick={onBack}>
            <IconArrowLeft size={15} stroke={1.8} />
            <span>{t("common.back")}</span>
          </Button>
          <h1 className="truncate text-[13.5px] font-semibold" style={{ color: "var(--pi-ink)" }}>
            {bot.name}
          </h1>
        </div>

        <div className="flex shrink-0 items-center gap-2">
          <Button
            type="button"
            variant="secondary"
            size="sm"
            disabled={busy}
            onClick={() => setConfirmReset(true)}
          >
            <IconRefresh size={14} stroke={1.8} />
            <span>{t("bot.resetSession")}</span>
          </Button>
          {!bot.isHome && !bot.isRemote && (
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
          <Button
            type="button"
            variant="primary"
            size="sm"
            disabled={busy || detailsStatus !== "ready"}
            onClick={() => void handleSave()}
          >
            {t("bot.save")}
          </Button>
        </div>
      </header>

      <div className="flex min-h-0 flex-1 overflow-hidden">
        <aside
          className="pi-mgmt-nav hidden w-[200px] shrink-0 flex-col gap-1 overflow-y-auto px-2.5 pt-2 pb-4 sm:flex"
          style={{ background: "var(--pi-chrome)" }}
        >
          {navItems.map((item) => {
            const Icon = item.icon;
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
                <Icon size={15} stroke={1.65} className="shrink-0 opacity-80" />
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
            <div className="mx-auto max-w-[680px] space-y-6">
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
                    }}
                    onReset={() => {
                      setAvatarDraft("");
                      setClearAvatarFlag(true);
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
                      placeholder={t("bot.instructionsPlaceholder")}
                      style={{ fontFamily: "var(--pi-font-mono)" }}
                    />
                  )}
                </div>
              )}

              {section === "capabilities" && (
                <div className="space-y-5">
                  {policy ? (
                    <>
                      <div className="space-y-1.5">
                        <div
                          className="block text-[12.5px] font-medium"
                          style={{ color: "var(--pi-ink-secondary)" }}
                        >
                          {t("bot.memoryScope")}
                        </div>
                        <Select
                          ariaLabel={t("bot.memoryScope")}
                          value={policy.memoryScope}
                          onValueChange={(v) => setPolicy({ ...policy, memoryScope: v })}
                          options={scopeOptions}
                          className="w-full"
                        />
                      </div>

                      <div className="flex items-center justify-between gap-3">
                        <span className="text-[13.5px]" style={{ color: "var(--pi-ink)" }}>
                          {t("bot.memoryDispatch")}
                        </span>
                        <Switch
                          checked={policy.memoryDispatch}
                          disabled={policy.memoryScope === "off"}
                          onCheckedChange={(checked) =>
                            setPolicy({ ...policy, memoryDispatch: checked })
                          }
                        />
                      </div>

                      <div className="flex items-center justify-between gap-3">
                        <span className="text-[13.5px]" style={{ color: "var(--pi-ink)" }}>
                          {t("bot.allCapabilities")}
                        </span>
                        <Switch
                          checked={bot.isHome ? true : policy.allCapabilities}
                          disabled={bot.isHome}
                          onCheckedChange={(checked) => {
                            const prevAll = bot.isHome ? true : policy.allCapabilities;
                            const pluginIds = (policy.availablePlugins ?? []).map((p) => p.id);
                            setPolicy({
                              ...policy,
                              allCapabilities: checked,
                              skills: convertSelectionForMode(
                                prevAll,
                                checked,
                                policy.availableSkills,
                                policy.skills,
                              ),
                              plugins: convertSelectionForMode(
                                prevAll,
                                checked,
                                pluginIds,
                                policy.plugins,
                              ),
                              mcpServers: convertSelectionForMode(
                                prevAll,
                                checked,
                                policy.availableMcpServers,
                                policy.mcpServers,
                              ),
                            });
                          }}
                        />
                      </div>

                      {((policy.availablePlugins?.length ?? 0) > 0 ||
                        policy.availableSkills.length > 0 ||
                        policy.availableMcpServers.length > 0) &&
                        (() => {
                          const effectiveAll = bot.isHome ? true : policy.allCapabilities;
                          const availablePlugins = policy.availablePlugins ?? [];
                          const pluginIds = availablePlugins.map((p) => p.id);
                          const enabledPlugins = resolveEnabledCapabilities(
                            effectiveAll,
                            pluginIds,
                            policy.plugins,
                          );
                          const enabledSkills = resolveEnabledCapabilities(
                            effectiveAll,
                            policy.availableSkills,
                            policy.skills,
                          );
                          const enabledMcp = resolveEnabledCapabilities(
                            effectiveAll,
                            policy.availableMcpServers,
                            policy.mcpServers,
                          );
                          return (
                            <div className="space-y-3.5 pt-1">
                              {availablePlugins.length > 0 && (
                                <div className="space-y-1.5">
                                  <div
                                    className="text-[12px] font-medium"
                                    style={{ color: "var(--pi-ink-secondary)" }}
                                  >
                                    {t("bot.allowedPlugins")}
                                  </div>
                                  <div className="flex flex-wrap gap-1.5">
                                    {availablePlugins.map((plg) => {
                                      const selected = enabledPlugins.has(plg.id);
                                      return (
                                        <button
                                          key={plg.id}
                                          type="button"
                                          onClick={() => {
                                            const next = toggleCapabilitySelection(
                                              effectiveAll,
                                              pluginIds,
                                              policy.plugins,
                                              plg.id,
                                            );
                                            setPolicy({ ...policy, plugins: next });
                                          }}
                                          className="rounded-[7px] px-2.5 py-1 text-[12px] transition-colors"
                                          style={{
                                            background: selected
                                              ? "var(--pi-accent-soft)"
                                              : "var(--pi-paper)",
                                            color: selected
                                              ? "var(--pi-accent)"
                                              : "var(--pi-ink-secondary)",
                                            border: "0.5px solid var(--pi-hairline)",
                                          }}
                                        >
                                          {plg.name}
                                        </button>
                                      );
                                    })}
                                  </div>
                                </div>
                              )}

                              {policy.availableSkills.length > 0 && (
                                <div className="space-y-1.5">
                                  <div
                                    className="text-[12px] font-medium"
                                    style={{ color: "var(--pi-ink-secondary)" }}
                                  >
                                    {t("bot.allowedSkills")}
                                  </div>
                                  <div className="flex flex-wrap gap-1.5">
                                    {policy.availableSkills.map((sk) => {
                                      const selected = enabledSkills.has(sk);
                                      return (
                                        <button
                                          key={sk}
                                          type="button"
                                          onClick={() => {
                                            const next = toggleCapabilitySelection(
                                              effectiveAll,
                                              policy.availableSkills,
                                              policy.skills,
                                              sk,
                                            );
                                            setPolicy({ ...policy, skills: next });
                                          }}
                                          className="rounded-[7px] px-2.5 py-1 text-[12px] transition-colors"
                                          style={{
                                            background: selected
                                              ? "var(--pi-accent-soft)"
                                              : "var(--pi-paper)",
                                            color: selected
                                              ? "var(--pi-accent)"
                                              : "var(--pi-ink-secondary)",
                                            border: "0.5px solid var(--pi-hairline)",
                                          }}
                                        >
                                          {sk}
                                        </button>
                                      );
                                    })}
                                  </div>
                                </div>
                              )}

                              {policy.availableMcpServers.length > 0 && (
                                <div className="space-y-1.5">
                                  <div
                                    className="text-[12px] font-medium"
                                    style={{ color: "var(--pi-ink-secondary)" }}
                                  >
                                    {t("bot.allowedMcp")}
                                  </div>
                                  <div className="flex flex-wrap gap-1.5">
                                    {policy.availableMcpServers.map((srv) => {
                                      const selected = enabledMcp.has(srv);
                                      return (
                                        <button
                                          key={srv}
                                          type="button"
                                          onClick={() => {
                                            const next = toggleCapabilitySelection(
                                              effectiveAll,
                                              policy.availableMcpServers,
                                              policy.mcpServers,
                                              srv,
                                            );
                                            setPolicy({ ...policy, mcpServers: next });
                                          }}
                                          className="rounded-[7px] px-2.5 py-1 text-[12px] transition-colors"
                                          style={{
                                            background: selected
                                              ? "var(--pi-accent-soft)"
                                              : "var(--pi-paper)",
                                            color: selected
                                              ? "var(--pi-accent)"
                                              : "var(--pi-ink-secondary)",
                                            border: "0.5px solid var(--pi-hairline)",
                                          }}
                                        >
                                          {srv}
                                        </button>
                                      );
                                    })}
                                  </div>
                                </div>
                              )}
                            </div>
                          );
                        })()}

                      {((policy.availableBaseTools?.length ?? 0) > 0 ||
                        policy.browserToolsSupported ||
                        policy.screenToolsSupported ||
                        policy.miniappToolsSupported) && (
                        <div className="space-y-3 pt-2">
                          <div
                            className="text-[12px] font-medium"
                            style={{ color: "var(--pi-ink-tertiary)" }}
                          >
                            {t("bot.toolsSection")}
                          </div>

                          {(policy.availableBaseTools?.length ?? 0) > 0 &&
                            (() => {
                              const allItems = policy.availableBaseTools ?? [];
                              const availableItems = allItems.filter((item) => item.available);
                              const disabledSet = new Set(policy.disabledBaseTools ?? []);
                              const enabledCount = availableItems.filter(
                                (item) => !disabledSet.has(item.id),
                              ).length;
                              const hasDisabled = availableItems.some((item) =>
                                disabledSet.has(item.id),
                              );
                              const summary =
                                availableItems.length === 0 || enabledCount >= availableItems.length
                                  ? t("bot.baseToolsAllOn")
                                  : t("bot.baseToolsRatio", {
                                      enabled: enabledCount,
                                      total: availableItems.length,
                                    });
                              const groups = BASE_TOOL_GROUP_ORDER.map((group) => ({
                                group,
                                items: allItems.filter((item) => item.group === group),
                              })).filter((entry) => entry.items.length > 0);
                              return (
                                <div className="space-y-2.5">
                                  <button
                                    type="button"
                                    aria-expanded={baseToolsOpen}
                                    onClick={() => setBaseToolsOpen((v) => !v)}
                                    className="flex min-h-[44px] w-full items-center justify-between gap-3 rounded-[10px] px-3.5 py-2 text-left transition-colors hover:bg-[var(--pi-hover)]"
                                    style={{
                                      background: "var(--pi-paper)",
                                      border: "0.5px solid var(--pi-hairline)",
                                    }}
                                  >
                                    <span
                                      className="text-[13.5px] font-medium"
                                      style={{ color: "var(--pi-ink)" }}
                                    >
                                      {t("bot.toolsBase")}
                                    </span>
                                    <span
                                      className="flex items-center gap-1.5 text-[12.5px]"
                                      style={{ color: "var(--pi-ink-tertiary)" }}
                                    >
                                      <span>{summary}</span>
                                      {baseToolsOpen ? (
                                        <IconChevronDown size={14} stroke={1.8} />
                                      ) : (
                                        <IconChevronRight size={14} stroke={1.8} />
                                      )}
                                    </span>
                                  </button>

                                  {baseToolsOpen && (
                                    <div className="space-y-3 pt-1">
                                      <div className="flex items-start justify-between gap-3">
                                        <p
                                          className="text-[12px] leading-relaxed"
                                          style={{ color: "var(--pi-ink-secondary)" }}
                                        >
                                          {t("bot.baseToolsCoreNote")}
                                        </p>
                                        {hasDisabled && (
                                          <Button
                                            type="button"
                                            variant="ghost"
                                            size="sm"
                                            onClick={() =>
                                              setPolicy({ ...policy, disabledBaseTools: [] })
                                            }
                                          >
                                            {t("bot.baseToolsEnableAll")}
                                          </Button>
                                        )}
                                      </div>

                                      {groups.map(({ group, items }) => (
                                        <div key={group} className="space-y-1.5">
                                          <div
                                            className="text-[11.5px] font-medium"
                                            style={{ color: "var(--pi-ink-tertiary)" }}
                                          >
                                            {t(
                                              `bot.baseToolsGroup.${group}` as Parameters<typeof t>[0],
                                            )}
                                          </div>
                                          <div
                                            className="divide-y rounded-[12px]"
                                            style={{
                                              background: "var(--pi-paper)",
                                              border: "0.5px solid var(--pi-hairline)",
                                              borderColor: "var(--pi-hairline)",
                                            }}
                                          >
                                            {items.map((item) => {
                                              const checked =
                                                item.available && !disabledSet.has(item.id);
                                              const subtitle =
                                                !item.available && item.id === "system_shell"
                                                  ? t("bot.toolsScreenPermission")
                                                  : t(
                                                      `bot.baseTool.${item.id}.desc` as Parameters<
                                                        typeof t
                                                      >[0],
                                                    );
                                              return (
                                                <div
                                                  key={item.id}
                                                  className="flex min-h-[46px] items-center justify-between gap-3 px-3.5 py-2"
                                                  style={{ borderColor: "var(--pi-hairline)" }}
                                                >
                                                  <div className="min-w-0 flex-1">
                                                    <div
                                                      className="text-[13px] font-medium"
                                                      style={{
                                                        color: item.available
                                                          ? "var(--pi-ink)"
                                                          : "var(--pi-ink-tertiary)",
                                                      }}
                                                    >
                                                      {t(
                                                        `bot.baseTool.${item.id}.title` as Parameters<
                                                          typeof t
                                                        >[0],
                                                      )}
                                                    </div>
                                                    <div
                                                      className="text-[11.5px]"
                                                      style={{ color: "var(--pi-ink-tertiary)" }}
                                                    >
                                                      {subtitle}
                                                    </div>
                                                  </div>
                                                  <Switch
                                                    checked={checked}
                                                    disabled={!item.available}
                                                    onCheckedChange={(nextChecked) => {
                                                      const next = new Set(
                                                        policy.disabledBaseTools ?? [],
                                                      );
                                                      if (nextChecked) {
                                                        next.delete(item.id);
                                                      } else {
                                                        next.add(item.id);
                                                      }
                                                      setPolicy({
                                                        ...policy,
                                                        disabledBaseTools: Array.from(next).sort(),
                                                      });
                                                    }}
                                                  />
                                                </div>
                                              );
                                            })}
                                          </div>
                                        </div>
                                      ))}
                                    </div>
                                  )}
                                </div>
                              );
                            })()}

                          {policy.browserToolsSupported && (
                            <div className="space-y-1">
                              <div className="flex items-center justify-between gap-3">
                                <span className="text-[13.5px]" style={{ color: "var(--pi-ink)" }}>
                                  {t("bot.toolsBrowser")}
                                </span>
                                <Switch
                                  checked={Boolean(policy.browserTools)}
                                  onCheckedChange={(checked) =>
                                    setPolicy({ ...policy, browserTools: checked })
                                  }
                                />
                              </div>
                              {policy.browserTools && policy.browserToolsReady === false && (
                                <p className="text-[12px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                                  {t("bot.toolsBrowserNotReady")}
                                </p>
                              )}
                            </div>
                          )}

                          {policy.screenToolsSupported && (
                            <div className="space-y-1">
                              <div className="flex items-center justify-between gap-3">
                                <span className="text-[13.5px]" style={{ color: "var(--pi-ink)" }}>
                                  {t("bot.toolsScreen")}
                                </span>
                                <Switch
                                  checked={Boolean(policy.screenTools)}
                                  onCheckedChange={(checked) =>
                                    setPolicy({ ...policy, screenTools: checked })
                                  }
                                />
                              </div>
                              {policy.screenTools && policy.screenToolsReady === false && (
                                <p className="text-[12px]" style={{ color: "var(--pi-danger)" }}>
                                  {t("bot.toolsScreenPermission")}
                                </p>
                              )}
                            </div>
                          )}

                          {policy.miniappToolsSupported && (
                            <div className="flex items-center justify-between gap-3">
                              <span className="text-[13.5px]" style={{ color: "var(--pi-ink)" }}>
                                {t("bot.toolsMiniapp")}
                              </span>
                              <Switch
                                checked={Boolean(policy.miniappTools)}
                                onCheckedChange={(checked) =>
                                  setPolicy({ ...policy, miniappTools: checked })
                                }
                              />
                            </div>
                          )}
                        </div>
                      )}
                    </>
                  ) : detailsStatus === "error" ? (
                    <NoticeBar
                      tone="danger"
                      message={t("bot.detailsLoadFailed")}
                      action={
                        <Button type="button" variant="secondary" size="sm" onClick={() => fetchDetails(bot)}>
                          {t("conn.retry")}
                        </Button>
                      }
                    />
                  ) : (
                    <div className="py-10 text-center text-[13px]" style={{ color: "var(--pi-ink-tertiary)" }}>
                      {t("common.loading")}
                    </div>
                  )}
                </div>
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
          void deleteBot(client, bot.id)
            .then(() => {
              useSessionStore.getState().syncBots(useBotStore.getState().bots, locale, client);
              setConfirmDelete(false);
              onBack();
            })
            .catch((err) => {
              setSaveError(err instanceof Error ? err.message : "Failed to delete bot");
              setConfirmDelete(false);
            });
        }}
      />
    </div>
  );
}

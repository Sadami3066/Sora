import { useEffect, useMemo, useState } from "react";
import { useI18n } from "../../i18n";
import { BOT_AVATAR_PRESETS, getBotPresetUrl } from "../../lib/botAvatarPresets";
import {
  FONT_STYLES,
  resolveThemePalette,
  THEME_PRESETS,
  type AppearanceMode,
  type FontStyleId,
  type ThemePresetDefinition,
} from "../../platform/theme";
import { useConnectionStore } from "../../stores/connectionStore";
import { useSettingsStore } from "../../stores/settingsStore";
import { Button, Select, Slider } from "../../ui";
import { BrandIcon } from "../shared/BrandAssets";

const ACCENT_SWATCHES = [
  "#2563EB",
  "#006AFF",
  "#7C3AED",
  "#0F766E",
  "#D97706",
  "#DC2626",
];

function ModePreviewCard({
  mode,
  selected,
  label,
  onClick,
}: {
  mode: AppearanceMode;
  selected: boolean;
  label: string;
  onClick: () => void;
}) {
  return (
    <button
      type="button"
      onClick={onClick}
      aria-pressed={selected}
      className="group flex flex-col items-center gap-1.5 outline-none"
    >
      <div
        className="relative h-[52px] w-[78px] overflow-hidden rounded-[10px] transition-all duration-150"
        style={{
          border: selected ? "2px solid var(--pi-accent)" : "1px solid var(--pi-hairline)",
          boxShadow: selected ? "0 0 0 2px var(--pi-accent-soft)" : "none",
        }}
      >
        {mode === "system" ? (
          <div className="flex h-full w-full">
            <div className="flex w-1/2 flex-col gap-1.5 bg-[#F7F7F5] p-2">
              <div className="h-1.5 w-6 rounded-full bg-[#18181B]/75" />
              <div className="h-1 w-8 rounded-full bg-[#18181B]/25" />
              <div className="mt-auto h-2 w-7 rounded bg-[#2563EB]/80" />
            </div>
            <div className="flex w-1/2 flex-col gap-1.5 bg-[#121216] p-2">
              <div className="h-1.5 w-6 rounded-full bg-[#F4F4F6]/80" />
              <div className="h-1 w-8 rounded-full bg-[#F4F4F6]/25" />
              <div className="mt-auto h-2 w-7 rounded bg-[#60A5FA]/80" />
            </div>
          </div>
        ) : mode === "light" ? (
          <div className="flex h-full w-full bg-[#F4F4F2]">
            <div className="w-[22px] border-r border-black/8 bg-[#ECECE8] p-1.5">
              <div className="h-1 w-2.5 rounded-full bg-black/25" />
              <div className="mt-1.5 h-1 w-3 rounded-full bg-black/15" />
            </div>
            <div className="flex flex-1 flex-col gap-1.5 bg-white p-2">
              <div className="h-1.5 w-8 rounded-full bg-[#18181B]/70" />
              <div className="h-1 w-10 rounded-full bg-[#18181B]/20" />
              <div className="mt-auto ml-auto h-2 w-6 rounded-full bg-[#2563EB]/85" />
            </div>
          </div>
        ) : (
          <div className="flex h-full w-full bg-[#09090B]">
            <div className="w-[22px] border-r border-white/10 bg-[#111115] p-1.5">
              <div className="h-1 w-2.5 rounded-full bg-white/30" />
              <div className="mt-1.5 h-1 w-3 rounded-full bg-white/15" />
            </div>
            <div className="flex flex-1 flex-col gap-1.5 bg-[#151519] p-2">
              <div className="h-1.5 w-8 rounded-full bg-white/75" />
              <div className="h-1 w-10 rounded-full bg-white/20" />
              <div className="mt-auto ml-auto h-2 w-6 rounded-full bg-[#60A5FA]/85" />
            </div>
          </div>
        )}
      </div>
      <span
        className="text-[11.5px] font-medium"
        style={{ color: selected ? "var(--pi-ink)" : "var(--pi-ink-tertiary)" }}
      >
        {label}
      </span>
    </button>
  );
}

function PresetMiniMotif({ id, dark }: { id: ThemePresetDefinition["id"]; dark: boolean }) {
  if (id === "minimal") return null;
  if (id === "pi") {
    return dark ? (
      <svg viewBox="0 0 120 56" preserveAspectRatio="xMidYMid slice" className="pointer-events-none absolute inset-0 h-full w-full">
        <defs>
          <radialGradient id="mp-sora-d1" cx="80%" cy="15%" r="60%">
            <stop offset="0%" stopColor="#38BDF8" stopOpacity="0.34" />
            <stop offset="100%" stopColor="#38BDF8" stopOpacity="0" />
          </radialGradient>
        </defs>
        <rect width="120" height="56" fill="url(#mp-sora-d1)" />
        <circle cx="24" cy="14" r="1.2" fill="#E0F2FE" />
        <circle cx="66" cy="10" r="1.5" fill="#E0F2FE" />
        <circle cx="96" cy="18" r="1.1" fill="#DCE8FF" />
      </svg>
    ) : (
      <svg viewBox="0 0 120 56" preserveAspectRatio="xMidYMin slice" className="pointer-events-none absolute inset-0 h-full w-full">
        <defs>
          <linearGradient id="mp-sora-l" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0%" stopColor="#C8E2FC" stopOpacity="0.65" />
            <stop offset="62%" stopColor="#FFFFFF" stopOpacity="0" />
          </linearGradient>
        </defs>
        <rect width="120" height="56" fill="url(#mp-sora-l)" />
        <path d="M-4 22 C8 13 22 11 32 15 C40 7 56 8 64 16 C72 13 84 15 90 22 Z" fill="#FFFFFF" fillOpacity="0.94" />
        <path d="M74 20 C84 12 98 11 108 16 C114 13 122 15 126 20 Z" fill="#FFFFFF" fillOpacity="0.90" />
      </svg>
    );
  }
  if (id === "oceanic") {
    return (
      <svg viewBox="0 0 120 56" preserveAspectRatio="xMidYMid slice" className="pointer-events-none absolute inset-0 h-full w-full">
        <path
          d="M-6 18 C24 10 48 26 78 16 C98 10 112 20 126 14 L126 0 L-6 0 Z"
          fill={dark ? "#2DD4BF" : "#5EEAD4"}
          fillOpacity={dark ? 0.24 : 0.32}
        />
        <path
          d="M-6 48 C26 40 56 54 90 45 C106 41 116 46 126 44 L126 58 L-6 58 Z"
          fill={dark ? "#0EA5E9" : "#7DD3FC"}
          fillOpacity={dark ? 0.24 : 0.28}
        />
        {dark && (
          <>
            <circle cx="30" cy="24" r="1.4" fill="#99F6E4" fillOpacity="0.85" />
            <circle cx="88" cy="20" r="1.3" fill="#5EEAD4" fillOpacity="0.85" />
          </>
        )}
      </svg>
    );
  }
  return (
    <svg viewBox="0 0 120 56" preserveAspectRatio="xMidYMax slice" className="pointer-events-none absolute inset-0 h-full w-full">
      <defs>
        <linearGradient id={dark ? "mp-tn-d" : "mp-tn-l"} x1="0" y1="1" x2="0" y2="0">
          <stop offset="0%" stopColor={dark ? "#BB9AF7" : "#818CF8"} stopOpacity={dark ? 0.32 : 0.16} />
          <stop offset="100%" stopColor={dark ? "#7AA2F7" : "#C7D2FE"} stopOpacity={dark ? 0.06 : 0.24} />
        </linearGradient>
      </defs>
      <rect width="120" height="56" fill={`url(#${dark ? "mp-tn-d" : "mp-tn-l"})`} />
      <path
        d="M0 56 L0 46 L14 46 L14 38 L26 38 L26 48 L44 48 L44 42 L58 42 L58 48 L76 48 L76 36 L88 36 L88 46 L96 46 L100 28 L104 46 L120 46 L120 56 Z"
        fill={dark ? "#0B0D18" : "#6366F1"}
        fillOpacity={dark ? 0.62 : 0.16}
      />
      {dark && <circle cx="100" cy="28" r="1.3" fill="#F7768E" />}
    </svg>
  );
}

function ThemePresetCard({
  preset,
  appearance,
  systemDark,
  selected,
  locale,
  onClick,
}: {
  preset: ThemePresetDefinition;
  appearance: AppearanceMode;
  systemDark: boolean;
  selected: boolean;
  locale: "zh-CN" | "en";
  onClick: () => void;
}) {
  const previewDark = preset.fixedMode
    ? preset.fixedMode === "dark"
    : appearance === "dark" || (appearance === "system" && systemDark);
  const p = previewDark ? preset.dark : preset.light;
  const title = locale === "en" ? preset.nameEn : preset.nameZh;
  const subtitle = locale === "en" ? preset.descEn : preset.descZh;
  const cardBorder = previewDark ? "rgba(255,255,255,0.12)" : "rgba(17,17,19,0.09)";

  return (
    <button
      type="button"
      onClick={onClick}
      aria-pressed={selected}
      className="group flex flex-col gap-2 rounded-[10px] p-2.5 text-left transition-[background-color,border-color,box-shadow,transform] duration-150 hover:bg-[var(--pi-hover)] motion-safe:active:scale-[0.985]"
      style={{
        background: selected ? "var(--pi-chrome)" : "transparent",
        border: selected ? "1.5px solid var(--pi-accent)" : "1px solid var(--pi-canvas-border)",
        boxShadow: selected ? "0 0 0 2px var(--pi-accent-soft)" : "none",
      }}
    >
      <div
        className="flex h-[68px] w-full overflow-hidden rounded-[7px] p-1.5"
        style={{ background: p.paper, border: `1px solid ${cardBorder}` }}
      >
        <div className="flex w-7 shrink-0 flex-col justify-between pr-1.5">
          <div className="space-y-1">
            <div className="h-1.5 w-4 rounded-[2px]" style={{ background: p.inkTertiary, opacity: 0.6 }} />
            <div className="h-1 w-5 rounded-[2px]" style={{ background: p.inkTertiary, opacity: 0.35 }} />
            <div className="h-1 w-3.5 rounded-[2px]" style={{ background: p.inkTertiary, opacity: 0.35 }} />
          </div>
          <div className="flex items-center gap-0.5">
            <span className="h-1.5 w-1.5 rounded-full" style={{ background: p.codeKeyword }} />
            <span className="h-1.5 w-1.5 rounded-full" style={{ background: p.codeFunction }} />
            <span className="h-1.5 w-1.5 rounded-full" style={{ background: p.codeString }} />
          </div>
        </div>
        <div
          className="relative flex min-w-0 flex-1 flex-col justify-between overflow-hidden rounded-[5px] p-1.5"
          style={{
            backgroundColor: p.surface,
            border: `1px solid ${cardBorder}`,
          }}
        >
          <PresetMiniMotif id={preset.id} dark={previewDark} />
          <div
            className="relative z-10 ml-auto h-2.5 w-9 rounded-[4px]"
            style={{ background: p.userBubble, border: `0.5px solid ${p.userBubbleBorder}` }}
          />
          <div className="relative z-10 space-y-1">
            <div className="h-1 w-10 rounded-[2px]" style={{ background: p.ink, opacity: 0.72 }} />
            <div className="h-1 w-7 rounded-[2px]" style={{ background: p.codeFunction, opacity: 0.75 }} />
          </div>
          <div className="relative z-10 flex items-center justify-between pt-0.5">
            <div className="h-1.5 w-6 rounded-[2px]" style={{ background: p.codeBackground }} />
            <div className="h-2.5 w-5 rounded-[3px]" style={{ background: p.accent }} />
          </div>
        </div>
      </div>

      <div className="flex items-center justify-between gap-1.5 px-0.5">
        <div className="min-w-0">
          <div
            className="truncate text-[12.5px] font-medium"
            style={{ color: selected ? "var(--pi-ink)" : "var(--pi-ink-secondary)" }}
          >
            {title}
          </div>
          <div className="truncate text-[11px]" style={{ color: "var(--pi-ink-tertiary)" }}>
            {subtitle}
          </div>
        </div>
        {selected && (
          <span
            className="flex h-4 w-4 shrink-0 items-center justify-center rounded-full"
            style={{ background: "var(--pi-accent)", color: "var(--pi-on-accent)" }}
          >
            <BrandIcon name="status/confirm" size={10.5} />
          </span>
        )}
      </div>
    </button>
  );
}

export function AppearanceSettings() {
  const { t, locale } = useI18n();
  const client = useConnectionStore((s) => s.client);

  const themePreset = useSettingsStore((s) => s.themePreset);
  const appearance = useSettingsStore((s) => s.appearance);
  const fontStyle = useSettingsStore((s) => s.fontStyle);
  const customAccent = useSettingsStore((s) => s.customAccent);
  const dark = useSettingsStore((s) => s.dark);
  const soraAvatarPresetId = useSettingsStore((s) => s.soraAvatarPresetId);
  const hostSettings = useSettingsStore((s) => s.hostSettings);

  const setThemePreset = useSettingsStore((s) => s.setThemePreset);
  const setAppearance = useSettingsStore((s) => s.setAppearance);
  const setFontStyle = useSettingsStore((s) => s.setFontStyle);
  const setCustomAccent = useSettingsStore((s) => s.setCustomAccent);
  const setSoraAvatarPresetId = useSettingsStore((s) => s.setSoraAvatarPresetId);
  const resetAppearance = useSettingsStore((s) => s.resetAppearance);
  const patchHostSettings = useSettingsStore((s) => s.patchHostSettings);

  const [fontScaleDraft, setFontScaleDraft] = useState(hostSettings?.chatFontScale ?? 100);

  useEffect(() => {
    if (hostSettings) {
      setFontScaleDraft(hostSettings.chatFontScale);
    }
  }, [hostSettings]);

  const systemDark =
    typeof window !== "undefined" &&
    Boolean(window.matchMedia?.("(prefers-color-scheme: dark)").matches);

  const activePreset = THEME_PRESETS[themePreset];
  const presetDefinitions = useMemo(
    () => Object.values(THEME_PRESETS) as ThemePresetDefinition[],
    [],
  );

  const fontOptions = useMemo(
    () =>
      FONT_STYLES.map((f) => ({
        value: f.id,
        label: locale === "en" ? f.nameEn : f.nameZh,
      })),
    [locale],
  );

  const activePalette = resolveThemePalette(themePreset, appearance);
  const effectiveHex = customAccent ?? activePalette.accent;

  return (
    <div data-ui-id="AppearanceSettings" className="space-y-7">
      <section className="space-y-1">
        <h3 className="pb-1.5 text-[11.5px] font-semibold" style={{ color: "var(--pi-ink-tertiary)" }}>
          {t("settings.sectionVisualStyle")}
        </h3>

        <div className="space-y-2">
          {!activePreset?.fixedMode && (
            <div className="flex flex-col justify-between gap-3 py-3.5 sm:flex-row sm:items-center">
              <div className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
                {t("settings.appearance")}
              </div>

              <div className="flex shrink-0 items-center gap-2.5">
                <ModePreviewCard
                  mode="system"
                  selected={appearance === "system"}
                  label={t("settings.appearanceSystem")}
                  onClick={() => setAppearance("system")}
                />
                <ModePreviewCard
                  mode="light"
                  selected={appearance === "light"}
                  label={t("settings.appearanceLight")}
                  onClick={() => setAppearance("light")}
                />
                <ModePreviewCard
                  mode="dark"
                  selected={appearance === "dark"}
                  label={t("settings.appearanceDark")}
                  onClick={() => setAppearance("dark")}
                />
              </div>
            </div>
          )}

          <div className="space-y-2.5 py-3.5">
            <div className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
              {t("settings.themePreset")}
            </div>

            <div className="grid grid-cols-2 gap-2.5">
              {presetDefinitions.map((preset) => (
                <ThemePresetCard
                  key={preset.id}
                  preset={preset}
                  appearance={appearance}
                  systemDark={systemDark}
                  selected={themePreset === preset.id}
                  locale={locale}
                  onClick={() => setThemePreset(preset.id)}
                />
              ))}
            </div>
          </div>

          <div className="flex flex-col justify-between gap-3 py-3.5 sm:flex-row sm:items-center">
            <div className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
              {t("settings.accentColor")}
            </div>

            <div className="flex flex-wrap items-center gap-2">
              <button
                type="button"
                onClick={() => setCustomAccent(null)}
                className="rounded-[6px] px-2.5 py-1 text-[11.5px] font-medium transition-colors"
                style={{
                  background: !customAccent ? "var(--pi-wash)" : "transparent",
                  color: !customAccent ? "var(--pi-ink)" : "var(--pi-ink-tertiary)",
                  border: "1px solid var(--pi-canvas-border)",
                }}
              >
                {t("settings.accentDefault")}
              </button>

              <div className="flex items-center gap-1.5">
                {ACCENT_SWATCHES.map((hex) => {
                  const selected = customAccent?.toLowerCase() === hex.toLowerCase();
                  return (
                    <button
                      key={hex}
                      type="button"
                      aria-label={hex}
                      title={hex}
                      onClick={() => setCustomAccent(hex)}
                      className="h-5 w-5 rounded-full transition-transform hover:scale-110"
                      style={{
                        background: hex,
                        boxShadow: selected
                          ? "0 0 0 2px var(--pi-surface), 0 0 0 3.5px var(--pi-ink)"
                          : "inset 0 0 0 1px rgba(0,0,0,0.12)",
                      }}
                    />
                  );
                })}
              </div>

              <label
                className="inline-flex h-7 cursor-pointer items-center gap-1.5 rounded-[6px] px-2 text-[11.5px]"
                style={{
                  background: "var(--pi-chrome)",
                  border: "1px solid var(--pi-canvas-border)",
                  color: "var(--pi-ink-secondary)",
                  fontFamily: "var(--pi-font-mono)",
                }}
              >
                <span
                  className="h-3.5 w-3.5 rounded-full"
                  style={{
                    background: effectiveHex,
                    border: "1px solid var(--pi-canvas-border)",
                  }}
                />
                <input
                  type="color"
                  value={effectiveHex}
                  onChange={(e) => setCustomAccent(e.target.value)}
                  className="sr-only"
                />
                <span>{effectiveHex.toUpperCase()}</span>
              </label>
            </div>
          </div>

          <div className="space-y-2.5 py-3.5">
            <div className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
              {t("settings.soraAppIcon")}
            </div>

            <div className="grid grid-cols-6 gap-2 sm:grid-cols-8">
              {BOT_AVATAR_PRESETS.map((preset) => {
                const selected = soraAvatarPresetId === preset.id;
                const label = locale === "en" ? preset.labelEn : preset.labelZh;
                return (
                  <button
                    key={preset.id}
                    type="button"
                    aria-label={label}
                    aria-pressed={selected}
                    title={label}
                    onClick={() => setSoraAvatarPresetId(preset.id)}
                    className="flex h-11 w-full items-center justify-center rounded-[12px] transition-transform duration-150 hover:scale-[1.06] active:scale-[0.96]"
                    style={{
                      background: selected ? "var(--pi-accent-soft)" : "transparent",
                      boxShadow: selected
                        ? "inset 0 0 0 1.5px var(--pi-accent)"
                        : "inset 0 0 0 1px var(--pi-hairline)",
                    }}
                  >
                    <img
                      src={getBotPresetUrl(preset.id, dark)}
                      alt={label}
                      width={34}
                      height={34}
                      draggable={false}
                      className="h-[34px] w-[34px] rounded-[26%] object-cover"
                      style={{ border: dark ? undefined : "0.5px solid var(--pi-hairline)" }}
                    />
                  </button>
                );
              })}
            </div>
          </div>
        </div>
      </section>

      <section className="space-y-1">
        <h3 className="pb-1.5 text-[11.5px] font-semibold" style={{ color: "var(--pi-ink-tertiary)" }}>
          {t("settings.sectionTypography")}
        </h3>

        <div className="space-y-2">
          <div className="flex flex-col justify-between gap-2.5 py-3 sm:flex-row sm:items-center">
            <div className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
              {t("settings.fontStyle")}
            </div>

            <Select
              value={fontStyle}
              onValueChange={(v) => setFontStyle(v as FontStyleId)}
              options={fontOptions}
              className="w-[176px]"
            />
          </div>

          {hostSettings && (
            <div className="space-y-2.5 py-3">
              <div className="flex items-center justify-between gap-3">
                <div className="text-[13.5px] font-medium" style={{ color: "var(--pi-ink)" }}>
                  {t("settings.chatFontScale")}
                </div>
                <span
                  className="shrink-0 text-[12.5px] font-semibold tabular-nums"
                  style={{ color: "var(--pi-ink-secondary)" }}
                >
                  {fontScaleDraft}%
                </span>
              </div>
              <Slider
                value={fontScaleDraft}
                min={85}
                max={140}
                step={5}
                ariaLabel={t("settings.chatFontScale")}
                onValueChange={(val) => {
                  setFontScaleDraft(val);
                  if (typeof document !== "undefined") {
                    document.documentElement.style.setProperty("--pi-chat-scale", String(val / 100));
                  }
                }}
                onValueCommit={(val) => {
                  if (client) void patchHostSettings(client, { chatFontScale: val });
                }}
              />
            </div>
          )}
        </div>
      </section>

      <div className="flex justify-end pt-2">
        <Button
          variant="ghost"
          size="sm"
          onClick={() => {
            resetAppearance();
            if (client && hostSettings && hostSettings.chatFontScale !== 100) {
              setFontScaleDraft(100);
              void patchHostSettings(client, { chatFontScale: 100 });
            }
          }}
        >
          {t("settings.resetAppearance")}
        </Button>
      </div>
    </div>
  );
}

import { syncNativeThemeAppearance } from "./bridge";

export type ThemePresetId = "minimal" | "pi" | "oceanic" | "tokyo-night";
export type AppearanceMode = "system" | "light" | "dark";
export type FontStyleId = "manrope" | "open-runde" | "lora" | "fredoka" | "system";

export interface SoraColorPalette {
  dark: boolean;
  paper: string;
  surface: string;
  raised: string;
  ink: string;
  inkSecondary: string;
  inkTertiary: string;
  accent: string;
  accentPressed: string;
  onAccent: string;
  accentSoft: string;
  userBubble: string;
  userBubbleBorder: string;
  danger: string;
  onDanger: string;
  success: string;
  warning: string;
  hairline: string;
  wash: string;
  composer: string;
  scrim: string;
  codeBackground: string;
  inlineCodeBackground: string;
  codeKeyword: string;
  codeString: string;
  codeComment: string;
  codeNumber: string;
  codeFunction: string;
  codeType: string;
}

export interface ThemePresetDefinition {
  id: ThemePresetId;
  nameZh: string;
  nameEn: string;
  descZh: string;
  descEn: string;
  fixedMode?: "light" | "dark";
  light: SoraColorPalette;
  dark: SoraColorPalette;
}

// 1. Sora — 白云 (Pure Cumulus Cloudscape Light — ZERO yellow) & 星空 (Celestial Starfield Dark)
const LIGHT_PI: SoraColorPalette = {
  dark: false,
  paper: "#F2F6FB",
  surface: "#FFFFFF",
  raised: "#FFFFFF",
  ink: "#141A24",
  inkSecondary: "#444F63",
  inkTertiary: "#5A667A",
  accent: "#2563EB",
  accentPressed: "#1D4ED8",
  onAccent: "#FFFFFF",
  accentSoft: "#EAF2FF",
  userBubble: "#F1F5FA",
  userBubbleBorder: "#DFE7F2",
  danger: "#C22B3B",
  onDanger: "#FFFFFF",
  success: "#166D49",
  warning: "#9B500B",
  hairline: "#E1E8F2",
  wash: "#E6EEF7",
  composer: "#FFFFFF",
  scrim: "rgba(20, 26, 36, 0.24)",
  codeBackground: "#F1F5FA",
  inlineCodeBackground: "#E8EFF8",
  codeKeyword: "#5B3EC4",
  codeString: "#166D49",
  codeComment: "#566276",
  codeNumber: "#9B500B",
  codeFunction: "#2563EB",
  codeType: "#0E748C",
};

const DARK_PI: SoraColorPalette = {
  dark: true,
  paper: "#070B18",
  surface: "#0E1529",
  raised: "#16203B",
  ink: "#EEF4FF",
  inkSecondary: "#BAC8E6",
  inkTertiary: "#8A9BC2",
  accent: "#7CC8FF",
  accentPressed: "#9BD6FF",
  onAccent: "#071124",
  accentSoft: "#1A294B",
  userBubble: "#172342",
  userBubbleBorder: "#263864",
  danger: "#FB7B8E",
  onDanger: "#1A080C",
  success: "#5FE3A6",
  warning: "#FBC359",
  hairline: "#1F2D4E",
  wash: "#233359",
  composer: "#111A31",
  scrim: "rgba(3, 6, 16, 0.68)",
  codeBackground: "#0A1021",
  inlineCodeBackground: "#1A2544",
  codeKeyword: "#C4B5FD",
  codeString: "#7CE8B4",
  codeComment: "#8A9BC2",
  codeNumber: "#FBC359",
  codeFunction: "#7CC8FF",
  codeType: "#67E8F9",
};

// 2. Minimal — Pure Architectural Monochrome Light & Dark
const LIGHT_MINIMAL: SoraColorPalette = {
  dark: false,
  paper: "#F2F3F5",
  surface: "#FFFFFF",
  raised: "#FFFFFF",
  ink: "#141416",
  inkSecondary: "#45474F",
  inkTertiary: "#5C5E66",
  accent: "#18181B",
  accentPressed: "#2E2E34",
  onAccent: "#FFFFFF",
  accentSoft: "#E6E8EC",
  userBubble: "#EAECEF",
  userBubbleBorder: "#E2E4E9",
  danger: "#BE2B3B",
  onDanger: "#FFFFFF",
  success: "#166C49",
  warning: "#9A510B",
  hairline: "#E4E6EB",
  wash: "#E8EAEE",
  composer: "#FFFFFF",
  scrim: "rgba(20, 20, 22, 0.24)",
  codeBackground: "#F2F2F4",
  inlineCodeBackground: "#EAEAEF",
  codeKeyword: "#3F3F46",
  codeString: "#1E6B4B",
  codeComment: "#5E5E66",
  codeNumber: "#8A4B12",
  codeFunction: "#18181B",
  codeType: "#334155",
};

const DARK_MINIMAL: SoraColorPalette = {
  dark: true,
  paper: "#0B0B0E",
  surface: "#121216",
  raised: "#1B1B22",
  ink: "#F4F4F6",
  inkSecondary: "#B8B8C2",
  inkTertiary: "#8D8D99",
  accent: "#E4E4EA",
  accentPressed: "#FFFFFF",
  onAccent: "#111114",
  accentSoft: "#25252C",
  userBubble: "#22222A",
  userBubbleBorder: "#2E2E38",
  danger: "#F87171",
  onDanger: "#1A0808",
  success: "#5FE0A2",
  warning: "#F4C152",
  hairline: "#27272E",
  wash: "#282830",
  composer: "#1A1A21",
  scrim: "rgba(5, 5, 7, 0.72)",
  codeBackground: "#101013",
  inlineCodeBackground: "#232329",
  codeKeyword: "#D4D4DC",
  codeString: "#8BE2B6",
  codeComment: "#8E8E9A",
  codeNumber: "#F4C152",
  codeFunction: "#F4F4F6",
  codeType: "#A1A1B0",
};

// 3. Oceanic — 晴海潮汐 (Sunlit Sea-Glass Reef) & 深海微光 (Bioluminescent Abyss)
const LIGHT_OCEANIC: SoraColorPalette = {
  dark: false,
  paper: "#EAF4F5",
  surface: "#FAFEFE",
  raised: "#FFFFFF",
  ink: "#0D252C",
  inkSecondary: "#30535D",
  inkTertiary: "#486872",
  accent: "#097682",
  accentPressed: "#075F69",
  onAccent: "#FFFFFF",
  accentSoft: "#DAF1F1",
  userBubble: "#E7F4F4",
  userBubbleBorder: "#CBE6E7",
  danger: "#C22E3D",
  onDanger: "#FFFFFF",
  success: "#126F53",
  warning: "#9B530C",
  hairline: "#CFE3E5",
  wash: "#DCECEC",
  composer: "#FFFFFF",
  scrim: "rgba(13, 32, 38, 0.28)",
  codeBackground: "#E9F3F4",
  inlineCodeBackground: "#DFECEE",
  codeKeyword: "#5D48B8",
  codeString: "#147255",
  codeComment: "#476670",
  codeNumber: "#9E5610",
  codeFunction: "#0B6D88",
  codeType: "#097682",
};

const DARK_OCEANIC: SoraColorPalette = {
  dark: true,
  paper: "#07151D",
  surface: "#0C1F2A",
  raised: "#132C3A",
  ink: "#E6F5F7",
  inkSecondary: "#A5C9D4",
  inkTertiary: "#7CA4B2",
  accent: "#3CD6C9",
  accentPressed: "#63E4D8",
  onAccent: "#04191D",
  accentSoft: "#123842",
  userBubble: "#112A38",
  userBubbleBorder: "#1E4357",
  danger: "#FB7885",
  onDanger: "#1A080A",
  success: "#5CE0A8",
  warning: "#F5C45E",
  hairline: "#1A3848",
  wash: "#1C3D4F",
  composer: "#0E2431",
  scrim: "rgba(3, 11, 16, 0.72)",
  codeBackground: "#091A24",
  inlineCodeBackground: "#153242",
  codeKeyword: "#A7B8FF",
  codeString: "#6CE6B4",
  codeComment: "#7FA7B5",
  codeNumber: "#F5C45E",
  codeFunction: "#63C5FF",
  codeType: "#3CD6C9",
};

// 4. Tokyo Night — 东京晴昼 (Tokyo Urban Mist) & 东京雨夜 (Tokyo Neon Midnight)
const LIGHT_TOKYO_NIGHT: SoraColorPalette = {
  dark: false,
  paper: "#ECEEF8",
  surface: "#FAFBFD",
  raised: "#FFFFFF",
  ink: "#1C213B",
  inkSecondary: "#434C70",
  inkTertiary: "#586286",
  accent: "#4B4CE6",
  accentPressed: "#3B3CC4",
  onAccent: "#FFFFFF",
  accentSoft: "#E6E8FD",
  userBubble: "#EBEEF9",
  userBubbleBorder: "#D6DBF3",
  danger: "#C42F49",
  onDanger: "#FFFFFF",
  success: "#1E6F50",
  warning: "#97540B",
  hairline: "#D6DBEE",
  wash: "#E1E4F4",
  composer: "#FFFFFF",
  scrim: "rgba(26, 31, 51, 0.30)",
  codeBackground: "#EBEEF9",
  inlineCodeBackground: "#E0E4F5",
  codeKeyword: "#7C3AED",
  codeString: "#237059",
  codeComment: "#566084",
  codeNumber: "#AD5808",
  codeFunction: "#3956CC",
  codeType: "#0A7396",
};

const DARK_TOKYO_NIGHT: SoraColorPalette = {
  dark: true,
  paper: "#13141F",
  surface: "#1A1B2A",
  raised: "#23263B",
  ink: "#D8E0FA",
  inkSecondary: "#A9B3D9",
  inkTertiary: "#848FB8",
  accent: "#8AA8FF",
  accentPressed: "#A4BCFF",
  onAccent: "#0F1222",
  accentSoft: "#262D4D",
  userBubble: "#22263C",
  userBubbleBorder: "#33395A",
  danger: "#F7768E",
  onDanger: "#1A0A0E",
  success: "#9ECE6A",
  warning: "#E0AF68",
  hairline: "#2A2F47",
  wash: "#313654",
  composer: "#1E2133",
  scrim: "rgba(9, 10, 20, 0.72)",
  codeBackground: "#11121C",
  inlineCodeBackground: "#252940",
  codeKeyword: "#BB9AF7",
  codeString: "#9ECE6A",
  codeComment: "#828DB5",
  codeNumber: "#FF9E64",
  codeFunction: "#7AA2F7",
  codeType: "#2AC3DE",
};

export const THEME_PRESETS: Record<ThemePresetId, ThemePresetDefinition> = {
  minimal: {
    id: "minimal",
    nameZh: "Minimal",
    nameEn: "Minimal",
    descZh: "纯粹黑白纸墨",
    descEn: "Pure monochrome ink",
    light: LIGHT_MINIMAL,
    dark: DARK_MINIMAL,
  },
  pi: {
    id: "pi",
    nameZh: "Sora",
    nameEn: "Sora",
    descZh: "白云晴空与星空",
    descEn: "Cloudscape & Starfield",
    light: LIGHT_PI,
    dark: DARK_PI,
  },
  oceanic: {
    id: "oceanic",
    nameZh: "Oceanic",
    nameEn: "Oceanic",
    descZh: "晴海潮汐与深海微光",
    descEn: "Coastal tide & deep sea",
    light: LIGHT_OCEANIC,
    dark: DARK_OCEANIC,
  },
  "tokyo-night": {
    id: "tokyo-night",
    nameZh: "Tokyo Night",
    nameEn: "Tokyo Night",
    descZh: "东京晴昼与霓虹雨夜",
    descEn: "Tokyo skyline & neon night",
    light: LIGHT_TOKYO_NIGHT,
    dark: DARK_TOKYO_NIGHT,
  },
};

const LEGACY_PRESET_MAP: Record<string, ThemePresetId> = {
  "classic-blue": "tokyo-night",
  "night-owl": "oceanic",
};

export function normalizeThemePresetId(raw: string | null | undefined): ThemePresetId {
  if (!raw) return "minimal";
  if (raw in THEME_PRESETS) return raw as ThemePresetId;
  return LEGACY_PRESET_MAP[raw] ?? "minimal";
}

export const FONT_STYLES: Array<{
  id: FontStyleId;
  nameZh: string;
  nameEn: string;
  stack: string;
}> = [
  {
    id: "manrope",
    nameZh: "Manrope",
    nameEn: "Manrope",
    stack: '"Manrope", "PingFang SC", "Noto Sans CJK SC", "Microsoft YaHei", sans-serif',
  },
  {
    id: "open-runde",
    nameZh: "Open Runde",
    nameEn: "Open Runde",
    stack: '"Open Runde", "PingFang SC", "Noto Sans CJK SC", "Microsoft YaHei", sans-serif',
  },
  {
    id: "lora",
    nameZh: "Lora",
    nameEn: "Lora",
    stack: '"Lora", "Songti SC", "Noto Serif CJK SC", Georgia, serif',
  },
  {
    id: "fredoka",
    nameZh: "Fredoka",
    nameEn: "Fredoka",
    stack: '"Fredoka", "PingFang SC", "Noto Sans CJK SC", sans-serif',
  },
  {
    id: "system",
    nameZh: "跟随系统",
    nameEn: "System",
    stack: 'system-ui, -apple-system, "PingFang SC", "Noto Sans CJK SC", sans-serif',
  },
];

export function resolveThemePalette(
  preset: ThemePresetId,
  appearance: AppearanceMode,
): SoraColorPalette {
  const def = THEME_PRESETS[normalizeThemePresetId(preset)] ?? THEME_PRESETS.minimal;
  if (def.fixedMode === "light") return def.light;
  if (def.fixedMode === "dark") return def.dark;
  const prefersDark =
    typeof window !== "undefined" &&
    window.matchMedia?.("(prefers-color-scheme: dark)").matches;
  const dark = appearance === "system" ? prefersDark : appearance === "dark";
  return dark ? def.dark : def.light;
}

function parseHexColor(hex: string): [number, number, number] | null {
  const clean = hex.trim();
  if (!/^#[0-9a-fA-F]{6}$/.test(clean)) return null;
  return [
    parseInt(clean.slice(1, 3), 16),
    parseInt(clean.slice(3, 5), 16),
    parseInt(clean.slice(5, 7), 16),
  ];
}

function relativeLuminance(r: number, g: number, b: number): number {
  const norm = [r, g, b].map((c) => {
    const s = c / 255;
    return s <= 0.03928 ? s / 12.92 : ((s + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * norm[0] + 0.7152 * norm[1] + 0.0722 * norm[2];
}

function adjustChannel(c: number, delta: number): string {
  return Math.max(0, Math.min(255, Math.round(c + delta)))
    .toString(16)
    .padStart(2, "0");
}

function deriveAccentTokens(hex: string, dark: boolean): {
  accent: string;
  accentPressed: string;
  onAccent: string;
  accentSoft: string;
} | null {
  const rgb = parseHexColor(hex);
  if (!rgb) return null;
  const [r, g, b] = rgb;
  const lum = relativeLuminance(r, g, b);
  const delta = dark ? 22 : -22;
  return {
    accent: hex.trim(),
    accentPressed: `#${adjustChannel(r, delta)}${adjustChannel(g, delta)}${adjustChannel(b, delta)}`,
    onAccent: lum > 0.42 ? "#111113" : "#FFFFFF",
    accentSoft: `color-mix(in oklab, ${hex.trim()} ${dark ? 22 : 14}%, transparent)`,
  };
}

export function applyThemeTokens(
  preset: ThemePresetId,
  appearance: AppearanceMode,
  font: FontStyleId,
  customAccent?: string | null,
): boolean {
  const palette = resolveThemePalette(preset, appearance);
  const dark = palette.dark;
  if (typeof document === "undefined") return dark;

  const accentOverride = customAccent ? deriveAccentTokens(customAccent, dark) : null;
  const resolvedAccent = accentOverride?.accent ?? palette.accent;
  const userBubble = accentOverride
    ? `color-mix(in oklab, ${resolvedAccent} ${dark ? 16 : 9}%, ${palette.surface})`
    : palette.userBubble;
  const userBubbleBorder = accentOverride
    ? `color-mix(in oklab, ${resolvedAccent} ${dark ? 28 : 20}%, ${palette.surface})`
    : palette.userBubbleBorder;
  const root = document.documentElement;
  const presetId = normalizeThemePresetId(preset);
  root.classList.toggle("pi-dark", dark);
  root.dataset.themePreset = presetId;
  root.style.colorScheme = dark ? "dark" : "light";

  const canvasBg = dark
    ? `color-mix(in oklab, ${palette.surface} 55%, ${palette.paper})`
    : presetId === "minimal"
      ? "#F8F9FB"
      : `color-mix(in oklab, ${palette.surface} 72%, ${palette.paper})`;

  const vars: Record<string, string> = {
    "--pi-chrome": palette.paper,
    "--pi-canvas": canvasBg,
    "--pi-canvas-border": dark
      ? "rgba(255, 255, 255, 0.065)"
      : `color-mix(in oklab, ${palette.ink} 5.5%, transparent)`,
    "--pi-canvas-shadow": dark
      ? "0 1px 0 rgba(255, 255, 255, 0.04) inset, 0 10px 30px -14px rgba(0, 0, 0, 0.58)"
      : "0 1px 3px rgba(15, 23, 42, 0.03), 0 10px 28px -14px rgba(15, 23, 42, 0.07)",
    "--pi-bubble-bg": dark ? palette.raised : palette.surface,
    "--pi-border-subtle": dark ? "rgba(255, 255, 255, 0.065)" : "rgba(15, 23, 42, 0.055)",
    "--pi-border-focus": dark ? "rgba(255, 255, 255, 0.16)" : "rgba(15, 23, 42, 0.14)",
    "--pi-bubble-shadow": dark
      ? "0 1px 2px rgba(0, 0, 0, 0.28), 0 6px 18px -10px rgba(0, 0, 0, 0.45)"
      : "0 1px 2px rgba(15, 23, 42, 0.03), 0 4px 12px -4px rgba(15, 23, 42, 0.05)",
    "--pi-card-shadow": dark
      ? "0 1px 2px rgba(0, 0, 0, 0.30), 0 8px 20px -12px rgba(0, 0, 0, 0.48)"
      : "0 1px 2px rgba(15, 23, 42, 0.03), 0 4px 14px -6px rgba(15, 23, 42, 0.06)",
    "--pi-pill-shadow": dark
      ? "0 1px 3px rgba(0, 0, 0, 0.36)"
      : "0 1px 3px rgba(15, 23, 42, 0.06), 0 1px 1px rgba(15, 23, 42, 0.03)",
    "--pi-input-bg": dark ? "rgba(255, 255, 255, 0.045)" : palette.surface,
    "--pi-input-shadow": dark
      ? "inset 0 1px 0 rgba(255, 255, 255, 0.03)"
      : "0 1px 2px rgba(15, 23, 42, 0.03)",
    "--pi-input-focus-shadow": dark
      ? "0 4px 16px -6px rgba(0, 0, 0, 0.52), 0 0 0 1px rgba(255, 255, 255, 0.12)"
      : "0 4px 16px -6px rgba(15, 23, 42, 0.10), 0 1px 3px rgba(15, 23, 42, 0.05)",
    "--pi-focus-ring": dark
      ? `color-mix(in oklab, ${resolvedAccent} 78%, #ffffff)`
      : `color-mix(in oklab, ${resolvedAccent} 82%, transparent)`,
    "--pi-scrollbar-thumb": dark ? "rgba(255, 255, 255, 0.22)" : "rgba(17, 17, 19, 0.22)",
    "--pi-skeleton": dark ? "rgba(255, 255, 255, 0.065)" : "rgba(17, 17, 19, 0.06)",
    "--pi-skeleton-shine": dark ? "rgba(255, 255, 255, 0.13)" : "rgba(17, 17, 19, 0.12)",
    "--pi-paper": palette.paper,
    "--pi-surface": palette.surface,
    "--pi-raised": palette.raised,
    "--pi-ink": palette.ink,
    "--pi-ink-secondary": palette.inkSecondary,
    "--pi-ink-tertiary": palette.inkTertiary,
    "--pi-accent": resolvedAccent,
    "--pi-accent-pressed": accentOverride?.accentPressed ?? palette.accentPressed,
    "--pi-on-accent": accentOverride?.onAccent ?? palette.onAccent,
    "--pi-accent-soft": accentOverride?.accentSoft ?? palette.accentSoft,
    "--pi-user-bubble": userBubble,
    "--pi-user-bubble-border": userBubbleBorder,
    "--pi-danger": palette.danger,
    "--pi-on-danger": palette.onDanger,
    "--pi-success": palette.success,
    "--pi-warning": palette.warning,
    "--pi-hairline": palette.hairline,
    "--pi-wash": palette.wash,
    "--pi-hover": dark ? "rgba(255,255,255,0.065)" : "rgba(0,0,0,0.04)",
    "--pi-composer": palette.composer,
    "--pi-scrim": palette.scrim,
    "--pi-surface-rim": dark ? "rgba(255,255,255,0.09)" : `${palette.hairline}B0`,
    "--pi-composer-shadow": dark
      ? "0 12px 32px -12px rgba(0, 0, 0, 0.56), 0 2px 6px rgba(0, 0, 0, 0.30)"
      : "0 6px 22px -8px rgba(15, 23, 42, 0.08), 0 2px 6px rgba(15, 23, 42, 0.03)",
    "--pi-composer-focus-shadow": dark
      ? "0 16px 38px -10px rgba(0, 0, 0, 0.68), 0 3px 10px rgba(0, 0, 0, 0.36)"
      : "0 12px 32px -8px rgba(15, 23, 42, 0.12), 0 3px 8px rgba(15, 23, 42, 0.04)",
    "--pi-popover-shadow": dark
      ? "0 20px 48px -14px rgba(0, 0, 0, 0.74), 0 2px 8px rgba(0, 0, 0, 0.42)"
      : "0 18px 42px -12px rgba(11, 18, 32, 0.16), 0 2px 8px rgba(11, 18, 32, 0.06)",
    "--pi-code-bg": palette.codeBackground,
    "--pi-inline-code-bg": palette.inlineCodeBackground,
    "--pi-code-keyword": palette.codeKeyword,
    "--pi-code-string": palette.codeString,
    "--pi-code-comment": palette.codeComment,
    "--pi-code-number": palette.codeNumber,
    "--pi-code-function": palette.codeFunction,
    "--pi-code-type": palette.codeType,
    "--pi-font-sans": FONT_STYLES.find((f) => f.id === font)?.stack ?? FONT_STYLES[0].stack,
  };

  for (const [k, v] of Object.entries(vars)) {
    root.style.setProperty(k, v);
  }
  void syncNativeThemeAppearance(dark, palette.paper, palette.ink);
  return dark;
}

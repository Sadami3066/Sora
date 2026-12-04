export type BotAvatarPresetId =
  | "01-star"
  | "02-cloud"
  | "03-star2"
  | "04-cute"
  | "05-terminal"
  | "06-bird"
  | "07-balloon"
  | "08-evil"
  | "09-leaf"
  | "10-lunar"
  | "11-solar"
  | "12-aurora"
  | "13-lightning"
  | "14-meteor"
  | "15-rainbow"
  | "16-snow";

export const DEFAULT_SORA_AVATAR_PRESET_ID: BotAvatarPresetId = "01-star";

export interface BotAvatarPreset {
  id: BotAvatarPresetId;
  labelZh: string;
  labelEn: string;
}

export const BOT_AVATAR_PRESETS: readonly BotAvatarPreset[] = [
  { id: "01-star", labelZh: "星辰", labelEn: "Star" },
  { id: "02-cloud", labelZh: "云朵", labelEn: "Cloud" },
  { id: "03-star2", labelZh: "星光", labelEn: "Starlight" },
  { id: "04-cute", labelZh: "萌芽", labelEn: "Cute" },
  { id: "05-terminal", labelZh: "终端", labelEn: "Terminal" },
  { id: "06-bird", labelZh: "青鸟", labelEn: "Bird" },
  { id: "07-balloon", labelZh: "气球", labelEn: "Balloon" },
  { id: "08-evil", labelZh: "恶魔", labelEn: "Evil" },
  { id: "09-leaf", labelZh: "绿叶", labelEn: "Leaf" },
  { id: "10-lunar", labelZh: "新月", labelEn: "Lunar" },
  { id: "11-solar", labelZh: "晴日", labelEn: "Solar" },
  { id: "12-aurora", labelZh: "极光", labelEn: "Aurora" },
  { id: "13-lightning", labelZh: "闪电", labelEn: "Lightning" },
  { id: "14-meteor", labelZh: "流星", labelEn: "Meteor" },
  { id: "15-rainbow", labelZh: "彩虹", labelEn: "Rainbow" },
  { id: "16-snow", labelZh: "雪花", labelEn: "Snow" },
] as const;

const PRESET_ID_SET = new Set<string>(BOT_AVATAR_PRESETS.map((p) => p.id));

const LEGACY_PRESET_REMAP: Record<string, BotAvatarPresetId> = {
  "01-cloud": "02-cloud",
  "02-star": "01-star",
  "03-house": "04-cute",
  "04-moon": "10-lunar",
  "05-raindrop": "16-snow",
  "06-flower": "15-rainbow",
  "07-heart": "08-evil",
  "08-umbrella": "07-balloon",
  "09-bell": "13-lightning",
  "10-sailboat": "06-bird",
  "11-balloon": "07-balloon",
  "12-leaf": "09-leaf",
};

// Exact FNV-1a 32-bit hashes of the 32 bundled 192x192 dual-theme PNG data URLs
// (both dark `astra` and light `aether` variants) so saved avatars stay
// compatible with Host/Relay AvatarCodec while remaining theme-aware on web/desktop/android.
const PRESET_DATA_URL_HASH_TO_ID: Record<string, BotAvatarPresetId> = {
  "0c42c292": "01-star",
  "dddc65d8": "01-star",
  "f75dd26e": "02-cloud",
  "cee522a0": "02-cloud",
  "4a8d4648": "03-star2",
  "2df974f9": "03-star2",
  "92dba694": "04-cute",
  "cef4bce2": "04-cute",
  "838a1df4": "05-terminal",
  "2dbc1d3d": "05-terminal",
  "1198e451": "06-bird",
  "39aeb946": "06-bird",
  "1f3ec08d": "07-balloon",
  "d5c2781a": "07-balloon",
  "2278c780": "08-evil",
  "7147ab0a": "08-evil",
  "bb0a3604": "09-leaf",
  "298a17b0": "09-leaf",
  "bb40fcfc": "10-lunar",
  "4c15a74d": "10-lunar",
  "6f8c418c": "11-solar",
  "d0c59ee4": "11-solar",
  "0af21158": "12-aurora",
  "f6622ecc": "12-aurora",
  "56c9081b": "13-lightning",
  "3b3b1991": "13-lightning",
  "495bd686": "14-meteor",
  "47abf47a": "14-meteor",
  "0c61df30": "15-rainbow",
  "f206ebbc": "15-rainbow",
  "64e9db93": "16-snow",
  "2300cae2": "16-snow",
};

function fnv1a32(input: string): number {
  let h = 0x811c9dc5;
  for (let i = 0; i < input.length; i++) {
    h ^= input.charCodeAt(i);
    h = Math.imul(h, 16777619);
  }
  return h >>> 0;
}

export function fnv1aHex(input: string): string {
  return fnv1a32(input).toString(16).padStart(8, "0");
}

function normalizeBaseUrl(): string {
  const base = import.meta.env?.BASE_URL ?? "/";
  return base.endsWith("/") ? base : `${base}/`;
}

export function normalizeSoraAvatarPresetId(id?: string | null): BotAvatarPresetId {
  const clean = id?.trim() ?? "";
  if (PRESET_ID_SET.has(clean)) return clean as BotAvatarPresetId;
  return LEGACY_PRESET_REMAP[clean] ?? DEFAULT_SORA_AVATAR_PRESET_ID;
}

export function getBotPresetUrl(id: BotAvatarPresetId, dark: boolean): string {
  const variant = dark ? "astra" : "aether";
  return `${normalizeBaseUrl()}bots/${id}-${variant}.png`;
}

export function defaultBotAvatarPresetId(name: string, isHome?: boolean): BotAvatarPresetId {
  if (isHome) return "02-cloud";
  const idx = fnv1a32(name.trim() || "bot") % BOT_AVATAR_PRESETS.length;
  return BOT_AVATAR_PRESETS[idx]!.id;
}

export function detectBotAvatarPresetId(avatar?: string | null): BotAvatarPresetId | null {
  const clean = avatar?.trim();
  if (!clean) return null;
  if (clean.startsWith("preset:")) {
    const id = clean.slice("preset:".length);
    if (PRESET_ID_SET.has(id)) return id as BotAvatarPresetId;
    return LEGACY_PRESET_REMAP[id] ?? null;
  }
  const urlMatch = clean.match(/(?:^|\/)bots\/(\d{2}-[a-z0-9]+)-(?:aether|astra)\.png(?:$|\?)/i);
  if (urlMatch) {
    const rawId = urlMatch[1]!.toLowerCase();
    if (PRESET_ID_SET.has(rawId)) return rawId as BotAvatarPresetId;
    return LEGACY_PRESET_REMAP[rawId] ?? null;
  }
  if (clean.startsWith("data:image/png;base64,")) {
    const matched = PRESET_DATA_URL_HASH_TO_ID[fnv1aHex(clean)];
    if (matched) return matched;
  }
  return null;
}

const presetDataUrlCache = new Map<string, Promise<string | null>>();

export function loadBotPresetDataUrl(
  id: BotAvatarPresetId,
  dark: boolean,
): Promise<string | null> {
  const key = `${id}:${dark ? "astra" : "aether"}`;
  const existing = presetDataUrlCache.get(key);
  if (existing) return existing;

  const task = (async () => {
    try {
      const res = await fetch(getBotPresetUrl(id, dark));
      if (!res.ok) return null;
      const blob = await res.blob();
      return await new Promise<string | null>((resolve) => {
        const reader = new FileReader();
        reader.onload = () => {
          const result = typeof reader.result === "string" ? reader.result : "";
          resolve(result.startsWith("data:image/") ? result : null);
        };
        reader.onerror = () => resolve(null);
        reader.readAsDataURL(blob);
      });
    } catch {
      return null;
    }
  })();

  presetDataUrlCache.set(key, task);
  void task.then((res) => {
    if (!res) presetDataUrlCache.delete(key);
  });
  return task;
}

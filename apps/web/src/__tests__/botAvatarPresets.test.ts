import fs from "node:fs";
import path from "node:path";
import { describe, expect, it } from "vitest";
import {
  BOT_AVATAR_PRESETS,
  DEFAULT_SORA_AVATAR_PRESET_ID,
  defaultBotAvatarPresetId,
  detectBotAvatarPresetId,
  getBotPresetUrl,
  normalizeSoraAvatarPresetId,
} from "../lib/botAvatarPresets";

const BOTS_PUBLIC_DIR = path.resolve(__dirname, "../../public/bots");

describe("botAvatarPresets", () => {
  it("bundles all 16 light/dark PNGs within Host AvatarCodec limits and round-trips preset detection", () => {
    expect(BOT_AVATAR_PRESETS).toHaveLength(16);
    expect(DEFAULT_SORA_AVATAR_PRESET_ID).toBe("01-star");

    for (const preset of BOT_AVATAR_PRESETS) {
      for (const variant of ["aether", "astra"] as const) {
        const filePath = path.join(BOTS_PUBLIC_DIR, `${preset.id}-${variant}.png`);
        expect(fs.existsSync(filePath), `missing ${filePath}`).toBe(true);
        const bytes = fs.readFileSync(filePath);
        const dataUrl = `data:image/png;base64,${bytes.toString("base64")}`;
        // Must stay under Host AvatarCodec.MAX_AVATAR_DATA_URL_CHARS (48,000)
        expect(dataUrl.length).toBeLessThanOrEqual(48_000);
        // Exact data URL must map back to the preset ID for theme-aware rendering
        expect(detectBotAvatarPresetId(dataUrl)).toBe(preset.id);
        expect(detectBotAvatarPresetId(getBotPresetUrl(preset.id, variant === "astra"))).toBe(
          preset.id,
        );
      }
    }
  });

  it("assigns cloud preset to home bot, deterministic presets to other bots, and remaps legacy IDs", () => {
    expect(defaultBotAvatarPresetId("Sora", true)).toBe("02-cloud");
    const first = defaultBotAvatarPresetId("Code Reviewer", false);
    const second = defaultBotAvatarPresetId("Code Reviewer", false);
    expect(first).toBe(second);
    expect(BOT_AVATAR_PRESETS.some((p) => p.id === first)).toBe(true);
    expect(detectBotAvatarPresetId("preset:03-house")).toBe("04-cute");
    expect(normalizeSoraAvatarPresetId("02-star")).toBe("01-star");
    expect(detectBotAvatarPresetId("data:image/png;base64,not-a-preset")).toBeNull();
    expect(detectBotAvatarPresetId(null)).toBeNull();
  });
});

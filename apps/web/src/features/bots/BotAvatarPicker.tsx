import { useRef, useState } from "react";
import { useI18n } from "../../i18n";
import { resizeImageToDataUrl } from "../../lib/avatar";
import {
  BOT_AVATAR_PRESETS,
  type BotAvatarPresetId,
  defaultBotAvatarPresetId,
  detectBotAvatarPresetId,
  getBotPresetUrl,
  loadBotPresetDataUrl,
} from "../../lib/botAvatarPresets";
import { Button } from "../../ui";
import { BotAvatar } from "../shared/BrandAssets";

export function BotAvatarPicker({
  value,
  fallbackName,
  isHome,
  isRemote,
  dark,
  hasExplicitAvatar,
  onChange,
  onReset,
}: {
  value: string | null;
  fallbackName: string;
  isHome?: boolean;
  isRemote?: boolean;
  dark: boolean;
  hasExplicitAvatar: boolean;
  onChange: (nextAvatar: string) => void;
  onReset?: () => void;
}) {
  const { t, locale } = useI18n();
  const inputRef = useRef<HTMLInputElement | null>(null);
  const [loadingPreset, setLoadingPreset] = useState<BotAvatarPresetId | null>(null);

  const detectedPreset = detectBotAvatarPresetId(value);
  const activePresetId: BotAvatarPresetId | null =
    detectedPreset ?? (!hasExplicitAvatar ? defaultBotAvatarPresetId(fallbackName, isHome) : null);

  const handleSelectPreset = async (presetId: BotAvatarPresetId) => {
    setLoadingPreset(presetId);
    try {
      const dataUrl = await loadBotPresetDataUrl(presetId, dark);
      if (dataUrl) {
        onChange(dataUrl);
      }
    } finally {
      setLoadingPreset((prev) => (prev === presetId ? null : prev));
    }
  };

  return (
    <div className="space-y-3">
      <div className="flex items-center gap-3.5">
        <BotAvatar
          avatar={value}
          name={fallbackName}
          isHome={isHome}
          isRemote={isRemote}
          dark={dark}
          size={52}
        />
        <div className="space-y-1.5">
          <div className="text-[12.5px] font-medium" style={{ color: "var(--pi-ink-secondary)" }}>
            {t("bot.avatarLabel")}
          </div>
          <div className="flex items-center gap-2">
            <input
              ref={inputRef}
              type="file"
              accept="image/png,image/jpeg,image/webp,image/gif"
              className="hidden"
              onChange={async (e) => {
                const file = e.target.files?.[0];
                e.target.value = "";
                if (!file) return;
                const resized = await resizeImageToDataUrl(file);
                if (resized) {
                  onChange(resized);
                }
              }}
            />
            <Button
              type="button"
              variant="secondary"
              size="sm"
              onClick={() => inputRef.current?.click()}
            >
              {t("bot.avatarUpload")}
            </Button>
            {hasExplicitAvatar && onReset && (
              <Button type="button" variant="ghost" size="sm" onClick={onReset}>
                {t("bot.avatarReset")}
              </Button>
            )}
          </div>
        </div>
      </div>

      <div className="space-y-2">
        <div className="text-[12px]" style={{ color: "var(--pi-ink-tertiary)" }}>
          {t("bot.avatarPresets")}
        </div>
        <div className="grid grid-cols-6 gap-2 sm:grid-cols-8">
          {BOT_AVATAR_PRESETS.map((preset) => {
            const selected = activePresetId === preset.id;
            const busy = loadingPreset === preset.id;
            const label = locale === "zh-CN" ? preset.labelZh : preset.labelEn;
            return (
              <button
                key={preset.id}
                type="button"
                aria-label={label}
                aria-pressed={selected}
                title={label}
                disabled={busy}
                onClick={() => void handleSelectPreset(preset.id)}
                className="group relative flex h-12 w-full items-center justify-center rounded-[12px] transition-[transform,background-color,opacity] duration-150 hover:scale-[1.06] hover:bg-[var(--pi-hover)] active:scale-[0.96] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--pi-accent)] disabled:opacity-60"
                style={{
                  background: selected ? "var(--pi-accent-soft)" : "transparent",
                  boxShadow: selected
                    ? "inset 0 0 0 1.5px var(--pi-accent)"
                    : "inset 0 0 0 1px transparent",
                }}
              >
                <img
                  src={getBotPresetUrl(preset.id, dark)}
                  alt={label}
                  width={40}
                  height={40}
                  draggable={false}
                  className="h-[40px] w-[40px] rounded-[26%] object-cover"
                  style={{ border: dark ? undefined : "0.5px solid var(--pi-hairline)" }}
                />
              </button>
            );
          })}
        </div>
      </div>
    </div>
  );
}

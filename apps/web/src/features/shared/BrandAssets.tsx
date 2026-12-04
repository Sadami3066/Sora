import { type CSSProperties, useEffect, useState } from "react";
import {
  IconBrandApple,
  IconBrandWindows,
  IconDeviceDesktop,
  IconDeviceMobile,
} from "@tabler/icons-react";
import {
  defaultBotAvatarPresetId,
  detectBotAvatarPresetId,
  getBotPresetUrl,
} from "../../lib/botAvatarPresets";
import { useSettingsStore } from "../../stores/settingsStore";

export type DeviceOsKind = "macos" | "windows" | "linux" | "android" | "ios" | "desktop";

export function resolveDeviceOsKind(
  platform?: string | null,
  capabilities?: string[] | null,
): DeviceOsKind {
  const capOs = (capabilities ?? [])
    .find((c) => c.toLowerCase().startsWith("os:"))
    ?.slice(3)
    .trim()
    .toLowerCase();
  const raw = (capOs || platform || "").trim().toLowerCase();
  if (raw.includes("mac") || raw.includes("darwin") || raw.includes("apple")) return "macos";
  if (raw.includes("win")) return "windows";
  if (raw.includes("android")) return "android";
  if (raw.includes("ios") || raw.includes("iphone") || raw.includes("ipad")) return "ios";
  if (raw.includes("linux")) return "linux";
  return "desktop";
}

export function DevicePlatformIcon({
  platform,
  capabilities,
  size = 13.5,
  className = "",
  style,
}: {
  platform?: string | null;
  capabilities?: string[] | null;
  size?: number;
  className?: string;
  style?: CSSProperties;
}) {
  const kind = resolveDeviceOsKind(platform, capabilities);
  if (kind === "macos") {
    return <IconBrandApple size={size} stroke={1.75} className={`shrink-0 ${className}`} style={style} />;
  }
  if (kind === "windows") {
    return <IconBrandWindows size={size} stroke={1.75} className={`shrink-0 ${className}`} style={style} />;
  }
  if (kind === "android" || kind === "ios") {
    return <IconDeviceMobile size={size} stroke={1.75} className={`shrink-0 ${className}`} style={style} />;
  }
  return <IconDeviceDesktop size={size} stroke={1.75} className={`shrink-0 ${className}`} style={style} />;
}

const SVG_ICONS = new Set([
  "action/eye",
  "action/pen",
  "action/quote",
  "action/select_all",
  "navigation/arrow_up",
  "navigation/chevron_down",
  "navigation/chevron_right",
  "system/calendar",
  "system/desktop",
  "system/theme",
]);

export type MascotMood = "wave" | "thinking" | "waiting" | "done" | "alert" | "confused";

/**
 * Sora Brand Mark — Transparent Sora Star emblem (adapts to light/dark themes).
 */
export function PiBrandMark({
  size = 24,
  dark,
  className = "",
}: {
  size?: number;
  dark: boolean;
  className?: string;
}) {
  const soraAvatarPresetId = useSettingsStore((s) => s.soraAvatarPresetId);
  const [failed, setFailed] = useState(false);
  const src = getBotPresetUrl(soraAvatarPresetId, dark);

  useEffect(() => {
    setFailed(false);
  }, [src]);

  if (!failed) {
    return (
      <img
        src={src}
        alt="Sora"
        width={size}
        height={size}
        draggable={false}
        onError={() => setFailed(true)}
        className={`shrink-0 rounded-[26%] object-cover select-none ${className}`}
        style={{
          width: size,
          height: size,
          border: dark ? undefined : "0.5px solid var(--pi-hairline)",
        }}
      />
    );
  }

  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 28 28"
      fill="none"
      aria-label="Sora"
      className={`shrink-0 select-none ${className}`}
      style={{ width: size, height: size, color: "var(--pi-accent)" }}
    >
      <path
        d="M14 2.8c.9 0 1.7.5 2.1 1.3l2.2 4.4 4.8.7c1.9.3 2.6 2.6 1.3 3.9l-3.5 3.4.8 4.8c.3 1.9-1.6 3.3-3.3 2.4L14 21.4l-4.4 2.3c-1.7.9-3.6-.5-3.3-2.4l.8-4.8-3.5-3.4c-1.3-1.3-.6-3.6 1.3-3.9l4.8-.7 2.2-4.4c.4-.8 1.2-1.3 2.1-1.3Z"
        fill="currentColor"
        opacity="0.88"
      />
      <rect x="10.2" y="13.5" width="2.6" height="1.2" rx="0.6" transform="rotate(-12 10.2 13.5)" fill="var(--pi-canvas)" />
      <rect x="15.2" y="12.5" width="2.6" height="1.2" rx="0.6" transform="rotate(-12 15.2 12.5)" fill="var(--pi-canvas)" />
    </svg>
  );
}

/**
 * Muse Dots-inspired 3-star breathing activity glyph.
 */
export function PiActivityIcon({
  size = 16,
  dark: _dark,
  className = "",
}: {
  size?: number;
  dark: boolean;
  className?: string;
}) {
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 20 20"
      fill="none"
      aria-hidden="true"
      className={`shrink-0 select-none ${className}`}
      style={{ width: size, height: size, color: "var(--pi-accent)" }}
    >
      <circle
        cx="10"
        cy="5"
        r="1.9"
        fill="currentColor"
        className="pi-dot-breathe"
        style={{ animationDelay: "0s" }}
      />
      <circle
        cx="5.4"
        cy="13.2"
        r="1.75"
        fill="currentColor"
        className="pi-dot-breathe"
        style={{ animationDelay: "0.32s" }}
      />
      <circle
        cx="14.6"
        cy="13.2"
        r="1.75"
        fill="currentColor"
        className="pi-dot-breathe"
        style={{ animationDelay: "0.64s" }}
      />
    </svg>
  );
}

/**
 * Sora Hero Emblem — transparent Star mascot (adapts to light/dark themes).
 */
export function PiMascot({
  mood,
  size = 52,
  dark,
  className = "",
}: {
  mood: MascotMood;
  size?: number;
  dark: boolean;
  className?: string;
}) {
  const soraAvatarPresetId = useSettingsStore((s) => s.soraAvatarPresetId);
  const [failed, setFailed] = useState(false);
  const src = getBotPresetUrl(soraAvatarPresetId, dark);
  const isActive = mood === "thinking" || mood === "waiting";
  const accentColor = mood === "alert" ? "var(--pi-warning)" : "var(--pi-accent)";

  useEffect(() => {
    setFailed(false);
  }, [src]);

  if (!failed) {
    return (
      <img
        src={src}
        alt="Sora"
        width={size}
        height={size}
        draggable={false}
        onError={() => setFailed(true)}
        className={`shrink-0 rounded-[26%] object-cover select-none ${isActive ? "pi-dot-breathe" : ""} ${className}`}
        style={{
          width: size,
          height: size,
          border: dark ? undefined : "0.5px solid var(--pi-hairline)",
        }}
      />
    );
  }

  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 64 64"
      fill="none"
      aria-hidden="true"
      className={`shrink-0 select-none ${className}`}
      style={{ width: size, height: size, color: accentColor }}
    >
      <path
        d="M32 6.5c2 0 3.8 1.1 4.7 2.9l5 10.1 11 1.6c4.3.6 6 5.9 2.9 8.9l-8 7.8 1.9 11c.7 4.3-3.8 7.6-7.6 5.5L32 49.1l-9.9 5.2c-3.8 2.1-8.3-1.2-7.6-5.5l1.9-11-8-7.8c-3.1-3-1.4-8.3 2.9-8.9l11-1.6 5-10.1c.9-1.8 2.7-2.9 4.7-2.9Z"
        fill="currentColor"
        opacity="0.86"
        className={isActive ? "pi-dot-breathe" : undefined}
      />
      <rect x="23.5" y="31" width="6" height="2.6" rx="1.3" transform="rotate(-12 23.5 31)" fill="var(--pi-canvas)" />
      <rect x="34.5" y="28.7" width="6" height="2.6" rx="1.3" transform="rotate(-12 34.5 28.7)" fill="var(--pi-canvas)" />
    </svg>
  );
}

export function BrandIcon({
  name,
  size = 16,
  className = "",
  style,
}: {
  name: string;
  size?: number;
  className?: string;
  style?: CSSProperties;
}) {
  const ext = SVG_ICONS.has(name) ? "svg" : "png";
  const maskUrl = `url("/icons/${name}.${ext}")`;
  return (
    <span
      aria-hidden="true"
      className={`inline-block shrink-0 select-none ${className}`}
      style={{
        width: size,
        height: size,
        backgroundColor: "currentColor",
        maskImage: maskUrl,
        WebkitMaskImage: maskUrl,
        maskSize: "contain",
        WebkitMaskSize: "contain",
        maskRepeat: "no-repeat",
        WebkitMaskRepeat: "no-repeat",
        maskPosition: "center",
        WebkitMaskPosition: "center",
        ...style,
      }}
    />
  );
}

function hashBotSeed(input: string): number {
  let h = 2166136261;
  for (let i = 0; i < input.length; i++) {
    h ^= input.charCodeAt(i);
    h = Math.imul(h, 16777619);
  }
  return Math.abs(h);
}

function ConstellationGlyph({
  variant,
  size,
}: {
  variant: number;
  size: number;
}) {
  const glyphSize = Math.max(12, Math.round(size * 0.68));
  return (
    <svg
      width={glyphSize}
      height={glyphSize}
      viewBox="0 0 24 24"
      fill="none"
      aria-hidden="true"
      style={{ width: glyphSize, height: glyphSize, color: "var(--pi-ink)" }}
    >
      {variant === 0 && (
        /* Vesper Home Core: crisp single orbit + central dot + accent satellite */
        <>
          <ellipse
            cx="12"
            cy="12"
            rx="9.2"
            ry="4"
            transform="rotate(-26 12 12)"
            stroke="currentColor"
            strokeWidth="1.4"
            opacity="0.75"
          />
          <circle cx="12" cy="12" r="2.3" fill="currentColor" />
          <circle cx="19.3" cy="8.4" r="1.4" fill="var(--pi-accent)" />
        </>
      )}
      {variant === 1 && (
        /* Triangulum: 3 constellation dots with hairline links */
        <>
          <path
            d="M12 5.2 L5.8 16.5 L18.2 15.2 Z"
            stroke="currentColor"
            strokeWidth="1.05"
            opacity="0.28"
          />
          <circle cx="12" cy="5.2" r="2.1" fill="var(--pi-accent)" />
          <circle cx="5.8" cy="16.5" r="1.75" fill="currentColor" />
          <circle cx="18.2" cy="15.2" r="1.75" fill="currentColor" opacity="0.72" />
        </>
      )}
      {variant === 2 && (
        /* Binary Orbit: twin stars on a shared hairline circle */
        <>
          <circle cx="12" cy="12" r="7.2" stroke="currentColor" strokeWidth="1.15" opacity="0.28" />
          <circle cx="7.2" cy="7.4" r="2.2" fill="currentColor" />
          <circle cx="16.8" cy="16.6" r="2.0" fill="var(--pi-accent)" />
        </>
      )}
      {variant === 3 && (
        /* Lyra Diamond: 4 balanced constellation dots */
        <>
          <path
            d="M12 4.5 L18.5 12 L12 19.5 L5.5 12 Z"
            stroke="currentColor"
            strokeWidth="1.05"
            opacity="0.25"
          />
          <circle cx="12" cy="4.5" r="1.75" fill="var(--pi-accent)" />
          <circle cx="18.5" cy="12" r="1.65" fill="currentColor" opacity="0.82" />
          <circle cx="12" cy="19.5" r="1.65" fill="currentColor" opacity="0.58" />
          <circle cx="5.5" cy="12" r="1.65" fill="currentColor" opacity="0.82" />
        </>
      )}
      {variant === 4 && (
        /* Cassiopeia Arc: gentle celestial wave of 4 dots */
        <>
          <path
            d="M4.2 14.2 L9.2 8.8 L14.5 13.6 L19.8 8.2"
            stroke="currentColor"
            strokeWidth="1.15"
            strokeLinecap="round"
            strokeLinejoin="round"
            opacity="0.3"
          />
          <circle cx="4.2" cy="14.2" r="1.65" fill="currentColor" opacity="0.65" />
          <circle cx="9.2" cy="8.8" r="1.85" fill="currentColor" />
          <circle cx="14.5" cy="13.6" r="1.65" fill="currentColor" opacity="0.75" />
          <circle cx="19.8" cy="8.2" r="1.95" fill="var(--pi-accent)" />
        </>
      )}
      {variant === 5 && (
        /* Polaris Cross: precision astrolabe crosshair + center star */
        <>
          <path
            d="M12 4.2 V19.8 M4.2 12 H19.8"
            stroke="currentColor"
            strokeWidth="1.1"
            strokeLinecap="round"
            opacity="0.28"
          />
          <circle cx="12" cy="12" r="2.4" fill="var(--pi-accent)" />
          <circle cx="12" cy="4.8" r="1.25" fill="currentColor" opacity="0.7" />
          <circle cx="19.2" cy="12" r="1.25" fill="currentColor" opacity="0.7" />
        </>
      )}
    </svg>
  );
}

export function BotAvatar({
  avatar,
  name,
  isHome,
  isRemote: _isRemote,
  dark,
  size = 24,
  rounded = "rounded-[26%]",
}: {
  avatar?: string | null;
  name: string;
  isHome?: boolean;
  isRemote?: boolean;
  dark: boolean;
  size?: number;
  rounded?: string;
}) {
  const explicitPresetId = detectBotAvatarPresetId(avatar);
  const hasCustomImage = Boolean(avatar && avatar.trim().length > 0 && !explicitPresetId);
  const isPreset = !hasCustomImage;
  const resolvedSrc = explicitPresetId
    ? getBotPresetUrl(explicitPresetId, dark)
    : hasCustomImage
      ? avatar!.trim()
      : getBotPresetUrl(defaultBotAvatarPresetId(name, isHome), dark);

  const [broken, setBroken] = useState(false);

  useEffect(() => {
    setBroken(false);
  }, [resolvedSrc]);

  if (resolvedSrc && !broken) {
    return (
      <img
        src={resolvedSrc}
        alt={name}
        width={size}
        height={size}
        draggable={false}
        onError={() => setBroken(true)}
        className={`shrink-0 object-cover select-none ${rounded}`}
        style={{
          width: size,
          height: size,
          border: isPreset && dark ? undefined : "0.5px solid var(--pi-hairline)",
        }}
      />
    );
  }

  const variant = isHome ? 0 : 1 + (hashBotSeed(name || "node") % 5);

  return (
    <span
      className={`inline-flex shrink-0 items-center justify-center overflow-hidden select-none ${rounded}`}
      style={{
        width: size,
        height: size,
        background: "var(--pi-paper)",
        border: "1px solid var(--pi-hairline)",
      }}
      aria-label={name}
    >
      <ConstellationGlyph variant={variant} size={size} />
    </span>
  );
}

export function ProviderIcon({
  providerId,
  name,
  dark,
  size = 20,
}: {
  providerId: string;
  name: string;
  dark: boolean;
  size?: number;
}) {
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    setFailed(false);
  }, [providerId, dark]);

  const slug = providerId.toLowerCase().replace(/[^a-z0-9_]/g, "_");
  const folder = dark ? "dark" : "light";
  const src = `/providers/${folder}/provider_${slug}.png`;

  if (failed) {
    return (
      <span
        className="inline-flex shrink-0 items-center justify-center rounded-[6px] text-[11px] font-semibold select-none"
        style={{
          width: size,
          height: size,
          background: "var(--pi-wash)",
          color: "var(--pi-ink-secondary)",
        }}
      >
        {(name.trim()[0] || "?").toUpperCase()}
      </span>
    );
  }

  return (
    <img
      src={src}
      alt={name}
      width={size}
      height={size}
      draggable={false}
      onError={() => setFailed(true)}
      className="shrink-0 rounded-[5px] object-contain"
      style={{ width: size, height: size }}
    />
  );
}

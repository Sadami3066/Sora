#!/usr/bin/env python3
"""Generate dual-theme bot avatars, web favicons, Electron icons, and Android adaptive icons
from the 16 grokbot character illustrations.
"""

from __future__ import annotations

import base64
from collections import deque
import io
import os
from pathlib import Path
import shutil
import numpy as np
from PIL import Image, ImageDraw

SRC_DIR = Path("/home/whywood/图片/grokbot风格")
REPO_ROOT = Path(__file__).resolve().parent.parent

WEB_BOTS_DIR = REPO_ROOT / "apps/web/public/bots"
WEB_BRAND_DIR = REPO_ROOT / "apps/web/public/brand"
DESKTOP_ICONS_DIR = REPO_ROOT / "apps/desktop/assets/icons"
DESKTOP_PRESETS_DIR = DESKTOP_ICONS_DIR / "presets"
ANDROID_BOTS_DIR = REPO_ROOT / "apps/android/app/src/main/assets/bots"
ANDROID_RES_DIR = REPO_ROOT / "apps/android/app/src/main/res"
ANDROID_DRAWABLE_NODPI = ANDROID_RES_DIR / "drawable-nodpi"
ANDROID_MIPMAP_ANYDPI = ANDROID_RES_DIR / "mipmap-anydpi-v26"

DARK_BG = np.array([38.0, 40.0, 43.0])    # #26282B
LIGHT_BG = np.array([238.0, 241.0, 246.0])  # #EEF1F6
WHITE_BG = np.array([255.0, 255.0, 255.0])  # #FFFFFF

PRESETS = [
    ("01-star", "star.png", "星辰", "Star", "star", "LauncherStar"),
    ("02-cloud", "cloud.png", "云朵", "Cloud", "cloud", "LauncherCloud"),
    ("03-star2", "star2.png", "星光", "Starlight", "star2", "LauncherStar2"),
    ("04-cute", "cute.png", "萌芽", "Cute", "cute", "LauncherCute"),
    ("05-terminal", "terminal.png", "终端", "Terminal", "terminal", "LauncherTerminal"),
    ("06-bird", "bird.png", "青鸟", "Bird", "bird", "LauncherBird"),
    ("07-balloon", "bollon.png", "气球", "Balloon", "balloon", "LauncherBalloon"),
    ("08-evil", "evil.png", "恶魔", "Evil", "evil", "LauncherEvil"),
    ("09-leaf", "leaf.png", "绿叶", "Leaf", "leaf", "LauncherLeaf"),
    ("10-lunar", "lunar.png", "新月", "Lunar", "lunar", "LauncherLunar"),
    ("11-solar", "solar.png", "晴日", "Solar", "solar", "LauncherSolar"),
    ("12-aurora", "aurora.png", "极光", "Aurora", "aurora", "LauncherAurora"),
    ("13-lightning", "lightning.png", "闪电", "Lightning", "lightning", "LauncherLightning"),
    ("14-meteor", "meteor.png", "流星", "Meteor", "meteor", "LauncherMeteor"),
    ("15-rainbow", "rainbow.png", "彩虹", "Rainbow", "rainbow", "LauncherRainbow"),
    ("16-snow", "snow.png", "雪花", "Snow", "snow", "LauncherSnow"),
]

# Legacy IDs that can still exist in old saved workspaces -> map cleanly to new presets
LEGACY_REMAP = {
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
}


def fnv1a_hex(text: str) -> str:
    h = 0x811C9DC5
    for ch in text:
        h ^= ord(ch)
        h = (h * 16777619) & 0xFFFFFFFF
    return f"{h:08x}"


def remove_gemini_watermark(rgb: np.ndarray, filename: str) -> np.ndarray:
    h, w, _ = rgb.shape
    out = rgb.copy()
    if filename == "rainbow.png":
        x0, y0, x1, y1 = int(0.836 * w), int(0.852 * h), int(0.916 * w), int(0.922 * h)
    else:
        x0, y0, x1, y1 = int(0.918 * w), int(0.918 * h), int(0.974 * w), int(0.974 * h)

    # Sample clean background from top/right perimeter of watermark box
    perimeter = np.concatenate(
        [
            out[max(0, y0 - 4) : y0, x0:x1].reshape(-1, 3),
            out[y0:y1, min(w - 1, x1) : min(w, x1 + 4)].reshape(-1, 3),
        ],
        axis=0,
    )
    bg_patch = np.median(perimeter, axis=0)
    out[y0:y1, x0:x1] = np.clip(np.round(bg_patch), 0, 255).astype(np.uint8)
    return out


def extract_foreground_and_variants(
    rgb_full: np.ndarray,
    preset_id: str,
) -> tuple[np.ndarray, np.ndarray, np.ndarray, np.ndarray, np.ndarray]:
    """Return (dark_512, light_512, white_512, arr_512, alpha_512) arrays."""
    # Use BILINEAR for mask computation to prevent LANCZOS dark ringing along sharp edges.
    img_512 = Image.fromarray(rgb_full, mode="RGB").resize((512, 512), Image.Resampling.BILINEAR)
    arr = np.array(img_512, dtype=np.float32)
    h, w, _ = arr.shape

    # Pure corner background color
    corner_pixels = np.concatenate(
        [
            arr[:10, :10].reshape(-1, 3),
            arr[:10, -10:].reshape(-1, 3),
        ],
        axis=0,
    )
    bg_ref = np.median(corner_pixels, axis=0)

    # Distance to reference background color
    dist_ref = np.linalg.norm(arr - bg_ref[None, None, :], axis=-1)

    # Per-preset tight threshold; evil.png has charcoal horns right next to dark bg
    ref_thresh = 6.2 if preset_id == "08-evil" else 7.2
    step_thresh = 5.0

    bg_mask = np.zeros((h, w), dtype=bool)
    q: deque[tuple[int, int]] = deque()

    def try_seed(y: int, x: int) -> None:
        if not bg_mask[y, x] and dist_ref[y, x] <= ref_thresh:
            bg_mask[y, x] = True
            q.append((y, x))

    # Seed across ALL 4 outer borders wherever pixels match flat background.
    # Characters are center/bust-cropped; border pockets isolated from top (e.g. star left triangle,
    # cloud bottom edge) still connect directly to the left/bottom/right borders.
    for x in range(w):
        try_seed(0, x)
        try_seed(h - 1, x)
    for y in range(h):
        try_seed(y, 0)
        try_seed(y, w - 1)

    while q:
        cy, cx = q.popleft()
        cur = arr[cy, cx]
        for ny, nx in ((cy - 1, cx), (cy + 1, cx), (cy, cx - 1), (cy, cx + 1)):
            if 0 <= ny < h and 0 <= nx < w and not bg_mask[ny, nx]:
                if dist_ref[ny, nx] <= ref_thresh:
                    if np.linalg.norm(arr[ny, nx] - cur) <= step_thresh:
                        bg_mask[ny, nx] = True
                        q.append((ny, nx))

    # Also detect enclosed background pockets trapped between hair strands (e.g. cloud right loop,
    # evil bottom-right hair gap): connected regions with dist_ref <= thresh that lie OUTSIDE
    # the central face/eyes/mouth region.
    pocket_thresh = 6.2 if preset_id == "08-evil" else 9.0
    pocket_candidates = (~bg_mask) & (dist_ref <= pocket_thresh)
    visited_p = np.zeros((h, w), dtype=bool)
    for sy in range(h):
        for sx in range(w):
            if pocket_candidates[sy, sx] and not visited_p[sy, sx]:
                comp: list[tuple[int, int]] = []
                cq: deque[tuple[int, int]] = deque([(sy, sx)])
                visited_p[sy, sx] = True
                while cq:
                    py, px = cq.popleft()
                    comp.append((py, px))
                    for ny, nx in ((py - 1, px), (py + 1, px), (py, px - 1), (py, px + 1)):
                        if 0 <= ny < h and 0 <= nx < w and pocket_candidates[ny, nx] and not visited_p[ny, nx]:
                            visited_p[ny, nx] = True
                            cq.append((ny, nx))
                if len(comp) < 20:
                    continue
                ys_c = [p[0] for p in comp]
                xs_c = [p[1] for p in comp]
                cy_c = sum(ys_c) / len(comp)
                cx_c = sum(xs_c) / len(comp)
                # Keep all facial features (eyes/mouth inside head) completely untouched
                if 0.10 * w <= cx_c <= 0.66 * w and 0.40 * h <= cy_c <= 0.90 * h:
                    continue
                for py, px in comp:
                    bg_mask[py, px] = True

    # Remove tiny isolated foreground speckles completely enclosed in background (e.g. 1-2px star sparkles in star.png)
    fg_mask = ~bg_mask
    visited_fg = np.zeros((h, w), dtype=bool)
    for sy in range(h):
        for sx in range(w):
            if fg_mask[sy, sx] and not visited_fg[sy, sx]:
                comp = []
                cq = deque([(sy, sx)])
                visited_fg[sy, sx] = True
                while cq:
                    py, px = cq.popleft()
                    comp.append((py, px))
                    for ny, nx in ((py - 1, px), (py + 1, px), (py, px - 1), (py, px + 1)):
                        if 0 <= ny < h and 0 <= nx < w and fg_mask[ny, nx] and not visited_fg[ny, nx]:
                            visited_fg[ny, nx] = True
                            cq.append((ny, nx))
                if len(comp) < 90:
                    for py, px in comp:
                        bg_mask[py, px] = True

    # Build 1px inner erosion for clean local foreground lookup (preserves thin 2px ahoge tips)
    # and 3px outer edge band around bg_mask to decontaminate AA fringe smoothly.
    def dilate_mask(mask: np.ndarray, steps: int) -> np.ndarray:
        cur = mask.copy()
        for _ in range(steps):
            nxt = cur.copy()
            for dy, dx in ((-1, 0), (1, 0), (0, -1), (0, 1), (-1, -1), (-1, 1), (1, -1), (1, 1)):
                shifted = np.roll(np.roll(cur, dy, axis=0), dx, axis=1)
                if dy > 0:
                    shifted[:dy, :] = False
                elif dy < 0:
                    shifted[dy:, :] = False
                if dx > 0:
                    shifted[:, :dx] = False
                elif dx < 0:
                    shifted[:, dx:] = False
                nxt |= shifted
            cur = nxt
        return cur

    dilated1 = dilate_mask(bg_mask, 1)
    dilated3 = dilate_mask(bg_mask, 3)

    interior_fg = (~bg_mask) & (~dilated1)
    edge_fg = (~bg_mask) & dilated3

    alpha = np.where(bg_mask, 0.0, 1.0).astype(np.float32)
    fg_color = arr.copy()

    # For each edge pixel, look up nearest interior foreground pixel within 7x7 window
    ey, ex = np.where(edge_fg)
    for y, x in zip(ey.tolist(), ex.tolist()):
        y0, y1 = max(0, y - 4), min(h, y + 5)
        x0, x1 = max(0, x - 4), min(w, x + 5)
        patch_mask = interior_fg[y0:y1, x0:x1]
        if not np.any(patch_mask):
            patch_mask = (~bg_mask[y0:y1, x0:x1]) & (dist_ref[y0:y1, x0:x1] > ref_thresh + 6.0)
        if not np.any(patch_mask):
            continue
        fg_candidates = arr[y0:y1, x0:x1][patch_mask]
        px_col = arr[y, x]
        idx = int(np.argmin(np.linalg.norm(fg_candidates - px_col[None, :], axis=-1)))
        local_fg = fg_candidates[idx]
        v = local_fg - bg_ref
        v_norm2 = float(np.dot(v, v))
        v_norm = float(np.sqrt(v_norm2))
        if v_norm >= 45.0:
            t = float(np.dot(px_col - bg_ref, v) / v_norm2)
            proj = bg_ref + np.clip(t, 0.0, 1.0) * v
            if np.linalg.norm(px_col - proj) < 30.0:
                t_clamped = 0.0 if t < 0.08 else float(np.clip(t, 0.0, 1.0))
                alpha[y, x] = t_clamped
                fg_color[y, x] = local_fg

    # Re-composite cleanly onto DARK_BG, LIGHT_BG, and WHITE_BG
    a3 = alpha[:, :, None]
    dark_out = np.clip(np.round(a3 * fg_color + (1.0 - a3) * DARK_BG[None, None, :]), 0, 255).astype(np.uint8)
    light_out = np.clip(np.round(a3 * fg_color + (1.0 - a3) * LIGHT_BG[None, None, :]), 0, 255).astype(np.uint8)
    white_out = np.clip(np.round(a3 * fg_color + (1.0 - a3) * WHITE_BG[None, None, :]), 0, 255).astype(np.uint8)
    return dark_out, light_out, white_out, arr, alpha


def encode_bot_png(arr_512: np.ndarray, size: int = 192) -> bytes:
    im = Image.fromarray(arr_512, mode="RGB").resize((size, size), Image.Resampling.LANCZOS)
    buf = io.BytesIO()
    im.save(buf, format="PNG", optimize=True)
    raw = buf.getvalue()
    # Stay comfortably under Host AvatarCodec 48,000 char base64 limit (~35,900 raw bytes)
    if len(base64.b64encode(raw)) + len("data:image/png;base64,") <= 47_000:
        return raw
    quant = im.quantize(colors=256, method=Image.Quantize.FASTOCTREE, dither=Image.Dither.NONE)
    buf2 = io.BytesIO()
    quant.save(buf2, format="PNG", optimize=True)
    return buf2.getvalue()


def make_squircle_rgba(
    arr_512: np.ndarray,
    size: int,
    radius_ratio: float = 0.26,
    border_rgba: tuple[int, int, int, int] | None = None,
) -> Image.Image:
    ss = size * 4
    mask = Image.new("L", (ss, ss), 0)
    draw = ImageDraw.Draw(mask)
    radius = int(round(ss * radius_ratio))
    draw.rounded_rectangle((0, 0, ss - 1, ss - 1), radius=radius, fill=255)
    mask_small = mask.resize((size, size), Image.Resampling.LANCZOS)

    rgb = Image.fromarray(arr_512, mode="RGB").resize((size, size), Image.Resampling.LANCZOS).convert("RGBA")
    if border_rgba is not None:
        overlay = Image.new("RGBA", (ss, ss), (0, 0, 0, 0))
        odraw = ImageDraw.Draw(overlay)
        stroke_w = max(2, int(round(ss * 0.005)))
        odraw.rounded_rectangle(
            (stroke_w // 2, stroke_w // 2, ss - 1 - stroke_w // 2, ss - 1 - stroke_w // 2),
            radius=max(1, radius - stroke_w // 2),
            outline=border_rgba,
            width=stroke_w,
        )
        overlay_small = overlay.resize((size, size), Image.Resampling.LANCZOS)
        rgb = Image.alpha_composite(rgb, overlay_small)
    rgb.putalpha(mask_small)
    return rgb


def make_android_adaptive_foreground(arr_512: np.ndarray) -> Image.Image:
    # 432x432 canvas (108dp @4x). Safe zone is inner 66dp (264px); full mask aperture ~72dp (288px).
    canvas = Image.new("RGBA", (432, 432), (255, 255, 255, 255))
    inner = Image.fromarray(arr_512, mode="RGB").resize((320, 320), Image.Resampling.LANCZOS).convert("RGBA")
    canvas.paste(inner, (56, 56))
    return canvas


def build_star_silhouette_alpha(arr_512: np.ndarray, alpha_512: np.ndarray) -> np.ndarray:
    """Create a 512x512 alpha silhouette mask of 01-star with anti-aliased eye cutouts."""
    h, w = alpha_512.shape
    luma = 0.299 * arr_512[:, :, 0] + 0.587 * arr_512[:, :, 1] + 0.114 * arr_512[:, :, 2]

    # Locate dark facial eye components inside central face region
    dark_mask = (luma < 90.0) & (alpha_512 > 0.5)
    vis = np.zeros((h, w), dtype=bool)
    eye_seeds = np.zeros((h, w), dtype=bool)
    for sy in range(int(0.40 * h), int(0.86 * h)):
        for sx in range(int(0.20 * w), int(0.75 * w)):
            if dark_mask[sy, sx] and not vis[sy, sx]:
                comp: list[tuple[int, int]] = []
                q: deque[tuple[int, int]] = deque([(sy, sx)])
                vis[sy, sx] = True
                while q:
                    py, px = q.popleft()
                    comp.append((py, px))
                    for ny, nx in ((py - 1, px), (py + 1, px), (py, px - 1), (py, px + 1)):
                        if 0 <= ny < h and 0 <= nx < w and dark_mask[ny, nx] and not vis[ny, nx]:
                            vis[ny, nx] = True
                            q.append((ny, nx))
                if len(comp) >= 400:
                    for py, px in comp:
                        eye_seeds[py, px] = True

    # Dilate 3px around eye core to capture anti-aliased eye fringe cleanly
    eye_region = eye_seeds.copy()
    for _ in range(3):
        nxt = eye_region.copy()
        for dy, dx in ((-1, 0), (1, 0), (0, -1), (0, 1), (-1, -1), (-1, 1), (1, -1), (1, 1)):
            shifted = np.roll(np.roll(eye_region, dy, axis=0), dx, axis=1)
            if dy > 0:
                shifted[:dy, :] = False
            elif dy < 0:
                shifted[dy:, :] = False
            if dx > 0:
                shifted[:, :dx] = False
            elif dx < 0:
                shifted[:, dx:] = False
            nxt |= shifted
        eye_region = nxt

    sil_alpha = alpha_512.copy()
    eye_opacity = np.clip((luma - 78.0) / (165.0 - 78.0), 0.0, 1.0)
    sil_alpha = np.where(eye_region, sil_alpha * eye_opacity, sil_alpha)
    return sil_alpha


def make_silhouette_icon(
    sil_alpha_512: np.ndarray,
    canvas_size: int,
    box_size: int,
    color_rgb: tuple[int, int, int],
) -> Image.Image:
    ys, xs = np.where(sil_alpha_512 > 0.05)
    y0, y1 = int(ys.min()), int(ys.max()) + 1
    x0, x1 = int(xs.min()), int(xs.max()) + 1
    cropped = (sil_alpha_512[y0:y1, x0:x1] * 255.0).clip(0, 255).astype(np.uint8)
    alpha_im = Image.fromarray(cropped, mode="L")
    cw, ch = alpha_im.size
    scale = box_size / max(cw, ch)
    nw = max(1, int(round(cw * scale)))
    nh = max(1, int(round(ch * scale)))
    alpha_resized = alpha_im.resize((nw, nh), Image.Resampling.LANCZOS)

    canvas = Image.new("RGBA", (canvas_size, canvas_size), (0, 0, 0, 0))
    fg = Image.new("RGBA", (nw, nh), (*color_rgb, 255))
    fg.putalpha(alpha_resized)
    ox = (canvas_size - nw) // 2
    oy = (canvas_size - nh) // 2
    canvas.paste(fg, (ox, oy))
    return canvas


def main() -> None:
    WEB_BOTS_DIR.mkdir(parents=True, exist_ok=True)
    WEB_BRAND_DIR.mkdir(parents=True, exist_ok=True)
    DESKTOP_ICONS_DIR.mkdir(parents=True, exist_ok=True)
    DESKTOP_PRESETS_DIR.mkdir(parents=True, exist_ok=True)
    ANDROID_BOTS_DIR.mkdir(parents=True, exist_ok=True)
    ANDROID_DRAWABLE_NODPI.mkdir(parents=True, exist_ok=True)
    ANDROID_MIPMAP_ANYDPI.mkdir(parents=True, exist_ok=True)

    # Clean old bot PNGs & unused legacy web brand assets
    for old_dir in (WEB_BOTS_DIR, ANDROID_BOTS_DIR):
        for old_file in old_dir.glob("*.png"):
            old_file.unlink()
    for old_brand in WEB_BRAND_DIR.iterdir():
        if old_brand.is_file():
            old_brand.unlink()

    ts_hashes: list[tuple[str, str]] = []
    kt_hashes: list[tuple[str, str]] = []

    star_dark_512: np.ndarray | None = None
    star_light_512: np.ndarray | None = None
    star_white_512: np.ndarray | None = None
    star_arr_512: np.ndarray | None = None
    star_alpha_512: np.ndarray | None = None

    for preset_id, src_name, label_zh, label_en, slug, _alias in PRESETS:
        src_path = SRC_DIR / src_name
        if not src_path.is_file():
            raise FileNotFoundError(f"Missing source illustration: {src_path}")

        src_rgb = np.array(Image.open(src_path).convert("RGB"))
        cleaned = remove_gemini_watermark(src_rgb, src_name)
        dark_512, light_512, white_512, arr_512, alpha_512 = extract_foreground_and_variants(cleaned, preset_id)

        if preset_id == "01-star":
            star_dark_512 = dark_512
            star_light_512 = light_512
            star_white_512 = white_512
            star_arr_512 = arr_512
            star_alpha_512 = alpha_512

        # 1. Dual-theme 192x192 bot avatars (Web + Android — preserve DARK_BG / LIGHT_BG hashes)
        for variant, arr_v in (("astra", dark_512), ("aether", light_512)):
            png_bytes = encode_bot_png(arr_v, size=192)
            b64_url = "data:image/png;base64," + base64.b64encode(png_bytes).decode("ascii")
            assert len(b64_url) <= 48_000, f"{preset_id}-{variant} too large: {len(b64_url)}"
            h = fnv1a_hex(b64_url)
            ts_hashes.append((h, preset_id))
            kt_hashes.append((h, preset_id))

            for out_dir in (WEB_BOTS_DIR, ANDROID_BOTS_DIR):
                (out_dir / f"{preset_id}-{variant}.png").write_bytes(png_bytes)

        # 2. Web switchable favicon (64x64 white-bg squircle)
        fav = make_squircle_rgba(white_512, 64, border_rgba=(0, 0, 0, 16))
        fav.save(WEB_BRAND_DIR / f"sora_icon_{preset_id}.png", format="PNG", optimize=True)

        # 3. Desktop switchable window (256x256 white-bg squircle) & tray (32x32 white-bg squircle) icons
        win_icon = make_squircle_rgba(white_512, 256, border_rgba=(0, 0, 0, 16))
        win_icon.save(DESKTOP_PRESETS_DIR / f"{preset_id}.png", format="PNG", optimize=True)
        tray_icon = make_squircle_rgba(white_512, 32, border_rgba=(0, 0, 0, 16))
        tray_icon.save(DESKTOP_PRESETS_DIR / f"{preset_id}-tray.png", format="PNG", optimize=True)

        # 4. Android switchable launcher icon foreground (white background) + adaptive xml
        fg = make_android_adaptive_foreground(white_512)
        fg.save(
            ANDROID_DRAWABLE_NODPI / f"ic_launcher_fg_{slug}.webp",
            format="WEBP",
            lossless=False,
            quality=92,
            method=6,
        )
        xml_content = (
            '<?xml version="1.0" encoding="utf-8"?>\n'
            '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
            '    <background android:drawable="@color/pi_icon_background" />\n'
            f'    <foreground android:drawable="@drawable/ic_launcher_fg_{slug}" />\n'
            '    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />\n'
            '</adaptive-icon>\n'
        )
        (ANDROID_MIPMAP_ANYDPI / f"ic_launcher_{slug}.xml").write_text(xml_content, encoding="utf-8")

    assert (
        star_dark_512 is not None
        and star_light_512 is not None
        and star_white_512 is not None
        and star_arr_512 is not None
        and star_alpha_512 is not None
    )

    # 5. Desktop default app icons (from 01-star, white background)
    icon_512 = make_squircle_rgba(star_white_512, 512, border_rgba=(0, 0, 0, 16))
    icon_512.save(DESKTOP_ICONS_DIR / "icon.png", format="PNG", optimize=True)
    icon_512.save(DESKTOP_ICONS_DIR / "icon.icns", format="ICNS")
    icon_512.save(
        DESKTOP_ICONS_DIR / "icon.ico",
        format="ICO",
        sizes=[(16, 16), (24, 24), (32, 32), (48, 48), (64, 64), (128, 128), (256, 256)],
    )
    make_squircle_rgba(star_white_512, 32, border_rgba=(0, 0, 0, 16)).save(
        DESKTOP_ICONS_DIR / "tray.png", format="PNG", optimize=True
    )

    desktop_png_sizes = {
        "32x32.png": 32,
        "128x128.png": 128,
        "128x128@2x.png": 256,
        "StoreLogo.png": 50,
        "Square30x30Logo.png": 30,
        "Square44x44Logo.png": 44,
        "Square71x71Logo.png": 71,
        "Square89x89Logo.png": 89,
        "Square107x107Logo.png": 107,
        "Square142x142Logo.png": 142,
        "Square150x150Logo.png": 150,
        "Square284x284Logo.png": 284,
        "Square310x310Logo.png": 310,
    }
    for fname, px in desktop_png_sizes.items():
        make_squircle_rgba(star_white_512, px, border_rgba=(0, 0, 0, 16)).save(
            DESKTOP_ICONS_DIR / fname, format="PNG", optimize=True
        )

    # 6. Android default launcher foreground, notification, monochrome, floating bubble, & PiBrandMark drawables
    make_android_adaptive_foreground(star_white_512).save(
        ANDROID_DRAWABLE_NODPI / "ic_launcher_foreground.png",
        format="PNG",
        optimize=True,
    )
    sil_alpha_512 = build_star_silhouette_alpha(star_arr_512, star_alpha_512)
    make_silhouette_icon(sil_alpha_512, canvas_size=96, box_size=74, color_rgb=(255, 255, 255)).save(
        ANDROID_DRAWABLE_NODPI / "ic_notification.png",
        format="PNG",
        optimize=True,
    )
    make_silhouette_icon(sil_alpha_512, canvas_size=432, box_size=248, color_rgb=(0, 0, 0)).save(
        ANDROID_DRAWABLE_NODPI / "ic_launcher_monochrome.png",
        format="PNG",
        optimize=True,
    )

    ANDROID_DRAWABLE_NIGHT_NODPI = ANDROID_RES_DIR / "drawable-night-nodpi"
    ANDROID_DRAWABLE_NIGHT_NODPI.mkdir(parents=True, exist_ok=True)
    make_squircle_rgba(star_white_512, 256, border_rgba=(0, 0, 0, 20)).save(
        ANDROID_DRAWABLE_NODPI / "floating_bubble_icon.webp",
        format="WEBP",
        lossless=False,
        quality=92,
        method=6,
    )
    make_squircle_rgba(star_dark_512, 256, border_rgba=(255, 255, 255, 24)).save(
        ANDROID_DRAWABLE_NIGHT_NODPI / "floating_bubble_icon.webp",
        format="WEBP",
        lossless=False,
        quality=92,
        method=6,
    )

    make_squircle_rgba(star_dark_512, 256).save(
        ANDROID_DRAWABLE_NODPI / "pi_brand_bot_dark.webp",
        format="WEBP",
        lossless=False,
        quality=92,
        method=6,
    )
    make_squircle_rgba(star_light_512, 256).save(
        ANDROID_DRAWABLE_NODPI / "pi_brand_bot_light.webp",
        format="WEBP",
        lossless=False,
        quality=92,
        method=6,
    )

    print("Generated all brand assets successfully.")
    print("\n--- TS PRESET_DATA_URL_HASH_TO_ID ---")
    for h, pid in ts_hashes:
        print(f'  "{h}": "{pid}",')
    print("\n--- KOTLIN DATA_URL_HASH_TO_ID ---")
    for h, pid in kt_hashes:
        print(f'        "{h}" to "{pid}",')


if __name__ == "__main__":
    main()

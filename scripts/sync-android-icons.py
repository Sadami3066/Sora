#!/usr/bin/env python3
"""Sync Android DdIcons drawables (PNG + Vector XML -> SVG) into apps/web/public/icons."""

from __future__ import annotations

from pathlib import Path
import shutil
import xml.etree.ElementTree as ET

ANDROID_NS = "{http://schemas.android.com/apk/res/android}"
REPO_ROOT = Path(__file__).resolve().parent.parent
SRC_DIR = REPO_ROOT / "apps/android/design/src/main/res/drawable-nodpi"
OUT_DIR = REPO_ROOT / "apps/web/public/icons"


def is_visible_color(raw: str | None) -> bool:
    if not raw:
        return False
    val = raw.strip().lower()
    if val in ("none", "transparent", "@android:color/transparent"):
        return False
    if val.startswith("#") and len(val) == 9 and val[1:3] == "00":
        return False
    return True


def vector_xml_to_svg(xml_path: Path) -> str:
    root = ET.fromstring(xml_path.read_text(encoding="utf-8"))
    vw = root.attrib.get(f"{ANDROID_NS}viewportWidth", "24")
    vh = root.attrib.get(f"{ANDROID_NS}viewportHeight", "24")

    paths_out: list[str] = []
    for elem in root.iter("path"):
        d = elem.attrib.get(f"{ANDROID_NS}pathData", "").strip()
        if not d:
            continue
        fill_raw = elem.attrib.get(f"{ANDROID_NS}fillColor")
        stroke_raw = elem.attrib.get(f"{ANDROID_NS}strokeColor")
        stroke_w = elem.attrib.get(f"{ANDROID_NS}strokeWidth")
        line_cap = elem.attrib.get(f"{ANDROID_NS}strokeLineCap")
        line_join = elem.attrib.get(f"{ANDROID_NS}strokeLineJoin")
        fill_type = elem.attrib.get(f"{ANDROID_NS}fillType")

        attrs = [f'd="{d}"']
        attrs.append(f'fill="{"currentColor" if is_visible_color(fill_raw) else "none"}"')
        if is_visible_color(stroke_raw):
            attrs.append('stroke="currentColor"')
            if stroke_w:
                attrs.append(f'stroke-width="{stroke_w}"')
            if line_cap:
                attrs.append(f'stroke-linecap="{line_cap}"')
            if line_join:
                attrs.append(f'stroke-linejoin="{line_join}"')
        if fill_type == "evenOdd":
            attrs.append('fill-rule="evenodd"')
        paths_out.append(f'  <path {" ".join(attrs)} />')

    lines = [
        f'<svg xmlns="http://www.w3.org/2000/svg" width="{vw}" height="{vh}" viewBox="0 0 {vw} {vh}" fill="none">',
        *paths_out,
        "</svg>",
        "",
    ]
    return "\n".join(lines)


def main() -> None:
    if not SRC_DIR.is_dir():
        raise FileNotFoundError(f"Android DdIcons source directory not found: {SRC_DIR}")

    synced = 0
    svg_names: list[str] = []
    for src in sorted(SRC_DIR.iterdir()):
        if not src.name.startswith("ic_"):
            continue
        stem = src.stem[len("ic_") :]
        if "_" not in stem:
            continue
        category, icon_name = stem.split("_", 1)
        rel_key = f"{category}/{icon_name}"
        dest_dir = OUT_DIR / category
        dest_dir.mkdir(parents=True, exist_ok=True)

        if src.suffix == ".png":
            dest = dest_dir / f"{icon_name}.png"
            if not dest.is_file() or dest.read_bytes() != src.read_bytes():
                shutil.copyfile(src, dest)
                synced += 1
        elif src.suffix == ".xml":
            svg_names.append(rel_key)
            dest = dest_dir / f"{icon_name}.svg"
            svg_text = vector_xml_to_svg(src)
            if not dest.is_file() or dest.read_text(encoding="utf-8") != svg_text:
                dest.write_text(svg_text, encoding="utf-8")
                synced += 1

    print(f"Synced {synced} updated/added icon files from {SRC_DIR} -> {OUT_DIR}")
    print(f"SVG_ICONS ({len(svg_names)}): {svg_names}")


if __name__ == "__main__":
    main()

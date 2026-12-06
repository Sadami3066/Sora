export interface DevicePathCrumb {
  label: string;
  path: string;
}

const WINDOWS_DRIVE_RE = /^[A-Za-z]:/;

export function normalizeDevicePath(raw: string): string {
  const trimmed = raw.trim();
  if (!trimmed) return "";
  if (WINDOWS_DRIVE_RE.test(trimmed)) {
    const forward = trimmed.replace(/\\/g, "/");
    if (forward.length === 2) return `${forward}/`;
    if (forward.length === 3 && forward[2] === "/") return forward;
    return forward.replace(/\/+$/, "");
  }
  const collapsed = trimmed.replace(/\/{2,}/g, "/");
  return collapsed.length > 1 ? collapsed.replace(/\/+$/, "") : collapsed;
}

export function joinDevicePath(base: string, segment: string): string {
  const cleanSeg = segment.trim().replace(/^[/\\]+|[/\\]+$/g, "");
  const cleanBase = normalizeDevicePath(base);
  if (!cleanBase) return cleanSeg;
  if (!cleanSeg) return cleanBase;
  if (cleanBase === "/") return `/${cleanSeg}`;
  if (/^[A-Za-z]:\/$/.test(cleanBase)) return `${cleanBase}${cleanSeg}`;
  return `${cleanBase}/${cleanSeg}`;
}

export function parentDevicePath(absPath: string): string | null {
  const clean = normalizeDevicePath(absPath);
  if (!clean || clean === "/" || /^[A-Za-z]:\/$/.test(clean)) return null;
  if (WINDOWS_DRIVE_RE.test(clean)) {
    const idx = clean.lastIndexOf("/");
    if (idx <= 2) return `${clean.slice(0, 2)}/`;
    return clean.slice(0, idx);
  }
  const idx = clean.lastIndexOf("/");
  if (idx <= 0) return "/";
  return clean.slice(0, idx);
}

export function parseDeviceBreadcrumbs(absPath: string): DevicePathCrumb[] {
  const clean = normalizeDevicePath(absPath);
  if (!clean) return [];
  if (WINDOWS_DRIVE_RE.test(clean)) {
    const driveRoot = `${clean.slice(0, 2)}/`;
    const rest = clean.slice(3).split("/").filter(Boolean);
    const crumbs: DevicePathCrumb[] = [{ label: clean.slice(0, 2), path: driveRoot }];
    let acc = driveRoot;
    for (const seg of rest) {
      acc = joinDevicePath(acc, seg);
      crumbs.push({ label: seg, path: acc });
    }
    return crumbs;
  }
  if (clean.startsWith("/")) {
    const rest = clean.slice(1).split("/").filter(Boolean);
    const crumbs: DevicePathCrumb[] = [{ label: "/", path: "/" }];
    let acc = "";
    for (const seg of rest) {
      acc = `${acc}/${seg}`;
      crumbs.push({ label: seg, path: acc });
    }
    return crumbs;
  }
  return [{ label: clean, path: clean }];
}

import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const srcRoot = path.resolve(__dirname, "..");

function collectSourceFiles(dir: string, includeUi = false): string[] {
  const results: string[] = [];
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) {
      if (entry.name === "__tests__" || (!includeUi && entry.name === "ui")) continue;
      results.push(...collectSourceFiles(full, includeUi));
    } else if (entry.name.endsWith(".ts") || entry.name.endsWith(".tsx")) {
      results.push(full);
    }
  }
  return results;
}

const FORBIDDEN_PATTERNS: Array<{ label: string; regex: RegExp }> = [
  { label: "native <select>", regex: /<select\b/ },
  { label: "native checkbox input", regex: /type=["']checkbox["']/i },
  { label: "native radio input", regex: /type=["']radio["']/i },
  { label: "native range input", regex: /type=["']range["']/i },
  { label: "browser blocking dialog", regex: /\bwindow\.(confirm|alert|prompt)\b/ },
];

describe("UI hygiene guardrails", () => {
  it("contains zero raw native controls or browser blocking dialogs outside src/ui", () => {
    const files = collectSourceFiles(srcRoot);
    expect(files.length).toBeGreaterThan(10);

    const violations: string[] = [];
    for (const file of files) {
      const content = fs.readFileSync(file, "utf8");
      const rel = path.relative(srcRoot, file);
      for (const rule of FORBIDDEN_PATTERNS) {
        if (rule.regex.test(content)) {
          violations.push(`${rel}: matched ${rule.label}`);
        }
      }
    }

    expect(violations).toEqual([]);
  });

  it("contains zero allocating Zustand selectors that destabilize React snapshots", () => {
    const files = collectSourceFiles(srcRoot, true);
    const unstablePattern = /(\?\?|\|\|)\s*(\[\]|\{\})|\.filter\(|\.map\(|\.slice\(|=>\s*\(\s*\{/;
    const storeCallRe = /use[A-Za-z]+Store\(/g;
    const violations: string[] = [];

    for (const file of files) {
      const content = fs.readFileSync(file, "utf8");
      const rel = path.relative(srcRoot, file);
      let m: RegExpExecArray | null;
      while ((m = storeCallRe.exec(content))) {
        let i = m.index + m[0].length;
        let depth = 1;
        while (i < content.length && depth > 0) {
          if (content[i] === "(") depth++;
          else if (content[i] === ")") depth--;
          i++;
        }
        const call = content.slice(m.index, i);
        if (unstablePattern.test(call)) {
          const line = content.slice(0, m.index).split("\n").length;
          violations.push(`${rel}:${line}: ${call.replace(/\s+/g, " ")}`);
        }
      }
    }

    expect(violations).toEqual([]);
  });

  it("uses only defined --pi-* CSS variables and avoids hardcoded #fff on var(--pi-accent)", () => {
    const appCss = fs.readFileSync(path.join(srcRoot, "styles", "app.css"), "utf8");
    const themeTs = fs.readFileSync(path.join(srcRoot, "platform", "theme.ts"), "utf8");
    const defined = new Set<string>();
    const defRe = /(--pi-[a-z0-9-]+)\s*[:"]/g;
    for (const src of [appCss, themeTs]) {
      let dm: RegExpExecArray | null;
      while ((dm = defRe.exec(src))) {
        defined.add(dm[1]);
      }
    }

    const files = collectSourceFiles(srcRoot, true);
    const useRe = /var\((--pi-[a-z0-9-]+)\)/g;
    const whiteOnAccentRe = /background:\s*["']var\(--pi-accent\)["'][^}]*color:\s*["']#fff/i;
    const violations: string[] = [];

    for (const file of files) {
      const content = fs.readFileSync(file, "utf8");
      const rel = path.relative(srcRoot, file);
      let um: RegExpExecArray | null;
      while ((um = useRe.exec(content))) {
        if (!defined.has(um[1])) {
          violations.push(`${rel}: undefined CSS var ${um[1]}`);
        }
      }
      if (whiteOnAccentRe.test(content)) {
        violations.push(`${rel}: hardcoded #fff text on var(--pi-accent)`);
      }
    }

    expect(violations).toEqual([]);
  });

  it("never passes empty-string option values into Radix Select and forwards refs on Popover trigger controls", () => {
    const files = collectSourceFiles(srcRoot);
    const violations: string[] = [];
    const emptyOptionRe = /\{\s*value:\s*["']["']\s*,\s*label:/;
    for (const file of files) {
      const content = fs.readFileSync(file, "utf8");
      const rel = path.relative(srcRoot, file);
      if (emptyOptionRe.test(content)) {
        violations.push(`${rel}: empty-string Select option value (Radix Select treats "" as placeholder)`);
      }
    }

    for (const relPath of [
      "features/chat/ContextMeter.tsx",
      "ui/Button.tsx",
      "ui/IconButton.tsx",
    ]) {
      const content = fs.readFileSync(path.join(srcRoot, relPath), "utf8");
      if (!content.includes("forwardRef") || !content.includes("...rest")) {
        violations.push(`${relPath}: must use forwardRef and spread ...rest for Radix asChild triggers`);
      }
    }

    expect(violations).toEqual([]);
  });

  it("maintains 100% i18n key parity and avoids dev jargon in user-facing copy", () => {
    const zh = fs.readFileSync(path.join(srcRoot, "i18n", "zh-CN.ts"), "utf8");
    const en = fs.readFileSync(path.join(srcRoot, "i18n", "en.ts"), "utf8");
    const extractKeys = (src: string) =>
      new Set([...src.matchAll(/^\s*"([^"]+)":/gm)].map((m) => m[1]));
    const zhKeys = extractKeys(zh);
    const enKeys = extractKeys(en);
    const missingInEn = [...zhKeys].filter((k) => !enKeys.has(k));
    const missingInZh = [...enKeys].filter((k) => !zhKeys.has(k));
    expect(missingInEn).toEqual([]);
    expect(missingInZh).toEqual([]);

    const jargonRe = /\b(SSE|JSONL|RPC|mesh-v2|epoch|Worktree|Orch)\b/i;
    const jargonHits: string[] = [];
    for (const [label, src] of [
      ["zh-CN.ts", zh],
      ["en.ts", en],
    ] as const) {
      for (const m of src.matchAll(/^\s*"([^"]+)":\s*(.+)$/gm)) {
        if (jargonRe.test(m[2])) {
          jargonHits.push(`${label}:${m[1]}`);
        }
      }
    }
    expect(jargonHits).toEqual([]);
  });

  it("contains zero imports or references to deleted legacy modals", () => {
    const files = collectSourceFiles(srcRoot, true);
    const legacyRe = /\b(SettingsModal|SuperTeamDialog|FeatureWorkspaceView)\b/;
    const hits: string[] = [];
    for (const file of files) {
      const content = fs.readFileSync(file, "utf8");
      if (legacyRe.test(content)) {
        hits.push(path.relative(srcRoot, file));
      }
    }
    expect(hits).toEqual([]);
  });

  it("enforces WCAG >= 4.5:1 text contrast across all light and dark theme presets", () => {
    const src = fs.readFileSync(path.join(srcRoot, "platform", "theme.ts"), "utf8");
    const palettes = [
      ...src.matchAll(/const ((?:LIGHT|DARK)_[A-Z_]+): SoraColorPalette = \{([\s\S]*?)\};/g),
    ];
    expect(palettes.length).toBe(8);

    const parseHex = (h: string): [number, number, number] => [
      parseInt(h.slice(1, 3), 16),
      parseInt(h.slice(3, 5), 16),
      parseInt(h.slice(5, 7), 16),
    ];
    const lum = ([r, g, b]: [number, number, number]) => {
      const [nr, ng, nb] = [r, g, b].map((c) => {
        const s = c / 255;
        return s <= 0.03928 ? s / 12.92 : ((s + 0.055) / 1.055) ** 2.4;
      });
      return 0.2126 * nr + 0.7152 * ng + 0.0722 * nb;
    };
    const ratio = (a: string, b: string) => {
      const la = lum(parseHex(a));
      const lb = lum(parseHex(b));
      return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    };

    const failures: string[] = [];
    for (const [, name, body] of palettes) {
      const kv = Object.fromEntries(
        [...body.matchAll(/(\w+):\s*"(#[0-9A-Fa-f]{6})"/g)].map((m) => [m[1], m[2]]),
      );
      const checks: Array<[string, string, string]> = [
        ["ink/surface", kv.ink, kv.surface],
        ["ink/paper", kv.ink, kv.paper],
        ["inkSecondary/surface", kv.inkSecondary, kv.surface],
        ["inkSecondary/paper", kv.inkSecondary, kv.paper],
        ["inkTertiary/surface", kv.inkTertiary, kv.surface],
        ["inkTertiary/paper", kv.inkTertiary, kv.paper],
        ["onAccent/accent", kv.onAccent, kv.accent],
        ["danger/surface", kv.danger, kv.surface],
        ["success/surface", kv.success, kv.surface],
        ["warning/surface", kv.warning, kv.surface],
      ];
      for (const [pair, fg, bg] of checks) {
        const r = ratio(fg, bg);
        if (r < 4.5) {
          failures.push(`${name}.${pair}=${r.toFixed(2)}`);
        }
      }
    }
    expect(failures).toEqual([]);
  });
});

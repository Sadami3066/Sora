#!/usr/bin/env node
import { writeFileSync, mkdirSync, copyFileSync } from "node:fs";
import { dirname, join } from "node:path";

const REPO = process.env.STAR_REPO || "Sadami3066/Sora";
const OUT_BASE = process.env.STAR_OUT || "docs/media/star-history.svg";
const MIRROR = process.env.STAR_MIRROR || "docs-site/public/star-history.svg";
const W = 800;
const H = 420;
const PAD = { top: 64, right: 148, bottom: 56, left: 64 };

const TOKEN = process.env.GH_TOKEN || process.env.GITHUB_TOKEN || "";

async function fetchStars() {
  const stars = [];
  let page = 1;
  for (;;) {
    const res = await fetch(
      `https://api.github.com/repos/${REPO}/stargazers?per_page=100&page=${page}`,
      {
        headers: {
          Accept: "application/vnd.github.star+json",
          "User-Agent": "sora-star-history",
          ...(TOKEN ? { Authorization: `Bearer ${TOKEN}` } : {}),
        },
      },
    );
    if (!res.ok) {
      throw new Error(`GitHub ${res.status} ${res.statusText}: ${(await res.text()).slice(0, 200)}`);
    }
    const batch = await res.json();
    if (!batch.length) break;
    for (const item of batch) {
      const at = item.starred_at || item.starredAt;
      if (at) stars.push(new Date(at));
    }
    if (batch.length < 100) break;
    page += 1;
  }
  stars.sort((a, b) => a - b);
  return stars;
}

function buildSeries(stars) {
  const byDay = new Map();
  for (const d of stars) {
    const key = d.toISOString().slice(0, 10);
    byDay.set(key, (byDay.get(key) || 0) + 1);
  }
  const days = [...byDay.keys()].sort();
  if (!days.length) return { points: [], total: 0, first: null, last: null };
  const firstDay = new Date(days[0] + "T00:00:00Z");
  const lastDay = new Date(days[days.length - 1] + "T00:00:00Z");
  const points = [];
  let running = 0;
  const cursor = new Date(firstDay);
  while (cursor <= lastDay) {
    const key = cursor.toISOString().slice(0, 10);
    running += byDay.get(key) || 0;
    points.push({ date: key, value: running });
    cursor.setUTCDate(cursor.getUTCDate() + 1);
  }
  return { points, total: running, first: days[0], last: days[days.length - 1] };
}

const esc = (s) => String(s).replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;");

function niceMax(v) {
  if (v <= 5) return 5;
  const step = Math.pow(10, Math.floor(Math.log10(v)));
  for (const m of [1, 1.25, 1.5, 2, 2.5, 3, 4, 5, 7.5, 10]) {
    if (m * step >= v) return m * step;
  }
  return 10 * step;
}

function render({ points, total, first, last }) {
  const plotW = W - PAD.left - PAD.right;
  const plotH = H - PAD.top - PAD.bottom;
  const maxY = niceMax(Math.max(total, 1));
  const t0 = points.length ? new Date(points[0].date + "T00:00:00Z").getTime() : 0;
  const t1 = points.length ? new Date(points[points.length - 1].date + "T00:00:00Z").getTime() : 1;
  const span = Math.max(t1 - t0, 86400000);
  const x = (dateStr) => {
    const t = new Date(dateStr + "T00:00:00Z").getTime();
    return PAD.left + ((t - t0) / span) * plotW;
  };
  const y = (v) => PAD.top + plotH - (v / maxY) * plotH;

  const coords = points.map((p) => [x(p.date), y(p.value)]);
  const line = coords.map(([px, py], i) => `${i ? "L" : "M"}${px.toFixed(2)},${py.toFixed(2)}`).join(" ");
  const area =
    coords.length > 1
      ? `${line} L${coords[coords.length - 1][0].toFixed(2)},${(PAD.top + plotH).toFixed(2)} L${coords[0][0].toFixed(2)},${(PAD.top + plotH).toFixed(2)} Z`
      : "";

  const yTicks = 4;
  const grid = [];
  for (let i = 0; i <= yTicks; i++) {
    const v = (maxY / yTicks) * i;
    const gy = y(v);
    grid.push(
      `<line x1="${PAD.left}" y1="${gy.toFixed(2)}" x2="${(W - PAD.right).toFixed(2)}" y2="${gy.toFixed(2)}" stroke="#94A3B8" stroke-opacity="0.18" stroke-width="1" />`,
      `<text x="${PAD.left - 12}" y="${(gy + 4).toFixed(2)}" text-anchor="end" font-size="12" fill="#94A3B8">${Math.round(v)}</text>`,
    );
  }

  const xTicks = [];
  if (points.length > 1) {
    const months = new Set();
    for (const p of points) {
      const key = p.date.slice(0, 7);
      if (!months.has(key)) months.add(key);
    }
    for (const key of months) {
      const firstOfMonth = key + "-01";
      if (firstOfMonth < points[0].date) continue;
      const px = x(firstOfMonth);
      if (px > W - PAD.right - 8) continue;
      const monthName = ["Jan","Feb","Mar","Apr","May","Jun","Jul","Aug","Sep","Oct","Nov","Dec"][Number(key.slice(5, 7)) - 1];
      const label = monthName;
      xTicks.push(
        `<text x="${px.toFixed(2)}" y="${(PAD.top + plotH + 26).toFixed(2)}" text-anchor="middle" font-size="12" fill="#94A3B8">${label}</text>`,
      );
    }
  }

  const lastPoint = coords.length ? coords[coords.length - 1] : [PAD.left, PAD.top + plotH];
  const snapshot = new Intl.DateTimeFormat("en-CA", {
    timeZone: process.env.STAR_TZ || "Asia/Shanghai",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).format(new Date());
  const endLabel = `${total} · ${snapshot}`;

  return `<?xml version="1.0" encoding="UTF-8"?>
<svg xmlns="http://www.w3.org/2000/svg" width="${W}" height="${H}" viewBox="0 0 ${W} ${H}" role="img" aria-label="Sora GitHub star history, ${total} stars as of ${last}">
  <defs>
    <linearGradient id="starCurve" x1="0" y1="0" x2="1" y2="0">
      <stop offset="0%" stop-color="#60A5FA" />
      <stop offset="55%" stop-color="#3B82F6" />
      <stop offset="100%" stop-color="#2563EB" />
    </linearGradient>
    <linearGradient id="starFill" x1="0" y1="0" x2="0" y2="1">
      <stop offset="0%" stop-color="#3B82F6" stop-opacity="0.28" />
      <stop offset="100%" stop-color="#3B82F6" stop-opacity="0" />
    </linearGradient>
  </defs>
  <g font-family="-apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, 'Helvetica Neue', Arial, 'PingFang SC', 'Microsoft YaHei', sans-serif">
    <text x="${PAD.left}" y="30" font-size="15" font-weight="600" fill="#64748B">Star History</text>
    <text x="${PAD.left}" y="48" font-size="12" fill="#94A3B8">github.com/${esc(REPO)}</text>
    ${grid.join("\n    ")}
    ${area ? `<path d="${area}" fill="url(#starFill)" />` : ""}
    ${coords.length ? `<path d="${line}" fill="none" stroke="url(#starCurve)" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round" />` : ""}
    ${coords.length ? `<circle cx="${lastPoint[0].toFixed(2)}" cy="${lastPoint[1].toFixed(2)}" r="4.5" fill="#2563EB" stroke="#FFFFFF" stroke-opacity="0.85" stroke-width="1.5" />` : ""}
    <text x="${(lastPoint[0] + 12).toFixed(2)}" y="${(lastPoint[1] + 4).toFixed(2)}" font-size="13" font-weight="600" fill="#64748B">${endLabel}</text>
    ${xTicks.join("\n    ")}
  </g>
</svg>
`;
}

const stars = await fetchStars();
const series = buildSeries(stars);
const svg = render(series);
mkdirSync(dirname(OUT_BASE), { recursive: true });
writeFileSync(OUT_BASE, svg, "utf8");
if (MIRROR) {
  mkdirSync(dirname(MIRROR), { recursive: true });
  copyFileSync(OUT_BASE, MIRROR);
}
console.log(
  `${REPO}: ${series.total} stars, ${series.first} → ${series.last}, wrote ${OUT_BASE}${MIRROR ? " + " + MIRROR : ""} (${Buffer.byteLength(svg)} bytes)`,
);

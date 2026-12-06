export function formatRelativeTimestamp(
  ts: number | null | undefined,
  locale: "zh-CN" | "en",
  now = Date.now(),
): string {
  if (!ts || !Number.isFinite(ts) || ts <= 0) return "";
  const date = new Date(ts);
  const current = new Date(now);

  const sameDay =
    date.getFullYear() === current.getFullYear() &&
    date.getMonth() === current.getMonth() &&
    date.getDate() === current.getDate();
  if (sameDay) {
    return `${String(date.getHours()).padStart(2, "0")}:${String(date.getMinutes()).padStart(2, "0")}`;
  }

  const yesterday = new Date(current.getFullYear(), current.getMonth(), current.getDate() - 1);
  const isYesterday =
    date.getFullYear() === yesterday.getFullYear() &&
    date.getMonth() === yesterday.getMonth() &&
    date.getDate() === yesterday.getDate();
  if (isYesterday) {
    return locale === "zh-CN" ? "昨天" : "Yesterday";
  }

  return `${String(date.getMonth() + 1).padStart(2, "0")}/${String(date.getDate()).padStart(2, "0")}`;
}

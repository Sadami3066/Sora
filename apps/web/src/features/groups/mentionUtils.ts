import type { HostBotDto } from "../../api/types";

export interface GroupMentionOption {
  botRef: string;
  botId: string;
  botName: string;
  deviceId: string;
  deviceName: string;
  avatar?: string | null;
  online: boolean;
  /** Disambiguated handle inserted when mentioning, e.g. "Coder" or "Coder (PC)". */
  mentionHandle: string;
}

export interface MentionTrigger {
  startIndex: number;
  caretIndex: number;
  query: string;
}

export interface ParsedGroupMentions {
  cleanText: string;
  targetBotRefs: string[];
  isBroadcast: boolean;
}

export interface MentionTextSegment {
  text: string;
  botRef?: string;
}

export function botRefForHostBot(bot: HostBotDto, localDeviceId?: string): string {
  const dev = bot.deviceId?.trim() || (!bot.isRemote ? localDeviceId?.trim() : "") || "local";
  if (bot.isRemote && bot.remoteBotId) {
    return `bot:${dev}:${bot.remoteBotId}`;
  }
  return `bot:${dev}:${bot.id}`;
}

export function buildGroupMentionOptions(
  bots: HostBotDto[],
  memberBotRefs: string[],
  localDeviceId?: string,
  localDeviceName?: string,
): GroupMentionOption[] {
  const inferredLocalId =
    localDeviceId?.trim() || bots.find((b) => !b.isRemote && b.deviceId)?.deviceId?.trim() || "";
  const inferredLocalName =
    localDeviceName?.trim() ||
    bots.find((b) => !b.isRemote && b.deviceName)?.deviceName?.trim() ||
    "";

  const byRef = new Map<string, HostBotDto>();
  for (const bot of bots) {
    byRef.set(botRefForHostBot(bot, inferredLocalId), bot);
  }
  const resolvedMembers = memberBotRefs.map((ref) => {
    const bot = byRef.get(ref);
    const parts = ref.split(":");
    const fallbackDevice = parts.length >= 3 ? parts[1] : inferredLocalId || "local";
    const fallbackId = parts.length >= 3 ? parts.slice(2).join(":") : ref;
    const isLocalBot = bot ? !bot.isRemote : Boolean(inferredLocalId && fallbackDevice === inferredLocalId);
    const deviceId = bot?.deviceId?.trim() || fallbackDevice;
    const rawDevName = bot?.deviceName?.trim() || (isLocalBot ? inferredLocalName : "");
    const safeDeviceName =
      rawDevName && rawDevName !== "local" && rawDevName !== deviceId
        ? rawDevName
        : isLocalBot && inferredLocalName && inferredLocalName !== "local" && inferredLocalName !== deviceId
          ? inferredLocalName
          : "";
    return {
      botRef: ref,
      botId: bot?.remoteBotId ?? bot?.id ?? fallbackId,
      botName: bot?.name ?? fallbackId,
      deviceId,
      deviceName: safeDeviceName,
      avatar: bot?.avatar ?? null,
      online: bot ? (bot.isRemote ? Boolean(bot.online) : true) : false,
    };
  });

  const nameCounts = new Map<string, number>();
  const nameDeviceCounts = new Map<string, number>();
  for (const m of resolvedMembers) {
    const nameKey = m.botName.trim().toLowerCase();
    nameCounts.set(nameKey, (nameCounts.get(nameKey) ?? 0) + 1);
    const ndKey = `${nameKey}::${m.deviceName.trim().toLowerCase()}`;
    nameDeviceCounts.set(ndKey, (nameDeviceCounts.get(ndKey) ?? 0) + 1);
  }

  const rawOptions = resolvedMembers.map((m) => {
    const nameKey = m.botName.trim().toLowerCase();
    const devLabel = m.deviceName.trim();
    const ndKey = `${nameKey}::${devLabel.toLowerCase()}`;
    const dupName = (nameCounts.get(nameKey) ?? 0) > 1;
    const dupSameDevice = (nameDeviceCounts.get(ndKey) ?? 0) > 1;
    const shortId =
      (m.botId.length <= 8 ? m.botId : m.botId.slice(-4)) || m.botRef.slice(-4);
    const mentionHandle = dupSameDevice
      ? devLabel
        ? `${m.botName} (${devLabel} · #${shortId})`
        : `${m.botName} (#${shortId})`
      : dupName && devLabel
        ? `${m.botName} (${devLabel})`
        : m.botName;
    return {
      ...m,
      mentionHandle,
    };
  });

  const used = new Map<string, number>();
  return rawOptions.map((opt) => {
    const k = opt.mentionHandle.toLowerCase();
    const n = (used.get(k) ?? 0) + 1;
    used.set(k, n);
    if (n === 1) return opt;
    const baseSuffix = opt.botId || String(n);
    let candidate = `${opt.botName} (#${baseSuffix})`;
    if (used.has(candidate.toLowerCase())) {
      candidate = `${opt.botName} (#${baseSuffix}-${n})`;
    }
    used.set(candidate.toLowerCase(), (used.get(candidate.toLowerCase()) ?? 0) + 1);
    return {
      ...opt,
      mentionHandle: candidate,
    };
  });
}

const ASCII_WORD_CHAR = /[A-Za-z0-9_.-]/;
const VALID_RIGHT_BOUNDARY = /^$|[\s.,!?;:()[\]{}"'，。！？；：（）【】、\u3400-\u9fff\uf900-\ufaff\u3040-\u30ff\uac00-\ud7af]/;

function isValidMentionLeftBoundary(text: string, atIndex: number): boolean {
  if (atIndex <= 0) return true;
  return !ASCII_WORD_CHAR.test(text[atIndex - 1] ?? "");
}

function isValidMentionRightBoundary(text: string, endIndex: number): boolean {
  if (endIndex >= text.length) return true;
  return VALID_RIGHT_BOUNDARY.test(text[endIndex] ?? "");
}

export function detectMentionTrigger(
  text: string,
  caretIndex: number,
  options?: GroupMentionOption[],
): MentionTrigger | null {
  const safeCaret = Math.max(0, Math.min(caretIndex, text.length));
  const before = text.slice(0, safeCaret);
  const atIdx = before.lastIndexOf("@");
  if (atIdx < 0) return null;
  if (!isValidMentionLeftBoundary(before, atIdx)) return null;
  const query = before.slice(atIdx + 1);
  if (/[\n\r@]/.test(query)) return null;
  if (/\s/.test(query)) {
    if (!options || options.length === 0) return null;
    const qLower = query.toLowerCase();
    const matchesHandleWithSpace = options.some(
      (opt) =>
        opt.mentionHandle.toLowerCase().includes(qLower) ||
        opt.botName.toLowerCase().includes(qLower),
    );
    if (!matchesHandleWithSpace) return null;
  }
  return {
    startIndex: atIdx,
    caretIndex: safeCaret,
    query,
  };
}

export function filterMentionOptions(
  options: GroupMentionOption[],
  query: string,
): GroupMentionOption[] {
  const q = query.trim().toLowerCase();
  if (!q) return options;
  return options.filter(
    (opt) =>
      opt.botName.toLowerCase().includes(q) ||
      opt.mentionHandle.toLowerCase().includes(q) ||
      opt.deviceName.toLowerCase().includes(q),
  );
}

export function insertMentionToken(
  text: string,
  trigger: MentionTrigger,
  option: GroupMentionOption,
): { nextText: string; nextCaret: number } {
  const prefix = text.slice(0, trigger.startIndex);
  const suffix = text.slice(trigger.caretIndex);
  const token = `@${option.mentionHandle}`;
  const needsSpace = suffix.length === 0 || !/^\s/.test(suffix);
  const insertion = needsSpace ? `${token} ` : token;
  return {
    nextText: `${prefix}${insertion}${suffix}`,
    nextCaret: prefix.length + insertion.length,
  };
}

function escapeRegExp(raw: string): string {
  return raw.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}

function collectMentionMatches(
  text: string,
  options: GroupMentionOption[],
): Array<{ start: number; end: number; text: string; botRef: string }> {
  if (!text || options.length === 0) return [];
  const sorted = [...options].sort((a, b) => b.mentionHandle.length - a.mentionHandle.length);
  const matches: Array<{ start: number; end: number; text: string; botRef: string }> = [];
  const occupied = (start: number, end: number) =>
    matches.some((m) => start < m.end && end > m.start);

  for (const opt of sorted) {
    const pattern = new RegExp(`@${escapeRegExp(opt.mentionHandle)}`, "gi");
    for (const m of text.matchAll(pattern)) {
      const start = m.index ?? -1;
      if (start < 0) continue;
      const end = start + m[0].length;
      if (occupied(start, end)) continue;
      if (!isValidMentionLeftBoundary(text, start)) continue;
      if (!isValidMentionRightBoundary(text, end)) continue;
      matches.push({ start, end, text: m[0], botRef: opt.botRef });
    }
  }
  matches.sort((a, b) => a.start - b.start);
  return matches;
}

export function extractMentionTargets(
  text: string,
  options: GroupMentionOption[],
  boundRefs: string[] = [],
): ParsedGroupMentions {
  if (options.length === 0) {
    return { cleanText: text.trim(), targetBotRefs: [], isBroadcast: true };
  }
  const matches = collectMentionMatches(text, options);
  const foundRefs: string[] = [];
  const seen = new Set<string>();
  const boundSet = new Set(boundRefs);
  const validBotRefs = new Set(options.map((o) => o.botRef));

  for (const m of matches) {
    if (!seen.has(m.botRef)) {
      seen.add(m.botRef);
      foundRefs.push(m.botRef);
    }
  }
  // Keep explicit structured bindings for options whose handle is still in text
  for (const ref of boundSet) {
    if (validBotRefs.has(ref) && !seen.has(ref)) {
      const opt = options.find((o) => o.botRef === ref);
      if (opt && text.toLowerCase().includes(`@${opt.mentionHandle.toLowerCase()}`)) {
        seen.add(ref);
        foundRefs.push(ref);
      }
    }
  }

  return {
    cleanText: text.trim(),
    targetBotRefs: foundRefs,
    isBroadcast: foundRefs.length === 0,
  };
}

export function splitMentionHighlightSegments(
  text: string,
  options: GroupMentionOption[],
): MentionTextSegment[] {
  if (!text || options.length === 0) return [{ text }];
  const matches = collectMentionMatches(text, options);
  if (matches.length === 0) return [{ text }];
  const segments: MentionTextSegment[] = [];
  let cursor = 0;
  for (const m of matches) {
    if (m.start > cursor) {
      segments.push({ text: text.slice(cursor, m.start) });
    }
    segments.push({ text: m.text, botRef: m.botRef });
    cursor = m.end;
  }
  if (cursor < text.length) {
    segments.push({ text: text.slice(cursor) });
  }
  return segments.length > 0 ? segments : [{ text }];
}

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

export function botRefForHostBot(bot: HostBotDto): string {
  if (bot.isRemote && bot.remoteBotId) {
    return `bot:${bot.deviceId || "local"}:${bot.remoteBotId}`;
  }
  return `bot:${bot.deviceId || "local"}:${bot.id}`;
}

export function buildGroupMentionOptions(
  bots: HostBotDto[],
  memberBotRefs: string[],
): GroupMentionOption[] {
  const byRef = new Map<string, HostBotDto>();
  for (const bot of bots) {
    byRef.set(botRefForHostBot(bot), bot);
  }
  const resolvedMembers = memberBotRefs.map((ref) => {
    const bot = byRef.get(ref);
    const parts = ref.split(":");
    const fallbackDevice = parts.length >= 3 ? parts[1] : "local";
    const fallbackId = parts.length >= 3 ? parts.slice(2).join(":") : ref;
    return {
      botRef: ref,
      botId: bot?.id ?? fallbackId,
      botName: bot?.name ?? fallbackId,
      deviceId: bot?.deviceId || fallbackDevice,
      deviceName: bot?.deviceName || fallbackDevice,
      avatar: bot?.avatar ?? null,
      online: bot ? (bot.isRemote ? Boolean(bot.online) : true) : false,
    };
  });

  const nameCounts = new Map<string, number>();
  for (const m of resolvedMembers) {
    const key = m.botName.trim().toLowerCase();
    nameCounts.set(key, (nameCounts.get(key) ?? 0) + 1);
  }

  return resolvedMembers.map((m) => {
    const dup = (nameCounts.get(m.botName.trim().toLowerCase()) ?? 0) > 1;
    const mentionHandle = dup ? `${m.botName} (${m.deviceName || m.deviceId})` : m.botName;
    return {
      ...m,
      mentionHandle,
    };
  });
}

export function detectMentionTrigger(text: string, caretIndex: number): MentionTrigger | null {
  const safeCaret = Math.max(0, Math.min(caretIndex, text.length));
  const before = text.slice(0, safeCaret);
  const atIdx = before.lastIndexOf("@");
  if (atIdx < 0) return null;
  if (atIdx > 0 && !/\s/.test(before[atIdx - 1])) return null;
  const query = before.slice(atIdx + 1);
  if (/[\n\r]/.test(query)) return null;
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

export function extractMentionTargets(
  text: string,
  options: GroupMentionOption[],
): ParsedGroupMentions {
  if (options.length === 0) {
    return { cleanText: text.trim(), targetBotRefs: [], isBroadcast: true };
  }
  const sorted = [...options].sort((a, b) => b.mentionHandle.length - a.mentionHandle.length);
  const foundRefs: string[] = [];
  const seen = new Set<string>();

  for (const opt of sorted) {
    const pattern = new RegExp(
      `(^|\\s)@${escapeRegExp(opt.mentionHandle)}(?=\\s|$|[,.!?，。！？：:])`,
      "gi",
    );
    if (pattern.test(text) && !seen.has(opt.botRef)) {
      seen.add(opt.botRef);
      foundRefs.push(opt.botRef);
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
  const sorted = [...options].sort((a, b) => b.mentionHandle.length - a.mentionHandle.length);
  const handleMap = new Map<string, string>();
  const alts: string[] = [];
  for (const opt of sorted) {
    const token = `@${opt.mentionHandle}`;
    handleMap.set(token.toLowerCase(), opt.botRef);
    alts.push(escapeRegExp(token));
  }
  if (alts.length === 0) return [{ text }];
  const re = new RegExp(`(${alts.join("|")})(?=\\s|$|[,.!?，。！？：:])`, "gi");
  const segments: MentionTextSegment[] = [];
  let cursor = 0;
  for (const match of text.matchAll(re)) {
    const idx = match.index ?? 0;
    const prevChar = idx > 0 ? text[idx - 1] : "";
    if (idx > 0 && !/\s/.test(prevChar)) continue;
    if (idx > cursor) {
      segments.push({ text: text.slice(cursor, idx) });
    }
    const matchedText = match[0];
    segments.push({
      text: matchedText,
      botRef: handleMap.get(matchedText.toLowerCase()),
    });
    cursor = idx + matchedText.length;
  }
  if (cursor < text.length) {
    segments.push({ text: text.slice(cursor) });
  }
  return segments.length > 0 ? segments : [{ text }];
}

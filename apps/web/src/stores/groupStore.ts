import { create } from "zustand";
import { HostClient } from "../api/hostClient";
import type {
  CreateGroupRequest,
  GroupMessageDto,
  GroupMessageImageDto,
  GroupReplyDto,
  ProjectGroupDto,
  UpdateGroupRequest,
} from "../api/types";

interface GroupState {
  groups: ProjectGroupDto[];
  selectedGroupId: string | null;
  messagesByGroup: Record<string, GroupMessageDto[]>;
  hasMoreByGroup: Record<string, boolean>;
  nextBeforeByGroup: Record<string, number | null>;
  loadingByGroup: Record<string, boolean>;
  streamingTextByKey: Record<string, string>;

  setSelectedGroupId: (groupId: string | null) => void;
  refreshGroups: (client: HostClient, forceRemote?: boolean) => Promise<ProjectGroupDto[]>;
  createGroup: (client: HostClient, req: CreateGroupRequest) => Promise<ProjectGroupDto>;
  updateGroup: (
    client: HostClient,
    groupId: string,
    req: UpdateGroupRequest,
  ) => Promise<ProjectGroupDto>;
  deleteGroup: (client: HostClient, groupId: string) => Promise<void>;
  inviteMembers: (client: HostClient, groupId: string, botRefs: string[]) => Promise<ProjectGroupDto>;
  kickMember: (client: HostClient, groupId: string, botRef: string) => Promise<ProjectGroupDto>;
  loadMessages: (client: HostClient, groupId: string) => Promise<void>;
  loadMoreMessages: (client: HostClient, groupId: string) => Promise<void>;
  sendMessage: (
    client: HostClient,
    groupId: string,
    text: string,
    targetBotRefs?: string[],
    images?: GroupMessageImageDto[],
  ) => Promise<GroupMessageDto>;
  retryReply: (
    client: HostClient,
    groupId: string,
    messageId: string,
    botRef: string,
  ) => Promise<void>;
  answerQuestion: (
    client: HostClient,
    groupId: string,
    messageId: string,
    requestId: string,
    botRef: string,
    answers: Array<{ questionId: string; selected: string[]; custom?: string | null; skipped?: boolean }>,
  ) => Promise<void>;
  cancelQuestion: (
    client: HostClient,
    groupId: string,
    messageId: string,
    requestId: string,
    botRef: string,
  ) => Promise<void>;

  applyGroupsChanged: (groups: ProjectGroupDto[]) => void;
  applyMessageAdded: (message: GroupMessageDto) => void;
  applyReplyUpdated: (reply: GroupReplyDto) => void;
  applyReplyDelta: (groupId: string, messageId: string, botRef: string, delta: string) => void;
  reset: () => void;
}

export function replyStreamKey(groupId: string, messageId: string, botRef: string): string {
  return `${groupId}:${messageId}:${botRef}`;
}

function truncateGroupPreview(raw: string): string {
  const clean = raw.replace(/\s+/g, " ").trim();
  if (!clean) return "";
  return clean.length <= 120 ? clean : `${clean.slice(0, 119).trimEnd()}…`;
}

function patchGroupPreview(
  groups: ProjectGroupDto[],
  groupId: string,
  rawPreview: string,
  ts: number,
): ProjectGroupDto[] {
  const snippet = truncateGroupPreview(rawPreview);
  if (!snippet || !Number.isFinite(ts) || ts <= 0) return groups;
  return groups.map((g) => {
    if (g.id !== groupId) return g;
    if ((g.lastMessageAt ?? 0) > ts) return g;
    return {
      ...g,
      lastMessagePreview: snippet,
      lastMessageAt: ts,
      updatedAt: Math.max(g.updatedAt, ts),
    };
  });
}

function mergeMessages(
  existing: GroupMessageDto[],
  incoming: GroupMessageDto[],
): GroupMessageDto[] {
  const byId = new Map<string, GroupMessageDto>();
  for (const m of existing) byId.set(m.id, m);
  for (const m of incoming) {
    const prev = byId.get(m.id);
    if (!prev) {
      byId.set(m.id, m);
    } else {
      const byRef = new Map<string, GroupReplyDto>();
      for (const r of prev.replies) byRef.set(r.botRef, r);
      for (const r of m.replies) {
        const cur = byRef.get(r.botRef);
        const rTerminal =
          r.status === "done" ||
          r.status === "offline" ||
          r.status === "error" ||
          r.status === "aborted";
        const curTerminal =
          cur &&
          (cur.status === "done" ||
            cur.status === "offline" ||
            cur.status === "error" ||
            cur.status === "aborted");
        if (!cur || r.updatedAt >= cur.updatedAt || (rTerminal && !curTerminal)) {
          byRef.set(r.botRef, r);
        }
      }
      byId.set(m.id, {
        ...m,
        replies: Array.from(byRef.values()),
      });
    }
  }
  return Array.from(byId.values()).sort(
    (a, b) => a.seq - b.seq || a.createdAt - b.createdAt || a.id.localeCompare(b.id),
  );
}

export const useGroupStore = create<GroupState>((set, get) => ({
  groups: [],
  selectedGroupId: null,
  messagesByGroup: {},
  hasMoreByGroup: {},
  nextBeforeByGroup: {},
  loadingByGroup: {},
  streamingTextByKey: {},

  setSelectedGroupId: (groupId) => set({ selectedGroupId: groupId }),

  refreshGroups: async (client, forceRemote = false) => {
    const groups = await client.listGroups(forceRemote);
    set((s) => ({
      groups,
      selectedGroupId:
        s.selectedGroupId && groups.some((g) => g.id === s.selectedGroupId)
          ? s.selectedGroupId
          : null,
    }));
    return groups;
  },

  createGroup: async (client, req) => {
    const created = await client.createGroup(req);
    set((s) => ({
      groups: [...s.groups.filter((g) => g.id !== created.id), created],
      selectedGroupId: created.id,
    }));
    return created;
  },

  updateGroup: async (client, groupId, req) => {
    const updated = await client.updateGroup(groupId, req);
    set((s) => ({
      groups: s.groups.map((g) => (g.id === updated.id ? updated : g)),
    }));
    return updated;
  },

  deleteGroup: async (client, groupId) => {
    await client.deleteGroup(groupId);
    set((s) => {
      const nextMsgs = { ...s.messagesByGroup };
      delete nextMsgs[groupId];
      return {
        groups: s.groups.filter((g) => g.id !== groupId),
        selectedGroupId: s.selectedGroupId === groupId ? null : s.selectedGroupId,
        messagesByGroup: nextMsgs,
      };
    });
  },

  inviteMembers: async (client, groupId, botRefs) => {
    const updated = await client.inviteGroupMembers(groupId, botRefs);
    set((s) => ({
      groups: s.groups.map((g) => (g.id === updated.id ? updated : g)),
    }));
    return updated;
  },

  kickMember: async (client, groupId, botRef) => {
    const updated = await client.kickGroupMember(groupId, botRef);
    set((s) => ({
      groups: s.groups.map((g) => (g.id === updated.id ? updated : g)),
    }));
    return updated;
  },

  loadMessages: async (client, groupId) => {
    set((s) => ({ loadingByGroup: { ...s.loadingByGroup, [groupId]: true } }));
    try {
      const page = await client.listGroupMessages(groupId, 40);
      set((s) => ({
        messagesByGroup: {
          ...s.messagesByGroup,
          [groupId]: mergeMessages(s.messagesByGroup[groupId] ?? [], page.messages),
        },
        hasMoreByGroup: { ...s.hasMoreByGroup, [groupId]: page.hasMore },
        nextBeforeByGroup: { ...s.nextBeforeByGroup, [groupId]: page.nextBefore ?? null },
        loadingByGroup: { ...s.loadingByGroup, [groupId]: false },
      }));
    } catch {
      set((s) => ({ loadingByGroup: { ...s.loadingByGroup, [groupId]: false } }));
    }
  },

  loadMoreMessages: async (client, groupId) => {
    const before = get().nextBeforeByGroup[groupId];
    if (!before || get().loadingByGroup[groupId]) return;
    set((s) => ({ loadingByGroup: { ...s.loadingByGroup, [groupId]: true } }));
    try {
      const page = await client.listGroupMessages(groupId, 40, before);
      set((s) => ({
        messagesByGroup: {
          ...s.messagesByGroup,
          [groupId]: mergeMessages(s.messagesByGroup[groupId] ?? [], page.messages),
        },
        hasMoreByGroup: { ...s.hasMoreByGroup, [groupId]: page.hasMore },
        nextBeforeByGroup: { ...s.nextBeforeByGroup, [groupId]: page.nextBefore ?? null },
        loadingByGroup: { ...s.loadingByGroup, [groupId]: false },
      }));
    } catch {
      set((s) => ({ loadingByGroup: { ...s.loadingByGroup, [groupId]: false } }));
    }
  },

  sendMessage: async (client, groupId, text, targetBotRefs = [], images = []) => {
    const created = await client.sendGroupMessage(groupId, {
      text,
      targetBotRefs,
      images,
    });
    get().applyMessageAdded(created);
    return created;
  },

  retryReply: async (client, groupId, messageId, botRef) => {
    const key = replyStreamKey(groupId, messageId, botRef);
    set((s) => {
      const nextStream = { ...s.streamingTextByKey };
      delete nextStream[key];
      return { streamingTextByKey: nextStream };
    });
    const updated = await client.retryGroupReply(groupId, messageId, botRef);
    get().applyReplyUpdated(updated);
  },

  answerQuestion: async (client, groupId, messageId, requestId, botRef, answers) => {
    await client.answerGroupQuestion(groupId, messageId, requestId, botRef, answers);
  },

  cancelQuestion: async (client, groupId, messageId, requestId, botRef) => {
    await client.cancelGroupQuestion(groupId, messageId, requestId, botRef);
  },

  applyGroupsChanged: (groups) =>
    set((s) => ({
      groups,
      selectedGroupId:
        s.selectedGroupId && !groups.some((g) => g.id === s.selectedGroupId)
          ? null
          : s.selectedGroupId,
    })),

  applyMessageAdded: (message) =>
    set((s) => ({
      groups: patchGroupPreview(s.groups, message.groupId, message.text, message.createdAt),
      messagesByGroup: {
        ...s.messagesByGroup,
        [message.groupId]: mergeMessages(s.messagesByGroup[message.groupId] ?? [], [message]),
      },
    })),

  applyReplyUpdated: (reply) =>
    set((s) => {
      const list = s.messagesByGroup[reply.groupId] ?? [];
      const key = replyStreamKey(reply.groupId, reply.messageId, reply.botRef);
      const isTerminal =
        reply.status === "done" ||
        reply.status === "offline" ||
        reply.status === "error" ||
        reply.status === "aborted";
      const nextStream = { ...s.streamingTextByKey };
      if (isTerminal || reply.text.length >= (nextStream[key]?.length ?? 0)) {
        delete nextStream[key];
      }
      const nextGroups = reply.text.trim()
        ? patchGroupPreview(s.groups, reply.groupId, `${reply.botName}: ${reply.text}`, reply.updatedAt)
        : s.groups;
      return {
        groups: nextGroups,
        streamingTextByKey: nextStream,
        messagesByGroup: {
          ...s.messagesByGroup,
          [reply.groupId]: list.map((m) =>
            m.id !== reply.messageId
              ? m
              : {
                  ...m,
                  replies: m.replies.some((r) => r.botRef === reply.botRef)
                    ? m.replies.map((r) => (r.botRef === reply.botRef ? reply : r))
                    : [...m.replies, reply],
                },
          ),
        },
      };
    }),

  applyReplyDelta: (groupId, messageId, botRef, delta) =>
    set((s) => {
      const key = replyStreamKey(groupId, messageId, botRef);
      const msg = (s.messagesByGroup[groupId] ?? []).find((m) => m.id === messageId);
      const existingText = msg?.replies.find((r) => r.botRef === botRef)?.text ?? "";
      const base = s.streamingTextByKey[key] ?? existingText;
      return {
        streamingTextByKey: {
          ...s.streamingTextByKey,
          [key]: base + delta,
        },
      };
    }),

  reset: () =>
    set({
      groups: [],
      selectedGroupId: null,
      messagesByGroup: {},
      hasMoreByGroup: {},
      nextBeforeByGroup: {},
      loadingByGroup: {},
      streamingTextByKey: {},
    }),
}));

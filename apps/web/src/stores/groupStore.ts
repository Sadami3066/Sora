import { create } from "zustand";
import { HostClient } from "../api/hostClient";
import type {
  CreateGroupRequest,
  GroupAttachmentMetaDto,
  GroupAttachmentProgressEvent,
  GroupMessageDto,
  GroupMessageImageDto,
  GroupReplyDto,
  ProjectGroupDto,
  UpdateGroupRequest,
} from "../api/types";

export function attachmentProgressKey(
  messageId: string,
  attachmentId: string,
  targetDeviceId: string,
): string {
  return `${messageId}:${attachmentId}:${targetDeviceId}`;
}

interface GroupState {
  groups: ProjectGroupDto[];
  selectedGroupId: string | null;
  viewingGroupId: string | null;
  messagesByGroup: Record<string, GroupMessageDto[]>;
  hasMoreByGroup: Record<string, boolean>;
  nextBeforeByGroup: Record<string, number | null>;
  loadingByGroup: Record<string, boolean>;
  streamingTextByKey: Record<string, string>;
  attachmentProgress: Record<string, GroupAttachmentProgressEvent>;
  busyByGroup: Record<string, boolean>;
  questionByGroup: Record<string, boolean>;
  unreadByGroup: Record<string, boolean>;

  setSelectedGroupId: (groupId: string | null) => void;
  setViewingGroupId: (groupId: string | null) => void;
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
    mode?: "queue" | "steer",
    attachments?: GroupAttachmentMetaDto[],
  ) => Promise<GroupMessageDto>;
  stopGroup: (
    client: HostClient,
    groupId: string,
    opts?: { botRef?: string; messageId?: string; cancelQueued?: boolean },
  ) => Promise<void>;
  cancelQueuedReply: (
    client: HostClient,
    groupId: string,
    messageId: string,
    botRef: string,
  ) => Promise<void>;
  promoteQueuedReply: (
    client: HostClient,
    groupId: string,
    messageId: string,
    botRef: string,
  ) => Promise<void>;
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
  applyGroupPreviewUpdated: (
    groupId: string,
    lastMessagePreview: string | null,
    lastMessageAt: number | null,
  ) => void;
  applyMessageAdded: (message: GroupMessageDto) => void;
  applyReplyUpdated: (reply: GroupReplyDto) => void;
  applyReplyDelta: (
    groupId: string,
    messageId: string,
    botRef: string,
    delta: string,
    runId?: string | null,
  ) => void;
  applyAttachmentProgress: (event: GroupAttachmentProgressEvent) => void;
  reset: () => void;
}

export function replyStreamKey(
  groupId: string,
  messageId: string,
  botRef: string,
  attempt = 1,
): string {
  return `${groupId}:${messageId}:${botRef}:a${attempt}`;
}

function isTerminalReplyStatus(status: GroupReplyDto["status"]): boolean {
  return status === "done" || status === "offline" || status === "error" || status === "aborted";
}

function shouldKeepCurrentReply(cur: GroupReplyDto, incoming: GroupReplyDto): boolean {
  const incAttempt = incoming.attempt ?? 1;
  const curAttempt = cur.attempt ?? 1;
  if (incAttempt < curAttempt) return true;
  if (incAttempt > curAttempt) return false;
  const curTerminal = isTerminalReplyStatus(cur.status);
  const incTerminal = isTerminalReplyStatus(incoming.status);
  if (curTerminal && !incTerminal) return true;
  const incRev = incoming.revision ?? 0;
  const curRev = cur.revision ?? 0;
  if (incRev > 0 && curRev > 0) {
    if (incRev !== curRev) return incRev < curRev;
    if (curTerminal && incTerminal) {
      return cur.text.length > incoming.text.length && incoming.updatedAt <= cur.updatedAt;
    }
    return cur.updatedAt > incoming.updatedAt;
  }
  if (incRev === 0 && curRev > 0 && !incTerminal) return true;
  if (curTerminal && incTerminal && cur.updatedAt >= incoming.updatedAt) {
    return cur.updatedAt > incoming.updatedAt || cur.text.length > incoming.text.length;
  }
  return cur.updatedAt > incoming.updatedAt && !(incTerminal && !curTerminal);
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

export function orderGroupReplies(
  replies: GroupReplyDto[],
  targetBotRefs: string[],
): GroupReplyDto[] {
  if (replies.length <= 1) return replies;
  const indexByRef = new Map<string, number>();
  targetBotRefs.forEach((ref, idx) => {
    if (!indexByRef.has(ref)) indexByRef.set(ref, idx);
  });
  return [...replies].sort((a, b) => {
    const ia = indexByRef.get(a.botRef) ?? Number.MAX_SAFE_INTEGER;
    const ib = indexByRef.get(b.botRef) ?? Number.MAX_SAFE_INTEGER;
    if (ia !== ib) return ia - ib;
    return a.botRef.localeCompare(b.botRef);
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
      byId.set(m.id, {
        ...m,
        replies: orderGroupReplies(m.replies, m.targetBotRefs),
      });
    } else {
      const byRef = new Map<string, GroupReplyDto>();
      for (const r of prev.replies) byRef.set(r.botRef, r);
      for (const r of m.replies) {
        const cur = byRef.get(r.botRef);
        if (!cur || !shouldKeepCurrentReply(cur, r)) {
          byRef.set(r.botRef, r);
        }
      }
      byId.set(m.id, {
        ...m,
        seq: m.seq > 0 ? m.seq : prev.seq,
        replies: orderGroupReplies(Array.from(byRef.values()), m.targetBotRefs),
      });
    }
  }
  return Array.from(byId.values()).sort(
    (a, b) =>
      (a.seq > 0 ? 0 : 1) - (b.seq > 0 ? 0 : 1) ||
      a.seq - b.seq ||
      a.createdAt - b.createdAt ||
      a.id.localeCompare(b.id),
  );
}

function computeGroupActivity(messages: GroupMessageDto[]): { busy: boolean; hasQuestion: boolean } {
  let busy = false;
  let hasQuestion = false;
  for (const m of messages) {
    for (const r of m.replies) {
      if (r.pendingQuestion) hasQuestion = true;
      if (r.status === "pending" || r.status === "queued" || r.status === "running") {
        busy = true;
      }
    }
  }
  return { busy, hasQuestion };
}

function pruneGroupFlagMap(
  source: Record<string, boolean>,
  activeIds: Set<string>,
): Record<string, boolean> {
  const next: Record<string, boolean> = {};
  for (const [gid, val] of Object.entries(source)) {
    if (activeIds.has(gid) && val) next[gid] = true;
  }
  return next;
}

export const useGroupStore = create<GroupState>((set, get) => ({
  groups: [],
  selectedGroupId: null,
  viewingGroupId: null,
  messagesByGroup: {},
  hasMoreByGroup: {},
  nextBeforeByGroup: {},
  loadingByGroup: {},
  streamingTextByKey: {},
  attachmentProgress: {},
  busyByGroup: {},
  questionByGroup: {},
  unreadByGroup: {},

  setSelectedGroupId: (groupId) => set({ selectedGroupId: groupId }),

  setViewingGroupId: (groupId) =>
    set((s) => {
      if (s.viewingGroupId === groupId && (!groupId || !s.unreadByGroup[groupId])) {
        return s;
      }
      const nextUnread = { ...s.unreadByGroup };
      if (groupId) delete nextUnread[groupId];
      return {
        viewingGroupId: groupId,
        unreadByGroup: nextUnread,
      };
    }),

  refreshGroups: async (client, forceRemote = false) => {
    const groups = await client.listGroups(forceRemote);
    get().applyGroupsChanged(groups);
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
    void import("./workbenchStore").then(({ useWorkbenchStore }) => {
      useWorkbenchStore.getState().pruneScope(`group:${groupId}`);
    });
    set((s) => {
      const nextMsgs = { ...s.messagesByGroup };
      delete nextMsgs[groupId];
      const nextHasMore = { ...s.hasMoreByGroup };
      delete nextHasMore[groupId];
      const nextBefore = { ...s.nextBeforeByGroup };
      delete nextBefore[groupId];
      const nextLoading = { ...s.loadingByGroup };
      delete nextLoading[groupId];
      const nextStream: Record<string, string> = {};
      const prefix = `${groupId}:`;
      for (const [k, v] of Object.entries(s.streamingTextByKey)) {
        if (!k.startsWith(prefix)) nextStream[k] = v;
      }
      const nextBusy = { ...s.busyByGroup };
      delete nextBusy[groupId];
      const nextQuestion = { ...s.questionByGroup };
      delete nextQuestion[groupId];
      const nextUnread = { ...s.unreadByGroup };
      delete nextUnread[groupId];
      return {
        groups: s.groups.filter((g) => g.id !== groupId),
        selectedGroupId: s.selectedGroupId === groupId ? null : s.selectedGroupId,
        viewingGroupId: s.viewingGroupId === groupId ? null : s.viewingGroupId,
        messagesByGroup: nextMsgs,
        hasMoreByGroup: nextHasMore,
        nextBeforeByGroup: nextBefore,
        loadingByGroup: nextLoading,
        streamingTextByKey: nextStream,
        busyByGroup: nextBusy,
        questionByGroup: nextQuestion,
        unreadByGroup: nextUnread,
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
      set((s) => {
        const existing = s.messagesByGroup[groupId] ?? [];
        const oldestExistingSeq = existing.find((m) => m.seq > 0)?.seq;
        const oldestPageSeq = page.messages.find((m) => m.seq > 0)?.seq;
        const alreadyLoadedOlder =
          oldestExistingSeq !== undefined &&
          oldestPageSeq !== undefined &&
          oldestExistingSeq < oldestPageSeq &&
          s.hasMoreByGroup[groupId] !== undefined;
        const merged = mergeMessages(existing, page.messages);
        const activity = computeGroupActivity(merged);
        const nextUnread = { ...s.unreadByGroup };
        if (s.viewingGroupId === groupId) delete nextUnread[groupId];
        return {
          messagesByGroup: {
            ...s.messagesByGroup,
            [groupId]: merged,
          },
          hasMoreByGroup: {
            ...s.hasMoreByGroup,
            [groupId]: alreadyLoadedOlder ? s.hasMoreByGroup[groupId] : page.hasMore,
          },
          nextBeforeByGroup: {
            ...s.nextBeforeByGroup,
            [groupId]: alreadyLoadedOlder
              ? (s.nextBeforeByGroup[groupId] ?? null)
              : (page.nextBefore ?? null),
          },
          loadingByGroup: { ...s.loadingByGroup, [groupId]: false },
          busyByGroup: { ...s.busyByGroup, [groupId]: activity.busy },
          questionByGroup: { ...s.questionByGroup, [groupId]: activity.hasQuestion },
          unreadByGroup: nextUnread,
        };
      });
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

  sendMessage: async (client, groupId, text, targetBotRefs = [], images = [], mode, attachments = []) => {
    const created = await client.sendGroupMessage(groupId, {
      text,
      targetBotRefs,
      images,
      attachments,
      ...(mode ? { mode } : {}),
    });
    get().applyMessageAdded(created);
    return created;
  },

  stopGroup: async (client, groupId, opts = {}) => {
    await client.stopGroup(groupId, opts);
  },

  cancelQueuedReply: async (client, groupId, messageId, botRef) => {
    const updated = await client.cancelGroupQueuedReply(groupId, messageId, botRef);
    get().applyReplyUpdated(updated);
  },

  promoteQueuedReply: async (client, groupId, messageId, botRef) => {
    const updated = await client.promoteGroupQueuedReply(groupId, messageId, botRef);
    get().applyReplyUpdated(updated);
  },

  retryReply: async (client, groupId, messageId, botRef) => {
    const updated = await client.retryGroupReply(groupId, messageId, botRef);
    set((s) => {
      const nextStream: Record<string, string> = {};
      const prefix = `${groupId}:${messageId}:${botRef}`;
      for (const [k, v] of Object.entries(s.streamingTextByKey)) {
        if (!k.startsWith(prefix)) nextStream[k] = v;
      }
      return { streamingTextByKey: nextStream };
    });
    get().applyReplyUpdated(updated);
  },

  answerQuestion: async (client, groupId, messageId, requestId, botRef, answers) => {
    await client.answerGroupQuestion(groupId, messageId, requestId, botRef, answers);
  },

  cancelQuestion: async (client, groupId, messageId, requestId, botRef) => {
    await client.cancelGroupQuestion(groupId, messageId, requestId, botRef);
  },

  applyGroupsChanged: (groups) =>
    set((s) => {
      const activeIds = new Set(groups.map((g) => g.id));
      const nextMsgs: Record<string, GroupMessageDto[]> = {};
      const nextHasMore: Record<string, boolean> = {};
      const nextBefore: Record<string, number | null> = {};
      const nextLoading: Record<string, boolean> = {};
      const nextStream: Record<string, string> = {};
      const remainingMsgIds = new Set<string>();
      for (const [gid, msgs] of Object.entries(s.messagesByGroup)) {
        if (activeIds.has(gid)) {
          nextMsgs[gid] = msgs;
          for (const m of msgs) remainingMsgIds.add(m.id);
        }
      }
      for (const [gid, hm] of Object.entries(s.hasMoreByGroup)) {
        if (activeIds.has(gid)) nextHasMore[gid] = hm;
      }
      for (const [gid, nb] of Object.entries(s.nextBeforeByGroup)) {
        if (activeIds.has(gid)) nextBefore[gid] = nb;
      }
      for (const [gid, loading] of Object.entries(s.loadingByGroup)) {
        if (activeIds.has(gid)) nextLoading[gid] = loading;
      }
      for (const [k, v] of Object.entries(s.streamingTextByKey)) {
        const gid = k.split(":")[0];
        if (gid && activeIds.has(gid)) nextStream[k] = v;
      }
      const nextAttProgress: Record<string, GroupAttachmentProgressEvent> = {};
      for (const [k, ev] of Object.entries(s.attachmentProgress)) {
        const msgId = ev?.messageId ?? k.split(":")[0];
        if (remainingMsgIds.has(msgId)) nextAttProgress[k] = ev;
      }
      return {
        groups,
        selectedGroupId:
          s.selectedGroupId && !activeIds.has(s.selectedGroupId) ? null : s.selectedGroupId,
        viewingGroupId:
          s.viewingGroupId && !activeIds.has(s.viewingGroupId) ? null : s.viewingGroupId,
        messagesByGroup: nextMsgs,
        hasMoreByGroup: nextHasMore,
        nextBeforeByGroup: nextBefore,
        loadingByGroup: nextLoading,
        streamingTextByKey: nextStream,
        attachmentProgress: nextAttProgress,
        busyByGroup: pruneGroupFlagMap(s.busyByGroup, activeIds),
        questionByGroup: pruneGroupFlagMap(s.questionByGroup, activeIds),
        unreadByGroup: pruneGroupFlagMap(s.unreadByGroup, activeIds),
      };
    }),

  applyGroupPreviewUpdated: (groupId, lastMessagePreview, lastMessageAt) =>
    set((s) => {
      if (!lastMessagePreview || !lastMessageAt || lastMessageAt <= 0) return s;
      const existing = s.groups.find((g) => g.id === groupId);
      const isNewer = !existing?.lastMessageAt || lastMessageAt > existing.lastMessageAt;
      const nextUnread =
        isNewer && s.viewingGroupId !== groupId
          ? { ...s.unreadByGroup, [groupId]: true }
          : s.unreadByGroup;
      return {
        groups: patchGroupPreview(s.groups, groupId, lastMessagePreview, lastMessageAt),
        unreadByGroup: nextUnread,
      };
    }),

  applyMessageAdded: (message) =>
    set((s) => {
      const snippet =
        message.text.trim() ||
        (message.images.length > 0
          ? "[图片]"
          : (message.attachments?.length ?? 0) > 0
            ? "[文件]"
            : "");
      const merged = mergeMessages(s.messagesByGroup[message.groupId] ?? [], [message]);
      const activity = computeGroupActivity(merged);
      const nextUnread =
        s.viewingGroupId !== message.groupId
          ? { ...s.unreadByGroup, [message.groupId]: true }
          : s.unreadByGroup;
      return {
        groups: snippet
          ? patchGroupPreview(s.groups, message.groupId, snippet, message.createdAt)
          : s.groups,
        messagesByGroup: {
          ...s.messagesByGroup,
          [message.groupId]: merged,
        },
        busyByGroup: { ...s.busyByGroup, [message.groupId]: activity.busy },
        questionByGroup: { ...s.questionByGroup, [message.groupId]: activity.hasQuestion },
        unreadByGroup: nextUnread,
      };
    }),

  applyReplyUpdated: (reply) =>
    set((s) => {
      const list = s.messagesByGroup[reply.groupId] ?? [];
      const targetMsg = list.find((m) => m.id === reply.messageId);
      const curReply = targetMsg?.replies.find((r) => r.botRef === reply.botRef);
      if (curReply && shouldKeepCurrentReply(curReply, reply)) {
        return s;
      }
      const key = replyStreamKey(
        reply.groupId,
        reply.messageId,
        reply.botRef,
        reply.attempt ?? 1,
      );
      const isTerminal = isTerminalReplyStatus(reply.status);
      const nextStream = { ...s.streamingTextByKey };
      if (isTerminal || reply.text.length >= (nextStream[key]?.length ?? 0)) {
        delete nextStream[key];
      }
      const nextGroups = reply.text.trim()
        ? patchGroupPreview(s.groups, reply.groupId, `${reply.botName}: ${reply.text}`, reply.updatedAt)
        : s.groups;
      const nextList = list.map((m) =>
        m.id !== reply.messageId
          ? m
          : {
              ...m,
              replies: orderGroupReplies(
                m.replies.some((r) => r.botRef === reply.botRef)
                  ? m.replies.map((r) => (r.botRef === reply.botRef ? reply : r))
                  : [...m.replies, reply],
                m.targetBotRefs,
              ),
            },
      );
      const activity = targetMsg
        ? computeGroupActivity(nextList)
        : {
            busy:
              reply.status === "pending" ||
              reply.status === "queued" ||
              reply.status === "running",
            hasQuestion: Boolean(reply.pendingQuestion),
          };
      const markUnread =
        s.viewingGroupId !== reply.groupId &&
        (Boolean(reply.pendingQuestion) ||
          (reply.status === "done" && reply.text.trim().length > 0));
      return {
        groups: nextGroups,
        streamingTextByKey: nextStream,
        messagesByGroup: {
          ...s.messagesByGroup,
          [reply.groupId]: nextList,
        },
        busyByGroup: { ...s.busyByGroup, [reply.groupId]: activity.busy },
        questionByGroup: { ...s.questionByGroup, [reply.groupId]: activity.hasQuestion },
        unreadByGroup: markUnread
          ? { ...s.unreadByGroup, [reply.groupId]: true }
          : s.unreadByGroup,
      };
    }),

  applyReplyDelta: (groupId, messageId, botRef, delta, runId = null) =>
    set((s) => {
      const msg = (s.messagesByGroup[groupId] ?? []).find((m) => m.id === messageId);
      const existingReply = msg?.replies.find((r) => r.botRef === botRef);
      if (existingReply && isTerminalReplyStatus(existingReply.status)) {
        return s;
      }
      if (runId && existingReply?.runId && existingReply.runId !== runId) {
        return s;
      }
      const key = replyStreamKey(groupId, messageId, botRef, existingReply?.attempt ?? 1);
      const existingText = existingReply?.text ?? "";
      const base = s.streamingTextByKey[key] ?? existingText;
      return {
        streamingTextByKey: {
          ...s.streamingTextByKey,
          [key]: base + delta,
        },
      };
    }),

  applyAttachmentProgress: (event) =>
    set((s) => {
      const key = attachmentProgressKey(
        event.messageId,
        event.attachmentId,
        event.targetDeviceId,
      );
      return {
        attachmentProgress: {
          ...s.attachmentProgress,
          [key]: event,
        },
      };
    }),

  reset: () =>
    set({
      groups: [],
      selectedGroupId: null,
      viewingGroupId: null,
      messagesByGroup: {},
      hasMoreByGroup: {},
      nextBeforeByGroup: {},
      loadingByGroup: {},
      streamingTextByKey: {},
      attachmentProgress: {},
      busyByGroup: {},
      questionByGroup: {},
      unreadByGroup: {},
    }),
}));

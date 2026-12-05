import { describe, expect, it } from "vitest";
import type { HostClient } from "../api/hostClient";
import type { GroupMessageDto, GroupReplyDto, ProjectGroupDto } from "../api/types";
import { replyStreamKey, useGroupStore } from "../stores/groupStore";

function makeReply(overrides: Partial<GroupReplyDto> = {}): GroupReplyDto {
  return {
    messageId: "gmsg_1",
    groupId: "grp_1",
    botRef: "bot:pc:coder",
    botName: "Coder",
    deviceId: "pc",
    status: "pending",
    text: "",
    cards: [],
    updatedAt: 1000,
    attempt: 1,
    revision: 0,
    ...overrides,
  };
}

function makeMessage(overrides: Partial<GroupMessageDto> = {}): GroupMessageDto {
  return {
    id: "gmsg_1",
    groupId: "grp_1",
    seq: 1,
    senderDeviceId: "pc",
    text: "hello",
    images: [],
    targetBotRefs: ["bot:pc:coder"],
    isBroadcast: true,
    createdAt: 1000,
    replies: [makeReply()],
    ...overrides,
  };
}

function makeGroup(overrides: Partial<ProjectGroupDto> = {}): ProjectGroupDto {
  return {
    id: "grp_1",
    name: "Core",
    projectBrief: "",
    workingDir: null,
    memberBotRefs: ["bot:pc:coder"],
    version: 1,
    createdAt: 1000,
    updatedAt: 1000,
    ...overrides,
  };
}

describe("groupStore M1 guarantees", () => {
  it("enforces monotonic (attempt, revision) ordering and ignores stale/terminal deltas", () => {
    const store = useGroupStore.getState();
    store.reset();
    store.applyGroupsChanged([makeGroup()]);
    store.applyMessageAdded(makeMessage());

    store.applyReplyUpdated(
      makeReply({
        status: "running",
        runId: "run-a1",
        text: "Step 1",
        revision: 2,
        updatedAt: 1200,
      }),
    );

    // Delta for wrong runId is ignored
    store.applyReplyDelta("grp_1", "gmsg_1", "bot:pc:coder", " ghost", "run-other");
    expect(useGroupStore.getState().streamingTextByKey[replyStreamKey("grp_1", "gmsg_1", "bot:pc:coder", 1)]).toBeUndefined();

    // Valid delta appends
    store.applyReplyDelta("grp_1", "gmsg_1", "bot:pc:coder", " done", "run-a1");
    expect(useGroupStore.getState().streamingTextByKey[replyStreamKey("grp_1", "gmsg_1", "bot:pc:coder", 1)]).toBe(
      "Step 1 done",
    );

    // Terminal done clears stream & blocks lower revision regression even with faster wall clock
    store.applyReplyUpdated(
      makeReply({
        status: "done",
        runId: "run-a1",
        text: "Step 1 done",
        revision: 3,
        updatedAt: 1300,
      }),
    );
    store.applyReplyUpdated(
      makeReply({
        status: "running",
        text: "Stale partial",
        revision: 1,
        updatedAt: 999_999,
      }),
    );
    const settled = useGroupStore.getState().messagesByGroup.grp_1?.[0]?.replies[0];
    expect(settled?.status).toBe("done");
    expect(settled?.text).toBe("Step 1 done");

    // Delta after terminal is ignored
    store.applyReplyDelta("grp_1", "gmsg_1", "bot:pc:coder", " late", "run-a1");
    expect(useGroupStore.getState().streamingTextByKey[replyStreamKey("grp_1", "gmsg_1", "bot:pc:coder", 1)]).toBeUndefined();

    // Higher attempt (retry) resets cleanly
    store.applyReplyUpdated(
      makeReply({
        status: "pending",
        text: "",
        attempt: 2,
        revision: 1,
        stage: "contacting",
        updatedAt: 1400,
      }),
    );
    const retried = useGroupStore.getState().messagesByGroup.grp_1?.[0]?.replies[0];
    expect(retried?.attempt).toBe(2);
    expect(retried?.status).toBe("pending");
  });

  it("preserves pagination cursor when latest page refreshes after loadMore and updates preview in place", async () => {
    const store = useGroupStore.getState();
    store.reset();
    store.applyGroupsChanged([makeGroup()]);

    const pageLatest = {
      messages: [makeMessage({ id: "m2", seq: 2, createdAt: 2000 })],
      hasMore: true,
      nextBefore: 2,
    };
    const pageOlder = {
      messages: [makeMessage({ id: "m1", seq: 1, createdAt: 1000 })],
      hasMore: false,
      nextBefore: null,
    };

    const fakeClient = {
      listGroupMessages: async (_gid: string, _limit?: number, before?: number) =>
        before ? pageOlder : pageLatest,
    } as unknown as HostClient;

    await store.loadMessages(fakeClient, "grp_1");
    expect(useGroupStore.getState().hasMoreByGroup.grp_1).toBe(true);

    await store.loadMoreMessages(fakeClient, "grp_1");
    expect(useGroupStore.getState().hasMoreByGroup.grp_1).toBe(false);
    expect(useGroupStore.getState().messagesByGroup.grp_1?.map((m) => m.id)).toEqual(["m1", "m2"]);

    // Refreshing latest page (e.g. on reconnect) must NOT regress hasMore back to true
    await store.loadMessages(fakeClient, "grp_1");
    expect(useGroupStore.getState().hasMoreByGroup.grp_1).toBe(false);

    store.applyGroupPreviewUpdated("grp_1", "Coder: Done", 3000);
    expect(useGroupStore.getState().groups[0]?.lastMessagePreview).toBe("Coder: Done");
  });
});

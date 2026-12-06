import { describe, expect, it } from "vitest";
import { shouldFlushAutoSaveOnUnmount } from "../hooks/useAutoSave";
import { useBotStore } from "../stores/botStore";
import { useGroupStore } from "../stores/groupStore";

describe("useAutoSave unmount guards and store pruning", () => {
  it("skips unmount flush when disabled, clean, or already in-flight for the same key", () => {
    expect(
      shouldFlushAutoSaveOnUnmount({
        enabled: true,
        serializedKey: "draft-v2",
        lastSavedKey: "draft-v1",
        baselineKey: "draft-v1",
        inFlightKey: null,
      }),
    ).toBe(true);

    expect(
      shouldFlushAutoSaveOnUnmount({
        enabled: false,
        serializedKey: "draft-v2",
        lastSavedKey: "draft-v1",
        baselineKey: "draft-v1",
        inFlightKey: null,
      }),
    ).toBe(false);

    expect(
      shouldFlushAutoSaveOnUnmount({
        enabled: true,
        serializedKey: "draft-v2",
        lastSavedKey: "draft-v1",
        baselineKey: "draft-v1",
        inFlightKey: "draft-v2",
      }),
    ).toBe(false);
  });

  it("prunes orphaned bot and group caches on shrink", () => {
    useBotStore.setState({
      bots: [
        { id: "home", name: "Sora", cwd: "/home/sora", isHome: true, isRemote: false, online: true },
        { id: "remote:dev1:a", name: "A", cwd: "/work/a", isHome: false, isRemote: true, deviceId: "dev1", remoteBotId: "a", online: true },
      ],
      commandsByBot: { home: [], "remote:dev1:a": [{ name: "ping", description: "p", source: "skill" }] },
      remoteProvidersByBot: { "remote:dev1:a": [] },
      remoteModelStateByBot: { "remote:dev1:a": { loading: false, error: null } },
    });

    useBotStore.getState().setBots([{ id: "home", name: "Sora", cwd: "/home/sora", isHome: true, isRemote: false, online: true }]);
    expect(useBotStore.getState().commandsByBot["remote:dev1:a"]).toBeUndefined();
    expect(useBotStore.getState().remoteProvidersByBot["remote:dev1:a"]).toBeUndefined();
    expect(useBotStore.getState().remoteModelStateByBot["remote:dev1:a"]).toBeUndefined();

    useGroupStore.setState({
      groups: [],
      selectedGroupId: "grp-1",
      viewingGroupId: "grp-1",
      messagesByGroup: { "grp-1": [] },
      loadingByGroup: { "grp-1": true },
      streamingTextByKey: { "grp-1:bot:dev1:a": "partial" },
      attachmentProgress: {
        "msg-1:att-1:dev1": {
          groupId: "grp-1",
          messageId: "msg-1",
          attachmentId: "att-1",
          targetDeviceId: "dev1",
          transferred: 10,
          total: 20,
          status: "progress",
        },
      },
      busyByGroup: { "grp-1": true },
      questionByGroup: { "grp-1": true },
      unreadByGroup: { "grp-1": true },
    });

    useGroupStore.getState().applyGroupsChanged([]);
    expect(useGroupStore.getState().viewingGroupId).toBeNull();
    expect(useGroupStore.getState().loadingByGroup["grp-1"]).toBeUndefined();
    expect(useGroupStore.getState().streamingTextByKey["grp-1:bot:dev1:a"]).toBeUndefined();
    expect(useGroupStore.getState().attachmentProgress["msg-1:att-1:dev1"]).toBeUndefined();
  });
});

import { beforeEach, describe, expect, it } from "vitest";
import { createEmptyBotWorkbenchState, useWorkbenchStore } from "../stores/workbenchStore";

describe("workbenchStore per-scope isolation and launcher behavior", () => {
  beforeEach(() => {
    const empty = createEmptyBotWorkbenchState();
    useWorkbenchStore.setState({
      ...empty,
      activeScopeKey: "home",
      scopes: { home: empty },
      overlayCount: 0,
    });
  });

  it("opens a new-tab launcher when toggled from an empty state", () => {
    useWorkbenchStore.getState().toggleWorkbench();
    const state = useWorkbenchStore.getState();
    expect(state.open).toBe(true);
    expect(state.tabs).toHaveLength(1);
    expect(state.tabs[0]?.panelId).toBe("new-tab");
    expect(state.activePanelId).toBe("new-tab");
  });

  it("deduplicates new-tab when addTab('new-tab') is called repeatedly", () => {
    const store = useWorkbenchStore.getState();
    store.toggleWorkbench();
    const firstTabId = useWorkbenchStore.getState().activeTabId;

    store.addTab("new-tab");
    const after = useWorkbenchStore.getState();
    expect(after.tabs).toHaveLength(1);
    expect(after.activeTabId).toBe(firstTabId);
  });

  it("replaces a new-tab launcher cleanly when a panel is chosen", () => {
    const store = useWorkbenchStore.getState();
    store.toggleWorkbench();
    const tabId = useWorkbenchStore.getState().activeTabId;

    store.replaceTab(tabId, "files");
    const after = useWorkbenchStore.getState();
    expect(after.tabs).toHaveLength(1);
    expect(after.tabs[0]?.panelId).toBe("files");
    expect(after.activePanelId).toBe("files");
  });

  it("isolates open state, tabs, openFiles, folder path, and drafts per bot scope", () => {
    const store = useWorkbenchStore.getState();
    store.setActiveScope("bot-a");
    store.openPanel("terminal");
    store.openFileInPreview({ source: "workspace", botId: "bot-a", path: "src/a.ts", name: "a.ts" });
    store.setFilesCurrentPath("src");
    store.setFileDraft("ws:bot-a:src/a.ts", "edited A");

    // Switching to bot-b starts clean and does not leak bot-a state
    store.setActiveScope("bot-b");
    let st = useWorkbenchStore.getState();
    expect(st.open).toBe(false);
    expect(st.tabs).toHaveLength(0);
    expect(st.openFiles).toHaveLength(0);
    expect(st.filesCurrentPath).toBe("");
    expect(st.draftByFileKey).toEqual({});

    // Switching to super does not collide with home or bot-a
    store.setActiveScope("super");
    store.openPanel("files");
    expect(useWorkbenchStore.getState().activeScopeKey).toBe("super");
    expect(useWorkbenchStore.getState().tabs).toHaveLength(1);

    store.setActiveScope("home");
    expect(useWorkbenchStore.getState().open).toBe(false);
    expect(useWorkbenchStore.getState().tabs).toHaveLength(0);

    // Switching back to bot-a restores its exact state including unsaved draft
    store.setActiveScope("bot-a");
    st = useWorkbenchStore.getState();
    expect(st.open).toBe(true);
    expect(st.openFiles).toHaveLength(1);
    expect(st.openFiles[0]?.path).toBe("src/a.ts");
    expect(st.filesCurrentPath).toBe("src");
    expect(st.draftByFileKey["ws:bot-a:src/a.ts"]).toBe("edited A");
  });

  it("opens background agent browser tabs in target scope without hijacking active scope", () => {
    const store = useWorkbenchStore.getState();
    store.setActiveScope("bot-b");
    store.openPanel("files");

    store.openBrowserTabInScope("bot-a", { url: "https://example.com" }, "browser-agent-1");
    expect(useWorkbenchStore.getState().activeScopeKey).toBe("bot-b");
    expect(useWorkbenchStore.getState().tabs.every((t) => t.panelId === "files")).toBe(true);

    store.setActiveScope("bot-a");
    const stA = useWorkbenchStore.getState();
    expect(stA.open).toBe(true);
    expect(stA.tabs.some((t) => t.id === "browser-agent-1" && t.panelId === "browser")).toBe(true);
  });

  it("prunes deleted bot or remote device scopes cleanly", () => {
    const store = useWorkbenchStore.getState();
    store.setActiveScope("remote:dev-1:bot-x");
    store.openPanel("terminal");
    store.pruneDeviceScopes("dev-1");
    expect(useWorkbenchStore.getState().scopes["remote:dev-1:bot-x"]).toBeUndefined();
    expect(useWorkbenchStore.getState().tabs).toHaveLength(0);
  });
});

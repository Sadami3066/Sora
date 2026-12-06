import { afterEach, describe, expect, it, vi } from "vitest";
import type { HostClient } from "../api/hostClient";
import type { HostBotDto, HostSessionDetailDto } from "../api/types";
import { useBotStore } from "../stores/botStore";
import { useSessionStore } from "../stores/sessionStore";
import { useStreamStore } from "../stores/streamStore";

function makeAssistantMessage(id: number, runId: string, text: string) {
  return {
    id,
    role: "assistant",
    text,
    streaming: false,
    status: "done",
    startedAt: 1000,
    finishedAt: 2000,
    runId,
    error: null,
    reminder: null,
    retrying: false,
    notice: null,
    summary: null,
    customType: null,
    customPayload: null,
    injectedSource: null,
    steps: [{ kind: "text", id: id * 10, text, tool: null, customType: null, payload: null }],
  };
}

function makeUserMessage(id: number, runId: string, text: string) {
  return {
    id,
    role: "user",
    text,
    streaming: false,
    status: "done",
    startedAt: 900,
    finishedAt: 900,
    runId,
    error: null,
    reminder: null,
    retrying: false,
    notice: null,
    summary: null,
    customType: null,
    customPayload: null,
    injectedSource: null,
    steps: [],
  };
}

describe("sessionStore resilience", () => {
  it("coalesces concurrent loadBotSession calls without discarding final transcript", async () => {
    useStreamStore.getState().resetAll();
    useSessionStore.getState().reset();
    useSessionStore.setState({
      activeBotId: "home",
      sessionIdByBot: { home: "s1" },
      botIdBySessionId: { s1: "home" },
    });

    let callCount = 0;
    let resolveFirst!: (val: HostSessionDetailDto) => void;
    let resolveSecond!: (val: HostSessionDetailDto) => void;

    const fakeClient = {
      getBotSession: vi.fn(() => {
        callCount++;
        if (callCount === 1) {
          return new Promise<HostSessionDetailDto>((res) => {
            resolveFirst = res;
          });
        }
        return new Promise<HostSessionDetailDto>((res) => {
          resolveSecond = res;
        });
      }),
    } as unknown as HostClient;

    const p1 = useSessionStore.getState().loadBotSession(fakeClient, "home", "zh-CN");
    const p2 = useSessionStore.getState().loadBotSession(fakeClient, "home", "zh-CN");

    resolveFirst({
      sessionId: "s1",
      botId: "home",
      busy: false,
      messages: [makeUserMessage(1, "r1", "hi"), makeAssistantMessage(2, "r1", "first")],
      queuedInputs: [],
    });

    await Promise.resolve();
    await Promise.resolve();

    resolveSecond({
      sessionId: "s1",
      botId: "home",
      busy: false,
      messages: [
        makeUserMessage(1, "r1", "hi"),
        makeAssistantMessage(2, "r1", "first"),
        makeUserMessage(3, "r2", "next"),
        makeAssistantMessage(4, "r2", "second"),
      ],
      queuedInputs: [],
    });

    await Promise.all([p1, p2]);
    const turns = useSessionStore.getState().transcriptByBot["home"]?.turns ?? [];
    expect(turns.map((t) => `${t.role}:${t.rawText}`)).toEqual([
      "user:hi",
      "assistant:first",
      "user:next",
      "assistant:second",
    ]);
  });

  it("carries finished liveRun forward before starting next run if host transcript lags", async () => {
    useStreamStore.getState().resetAll();
    useSessionStore.getState().reset();
    useSessionStore.setState({
      activeBotId: "home",
      sessionIdByBot: { home: "s2" },
      botIdBySessionId: { s2: "home" },
      transcriptByBot: {
        home: {
          sessionId: "s2",
          botId: "home",
          turns: [],
          usage: null,
          contextPercent: 0,
          queuedInputs: [],
          pendingQuestion: null,
          loadedAt: 1000,
        },
      },
    });

    const fakeClient = {
      sendPrompt: vi.fn(async () => ({ ok: true })),
    } as unknown as HostClient;

    for (let i = 1; i <= 5; i++) {
      await useSessionStore.getState().sendMessage(fakeClient, {
        botId: "home",
        locale: "zh-CN",
        sendWhileRunning: "steer",
        overrideText: `msg-${i}`,
      });
      const live = useStreamStore.getState().activeBySession["s2"];
      expect(live).toBeDefined();
      useStreamStore.getState().finishRun("s2", live!.runId, "done", `reply-${i}`);
      useSessionStore.getState().setBotBusy("home", false);
    }

    const committed = useSessionStore.getState().transcriptByBot["home"]?.turns ?? [];
    const latestLive = useStreamStore.getState().activeBySession["s2"];
    const committedReplies = committed.filter((t) => t.role === "assistant").map((t) => t.rawText);
    expect(committedReplies).toEqual(["reply-1", "reply-2", "reply-3", "reply-4"]);
    expect(latestLive?.blocks.some((b) => b.kind === "text" && b.text === "reply-5")).toBe(true);
  });

  it("reports instant running and completion feedback for /compact and /goal", async () => {
    useStreamStore.getState().resetAll();
    useSessionStore.getState().reset();
    useSessionStore.setState({
      activeBotId: "home",
      sessionIdByBot: { home: "s3" },
      botIdBySessionId: { s3: "home" },
    });

    let resolveCompact!: (val: { ok: boolean; status: string; message?: string }) => void;
    const fakeClient = {
      compactSession: vi.fn(
        () =>
          new Promise<{ ok: boolean; status: string; message?: string }>((res) => {
            resolveCompact = res;
          }),
      ),
      getBotSession: vi.fn(async () => ({
        sessionId: "s3",
        botId: "home",
        busy: false,
        messages: [],
        queuedInputs: [],
      })),
      createSessionGoal: vi.fn(async () => ({ ok: true })),
      pauseSessionGoal: vi.fn(async () => ({ ok: true })),
      resumeSessionGoal: vi.fn(async () => ({ ok: true })),
      deleteSessionGoal: vi.fn(async () => ({ ok: true })),
      sendPrompt: vi.fn(async () => ({ ok: true })),
    } as unknown as HostClient;

    const compactPromise = useSessionStore.getState().sendMessage(fakeClient, {
      botId: "home",
      locale: "zh-CN",
      sendWhileRunning: "steer",
      overrideText: "/compact",
    });

    expect(useSessionStore.getState().slashStatusBySession["home"]?.phase).toBe("running");
    resolveCompact({ ok: true, status: "compacted" });
    await compactPromise;
    expect(useSessionStore.getState().slashStatusBySession["home"]?.phase).toBe("done");

    await useSessionStore.getState().sendMessage(fakeClient, {
      botId: "home",
      locale: "zh-CN",
      sendWhileRunning: "steer",
      overrideText: "/goal Ship desktop polish",
    });

    expect(fakeClient.createSessionGoal).toHaveBeenCalledWith("s3", {
      objective: "Ship desktop polish",
    });
    expect(fakeClient.sendPrompt).toHaveBeenCalledWith(
      "s3",
      expect.objectContaining({ text: "Ship desktop polish" }),
    );

    await useSessionStore.getState().sendMessage(fakeClient, {
      botId: "home",
      locale: "zh-CN",
      sendWhileRunning: "steer",
      overrideText: "/goal pause",
    });
    expect(fakeClient.pauseSessionGoal).toHaveBeenCalledWith("s3");
  });

  it("clears cached transcript pendingQuestion on answer, dismiss, and refreshQuestions", async () => {
    useStreamStore.getState().resetAll();
    useSessionStore.getState().reset();
    const q1 = {
      requestId: "q-req-1",
      sessionId: "sq1",
      toolCallId: "tc-1",
      questions: [
        {
          id: "q1",
          question: "Pick one?",
          options: [{ label: "A" }],
          multiSelect: false,
        },
      ],
    };
    useSessionStore.setState({
      activeBotId: "home",
      sessionIdByBot: { home: "sq1" },
      botIdBySessionId: { sq1: "home" },
      pendingQuestions: [q1],
      transcriptByBot: {
        home: {
          sessionId: "sq1",
          botId: "home",
          turns: [],
          usage: null,
          contextPercent: 0,
          queuedInputs: [],
          pendingQuestion: q1,
          loadedAt: 1000,
        },
      },
    });

    const listSpy = vi.fn(async () => []);
    const fakeClient = {
      answerQuestion: vi.fn(async () => ({ ok: true })),
      dismissQuestion: vi.fn(async () => ({ ok: true })),
      listQuestions: listSpy,
    } as unknown as HostClient;

    await useSessionStore.getState().answerQuestion(fakeClient, "q-req-1", [
      { questionId: "q1", selected: ["A"], skipped: false },
    ]);
    expect(useSessionStore.getState().pendingQuestions).toEqual([]);
    expect(useSessionStore.getState().transcriptByBot["home"]?.pendingQuestion).toBeNull();

    const q2 = { ...q1, requestId: "q-req-2" };
    useSessionStore.setState({
      pendingQuestions: [q2],
      transcriptByBot: {
        home: {
          ...useSessionStore.getState().transcriptByBot["home"]!,
          pendingQuestion: q2,
        },
      },
    });
    await useSessionStore.getState().dismissQuestion(fakeClient, "q-req-2");
    expect(useSessionStore.getState().transcriptByBot["home"]?.pendingQuestion).toBeNull();

    const q3 = { ...q1, requestId: "q-req-3" };
    useSessionStore.setState({
      pendingQuestions: [q3],
      transcriptByBot: {
        home: {
          ...useSessionStore.getState().transcriptByBot["home"]!,
          pendingQuestion: q3,
        },
      },
    });
    await useSessionStore.getState().refreshQuestions(fakeClient);
    expect(useSessionStore.getState().transcriptByBot["home"]?.pendingQuestion).toBeNull();
  });
});

describe("sessionStore reliability", () => {
  afterEach(() => {
    vi.useRealTimers();
    useSessionStore.getState().reset();
    useStreamStore.getState().resetAll();
  });

  it("prevents concurrent double-send and preserves draft and quote on failure", async () => {
    useSessionStore.getState().reset();
    useStreamStore.getState().resetAll();
    useSessionStore.setState({
      activeBotId: "home",
      sessionIdByBot: { home: "s-send" },
      botIdBySessionId: { "s-send": "home" },
      composerTextBySession: { home: "Keep my draft" },
      quotedTextBySession: { home: "Important quote" },
    });

    let rejectFirst!: (err: Error) => void;
    const sendPrompt = vi
      .fn()
      .mockImplementationOnce(
        () =>
          new Promise<void>((_res, rej) => {
            rejectFirst = rej;
          }),
      )
      .mockResolvedValueOnce(undefined);
    const fakeClient = { sendPrompt } as unknown as HostClient;

    const p1 = useSessionStore.getState().sendMessage(fakeClient, {
      botId: "home",
      locale: "en",
      sendWhileRunning: "steer",
    });
    const p2 = useSessionStore.getState().sendMessage(fakeClient, {
      botId: "home",
      locale: "en",
      sendWhileRunning: "steer",
    });

    expect(await p2).toBe(false);
    expect(sendPrompt).toHaveBeenCalledTimes(1);

    rejectFirst(new Error("Network offline"));
    expect(await p1).toBe(false);
    expect(useSessionStore.getState().composerTextBySession["home"]).toBe("Keep my draft");
    expect(useSessionStore.getState().quotedTextBySession["home"]).toBe("Important quote");
    expect(useSessionStore.getState().actionError).toBe("Network offline");

    const ok = await useSessionStore.getState().sendMessage(fakeClient, {
      botId: "home",
      locale: "en",
      sendWhileRunning: "steer",
    });
    expect(ok).toBe(true);
    expect(useSessionStore.getState().composerTextBySession["home"]).toBe("");
    expect(useSessionStore.getState().quotedTextBySession["home"]).toBeNull();
  });

  it("resets bot session cleanly, rotates sessionId mapping, and refreshes archives", async () => {
    useSessionStore.getState().reset();
    useBotStore.getState().reset();
    useStreamStore.getState().resetAll();
    useBotStore.getState().setBots([
      {
        id: "home",
        name: "Home",
        cwd: "/home/sora",
        isHome: true,
        lastMessagePreview: "Old preview",
        lastMessageAt: 1000,
      },
    ]);
    useStreamStore.getState().beginRun("s-old", "run-old");
    useSessionStore.setState({
      activeBotId: "home",
      sessionIdByBot: { home: "s-old" },
      botIdBySessionId: { "s-old": "home" },
      transcriptByBot: {
        home: {
          sessionId: "s-old",
          botId: "home",
          turns: [
            {
              id: "t1",
              runId: "r1",
              role: "user",
              rawText: "Previous conversation",
              timestamp: "10:00",
              status: "done",
              failed: false,
              notices: [],
              attachments: [],
              blocks: [],
            },
          ],
          usage: null,
          contextPercent: 12,
          queuedInputs: [],
          pendingQuestion: null,
          loadedAt: 1000,
        },
      },
      busyByBot: { home: true },
    });

    const client = {
      resetBotSession: vi.fn(async () => ({
        botId: "home",
        newSessionId: "s-fresh",
        archivedId: "arch-1",
      })),
      getBotSession: vi.fn(async () => ({
        sessionId: "s-fresh",
        botId: "home",
        busy: false,
        messages: [],
        queuedInputs: [],
      })),
      listBots: vi.fn(async () => [
        {
          id: "home",
          name: "Home",
          cwd: "/home/sora",
          isHome: true,
          lastMessagePreview: null,
          lastMessageAt: null,
        },
      ]),
      listBotArchives: vi.fn(async () => [
        {
          archiveId: "arch-1",
          botId: "home",
          archivedAt: 2000,
          messageCount: 1,
          preview: "Previous conversation",
        },
      ]),
    } as unknown as HostClient;

    await useSessionStore.getState().resetBotSession(client, "home", "zh-CN");

    expect(client.resetBotSession).toHaveBeenCalledWith("home");
    expect(useSessionStore.getState().sessionIdByBot["home"]).toBe("s-fresh");
    expect(useSessionStore.getState().botIdBySessionId["s-fresh"]).toBe("home");
    expect(useSessionStore.getState().transcriptByBot["home"]?.turns).toEqual([]);
    expect(useSessionStore.getState().busyByBot["home"]).toBe(false);
    expect(useBotStore.getState().bots.find((b) => b.id === "home")?.lastMessagePreview).toBeNull();
    expect(useBotStore.getState().bots.find((b) => b.id === "home")?.lastMessageAt).toBeNull();
    expect(useSessionStore.getState().archivesByBot["home"]).toHaveLength(1);
    expect(useStreamStore.getState().activeBySession["s-old"]).toBeUndefined();
    useBotStore.getState().reset();
  });

  it("loads paginated bot sessions, prepends earlier messages without duplicates, and preserves depth on reload", async () => {
    useSessionStore.getState().reset();

    const makeMsg = (id: number, role: "user" | "assistant") => ({
      id,
      role,
      text: `${role}-${id}`,
      streaming: false,
      status: "done",
      startedAt: 1000 + id,
      runId: `r-${id}`,
      retrying: false,
      steps: [{ kind: "text", id: id * 10, text: `${role}-${id}` }],
    });

    const getBotSession = vi.fn(async (_botId: string, opts?: { limit?: number; before?: number }) => {
      if (opts?.before === 50) {
        return {
          sessionId: "s-page",
          botId: "home",
          busy: false,
          messages: [makeMsg(10, "user"), makeMsg(20, "assistant"), makeMsg(30, "user")],
          totalMessages: 45,
          hasMore: true,
          nextBefore: 10,
          userTurnOffset: 5,
          queuedInputs: [],
        };
      }
      return {
        sessionId: "s-page",
        botId: "home",
        busy: false,
        messages: [makeMsg(30, "user"), makeMsg(40, "assistant"), makeMsg(50, "user"), makeMsg(60, "assistant")],
        totalMessages: 45,
        hasMore: true,
        nextBefore: 50,
        userTurnOffset: 21,
        queuedInputs: [],
      };
    });

    const fakeClient = { getBotSession } as unknown as HostClient;

    await useSessionStore.getState().loadBotSession(fakeClient, "home", "zh-CN");
    expect(getBotSession).toHaveBeenCalledWith("home", { limit: 40 });
    let tr = useSessionStore.getState().transcriptByBot["home"];
    expect(tr?.hasMore).toBe(true);
    expect(tr?.nextBefore).toBe(50);
    expect(tr?.userTurnOffset).toBe(21);
    expect(tr?.turns.map((t) => t.rawText)).toEqual(["user-30", "assistant-40", "user-50", "assistant-60"]);

    const added = await useSessionStore.getState().loadEarlierMessages(fakeClient, "home", "zh-CN");
    expect(getBotSession).toHaveBeenCalledWith("home", { limit: 40, before: 50 });
    expect(added).toBe(2); // user-30 already existed and must be deduplicated
    tr = useSessionStore.getState().transcriptByBot["home"];
    expect(tr?.turns.map((t) => t.rawText)).toEqual([
      "user-10",
      "assistant-20",
      "user-30",
      "assistant-40",
      "user-50",
      "assistant-60",
    ]);
    expect(tr?.userTurnOffset).toBe(5);
    expect(tr?.nextBefore).toBe(10);
  });

  it("falls back activeBotId to a remaining bot when syncBots removes the active bot", () => {
    useSessionStore.getState().reset();
    const homeBot = { id: "home", name: "Home", cwd: "/tmp/home", isHome: true } as unknown as HostBotDto;
    const deletedBot = { id: "bot-2", name: "Bot 2", cwd: "/tmp/b2", isHome: false } as unknown as HostBotDto;

    useSessionStore.setState({
      activeBotId: deletedBot.id,
      sessionIdByBot: { [deletedBot.id]: "s-deleted" },
      botIdBySessionId: { "s-deleted": deletedBot.id },
    });

    useSessionStore.getState().syncBots([homeBot], "zh-CN");
    expect(useSessionStore.getState().activeBotId).toBe("home");
    expect(useSessionStore.getState().sessionIdByBot[deletedBot.id]).toBeUndefined();
  });

  it("preserves pendingQuestions on network error and does not clear streaming on failed stopBot", async () => {
    useStreamStore.getState().resetAll();
    useSessionStore.getState().reset();
    useStreamStore.getState().beginRun("s-keep", "run-1");
    useSessionStore.setState({
      activeBotId: "home",
      sessionIdByBot: { home: "s-keep" },
      botIdBySessionId: { "s-keep": "home" },
      busyByBot: { home: true },
      transcriptByBot: {
        home: {
          sessionId: "s-keep",
          botId: "home",
          turns: [],
          usage: null,
          contextPercent: 0,
          queuedInputs: [],
          pendingQuestion: {
            requestId: "q-keep",
            sessionId: "s-keep",
            toolCallId: "tc-1",
            questions: [],
          },
          loadedAt: 1000,
        },
      },
      pendingQuestions: [
        {
          requestId: "q-keep",
          sessionId: "s-keep",
          toolCallId: "tc-1",
          questions: [],
        },
      ],
    });

    const failingClient = {
      listQuestions: vi.fn(async () => {
        throw new Error("timeout");
      }),
      abortSession: vi.fn(async () => {
        throw new Error("abort failed");
      }),
    } as unknown as HostClient;

    await useSessionStore.getState().refreshQuestions(failingClient);
    expect(useSessionStore.getState().pendingQuestions).toHaveLength(1);
    expect(useSessionStore.getState().transcriptByBot["home"]?.pendingQuestion?.requestId).toBe("q-keep");

    await useSessionStore.getState().stopBot(failingClient, "home");
    expect(useSessionStore.getState().actionError).toBe("abort failed");
    expect(useStreamStore.getState().activeBySession["s-keep"]?.streaming).toBe(true);
    expect(useSessionStore.getState().busyByBot["home"]).toBe(true);
  });

  it("keeps first optimistic user bubble visible when loadBotSession races with sendMessage", async () => {
    useStreamStore.getState().resetAll();
    useSessionStore.getState().reset();
    useSessionStore.setState({
      activeBotId: "home",
      sessionIdByBot: { home: "s-first" },
      botIdBySessionId: { "s-first": "home" },
    });

    let resolvePrompt!: () => void;
    const promptPending = new Promise<void>((r) => {
      resolvePrompt = r;
    });
    const client = {
      getBotSession: vi.fn(async () => ({
        sessionId: "s-first",
        botId: "home",
        title: "First hello",
        cwd: "/tmp/home",
        busy: true,
        messages: [],
        queuedInputs: [],
      })),
      sendPrompt: vi.fn(async () => {
        await promptPending;
      }),
    } as unknown as HostClient;

    const sendPromise = useSessionStore.getState().sendMessage(client, {
      botId: "home",
      locale: "zh-CN",
      sendWhileRunning: "steer",
      overrideText: "First hello",
    });

    await new Promise((r) => setTimeout(r, 10));
    expect(useSessionStore.getState().transcriptByBot["home"]?.turns).toHaveLength(1);
    expect(useSessionStore.getState().transcriptByBot["home"]?.turns[0]?.rawText).toBe("First hello");
    expect(client.getBotSession).not.toHaveBeenCalled();

    // Even if a concurrent SSE event triggers loadBotSession returning messages: [],
    // the optimistic user bubble must remain visible until persisted!
    await useSessionStore.getState().loadBotSession(client, "home", "zh-CN");
    expect(useSessionStore.getState().transcriptByBot["home"]?.turns).toHaveLength(1);
    expect(useSessionStore.getState().transcriptByBot["home"]?.turns[0]?.rawText).toBe("First hello");

    resolvePrompt();
    await sendPromise;

    // Once persisted on server and run finishes, reconcile replaces optimistic turn with zero duplicates
    (client.getBotSession as ReturnType<typeof vi.fn>).mockResolvedValueOnce({
      sessionId: "s-first",
      botId: "home",
      title: "First hello",
      cwd: "/tmp/home",
      busy: false,
      messages: [
        makeUserMessage(1, "run-1", "First hello"),
        makeAssistantMessage(2, "run-1", "Hi!"),
      ],
      queuedInputs: [],
    });
    await useSessionStore.getState().loadBotSession(client, "home", "zh-CN", "run-1");
    expect(useSessionStore.getState().transcriptByBot["home"]?.turns).toHaveLength(2);
    expect(useSessionStore.getState().transcriptByBot["home"]?.turns[0]?.id).toBe("m-1-run-1");
  });

  it("clears stale streaming spinner when loadBotSession reports session is no longer busy", async () => {
    useStreamStore.getState().resetAll();
    useSessionStore.getState().reset();
    useStreamStore.getState().beginRun("s-stuck", "r-old");
    useStreamStore.getState().enqueueTextDelta("s-stuck", "r-old", "partial before drop");
    useStreamStore.getState().flushPending();
    expect(useStreamStore.getState().activeBySession["s-stuck"]?.streaming).toBe(true);

    const client = {
      getBotSession: vi.fn(async () => ({
        sessionId: "s-stuck",
        botId: "home",
        busy: false,
        messages: [
          makeUserMessage(1, "r-old", "hi"),
          makeAssistantMessage(2, "r-old", "final persisted answer"),
        ],
        queuedInputs: [],
      })),
    } as unknown as HostClient;

    await useSessionStore.getState().loadBotSession(client, "home", "zh-CN");
    expect(useStreamStore.getState().activeBySession["s-stuck"]).toBeUndefined();
    const turns = useSessionStore.getState().transcriptByBot["home"]?.turns ?? [];
    expect(turns.map((t) => t.rawText)).toEqual(["hi", "final persisted answer"]);
  });

  it("hydrates live stream snapshot on page reload while session is still busy", async () => {
    useStreamStore.getState().resetAll();
    useSessionStore.getState().reset();

    const client = {
      getBotSession: vi.fn(async () => ({
        sessionId: "s-live",
        botId: "home",
        busy: true,
        messages: [makeUserMessage(1, "r-live", "build project")],
        queuedInputs: [],
        activeRunSnapshot: {
          runId: "r-live",
          startedAt: 5000,
          text: "Running build...",
          reasoning: "Checking scripts",
          activityKind: "tool",
          activityToolName: "bash",
          tools: [
            {
              callId: "c1",
              name: "bash",
              status: "running",
              startedAt: 5100,
              arguments: { command: "pnpm build" },
            },
          ],
        },
      })),
    } as unknown as HostClient;

    await useSessionStore.getState().loadBotSession(client, "home", "zh-CN");
    const live = useStreamStore.getState().activeBySession["s-live"];
    expect(live).toBeDefined();
    expect(live?.runId).toBe("r-live");
    expect(live?.streaming).toBe(true);
    const textBlock = live?.blocks.find((b) => b.kind === "text");
    expect(textBlock && textBlock.kind === "text" ? textBlock.text : "").toBe("Running build...");
    const actBlock = live?.blocks.find((b) => b.kind === "activity");
    expect(actBlock && actBlock.kind === "activity" ? actBlock.steps.some((s) => s.kind === "tool" && s.tool.name === "bash") : false).toBe(true);
  });

  it("stores interruptedRun from bot session detail and clears it on dismiss", async () => {
    useStreamStore.getState().resetAll();
    useSessionStore.getState().reset();

    const client = {
      getBotSession: vi.fn(async () => ({
        sessionId: "s-int",
        botId: "home",
        busy: false,
        messages: [makeUserMessage(1, "r-crashed", "deploy")],
        queuedInputs: [],
        interruptedRun: {
          runId: "r-crashed",
          sessionId: "s-int",
          startedAt: 1000,
          promptPreview: "deploy",
          lastPhase: "tool",
          lastToolName: "bash",
          updatedAt: 2000,
        },
      })),
      dismissInterruptedRun: vi.fn(async () => ({ ok: true })),
    } as unknown as HostClient;

    await useSessionStore.getState().loadBotSession(client, "home", "zh-CN");
    expect(useSessionStore.getState().transcriptByBot["home"]?.interruptedRun?.lastToolName).toBe("bash");

    await useSessionStore.getState().dismissInterruptedRun(client, "home");
    expect(client.dismissInterruptedRun).toHaveBeenCalledWith("s-int");
    expect(useSessionStore.getState().transcriptByBot["home"]?.interruptedRun).toBeNull();
  });

  it("shows mid-turn steer bubble immediately, restores draft on withdraw, and admits seamlessly", async () => {
    useStreamStore.getState().resetAll();
    useSessionStore.getState().reset();
    useStreamStore.getState().beginRun("s-steer", "run-1");
    useSessionStore.setState({
      activeBotId: "home",
      sessionIdByBot: { home: "s-steer" },
      botIdBySessionId: { "s-steer": "home" },
      busyByBot: { home: true },
      transcriptByBot: {
        home: {
          sessionId: "s-steer",
          botId: "home",
          turns: [],
          usage: null,
          contextPercent: 0,
          queuedInputs: [],
          pendingQuestion: null,
          loadedAt: 1000,
        },
      },
      composerTextBySession: { home: "Switch to dark theme" },
    });

    const client = {
      sendPrompt: vi.fn(async () => undefined),
      removeQueuedInput: vi.fn(async () => []),
    } as unknown as HostClient;

    const ok = await useSessionStore.getState().sendMessage(client, {
      botId: "home",
      locale: "zh-CN",
      sendWhileRunning: "steer",
    });
    expect(ok).toBe(true);
    expect(useSessionStore.getState().transcriptByBot["home"]?.queuedInputs).toEqual([
      { kind: "steer", text: "Switch to dark theme" },
    ]);
    expect(useSessionStore.getState().composerTextBySession["home"]).toBe("");

    await useSessionStore.getState().removeQueuedInput(client, "home", "steer", "Switch to dark theme");
    expect(useSessionStore.getState().transcriptByBot["home"]?.queuedInputs).toEqual([]);
    expect(useSessionStore.getState().composerTextBySession["home"]).toBe("Switch to dark theme");

    useSessionStore.getState().setQueueForSession("s-steer", [{ kind: "steer", text: "Use light border" }]);
    useSessionStore.getState().admitOptimisticUserInput("s-steer", "Use light border", "zh-CN");
    const tr = useSessionStore.getState().transcriptByBot["home"];
    expect(tr?.queuedInputs).toEqual([]);
    expect(tr?.turns.at(-1)?.role).toBe("user");
    expect(tr?.turns.at(-1)?.rawText).toBe("Use light border");
  });
});

import { describe, expect, it } from "vitest";
import type { HostBotDto } from "../api/types";
import {
  buildGroupMentionOptions,
  detectMentionTrigger,
  extractMentionTargets,
  filterMentionOptions,
  insertMentionToken,
  splitMentionHighlightSegments,
} from "../features/groups/mentionUtils";

const sampleBots: HostBotDto[] = [
  {
    id: "coder",
    name: "Coder",
    cwd: "/bots/coder",
    isHome: false,
    isRemote: false,
    deviceId: "pc",
    deviceName: "Workstation",
    online: true,
  },
  {
    id: "remote:phone:coder",
    remoteBotId: "coder",
    name: "Coder",
    cwd: "/phone/coder",
    isHome: false,
    isRemote: true,
    deviceId: "phone",
    deviceName: "Phone",
    online: true,
  },
  {
    id: "remote:phone:qa",
    remoteBotId: "qa",
    name: "QA",
    cwd: "/phone/qa",
    isHome: false,
    isRemote: true,
    deviceId: "phone",
    deviceName: "Phone",
    online: true,
  },
];

const memberRefs = ["bot:pc:coder", "bot:phone:coder", "bot:phone:qa"];

describe("group mentionUtils", () => {
  it("disambiguates duplicate member names with device label", () => {
    const options = buildGroupMentionOptions(sampleBots, memberRefs);
    expect(options.map((o) => o.mentionHandle)).toEqual([
      "Coder (Workstation)",
      "Coder (Phone)",
      "QA",
    ]);
  });

  it("defaults to broadcast when no @mention is present", () => {
    const options = buildGroupMentionOptions(sampleBots, memberRefs);
    const parsed = extractMentionTargets("Please summarize today's progress", options);
    expect(parsed.isBroadcast).toBe(true);
    expect(parsed.targetBotRefs).toEqual([]);
  });

  it("extracts multiple targeted members including disambiguated handles", () => {
    const options = buildGroupMentionOptions(sampleBots, memberRefs);
    const parsed = extractMentionTargets("@Coder (Phone) check UI and @QA verify", options);
    expect(parsed.isBroadcast).toBe(false);
    expect(parsed.targetBotRefs).toEqual(["bot:phone:coder", "bot:phone:qa"]);
  });

  it("treats deleted mention as broadcast", () => {
    const options = buildGroupMentionOptions(sampleBots, memberRefs);
    const edited = extractMentionTargets("@Q check status", options);
    expect(edited.isBroadcast).toBe(true);
    expect(edited.targetBotRefs).toEqual([]);
  });

  it("detects @ trigger and inserts autocomplete token cleanly", () => {
    const options = buildGroupMentionOptions(sampleBots, memberRefs);
    const trigger = detectMentionTrigger("hey @co", 7);
    expect(trigger).toEqual({ startIndex: 4, caretIndex: 7, query: "co" });
    const filtered = filterMentionOptions(options, trigger!.query);
    expect(filtered).toHaveLength(2);
    const applied = insertMentionToken("hey @co", trigger!, filtered[0]);
    expect(applied.nextText).toBe("hey @Coder (Workstation) ");
  });

  it("splits text into highlighted mention segments", () => {
    const options = buildGroupMentionOptions(sampleBots, memberRefs);
    const segments = splitMentionHighlightSegments("Ask @QA and @Coder (Phone) now", options);
    expect(segments).toEqual([
      { text: "Ask " },
      { text: "@QA", botRef: "bot:phone:qa" },
      { text: " and " },
      { text: "@Coder (Phone)", botRef: "bot:phone:coder" },
      { text: " now" },
    ]);
  });

  it("triggers Chinese no-space @mentions, keeps unmatched @foo plain text, and disambiguates same-device names", () => {
    const sameDevBots: HostBotDto[] = [
      {
        id: "coder-1",
        name: "Coder",
        cwd: "/bots/c1",
        isHome: false,
        isRemote: false,
        deviceId: "pc",
        deviceName: "Workstation",
        online: true,
      },
      {
        id: "coder-2",
        name: "Coder",
        cwd: "/bots/c2",
        isHome: false,
        isRemote: false,
        deviceId: "pc",
        deviceName: "Workstation",
        online: true,
      },
      {
        id: "qa",
        name: "QA",
        cwd: "/bots/qa",
        isHome: false,
        isRemote: false,
        deviceId: "pc",
        deviceName: "Workstation",
        online: true,
      },
    ];
    const refs = ["bot:pc:coder-1", "bot:pc:coder-2", "bot:pc:qa"];
    const opts = buildGroupMentionOptions(sameDevBots, refs, "pc", "Workstation");
    expect(opts.map((o) => o.mentionHandle)).toEqual([
      "Coder (Workstation · #coder-1)",
      "Coder (Workstation · #coder-2)",
      "QA",
    ]);

    const cjkTrigger = detectMentionTrigger("请@qa看下", 4, opts);
    expect(cjkTrigger).toEqual({ startIndex: 1, caretIndex: 4, query: "qa" });
    expect(detectMentionTrigger("foo@example.com", 10, opts)).toBeNull();

    const cjkParsed = extractMentionTargets("请@QA看下，顺便忽略@Composable", opts);
    expect(cjkParsed.isBroadcast).toBe(false);
    expect(cjkParsed.targetBotRefs).toEqual(["bot:pc:qa"]);

    const plainParsed = extractMentionTargets("检查 @Composable 和 @sora/web 编译", opts);
    expect(plainParsed.isBroadcast).toBe(true);
    expect(plainParsed.targetBotRefs).toEqual([]);
  });

  it("never leaks raw deviceId when deviceName is blank", () => {
    const namelessBots: HostBotDto[] = [
      {
        id: "coder",
        name: "Coder",
        cwd: "/bots/coder",
        isHome: false,
        isRemote: false,
        deviceId: "dev_pc001",
        online: true,
      },
      {
        id: "remote:dev_abc12345:coder",
        remoteBotId: "coder",
        name: "Coder",
        cwd: "/remote/coder",
        isHome: false,
        isRemote: true,
        deviceId: "dev_abc12345",
        online: true,
      },
    ];
    const opts = buildGroupMentionOptions(namelessBots, [
      "bot:dev_pc001:coder",
      "bot:dev_abc12345:coder",
    ]);
    expect(opts.map((o) => o.mentionHandle)).toEqual([
      "Coder (#coder)",
      "Coder (#coder-2)",
    ]);
  });
});

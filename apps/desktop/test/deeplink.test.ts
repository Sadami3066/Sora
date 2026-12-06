import { describe, expect, it } from "vitest";
import { extractDeepLinkFromArgv, parseDeepLinkUrl } from "../src/main/deeplink.js";

describe("desktop deep-link routing", () => {
  it("parses bot, chat, super, new-chat, feature, and settings deep links", () => {
    expect(parseDeepLinkUrl("sora://bot/bot%2Dhome")).toEqual({
      kind: "bot",
      botId: "bot-home",
    });
    expect(parseDeepLinkUrl("sora://chat/sess%2D123")).toEqual({
      kind: "chat",
      sessionId: "sess-123",
    });
    expect(parseDeepLinkUrl("sora://super")).toEqual({ kind: "super" });
    expect(parseDeepLinkUrl("sora://new-chat")).toEqual({ kind: "new_chat" });
    expect(parseDeepLinkUrl("sora://timers")).toEqual({ kind: "feature", view: "timers" });
    expect(parseDeepLinkUrl("sora://inbox")).toEqual({ kind: "feature", view: "inbox" });
    expect(parseDeepLinkUrl("sora://settings/diagnostics?checkUpdate=1")).toEqual({
      kind: "settings",
      tab: "diagnostics",
      autoCheckUpdate: true,
    });
  });

  it("ignores static app origin and invalid deep links", () => {
    expect(parseDeepLinkUrl("sora://app/index.html")).toBeNull();
    expect(parseDeepLinkUrl("sora://bot/")).toBeNull();
    expect(parseDeepLinkUrl("sora://chat/")).toBeNull();
    expect(parseDeepLinkUrl("https://example.com/chat/123")).toBeNull();
    expect(parseDeepLinkUrl("sora://unknown/foo")).toBeNull();
    expect(parseDeepLinkUrl("not a url")).toBeNull();
  });

  it("extracts valid deep link from process argv", () => {
    expect(extractDeepLinkFromArgv(["/usr/bin/sora", "--flag", "sora://inbox"])).toBe(
      "sora://inbox",
    );
    expect(extractDeepLinkFromArgv(["/usr/bin/sora", "sora://app/index.html"])).toBeNull();
  });
});

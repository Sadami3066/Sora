import { describe, expect, it } from "vitest";
import type { SessionTranscript } from "../api/types";
import { evictTranscriptLru, MAX_CACHED_TRANSCRIPTS } from "../stores/sessionStore";

function makeTranscript(id: string): SessionTranscript {
  return {
    sessionId: `s-${id}`,
    botId: id,
    turns: [],
    usage: null,
    contextPercent: 0,
    queuedInputs: [],
    pendingQuestion: null,
    loadedAt: 1,
  };
}

describe("sessionStore LRU eviction", () => {
  it("caps cached transcripts at MAX_CACHED_TRANSCRIPTS while preserving activeBotId", () => {
    const cache: Record<string, SessionTranscript> = {};
    const order: string[] = [];
    const total = MAX_CACHED_TRANSCRIPTS + 2;
    for (let i = 1; i <= total; i++) {
      const id = `bot-${i}`;
      cache[id] = makeTranscript(id);
      order.push(id);
    }

    const result = evictTranscriptLru(cache, order, "bot-1", MAX_CACHED_TRANSCRIPTS);
    expect(Object.keys(result.transcriptByBot)).toHaveLength(MAX_CACHED_TRANSCRIPTS);
    expect(result.transcriptByBot["bot-1"]).toBeDefined();
    expect(result.transcriptByBot["bot-2"]).toBeUndefined();
    expect(result.transcriptByBot["bot-3"]).toBeUndefined();
    expect(result.transcriptByBot[`bot-${total}`]).toBeDefined();
  });
});

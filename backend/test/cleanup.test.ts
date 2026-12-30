import { afterEach, describe, expect, it, vi } from "vitest";
import { cleanup, cleanupTimeoutMs } from "../src/cleanup";

const raw = "this is what was said";

/** Stubs Anthropic with one answer and returns the request bodies it was sent. */
function stubAnthropic(stop_reason: string | undefined): Record<string, unknown>[] {
  const bodies: Record<string, unknown>[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (_url: string, init: RequestInit) => {
      bodies.push(JSON.parse(init.body as string));
      return Response.json({
        stop_reason,
        content: [{ type: "text", text: raw }],
        usage: { input_tokens: 10, output_tokens: 20 },
      });
    }),
  );
  return bodies;
}

afterEach(() => vi.unstubAllGlobals());

describe("cleanup time limit", () => {
  it("grows the time limit with the note", () => {
    expect(cleanupTimeoutMs(0)).toBe(8000);
    expect(cleanupTimeoutMs(3302)).toBe(17906);
  });
  it("caps the time limit at 30 seconds", () => {
    expect(cleanupTimeoutMs(50_000)).toBe(30_000);
  });
  it("gives the request the limit for its own length", async () => {
    const timeout = vi.spyOn(AbortSignal, "timeout");
    stubAnthropic("end_turn");
    await cleanup({ ANTHROPIC_API_KEY: "a" }, "x".repeat(3302), "");
    expect(timeout).toHaveBeenCalledWith(17906);
    timeout.mockRestore();
  });
});

describe("cleanup request and answer", () => {
  it("asks for low effort and leaves thinking alone", async () => {
    const bodies = stubAnthropic("end_turn");
    await cleanup({ ANTHROPIC_API_KEY: "a" }, raw, "");
    expect(bodies[0].output_config).toEqual({ effort: "low" });
    expect(bodies[0].thinking).toBeUndefined();
  });
  // The answer's text is the full raw text, so only stop_reason can reject it.
  it.each(["max_tokens", "refusal", undefined])("rejects an answer that stopped with %s", async (stop) => {
    stubAnthropic(stop);
    const result = await cleanup({ ANTHROPIC_API_KEY: "a" }, raw, "");
    expect(result.text).toBeNull();
    expect(result.outputTokens).toBe(20); // still billed, so still counted
  });
  it("accepts an answer that stopped with end_turn", async () => {
    stubAnthropic("end_turn");
    expect((await cleanup({ ANTHROPIC_API_KEY: "a" }, raw, "")).text).toBe(raw);
  });
});

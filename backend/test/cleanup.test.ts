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
  it("leaves thinking and effort at the model's defaults", async () => {
    const bodies = stubAnthropic("end_turn");
    await cleanup({ ANTHROPIC_API_KEY: "a" }, raw, "");
    expect(bodies[0].output_config).toBeUndefined();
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

describe("cleanup of a long note", () => {
  // Three pieces, each starting with a number that says which one it is.
  const sentence = (i: number) => `Item ${String(i).padStart(3, "0")} ${"word ".repeat(17)}end.`;
  const long = Array.from({ length: 42 }, (_, i) => sentence(i)).join(" ");
  const key = { ANTHROPIC_API_KEY: "a" };
  type Body = { system: string; messages: { content: string }[] };

  /** Answers each piece with its own text in capitals. `fail` says whether a given try of a piece should fail. */
  function stubPieces(fail: (piece: string, attempt: number) => boolean = () => false) {
    const seen: Body[] = [];
    const tries = new Map<string, number>();
    const stats = { open: 0, mostOpen: 0 };
    vi.stubGlobal(
      "fetch",
      vi.fn(async (_url: string, init: RequestInit) => {
        const body = JSON.parse(init.body as string) as Body;
        seen.push(body);
        const piece = body.messages[0].content.replace(/<\/?transcript>/g, "");
        const attempt = (tries.get(piece) ?? 0) + 1;
        tries.set(piece, attempt);
        stats.mostOpen = Math.max(stats.mostOpen, ++stats.open);
        await new Promise((r) => setTimeout(r, 5));
        stats.open--;
        if (fail(piece, attempt)) return new Response("busy", { status: 529 });
        return Response.json({
          stop_reason: "end_turn",
          content: [{ type: "text", text: piece.toUpperCase() }],
          usage: { input_tokens: 100, output_tokens: 10 },
        });
      }),
    );
    return { seen, stats };
  }

  it("cleans the pieces at the same time and puts them back in order", async () => {
    const { seen, stats } = stubPieces();
    const result = await cleanup(key, long, "");
    expect(seen.length).toBeGreaterThan(1);
    expect(stats.mostOpen).toBe(seen.length);
    expect(result.text).toBe(long.toUpperCase());
    expect(result).toMatchObject({ inputTokens: 100 * seen.length, outputTokens: 10 * seen.length });
  });
  it("tells only the later pieces that they carry on from earlier text", async () => {
    const { seen } = stubPieces();
    await cleanup(key, long, "");
    const first = seen.find((b) => b.messages[0].content.includes("Item 000"))!;
    const later = seen.filter((b) => b !== first);
    expect(later.length).toBeGreaterThan(0);
    for (const b of later) expect(b.system.startsWith(first.system)).toBe(true);
    for (const b of later) expect(b.system.length).toBeGreaterThan(first.system.length);
  });
  it("sends a short note exactly as before", async () => {
    const { seen } = stubPieces();
    await cleanup(key, raw, "Akroyd");
    const { seen: again } = stubPieces();
    await cleanup(key, long, "Akroyd");
    expect(seen).toHaveLength(1);
    expect(seen[0].messages[0].content).toBe(`<transcript>${raw}</transcript>`);
    expect(seen[0].system).toBe(again.find((b) => b.messages[0].content.includes("Item 000"))!.system);
  });
  it("tries a failed piece once more", async () => {
    stubPieces((piece, attempt) => piece.includes("Item 020") && attempt === 1);
    expect((await cleanup(key, long, "")).text).toBe(long.toUpperCase());
  });
  it("keeps the raw words of a piece that fails twice, and cleans the rest", async () => {
    const { seen } = stubPieces((piece) => piece.includes("Item 020"));
    const { text } = await cleanup(key, long, "");
    expect(text).toContain("Item 020 word");
    expect(text).toContain("ITEM 000 WORD");
    expect(text).toContain("ITEM 041 WORD");
    expect(text!.toLowerCase()).toBe(long.toLowerCase());
    expect(seen.filter((b) => b.messages[0].content.includes("Item 020"))).toHaveLength(2);
  });
  it("fails as a whole when every piece fails", async () => {
    stubPieces(() => true);
    expect((await cleanup(key, long, "")).text).toBeNull();
  });
  it("does not retry a short note", async () => {
    const { seen } = stubPieces(() => true);
    expect((await cleanup(key, raw, "")).text).toBeNull();
    expect(seen).toHaveLength(1);
  });
});

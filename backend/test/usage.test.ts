import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import worker, { type Env } from "../src/index";
import { MIN_BILLED_SECONDS, billedSeconds } from "../src/usage";

const prepared: { sql: string; args: unknown[] }[] = [];
let failUsage = false;

const env = {
  MODE: "real",
  GROQ_API_KEY: "g",
  ANTHROPIC_API_KEY: "a",
  MAC_TOKEN: "mac-t",
  ANDROID_TOKEN: "and-t",
  SYNC_TOKEN: "sync-t",
  DB: {
    prepare(sql: string) {
      return { bind: (...args: unknown[]) => ({ sql, args }) };
    },
    async batch(stmts: { sql: string; args: unknown[] }[]) {
      if (failUsage && stmts.some((s) => /INTO usage/.test(s.sql))) throw new Error("d1 down");
      prepared.push(...stmts);
      return [];
    },
  },
} as unknown as Env;

const pending: Promise<unknown>[] = [];
const ctx = { waitUntil: (p: Promise<unknown>) => void pending.push(p) } as ExecutionContext;

const dictate = (headers: Record<string, string> = {}) =>
  worker.fetch(
    new Request("https://x/v1/dictate", {
      method: "POST",
      headers: { authorization: "Bearer mac-t", "content-type": "audio/wav", ...headers },
      body: new Uint8Array(2000),
    }),
    env,
    ctx,
  );

function stub(opts: { duration?: number; segments?: unknown[]; cleanup?: Response }) {
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string) => {
      if (url.includes("groq")) {
        return Response.json({
          duration: opts.duration,
          segments: opts.segments ?? [{ text: " hello world ", no_speech_prob: 0.01 }],
        });
      }
      return (
        opts.cleanup ??
        Response.json({
          stop_reason: "end_turn",
          content: [{ type: "text", text: "Hello world." }],
          usage: { input_tokens: 1100, output_tokens: 90 },
        })
      );
    }),
  );
}

const usageRows = () => prepared.filter((s) => /INTO usage/.test(s.sql));

beforeEach(() => {
  prepared.length = 0;
  pending.length = 0;
  failUsage = false;
});
afterEach(() => vi.unstubAllGlobals());

describe("billedSeconds", () => {
  it("rounds up", () => {
    expect(billedSeconds(10.1)).toBe(11);
    expect(billedSeconds(59.001)).toBe(60);
    expect(billedSeconds(25)).toBe(25);
  });
  it("has a minimum of MIN_BILLED_SECONDS", () => {
    expect(MIN_BILLED_SECONDS).toBe(10);
    expect(billedSeconds(0)).toBe(10);
    expect(billedSeconds(3.2)).toBe(10);
    expect(billedSeconds(10)).toBe(10);
  });
});

describe("usage row", () => {
  it("is written with the right numbers", async () => {
    stub({ duration: 12.4 });
    const body = (await (await dictate({ "x-client": "android" })).json()) as { id: string };
    await Promise.all(pending);
    const rows = usageRows();
    expect(rows).toHaveLength(1);
    const [id, , caller, client, audio, billed, inTok, outTok, cleaned] = rows[0].args;
    expect(id).toBe(body.id);
    expect([caller, client, audio, billed, inTok, outTok, cleaned]).toEqual(["mac", "android", 12.4, 13, 1100, 90, 1]);
  });
  it("has 0 tokens when cleanup failed before an answer", async () => {
    stub({ duration: 3, cleanup: new Response("x", { status: 500 }) });
    await dictate();
    await Promise.all(pending);
    const [, , , , audio, billed, inTok, outTok, cleaned] = usageRows()[0].args;
    expect([audio, billed, inTok, outTok, cleaned]).toEqual([3, 10, 0, 0, 0]);
  });
  it("counts tokens even when a guard rejects the answer", async () => {
    stub({
      duration: 5,
      cleanup: Response.json({
        stop_reason: "end_turn",
        content: [{ type: "text", text: "Hello world. ".repeat(10) }],
        usage: { input_tokens: 1000, output_tokens: 50 },
      }),
    });
    await dictate();
    await Promise.all(pending);
    const [, , , , , , inTok, outTok, cleaned] = usageRows()[0].args;
    expect([inTok, outTok, cleaned]).toEqual([1000, 50, 0]);
  });
  it("is written when no speech was found, and holds no text", async () => {
    stub({ duration: 4, segments: [{ text: "thanks", no_speech_prob: 0.9 }] });
    await dictate();
    await Promise.all(pending);
    expect(usageRows()).toHaveLength(1);
    expect(usageRows()[0].args.some((a) => typeof a === "string" && /thanks|hello/.test(a))).toBe(false);
    expect(prepared.some((s) => /INTO history/.test(s.sql))).toBe(false);
  });
  it("is not written when ASR fails", async () => {
    vi.stubGlobal("fetch", vi.fn(async () => new Response("boom", { status: 500 })));
    expect((await dictate()).status).toBe(502);
    await Promise.all(pending);
    expect(usageRows()).toHaveLength(0);
  });
  it("uses 0 audio seconds, billed as the minimum, when Groq reports no duration", async () => {
    stub({});
    await dictate();
    await Promise.all(pending);
    const [, , , , audio, billed] = usageRows()[0].args;
    expect([audio, billed]).toEqual([0, 10]);
  });
});

describe("a failed usage write", () => {
  it("leaves the response unchanged and still writes history", async () => {
    stub({ duration: 8 });
    failUsage = true;
    const r = await dictate();
    expect(r.status).toBe(200);
    expect(await r.json()).toMatchObject({ text: "Hello world.", raw: "hello world", cleaned: true, empty: false });
    await expect(Promise.all(pending)).resolves.toBeDefined();
    expect(usageRows()).toHaveLength(0);
    expect(prepared.some((s) => /INTO history/.test(s.sql))).toBe(true);
  });
});

import { afterEach, describe, expect, it, vi } from "vitest";
import { cleanup } from "../src/cleanup";
import { CONTINUED_NOTE } from "../src/pieces";
import { finishStyle, parseStyle } from "../src/style";
import worker, { type Env } from "../src/index";
import cleanupPrompt from "../../prompt/cleanup.md";
import shortPart from "../../prompt/style-short.md";
import veryShortPart from "../../prompt/style-very-short.md";

const TODAY = cleanupPrompt.replace("{{DICTIONARY}}", "Akroyd");
const env = { ANTHROPIC_API_KEY: "a" };

/** Stubs Anthropic. [answer] gets the transcript and gives the cleaned text, or null to fail. Returns the prompts it was sent. */
function stubAnthropic(answer: (transcript: string) => string | null): string[] {
  const prompts: string[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (_url: string, init: RequestInit) => {
      const body = JSON.parse(init.body as string);
      prompts.push(body.system);
      const text = answer(body.messages[0].content.replace(/<\/?transcript>/g, ""));
      if (text === null) return new Response("overloaded", { status: 529 });
      return Response.json({ stop_reason: "end_turn", content: [{ type: "text", text }] });
    }),
  );
  return prompts;
}

afterEach(() => vi.unstubAllGlobals());

describe("style names", () => {
  it("knows two styles, and takes anything else for normal", () => {
    expect(["short", "very_short", "normal", "loud", "", null].map(parseStyle)).toEqual([
      "short", "very_short", "normal", "normal", "normal", "normal",
    ]);
  });
});

describe("finishing the text", () => {
  it.each([
    ["Btw Sam is IN. Ok.", "very_short", "btw sam is in. ok"],
    ["Really?", "very_short", "really?"],
    ["Btw I'm in.", "short", "Btw I'm in"],
    ["Wait...", "short", "Wait..."],
    ["Hi Sam.", "normal", "Hi Sam."],
  ] as const)("%s in %s is %s", (text, style, expected) => {
    expect(finishStyle(text, style)).toBe(expected);
  });
});

describe("cleanup in a style", () => {
  it("a normal note sends today's prompt and nothing else", async () => {
    const prompts = stubAnthropic((t) => t);
    await cleanup(env, "hi sam", "Akroyd");
    await cleanup(env, "hi sam", "Akroyd", "normal");
    expect(prompts).toEqual([TODAY, TODAY]);
  });

  it.each([["short", shortPart], ["very_short", veryShortPart]] as const)(
    "%s adds its own part after the prompt",
    async (style, part) => {
      const prompts = stubAnthropic((t) => t);
      await cleanup(env, "hi sam", "Akroyd", style);
      expect(prompts).toEqual([`${TODAY}\n\n${part}`]);
    },
  );

  const long = Array.from({ length: 60 }, (_, i) => `This is Sentence number ${i} of the note.`).join(" ");

  it("gives the style to every piece of a long note", async () => {
    const prompts = stubAnthropic((t) => t);
    await cleanup(env, long, "Akroyd", "very_short");
    const styled = `${TODAY}\n\n${veryShortPart}`;
    expect(prompts.length).toBeGreaterThan(1);
    expect(prompts[0]).toBe(styled);
    for (const later of prompts.slice(1)) expect(later).toBe(styled + CONTINUED_NOTE);
  });

  it("finishes a piece that kept its raw words", async () => {
    stubAnthropic((t) => (t.includes("number 0 ") ? null : t));
    const { text } = await cleanup(env, long, "", "very_short");
    expect(text).toBe(long.toLowerCase().replace(/\.$/, ""));
  });

  it("keeps a much shorter answer for a style, and refuses it for a normal note", async () => {
    stubAnthropic(() => "x".repeat(80));
    const raw = "y".repeat(200);
    expect((await cleanup(env, raw, "", "very_short")).text).toBe("x".repeat(80));
    expect((await cleanup(env, raw, "", "short")).text).toBe("x".repeat(80));
    expect((await cleanup(env, raw, "")).text).toBeNull();
  });
});

describe("POST /v1/dictate?style=", () => {
  const real = {
    MODE: "real", GROQ_API_KEY: "g", ANTHROPIC_API_KEY: "a", ANDROID_TOKEN: "and-t",
    DB: { prepare: (sql: string) => ({ bind: () => sql, all: async () => ({ results: [] }) }), batch: async () => [] },
  } as unknown as Env;
  const dictate = async (query: string, cleaned: string | null) => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async (url: string) => {
        if (url.includes("groq")) return Response.json({ segments: [{ text: "By the way Sam", no_speech_prob: 0 }] });
        if (cleaned === null) return new Response("overloaded", { status: 529 });
        return Response.json({ stop_reason: "end_turn", content: [{ type: "text", text: cleaned }] });
      }),
    );
    const res = await worker.fetch(
      new Request(`https://x/v1/dictate${query}`, {
        method: "POST",
        headers: { authorization: "Bearer and-t", "content-type": "audio/ogg" },
        body: new Uint8Array(2000),
      }),
      real,
      { waitUntil: () => {} } as unknown as ExecutionContext,
    );
    return (await res.json()) as { text: string; raw: string; cleaned: boolean };
  };

  it("writes the text in the style and leaves raw alone", async () => {
    expect(await dictate("?style=very_short", "Btw Sam.")).toMatchObject({ text: "btw sam", raw: "By the way Sam", cleaned: true });
  });
  it("is a normal cleanup without a style, or with one it does not know", async () => {
    expect((await dictate("", "By the way, Sam.")).text).toBe("By the way, Sam.");
    expect((await dictate("?style=loud", "By the way, Sam.")).text).toBe("By the way, Sam.");
  });
  it("gives the raw text when cleanup fails", async () => {
    expect(await dictate("?style=very_short", null)).toMatchObject({ text: "By the way Sam", cleaned: false });
  });
});

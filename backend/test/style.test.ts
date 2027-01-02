import { afterEach, describe, expect, it, vi } from "vitest";
import { cleanup } from "../src/cleanup";
import { CONTINUED_NOTE } from "../src/pieces";
import { finishStyle, parseStyle } from "../src/style";
import worker, { type Env } from "../src/index";
import cleanupPrompt from "../../prompt/cleanup.md";
import chatPart from "../../prompt/style-chat.md";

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
    ["Btw Sam is IN. Okay.", "very_short", "btw Sam is IN. ok"],
    ["Really?", "very_short", "really?"],
    ["Btw I'm in.", "short", "Btw I'm in"],
    ["Wait...", "short", "Wait..."],
    ["Hi Sam.", "normal", "Hi Sam."],
    ["By the way, I don't know if I'm coming, because Sam can't.", "very_short", "btw idk if I'm coming bc Sam can't"],
    ["By the way, I don't know if I'm coming, because Sam can't.", "short", "Btw I don't know if I'm coming, because Sam can't"],
    ["By the way, I don't know because it's 7 o'clock.", "normal", "By the way, I don't know because it's 7 o'clock."],
    ["Okay, what do you mean? I said 7 o'clock.", "very_short", "ok wdym? I said 7"],
    ["Okay, what do you mean? I said 7 o'clock.", "short", "Ok what do you mean? I said 7"],
    ["I do not know. Because of you, by the way.", "very_short", "idk. bc of you, btw"],
    // Chris's keyboard puts the apostrophes in, so they stay.
    ["We're late, she'll wait and it\u2019s fine, don't worry.", "very_short", "we're late, she'll wait and it\u2019s fine, don't worry"],
    // Chris always writes a capital I.
    ["Sam and I think I'll go, I've paid and I'd hate to miss it, i.e. I\u2019m in.", "very_short", "Sam and I think I'll go, I've paid and I'd hate to miss it, i.e. I\u2019m in"],
    ["If it's in, Ian is ill.", "very_short", "if it's in, Ian is ill"],
    // Only an ordinary word at the start of a sentence loses its capital. A word that is not on the list may be a name.
    ["The train is late. It's Sam's fault. Sam's sorry. Don't wait! Will and May are in the UK.", "very_short",
      "the train is late. it's Sam's fault. Sam's sorry. don't wait! Will and May are in the UK"],
    ["I said so. And then\nThe end.\n- This\n- London", "very_short", "I said so. and then\nthe end.\n- this\n- London"],
    ["i think i'll go", "very_short", "I think I'll go"],
    ["Dropped my phone. Luckily it works. Priya's stuck. London was fun. Two left. Zorbing later?", "very_short",
      "dropped my phone. luckily it works. Priya's stuck. London was fun. two left. Zorbing later?"],
    ["Will you come? Will said no. Will's late. Hope you're ok. Hope is here. Mark the date.", "very_short",
      "will you come? Will said no. Will's late. hope you're ok. Hope is here. mark the date"],
    ["New York was fun. New phone. Good Friday is off. Good idea. Great I'm in.", "very_short",
      "New York was fun. new phone. Good Friday is off. good idea. great I'm in"],
    ["Ha ha, that's good. Ha ha ha.", "very_short", "haha, that's good. hahaha"],
    ["Ha ha that's good.", "short", "Haha that's good"],
    ["Ha ha that's good.", "normal", "Ha ha that's good."],
    ["N.Y.E. at yours? I love N.Y.E.", "very_short", "NYE at yours? I love NYE"],
    ["LOL. Haha that's Sam.", "very_short", "lol. haha that's Sam"],
    ["New Year's Eve at yours? I don't know about new years eve.", "very_short", "NYE at yours? idk about NYE"],
    ["New Year's Eve at yours?", "short", "New Year's Eve at yours?"],
    // Chris never writes a colon or a semicolon.
    ["two things: milk and eggs. I'm late; the bus broke down.", "very_short", "two things, milk and eggs. I'm late, the bus broke down"],
    ["Two things: milk and eggs. I'm late; the bus broke down.", "short", "Two things, milk and eggs. I'm late, the bus broke down"],
    ["Two things: milk; eggs.", "normal", "Two things: milk; eggs."],
    ["I'm late; because of work.", "very_short", "I'm late bc of work"],
    ["We need:\n- milk\n- eggs", "very_short", "we need\n- milk\n- eggs"],
    ["meet at 7:30, see https://a.b/c :)", "very_short", "meet at 7:30, see https://a.b/c :)"],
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

  it.each(["short", "very_short"] as const)("%s adds the chat part after the prompt", async (style) => {
    const prompts = stubAnthropic((t) => t);
    await cleanup(env, "hi sam", "Akroyd", style);
    expect(prompts).toEqual([`${TODAY}\n\n${chatPart}`]);
  });

  const long = Array.from({ length: 60 }, (_, i) => `This is Sentence number ${i} of the note.`).join(" ");

  it("gives the style to every piece of a long note", async () => {
    const prompts = stubAnthropic((t) => t);
    await cleanup(env, long, "Akroyd", "very_short");
    const styled = `${TODAY}\n\n${chatPart}`;
    expect(prompts.length).toBeGreaterThan(1);
    expect(prompts[0]).toBe(styled);
    for (const later of prompts.slice(1)) expect(later).toBe(styled + CONTINUED_NOTE);
  });

  it("finishes a piece that kept its raw words", async () => {
    stubAnthropic((t) => (t.includes("number 0 ") ? null : t));
    const { text } = await cleanup(env, long, "", "very_short");
    expect(text).toBe(long.replaceAll("This", "this").replace(/\.$/, ""));
  });

  it("refuses an answer that lost half of the message, in every style", async () => {
    stubAnthropic(() => "x".repeat(80));
    for (const style of ["normal", "short", "very_short"] as const) {
      expect((await cleanup(env, "y".repeat(200), "", style)).text).toBeNull();
    }
  });
});

describe("an answer that talks about the rules", () => {
  // Seen in the prompt tests: the message, then a discussion of the rules, then the message again.
  it("is refused for a style, where a text never gets much longer", async () => {
    const raw = "y".repeat(300);
    stubAnthropic(() => `${raw}\n\nwait, check the rules: ${"z".repeat(80)}`);
    expect((await cleanup(env, raw, "", "very_short")).text).toBeNull();
    expect((await cleanup(env, raw, "", "short")).text).toBeNull();
    expect((await cleanup(env, raw, "")).text).not.toBeNull();
  });
  it("leaves room for the full stop and line breaks of a very short one", async () => {
    stubAnthropic(() => "Yes.");
    expect((await cleanup(env, "yes", "", "very_short")).text).toBe("yes");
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
    expect(await dictate("?style=very_short", "Btw Sam.")).toMatchObject({ text: "btw Sam", raw: "By the way Sam", cleaned: true });
  });
  it("is a normal cleanup without a style, or with one it does not know", async () => {
    expect((await dictate("", "By the way, Sam.")).text).toBe("By the way, Sam.");
    expect((await dictate("?style=loud", "By the way, Sam.")).text).toBe("By the way, Sam.");
  });
  it("gives the raw text when cleanup fails", async () => {
    expect(await dictate("?style=very_short", null)).toMatchObject({ text: "By the way Sam", cleaned: false });
  });
});

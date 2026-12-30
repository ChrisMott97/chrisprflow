import cleanupPrompt from "../../prompt/cleanup.md";

export const CLEANUP_MODEL = "claude-haiku-5-5";
// The answer is the whole note written out again, so a longer note needs longer. Measured at about
// 3.2 ms per output token, which is about 1 ms per character. The cap stays well inside the
// Android client's 60 s read timeout.
const TIMEOUT_BASE_MS = 8000;
const TIMEOUT_MS_PER_CHAR = 3;
const TIMEOUT_MAX_MS = 30_000;
export const MIN_LENGTH_RATIO = 0.5;
export const MAX_LENGTH_RATIO = 1.5;
// Below this many characters the lower bound is skipped: a short dictation with a
// self-correction or heavy filler legitimately shrinks by more than half.
export const MIN_LENGTH_CHECK_CHARS = 100;
const MAX_TOKENS = 4096;

export function cleanupTimeoutMs(rawChars: number): number {
  return Math.min(TIMEOUT_BASE_MS + TIMEOUT_MS_PER_CHAR * rawChars, TIMEOUT_MAX_MS);
}

interface CleanupEnv {
  ANTHROPIC_API_KEY: string;
}

export interface CleanupResult {
  /** The cleaned text, or null when cleanup failed any guard. */
  text: string | null;
  /** Tokens the answer was billed for. Both 0 when there was no answer. */
  inputTokens: number;
  outputTokens: number;
}

export async function cleanup(env: CleanupEnv, raw: string, dictionary: string): Promise<CleanupResult> {
  const result: CleanupResult = { text: null, inputTokens: 0, outputTokens: 0 };
  try {
    const res = await fetch("https://api.anthropic.com/v1/messages", {
      method: "POST",
      headers: {
        "x-api-key": env.ANTHROPIC_API_KEY,
        "anthropic-version": "2023-06-01",
        "content-type": "application/json",
      },
      body: JSON.stringify({
        model: CLEANUP_MODEL,
        max_tokens: MAX_TOKENS,
        // Low effort keeps Haiku from thinking for seconds over a long note. Turning thinking off is as quick,
        // but it cut the speaker's own words ("I was thinking") in the prompt tests.
        output_config: { effort: "low" },
        // A function replacer, so "$&" and friends in a term are not treated as patterns.
        system: cleanupPrompt.replace("{{DICTIONARY}}", () => dictionary),
        messages: [{ role: "user", content: `<transcript>${raw}</transcript>` }],
      }),
      signal: AbortSignal.timeout(cleanupTimeoutMs(raw.length)),
    });
    if (!res.ok) return result;
    const data = (await res.json()) as {
      stop_reason?: string;
      content?: { type: string; text?: string }[];
      usage?: { input_tokens?: number; output_tokens?: number };
    };
    result.inputTokens = data.usage?.input_tokens ?? 0;
    result.outputTokens = data.usage?.output_tokens ?? 0;
    // Anything else is a cut-off or refused answer, which could be missing the end of the note.
    if (data.stop_reason !== "end_turn") return result;
    const text = (data.content ?? [])
      .filter((b) => b.type === "text")
      .map((b) => b.text ?? "")
      .join("")
      .trim();
    // An empty answer is never a cleanup, even for short input.
    if (!text) return result;
    if (raw.length >= MIN_LENGTH_CHECK_CHARS && text.length < raw.length * MIN_LENGTH_RATIO) return result;
    if (text.length > raw.length * MAX_LENGTH_RATIO) return result;
    result.text = text;
    return result;
  } catch {
    return result;
  }
}

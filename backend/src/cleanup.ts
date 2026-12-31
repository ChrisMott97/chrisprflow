import cleanupPrompt from "../../prompt/cleanup.md";
import shortPrompt from "../../prompt/style-short.md";
import veryShortPrompt from "../../prompt/style-very-short.md";
import { CONTINUED_NOTE, joinPieces, splitForCleanup } from "./pieces";
import { finishStyle, minLengthRatio, type Style } from "./style";

export const CLEANUP_MODEL = "claude-haiku-5-5";
// The answer is the whole note written out again, so a longer note needs longer. Measured at about
// 3.2 ms per output token, which is about 1 ms per character. The cap stays well inside the
// Android client's 60 s read timeout.
const TIMEOUT_BASE_MS = 8000;
const TIMEOUT_MS_PER_CHAR = 3;
const TIMEOUT_MAX_MS = 30_000;
export const MAX_LENGTH_RATIO = 1.5;
// Below this many characters the lower bound is skipped: a short dictation with a
// self-correction or heavy filler legitimately shrinks by more than half.
export const MIN_LENGTH_CHECK_CHARS = 100;
const MAX_TOKENS = 4096;

// Added after the cleanup prompt. A normal note gets that prompt alone.
const STYLE_PARTS: Record<Style, string> = {
  normal: "",
  short: `\n\n${shortPrompt}`,
  very_short: `\n\n${veryShortPrompt}`,
};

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

/**
 * Cleans a transcript. A long one is cleaned in pieces at the same time, because the wait grows with the
 * length of the answer. A piece that fails twice keeps its raw words; only when all fail is the text null.
 */
export async function cleanup(
  env: CleanupEnv,
  raw: string,
  dictionary: string,
  style: Style = "normal",
): Promise<CleanupResult> {
  const result = await cleanAll(env, raw, dictionary, style);
  return result.text === null ? result : { ...result, text: finishStyle(result.text, style) };
}

async function cleanAll(env: CleanupEnv, raw: string, dictionary: string, style: Style): Promise<CleanupResult> {
  // A function replacer, so "$&" and friends in a term are not treated as patterns.
  const system = cleanupPrompt.replace("{{DICTIONARY}}", () => dictionary) + STYLE_PARTS[style];
  const pieces = splitForCleanup(raw);
  if (pieces.length === 1) return cleanPiece(env, raw, system, style);

  const results = await Promise.all(
    pieces.map(async (piece, i) => {
      const prompt = i === 0 ? system : system + CONTINUED_NOTE;
      const first = await cleanPiece(env, piece, prompt, style);
      if (first.text !== null) return first;
      const second = await cleanPiece(env, piece, prompt, style);
      return {
        text: second.text,
        inputTokens: first.inputTokens + second.inputTokens,
        outputTokens: first.outputTokens + second.outputTokens,
      };
    }),
  );
  const cleaned = results.some((r) => r.text !== null);
  return {
    text: cleaned ? joinPieces(results.map((r, i) => r.text ?? pieces[i])) : null,
    inputTokens: results.reduce((sum, r) => sum + r.inputTokens, 0),
    outputTokens: results.reduce((sum, r) => sum + r.outputTokens, 0),
  };
}

async function cleanPiece(env: CleanupEnv, raw: string, system: string, style: Style): Promise<CleanupResult> {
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
        // No thinking or effort setting, on purpose. Both were tried to make long notes quicker, and both made
        // the text worse in the prompt tests. Results are in docs/dictation-plan-i-phone.md.
        system,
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
    if (raw.length >= MIN_LENGTH_CHECK_CHARS && text.length < raw.length * minLengthRatio(style)) return result;
    if (text.length > raw.length * MAX_LENGTH_RATIO) return result;
    result.text = text;
    return result;
  } catch {
    return result;
  }
}

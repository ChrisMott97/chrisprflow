import { AsrError, transcribe } from "./asr";
import { cleanup } from "./cleanup";
import { cleanupDictionary, loadDictionary, whisperPrompt, type Term } from "./dictionary";
import { saveHistory } from "./history";
import { parseStyle } from "./style";
import { billedSeconds, saveUsage } from "./usage";
import { err, json, ulid } from "./http";
import type { Env } from "./index";

export const NO_SPEECH_THRESHOLD = 0.6;
// Under this size there cannot be speech; the mock table also treats it as empty.
export const MIN_AUDIO_BYTES = 1024;
export const MAX_BYTES = 25 * 1024 * 1024;
export const ACCEPTED_TYPES = ["audio/wav", "audio/flac", "audio/mp4", "audio/ogg"];

export async function dictateReal(
  req: Request,
  url: URL,
  env: Env,
  ctx: Pick<ExecutionContext, "waitUntil">,
  caller: string,
): Promise<Response> {
  const type = (req.headers.get("content-type") ?? "").split(";")[0].trim();
  if (!ACCEPTED_TYPES.includes(type)) {
    return err(415, "bad_audio_type", `Unsupported content type: ${type || "none"}`);
  }
  const declared = Number(req.headers.get("content-length") ?? 0);
  if (declared > MAX_BYTES) return err(413, "too_large", "Audio over 25 MB");
  const audio = await req.arrayBuffer();
  if (audio.byteLength > MAX_BYTES) return err(413, "too_large", "Audio over 25 MB");

  if (audio.byteLength < MIN_AUDIO_BYTES) {
    return json({ id: ulid(), text: "", raw: "", cleaned: false, empty: true, ms: { asr: 0, cleanup: 0 } });
  }

  // A failed dictionary read must not stop dictation.
  const terms: Term[] = await loadDictionary(env.DB).catch(() => []);

  const t0 = Date.now();
  let segments;
  let audioSeconds = 0;
  try {
    ({ segments, durationSeconds: audioSeconds } = await transcribe(env, audio, type, whisperPrompt(terms)));
  } catch (e) {
    if (e instanceof AsrError) return err(502, "asr_failed", e.message);
    throw e;
  }
  const asrMs = Date.now() - t0;

  const raw = segments
    .filter((s) => s.noSpeechProb <= NO_SPEECH_THRESHOLD)
    .map((s) => s.text.trim())
    .filter(Boolean)
    .join(" ");
  const id = ulid();
  const xClient = req.headers.get("x-client");
  const client = xClient === "mac" || xClient === "android" ? xClient : caller;
  const usage = { id, caller, client, audioSeconds, billedSeconds: billedSeconds(audioSeconds) };
  if (!raw) {
    // The audio still reached ASR, so it still counts towards usage.
    ctx.waitUntil(saveUsage(env.DB, { ...usage, inputTokens: 0, outputTokens: 0, cleaned: false }).catch(() => {}));
    return json({ id, text: "", raw: "", cleaned: false, empty: true, ms: { asr: asrMs, cleanup: 0 } });
  }

  let text = raw;
  let cleaned = false;
  let cleanupMs = 0;
  let inputTokens = 0;
  let outputTokens = 0;
  if (url.searchParams.get("cleanup") !== "0") {
    const t1 = Date.now();
    const result = await cleanup(env, raw, cleanupDictionary(terms), parseStyle(url.searchParams.get("style")));
    cleanupMs = Date.now() - t1;
    inputTokens = result.inputTokens;
    outputTokens = result.outputTokens;
    if (result.text !== null) {
      text = result.text;
      cleaned = true;
    }
  }

  // Separate catches: a failed usage write must not lose the history row, or the reverse.
  ctx.waitUntil(
    Promise.all([
      saveHistory(env.DB, { id, client, raw, text, cleaned, asrMs, cleanupMs }).catch(() => {}),
      saveUsage(env.DB, { ...usage, inputTokens, outputTokens, cleaned }).catch(() => {}),
    ]),
  );

  return json({ id, text, raw, cleaned, empty: false, ms: { asr: asrMs, cleanup: cleanupMs } });
}

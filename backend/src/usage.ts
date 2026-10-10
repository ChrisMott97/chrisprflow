// Groq bills at least this many seconds per request.
export const MIN_BILLED_SECONDS = 10;

export interface UsageRow {
  id: string;
  caller: string;
  client: string;
  audioSeconds: number;
  billedSeconds: number;
  inputTokens: number;
  outputTokens: number;
  cleaned: boolean;
}

export function billedSeconds(audioSeconds: number): number {
  return Math.max(MIN_BILLED_SECONDS, Math.ceil(audioSeconds));
}

/** Numbers only: never text or audio. */
export async function saveUsage(db: D1Database, row: UsageRow): Promise<void> {
  await db.batch([
    db
      .prepare(
        "INSERT INTO usage (id, created_at, caller, client, audio_seconds, billed_seconds, input_tokens, output_tokens, cleaned) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
      )
      .bind(
        row.id,
        new Date().toISOString().replace(/\.\d+Z$/, "Z"),
        row.caller,
        row.client,
        row.audioSeconds,
        row.billedSeconds,
        row.inputTokens,
        row.outputTokens,
        row.cleaned ? 1 : 0,
      ),
  ]);
}

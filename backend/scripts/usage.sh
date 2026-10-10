#!/bin/sh
# Usage report: one row per caller per day, newest first.
# Usage: scripts/usage.sh [--remote]    (default: the local database)
# Prices are from docs/dictation-plan-costs.md. Check them there before relying on the estimate.
set -eu

HAIKU_INPUT_USD_PER_MTOK=0.10
HAIKU_OUTPUT_USD_PER_MTOK=0.50
GROQ_USD_PER_AUDIO_HOUR=0.04 # Free today; shown as the cost if ASR were paid.

where=--local
[ "${1:-}" = "--remote" ] && where=--remote

cd "$(dirname "$0")/.."

npx wrangler d1 execute dictation "$where" --json --command "
SELECT
  substr(created_at, 1, 10) AS day,
  caller,
  COUNT(*) AS dictations,
  ROUND(SUM(audio_seconds), 1) AS audio_s,
  SUM(billed_seconds) AS billed_s,
  SUM(input_tokens) AS in_tok,
  SUM(output_tokens) AS out_tok,
  ROUND(SUM(input_tokens) * $HAIKU_INPUT_USD_PER_MTOK / 1e6
      + SUM(output_tokens) * $HAIKU_OUTPUT_USD_PER_MTOK / 1e6, 5) AS haiku_usd,
  ROUND(SUM(billed_seconds) * $GROQ_USD_PER_AUDIO_HOUR / 3600.0, 5) AS groq_if_paid_usd
FROM usage
GROUP BY day, caller
ORDER BY day DESC, caller
" 2>/dev/null | node -e '
const out = JSON.parse(require("fs").readFileSync(0, "utf8"));
const rows = (out[0] && out[0].results) || [];
if (!rows.length) { console.log("No usage rows."); process.exit(0); }
const cols = Object.keys(rows[0]);
const w = cols.map((c) => Math.max(c.length, ...rows.map((r) => String(r[c]).length)));
const line = (r) => cols.map((c, i) => String(r[c]).padStart(w[i])).join("  ");
console.log(line(Object.fromEntries(cols.map((c) => [c, c]))));
for (const r of rows) console.log(line(r));
'

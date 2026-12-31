# prompt/
The cleanup prompt (`cleanup.md`) with a `{{DICTIONARY}}` placeholder, its cases (`cases.jsonl`) and a runner (`run.ts`). Plan: `docs/dictation-plan-b-prompt.md`.
- Build: none
- Test: `node run.ts` (needs `ANTHROPIC_API_KEY` in the shell; prints one line per case plus failure detail). `--runs 3` repeats the set, `--verbose` prints passing output too. Long cases are cleaned in pieces with `backend/src/pieces.ts`, as the Worker does; `--whole` cleans them in one go. Exits 1 on any failure.
- `cases.jsonl`: `must_contain` is case-sensitive and `a|b` means either; `must_not_contain` is whole-word and case-insensitive; optional `max_len`.
- `style-short.md` and `style-very-short.md` are added after `cleanup.md` for a dictation in that style. A case with `"style"` uses them, and `--style` runs only
  those. What must not depend on the model (lowercase, no last full stop) is in `backend/src/style.ts`, which the runner uses too.
- The backend imports `cleanup.md` as it is. Keep it to the prompt text and the one `{{DICTIONARY}}` marker.

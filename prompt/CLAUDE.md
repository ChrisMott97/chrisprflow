# prompt/
The cleanup prompt (`cleanup.md`) with a `{{DICTIONARY}}` placeholder, its cases (`cases.jsonl`) and a runner (`run.ts`). Plan: `docs/dictation-plan-b-prompt.md`.
- Build: none
- Test: `node run.ts` (needs `ANTHROPIC_API_KEY` in the shell; prints one line per case plus failure detail). `--runs 3` repeats the set, `--verbose` prints passing output too. Long cases are cleaned in pieces with `backend/src/pieces.ts`, as the Worker does; `--whole` cleans them in one go. Exits 1 on any failure.
- `cases.jsonl`: `must_contain` is case-sensitive and `a|b` means either; `must_not_contain` is whole-word and case-insensitive; optional `max_len`.
- `style-chat.md` is added after `cleanup.md` for a dictation in the short or very short style, and `style-very-short.md` after
  that for very short only. A case with `"style"` uses them, and
  `--style` runs only those. The shortenings themselves (btw, bc) are in `backend/src/style.ts`, not in the prompt,
  so that they never depend on the model. The runner uses that file too.
- The backend imports `cleanup.md` as it is. Keep it to the prompt text and the one `{{DICTIONARY}}` marker.

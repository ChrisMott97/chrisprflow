# J1 Writing Styles Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Hold the bubble, slide to a style, let go, and the dictation is written as now, short, or very short.

**Architecture:** The phone sends `?style=`. The Worker adds a style part to the cleanup prompt and finishes the text in code. On the phone, plain Kotlin holds the menu's movement and the choice of style; `Bubble` only wires touches, windows and frames to them.

**Tech Stack:** TypeScript Worker with Vitest. Kotlin Android app (minSdk 34), JUnit 4.

**Spec:** `docs/dictation-plan-j-styles.md`, section "J1".

**Changed after the first prompt run (2027-01-01):** one `prompt/style-chat.md` replaced the two style files, the shortenings moved into
`finishStyle`, and `lengthIsRight` replaced `minLengthRatio`. The reason is in the spec's Status.

## Global Constraints

- Never edit `docs/dictation-plan-contract.md`. Chris has added the `?style=` line.
- Never read or print `.dev.vars` or `local.properties`. No new dependencies.
- Commit by naming files. Never `git add -A`. Do not push: a push to `main` deploys and releases.
- Logs hold app ids and fixed words only, never dictated text.
- API values: `short`, `very_short`. Normal sends no `style`. Any other value is normal.
- A normal note sends exactly today's prompt and keeps today's length limits.
- Hold 250 ms. Moving more than 8 dp first is a drag. 56 dp between styles. 140 dp towards the middle cancels.
- Menu order from the top: very short, short, normal.
- Test on the emulator (`Pixel_3a_API_34`, `-s emulator-5554`), not on Chris's phone.

## Review Focus

1. **The compressed file is refused and the WAV is sent instead:** it keeps the style. Task 3, `theWavSentInsteadKeepsTheStyle`.
2. **No signal, sent hours later:** it still has its style, and the app still shows when it was recorded. Task 3, `aSavedRecordingKeepsItsStyle`.
3. **Stopped from the Quick Settings tile, so the notification shade is in front:** the chat app's style is used, not normal. Task 4, `theShadeDoesNotCountAsLeavingTheApp`.
4. **The 10 minute limit is reached while the menu is open:** the menu closes and letting go does nothing. Task 5, on the emulator.
5. **One piece of a long very short note fails cleanup and keeps its raw words:** it is lowercase like the rest. Task 1, `finishes a piece that kept its raw words`.

---

### Task 1: Styles in the Worker

**Files:**
- Create: `backend/src/style.ts`, `prompt/style-short.md`, `prompt/style-very-short.md`, `backend/test/style.test.ts`
- Modify: `backend/src/cleanup.ts`, `backend/src/dictate.ts`, `.github/workflows/backend.yml` (add `prompt/style-*.md` to `paths`)

**Interfaces:**
- `style.ts` must not import `.md` files, because `prompt/run.ts` uses it too:
  - `type Style = "normal" | "short" | "very_short"`
  - `parseStyle(value: string | null): Style`
  - `finishStyle(text: string, style: Style): string`
  - `minLengthRatio(style: Style): number`, 0.5 for normal and 0.3 for the others
- `cleanup(env, raw, dictionary, style: Style = "normal")`

- [ ] **Step 1: Write the failing tests** in `style.test.ts`

```ts
expect(["short", "very_short", "normal", "loud", "", null].map(parseStyle))
  .toEqual(["short", "very_short", "normal", "normal", "normal", "normal"]);
expect(finishStyle("Btw Sam is IN. Ok.", "very_short")).toBe("btw sam is in. ok");
expect(finishStyle("Btw I'm in.", "short")).toBe("Btw I'm in");
expect(finishStyle("Wait...", "short")).toBe("Wait...");
expect(finishStyle("Really?", "very_short")).toBe("really?");
expect(finishStyle("Hi Sam.", "normal")).toBe("Hi Sam.");
```

  and, with `fetch` stubbed as in `cleanup.test.ts`:
  - `a normal note sends today's prompt`: the sent `system` equals `cleanup.md` with the dictionary filled in, nothing after it.
  - `each style adds its own part after the prompt`: `system` starts with the normal prompt and ends with that style's file.
  - `a later piece of a long note gets the style too`.
  - `finishes a piece that kept its raw words`: one piece fails twice, and the whole text is lowercase.
  - `a much shorter answer is kept for a style and refused for a normal note`: 200 characters in, 80 out.
  - `dictate passes ?style= on, and returns the raw text when cleanup fails`.
- [ ] **Step 2:** `npm test` fails on the missing module.
- [ ] **Step 3: Implement.** Prompt order: `cleanup.md`, blank line, style part, then `CONTINUED_NOTE` for later pieces. `finishStyle` runs once, on the joined text. The style files say that they win over the rules above on capitals, punctuation and wording, list the shortenings from the spec, and say never to add "lol" or "haha".
- [ ] **Step 4:** `npm test` and `npx tsc --noEmit` pass.
- [ ] **Step 5: Commit** `J1: writing styles in the Worker`

### Task 2: Prompt cases for the styles

**Files:** Modify `prompt/run.ts`, `prompt/cases.jsonl`, `prompt/CLAUDE.md`

**Interfaces:** Consumes `style.ts`. A case may have `"style": "short" | "very_short"`. New flag `--style` runs only cases that have one.

- [ ] **Step 1:** `run.ts` builds the prompt and finishes the text as the Worker does, and uses `minLengthRatio(style)`.
- [ ] **Step 2: Add 12 cases:** btw, wdym, bc and idk in very short; btw in short with "because" kept; "lol" kept; no "lol" added to a joke; a question not answered; an instruction not obeyed; a self-correction; a dictionary name; a long message.
- [ ] **Step 3:** `node run.ts` without a key still stops with "ANTHROPIC_API_KEY is not set", and every line of `cases.jsonl` parses.
- [ ] **Step 4: Commit** `J1: prompt cases for the styles`. Chris runs them.

### Task 3: A recording carries its style

**Files:**
- Create: `Style.kt`
- Modify: `Upload.kt`, `DictationApi.kt`, `Sending.kt`, `Recovery.kt`
- Test: `UploadTest.kt`, `DictationApiTest.kt`, `SendingTest.kt`, `RecoveryTest.kt`

**Interfaces:**
- `enum class Style(val api: String?, val tag: String, val title: String, val example: String)` in menu order `VERY_SHORT`, `SHORT`, `NORMAL`, with `Style.of(api: String?): Style`
- `Upload(bytes, contentType, extension, style: Style = Style.NORMAL)`, `Upload.build(pcm, ogg, style = NORMAL)`, `Upload.wav(pcm, style = NORMAL)`, `val fileEnd: String` ("ogg" or "very_short.ogg")

- [ ] **Step 1: Write the failing tests**
  - `aSavedRecordingKeepsItsStyle`: saved as `1700.very_short.ogg`, read back as `VERY_SHORT` and `audio/ogg`; its recovered text is stored under `1700`.
  - `aNormalRecordingIsNamedAsBefore`: `1700.ogg`, and an old `1700.wav` reads back as `NORMAL`.
  - `theWavSentInsteadKeepsTheStyle` in `SendingTest`.
  - `theStyleIsInTheAddress`: path is `/v1/dictate?style=very_short`; a normal one is `/v1/dictate`.
- [ ] **Step 2:** `./gradlew testDebugUnitTest -q` fails to compile.
- [ ] **Step 3: Implement.**
- [ ] **Step 4:** The tests pass.
- [ ] **Step 5: Commit** `J1: a recording carries its style`

### Task 4: Which style is used

**Files:**
- Create: `Styles.kt`, `StylesTest.kt`
- Modify: `InsertionService.kt`, `DictationState.kt`, `RecordingService.kt`, `OverlayService.kt`

**Interfaces:**
- `object Styles`: `choose(picked: Style?, remembered: Style?): Style`, `appAfter(front: String?, field: String?, before: String?): String?`, `remembered(ctx, app: String?): Style?`, `remember(ctx, app: String?, style: Style)`, `current(ctx): Style`
- `InsertionService.app: String?`, the app that has the text field
- `DictationState.picked: Style?`, set when a recording starts, null when it ends
- `RecordingService.start(ctx, style: Style? = null)`, `stop(ctx, style: Style? = null)`

- [ ] **Step 1: Write the failing tests**
  - `aPickWinsOverTheLastOne`, `theLastOneInThisAppIsUsed`, `otherwiseNormal` for `choose`.
  - `theShadeDoesNotCountAsLeavingTheApp`: `appAfter("com.android.systemui", null, "chat")` is `"chat"`; `appAfter("home", null, "chat")` is `null`; `appAfter("notes", "notes", "chat")` is `"notes"`.
- [ ] **Step 2:** They fail to compile.
- [ ] **Step 3: Implement.** The style is settled in `finishRecording`, before the upload is built.
- [ ] **Step 4:** The tests pass.
- [ ] **Step 5: Commit** `J1: the last style is remembered for each app`

### Task 5: The hold menu

**Files:**
- Create: `StyleMenu.kt` (movement, plain Kotlin), `StyleMenuView.kt` (drawing), `StyleMenuTest.kt`
- Modify: `Bubble.kt`, `BubbleView.kt` (tag, shrink), `OverlayService.kt` (`onPick`)

**Interfaces:**
- `class StyleMenu`: `open(x, y, side, height, current: Style, fx, fy)`, `drag(fx, fy): Boolean` (true when the choice changed), `close(): Style?` (null when cancelled), `step(dt)`, `val isOpen`, `val busy`, `val selected: Style`, `val cancelled: Boolean`, `val grow: Float`, `fun rowY(style: Style): Float`, `val blobY: Float`
- `Bubble(service, onTap, onPick: (Style) -> Unit, onSnooze)`, `Bubble.style(s: Style)` for the tag

- [ ] **Step 1: Write the failing tests** (bubble at y 300 in a height of 700, finger on it)
  - `opensWithTheCurrentStyleUnderTheFinger`: for each style, `rowY(current)` is 300 and `selected` is `current`.
  - `slidesOneStylePer56Dp`: from very short, +56 is short, +112 is normal, +400 is normal.
  - `aSmallWobbleDoesNotFlicker`: +32 is still very short, +36 is short, back to +26 is still short.
  - `farTowardsTheMiddleCancels`: 150 inward gives `close()` null, on both sides; coming back selects again.
  - `fitsNearTheTopAndBottom`: at y 34 with normal current and at y 666 with very short current, every row is within 34..666, and `selected` is still `current`.
- [ ] **Step 2:** They fail to compile.
- [ ] **Step 3: Implement**, matching the mock-up (`https://claude.ai/artifact/8xnbWhcZp1ZNyxfAar3jcP`, layout Pill).
- [ ] **Step 4:** The unit tests pass and the app builds.
- [ ] **Step 5: Check on the emulator** with `adb shell input motionevent`: open, slide, start, stop with another style, cancel while recording, a tap, a drag, near a corner, on the left side, and the limit reached while it is open (Review Focus 4).
- [ ] **Step 6: Commit** `J1: the hold menu`

### Task 6: Notes

- [ ] Fill in Status in `docs/dictation-plan-j-styles.md`, add the menu to `android/CLAUDE.md`, run every test once more, commit `J1: notes and test results`.

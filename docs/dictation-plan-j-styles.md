---
type: topic
subject: Dictation tool build plan - workstream J, dictating the way Chris writes to friends
author: claude
reviewed:
sources:
  - "conversation: 'writing styles', Dec 2026"
last_updated: 2026-12-31
---

# Workstream J: writing styles

**What this is.** Chris picks how a dictation is written: as now, or shortened the way they type to friends.
**Read first.** `dictation-plan-contract.md`.

## Why

In Snapchat and Instagram Chris mostly types in lowercase with shortenings such as btw, wdym and bc. A clean, fully
punctuated dictation does not sound like them there. They want to dictate a message and get back what they would have typed.

## Order

| Step | What | State |
|---|---|---|
| J1 | Three styles and the hold menu. Designed below | Released as 0.1.6 |
| J2 | A word list from Chris's own Instagram messages | Needs its own design |
| J3 | Learning new shortenings from what Chris types | Needs its own design |

**Agreed for J2 and J3**

- No keyboard of our own.
- J2 runs on the Mac, only on the chats Chris picks, with other people's messages removed first. Chris is uneasy about this
  step: they see the word list before any AI does, and the messages themselves are not read by AI.
- J3 compares typed words with a dictionary on the phone and keeps only unknown words with a count, never messages. AI gets
  words that were used several times, about once a day, and Chris approves each meaning.
- Before J3 is designed, test whether Snapchat and Instagram let the accessibility service see typed text.

## J1: three styles and the hold menu

**Goal.** Hold the bubble, slide to a style, let go, speak, and get a message that reads as if Chris typed it.
**Not a goal.** Knowing who the chat is with. Any change on the Mac.
**Must not happen.** A changed meaning, a word such as "lol" that Chris did not say, or any change to a normal note.

### Approaches considered

| Question | Options | Picked |
|---|---|---|
| How to choose a style | Menu on the bubble; by app only; by person | Menu, with the last style remembered for each app. Reading the person's name off the screen would break often |
| Menu layout | Pill, fan, dial, tried in a mock-up | Pill, opening after 0.25 s. Chris's choice |
| Where shortening happens | In the cleanup request; a second request after it; fixed swaps on the phone | First the cleanup request, changed on 2027-01-01 to fixed swaps in the Worker after it. See Status |

The mock-up: https://claude.ai/artifact/8xnbWhcZp1ZNyxfAar3jcP

### The styles

| Style | Reads like |
|---|---|
| Normal | By the way, I don't know if I'm coming tonight because I'm shattered, lol. |
| Short | Btw I don't know if I'm coming tonight because I'm shattered lol |
| Very short | btw idk if I'm coming tonight bc I'm shattered lol |

- **Very short.** A sentence starts with a small letter. Names of people, places, days and events keep their capital, and so does
  the word I. Every shortening in the list. Apostrophes stay. Few commas.
- **Short.** Normal capitals and apostrophes. Only the shortenings marked for it.
- **Both.** No full stop at the end of the message, but question marks stay. No colons or semicolons. "Lol" and "haha" stay where they were said, and
  none are added. Fillers, self-corrections, spoken lists and names from the dictionary are handled as now.

| Said | Very short | Short | Source |
|---|---|---|---|
| by the way | btw | Btw | Chris |
| what do you mean | wdym | as said | Chris |
| because | bc | as said | Chris |
| I don't know | idk | as said | A guess, shown in the mock-up |
| okay | ok | ok | A guess, shown in the mock-up |
| New Year's Eve | NYE | as said | Chris, 2027-01-02 |

### The menu

- **Hold still for 0.25 s** and the bubble stretches into a pill: very short at the top, then short, then normal. It opens
  with the current style under the finger. Each name has a short example beside it, on the side away from the edge.
- **Slide and let go.** From rest, that starts a recording in the style. While recording, it stops and uses the style.
- **Slide far towards the middle of the screen and let go** to cancel. A recording that is running carries on.
- **A tap** works as now, with the current style. **A drag** still throws or snoozes the bubble. Moving before 0.25 s is a drag.
- **A small tag** on the bubble shows "aa" for very short and "Aa" for short. Normal has no tag, so it looks as it does today.
- The phone vibrates when the menu opens and at each change. Near the top or bottom of the screen the pill moves to fit.
- The menu does not open while a note is being transcribed.

### Which style is used

1. The one picked for this recording, at the start or at the end.
2. Otherwise, the last one picked in the app that has the text field when the recording stops.
3. Otherwise, normal.

The Quick Settings tile and the 10 minute limit follow the same rule. Only the app's id and the style are stored, on the phone.

A recording that failed to send keeps its style for the retry. One left behind because the app died comes back as normal,
because it goes to the app's own list and not into a chat.

### Backend and prompt

- `POST /v1/dictate` takes `?style=short` or `?style=very_short`. Needs the contract change below.
- **Normal sends exactly the prompt it sends today.** The other two add `prompt/style-chat.md` after it: few commas, digits, and
  never an added "lol". A test checks that the normal prompt has not changed.
- The backend makes the shortenings and the small first letters itself after cleanup, in
  `backend/src/style.ts`, so that they never depend on the model. A new shortening is one line there.
- Very short makes the first letter of a sentence small only if the word is in the list of ordinary words in
  `backend/src/plain-words.ts`. Any other word may be a name and keeps its capital.
- For the two styles an answer that grows by more than about a tenth is refused, because the model was seen to add remarks.
- If cleanup fails, the raw transcript is inserted, as now.
- A long note that is cleaned in pieces gets the style in every piece.
- `.github/workflows/backend.yml` must also deploy when the new prompt file changes.

### Contract change, for Chris to add by hand

In `docs/dictation-plan-contract.md`, under **Request**, after the line about `?cleanup=0`:

> - Optional query `?style=short` or `?style=very_short`: write `text` in a shortened chat style. Left out, or any other
>   value: a normal cleanup. It has no effect when cleanup is skipped or fails. The mock ignores it.

It breaks nothing: the Mac and older phone versions do not send it.

### Checks

- `npm test`, the type check and the Android unit tests pass, with new tests for the style rule above, the menu's movement, and
  a saved recording keeping its style.
- About 12 new prompt cases: each shortening, "lol" kept, no "lol" added, a dictated question not answered, a dictated
  instruction not obeyed, a self-correction, a name, and one long message.
- **Chris runs** `cd prompt && node run.ts --runs 3` with the Anthropic key. Normal cases must be no worse than before.
- **First on the phone:** the bubble and a normal dictation work in Snapchat and Instagram. Neither has been tested yet.
- **Chris dictates** in Snapchat and Instagram in all three styles, and picks a style both at the start and at the end.

### Release order

The backend first, then the phone app. Pushing to `main` deploys the one and releases the other, so Chris says when.

### Left to the builder

How the pill is drawn, how a saved recording keeps its style, the exact prompt wording and the new length limits.

## Status

**J1.** Built 2026-12-31, merged and released on 2027-01-01: backend deployed, app 0.1.6 published. Build plan:
`dictation-plan-j1-build.md`.

- Backend: all tests and the type check pass. A normal note sends exactly the prompt it sent before, and a test checks that.
- Phone: all unit tests pass. On the Android 14 emulator, in Google Messages, with recorded speech and a stand-in server: each style
  picked at the start and at the end, cancelling, a tap, a throw, the left side, near the top, landscape, the time limit reached
  with the menu open, stopping from the tile with the notification shade open, and a recording made without signal that was
  sent later in its style.
- Changed while building: the app also counts as the same one when its text field loses focus but it is still in front.
  Otherwise closing the keyboard while speaking would have switched a chat to normal.
- Changed while building: the menu's window takes touches while it is open. Android makes a window that does not see-through, and
  the names were hard to read over a chat.
- **First run of the style cases, by Chris: 28 of 36.** The model made the shortenings itself then. Three faults, all in very short:
  it argued with itself about the apostrophe in "o'clock" and sent that too, it dropped an "okay" that was an answer, and it
  sometimes left "by the way" in full. Changed on 2027-01-01: the shortenings, apostrophes and times moved into code, one
  simpler prompt serves both styles, and the length check is tighter.
- **Second run of the style cases, by Chris on 2027-01-01, with the new prompt: 39 of 39** (13 cases, three times each). The
  median was 562 ms. The normal cases were not run again, because the normal prompt has not changed.
- **First use by Chris, 2027-01-02,** very short only, in Snapchat and Instagram: it mostly does well, better than expected. The
  middle style is not tried yet.
  - They always write a capital I, and never a colon or semicolon. Both are now done in `style.ts`, without a change to the prompt.
  - They keep the apostrophes, in I'm, I'll and the rest, because their keyboard puts them in. Dropping them was a guess, and
    that rule is gone.
  - Names of people and places, and short forms such as NYE, have capitals in very short too. Only the start of a sentence does not.
    First tried with an extra prompt for very short: 45 of 51, run by Chris. It contradicted the rule to start sentences with a
    capital, so the model argued with itself again, wrote "london", and took 5 s instead of 1 s for a long message. Taken out. The
    prompt is the one that was already live, and the list of ordinary words does it instead. Of 1,308 first names and 23,681 proper nouns
    in the Mac's dictionary, 18 are made small, nearly all of them ordinary words too, such as "price". A rare word keeps a
    capital it should not have. To fix one, add it to the list.
  - Very short is for friends, though sometimes they want to match how the friend writes. Short is for their parents, almost always.
  - They often type dashes where the app writes full stops, and are fine with the full stops.
  - Spoken messages come out longer than typed ones, and they do not want to send people long messages. Nothing was built for this:
    the styles change how words are written and never leave one out.

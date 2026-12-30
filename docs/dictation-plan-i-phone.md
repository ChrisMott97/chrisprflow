---
type: topic
subject: Dictation tool build plan - workstream I, making the phone app faster, safer and nicer
author: claude
reviewed:
sources:
  - "conversation: 'refining the phone app', Dec 2026"
last_updated: 2026-12-30
---

# Workstream I: phone refresh

**What this is.** The agreed order for improving the phone app, and the full design for the first
step. Steps 2 to 5 each get their own design before they are built.
**Read first.** `dictation-plan-contract.md`.

## Why

Chris uses this tool mainly on the phone, for writing notes that are not addressed to an AI. On the
Mac he now mostly uses the dictation built into Orca and Claude, so the Mac client is not part of
this work. The phone app should feel nicer to use, never lose a recording, and be easy to update.

## Order

| Step | What | Folder |
|---|---|---|
| I1 | Speed fixes. Designed below | `backend/`, `prompt/`, `android/` |
| I1b | Clean long notes in pieces. Designed below | `backend/`, `prompt/` |
| I2 | Release pipeline: GitHub builds, Obtainium installs | `.github/`, `android/` |
| I3a, I3b | Bubble: momentum, new look, snooze, recording saved to disk as it is made | `android/` |
| I4 | Live words panel | `backend/`, `android/` |
| I5 | App redesign: settings, snooze length, last 50 dictations, timings | `android/` |

### Decided so far for I2 to I5

- **I2.** Designed below.
- **I3a.** Safer and faster recording. Designed below.
- **I3b.** The bubble. Agreed:
  - Momentum: thrown, it glides and settles against the nearest side.
  - Drag it to a target at the bottom to snooze it for an hour. The bubble's notification gets a "Bring back" button.
    The Quick Settings tile keeps working while it is snoozed.
  - A timer by the bubble and in the recording notification. It changes colour in the last minute before the 10 minute
    limit.
- **I4.** Words are never typed live into another app. They show in a panel of one or two lines,
  almost the width of the screen, above the bubble. It is for viewing only, so it never takes focus
  from the note. Only the final cleaned text is inserted. Try AssemblyAI in a throwaway version
  first, with Groq as the fallback using the audio saved on disk in I3. It needs a new route in the
  contract, which Chris adds.
- **Later, not planned.** Correcting words while still speaking. Tokens for Chris's other apps.

## What the phone data shows

The last 50 phone dictations, 2026-11-16 to 2026-12-29, medians, server time only:

| Recording | Dictations | Transcription | Cleanup |
|---|---|---|---|
| Under 30 s | 29 | 0.15 s | 0.85 s |
| 30 to 60 s | 5 | 0.32 s | 1.15 s |
| 1 to 2 min | 11 | 0.48 s | 1.77 s |
| Over 2 min | 5 | 0.53 s | 4.15 s |

- Cleanup is 83% of the server time. It takes about 0.56 s plus 3.2 ms per output token, and the
  output is the whole note written out again.
- Two long notes used far more output tokens than their text needs, which points to Haiku thinking.
  They took 4.2 s and 5.0 s. Notes of the same length without it took about 2.3 s.
- One 196 s note reached the fixed 8 s cleanup limit and came back uncleaned.
- Upload time is not in these numbers. The phone does not record it.

## I1: speed fixes

**Goal.** No more slow or uncleaned long notes, and quicker uploads on a weak signal.
**Not a goal.** A faster short note. Its wait is mostly one round trip to Haiku, and nothing here
changes that.
**Must not happen.** Worse text. If a change lowers quality, it is dropped.

### Approaches considered

| Approach | Trade-off | Decision |
|---|---|---|
| Fix the current pipeline | Small and low risk. Short notes stay at about a second | Picked |
| Change the transcription provider | Transcription is only 17% of the server time | Rejected as a speed fix. Returns in I4 for live words |
| Skip cleanup on short notes | Saves about 0.85 s, but loses filler removal and self-corrections | Rejected |

### Backend and prompt

1. **Turn thinking off.** Send `thinking: {"type": "disabled"}` in `backend/src/cleanup.ts` and in
   `prompt/run.ts`, so the test measures what is deployed.
2. **A time limit that grows with the note.** 8 s plus 3 ms per character of raw transcript, at most
   30 s. The note that failed would have had about 18 s.
3. **Reject a cut-off answer.** If `stop_reason` is not `end_turn`, return the raw transcript. Today
   an answer cut off after the halfway point would be accepted with its ending missing. Not seen in
   practice.

### Phone

4. **Compress before upload.** Ogg Opus at 32 kbps, about 0.24 MB a minute, against 1.92 MB for WAV.
   The contract already accepts `audio/ogg`. FLAC is lossless but only about halves the size. If
   encoding fails, send the WAV as today.
5. **Retry both kinds of file.** Saved recordings may be `.wav` or `.ogg`, each sent with its own
   content type.
6. **Record timings.** One line per dictation: total time from stop to inserted text, trimming,
   encoding, upload size, request time, and the server's `asr` and `cleanup` times. Numbers only,
   never text. The file must be readable over adb, including from a release build. I5 shows it.

### Checks

- `npm test` and the Android unit tests pass, with new tests for items 2, 3 and 5.
- **Chris runs** `cd prompt && node run.ts --runs 3` with the Anthropic key. It must still pass
  every case. (Changed during I1: today's setting does not pass every case either, so the bar is to be no worse.) If it does not, try thinking on with `effort: "low"`. If that fails too, leave thinking
  as it is.
- `docs/sample.wav` gives the same transcript as WAV and as Opus on a local `npx wrangler dev`.
- **Chris dictates** one short note and one of over two minutes on the phone. Both come back
  cleaned, and both appear in the timings file.

### Left to the builder

The Opus encoder set-up, the timings file's exact format and where it is stored.

## I1b: clean long notes in pieces

**Goal.** Cut the cleanup wait on long notes, which was half of the 10.8 s measured in I1.
**Must not happen.** Worse text, or any part of a note dropped. Notes of up to 1,800 characters are not changed at all.

1. **Split** a transcript over 1,800 characters at sentence ends, into even pieces of about 1,400 characters. At most
   six, because a Worker can wait on six requests at once.
2. **Never split** right before a correction ("scratch that", "no sorry"), a later item of a spoken list, or on either
   side of a spoken "new line" or "new paragraph".
3. **Clean all pieces at the same time** with the same prompt. Pieces after the first are told that they carry on from
   earlier text, so that a "So" at the start is not removed as an opener.
4. **A piece that fails is tried once more.** After that, that piece alone keeps its raw words. `cleaned` is `false`
   only when every piece failed, because the contract says `text` equals `raw` in that case.
5. **Join** with a space, or a new line next to a list item.

**Approaches considered.** Waiting for I4, where the live panel cleans sentences as they are finished: it needs the
same splitting, so nothing here is wasted. A lower effort or no thinking: tried in I1, worse text.

**Bar for going live.** With the pieces, the prompt tests are no worse than today's 98 of 99, nothing is dropped, and
the two very long notes are quicker. `prompt/run.ts` uses the same splitting code as the Worker.

## I2: release pipeline

**Goal.** A push to `main` puts a new app on Chris's phone through Obtainium, and a new backend live, with no cable and
no commands. Copied from Chris's `do-it-now` repo, with the changes below.
**Must not happen.** A release that the phone cannot install over the app it has, or a deploy with failing tests.

1. **App** (`.github/workflows/android.yml`), on changes in `android/`: unit tests and a signed release build side by
   side, then a GitHub release with the APK. The tag is the same text as the app's version, `0.1.<run>`, so Obtainium
   can compare them. The version code is 100 plus the run number, above the 5 that is on the phone.
2. **Backend** (`.github/workflows/backend.yml`), on changes in `backend/` or to `prompt/cleanup.md`: tests, types,
   migrations, deploy, health check. The prompt tests stay manual, because each run costs money.
3. **Signing: the key that signed the app on the phone is kept.** It is the Android debug key of Chris's Mac. The build
   fails if the APK has any other signature. Chris keeps a backup of the key file.
4. **Release builds hold only the arm64 libraries**, about 25 MB instead of 79 MB.
5. **GitHub's own runners only.** This repo is public, and a homelab runner would let strangers try to run code on it.

**Approaches considered for signing.** A new release key, as in `do-it-now` and in the first version of this plan: the
app has to be uninstalled once, and test builds need their own app id. Keeping the key avoids both, and Android can
move the app to another key later without a reinstall (`apksigner rotate`).

**Later.** Google plans to require registered developers for installs outside the Play Store worldwide in 2027. Updates
through Obtainium then need a free limited distribution account, or the "advanced flow" setting on the phone. Installs
over adb are not affected. It is not known whether a debug key can be registered; if not, move to a new key first.

## I3a: safer and faster recording

**Goal.** No recording is lost once it has started, and almost no wait on the phone after stop. Trimming was 3.7 s of the
10.8 s measured in I1.
**Must not happen.** A failure in the new work costs a dictation. Every step falls back to what the app did before.

1. **While recording**, the microphone thread hands each piece of audio to a second thread, which:
   - adds it to a file in `files/recording/`, so a killed app loses about a second at most;
   - runs the speech detector on it and trims silence, by the same rules as before;
   - compresses the trimmed audio as Ogg Opus.
2. **After stop**, only the last moments are left to do. If the detector failed, the audio goes untrimmed. If the encoder
   failed, it goes as WAV.
3. **Recovery.** The recording file is deleted once the text has arrived, the audio is saved for a retry, or there was
   nothing in it. One that is still there when the app starts is trimmed, sent, and shown as "Recovered". A file that was
   already being recovered when the app died is sent untrimmed, so a bad file cannot crash the app on every start.
4. **A rejected token (401, 403) or a rate limit (429) keeps the recording**, and stops sending the other saved ones.
   Before, a 401 deleted it. Recordings the server can never use (413, 415) are still dropped.
5. Saved recordings are also tried when the app opens, not only after the next dictation.

**Check before compressed audio is switched on:** the same recordings through real Groq as WAV and as Opus.

## Status

**I1.** Built on 2026-12-30 and merged. Build plan: `dictation-plan-i1-build.md`. The backend is
live. The app is
on Chris's phone.

- Built: the I1 design, with the two changes below. `npm test` 46 passed, Android unit tests 30 passed.
- **First change from the design: compression is built but switched off.** On Chris's Galaxy S24+ (Android 17,
  screen on) encoding a two minute note took 3.7 to 5.5 s, and saves about 2.5 s of upload at 10 Mbps. With the
  screen off it took 7 s. The emulator had said 0.4 s. The phone sends WAV as before. I3 should encode while
  recording, when the time costs nothing, and find speech as it records too, so trimming is also done by then.
  `Upload.build`, `OpusEncoder` and the retry rules are ready for that. A release build may also encode faster: the
  measured build was a debug one.
- Tested on the Android 14 emulator against the mock backend, by playing recorded speech into its microphone:
  record, trim, compress, upload, copy. With no signal a note was saved as `.ogg`, and was sent with the next
  dictation, together with an old `.wav`.
- **A bad compressed file cannot cost a note.** An encoding that stops short of the end counts as failed. If the
  server answers with an error, the note goes again as WAV, and the WAV is what is kept. One saved recording the
  server cannot use no longer holds up the others.
- **Second change from the design: Haiku's thinking stays as it was.** Both quicker settings made the text worse, so
  neither is used. Three rounds of the prompt tests on 2026-12-30, run by Chris:

  | Setting | Corrections fixed in two very long notes, new prompt | Time for those notes | Other problem |
  |---|---|---|---|
  | As deployed (default) | 5 of 6 | 4.5 to 7.5 s | |
  | Low effort | 3 of 10 | 2.8 to 4.7 s | |
  | Thinking off | not run, 2 of 6 with the old prompt | 2.9 to 4.5 s | Cut "I was thinking" from a short note |

  No setting dropped any part of a long note.
- **The prompt now knows two more correction phrases**, "actually no" and "no sorry". With the deployed setting the
  tests went from 85 of 90 to 98 of 99. Three short cases were added, one where "actually no" is not a correction.
- **Idea for making long notes quicker, not built:** clean them in pieces of about 1,400 characters at the same time.
  Every case of that length passes and takes under 2 s. It fits I4, which could clean sentences as they are finished.
- **Not tested:** real speech through Groq as Opus.

**Chris to do for I1, in this order.**
1. Done: the prompt tests, 98 of 99 with the deployed setting.
2. Done: deployed on 2026-12-30 from this branch, version `ebc637ed`. To undo it, in `backend/`:
   `npx wrangler rollback 55676ace-ac59-47b5-89cf-dfe582ae9e05`. Until the branch is merged, do not deploy from `main`.
3. Done: installed on the phone. The token, permissions and accessibility service were kept.
4. Done for a long note, 2026-12-30: 238.5 s of audio, 3,665 characters, cleaned and pasted into Keep. No short note
   was recorded in the timings yet. To read them:
   `adb shell cat /sdcard/Android/data/app.dictation/files/timings.log`.

**Where the time went in that note, from stop to text (Wi-Fi):**

| Part | Time | Share |
|---|---|---|
| Finding and trimming silence, on the phone | 3.7 s | 34% |
| Upload and answer | 0.6 s | 5% |
| Transcription | 0.8 s | 7% |
| Cleanup | 5.4 s | 50% |
| Stopping the recorder and pasting | 0.3 s | 3% |
| **Total** | **10.8 s** | |

- **Trimming was not known to be slow.** I3 should find speech while recording, so none of it is left at the end.
- **Cleanup in pieces** is the other half. See the idea above.
- **Compression would have made this note slower:** seconds of encoding to save part of 0.6 s. It is for weak signal.

**I1b.** Design approved by Chris on 2026-12-30. Built, live and merged.

- `backend/src/pieces.ts` splits and joins, `cleanup.ts` cleans the pieces. `npm test` 80 passed.
- Text without any spaces, such as Chinese, is cleaned whole.
- When only some pieces fail, `cleaned` is still `true`. The contract does not cover that case.
- Two cases were added to the prompt tests: a piece that starts with "So", and a numbered list across a join.
- Prompt tests on 2026-12-30, run by Chris, three runs each way, one after the other:

  | | In pieces | Whole, as deployed now |
  |---|---|---|
  | All 35 cases | 101 of 105 | 98 of 105 |
  | The 33 older cases | 96 of 99 | 95 of 99 |
  | Note of 3,000 characters | 1.3 to 1.5 s | 4.5 to 4.7 s |
  | Note of 4,900 characters | 1.5 to 3.4 s | 4.5 s |
  | Two notes of about 2,200 characters | 1.7 to 4.2 s | 2.1 to 6.9 s |

- The bar named 98 of 99, from an earlier run. The same setting got 95 of 99 this time, so the comparison is with that.
- Three of the four failures in pieces are one sentence, "a small one, actually no a medium one", in the 3,000 character
  note. It also failed three of three whole, and one of three in the earlier run. The fourth kept "Right so" at the start.
- Pieces dropped nothing that whole notes kept. Whole, the "So" note lost words of its opening sentence in two of three runs.
- Pieces use about 17% more tokens over the whole set, because the prompt is sent with every piece.
- Deployed on 2026-12-30 from this branch, version `ff8d8f35`. To undo it, in `backend/`:
  `npx wrangler rollback ebc637ed-9ea1-4afe-ba70-492e561f0808`.
- **Not checked yet:** a real long note. Chris chose to merge without it. After the next one of over two minutes, look
  at `cleanup_ms` and `cleaned` in D1.

**I2.** Built, merged and pushed on 2026-12-30. Both workflows passed on their first run.

- First release: `0.1.1`, version code 101, 22 MB instead of 79 MB. About 2 minutes from push to release. The published
  APK passes `android/check-apk.sh`.
- The backend deploy takes about 30 s. The live version is `6969939f`, the same code as before.
- On the emulator, a release build installed over the app that was on the phone. The token, address, permissions,
  accessibility service and bubble were kept, and a 12 s dictation worked against the mock backend.
- Repository secrets: `KEYSTORE_BASE64`, `CLOUDFLARE_API_TOKEN`, `CLOUDFLARE_ACCOUNT_ID`. None of them show in the
  public logs.
- **To undo a backend deploy:** `npx wrangler rollback <version>` in `backend/`, then revert the commit, or the next push
  deploys it again.
- Installed on the phone through Obtainium, over the old app. Chris reports that all of it works.

**I3a.** Built, merged and released on 2026-12-30.

- 49 unit tests. The streaming trimmer gave the same audio as the old one on 4,000 random recordings.
- **Compressed audio is on, for recordings of 10 s and longer.** The same speech through real Groq as WAV and as Opus
  gave the same words: a 2 s sample, a 26 s note (also as encoded by Chris's phone) and a two minute note. With added
  noise, one word in 389 differed at the lower level and none at the higher. All but the first are computer speech.
- On the emulator, against the mock backend:
  - A 26 s note had 66 ms left to do after stop, and its upload was 144 KB instead of about 840 KB.
  - Killed 12 s into a recording: all of it was on disk, and it came back as "Recovered" when the app opened.
  - A rejected token and no signal: the recording was kept, and sent once the token or the signal was back.
  - Silence leaves no files behind.
- **Fixed on the way:** a recording started while saved ones were being sent was cut off when that finished.
- `timings.log` now has `prepare_ms`, the work left after stop, instead of `trim_ms` and `encode_ms`.
- **The contract is out of date in one line:** for a 401 it says "Show an error. Do not retry". The app now keeps the
  recording and sends it later, as agreed with Chris. Chris to decide on the wording.
- **On Chris's phone, with 0.1.4:** a 98 s note took 3.3 s from stop to text. 0.08 s of that was work left on the phone, 0.54 s
  transcription and 1.9 s cleanup. The upload was 0.53 MB of Ogg, against about 3 MB as WAV. The text was right.
- **Not tested:** a real note of over 1,800 characters, about two minutes, which is where cleaning in pieces (I1b) starts.

**Icon and name.** On 2026-12-30 Chris chose the name Chrispr and the two drops as the icon. Only the visible name changed: the
app id `app.dictation`, the key name in `Settings.kt` and the repo stay, so it installs over the old app and keeps its settings.
Not tested: how Samsung's launcher shows it.

**I3b.** Built, merged and released as 0.1.3 on 2026-12-30. Chris likes how it feels on the phone. The lively bounce stays.

- **Chris's choice:** Ember, and after stop two equal drops that circle each other (Split, Circle, 2, Equal). The lively
  bounce, which Chris used throughout, was not chosen explicitly. For the calm one, change `PULL` and `REBOUND` in
  `BubbleMotion`.
- **Snooze:** drop it on the target or flick it down. It stays away for an hour, also if the app is killed. Its notification
  says until when. Tapping it, or its "Bring back" button, ends the snooze. It comes back where it was. Off and on again in the settings also brings it back.
  While recording, snoozing stops the recording and the note is still sent. The Quick Settings tile keeps working.
- **Timer:** beside the bubble while recording, red for the last minute, and in the recording notification.
- **A tick** shows when the text has arrived, and only then.
- The window is 72 dp at rest and 120 dp while it moves, records or works, because a window takes the touches of what is
  under it. Nothing is drawn at rest.
- 23 new unit tests, 73 in all. 13 deliberate faults were each caught.
- On the emulator: throws, drops, "Bring back", the end of a snooze, turning the screen, a dictation into Messages, snoozing
  in the middle of one (the note still arrived), and the Quick Settings tile while snoozed.
- **Found and fixed on the way:** very fast flicks were judged from where the bubble was last drawn, Android slid the window
  about when its size changed, after turning the screen the old size was used, and Android folded the snooze notification together with a result
  notification, which hid the button. Android 17 may still fold them, so tapping the row works too.
- The emulator itself crashed several times as sound was played into it. The app did not crash. Cause unknown.
- **Not tested:** on Chris's phone, above all how it feels and how smoothly it runs. The emulator draws too slowly to tell.

How the look was chosen:


- First round, 2026-12-30: Signal is out, too plain. Ember while talking is right: the shape itself changes, not only the
  colours. Tide is right when idle. Both were too chaotic when tapped, and Tide's waves were too fast.
- The cause was in the mock-up: animation speed was multiplied by the total time, so each change of state made it race.
  In the app, add up speed over time instead.
- Second round: Ember, Tide, Mercury (liquid metal, drops break off) and Ferro (ferrofluid spikes), each with three ways
  to show that it is working after stop: Breathe, Gather, and Crust, Fill or Ripple.
- Chris on the movement: the bounce off the sides felt unnatural, and a flick down often ended in the bottom left corner
  instead of snoozing. Both were faults in the mock-up's code. The rules that fixed them, for the app too:
  - While dragged, the bubble is exactly on the finger. It used to trail on a spring.
  - A throw uses the finger's own speed over its last 70 ms (`VelocityTracker` on Android), not the bubble's.
  - The sides have gravity: a constant pull of 4,200 dp/s² and a rebound of 36 % of the speed, at most 560 dp/s. For calm,
    3,000 and no rebound. Not a spring, which pulls least right at the side.
  - A flick down snoozes if it is mostly downward or aimed at the target, and fast enough to get near the bottom. A harder
    flick can only make that more likely. Slower ones move the bubble down its side.
  - Touching the bubble in flight catches it.
- **Chris prefers Ember.** After stop, Breathe and Gather are out: too close to how it looks while talking. Crust is the
  closest so far, because it is obviously a different state.
- Third round, Ember only: Crust, Hatch (plates of rock that break off when the text arrives), Eclipse (black, in a ring of
  flares), Split (three drops that circle each other) and Blue (blue flame). Each has to read within the 1.5 s that a short
  note takes.
- Chris on the third round: Hatch is too much. Somewhere between Crust and Split.
- Fourth round: Crust, Split, Rocks (three cracked stones that melt where they touch), Moons (a cracked stone with molten
  drops around it), Dots (three drops in a row that hop in turn, like typing dots) and Lamp (drops that rise and sink).
- Chris on the fourth round: keep Crust exactly as it is, as one candidate. For the other, vary Split itself.
- Fifth round: Crust, or Split with switches for movement (Circle, Chase, Weave, Pulse, Drift), 2 to 5 drops, and equal or
  mixed sizes. The script works out where the drops are and the shader only draws them, so the app can do the same.
- For the design: flicking down is now easy, so snoozing while recording must finish and keep the note, not drop it.

**I4 and I5.** Not designed.

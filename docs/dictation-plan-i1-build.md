# I1 Speed Fixes Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Long phone notes always come back cleaned, and recordings upload faster on a weak signal.

**Architecture:** The Worker's cleanup call gets thinking off, a time limit that grows with the note, and a check for cut-off answers. The phone encodes each recording as Ogg Opus before upload, falls back to WAV, and writes one line of timings per dictation.

**Tech Stack:** TypeScript Worker with Vitest. Kotlin Android app (minSdk 34) using the platform's `MediaCodec` and `MediaMuxer`, JUnit 4.

**Spec:** `docs/dictation-plan-i-phone.md`, section "I1: speed fixes".

## Global Constraints

- Never edit `docs/dictation-plan-contract.md`. Nothing here needs a contract change: `audio/ogg` is already accepted.
- Never read or print `.dev.vars` or `local.properties`.
- No new dependencies in either project.
- Commit by naming files. Never `git add -A` or `git add .`.
- Timings and logs hold numbers and fixed words only, never dictated text.
- Opus at 32,000 bits per second, 16 kHz, mono.
- **Chris is using the phone.** Test on the emulator (`Pixel_3a_API_34`), and pass `-s emulator-5554` to every `adb` command. Install on the phone only when Chris says so.
- Android commands need `JAVA_HOME="$HOME/Applications/Android Studio.app/Contents/jbr/Contents/Home"`, and in a fresh worktree also `ANDROID_HOME=$HOME/Library/Android/sdk`. Run them in `android/`.

## Review Focus

1. **Signal drops mid-upload:** the recording is saved as `.ogg` and retried as `audio/ogg`, not as WAV. Task 2, `savedFilesKeepTheirType`.
2. **Old `.wav` files are waiting when the app updates:** they are still sent. Task 2, `savedFilesKeepTheirType`.
3. **The encoder throws or returns nothing:** the WAV is sent and the dictation still works. Task 2, `fallsBackToWav`.
4. **A ten-minute note:** the cleanup limit stops at 30 s, inside the phone's 60 s read timeout. Task 1, `caps the time limit at 30 seconds`.
5. **The timings folder is unavailable:** the dictation is unaffected. Task 3, `missingFolderIsIgnored`.

---

### Task 1: Cleanup without thinking, with a growing time limit

**Files:**
- Modify: `backend/src/cleanup.ts`, `prompt/run.ts`
- Create: `backend/test/cleanup.test.ts`
- Modify: `backend/test/dictate.test.ts:56`, `backend/test/dictionary.test.ts:133`, `backend/test/usage.test.ts:54,107` (their stubbed Anthropic answers need `stop_reason: "end_turn"`)

**Interfaces:**
- Produces: `cleanupTimeoutMs(rawChars: number): number`, exported from `cleanup.ts`. It replaces `CLEANUP_TIMEOUT_MS`.

- [ ] **Step 1: Write the failing tests** in `backend/test/cleanup.test.ts`, stubbing `fetch` and calling `cleanup({ ANTHROPIC_API_KEY: "a" }, raw, "")`

```ts
it("grows the time limit with the note", () => {
  expect(cleanupTimeoutMs(0)).toBe(8000);
  expect(cleanupTimeoutMs(3302)).toBe(17906);
});
it("caps the time limit at 30 seconds", () => {
  expect(cleanupTimeoutMs(50_000)).toBe(30_000);
});
it("turns thinking off", async () => {
  // body = the JSON sent to api.anthropic.com
  expect(body.thinking).toEqual({ type: "disabled" });
});
it.each(["max_tokens", "refusal", undefined])("rejects an answer that stopped with %s", async (stop_reason) => {
  // The answer's text is the full raw text, so only stop_reason can reject it.
  expect(result.text).toBeNull();
  expect(result.outputTokens).toBe(20); // still billed, so still counted
});
it("accepts an answer that stopped with end_turn", async () => {
  expect(result.text).toBe(raw);
});
```

- [ ] **Step 2: Run them and see them fail.** `cd backend && npm test`. Expected: failures in `cleanup.test.ts` only.
- [ ] **Step 3: Implement in `cleanup.ts`.** `cleanupTimeoutMs` is `min(8000 + 3 * rawChars, 30000)`, with the three numbers as named constants. Add `thinking: { type: "disabled" }` to the request. Check `stop_reason` after the token counts are read. Do not set `effort`.
- [ ] **Step 4: Add `stop_reason: "end_turn"` to the four existing stubs.**
- [ ] **Step 5: Mirror it in `prompt/run.ts`.** Add the same `thinking` field to the request, and throw `Error("stopped with <stop_reason>")` when it is not `end_turn`, so the case is reported as failed.
- [ ] **Step 6: Run** `cd backend && npm test && npx tsc --noEmit`. Expected: all pass, no type errors.
- [ ] **Step 7: Commit** the six files: `I1: cleanup without thinking, time limit grows with the note`.

### Task 2: Opus upload with WAV fallback

**Files:**
- Create: `android/app/src/main/java/app/dictation/Upload.kt`, `android/app/src/main/java/app/dictation/OpusEncoder.kt`
- Create: `android/app/src/debug/java/app/dictation/DebugEncodeReceiver.kt`
- Modify: `DictationApi.kt`, `RecordingService.kt`, `android/app/src/debug/AndroidManifest.xml`
- Test: `android/app/src/test/java/app/dictation/UploadTest.kt`

**Interfaces:**
- Produces:
  - `class Upload(val bytes: ByteArray, val contentType: String, val extension: String)`
  - `Upload.build(pcm: ByteArray, encode: (ByteArray) -> ByteArray): Upload`
  - `Upload.fromFile(f: File): Upload?`, null for an extension it does not know
  - `OpusEncoder.encode(ctx: Context, pcm: ByteArray): ByteArray`, which throws on failure
  - `DictationApi.dictate(ctx: Context, upload: Upload): DictateResult`

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun usesOggWhenEncodingWorks() {
    val u = Upload.build(ByteArray(3200)) { byteArrayOf(1, 2, 3) }
    assertEquals("audio/ogg", u.contentType); assertEquals("ogg", u.extension); assertEquals(3, u.bytes.size)
}
@Test fun fallsBackToWav() {
    val encoders = listOf<(ByteArray) -> ByteArray>({ throw IllegalStateException() }, { ByteArray(0) })
    for (encode in encoders) {
        val u = Upload.build(ByteArray(3200), encode)
        assertEquals("audio/wav", u.contentType); assertEquals("wav", u.extension); assertEquals(3244, u.bytes.size)
    }
}
@Test fun savedFilesKeepTheirType() {
    // Temporary files 1.wav, 2.ogg and 3.tmp
    assertEquals("audio/wav", Upload.fromFile(wav)!!.contentType)
    assertEquals("audio/ogg", Upload.fromFile(ogg)!!.contentType)
    assertNull(Upload.fromFile(tmp))
}
```

- [ ] **Step 2: Run them and see them fail.** `./gradlew testDebugUnitTest -q`. Expected: `Upload` is unresolved.
- [ ] **Step 3: Implement `Upload.kt`.** `build` catches `Throwable`, as the VAD step does, and uses `Wav.wrap` for the fallback.
- [ ] **Step 4: Implement `OpusEncoder.kt`.** `MediaCodec` for `audio/opus` with the bit rate from Global Constraints, written by `MediaMuxer` with `MUXER_OUTPUT_OGG` to a temporary file in `cacheDir`. Add the muxer track from the codec's reported output format. Release the codec and muxer and delete the file in `finally`.
- [ ] **Step 5: Use it.** `DictationApi` takes its body and `Content-Type` from the `Upload`. In `RecordingService`, `process` builds the upload, `saveForRetry` names the file with its extension, and `retryPending` sends each file `Upload.fromFile` accepts, oldest first, skipping the rest.
- [ ] **Step 6: Add `DebugEncodeReceiver`**, declared like `DebugInsertReceiver`. It reads `sample.wav` from `getExternalFilesDir(null)`, encodes it with `OpusEncoder` and writes `sample.ogg` beside it. Find the `data` chunk by its tag: `docs/sample.wav` has a `LIST` chunk, so its audio does not start at byte 44.
- [ ] **Step 7: Run** `./gradlew testDebugUnitTest assembleDebug -q`. Expected: no output.
- [ ] **Step 8: Check the encoder on the phone.** Install the build, then:

```bash
D=/sdcard/Android/data/app.dictation/files
adb push docs/sample.wav $D/sample.wav
adb shell am broadcast -n app.dictation/.DebugEncodeReceiver
adb pull $D/sample.ogg <scratch folder>/sample.ogg
```

With `npx wrangler dev` running in `backend/`, send both files to `/v1/dictate?cleanup=0` using the `dev_mac_token` token and the matching content type. Expected: both give the same `text`, and the `.ogg` is under a quarter of the WAV's size. If the phone has no Opus encoder or the transcripts differ, stop and report it.

- [ ] **Step 9: Commit** the new and changed files: `I1: upload as Opus, WAV as fallback`.

### Task 3: Timings on the phone

**Files:**
- Create: `android/app/src/main/java/app/dictation/Timings.kt`
- Modify: `DictationApi.kt`, `RecordingService.kt`, `android/app/build.gradle.kts` (versionCode 5, versionName `i1`)
- Test: `android/app/src/test/java/app/dictation/TimingsTest.kt`

**Interfaces:**
- Consumes: `Upload` from Task 2.
- Produces:
  - `data class Timing(result: String, stopToTextMs: Long, trimMs: Long, encodeMs: Long, requestMs: Long, asrMs: Int, cleanupMs: Int, uploadBytes: Int, audioSeconds: Double, format: String)`
  - `Timing.line(at: Instant): String`
  - `Timings.append(dir: File?, line: String)`, which writes to `timings.log` in `dir`
  - `DictateResult.Ok` gains `asrMs: Int` and `cleanupMs: Int`, read from `ms` in the response, 0 when missing

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun oneLineOfNumbers() {
    val t = Timing("ok", 1900, 40, 60, 1700, 480, 900, 81234, 20.5, "ogg")
    assertEquals(
        "2026-12-30T10:00:00Z result=ok stop_to_text_ms=1900 trim_ms=40 encode_ms=60 request_ms=1700 " +
            "asr_ms=480 cleanup_ms=900 upload_bytes=81234 audio_s=20.5 format=ogg",
        t.line(Instant.parse("2026-12-30T10:00:00Z")),
    )
}
@Test fun appendsOneLineEach() { /* two appends to a temporary folder */ assertEquals(listOf("a", "b"), lines) }
@Test fun missingFolderIsIgnored() { Timings.append(null, "a") }
```

- [ ] **Step 2: Run them and see them fail.** `./gradlew testDebugUnitTest -q`. Expected: `Timing` is unresolved.
- [ ] **Step 3: Implement `Timings.kt`.** `append` swallows `IOException`. Use `Locale.ROOT` so the decimal point is always a dot.
- [ ] **Step 4: Record each new dictation in `RecordingService`.** Measure with `SystemClock.elapsedRealtime()`, from the start of `finishRecording` until the text is inserted or the attempt has failed. `result` is `ok`, `uncleaned`, `empty`, `failed` or `rejected`, matching `Ok` (cleaned or not), `Ok` with `empty`, `Retryable` and `Fatal`. `audioSeconds` is the length after trimming. Write to `getExternalFilesDir(null)`, which adb can read in a release build. Retries and recordings with no speech are not recorded.
- [ ] **Step 5: Run** `./gradlew testDebugUnitTest assembleDebug -q`. Expected: no output.
- [ ] **Step 6: Commit** the five files: `I1: record phone timings`.

### Task 4: Quality check, release and real use

- [ ] **Step 1: Chris runs** `cd prompt && node run.ts --runs 3` with `ANTHROPIC_API_KEY` set. Expected: `90/90 passed`. The review added two cases of 3,000 and 4,900 characters, because the longest before was 1,459 and thinking showed up on long notes.
  - If it fails, replace the `thinking` field with `output_config: { effort: "low" }` in `cleanup.ts`, its test and `run.ts`, and run it again.
  - If that also fails, remove both fields and keep the rest of Task 1.
- [ ] **Step 2: Deploy the Worker** with `cd backend && npx wrangler deploy`, only after Chris says yes. No migration is needed.
- [ ] **Step 3: Install the app** with `adb install -r`. The token and permissions are kept.
- [ ] **Step 4: Chris dictates** one short note and one of over two minutes. Then run `adb shell cat /sdcard/Android/data/app.dictation/files/timings.log`. Expected: two lines with `result=ok`, the long one with `format=ogg`. A note under 10 s goes as `wav`.
- [ ] **Step 5: Fill in Status** for I1 in `docs/dictation-plan-i-phone.md` with the before and after numbers, add the timings file and `DebugEncodeReceiver` to `android/CLAUDE.md`, and commit both.

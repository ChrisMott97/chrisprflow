# android/
Android dictation client. Plan: `docs/dictation-plan-d-android.md`. Real backend is the default; the token is entered in the app (Settings), not built in.
- JDK: none on PATH. Prefix Gradle with `JAVA_HOME="$HOME/Applications/Android Studio.app/Contents/jbr/Contents/Home"`
- Build: `./gradlew assembleDebug -q` (prints errors only)
- Test: `./gradlew testDebugUnitTest -q`
- No `local.properties` in a fresh worktree: prefix Gradle with `ANDROID_HOME=$HOME/Library/Android/sdk` instead
- Test insertion without speaking (debug builds): focus a field on the phone, then
  `adb shell am broadcast -n app.dictation/.DebugInsertReceiver --es text "hello"` and read `adb logcat -d -s Dictation:I`
- Timings, one line per dictation: `adb shell cat /sdcard/Android/data/app.dictation/files/timings.log`
- `LiveRecording` saves, trims and compresses while recording. `Recovery` sends what was left in `files/recording/` (the app
  died) and `files/pending/` (sending failed), when the app starts, after each dictation, and when signal is back (`RetryJob`).
  The texts go to `files/recovered/`. Never delete a recording before its text is stored
- Speech into the emulator: start it with `-grpc 8554` and stream PCM to `injectAudio` (`emulator/lib/emulator_controller.proto`).
  Start the emulator without `-no-audio`, or it crashes. After a crash it waits at start for an answer about its crash report.
  Lose the signal mid-upload: `adb emu network speed gsm`, then as root `iptables -I OUTPUT -p tcp --dport 443 -j DROP`
- Time the work left after stop on a device (debug builds): push a 16 kHz mono `sample.wav` to that same folder, then
  `adb shell am broadcast -n app.dictation/.DebugEncodeReceiver`. It logs `left_ms` (tag `Dictation`) and writes `sample.ogg`
- The bubble: `BubbleMotion` (movement) and `BubbleLook` (animation state) are plain Kotlin with unit tests, `Ember` is the
  shader, `Bubble` has the windows, gestures and frames, and `OverlayService` decides when it shows. It draws nothing at rest
- Writing styles: held for 0.25 s the bubble becomes a menu (`StyleMenu` moves, `StyleMenuView` draws). `Styles` remembers the last
  pick for each app. A saved recording keeps its style in its file name, such as `1700.very_short.ogg`
- Try the menu on the emulator with real touches: `adb shell input motionevent DOWN|MOVE|UP <x> <y>`
- Look at any state of the bubble without recording (debug builds): `adb shell am broadcast -n app.dictation/.DebugBubbleReceiver
  --es phase RECORDING --ef level 0.15 --ei at 541` (or `PROCESSING`, or `IDLE --es text hi`)
- Some apps hide all floating windows, for example the Contacts editor. Test in Messages. `am force-stop` also turns the
  accessibility service off
- The app is called Chrispr (`app_name`). Never change the id `app.dictation`: the phone would see another app.
  `icon/icon.html` draws the icon
- If the phone and an emulator are both attached, pass `-s <serial>`, or set `ANDROID_SERIAL` for Gradle's `installDebug`
- `install -r` keeps the accessibility service enabled; it rebinds by itself after a few seconds
- Install: `adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk`
- **Releases:** a push to `main` that changes `android/` builds a signed release on GitHub (`.github/workflows/android.yml`),
  and Obtainium installs it on the phone. Never change the signing key: only the same key can update the app
- A test build over a release needs the version code that is on the phone, and the next release then replaces it:
  `VERSION_CODE=<code> ./gradlew installDebug`. Read it with `adb -s <serial> shell dumpsys package app.dictation | grep versionCode`
- `./check-apk.sh <apk> <version code>` checks that the phone can install a release build (needs `ANDROID_HOME`)
- Config: `android/local.properties` (git-ignored, never read it) holds `sdk.dir` and optionally `dictation.baseUrl`

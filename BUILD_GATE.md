# Build Gate — a0-pocket-android

This is the project's build gate document. It is a DOCUMENT, not a settings file: every step
below carries its WHY, because a step without a reason gets skipped.

## Per commit

- `python tools/run_all.py` — three parts:
  - the JVM unit tests (`gradlew testDebugUnitTest --rerun`). The run FAILS when 0 tests ran. Why: a
    suite that ran nothing passes everything, and `--rerun` stops an up-to-date task from handing
    back an old result.
  - `tools/smoke_opsec_sweep.py`, the sweep's planted control. It plants a personal value of each kind
    in text, in a file name and inside binary files (raw bytes, UTF-16, PNG text chunks, ZIP members),
    and fails if the sweep misses one or does not fail closed. Why: a sweep that finds nothing proves
    nothing until it is shown to catch a plant.
  - `tools/opsec_sweep.py` over the tracked and untracked-not-ignored files. Why: this repo is public,
    and no address, port, host name, user name, device serial, tailnet name or key of the maintainer's
    may enter it. Run it with `A0POCKET_SWEEP_TERMS=<a private terms file>`, the same file the plugin
    repo uses. The file never enters the repo. Without it the sweep refuses to run (exit 2).
- BEFORE `git commit`: `python tools/opsec_sweep.py --staged --message <the message file>`. Why: it
  scans exactly what the commit will record (every staged blob, binary ones too, the message and the
  author identity). A value that reaches a commit must be removed by rewriting that commit BEFORE any
  push; after a push it cannot be taken back.
- A commit that changes a screen ALSO starts the app on the emulator (below). Why: a unit test can
  pass while the screen a user opens is broken.

## The emulator check (the app at its real door)

```
python tools/run_all.py
gradlew assembleDebug
emulator -avd <a throwaway AVD> -no-snapshot
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell monkey -p io.github.king0james0.a0pocket -c android.intent.category.LAUNCHER 1
```

It runs on a THROWAWAY emulator only, never on a phone someone uses. Demo mode needs no server. A check
that needs a server pairs with a throwaway Agent Zero that has the plugin installed (the plugin repo's
door gate builds one). Why: the app is only as good as what a fresh install does on a phone.

## The emulator walk, per release

1. Start the plugin repo's throwaway container (its door gate, `--keep`) and make a pairing code on its page.
2. On a THROWAWAY emulator with the door's test CA installed as a user CA
   (Settings > Security > Encryption & credentials > Install a certificate > CA certificate), clear the app first:
   `adb shell pm clear io.github.king0james0.a0pocket` (the walk starts on the first screen).
3. Run:
   `./gradlew --no-daemon connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.a0pocket_url=https://<host>:<port> -Pandroid.testInstrumentationRunnerArguments.a0pocket_code=<code>`
   (`<host>` = the emulator's name for the computer it runs on, from Android's emulator networking page;
   `<port>` = the container's HTTPS port).

`WalkTest` types the code into the REAL pairing screen, then walks chat, tasks, the what-is-new list and
settings, and ends with "Forget this server". With no arguments the same walk runs on demo mode. Why: a unit test
can pass while the screen a user opens is broken. Each step waits for a text on the screen, so a missing reply or
a changed screen fails that step. Never against a server that someone uses.

## Release steps

- Bump `versionName` AND `versionCode` in `app/build.gradle.kts`. Why: Android refuses to install an
  update whose `versionCode` is not higher, and the About line reads `versionName`.
- Run `tools/run_all.py` and the emulator check on the release commit.
- Run `python tools/opsec_sweep.py --history` with the private terms file before the FIRST push and
  every push after. Why: it checks every commit's files (binary ones too) and every message.
- Build the APK AFTER the last commit. Why: a commit after the build means the APK is not the tagged
  code.
- Tag `v<versionName>`, cut a GitHub Release with user-facing notes and the APK attached, then download
  the APK back and compare its SHA-256. Why: local state lies about release state.
- The plugin side: the app's contract version must be one the released plugin accepts (the plugin's
  CONTRACT.md). Why: a phone and a plugin with different contract MAJORs refuse each other.

## Machine-readable block

```build-gate
version_files: app/build.gradle.kts
version_pattern: "\d+\.\d+\.\d+"
test_command: "python tools/run_all.py"
artifacts: app/build/outputs/apk/**/*.apk
ci_workflow: ""
extra_code_files:
```

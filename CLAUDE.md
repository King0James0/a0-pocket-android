# A0 Pocket (Android app)

An unofficial Android client for Agent Zero. It talks only to the A0 Pocket plugin installed in
Agent Zero (the plugin's `CONTRACT.md` defines every route and event). Package and app ID:
`io.github.king0james0.a0pocket`.

## Build and test

- `gradlew assembleDebug` builds the app; `python tools/run_all.py` runs the per-commit suite (unit
  tests, the sweep's planted control, the opsec sweep). `BUILD_GATE.md` says what runs when, and why.
- New dependencies get an entry in `gradle/verification-metadata.xml`, with the checksum the
  repository publishes next to the file. A download with no matching entry must fail the build.
- Screens are checked on a throwaway emulator, never on a phone someone uses. Demo mode needs no
  server; a check that needs one pairs with a throwaway Agent Zero.

## Rules

- HTTPS only. Cleartext traffic stays off (`network_security_config.xml`, the manifest), and the app
  refuses an `http://` address with a sentence that names the fix.
- The contract is the truth. A field the app reads must be in `CONTRACT.md` of the plugin; a change to
  a route or an event changes both repos together.
- This repo is public. No address, port, host name, user name, device serial, network name or key of
  the maintainer's may enter it. Run `tools/opsec_sweep.py --staged` before every commit.
- The icon is A0 Pocket's own (a pocket with one dot). Never Agent Zero's logo.
- Commits carry a single human author and no AI attribution lines.

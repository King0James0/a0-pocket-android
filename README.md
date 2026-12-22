# A0 Pocket

**A0 Pocket** is an unofficial native Android app for [Agent Zero](https://github.com/agent0ai/agent-zero). Chat with your Agent Zero, manage its scheduled tasks and read what is new, from your phone, over HTTPS. It also has an SSH terminal for a server you choose.

A0 Pocket is not made by the Agent Zero team. The app needs the [A0 Pocket plugin](https://github.com/King0James0/a0-pocket-plugin) installed in your Agent Zero; without it the app has nothing to talk to.

A0 Pocket is not the phone app that the `mobile_apps` plugin offers for download. It is a different app, and it works only with the A0 Pocket plugin.

## Support

If this app is useful to you, you can support the developer.

[![Buy Me a Coffee](https://img.shields.io/badge/Buy%20Me%20a%20Coffee-ffdd00?style=for-the-badge&logo=buy-me-a-coffee&logoColor=black)](https://buymeacoffee.com/king0james0) [![Solana](https://img.shields.io/badge/Solana-9945FF?style=for-the-badge&logo=solana&logoColor=white)](https://solscan.io/account/2ZJ2yA6NhM5usgdFRGWw89Z32fzw7Xgga3Eo56jQQiN6) [![Ethereum](https://img.shields.io/badge/Ethereum-3C3C3D?style=for-the-badge&logo=ethereum&logoColor=white)](https://etherscan.io/address/0xfF61681F907fA8DB39C1d23cbdbE89D24A94De17) [![Bitcoin](https://img.shields.io/badge/Bitcoin-F7931A?style=for-the-badge&logo=bitcoin&logoColor=white)](https://mempool.space/address/bc1qyr6x7kmxpy6ke0xutkxg90f30658fnr39h0d7r)

## What it does

- **Chats:** your Agent Zero chats, new chats, replies as they arrive, and attachments.
- **Tasks:** Agent Zero's scheduled tasks: see them, make or delete one, run one now, turn one on or off, and read its last result.
- **What is new:** replies and task results that ended while the app was closed wait in one list for your next open.
- **Terminal:** an SSH shell to a host you choose. The phone makes its own key; a new host asks before it connects, and a host whose key changed is blocked. The Terminal tab asks for your fingerprint, face or screen lock first (a phone with no screen lock skips this).
- **Demo mode:** "Try the demo" on the first screen shows the app with made-up chats. Nothing is sent anywhere.

## Requirements

- An Android phone with Android 14 or newer.
- Agent Zero with the [A0 Pocket plugin](https://github.com/King0James0/a0-pocket-plugin) installed and enabled.
- An `https://` address for your Agent Zero that your phone can reach. The app refuses plain `http://`. For example: Tailscale's HTTPS, or a reverse proxy that has a certificate.

## Install

1. Install the plugin in Agent Zero first (see the plugin's README).
2. Download the APK from this repo's [Releases](https://github.com/King0James0/a0-pocket-android/releases). Each release lists the APK's SHA-256; compare it before you install.
3. Open the APK on your phone, and allow installs from that source when Android asks.

To update, install a newer APK from this repo's Releases over the old one.

## Pair your phone

1. In Agent Zero's web UI, open the **Plugins** list, then **A0 Pocket**, then **Open**. This page needs your Agent Zero login.
2. Check the **Server address for the phone**. It must be the `https://` address your phone uses.
3. Press **Make a pairing code**. The page shows an 8-character code, and a QR code for an `https://` address. A code works one time and ends after 10 minutes.
4. Open the app. Its first screen offers:
   - **Scan the code:** tap **Scan** and point the camera at the QR code; or
   - **Type the code:** tap **Type**, type the address and the 8-character code, and tap **Pair**.
5. Done. The plugin page now lists your phone. You can remove it there, or with **Disconnect** in the app's Settings.

## What it does not do

- No notification while the app is closed. New replies and task results wait in the "What is new" list.
- No plain `http://` to any other computer, and no "trust any certificate" switch. Only a model app on the phone itself (`127.0.0.1`) can use `http://`, with a warning, or a certificate of its own that you trust by its fingerprint.
- It does not talk to Agent Zero without the plugin, and it does not change any of Agent Zero's own files.
- One server at a time.

## Privacy

- **HTTPS only.** Cleartext traffic is off in the app's network rules, except to the phone itself (`127.0.0.1`). A release build trusts only the phone's system certificates, plus the one certificate of a model app on the phone that you trust yourself.
- **The key stays on the phone.** Pairing gives the phone its own key. The phone keeps the server address and that key sealed with a key from Android's Keystore. They are left out of cloud backups and device transfers. The plugin stores only a SHA-256 of the key.
- **No tracking.** The app sends nothing to anyone but your own Agent Zero and the SSH host you set.
- **Permissions:** the camera (to scan the pairing QR code) and the microphone (voice messages). The app asks for each one the first time you use that feature. Attachments and the profile photo use Android's own picker, so the app gets only the file you pick.

## Build from source

You need Android Studio, or the Android SDK with JDK 17 or newer.

```
git clone https://github.com/King0James0/a0-pocket-android
cd a0-pocket-android
./gradlew assembleDebug          # the debug APK: app/build/outputs/apk/debug/
./gradlew testDebugUnitTest      # the unit tests
```

Every dependency is checked against `gradle/verification-metadata.xml`; a download with a different checksum stops the build. `BUILD_GATE.md` says what runs before a commit and before a release.

## License

MIT — see [LICENSE](LICENSE).

## Citing

If you use this in your work, please cite it:

```bibtex
@software{a0_pocket_android,
  title  = {a0-pocket-android: A0 Pocket, an unofficial Android app for Agent Zero},
  author = {{King0James0}},
  year   = {2026},
  url    = {https://github.com/King0James0/a0-pocket-android}
}
```

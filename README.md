# A0 Pocket

**A0 Pocket** is an unofficial native Android app for [Agent Zero](https://github.com/agent0ai/agent-zero). There are two ways to use it, and you can set up both:

- **Agent Zero, on your server.** The agent runs on your own Agent Zero server, and the phone is the remote control: chat, manage scheduled tasks and read what is new, over HTTPS. This way needs the [A0 Pocket plugin](https://github.com/King0James0/a0-pocket-plugin) in your Agent Zero.
- **A0 Lite, on this phone.** The agent runs on the phone itself. This way needs no server and no plugin. You bring a model: an API key, your ChatGPT plan, your own model server, or a small model that runs on the phone.

It also has an SSH terminal for a server you choose.

A0 Pocket is not made by the Agent Zero team. [A0 Lite](https://github.com/agent0ai/a0lite) is a small open-source agent that the Agent Zero team makes; A0 Pocket runs it inside the app.

A0 Pocket is not the phone app that the `mobile_apps` plugin offers for download. It is a different app, and it connects to Agent Zero only through the A0 Pocket plugin.

## Support

If this app is useful to you, you can support the developer.

[![Buy Me a Coffee](https://img.shields.io/badge/Buy%20Me%20a%20Coffee-ffdd00?style=for-the-badge&logo=buy-me-a-coffee&logoColor=black)](https://buymeacoffee.com/king0james0) [![Solana](https://img.shields.io/badge/Solana-9945FF?style=for-the-badge&logo=solana&logoColor=white)](https://solscan.io/account/2ZJ2yA6NhM5usgdFRGWw89Z32fzw7Xgga3Eo56jQQiN6) [![Ethereum](https://img.shields.io/badge/Ethereum-3C3C3D?style=for-the-badge&logo=ethereum&logoColor=white)](https://etherscan.io/address/0xfF61681F907fA8DB39C1d23cbdbE89D24A94De17) [![Bitcoin](https://img.shields.io/badge/Bitcoin-F7931A?style=for-the-badge&logo=bitcoin&logoColor=white)](https://mempool.space/address/bc1qyr6x7kmxpy6ke0xutkxg90f30658fnr39h0d7r)

## What it does

With Agent Zero on your server:

- **Chats:** your Agent Zero chats, new chats, replies as they arrive, and attachments.
- **Tasks:** Agent Zero's scheduled tasks: see them, make or delete one, run one now, turn one on or off, and read its last result.
- **Notices:** the phone tells you when a reply you wait for is ready, and when a scheduled task has a result. Android can bring a task's notice some minutes late.
- **What is new:** task results and Agent Zero's own notifications in one list.

With A0 Lite on the phone:

- **Chat, write and plan** with the model you chose: Claude, OpenAI, a ChatGPT plan, Gemini, Grok, your own model server, or a model on the phone.
- **Up to three chats at the same time.** The model on the phone works on one chat at a time. A notice tells you when a reply is ready.
- **Files:** give it photos, videos, voice notes and files. It reads PDF, Word, Excel and PowerPoint files. The pictures and files that it makes show in the chat. Not every model can see pictures; the app tells you when yours cannot.
- **Web search with sources, and web pages,** with every model. Claude, OpenAI, a ChatGPT plan and Gemini search at the provider, which can bill it. With any other model the search is free: it uses DuckDuckGo, Bing, Brave or Yahoo from your phone.
- **Memory:** it remembers what you tell it about yourself for later chats. You see, change and delete each line in Settings, Memory.
- **Pictures:** with a key from Google or OpenAI it makes real pictures. The company bills them, so the app asks you before each one.
- **Helpers:** it can give parts of a long job, or the parts of a long document, to helper agents.
- **Commands in the app's own folder:** it can make and read files and run Python. The app shows you each command, and by default it waits for your OK.
- **A model on the phone:** download Qwen3.5 0.8B for A0 Lite (501 MB) in the app; it was trained for A0 Lite. It needs no key and works with no network. It is slower than an online model and makes more mistakes.

A0 Lite on a phone cannot do everything that it can do on a computer. There is no package installer, no git and no compiler. It cannot see other apps' data, log in to websites, click buttons or fill in forms.

With both:

- **Terminal:** an SSH shell to a host you choose. The phone makes its own key; a new host asks before it connects, and a host whose key changed is blocked. The Terminal tab asks for your fingerprint, face or screen lock first (a phone with no screen lock skips this).

## Requirements

- An Android phone with Android 14 or newer.
- For Agent Zero on your server:
  - Agent Zero with the [A0 Pocket plugin](https://github.com/King0James0/a0-pocket-plugin) installed and enabled.
  - An `https://` address for your Agent Zero that your phone can reach. The app refuses plain `http://`. For example: Tailscale's HTTPS, or a reverse proxy that has a certificate.
- For A0 Lite on the phone:
  - A 64-bit phone.
  - A model: an API key, a ChatGPT plan, your own model server, or the model on the phone. The model on the phone needs an ARM processor and 3 GB of memory; a phone that cannot run it does not show it.

## Install

1. Download the APK from this repo's [Releases](https://github.com/King0James0/a0-pocket-android/releases). Each release lists the APK's SHA-256; compare it before you install.
2. Open the APK on your phone, and allow installs from that source when Android asks.
3. Open the app and choose **A0 Lite, on this phone** or **Agent Zero, on your server**. You can set up the other one later, in Settings.

To update, install a newer APK from this repo's Releases over the old one.

## Pair your phone with Agent Zero

A0 Lite does not need this. Install the plugin in Agent Zero first (see the plugin's README).


1. In Agent Zero's web UI, open the **Plugins** list, then **A0 Pocket**, then **Open**. This page needs your Agent Zero login.
2. Check the **Server address for the phone**. It must be the `https://` address your phone uses.
3. Press **Make a pairing code**. The page shows an 8-character code, and a QR code for an `https://` address. A code works one time and ends after 10 minutes.
4. In the app, choose **Agent Zero, on your server**. The page **Connect to Agent Zero** offers:
   - **Scan the code:** tap **Scan** and point the camera at the QR code; or
   - **Type the code:** tap **Type**, type the address and the 8-character code, and tap **Pair**.
5. Done. The plugin page now lists your phone. You can remove it there, or with **Disconnect** in the app's Settings.

## What it does not do

- No push service. The app itself asks your server, and only while a reply is open or a scheduled task exists; other news waits in the "What is new" list.
- No plain `http://` to any other computer, and no "trust any certificate" switch. Only a model app on the phone itself (`127.0.0.1`) can use `http://`, with a warning, or a certificate of its own that you trust by its fingerprint.
- It does not talk to Agent Zero without the plugin, and it does not change any of Agent Zero's own files.
- One Agent Zero server at a time.

## Privacy

- **HTTPS only.** Cleartext traffic is off in the app's network rules, except to the phone itself (`127.0.0.1`). A release build trusts only the phone's system certificates, plus the one certificate of a model app on the phone that you trust yourself.
- **Your keys stay on the phone.** Pairing gives the phone its own key; the plugin stores only a SHA-256 of it. The phone keeps that key, the server address, and A0 Lite's model key or ChatGPT sign-in sealed with a key from Android's Keystore. They are left out of cloud backups and device transfers.
- **No tracking.** There is no telemetry, and nothing goes to the maker of A0 Pocket.
- **With Agent Zero on your server,** your messages and files go to your own server only. Your server then talks to the models you set up there.
- **With A0 Lite,** your messages, the files you add and the output of commands go to the model provider you chose, and what A0 Lite remembers about you goes there with every chat. With a model on the phone, your messages stay on the phone, but web searches and web pages still use the internet. A free web search goes to DuckDuckGo, Bing, Brave or Yahoo; a website that A0 Lite reads sees a visit from your phone. A picture request goes to the picture company you chose. A command that the agent runs can also reach a website.
- **Voice notes in A0 Lite** go to Gemini as sound, or to OpenAI to be written out if you use an OpenAI API key. With any other model, your phone's own speech service writes them out; on some phones that service sends the sound to its maker.
- **The model on the phone** is downloaded from Hugging Face, when you ask for it.
- **Permissions:** the camera (the pairing QR code, photos and videos), the microphone (voice messages and the sound of videos) and notifications (a reply or a task result is ready, a voice note records, A0 Lite works). The app asks for each one the first time you use that feature. It also starts for a moment after a restart of the phone, to set the time of the next task's notice; with no task it does nothing. Attachments and the profile photo use Android's own picker, so the app gets only the file you pick.

## Build from source

You need Android Studio, or the Android SDK with JDK 17 or newer.

```
git clone https://github.com/King0James0/a0-pocket-android
cd a0-pocket-android
./gradlew assembleDebug          # the debug APK: app/build/outputs/apk/debug/
./gradlew testDebugUnitTest      # the unit tests
```

Every dependency is checked against `gradle/verification-metadata.xml`; a download with a different checksum stops the build. The build also downloads Python for Android, A0 Lite and llama.cpp, each pinned by version and SHA-256 in `app/build.gradle.kts`. `BUILD_GATE.md` says what runs before a commit and before a release.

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

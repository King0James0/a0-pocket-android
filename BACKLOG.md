# Backlog

Known gaps, each with the bar that closes it. Newest first.

- **OPEN (James 2026-12-25: later)** **An A0 Lite chat may stop when the phone locks.** Phone test of 0.3.2: one of
  three chats stopped, and after "resume" the model made something up. Minimizing the app and switching apps or
  chats works. Likely cause, by reading, not proven on a phone: the app holds no wake lock, and a foreground service
  alone does not keep the processor awake. Bar: (1) the cause proven on a phone without a cable: its sleep times
  against the app's log. (2) Then a partial wake lock in `A0LiteService` only while a turn runs, none while it waits
  for the user's answer, released at the end; it needs the permission `WAKE_LOCK`. (3) What the model gets after a
  stopped turn is known, and it does not fill the gap with invented facts. (4) `ReplyWaitService` is checked for the
  same gap. A long turn ends with the phone locked.
- **IDEA (James 2026-12-24)** **An optional Brave Search key** for the free web search. Without a key the search stays
  as it is.
- **IDEA** **A better phone model.** A model trained for A0 Lite used the tools better but lost its plain writing, so
  0.3.2 keeps the untrained one. A mix of both kept the tool skill and writes readably, with mistakes. Bar: whole jobs,
  plain writing and Spanish are tested, on a phone too, before it goes into the app.
- **RELEASED 2026-12-25 in v0.3.2 (tag on 136cfc0). BUILT in commit a7b32d1; checked against stand-in providers only, a real paid picture is not tested** **A0 Lite cannot make a realistic picture.** It finds a photo on the web or
  draws one with code. OpenAI lists image generation as unsupported for a ChatGPT plan in another app. Bar: with
  an API key of a provider that makes pictures, "create a picture of a dog" gives a made picture in the chat; the
  cost is named before the first use; without such a key the drawing with code stays.
- **OPEN (not reproduced)** **The first photo into an A0 Lite chat gave an error once on a phone (0.3.1 test build,
  2026-12-22); the second try worked.** The error's words are not known. Since d7f5f9f the app writes each such
  sentence into its log (tag `A0Lite`). Bar: the sentence read from a log, then a guard test RED before the fix.
- **IDEA** **Publish `claude.py` and `gemini.py` as an A0 Lite plugin** in a public repo of its own, for A0 Lite users
  outside this app. A0 Lite takes no pull requests (its `CONTRIBUTING.md`).
- **RELEASED 2026-12-22 in v0.3.1 (tag on 971eb55). BUILT 2026-12-21 in a0-pocket 0.3.1 Stage 1, commit 91bf3a0; an SVG drawing shows since 971eb55, found in the phone test** **A picture or a file that the A0 Lite agent makes never reaches the
  screen, and A0 Lite's own picture note shows as a user bubble.** Found by James on his phone after the
  0.3.0 release: "make me a cat picture" with a ChatGPT plan. The model drew `files/work/cat.png` with
  Python, then ran A0 Lite's `image` command on it; that command attaches the text part
  `Image <path>:` and the picture as a USER message (a0lite `plugins/a0lite/image/extensions/image.py:19-20`),
  and `A0Lite.messages` shows the text part as an orange user bubble (its note filter covers the
  system-prompt and "The user ran" notes only) and drops the picture. The reply linked
  `sandbox:/data/data/<app>/files/work/cat.png` (ChatGPT's own file-link form); the app says "This link
  cannot be opened on the phone". Bar: (1) A0 Lite's `Image <path>:` part is not a user bubble. (2) A
  picture in A0 Lite's work folder that the agent attached or linked shows in the chat as a picture; any
  other file it links shows as a row that opens or saves, as server files do (0.3.0 Stage 2). (3) A
  `sandbox:` or plain path link into the work folder opens that file; a path outside the work folder is
  refused with a sentence. Checked on the rig emulator with a stub model that makes and links a PNG and a
  text file, and once by James on his phone.
- **RELEASED 2026-12-22 in v0.3.1 (tag on 971eb55). BUILT 2026-12-21 in a0-pocket 0.3.1 Stages 2 and 3, commits f6e62fe and e68a7b3; fixes from the phone test in d7f5f9f** **An A0 Lite chat cannot take a photo, a video, a voice note, a
  picture or a file from the user.** 0.3.0 hides these buttons in A0 Lite chats (R3, 5bbf4cd): they led to
  "A0 Lite on the phone cannot take files yet". James: "agent zero can add photos and files. take a photo,
  record a video and record audio." Bar: the A0 Lite chat has the server chat's "+" menu (Take a photo,
  Record a video, Photos, Files) and the voice button. A file lands in A0 Lite's work folder and the
  message names its path; a picture also goes to the model as a picture (A0 Lite's `image` path), and the
  app says so when the chosen model cannot see pictures. A video: Gemini takes the file; for other
  providers the app sends still frames plus the sound as text (the plan picks how). A voice note: speech
  to text on the phone or at the provider (the plan picks; any cost is named before use). Checked on the
  rig emulator for each kind, and by James on his phone.
- **RELEASED 2026-12-22 in v0.3.1 (tag on 971eb55). BUILT 2026-12-21 in a0-pocket 0.3.1 Stage 4, commit e68a7b3; a real search worked on a phone. Claude, Gemini and an OpenAI key are checked against stand-in providers only** **The A0 Lite model cannot search the web.** A0 Lite 0.13.1 has one
  tool (the terminal); on the phone the model reaches the web only through Python's standard library.
  OpenAI's Responses API can search the web on the server side when the request turns it on, and nothing
  opens on the phone (James: "I want everything done on the a0-pocket app, no pop-ups"). Bar: with OpenAI
  (key or ChatGPT plan) the model's own web search is on and a price question is answered with sources;
  Claude and Gemini are checked for the same, each documented choice named in the plan. Checked against a
  stub and once by James.
- **RELEASED 2026-12-25 in v0.3.2 (tag on 136cfc0). BUILT in commits f72faa7 (documents), bf427f3 (memory) and af534a3 (helpers); web pages are read since e6ee20e, a browser that clicks and logs in is not planned** **A0 Lite has no memory across chats and cannot read
  PDF or Office files**, which Agent Zero v2.16 does (`plugins/_memory`, `tools/document_query.py`,
  `plugins/_office`). Helper agents (`tools/call_subordinate.py`) and the browser (`plugins/_browser`) come
  later. Bar: written in the 0.3.2 plan.
- **OPEN (R4, not reproduced)** **On James's phone (0.3.0 release build 1, 2026-12-21) a voice note
  recorded on while the app was minimized, but after Stop it was not placed in the chat.** Not seen on the
  rig emulator (VoiceServiceTest OK in every run). Bar: reproduced on a phone with the logcat lines of
  `VoiceService`, then a guard test RED before the fix.
- **RELEASED 2026-12-22 in v0.3.1 (tag on 971eb55). BUILT 2026-12-21 in a0-pocket 0.3.1 Stage 1, commit db8d692 (10 runs in a row green)** **PythonSelfTest fails on its network line only:** `https` to
  `expired.badssl.com` is refused by that site, so the "a bad certificate is refused" check cannot tell a
  refusal by the site from a refusal by Python's certificate check. Bar: the check uses a local TLS server
  with an expired throwaway certificate, so it needs no outside site.

- **RELEASED 2026-12-21 in v0.3.0 (tag on 29dabc6); the two phone checks it owed were done by James on his phone on 2026-12-21 (a real Sign in with ChatGPT on a free, then a paid plan, and the fingerprint unlock). BUILT 2026-12-20 in a0-pocket 0.3.0 Stage 7, commit 88bfefc (Python 3.14.11 inside the app, started by JNI, checked on the rig emulator), Stage 8, commit 009dfa8 (A0 Lite 0.13.1 runs unedited in the app with one bridge file and chats in the app's bubbles, checked on the rig emulator) and Stage 9, commit b8d9326 (command modes Restricted, Plan only and Unrestricted; token numbers; a long task keeps running in a foreground service with Stop, checked on the rig emulator for 5 minutes in the background with the screen locked) and Stage 10, commits e1d46b6 (the model setup page: Claude, OpenAI, Gemini, Grok or an own server, the key sealed and tested before it is saved) and 95b31d4 (Sign in with ChatGPT: a ChatGPT plan pays for A0 Lite, checked against a stub of OpenAI's documented endpoints on the rig emulator; a real sign-in on a phone is still owed) and Stage 11, commit 0f6cdee (the first-start choice between A0 Lite and Agent Zero, the agreement with its version, the switch in Settings and the app lock, checked on the rig emulator with a throwaway PIN; a fingerprint or face unlock on a phone is still owed), Stage 12, commit da555c2 (the walk over both paths, paired with a throwaway Agent Zero v2.16 in both navigation modes; every new screen at font scale 1.3 in dark; the tour recorded again), release fix R1, commit 0989186 (the ChatGPT sign-in finishes once the app is back in front: Android blocks a background app's network, found on a phone), release fixes found on a phone: R2 bc1cb15 (the terminal's names kept through R8, and tools/check_native_names.py), R3 5bbf4cd (no file or voice button in an A0 Lite chat), R5 6be90ba f496240 cd90533 (python3 in A0 Lite's shell, its pages and the agreement say so), R6 84ebfcb (no Python cache folder in the APK), R7 42f0135 (dollar prices drawn as written), R8 749a4cc (an A0 Lite chat shows the words, not the commands), R9 a5b8b7c (a sent message shows at once))**
  **The app cannot run an agent on the phone itself; it needs an Agent Zero server (future feature).**
  James, 2026-12-17: he wants the app to run the A0 Lite harness (`agent0ai/a0lite`) on the phone and
  point it at a model from anywhere. Read on 2026-12-17: A0 Lite 0.10.0 has the MIT licence, needs Python
  3.12 or newer, uses only the Python standard library, has one tool (the terminal), and its
  `config.json` lists chat-completions providers and a "Custom provider" that takes the user's own URL.
  The app today has no Python runtime and talks only to the A0 Pocket plugin. Not yet decided (the
  pre-flight answers these): how Python and A0 Lite get onto the phone (inside the APK, or fetched with a
  checksum), which shell the terminal tool gets on Android, and how an A0 Lite chat shows in the app (the
  terminal screen or chat bubbles). Bar: (1) With no server paired, the user picks "On this phone", then
  picks a provider or enters a URL and a key, and a chat gets a reply through that endpoint. (2) The key
  is kept as the server key is kept, and is never in a log. (3) A remote endpoint is HTTPS only, as a
  server is. (4) The agent runs a command and shows its output. (5) A0 Lite's licence is in the
  third-party notice, and a part that is downloaded fails closed when its checksum does not match.
  Checked once on the emulator with no server, against a throwaway chat-completions endpoint: a question
  gets a reply, and "list the files here" runs and shows a listing.

- **RELEASED 2026-12-21 in v0.3.0 (tag on 29dabc6); the real-phone check was done by James on 2026-12-21 after fix R2. BUILT 2026-12-20 in a0-pocket 0.3.0 Stage 6, commits 632815f (select and copy) and 9dc35aa (the real terminal, termlib 0.1.0) (checked on the rig emulator against a throwaway SSH host; a real-phone check is still to do)** **The terminal cannot select or copy text, and it is a plain text view, not a real terminal.** James,
  2026-12-13: in the terminal he cannot highlight and copy any text; he wants a better, richer terminal.
  Cause, found in the code (2026-12-13): `ConnectedView` (`ui/terminal/TerminalScreen.kt`) shows the
  scrollback in one plain `Text` with no `SelectionContainer`, so a long press does nothing. The
  scrollback is a string: `TerminalViewModel.stripAnsi` removes every escape sequence, so there are no
  colors and no cursor control, and full-screen programs (vim, nano, htop, tmux, less) look garbled, as
  its own comment says. Input goes through a separate one-line command box, so Tab, Ctrl-C, Esc and the
  arrow keys cannot be sent. Bar: (1) Select and copy: a long press selects text in the terminal, with
  drag handles and Copy, and a "Copy all" action copies the visible scrollback; Paste puts the clipboard
  into the shell. (2) A real terminal emulator: colors, bold and underline show; cursor control and the
  alternate screen work, so vim, nano, htop, tmux and less draw correctly; the pty size follows the
  screen size and changes on rotation and when the keyboard opens. Use a proven, maintained terminal
  emulator library over a hand-rolled one (licence checked before it is added, and its checksum entered
  in `gradle/verification-metadata.xml`). (3) Keys: the user types into the terminal itself, and a row of
  extra keys gives Esc, Tab, Ctrl, Alt, the four arrows and `| ~ / -`. (4) Pinch changes the font size,
  and the size is kept. (5) A web link in the output opens in the browser on a tap. Checked once on the
  emulator against a throwaway SSH host: select and copy a line, paste it back, `ls --color` shows
  colors, vim opens and quits with Esc `:q`, htop draws and resizes on rotation, Ctrl-C stops `sleep 100`.
- **RELEASED 2026-12-21 in v0.3.0 (tag on 29dabc6). BUILT 2026-12-20 in a0-pocket 0.3.0 Stage 2, commits 7e4eac6 and bf8b961** **Files that Agent Zero sends do not show, and its file links do nothing.** James, 2026-12-10, on the
  phone: he cannot see the attachments, and a tap on a link in a reply does not show what it points to.
  Agent Zero sends a file to the user as a link in the reply text, not as an attachment: `file://<path>`,
  `img://<path>`, or a bare path such as `/a0/usr/workdir/report.pdf`. Its web UI turns these into a
  download, a picture, or the file browser (`webui/js/messages.js`: `convertFilePaths`,
  `convertImgFilePaths`, `convertPathsToLinks`; `openFileLink` in `file-browser-store.js`). A0 Pocket does
  not: `ReplyText` (`ui/chats/ReplyText.kt`) opens only `http://` and `https://` links, by design, so a
  `file://` link does nothing; an `img://` picture does not load; a bare path is not a link. The plugin
  already has the route (checked 2026-12-17): `GET files_get` (`CONTRACT.md`) serves a file under Agent
  Zero's work folder, its projects folder and the plugin's attachment folder, and refuses any other path
  with `403 path_forbidden`. The app does not call it; only the demo server names it. (Found in the code,
  2026-12-10; not yet checked on a phone with a known reply.) Bar: (1) the app gets a linked file through
  `files_get`, and a path that the route refuses shows a short message that says so. (2) In a reply, a `file://` link
  and a bare file path show as a file row (name, size); a tap downloads it with progress and opens it with
  the phone's own app for that file type, as `FileChip` does. (3) An `img://` picture shows in the bubble
  and opens full screen, as `Picture` does. (4) A web link still opens in the browser; any other link
  shows its target in a short message, so a tap never does nothing. Checked once on the emulator with one
  reply that holds a PDF as `file://`, a picture as `img://`, a bare path and a web link.
- **RELEASED 2026-12-21 in v0.3.0 (tag on 29dabc6; plugin v0.3.0 on d426413). BUILT 2026-12-20 in a0-pocket 0.3.0 Stage 4, commit de135ed** **The app has no projects.** Agent Zero (build of 2026-11-17) ships a built-in plugin, Sidebar Folders
  (`plugins/_sidebar_folders`, "Organize chats and tasks by project"). Its sidebar shows each project as a
  folder with the project title, and the project's chats nest under it. A0 Pocket shows a project's chats
  as plain chats in one flat list (seen on a real phone, 2026-12-08). The app also cannot make a
  project or start a chat in one. The cause: the plugin's `chats.summary` (`helpers/chats.py`) sends no
  project field, and the app has no project screen or code. Agent Zero has the data: `api/projects.py`
  (`list`, `create`, `activate`) and the chat's project metadata. Bar: (1) `chats_list` sends each chat's
  project (name, title, color), and a new keyed route lists the projects. (2) The Chats list shows each
  project as a titled folder row in the project's color, with its chats nested under it; a tap folds
  and unfolds it; chats with no project stay in the plain list. (3) A "New project" action makes a project
  (title, description, color) through Agent Zero's own project code. (4) "New chat" from a folder starts
  the chat in that project. Checked by a door test of the routes, and once on the emulator against a
  server with one project and two of its chats: the folder shows its title, both chats nest under it,
  and a new project and a chat made in it from the phone show the same way in the Agent Zero web UI.
- **RELEASED 2026-12-21 in v0.3.0 (tag on 29dabc6). BUILT 2026-12-20 in a0-pocket 0.3.0 Stage 1, commit 5685114** **A chat has no "go to the bottom" button.** In a long chat, the user scrolls up to read, and then must
  swipe many times to get back to the newest message. `ChatThreadScreen` (`ui/chats/ChatThreadScreen.kt`)
  scrolls to the end only when a new row comes in. Bar: when the list is not at its last row, a round
  down-arrow button shows above the composer, at the center. One press scrolls to the last row, and the
  button then hides. At the last row the button does not show. It has a content description for
  TalkBack. This is checked once on the emulator with a chat longer than two screens.
- **RELEASED 2026-12-21 in v0.3.0 (tag on 29dabc6). Real phone, James 2026-12-21: the recording went on while the app was minimized, but once the note was not placed in the chat after Stop (R4); not reproduced on the rig, see the R4 entry above. BUILT 2026-12-20 in a0-pocket 0.3.0 Stage 5, commit 266129a (checked on the rig emulator; a real-phone check is still to do)** **A voice recording records silence when the app is minimized or the screen locks.** Tests on a real
  phone, 2026-12-07: the file keeps growing, but after the minimize the sound drops to about -87 dB
  (the room is about -55 dB), or to pure silence. The cause: `VoiceRecorder` (`chat/VoiceRecorder.kt`)
  runs `MediaRecorder` from the screen only. The app has no foreground service and no
  `FOREGROUND_SERVICE_MICROPHONE` permission. Android sends silent audio to an app in the background
  that has no microphone foreground service. Use cases: the user has to switch apps while recording, or a
  long voice note runs until the phone locks. Bar: recording runs in a foreground service of type
  `microphone` with an ongoing notification (time recorded, a Stop button). A recording has no time
  limit of its own: minimized or locked, it keeps real sound until the user presses Stop (in the app or
  in the notification) or the file reaches `MAX_BYTES` (about 3.6 hours). Checked once on a real phone
  with one recording: 5 minutes minimized, then 10 minutes with the screen locked, then Stop from the
  notification (measured: the sound level in every minute stays near the room level, not -87 dB or
  silence, and the file length matches the time recorded).
- **RELEASED 2026-12-21 in v0.3.0 (tag on 29dabc6). BUILT 2026-12-20 in a0-pocket 0.3.0 Stage 1, commit 5685114** **The walk does not open the "What is new" list from a chat.** The bell is on the chat screen, the New
  chat screen and the Chats list since 0.2.0, but `WalkTest` opens the list from another screen, and its
  comment still says the bell is "not on the chat screens". Bar: the walk opens the list from a chat, and
  the comment is true.
- **RELEASED 2026-12-21 in v0.3.0 (tag on 29dabc6). BUILT 2026-12-20 in a0-pocket 0.3.0 Stage 1, commit 5685114** **The Settings server buttons get new names.** James, 2026-12-17: "Forget this server" becomes
  "Disconnect", and "Read again" becomes "Refresh". "Forget this server" also wraps to
  two lines at font scale 1.3 (seen on the emulator, 2026-12-03); the shorter word must end that. What the
  buttons do stays the same. Bar: the button, the box title ("Disconnect?") and its confirm button say
  "Disconnect"; the other button says "Refresh"; the box text still says that the phone removes its key
  and must pair again; `README.md`,
  `BUILD_GATE.md` and `WalkTest` use the new words; both buttons fit one line at font scale 1.3 (checked
  once on the emulator).

